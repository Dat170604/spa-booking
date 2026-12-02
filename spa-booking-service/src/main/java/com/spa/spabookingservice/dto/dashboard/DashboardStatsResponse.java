package com.spa.spabookingservice.dto.dashboard;

import com.spa.spabookingservice.dto.appointment.AppointmentResponse;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** Tên trường khớp với dashboard.component.ts hiện tại nên template HTML không cần đổi. */
@Data
@Builder
public class DashboardStatsResponse {
    private long totalAppointments;
    private long pendingCount;
    private long confirmedCount;
    private long completedCount;
    private long cancelledCount;

    private BigDecimal totalRevenue;      // doanh thu các lịch COMPLETED
    private BigDecimal estimatedRevenue;  // doanh thu dự kiến các lịch CONFIRMED

    private long activeBranchesCount;
    private long activeServicesCount;

    private List<AppointmentResponse> todayAppointments;
    private List<AppointmentResponse> pendingAppointments;
    private List<DailyStat> last7DaysStats;
    private List<TopService> topServices;

    @Data
    @Builder
    public static class DailyStat {
        private String date;   // yyyy-MM-dd
        private String label;  // dd/MM
        private long count;
        private BigDecimal revenue;
        private int heightPercent;
    }

    @Data
    @Builder
    public static class TopService {
        private String name;
        private long count;
        private BigDecimal revenue;
    }
}
