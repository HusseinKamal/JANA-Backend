package com.jana.teacher

import com.jana.common.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.LocalTime

@Entity
@Table(name = "teacher_availability")
class TeacherAvailability(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @Column(name = "day_of_week", nullable = false)
    var dayOfWeek: Int,

    @Column(name = "start_time", nullable = false, columnDefinition = "TIME")
    var startTime: LocalTime,

    @Column(name = "end_time", nullable = false, columnDefinition = "TIME")
    var endTime: LocalTime,

    @Column(nullable = false)
    var timezone: String = "UTC",

    @Column(name = "is_available", nullable = false)
    var isAvailable: Boolean = true
) : BaseEntity()
