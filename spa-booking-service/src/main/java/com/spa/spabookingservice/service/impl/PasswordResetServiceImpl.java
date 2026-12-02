package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.entity.UserEntity;
import com.spa.spabookingservice.exception.AppException;
import com.spa.spabookingservice.exception.ErrorCode;
import com.spa.spabookingservice.repository.UserRepository;
import com.spa.spabookingservice.service.EmailNotificationService;
import com.spa.spabookingservice.service.PasswordResetService;
import com.spa.spabookingservice.service.RefreshTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * Token đặt lại mật khẩu lưu ở Redis (chỉ lưu SHA-256 của token), hết hạn sau 15 phút, dùng 1 lần.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetServiceImpl implements PasswordResetService {

    private static final long TOKEN_TTL_MINUTES = 15;
    private static final long COOLDOWN_SECONDS = 60;
    private static final String TOKEN_PREFIX = "pwd_reset:";
    private static final String COOLDOWN_PREFIX = "pwd_reset_cd:";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redisTemplate;
    private final EmailNotificationService emailNotificationService;
    private final RefreshTokenService refreshTokenService;

    @Value("${app.frontend-url:http://localhost:4200}")
    private String frontendUrl;

    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    public void requestReset(String rawEmail) {
        String email = rawEmail.trim().toLowerCase();
        UserEntity user = userRepository.findByEmail(email).orElse(null);
        if (user == null || !"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            return; // không tiết lộ tài khoản có tồn tại hay không
        }

        // Mỗi email chỉ được yêu cầu 1 lần / 60 giây (chống spam mail)
        Boolean first = redisTemplate.opsForValue()
                .setIfAbsent(COOLDOWN_PREFIX + email, "1", COOLDOWN_SECONDS, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(first)) {
            return;
        }

        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        redisTemplate.opsForValue().set(TOKEN_PREFIX + sha256(token), email, TOKEN_TTL_MINUTES, TimeUnit.MINUTES);

        String link = frontendUrl.replaceAll("/+$", "") + "/reset-password?token=" + token;
        log.debug("Link đặt lại mật khẩu cho {}: {}", email, link);
        emailNotificationService.sendPasswordResetEmail(user.getEmail(), user.getFullName(), link);
    }

    @Override
    @Transactional
    public void resetPassword(String token, String newPassword) {
        String key = TOKEN_PREFIX + sha256(token);
        String email = redisTemplate.opsForValue().get(key);
        if (email == null) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn");
        }

        UserEntity user = userRepository.findByEmail(email)
                .orElseThrow(() -> new AppException(ErrorCode.BAD_REQUEST, "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn"));

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        redisTemplate.delete(key);                       // token chỉ dùng 1 lần
        redisTemplate.delete("failed_attempts:" + email); // mở lại bộ đếm đăng nhập sai
        redisTemplate.delete("account_locked:" + email);
        refreshTokenService.deleteByUserId(user.getId()); // buộc đăng nhập lại trên mọi thiết bị
    }

    private String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
