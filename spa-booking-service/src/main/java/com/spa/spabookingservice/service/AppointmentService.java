package com.spa.spabookingservice.service;

import com.spa.spabookingservice.dto.appointment.AppointmentRequest;
import com.spa.spabookingservice.dto.appointment.AppointmentResponse;
import com.spa.spabookingservice.dto.appointment.BusySlotResponse;
import com.spa.spabookingservice.dto.appointment.RescheduleRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDate;
import java.util.List;

public interface AppointmentService {
    AppointmentResponse createAppointment(String userEmail, AppointmentRequest request);
    Page<AppointmentResponse> getMyAppointments(String userEmail, Pageable pageable);
    AppointmentResponse cancelAppointment(String userEmail, Long appointmentId, String reason);
    AppointmentResponse rescheduleAppointment(String userEmail, Long appointmentId, RescheduleRequest request);
    Page<AppointmentResponse> searchAppointments(String keyword, String status, Long branchId, LocalDate date, Pageable pageable);
    AppointmentResponse getById(Long id);
    AppointmentResponse updateStatus(Long id, String status, String reason);
    AppointmentResponse completeByStaff(String staffEmail, Long appointmentId);
    AppointmentResponse assignStaff(Long id, Long staffId);
    List<BusySlotResponse> getStaffBusySlots(Long staffId, LocalDate date);
    Page<AppointmentResponse> getStaffSchedule(String staffEmail, String status, LocalDate date, Pageable pageable);
}
