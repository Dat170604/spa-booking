package com.spa.spabookingservice.repository;

import com.spa.spabookingservice.entity.StaffLeaveEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public interface StaffLeaveRepository extends JpaRepository<StaffLeaveEntity, Long> {

    List<StaffLeaveEntity> findByStaffIdAndLeaveDateAndStatus(Long staffId, LocalDate leaveDate, String status);

    List<StaffLeaveEntity> findByStaffIdOrderByLeaveDateDesc(Long staffId);

    // LEFT JOIN branch để không loại bỏ nhân sự chưa gán chi nhánh khi branchId = null
    @Query("""
            SELECT l FROM StaffLeaveEntity l
            JOIN FETCH l.staff s
            LEFT JOIN FETCH s.branch b
            WHERE (:branchId IS NULL OR b.id = :branchId)
            ORDER BY l.leaveDate DESC, l.createdAt DESC
            """)
    List<StaffLeaveEntity> findAllByBranch(@Param("branchId") Long branchId);

    @Query("""
            SELECT COUNT(l) > 0 FROM StaffLeaveEntity l
            WHERE l.staff.id = :staffId
              AND l.leaveDate = :date
              AND l.status = 'APPROVED'
              AND (
                  l.fullDay = true
                  OR (l.startTime < :endTime AND l.endTime > :startTime)
              )
            """)
    boolean isStaffOnLeave(
            @Param("staffId") Long staffId,
            @Param("date") LocalDate date,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime
    );

    // Chống tạo 2 đơn nghỉ (PENDING/APPROVED) trùng khung giờ
    @Query("""
            SELECT COUNT(l) > 0 FROM StaffLeaveEntity l
            WHERE l.staff.id = :staffId
              AND l.leaveDate = :date
              AND l.status IN ('PENDING', 'APPROVED')
              AND (
                  l.fullDay = true
                  OR :fullDay = true
                  OR (l.startTime < :endTime AND l.endTime > :startTime)
              )
            """)
    boolean existsLeaveOverlap(
            @Param("staffId") Long staffId,
            @Param("date") LocalDate date,
            @Param("fullDay") boolean fullDay,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime
    );
}