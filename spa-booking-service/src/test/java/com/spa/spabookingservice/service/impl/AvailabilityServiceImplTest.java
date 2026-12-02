package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.dto.appointment.AvailableSlotResponse;
import com.spa.spabookingservice.entity.*;
import com.spa.spabookingservice.exception.AppException;
import com.spa.spabookingservice.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AvailabilityServiceImplTest {

    @Mock private BranchRepository branchRepository;
    @Mock private ServiceRepository serviceRepository;
    @Mock private UserRepository userRepository;
    @Mock private AppointmentRepository appointmentRepository;
    @Mock private StaffLeaveRepository staffLeaveRepository;
    @Mock private StaffWorkHourRepository workHourRepository;

    @InjectMocks
    private AvailabilityServiceImpl availabilityService;

    private BranchEntity branch;
    private ServiceEntity service;
    private UserEntity staff;
    private final LocalDate futureDate = LocalDate.now().plusDays(3);

    @BeforeEach
    void setUp() {
        branch = BranchEntity.builder().id(10L).name("Q1").active(true)
                .openTime(LocalTime.of(8, 0)).closeTime(LocalTime.of(21, 0)).build();
        service = ServiceEntity.builder().id(100L).name("Massage").price(new BigDecimal("500000"))
                .durationMinutes(60).build();
        staff = UserEntity.builder().id(2L).fullName("KTV Lan").email("lan@spa.com").build();

        when(branchRepository.findById(10L)).thenReturn(Optional.of(branch));
    }

    private AvailableSlotResponse find(List<AvailableSlotResponse> slots, String time) {
        return slots.stream().filter(s -> s.getTime().equals(time)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("1. Sinh khung 30 phút trong giờ chi nhánh; khung cuối vừa đủ thời lượng dịch vụ")
    void slotsRespectBranchHoursAndDuration() {
        when(serviceRepository.findAllById(List.of(100L))).thenReturn(List.of(service));
        when(userRepository.findActiveStaffByBranchId(10L)).thenReturn(List.of(staff));

        List<AvailableSlotResponse> slots = availabilityService.getSlots(10L, futureDate, List.of(100L), null, null, null);

        assertEquals("08:00", slots.get(0).getTime());
        assertEquals("20:00", slots.get(slots.size() - 1).getTime()); // 20:00 + 60' = 21:00
        assertTrue(find(slots, "10:00").isAvailable());
        assertEquals(1, find(slots, "10:00").getFreeStaff());
    }

    @Test
    @DisplayName("2. Chi nhánh có 1 KTV đã có lịch 10:00-11:00 -> các khung chồng lấn bị đánh dấu FULL")
    void overlappingAppointmentMakesSlotsFull() {
        when(serviceRepository.findAllById(List.of(100L))).thenReturn(List.of(service));
        when(userRepository.findActiveStaffByBranchId(10L)).thenReturn(List.of(staff));
        AppointmentEntity existing = AppointmentEntity.builder().id(1L)
                .startTime(LocalTime.of(10, 0)).endTime(LocalTime.of(11, 0)).build();
        when(appointmentRepository.findActiveAppointmentsByStaffAndDate(2L, futureDate)).thenReturn(List.of(existing));

        List<AvailableSlotResponse> slots = availabilityService.getSlots(10L, futureDate, List.of(100L), null, null, null);

        assertTrue(find(slots, "09:00").isAvailable());   // 09:00-10:00 không chồng
        assertFalse(find(slots, "09:30").isAvailable());  // 09:30-10:30 chồng
        assertEquals("FULL", find(slots, "09:30").getReason());
        assertFalse(find(slots, "10:00").isAvailable());
        assertFalse(find(slots, "10:30").isAvailable());
        assertTrue(find(slots, "11:00").isAvailable());   // 11:00-12:00 không chồng
    }

    @Test
    @DisplayName("3. Đổi lịch: bỏ qua chính lịch đang đổi nên khung cũ vẫn trống")
    void excludeAppointmentIgnoresItself() {
        when(serviceRepository.findAllById(List.of(100L))).thenReturn(List.of(service));
        when(userRepository.findActiveStaffByBranchId(10L)).thenReturn(List.of(staff));
        AppointmentEntity own = AppointmentEntity.builder().id(55L)
                .startTime(LocalTime.of(10, 0)).endTime(LocalTime.of(11, 0)).build();
        when(appointmentRepository.findActiveAppointmentsByStaffAndDate(2L, futureDate)).thenReturn(List.of(own));

        List<AvailableSlotResponse> slots = availabilityService.getSlots(10L, futureDate, List.of(100L), null, null, 55L);

        assertTrue(find(slots, "10:00").isAvailable());
    }

    @Test
    @DisplayName("4. KTV cụ thể làm Thứ 2 09:00-12:00 -> ngoài ca trả STAFF_OFF, trong ca còn trống")
    void staffWorkHoursAreApplied() {
        LocalDate monday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(1);
        when(serviceRepository.findAllById(List.of(100L))).thenReturn(List.of(service));
        when(userRepository.findById(2L)).thenReturn(Optional.of(staff));
        StaffWorkHourEntity row = StaffWorkHourEntity.builder().dayOfWeek(1)
                .startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(12, 0)).build();
        when(workHourRepository.findByStaffIdOrderByDayOfWeekAsc(2L)).thenReturn(List.of(row));

        List<AvailableSlotResponse> slots = availabilityService.getSlots(10L, monday, List.of(100L), null, 2L, null);

        assertEquals("STAFF_OFF", find(slots, "08:00").getReason());
        assertTrue(find(slots, "09:00").isAvailable());
        assertTrue(find(slots, "11:00").isAvailable());     // 11:00-12:00 vừa khít ca
        assertEquals("STAFF_OFF", find(slots, "11:30").getReason()); // vượt 12:00
    }

    @Test
    @DisplayName("5. Chi nhánh chưa có KTV -> mọi khung NO_STAFF")
    void noStaffInBranch() {
        when(serviceRepository.findAllById(List.of(100L))).thenReturn(List.of(service));
        when(userRepository.findActiveStaffByBranchId(10L)).thenReturn(List.of());

        List<AvailableSlotResponse> slots = availabilityService.getSlots(10L, futureDate, List.of(100L), null, null, null);

        assertTrue(slots.stream().noneMatch(AvailableSlotResponse::isAvailable));
        assertEquals("NO_STAFF", slots.get(0).getReason());
    }

    @Test
    @DisplayName("6. Ngày đã qua -> mọi khung PAST, không cần tải dữ liệu KTV")
    void pastDayIsAllPast() {
        LocalDate yesterday = LocalDate.now().minusDays(1);

        List<AvailableSlotResponse> slots = availabilityService.getSlots(10L, yesterday, null, 60, null, null);

        assertTrue(slots.stream().allMatch(s -> "PAST".equals(s.getReason())));
        verifyNoInteractions(userRepository, appointmentRepository);
    }

    @Test
    @DisplayName("7. Thời lượng không hợp lệ -> BAD_REQUEST")
    void invalidDurationRejected() {
        assertThrows(AppException.class,
                () -> availabilityService.getSlots(10L, futureDate, null, -5, null, null));
    }
}
