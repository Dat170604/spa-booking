package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.dto.staff.WorkHourItem;
import com.spa.spabookingservice.entity.StaffWorkHourEntity;
import com.spa.spabookingservice.entity.UserEntity;
import com.spa.spabookingservice.exception.AppException;
import com.spa.spabookingservice.exception.ErrorCode;
import com.spa.spabookingservice.repository.StaffWorkHourRepository;
import com.spa.spabookingservice.repository.UserRepository;
import com.spa.spabookingservice.service.NotificationService;
import com.spa.spabookingservice.service.StaffWorkHourService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class StaffWorkHourServiceImpl implements StaffWorkHourService {

    private final StaffWorkHourRepository workHourRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    @Override
    @Transactional(readOnly = true)
    public List<WorkHourItem> getByStaff(Long staffId) {
        return workHourRepository.findByStaffIdOrderByDayOfWeekAsc(staffId).stream()
                .map(this::toItem)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<WorkHourItem> getMy(String email) {
        UserEntity staff = userRepository.findByEmail(email)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
        return getByStaff(staff.getId());
    }

    @Override
    @Transactional
    public List<WorkHourItem> replace(Long staffId, List<WorkHourItem> items) {
        UserEntity staff = userRepository.findById(staffId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy kỹ thuật viên"));

        boolean isStaff = staff.getRoles().stream().anyMatch(r -> "ROLE_STAFF".equals(r.getName()));
        if (!isStaff) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Tài khoản này không phải kỹ thuật viên");
        }

        List<WorkHourItem> safeItems = items == null ? List.of() : items;
        Set<Integer> seenDays = new HashSet<>();
        for (WorkHourItem item : safeItems) {
            if (!item.getEndTime().isAfter(item.getStartTime())) {
                throw new AppException(ErrorCode.BAD_REQUEST, "Giờ kết thúc phải sau giờ bắt đầu (thứ " + item.getDayOfWeek() + ")");
            }
            if (!seenDays.add(item.getDayOfWeek())) {
                throw new AppException(ErrorCode.BAD_REQUEST, "Mỗi ngày chỉ được khai báo một ca làm việc");
            }
        }

        workHourRepository.deleteByStaffId(staffId);
        workHourRepository.flush(); // xóa xong mới insert để không vướng UNIQUE(staff_id, day_of_week)

        List<StaffWorkHourEntity> saved = workHourRepository.saveAll(safeItems.stream()
                .map(i -> StaffWorkHourEntity.builder()
                        .staff(staff)
                        .dayOfWeek(i.getDayOfWeek())
                        .startTime(i.getStartTime())
                        .endTime(i.getEndTime())
                        .build())
                .toList());

        notificationService.sendToUser(
                staff.getEmail(),
                "Giờ làm việc đã được cập nhật",
                "Quản lý vừa cập nhật lịch làm việc hằng tuần của bạn.",
                "BOOKING_STATUS",
                "/staff/my-schedule"
        );

        return saved.stream().map(this::toItem)
                .sorted((a, b) -> a.getDayOfWeek().compareTo(b.getDayOfWeek()))
                .toList();
    }

    private WorkHourItem toItem(StaffWorkHourEntity e) {
        return WorkHourItem.builder()
                .dayOfWeek(e.getDayOfWeek())
                .startTime(e.getStartTime())
                .endTime(e.getEndTime())
                .build();
    }
}
