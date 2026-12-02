package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.dto.staff.StaffLeaveRequest;
import com.spa.spabookingservice.dto.staff.StaffLeaveResponse;
import com.spa.spabookingservice.entity.StaffLeaveEntity;
import com.spa.spabookingservice.entity.UserEntity;
import com.spa.spabookingservice.exception.AppException;
import com.spa.spabookingservice.exception.ErrorCode;
import com.spa.spabookingservice.repository.AppointmentRepository;
import com.spa.spabookingservice.repository.StaffLeaveRepository;
import com.spa.spabookingservice.repository.UserRepository;
import com.spa.spabookingservice.service.NotificationService;
import com.spa.spabookingservice.service.StaffLeaveService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StaffLeaveServiceImpl implements StaffLeaveService {

    private final StaffLeaveRepository staffLeaveRepository;
    private final UserRepository userRepository;
    private final AppointmentRepository appointmentRepository;
    private final NotificationService notificationService;

    @Override
    @Transactional
    public StaffLeaveResponse createLeave(String callerEmail, boolean isAdmin, StaffLeaveRequest req) {
        UserEntity caller = userRepository.findByEmail(callerEmail)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));

        UserEntity targetStaff = caller;
        if (isAdmin && req.getStaffId() != null) {
            targetStaff = userRepository.findById(req.getStaffId())
                    .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy kỹ thuật viên"));
        }

        if (req.getLeaveDate().isBefore(LocalDate.now())) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Không thể xin nghỉ cho ngày đã qua!");
        }

        if (!req.isFullDay()) {
            if (req.getStartTime() == null || req.getEndTime() == null || !req.getEndTime().isAfter(req.getStartTime())) {
                throw new AppException(ErrorCode.BAD_REQUEST, "Giờ kết thúc nghỉ phải sau giờ bắt đầu!");
            }
        }

        LocalTime checkStart = req.isFullDay() ? LocalTime.MIN : req.getStartTime();
        LocalTime checkEnd = req.isFullDay() ? LocalTime.MAX : req.getEndTime();

        if (staffLeaveRepository.existsLeaveOverlap(targetStaff.getId(), req.getLeaveDate(), req.isFullDay(), checkStart, checkEnd)) {
            throw new AppException(ErrorCode.CONFLICT, "Đã có đơn nghỉ phép trùng thời gian này!");
        }

        if (appointmentRepository.existsStaffConflict(targetStaff.getId(), req.getLeaveDate(), checkStart, checkEnd)) {
            throw new AppException(ErrorCode.CONFLICT,
                    "Kỹ thuật viên đã có lịch hẹn với khách trong thời gian này, vui lòng chuyển lịch trước khi báo nghỉ!");
        }

        StaffLeaveEntity saved = staffLeaveRepository.save(StaffLeaveEntity.builder()
                .staff(targetStaff)
                .leaveDate(req.getLeaveDate())
                .fullDay(req.isFullDay())
                .startTime(req.isFullDay() ? null : req.getStartTime())
                .endTime(req.isFullDay() ? null : req.getEndTime())
                .reason(req.getReason())
                .status(isAdmin ? "APPROVED" : "PENDING")
                .build());

        if (!isAdmin) {
            notificationService.sendToAllAdmins(
                    "Đơn xin nghỉ phép mới",
                    targetStaff.getFullName() + " vừa gửi đơn xin nghỉ ngày " + req.getLeaveDate(),
                    "LEAVE_REQUEST",
                    "/admin/staff-leaves"
            );
        } else if (!targetStaff.getId().equals(caller.getId())) {
            // Admin xếp lịch nghỉ hộ -> báo cho KTV
            notificationService.sendToUser(
                    targetStaff.getEmail(),
                    "Quản lý đã xếp lịch nghỉ cho bạn",
                    "Bạn được xếp nghỉ ngày " + req.getLeaveDate() + ".",
                    "LEAVE_STATUS",
                    "/staff/leaves"
            );
        }

        return toResponse(saved);
    }

    @Override
    @Transactional
    public StaffLeaveResponse updateStatus(Long leaveId, String status) {
        StaffLeaveEntity entity = staffLeaveRepository.findById(leaveId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn nghỉ phép"));

        String newStatus = status == null ? "" : status.toUpperCase();
        if (!"APPROVED".equals(newStatus) && !"REJECTED".equals(newStatus)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Trạng thái chỉ có thể là APPROVED hoặc REJECTED");
        }
        if (!"PENDING".equals(entity.getStatus())) {
            throw new AppException(ErrorCode.CONFLICT, "Đơn nghỉ phép này đã được xử lý trước đó");
        }

        if ("APPROVED".equals(newStatus)) {
            LocalTime start = entity.isFullDay() ? LocalTime.MIN : entity.getStartTime();
            LocalTime end = entity.isFullDay() ? LocalTime.MAX : entity.getEndTime();
            if (appointmentRepository.existsStaffConflict(entity.getStaff().getId(), entity.getLeaveDate(), start, end)) {
                throw new AppException(ErrorCode.CONFLICT,
                        "Kỹ thuật viên đã có lịch hẹn với khách trong thời gian này, không thể duyệt nghỉ!");
            }
        }

        entity.setStatus(newStatus);
        StaffLeaveEntity saved = staffLeaveRepository.save(entity);

        String statusText = "APPROVED".equals(newStatus) ? "được phê duyệt" : "bị từ chối";
        notificationService.sendToUser(
                entity.getStaff().getEmail(),
                "Cập nhật đơn nghỉ phép",
                "Đơn xin nghỉ ngày " + entity.getLeaveDate() + " của bạn đã " + statusText + ".",
                "LEAVE_STATUS",
                "/staff/leaves"
        );

        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<StaffLeaveResponse> getMyLeaves(String email) {
        UserEntity staff = userRepository.findByEmail(email)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));
        return staffLeaveRepository.findByStaffIdOrderByLeaveDateDesc(staff.getId())
                .stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StaffLeaveResponse> getAllLeaves(Long branchId) {
        return staffLeaveRepository.findAllByBranch(branchId)
                .stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional
    public void deleteLeave(Long leaveId, String callerEmail, boolean isAdmin) {
        StaffLeaveEntity entity = staffLeaveRepository.findById(leaveId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy đơn nghỉ phép"));

        if (!isAdmin) {
            if (!entity.getStaff().getEmail().equalsIgnoreCase(callerEmail)) {
                throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền xóa đơn của người khác");
            }
            if (!"PENDING".equals(entity.getStatus())) {
                throw new AppException(ErrorCode.BAD_REQUEST, "Chỉ có thể hủy đơn đang chờ duyệt");
            }
        }
        staffLeaveRepository.delete(entity);
    }

    private StaffLeaveResponse toResponse(StaffLeaveEntity e) {
        return StaffLeaveResponse.builder()
                .id(e.getId())
                .staffId(e.getStaff().getId())
                .staffName(e.getStaff().getFullName())
                .branchName(e.getStaff().getBranch() != null ? e.getStaff().getBranch().getName() : null)
                .leaveDate(e.getLeaveDate())
                .fullDay(e.isFullDay())
                .startTime(e.getStartTime())
                .endTime(e.getEndTime())
                .reason(e.getReason())
                .status(e.getStatus())
                .build();
    }
}