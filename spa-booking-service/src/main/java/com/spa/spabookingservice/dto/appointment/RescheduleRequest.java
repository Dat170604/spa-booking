package com.spa.spabookingservice.dto.appointment;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
public class RescheduleRequest {

    @NotNull(message = "Vui lòng chọn ngày hẹn mới")
    private LocalDate appointmentDate;

    @NotNull(message = "Vui lòng chọn giờ bắt đầu mới")
    private LocalTime startTime;
}
