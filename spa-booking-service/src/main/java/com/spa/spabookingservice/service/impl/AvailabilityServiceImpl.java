package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.dto.appointment.AvailableSlotResponse;
import com.spa.spabookingservice.entity.*;
import com.spa.spabookingservice.exception.AppException;
import com.spa.spabookingservice.exception.ErrorCode;
import com.spa.spabookingservice.repository.*;
import com.spa.spabookingservice.service.AvailabilityService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Tính toàn bộ khung giờ trống của một ngày chỉ với vài truy vấn cho MỖI KTV (không phải mỗi khung giờ),
 * rồi đối chiếu trong bộ nhớ. Dùng đúng cùng quy tắc với AppointmentServiceImpl:
 * giờ chi nhánh, đặt trước tối thiểu 30 phút, giờ làm việc KTV, lịch đã có, nghỉ phép đã duyệt.
 * Kết quả chỉ mang tính gợi ý hiển thị; lúc đặt thật vẫn kiểm tra lại dưới khóa Redis.
 */
@Service
@RequiredArgsConstructor
public class AvailabilityServiceImpl implements AvailabilityService {

    private static final int STEP_MINUTES = 30;
    private static final int MIN_LEAD_MINUTES = 30;
    private static final int DEFAULT_DURATION_MINUTES = 30;
    private static final int MAX_DURATION_MINUTES = 12 * 60;
    private static final LocalTime DEFAULT_OPEN = LocalTime.of(8, 0);
    private static final LocalTime DEFAULT_CLOSE = LocalTime.of(21, 0);

    private final BranchRepository branchRepository;
    private final ServiceRepository serviceRepository;
    private final UserRepository userRepository;
    private final AppointmentRepository appointmentRepository;
    private final StaffLeaveRepository staffLeaveRepository;
    private final StaffWorkHourRepository workHourRepository;

    /** Dữ liệu của 1 KTV trong 1 ngày, tải một lần. */
    private record StaffDay(
            Long staffId,
            boolean hasWorkConfig,
            StaffWorkHourEntity todayRow,           // null nếu đã cấu hình nhưng hôm đó nghỉ
            List<AppointmentEntity> appointments,
            List<StaffLeaveEntity> leaves
    ) {}

    @Override
    @Transactional(readOnly = true)
    public List<AvailableSlotResponse> getSlots(Long branchId, LocalDate date, List<Long> serviceIds,
                                                Integer durationMinutes, Long staffId, Long excludeAppointmentId) {
        BranchEntity branch = branchRepository.findById(branchId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Chi nhánh không tồn tại"));
        if (!branch.isActive() || branch.isDeleted()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Chi nhánh hiện đang tạm ngừng hoạt động");
        }

        int duration = resolveDuration(serviceIds, durationMinutes);

        int openMin = toMinutes(branch.getOpenTime() != null ? branch.getOpenTime() : DEFAULT_OPEN);
        int closeMin = toMinutes(branch.getCloseTime() != null ? branch.getCloseTime() : DEFAULT_CLOSE);

        // Ngày đã qua: mọi khung đều "PAST", khỏi tải dữ liệu KTV
        boolean pastDay = date.isBefore(LocalDate.now());

        List<UserEntity> staffList = List.of();
        List<StaffDay> days = List.of();
        if (!pastDay) {
            staffList = loadStaff(branchId, staffId);
            days = new ArrayList<>();
            for (UserEntity s : staffList) {
                days.add(loadStaffDay(s.getId(), date));
            }
        }

        LocalDateTime earliest = LocalDateTime.now().plusMinutes(MIN_LEAD_MINUTES);
        List<AvailableSlotResponse> result = new ArrayList<>();

        for (int m = openMin; m + duration <= closeMin; m += STEP_MINUTES) {
            LocalTime start = toTime(m);
            LocalTime end = toTime(m + duration);

            if (pastDay || LocalDateTime.of(date, start).isBefore(earliest)) {
                result.add(slot(start, false, "PAST", null));
                continue;
            }

            if (staffId != null) {
                // KTV cụ thể -> báo đúng lý do để giao diện hiển thị
                String block = blockReason(days.get(0), start, end, excludeAppointmentId);
                result.add(slot(start, block == null, block == null ? null : "STAFF_" + block, null));
            } else {
                if (days.isEmpty()) {
                    result.add(slot(start, false, "NO_STAFF", 0));
                    continue;
                }
                int free = 0;
                for (StaffDay d : days) {
                    if (blockReason(d, start, end, excludeAppointmentId) == null) free++;
                }
                result.add(slot(start, free > 0, free > 0 ? null : "FULL", free));
            }
        }
        return result;
    }

    // ==================== Nạp dữ liệu ====================

    private int resolveDuration(List<Long> serviceIds, Integer durationMinutes) {
        if (serviceIds != null && !serviceIds.isEmpty()) {
            List<ServiceEntity> services = serviceRepository.findAllById(serviceIds);
            if (services.isEmpty()) {
                throw new AppException(ErrorCode.NOT_FOUND, "Dịch vụ không tồn tại");
            }
            return Math.min(MAX_DURATION_MINUTES,
                    services.stream().mapToInt(ServiceEntity::getDurationMinutes).sum());
        }
        if (durationMinutes == null) {
            return DEFAULT_DURATION_MINUTES;
        }
        if (durationMinutes <= 0 || durationMinutes > MAX_DURATION_MINUTES) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Thời lượng không hợp lệ");
        }
        return durationMinutes;
    }

