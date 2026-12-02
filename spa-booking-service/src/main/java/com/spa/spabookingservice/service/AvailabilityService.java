package com.spa.spabookingservice.service;

import com.spa.spabookingservice.dto.appointment.AvailableSlotResponse;

import java.time.LocalDate;
import java.util.List;

public interface AvailabilityService {

    /**
     * @param serviceIds           các dịch vụ khách chọn (dùng để tính tổng thời lượng); ưu tiên hơn durationMinutes
     * @param durationMinutes      thời lượng thủ công khi chưa chọn dịch vụ (mặc định 30)
     * @param staffId              null = "để spa tự sắp xếp": khung còn trống nếu còn ít nhất 1 KTV rảnh
     * @param excludeAppointmentId bỏ qua lịch này khi tính xung đột (dùng cho đổi lịch)
     */
    List<AvailableSlotResponse> getSlots(Long branchId, LocalDate date, List<Long> serviceIds,
                                         Integer durationMinutes, Long staffId, Long excludeAppointmentId);
}
