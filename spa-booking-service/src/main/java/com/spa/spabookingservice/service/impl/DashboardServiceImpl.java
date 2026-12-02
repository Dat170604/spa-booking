package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.dto.appointment.AppointmentResponse;
import com.spa.spabookingservice.dto.dashboard.DashboardStatsResponse;
import com.spa.spabookingservice.repository.AppointmentRepository;
import com.spa.spabookingservice.repository.BranchRepository;
import com.spa.spabookingservice.repository.ServiceRepository;
import com.spa.spabookingservice.service.AppointmentService;
import com.spa.spabookingservice.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DashboardServiceImpl implements DashboardService {

    private static final DateTimeFormatter LABEL_FMT = DateTimeFormatter.ofPattern("dd/MM");

    private final AppointmentRepository appointmentRepository;
    private final AppointmentService appointmentService;
    private final BranchRepository branchRepository;
    private final ServiceRepository serviceRepository;

    @Override
    @Transactional(readOnly = true)
    public DashboardStatsResponse getStats(Long branchId) {
        LocalDate today = LocalDate.now();

        // 1. Gom theo trạng thái
        Map<String, long[]> counts = new HashMap<>();
        Map<String, BigDecimal> sums = new HashMap<>();
        for (Object[] row : appointmentRepository.aggregateByStatus(branchId)) {
            String status = (String) row[0];
            counts.put(status, new long[]{((Number) row[1]).longValue()});
            sums.put(status, toBigDecimal(row[2]));
        }
        long total = counts.values().stream().mapToLong(c -> c[0]).sum();

        // 2. 7 ngày gần nhất (kể cả ngày không có lịch)
        LocalDate from = today.minusDays(6);
        Map<LocalDate, Object[]> daily = new HashMap<>();
        for (Object[] row : appointmentRepository.aggregateDaily(from, today, branchId)) {
            daily.put((LocalDate) row[0], row);
        }
        List<DashboardStatsResponse.DailyStat> last7 = new ArrayList<>();
        long maxCount = 1;
        for (int i = 0; i < 7; i++) {
            LocalDate d = from.plusDays(i);
            Object[] row = daily.get(d);
            long c = row == null ? 0 : ((Number) row[1]).longValue();
            maxCount = Math.max(maxCount, c);
            last7.add(DashboardStatsResponse.DailyStat.builder()
                    .date(d.toString())
                    .label(d.format(LABEL_FMT))
                    .count(c)
                    .revenue(row == null ? BigDecimal.ZERO : toBigDecimal(row[2]))
                    .build());
        }
        for (DashboardStatsResponse.DailyStat s : last7) {
            s.setHeightPercent(s.getCount() == 0 ? 8
                    : Math.max(18, (int) Math.round((double) s.getCount() / maxCount * 100)));
        }

        // 3. Top dịch vụ
        List<DashboardStatsResponse.TopService> top = appointmentRepository
                .topServices(branchId, PageRequest.of(0, 5)).stream()
                .map(r -> DashboardStatsResponse.TopService.builder()
                        .name((String) r[0])
                        .count(((Number) r[1]).longValue())
                        .revenue(toBigDecimal(r[2]))
                        .build())
                .toList();

        // 4. Danh sách nhanh
        List<AppointmentResponse> todayList = appointmentService
                .searchAppointments(null, "", branchId, today, PageRequest.of(0, 50)).getContent().stream()
                .filter(a -> !"CANCELLED".equals(a.getStatus()))
                .sorted(Comparator.comparing(AppointmentResponse::getStartTime))
                .limit(6)
                .toList();
        List<AppointmentResponse> pendingList = appointmentService
                .searchAppointments(null, "PENDING", branchId, null, PageRequest.of(0, 5)).getContent();

        return DashboardStatsResponse.builder()
                .totalAppointments(total)
                .pendingCount(countOf(counts, "PENDING"))
                .confirmedCount(countOf(counts, "CONFIRMED"))
                .completedCount(countOf(counts, "COMPLETED"))
                .cancelledCount(countOf(counts, "CANCELLED"))
                .totalRevenue(sums.getOrDefault("COMPLETED", BigDecimal.ZERO))
                .estimatedRevenue(sums.getOrDefault("CONFIRMED", BigDecimal.ZERO))
                .activeBranchesCount(branchRepository.findByActiveTrue().size())
                .activeServicesCount(serviceRepository.findByStatus("ACTIVE").size())
                .todayAppointments(todayList)
                .pendingAppointments(pendingList)
                .last7DaysStats(last7)
                .topServices(top)
                .build();
    }

    private long countOf(Map<String, long[]> counts, String status) {
        long[] c = counts.get(status);
        return c == null ? 0 : c[0];
    }

    private BigDecimal toBigDecimal(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal bd) return bd;
        return new BigDecimal(o.toString());
    }
}
