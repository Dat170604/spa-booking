package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.dto.appointment.AppointmentRequest;
import com.spa.spabookingservice.dto.appointment.AppointmentResponse;
import com.spa.spabookingservice.dto.appointment.BusySlotResponse;
import com.spa.spabookingservice.dto.appointment.RescheduleRequest;
import com.spa.spabookingservice.entity.*;
import com.spa.spabookingservice.exception.AppException;
import com.spa.spabookingservice.exception.ErrorCode;
import com.spa.spabookingservice.repository.*;
import com.spa.spabookingservice.service.AppointmentService;
import com.spa.spabookingservice.service.EmailNotificationService;
import com.spa.spabookingservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AppointmentServiceImpl implements AppointmentService {

    /** State machine: trạng thái nào được phép chuyển sang trạng thái nào. */
    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            "PENDING", Set.of("CONFIRMED", "CANCELLED"),
            "CONFIRMED", Set.of("COMPLETED", "CANCELLED", "NO_SHOW"),
            "COMPLETED", Set.of(),
            "CANCELLED", Set.of(),
            "NO_SHOW", Set.of()
    );

    private static final DateTimeFormatter NOTE_FMT = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    private final AppointmentRepository appointmentRepository;
    private final UserRepository userRepository;
    private final BranchRepository branchRepository;
    private final ServiceRepository serviceRepository;
    private final StaffLeaveRepository staffLeaveRepository;
    private final RedissonClient redissonClient;
    private final TransactionTemplate transactionTemplate;
    private final EmailNotificationService emailNotificationService;
    private final NotificationService notificationService;
    private final StaffWorkHourRepository workHourRepository; // thêm cuối để khớp thứ tự constructor trong test

    // ====================================================================
    // Khóa phân tán: MỌI thao tác đặt / đổi / phân công đều khóa theo (chi nhánh, ngày)
    // để việc tự chọn KTV không bị race với việc đặt đích danh KTV.
    // ====================================================================
    private String branchDateLockKey(Long branchId, LocalDate date) {
        return String.format("lock:booking:branch:%d:date:%s", branchId, date);
    }

    @Override
    public AppointmentResponse createAppointment(String userEmail, AppointmentRequest request) {
        RLock lock = redissonClient.getLock(branchDateLockKey(request.getBranchId(), request.getAppointmentDate()));
        AppointmentEntity saved;

        try {
            boolean isLocked = lock.tryLock(5, 10, TimeUnit.SECONDS);
            if (!isLocked) {
                throw new AppException(ErrorCode.CONFLICT,
                        "Hệ thống đang xử lý lịch đặt cho khung giờ này, vui lòng thử lại sau vài giây!");
            }
            saved = transactionTemplate.execute(status -> executeCreateAppointment(userEmail, request));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Quá trình đặt lịch bị gián đoạn");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }

        if (saved == null) {
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Không thể tạo lịch hẹn, vui lòng thử lại!");
        }

        emailNotificationService.sendBookingCreatedEmail(saved);

        String combinedServiceNames = saved.getDetails().stream()
                .map(d -> d.getService().getName())
                .collect(Collectors.joining(", "));
        String timeInfo = saved.getStartTime().toString().substring(0, 5) + " ngày " + saved.getAppointmentDate();
        String customerName = saved.getCustomer().getFullName();

        notificationService.sendToAllAdmins(
                "Lịch hẹn mới từ khách hàng",
                String.format("Khách %s vừa đặt dịch vụ \"%s\" lúc %s.", customerName, combinedServiceNames, timeInfo),
                "BOOKING_CREATED",
                "/admin/dashboard"
        );

        UserEntity assignedStaff = getAssignedStaff(saved);
        if (assignedStaff != null) {
            notificationService.sendToUser(
                    assignedStaff.getEmail(),
                    "Bạn có lịch hẹn mới",
                    String.format("Khách %s đã đặt lịch dịch vụ \"%s\" với bạn lúc %s.", customerName, combinedServiceNames, timeInfo),
                    "BOOKING_CREATED",
                    "/staff"
            );
        }

        return mapToResponse(saved);
    }

    private AppointmentEntity executeCreateAppointment(String userEmail, AppointmentRequest request) {
        UserEntity customer = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy thông tin khách hàng"));

        BranchEntity branch = branchRepository.findById(request.getBranchId())
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Chi nhánh không tồn tại"));

        if (!branch.isActive() || branch.isDeleted()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Chi nhánh hiện đang tạm ngừng hoạt động");
        }

        List<Long> serviceIds = new ArrayList<>();
        if (request.getServiceIds() != null && !request.getServiceIds().isEmpty()) {
            serviceIds.addAll(request.getServiceIds());
        } else if (request.getServiceId() != null) {
            serviceIds.add(request.getServiceId());
        } else {
            throw new AppException(ErrorCode.BAD_REQUEST, "Vui lòng chọn ít nhất một dịch vụ");
        }

        List<ServiceEntity> selectedServices = serviceRepository.findAllById(serviceIds);
        if (selectedServices.isEmpty()) {
            throw new AppException(ErrorCode.NOT_FOUND, "Dịch vụ không tồn tại");
        }
        if (selectedServices.stream().anyMatch(s -> s.isDeleted()
                || (s.getStatus() != null && !"ACTIVE".equalsIgnoreCase(s.getStatus())))) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Có dịch vụ đang tạm ngưng, vui lòng chọn lại");
        }

        int totalMinutes = selectedServices.stream().mapToInt(ServiceEntity::getDurationMinutes).sum();
        BigDecimal totalAmount = selectedServices.stream()
                .map(ServiceEntity::getPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        LocalDate appointmentDate = request.getAppointmentDate();
        LocalTime startTime = request.getStartTime();
        LocalTime endTime = startTime.plusMinutes(totalMinutes);

        validateNotTooSoon(appointmentDate, startTime);
        validateBranchHours(branch, startTime, endTime);

        UserEntity staff;
        if (request.getStaffId() != null) {
            staff = userRepository.findById(request.getStaffId())
                    .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Kỹ thuật viên không tồn tại"));
            ensureStaffAvailable(staff.getId(), appointmentDate, startTime, endTime, null);
        } else {
            // Khách không chọn KTV -> hệ thống tự chọn KTV đang rảnh, hết người thì từ chối (không còn đặt vô hạn)
            staff = pickAvailableStaff(branch.getId(), appointmentDate, startTime, endTime, null);
            if (staff == null) {
                throw new AppException(ErrorCode.CONFLICT,
                        "Khung giờ này đã kín lịch (không còn kỹ thuật viên trống). Vui lòng chọn giờ khác!");
            }
        }

        AppointmentEntity appointment = AppointmentEntity.builder()
                .customer(customer)
                .branch(branch)
                .appointmentDate(appointmentDate)
                .startTime(startTime)
                .endTime(endTime)
                .totalAmount(totalAmount)
                .status("PENDING")
                .notes(request.getNotes())
                .build();

        UserEntity assignedStaff = staff;
        List<AppointmentDetailEntity> detailList = selectedServices.stream()
                .map(svc -> AppointmentDetailEntity.builder()
                        .appointment(appointment)
                        .service(svc)
                        .staff(assignedStaff)
                        .price(svc.getPrice())
                        .build())
                .collect(Collectors.toList());

        appointment.setDetails(detailList);
        return appointmentRepository.save(appointment);
    }

    // ==================== Kiểm tra thời gian / giờ làm việc / KTV rảnh ====================

    private void validateNotTooSoon(LocalDate date, LocalTime start) {
        if (LocalDateTime.of(date, start).isBefore(LocalDateTime.now().plusMinutes(30))) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Vui lòng chọn thời gian đặt lịch cách hiện tại ít nhất 30 phút!");
        }
    }

    private void validateBranchHours(BranchEntity branch, LocalTime start, LocalTime end) {
        if (branch.getOpenTime() != null && start.isBefore(branch.getOpenTime())) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Giờ đặt sớm hơn giờ mở cửa của chi nhánh (" + branch.getOpenTime() + ")");
        }
        if (branch.getCloseTime() != null && end.isAfter(branch.getCloseTime())) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Thời gian thực hiện vượt quá giờ đóng cửa (" + branch.getCloseTime() + ")");
        }
    }

    /** KTV chưa cấu hình giờ làm => làm theo giờ chi nhánh. Đã cấu hình => phải nằm trọn trong ca của ngày đó. */
    private boolean isStaffWorking(Long staffId, LocalDate date, LocalTime start, LocalTime end) {
        if (!workHourRepository.existsByStaffId(staffId)) {
            return true;
        }
        return workHourRepository.existsWorkingSlot(staffId, date.getDayOfWeek().getValue(), start, end);
    }

    private boolean hasConflict(Long staffId, LocalDate date, LocalTime start, LocalTime end, Long excludeAppointmentId) {
        return excludeAppointmentId == null
                ? appointmentRepository.existsStaffConflict(staffId, date, start, end)
                : appointmentRepository.existsStaffConflictExcluding(staffId, date, start, end, excludeAppointmentId);
    }

    /** Ném lỗi cụ thể nếu KTV không thể nhận lịch ở khung giờ này. */
    private void ensureStaffAvailable(Long staffId, LocalDate date, LocalTime start, LocalTime end, Long excludeAppointmentId) {
        if (!isStaffWorking(staffId, date, start, end)) {
            throw new AppException(ErrorCode.CONFLICT, "Kỹ thuật viên không làm việc trong khung giờ này. Vui lòng chọn giờ khác!");
        }
        if (hasConflict(staffId, date, start, end, excludeAppointmentId)) {
            throw new AppException(ErrorCode.CONFLICT, "Kỹ thuật viên này đã có lịch hẹn trong khung giờ bạn chọn!");
        }
        if (staffLeaveRepository.isStaffOnLeave(staffId, date, start, end)) {
            throw new AppException(ErrorCode.CONFLICT,
                    "Kỹ thuật viên đang nghỉ phép trong khung giờ này. Vui lòng chọn chuyên viên hoặc khung giờ khác!");
        }
    }

    private boolean isStaffAvailable(Long staffId, LocalDate date, LocalTime start, LocalTime end, Long excludeAppointmentId) {
        return isStaffWorking(staffId, date, start, end)
                && !hasConflict(staffId, date, start, end, excludeAppointmentId)
                && !staffLeaveRepository.isStaffOnLeave(staffId, date, start, end);
    }

    /** Chọn KTV rảnh của chi nhánh, ưu tiên người đang có ít lịch nhất trong ngày. Không có ai -> null. */
    private UserEntity pickAvailableStaff(Long branchId, LocalDate date, LocalTime start, LocalTime end, Long excludeAppointmentId) {
        return userRepository.findActiveStaffByBranchId(branchId).stream()
                .filter(s -> isStaffAvailable(s.getId(), date, start, end, excludeAppointmentId))
                .min(Comparator.comparingInt(s ->
                        appointmentRepository.findActiveAppointmentsByStaffAndDate(s.getId(), date).size()))
                .orElse(null);
    }

    // ==================== Danh sách / hủy / đổi lịch ====================

    @Override
    @Transactional(readOnly = true)
    public Page<AppointmentResponse> getMyAppointments(String userEmail, Pageable pageable) {
        UserEntity customer = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy người dùng"));

        return appointmentRepository
                .findByCustomerIdOrderByAppointmentDateDescStartTimeDesc(customer.getId(), pageable)
                .map(this::mapToResponse);
    }

    @Override
    @Transactional
    public AppointmentResponse cancelAppointment(String userEmail, Long appointmentId, String reason) {
        AppointmentEntity appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));

        if (!appointment.getCustomer().getEmail().equals(userEmail)) {
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền hủy lịch hẹn này");
        }

        if (!List.of("PENDING", "CONFIRMED").contains(appointment.getStatus())) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Chỉ có thể hủy lịch hẹn đang chờ xác nhận hoặc đã xác nhận");
        }

        LocalDateTime appointmentDateTime = LocalDateTime.of(
                appointment.getAppointmentDate(), appointment.getStartTime());
        if (LocalDateTime.now().plusHours(24).isAfter(appointmentDateTime)) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Bạn chỉ có thể hủy lịch hẹn trước thời gian thực hiện ít nhất 24 giờ. Vui lòng liên hệ hotline chi nhánh để được hỗ trợ!");
        }

        appointment.setStatus("CANCELLED");
        if (reason != null && !reason.isBlank()) {
            String oldNote = (appointment.getNotes() != null && !appointment.getNotes().isBlank())
                    ? appointment.getNotes() + " | " : "";
            appointment.setNotes(oldNote + "Khách hủy: " + reason.trim());
        }

        AppointmentEntity saved = appointmentRepository.save(appointment);
        emailNotificationService.sendStatusChangedEmail(saved, reason);

        String timeInfo = saved.getStartTime().toString().substring(0, 5) + " ngày " + saved.getAppointmentDate();
        notificationService.sendToAllAdmins(
                "Khách hàng hủy lịch hẹn",
                String.format("Khách %s đã hủy lịch hẹn #%d lúc %s.",
                        saved.getCustomer().getFullName(), saved.getId(), timeInfo),
                "BOOKING_STATUS",
                "/admin/dashboard"
        );

        UserEntity assignedStaff = getAssignedStaff(saved);
        if (assignedStaff != null) {
            notificationService.sendToUser(
                    assignedStaff.getEmail(),
                    "Lịch hẹn đã bị hủy",
                    String.format("Khách %s đã hủy lịch hẹn lúc %s.", saved.getCustomer().getFullName(), timeInfo),
                    "BOOKING_STATUS",
                    "/staff"
            );
        }

        return mapToResponse(saved);
    }

    @Override
    public AppointmentResponse rescheduleAppointment(String userEmail, Long appointmentId, RescheduleRequest request) {
        AppointmentEntity pre = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));

        // Khóa cả ngày mới lẫn ngày cũ (theo thứ tự cố định để không deadlock)
        List<LocalDate> dates = new ArrayList<>(
                List.of(pre.getAppointmentDate(), request.getAppointmentDate()).stream().distinct().sorted().toList());
        List<RLock> locks = new ArrayList<>();
        AppointmentEntity saved;

        try {
            for (LocalDate d : dates) {
                RLock lock = redissonClient.getLock(branchDateLockKey(pre.getBranch().getId(), d));
                if (!lock.tryLock(5, 10, TimeUnit.SECONDS)) {
                    throw new AppException(ErrorCode.CONFLICT,
                            "Hệ thống đang xử lý lịch đặt cho khung giờ này, vui lòng thử lại sau vài giây!");
                }
                locks.add(lock);
            }
            saved = transactionTemplate.execute(status -> executeReschedule(userEmail, appointmentId, request));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Quá trình đổi lịch bị gián đoạn");
        } finally {
            for (RLock lock : locks) {
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
        }

        if (saved == null) {
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Không thể đổi lịch hẹn, vui lòng thử lại!");
        }

        String timeInfo = saved.getStartTime().toString().substring(0, 5) + " ngày " + saved.getAppointmentDate();
        notificationService.sendToAllAdmins(
                "Khách đổi lịch hẹn",
                String.format("Khách %s đã đổi lịch hẹn #%d sang %s (cần xác nhận lại).",
                        saved.getCustomer().getFullName(), saved.getId(), timeInfo),
                "BOOKING_STATUS",
                "/admin/appointments"
        );
        UserEntity staff = getAssignedStaff(saved);
        if (staff != null) {
            notificationService.sendToUser(
                    staff.getEmail(),
                    "Lịch hẹn được đổi giờ",
                    String.format("Lịch hẹn #%d của khách %s được chuyển sang %s.",
                            saved.getId(), saved.getCustomer().getFullName(), timeInfo),
                    "BOOKING_STATUS",
                    "/staff"
            );
        }

        return mapToResponse(saved);
    }

    private AppointmentEntity executeReschedule(String userEmail, Long appointmentId, RescheduleRequest request) {
        AppointmentEntity appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));

        if (!appointment.getCustomer().getEmail().equals(userEmail)) {
            throw new AppException(ErrorCode.FORBIDDEN, "Bạn không có quyền đổi lịch hẹn này");
        }
        if (!List.of("PENDING", "CONFIRMED").contains(appointment.getStatus())) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Chỉ có thể đổi lịch hẹn đang chờ xác nhận hoặc đã xác nhận");
        }

        LocalDateTime oldDateTime = LocalDateTime.of(appointment.getAppointmentDate(), appointment.getStartTime());
        if (LocalDateTime.now().plusHours(24).isAfter(oldDateTime)) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Bạn chỉ có thể đổi lịch trước giờ hẹn ít nhất 24 giờ. Vui lòng liên hệ hotline chi nhánh để được hỗ trợ!");
        }

        LocalDate newDate = request.getAppointmentDate();
        LocalTime newStart = request.getStartTime();
        if (newDate.equals(appointment.getAppointmentDate()) && newStart.equals(appointment.getStartTime())) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Thời gian mới trùng với thời gian hiện tại");
        }

        long durationMinutes = Duration.between(appointment.getStartTime(), appointment.getEndTime()).toMinutes();
        LocalTime newEnd = newStart.plusMinutes(durationMinutes);

        validateNotTooSoon(newDate, newStart);
        validateBranchHours(appointment.getBranch(), newStart, newEnd);

        // Giữ KTV cũ nếu còn rảnh, nếu không thì tự chọn KTV khác trong chi nhánh
        UserEntity current = getAssignedStaff(appointment);
        UserEntity staff = null;
        if (current != null && isStaffAvailable(current.getId(), newDate, newStart, newEnd, appointment.getId())) {
            staff = current;
        } else {
            staff = pickAvailableStaff(appointment.getBranch().getId(), newDate, newStart, newEnd, appointment.getId());
        }
        if (staff == null) {
            throw new AppException(ErrorCode.CONFLICT,
                    "Khung giờ mới đã kín lịch (không còn kỹ thuật viên trống). Vui lòng chọn giờ khác!");
        }
        for (AppointmentDetailEntity d : appointment.getDetails()) {
            d.setStaff(staff);
        }

        String oldNote = (appointment.getNotes() != null && !appointment.getNotes().isBlank())
                ? appointment.getNotes() + " | " : "";
        appointment.setNotes(oldNote + "Khách đổi lịch từ "
                + LocalDateTime.of(appointment.getAppointmentDate(), appointment.getStartTime()).format(NOTE_FMT));

        appointment.setAppointmentDate(newDate);
        appointment.setStartTime(newStart);
        appointment.setEndTime(newEnd);
        appointment.setStatus("PENDING");   // đổi giờ -> cần lễ tân xác nhận lại
        appointment.setReminded(false);     // để scheduler nhắc lại theo giờ mới

        return appointmentRepository.save(appointment);
    }

    // ==================== Admin / Staff ====================

    @Override
    @Transactional(readOnly = true)
    public Page<AppointmentResponse> searchAppointments(String keyword, String status, Long branchId, LocalDate date, Pageable pageable) {
        return appointmentRepository
                .searchAppointments(keyword, status, branchId, date, pageable)
                .map(this::mapToResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public AppointmentResponse getById(Long id) {
        AppointmentEntity appointment = appointmentRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));
        return mapToResponse(appointment);
    }

    @Override
    @Transactional
    public AppointmentResponse updateStatus(Long id, String status, String reason) {
        AppointmentEntity appointment = appointmentRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));

        String upperStatus = status.toUpperCase();
        if (!ALLOWED_TRANSITIONS.containsKey(upperStatus)) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Trạng thái không hợp lệ: " + status);
        }
        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(appointment.getStatus(), Set.of());
        if (!allowed.contains(upperStatus)) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Không thể chuyển lịch hẹn từ " + appointment.getStatus() + " sang " + upperStatus);
        }

        if ("CANCELLED".equals(upperStatus)) {
            if (reason == null || reason.isBlank()) {
                throw new AppException(ErrorCode.BAD_REQUEST, "Vui lòng nhập lý do hủy lịch hẹn!");
            }
            String oldNote = (appointment.getNotes() != null && !appointment.getNotes().isBlank())
                    ? appointment.getNotes() + " | " : "";
            appointment.setNotes(oldNote + "Admin hủy: " + reason.trim());
        }

        appointment.setStatus(upperStatus);
        AppointmentEntity saved = appointmentRepository.save(appointment);
        emailNotificationService.sendStatusChangedEmail(saved, reason);

        String timeInfo = saved.getStartTime().toString().substring(0, 5) + " ngày " + saved.getAppointmentDate();
        String statusLabel = switch (upperStatus) {
            case "CONFIRMED" -> "đã được xác nhận";
            case "COMPLETED" -> "đã hoàn thành";
            case "CANCELLED" -> "đã bị hủy";
            default -> "đã cập nhật sang trạng thái " + upperStatus;
        };

        notificationService.sendToUser(
                saved.getCustomer().getEmail(),
                "Cập nhật trạng thái lịch hẹn",
                String.format("Lịch hẹn #%d lúc %s của bạn %s.", saved.getId(), timeInfo, statusLabel),
                "BOOKING_STATUS",
                "/my-bookings"
        );

        return mapToResponse(saved);
    }

    @Override
    @Transactional
    public AppointmentResponse completeByStaff(String staffEmail, Long appointmentId) {
        AppointmentEntity appointment = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));

        boolean isMine = appointment.getDetails().stream()
                .anyMatch(d -> d.getStaff() != null && staffEmail.equalsIgnoreCase(d.getStaff().getEmail()));
        if (!isMine) {
            throw new AppException(ErrorCode.FORBIDDEN, "Lịch hẹn này không được phân công cho bạn");
        }
        return updateStatus(appointmentId, "COMPLETED", null);
    }

    @Override
    public AppointmentResponse assignStaff(Long id, Long staffId) {
        AppointmentEntity preCheck = appointmentRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));

        RLock lock = redissonClient.getLock(
                branchDateLockKey(preCheck.getBranch().getId(), preCheck.getAppointmentDate()));
        AppointmentEntity saved;

        try {
            boolean isLocked = lock.tryLock(5, 10, TimeUnit.SECONDS);
            if (!isLocked) {
                throw new AppException(ErrorCode.CONFLICT,
                        "Hệ thống đang xử lý lịch đặt khác của chi nhánh này, vui lòng thử lại sau vài giây!");
            }
            saved = transactionTemplate.execute(status -> executeAssignStaff(id, staffId));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Quá trình phân công kỹ thuật viên bị gián đoạn");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }

        if (saved == null) {
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Không thể phân công kỹ thuật viên!");
        }

        UserEntity assignedStaff = getAssignedStaff(saved);
        if (assignedStaff != null) {
            String combinedServiceNames = saved.getDetails().stream()
                    .map(d -> d.getService().getName())
                    .collect(Collectors.joining(", "));
            String timeInfo = saved.getStartTime().toString().substring(0, 5) + " ngày " + saved.getAppointmentDate();

            notificationService.sendToUser(
                    assignedStaff.getEmail(),
                    "Được phân công lịch hẹn mới",
                    String.format("Quản lý đã phân công bạn phục vụ dịch vụ \"%s\" lúc %s.", combinedServiceNames, timeInfo),
                    "BOOKING_STATUS",
                    "/staff"
            );
        }

        return mapToResponse(saved);
    }

    private AppointmentEntity executeAssignStaff(Long id, Long staffId) {
        AppointmentEntity appointment = appointmentRepository.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy lịch hẹn"));

        if (!List.of("PENDING", "CONFIRMED").contains(appointment.getStatus())) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Chỉ có thể phân công kỹ thuật viên cho lịch hẹn đang chờ hoặc đã xác nhận");
        }

        UserEntity staff = userRepository.findById(staffId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy kỹ thuật viên"));

        // Nếu KTV này đã là người phụ trách chính lịch này thì không tự xung đột với bản thân
        UserEntity current = getAssignedStaff(appointment);
        Long exclude = (current != null && current.getId().equals(staffId)) ? appointment.getId() : null;
        ensureStaffAvailable(staffId, appointment.getAppointmentDate(),
                appointment.getStartTime(), appointment.getEndTime(), exclude);

        for (AppointmentDetailEntity detail : appointment.getDetails()) {
            detail.setStaff(staff);
        }

        return appointmentRepository.save(appointment);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BusySlotResponse> getStaffBusySlots(Long staffId, LocalDate date) {
        List<BusySlotResponse> busySlots = new ArrayList<>(
                appointmentRepository.findActiveAppointmentsByStaffAndDate(staffId, date).stream()
                        .map(a -> BusySlotResponse.builder()
                                .startTime(a.getStartTime())
                                .endTime(a.getEndTime())
                                .status(a.getStatus())
                                .build())
                        .toList());

        for (StaffLeaveEntity leave : staffLeaveRepository
                .findByStaffIdAndLeaveDateAndStatus(staffId, date, "APPROVED")) {
            busySlots.add(BusySlotResponse.builder()
                    .startTime(leave.isFullDay() ? LocalTime.of(0, 0) : leave.getStartTime())
                    .endTime(leave.isFullDay() ? LocalTime.of(23, 59) : leave.getEndTime())
                    .status("LEAVE")
                    .build());
        }

        // Ngoài giờ làm việc đã cấu hình -> coi là bận để giao diện đặt lịch khóa khung giờ
        List<StaffWorkHourEntity> hours = workHourRepository.findByStaffIdOrderByDayOfWeekAsc(staffId);
        if (!hours.isEmpty()) {
            int dow = date.getDayOfWeek().getValue();
            StaffWorkHourEntity today = hours.stream()
                    .filter(h -> h.getDayOfWeek() == dow).findFirst().orElse(null);
            if (today == null) {
                busySlots.add(BusySlotResponse.builder()
                        .startTime(LocalTime.of(0, 0)).endTime(LocalTime.of(23, 59)).status("OFF").build());
            } else {
                if (today.getStartTime().isAfter(LocalTime.MIN)) {
                    busySlots.add(BusySlotResponse.builder()
                            .startTime(LocalTime.of(0, 0)).endTime(today.getStartTime()).status("OFF").build());
                }
                if (today.getEndTime().isBefore(LocalTime.of(23, 59))) {
                    busySlots.add(BusySlotResponse.builder()
                            .startTime(today.getEndTime()).endTime(LocalTime.of(23, 59)).status("OFF").build());
                }
            }
        }
        return busySlots;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AppointmentResponse> getStaffSchedule(String staffEmail, String status, LocalDate date, Pageable pageable) {
        UserEntity staff = userRepository.findByEmail(staffEmail)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Không tìm thấy thông tin nhân viên"));

        return appointmentRepository
                .findAppointmentsByStaffId(staff.getId(), status, date, pageable)
                .map(this::mapToResponse);
    }

    private UserEntity getAssignedStaff(AppointmentEntity appointment) {
        if (appointment.getDetails() == null || appointment.getDetails().isEmpty()) {
            return null;
        }
        return appointment.getDetails().get(0).getStaff();
    }

    private AppointmentResponse mapToResponse(AppointmentEntity a) {
        List<AppointmentResponse.DetailItem> detailItems = a.getDetails().stream()
                .map(d -> AppointmentResponse.DetailItem.builder()
                        .detailId(d.getId())
                        .serviceId(d.getService().getId())
                        .serviceName(d.getService().getName())
                        .durationMinutes(d.getService().getDurationMinutes())
                        .staffId(d.getStaff() != null ? d.getStaff().getId() : null)
                        .staffName(d.getStaff() != null ? d.getStaff().getFullName() : null)
                        .price(d.getPrice())
                        .build())
                .collect(Collectors.toList());

        String combinedServiceNames = detailItems.stream()
                .map(AppointmentResponse.DetailItem::getServiceName)
                .collect(Collectors.joining(", "));

        AppointmentResponse.DetailItem firstItem = detailItems.isEmpty() ? null : detailItems.get(0);

        return AppointmentResponse.builder()
                .id(a.getId())
                .customerId(a.getCustomer().getId())
                .customerName(a.getCustomer().getFullName())
                .customerPhone(a.getCustomer().getPhone())
                .branchId(a.getBranch().getId())
                .branchName(a.getBranch().getName())
                .serviceId(firstItem != null ? firstItem.getServiceId() : null)
                .serviceName(combinedServiceNames)
                .staffId(firstItem != null ? firstItem.getStaffId() : null)
                .staffName(firstItem != null ? firstItem.getStaffName() : null)
                .details(detailItems)
                .appointmentDate(a.getAppointmentDate())
                .startTime(a.getStartTime())
                .endTime(a.getEndTime())
                .totalAmount(a.getTotalAmount())
                .totalPrice(a.getTotalAmount())
                .status(a.getStatus())
                .notes(a.getNotes())
                .createdAt(a.getCreatedAt() != null ? a.getCreatedAt().toLocalDateTime() : null)
                .build();
    }
}
