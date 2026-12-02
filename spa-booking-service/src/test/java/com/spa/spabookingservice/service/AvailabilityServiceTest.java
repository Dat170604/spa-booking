package com.spa.spabookingservice.service;

import com.spa.spabookingservice.dto.appointment.AppointmentRequest;
import com.spa.spabookingservice.dto.appointment.AvailableSlotResponse;
import com.spa.spabookingservice.entity.BranchEntity;
import com.spa.spabookingservice.entity.ServiceEntity;
import com.spa.spabookingservice.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** API khung trống phải khớp với kết quả đặt lịch thật trên Postgres + Redis. */
class AvailabilityServiceTest extends AbstractIntegrationTest {

    @Autowired private AppointmentService appointmentService;
    @Autowired private AvailabilityService availabilityService;

    @Test
    void slotBecomesFullAfterTheOnlyStaffIsBooked() {
        BranchEntity branch = createBranch();
        ServiceEntity service = createService(60);
        createStaff(branch);
        LocalDate date = LocalDate.now().plusDays(2);

        AppointmentRequest request = new AppointmentRequest();
        request.setBranchId(branch.getId());
        request.setServiceId(service.getId());
        request.setAppointmentDate(date);
        request.setStartTime(LocalTime.of(10, 0));
        appointmentService.createAppointment(createCustomer().getEmail(), request);

        List<AvailableSlotResponse> slots = availabilityService
                .getSlots(branch.getId(), date, List.of(service.getId()), null, null, null);

        assertTrue(byTime(slots, "09:00").isAvailable());
        assertFalse(byTime(slots, "09:30").isAvailable());
        assertFalse(byTime(slots, "10:00").isAvailable());
        assertEquals("FULL", byTime(slots, "10:00").getReason());
        assertTrue(byTime(slots, "11:00").isAvailable());
    }

    private AvailableSlotResponse byTime(List<AvailableSlotResponse> slots, String time) {
        return slots.stream().filter(s -> s.getTime().equals(time)).findFirst().orElseThrow();
    }
}
