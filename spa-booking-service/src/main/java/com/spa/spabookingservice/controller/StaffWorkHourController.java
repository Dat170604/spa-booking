package com.spa.spabookingservice.controller;

import com.spa.spabookingservice.dto.staff.WorkHourItem;
import com.spa.spabookingservice.dto.staff.WorkHourRequest;
import com.spa.spabookingservice.service.StaffWorkHourService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/staff-work-hours")
@RequiredArgsConstructor
public class StaffWorkHourController {

    private final StaffWorkHourService staffWorkHourService;

    /** KTV xem giờ làm việc của chính mình */
    @GetMapping("/my")
    @PreAuthorize("hasAnyRole('ADMIN', 'STAFF')")
    public ResponseEntity<List<WorkHourItem>> getMy(Authentication auth) {
        return ResponseEntity.ok(staffWorkHourService.getMy(auth.getName()));
    }

    @GetMapping("/{staffId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<WorkHourItem>> getByStaff(@PathVariable Long staffId) {
        return ResponseEntity.ok(staffWorkHourService.getByStaff(staffId));
    }

    @PutMapping("/{staffId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<WorkHourItem>> replace(
            @PathVariable Long staffId,
            @Valid @RequestBody WorkHourRequest request
    ) {
        return ResponseEntity.ok(staffWorkHourService.replace(staffId, request.getItems()));
    }
}
