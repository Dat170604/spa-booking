package com.spa.spabookingservice.service;

import com.spa.spabookingservice.dto.appointment.AppointmentRequest;
import com.spa.spabookingservice.entity.BranchEntity;
import com.spa.spabookingservice.entity.ServiceEntity;
import com.spa.spabookingservice.entity.UserEntity;
import com.spa.spabookingservice.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppointmentConcurrencyTest extends AbstractIntegrationTest {

    @Autowired
    private AppointmentService appointmentService;

    @Test
    void shouldAllowOnlyOneBookingWhenConcurrentRequestsTargetSameStaff() throws InterruptedException {
        BranchEntity branch = createBranch();
        ServiceEntity service = createService(60);
        UserEntity staff = createStaff(branch);
        int threadCount = 10;
        List<String> emails = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) emails.add(createCustomer().getEmail());

        AppointmentRequest request = new AppointmentRequest();
        request.setBranchId(branch.getId());
        request.setServiceId(service.getId());
        request.setStaffId(staff.getId());
        request.setAppointmentDate(LocalDate.now().plusDays(2));
        request.setStartTime(LocalTime.of(10, 0));

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch done = new CountDownLatch(threadCount);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();

        for (String email : emails) {
            executor.submit(() -> {
                try {
                    appointmentService.createAppointment(email, request);
                    success.incrementAndGet();
                } catch (Exception e) {
                    failed.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }
        done.await();
        executor.shutdown();

        assertEquals(1, success.get());
        assertEquals(threadCount - 1, failed.get());
    }
}
