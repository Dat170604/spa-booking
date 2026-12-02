package com.spa.spabookingservice.repository;

import com.spa.spabookingservice.entity.StaffWorkHourEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalTime;
import java.util.List;

public interface StaffWorkHourRepository extends JpaRepository<StaffWorkHourEntity, Long> {

    List<StaffWorkHourEntity> findByStaffIdOrderByDayOfWeekAsc(Long staffId);

    boolean existsByStaffId(Long staffId);

    void deleteByStaffId(Long staffId);

    /** KTV có ca làm bao trọn khung [start, end] trong ngày thứ dayOfWeek hay không. */
    @Query("""
            SELECT COUNT(w) > 0 FROM StaffWorkHourEntity w
            WHERE w.staff.id = :staffId
              AND w.dayOfWeek = :dayOfWeek
              AND w.startTime <= :startTime
              AND w.endTime >= :endTime
            """)
    boolean existsWorkingSlot(
            @Param("staffId") Long staffId,
            @Param("dayOfWeek") Integer dayOfWeek,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime
    );
}
