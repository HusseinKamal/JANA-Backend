package com.jana.teacher

import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalDate
import java.util.UUID

interface TeacherAvailabilityExceptionRepository : JpaRepository<TeacherAvailabilityException, UUID> {
    fun findAllByTeacherIdOrderByExceptionDate(teacherId: UUID): List<TeacherAvailabilityException>
    fun existsByTeacherIdAndExceptionDate(
        teacherId: UUID,
        exceptionDate: LocalDate
    ): Boolean
}
