package com.spa.spabookingservice.dto.staff;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class WorkHourRequest {

    /** Danh sách ca làm theo thứ. Rỗng = bỏ cấu hình, KTV làm theo giờ chi nhánh. */
    @NotNull(message = "Danh sách giờ làm việc không được null")
    @Valid
    private List<WorkHourItem> items;
}
