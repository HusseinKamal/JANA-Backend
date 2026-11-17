package com.jana.teacher

import com.jana.common.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.LocalDate

@Entity
@Table(name = "teacher_availability_exceptions")
class TeacherAvailabilityException(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @Column(name = "exception_date", nullable = false)
    var exceptionDate: LocalDate,

    @Column(columnDefinition = "TEXT")
    var reason: String? = null
) : BaseEntity()
