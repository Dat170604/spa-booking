package com.spa.spabookingservice.controller;

import com.spa.spabookingservice.dto.appointment.AvailableSlotResponse;
import com.spa.spabookingservice.service.AvailabilityService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/availability")
@RequiredArgsConstructor
public class AvailabilityController {

    private final AvailabilityService availabilityService;

    /**
     * Khung giờ trống của một chi nhánh trong một ngày (yêu cầu đăng nhập, như trang đặt lịch).
     * GET /api/v1/availability/slots?branchId=1&date=2026-12-05&serviceIds=3,4[&staffId=7][&excludeAppointmentId=88]
     */
    @GetMapping("/slots")
    public ResponseEntity<List<AvailableSlotResponse>> getSlots(
            @RequestParam Long branchId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) List<Long> serviceIds,
            @RequestParam(required = false) Integer durationMinutes,
            @RequestParam(required = false) Long staffId,
            @RequestParam(required = false) Long excludeAppointmentId
    ) {
        return ResponseEntity.ok(availabilityService.getSlots(
                branchId, date, serviceIds, durationMinutes, staffId, excludeAppointmentId));
    }
}
