package com.spa.spabookingservice.service;

import com.spa.spabookingservice.dto.appointment.AppointmentRequest;
import com.spa.spabookingservice.dto.appointment.AppointmentResponse;
import com.spa.spabookingservice.entity.BranchEntity;
import com.spa.spabookingservice.entity.ServiceEntity;
import com.spa.spabookingservice.exception.AppException;
import com.spa.spabookingservice.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;

/** Chi nhánh có 2 KTV -> cùng một khung giờ chỉ nhận tối đa 2 lịch khi khách không chọn KTV. */
class AppointmentAutoAssignTest extends AbstractIntegrationTest {

    @Autowired
    private AppointmentService appointmentService;

    @Test
    void shouldRejectBookingWhenAllStaffAreBusy() {
        BranchEntity branch = createBranch();
        ServiceEntity service = createService(60);
        createStaff(branch);
        createStaff(branch);

        AppointmentRequest request = new AppointmentRequest();
        request.setBranchId(branch.getId());
        request.setServiceId(service.getId());
        request.setAppointmentDate(LocalDate.now().plusDays(2));
        request.setStartTime(LocalTime.of(14, 0));

        AppointmentResponse first = appointmentService.createAppointment(createCustomer().getEmail(), request);
        AppointmentResponse second = appointmentService.createAppointment(createCustomer().getEmail(), request);

        assertNotNull(first.getStaffId());
        assertNotNull(second.getStaffId());
        assertNotEquals(first.getStaffId(), second.getStaffId());

        String thirdCustomer = createCustomer().getEmail();
        assertThrows(AppException.class, () -> appointmentService.createAppointment(thirdCustomer, request));
    }
}
