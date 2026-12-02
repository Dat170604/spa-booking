package com.spa.spabookingservice.dto.appointment;

import lombok.Builder;
import lombok.Data;

import java.time.LocalTime;

/** Chỉ trả khung giờ bận, KHÔNG lộ thông tin khách hàng. */
@Data
@Builder
public class BusySlotResponse {
    private LocalTime startTime;
    private LocalTime endTime;
    private String status; // PENDING, CONFIRMED, COMPLETED, LEAVE, OFF (ngoài giờ làm việc)
}
