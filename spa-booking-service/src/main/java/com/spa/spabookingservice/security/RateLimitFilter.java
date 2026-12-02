package com.spa.spabookingservice.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.InetAddress;
import java.util.List;

/**
 * Giới hạn tần suất bằng Redis (cửa sổ cố định, INCR + EXPIRE nguyên tử qua Lua) nên dùng chung được
 * cho nhiều instance backend. Nếu Redis lỗi -> cho qua (fail-open) để không sập cả hệ thống.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final DefaultRedisScript<Long> INCR_WITH_TTL = new DefaultRedisScript<>("""
            local c = redis.call('INCR', KEYS[1])
            if c == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return c
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    @Value("${app.rate-limit.max-requests:10}")
    private int maxRequests;

    @Value("${app.rate-limit.window-seconds:60}")
    private int windowSeconds;

    /** Số proxy tin cậy phía trước backend (nginx = 1; Caddy + nginx = 2). */
    @Value("${app.rate-limit.trusted-proxy-hops:1}")
    private int trustedProxyHops;

    public RateLimitFilter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String group = resolveGroup(request.getRequestURI(), request.getMethod());

        if (group != null) {
            String key = "rl:" + group + ":" + getClientIp(request);
            try {
                Long count = redisTemplate.execute(INCR_WITH_TTL, List.of(key), String.valueOf(windowSeconds));
                if (count != null && count > maxRequests) {
                    Long ttl = redisTemplate.getExpire(key);
                    response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                    response.setHeader("Retry-After", String.valueOf(ttl != null && ttl > 0 ? ttl : windowSeconds));
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"message\": \"Bạn thao tác quá nhanh, vui lòng thử lại sau "
                            + windowSeconds + " giây.\"}");
                    return;
                }
            } catch (Exception e) {
                log.warn("Rate limit bỏ qua do Redis lỗi: {}", e.getMessage());
            }
        }

        filterChain.doFilter(request, response);
    }

    /** Nhóm endpoint nhạy cảm; null = không giới hạn. */
    private String resolveGroup(String path, String method) {
        if (path.startsWith("/api/v1/auth/login")) return "login";
        if (path.startsWith("/api/v1/auth/register")) return "register";
        if (path.startsWith("/api/v1/auth/forgot-password")) return "forgot";
        if (path.startsWith("/api/v1/auth/reset-password")) return "reset";
        if (path.startsWith("/api/v1/appointments")) {
            if ("POST".equalsIgnoreCase(method)) return "booking";
            if ("PATCH".equalsIgnoreCase(method) && path.endsWith("/reschedule")) return "reschedule";
        }
        return null;
    }

    /**
     * Chỉ tin X-Forwarded-For khi request đến từ proxy nội bộ. Mỗi proxy tin cậy NỐI THÊM IP client vào cuối
     * header, nên lấy phần tử thứ (size - hops) thay vì phần tử đầu (phần đầu do client tự khai, giả mạo được).
     */
    private String getClientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank() && isInternal(remote)) {
            String[] parts = xff.split(",");
            int idx = Math.max(0, parts.length - Math.max(1, trustedProxyHops));
            return parts[idx].trim();
        }
        return remote;
    }

    private boolean isInternal(String ip) {
        try {
            InetAddress a = InetAddress.getByName(ip);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress();
        } catch (Exception e) {
            return false;
        }
    }
}