    private List<UserEntity> loadStaff(Long branchId, Long staffId) {
        if (staffId != null) {
            UserEntity staff = userRepository.findById(staffId)
                    .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Kỹ thuật viên không tồn tại"));
            return List.of(staff);
        }
        return userRepository.findActiveStaffByBranchId(branchId);
    }

    private StaffDay loadStaffDay(Long staffId, LocalDate date) {
        List<StaffWorkHourEntity> hours = workHourRepository.findByStaffIdOrderByDayOfWeekAsc(staffId);
        int dow = date.getDayOfWeek().getValue();
        StaffWorkHourEntity today = hours.stream()
                .filter(h -> h.getDayOfWeek() == dow)
                .findFirst()
                .orElse(null);

        return new StaffDay(
                staffId,
                !hours.isEmpty(),
                today,
                appointmentRepository.findActiveAppointmentsByStaffAndDate(staffId, date),
                staffLeaveRepository.findByStaffIdAndLeaveDateAndStatus(staffId, date, "APPROVED")
        );
    }

    // ==================== Quy tắc ====================

    /** null = KTV rảnh; ngược lại trả "OFF" | "BUSY" | "LEAVE". */
    private String blockReason(StaffDay d, LocalTime start, LocalTime end, Long excludeAppointmentId) {
        if (d.hasWorkConfig()) {
            StaffWorkHourEntity row = d.todayRow();
            if (row == null || row.getStartTime().isAfter(start) || row.getEndTime().isBefore(end)) {
                return "OFF";
            }
        }
        for (AppointmentEntity a : d.appointments()) {
            if (excludeAppointmentId != null && excludeAppointmentId.equals(a.getId())) continue;
            if (a.getStartTime().isBefore(end) && a.getEndTime().isAfter(start)) {
                return "BUSY";
            }
        }
        for (StaffLeaveEntity l : d.leaves()) {
            if (l.isFullDay() || (l.getStartTime().isBefore(end) && l.getEndTime().isAfter(start))) {
                return "LEAVE";
            }
        }
        return null;
    }

    private AvailableSlotResponse slot(LocalTime start, boolean available, String reason, Integer freeStaff) {
        return AvailableSlotResponse.builder()
                .time(String.format("%02d:%02d", start.getHour(), start.getMinute()))
                .available(available)
                .reason(reason)
                .freeStaff(freeStaff)
                .build();
    }

    private int toMinutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }

    private LocalTime toTime(int minutes) {
        return LocalTime.of(minutes / 60, minutes % 60);
    }
}
