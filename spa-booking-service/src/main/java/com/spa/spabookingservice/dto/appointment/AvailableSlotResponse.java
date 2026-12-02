package com.spa.spabookingservice.dto.appointment;

import lombok.Builder;
import lombok.Data;

/** Một khung giờ bắt đầu trong ngày và việc còn đặt được hay không. */
@Data
@Builder
public class AvailableSlotResponse {

    /** Giờ bắt đầu, định dạng HH:mm */
    private String time;

    private boolean available;

    /**
     * Lý do không đặt được (null nếu available):
     * PAST (đã qua / sát giờ), NO_STAFF (chi nhánh chưa có KTV), FULL (hết KTV rảnh),
     * STAFF_OFF (KTV ngoài giờ làm), STAFF_BUSY (KTV đã có lịch), STAFF_LEAVE (KTV nghỉ phép).
     */
    private String reason;

    /** Số KTV còn rảnh ở khung này (chỉ có khi khách không chọn KTV cụ thể). Không lộ danh tính KTV. */
    private Integer freeStaff;
}
