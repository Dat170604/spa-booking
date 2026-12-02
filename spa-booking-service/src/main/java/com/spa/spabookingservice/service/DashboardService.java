package com.spa.spabookingservice.service;

import com.spa.spabookingservice.dto.dashboard.DashboardStatsResponse;

public interface DashboardService {
    DashboardStatsResponse getStats(Long branchId);
}
