package com.spa.spabookingservice.service;

import com.spa.spabookingservice.dto.staff.WorkHourItem;

import java.util.List;

public interface StaffWorkHourService {

    List<WorkHourItem> getByStaff(Long staffId);

    List<WorkHourItem> getMy(String email);

    List<WorkHourItem> replace(Long staffId, List<WorkHourItem> items);
}
