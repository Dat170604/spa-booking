package com.spa.spabookingservice.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalTime;

@Entity
@Table(name = "staff_work_hours")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StaffWorkHourEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "staff_id", nullable = false)
    private UserEntity staff;

    /**
     * ISO: 1 = Thứ 2 ... 7 = Chủ nhật.
     * Cột trong V6__create_staff_work_hours.sql là SMALLINT nên phải khai báo SMALLINT ở đây,
     * nếu không ddl-auto=validate báo "found [int2], but expecting [integer]".
     */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "day_of_week", nullable = false)
    private Integer dayOfWeek;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;
}
