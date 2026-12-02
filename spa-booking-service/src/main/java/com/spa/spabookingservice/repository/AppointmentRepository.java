package com.spa.spabookingservice.repository;

import com.spa.spabookingservice.entity.AppointmentEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public interface AppointmentRepository extends JpaRepository<AppointmentEntity, Long> {

    @EntityGraph(attributePaths = {"branch", "customer", "details", "details.service", "details.staff"})
    Page<AppointmentEntity> findByCustomerIdOrderByAppointmentDateDescStartTimeDesc(Long customerId, Pageable pageable);

    @Query("""
        SELECT COUNT(d) > 0 FROM AppointmentDetailEntity d
        JOIN d.appointment a
        WHERE d.staff.id = :staffId
          AND a.appointmentDate = :date
          AND a.status NOT IN ('CANCELLED')
          AND (a.startTime < :endTime AND a.endTime > :startTime)
    """)
    boolean existsStaffConflict(
            @Param("staffId") Long staffId,
            @Param("date") LocalDate date,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime
    );

    /** Như existsStaffConflict nhưng bỏ qua chính lịch hẹn đang được đổi giờ. */
    @Query("""
        SELECT COUNT(d) > 0 FROM AppointmentDetailEntity d
        JOIN d.appointment a
        WHERE d.staff.id = :staffId
          AND a.id <> :excludeId
          AND a.appointmentDate = :date
          AND a.status NOT IN ('CANCELLED')
          AND (a.startTime < :endTime AND a.endTime > :startTime)
    """)
    boolean existsStaffConflictExcluding(
            @Param("staffId") Long staffId,
            @Param("date") LocalDate date,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime,
            @Param("excludeId") Long excludeId
    );

    @EntityGraph(attributePaths = {"branch", "customer", "details", "details.service", "details.staff"})
    @Query("""
        SELECT a FROM AppointmentEntity a
        WHERE (:keyword IS NULL OR :keyword = '' 
               OR LOWER(a.customer.fullName) LIKE LOWER(CONCAT('%', :keyword, '%'))
               OR a.customer.phone LIKE CONCAT('%', :keyword, '%'))
          AND (:status IS NULL OR :status = '' OR a.status = :status)
          AND (:branchId IS NULL OR a.branch.id = :branchId)
          AND (CAST(:date AS date) IS NULL OR a.appointmentDate = :date)
        ORDER BY a.appointmentDate DESC, a.startTime DESC
    """)
    Page<AppointmentEntity> searchAppointments(
            @Param("keyword") String keyword,
            @Param("status") String status,
            @Param("branchId") Long branchId,
            @Param("date") LocalDate date,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {"branch", "customer", "details", "details.service", "details.staff"})
    @Query("""
    SELECT DISTINCT a FROM AppointmentEntity a
    JOIN a.details d
    WHERE d.staff.id = :staffId
      AND a.appointmentDate = :date 
      AND a.status NOT IN ('CANCELLED')
    """)
    List<AppointmentEntity> findActiveAppointmentsByStaffAndDate(
            @Param("staffId") Long staffId,
            @Param("date") LocalDate date
    );

    @EntityGraph(attributePaths = {"branch", "customer", "details", "details.service", "details.staff"})
    @Query("""
    SELECT DISTINCT a FROM AppointmentEntity a
    JOIN a.details d
    WHERE d.staff.id = :staffId
      AND (:status IS NULL OR :status = '' OR a.status = :status)
      AND (CAST(:date AS date) IS NULL OR a.appointmentDate = :date)
    ORDER BY a.appointmentDate ASC, a.startTime ASC
    """)
    Page<AppointmentEntity> findAppointmentsByStaffId(
            @Param("staffId") Long staffId,
            @Param("status") String status,
            @Param("date") LocalDate date,
            Pageable pageable
    );

    @Query("""
    SELECT DISTINCT a FROM AppointmentEntity a
    LEFT JOIN FETCH a.customer
    LEFT JOIN FETCH a.branch
    LEFT JOIN FETCH a.details d
    LEFT JOIN FETCH d.service
    WHERE a.appointmentDate = :today
      AND a.status IN ('PENDING', 'CONFIRMED')
      AND a.isReminded = false
      AND a.startTime BETWEEN :fromTime AND :toTime
""")
    List<AppointmentEntity> findAppointmentsToRemind(
            @Param("today") LocalDate today,
            @Param("fromTime") LocalTime fromTime,
            @Param("toTime") LocalTime toTime
    );

    @Query("""
            SELECT a FROM AppointmentEntity a
            WHERE a.status IN ('PENDING', 'CONFIRMED')
              AND (a.appointmentDate < :today OR (a.appointmentDate = :today AND a.endTime < :nowTime))
            """)
    List<AppointmentEntity> findOverdueAppointments(
            @Param("today") LocalDate today,
            @Param("nowTime") LocalTime nowTime
    );

    // ==================== THỐNG KÊ DASHBOARD (tính ở DB) ====================

    /** [status, count, sum(totalAmount)] */
    @Query("""
            SELECT a.status, COUNT(a), SUM(a.totalAmount) FROM AppointmentEntity a
            WHERE (:branchId IS NULL OR a.branch.id = :branchId)
            GROUP BY a.status
            """)
    List<Object[]> aggregateByStatus(@Param("branchId") Long branchId);

    /** [appointmentDate, count, sum(totalAmount)] – bỏ lịch đã hủy */
    @Query("""
            SELECT a.appointmentDate, COUNT(a), SUM(a.totalAmount) FROM AppointmentEntity a
            WHERE a.appointmentDate BETWEEN :from AND :to
              AND a.status <> 'CANCELLED'
              AND (:branchId IS NULL OR a.branch.id = :branchId)
            GROUP BY a.appointmentDate
            """)
    List<Object[]> aggregateDaily(
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("branchId") Long branchId
    );

    /** [serviceName, count, sum(price)] – giảm dần theo lượt đặt; truyền Pageable để lấy top N */
    @Query("""
            SELECT d.service.name, COUNT(d), SUM(d.price) FROM AppointmentDetailEntity d
            WHERE d.appointment.status <> 'CANCELLED'
              AND (:branchId IS NULL OR d.appointment.branch.id = :branchId)
            GROUP BY d.service.name
            ORDER BY COUNT(d) DESC
            """)
    List<Object[]> topServices(@Param("branchId") Long branchId, Pageable pageable);
}
