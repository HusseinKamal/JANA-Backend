package com.jana.teacher

import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalTime
import java.util.UUID

interface TeacherAvailabilityRepository : JpaRepository<TeacherAvailability, UUID> {
    fun findAllByTeacherId(teacherId: UUID): List<TeacherAvailability>
    fun findAllByTeacherIdAndDayOfWeek(teacherId: UUID, dayOfWeek: Int): List<TeacherAvailability>
    fun existsByTeacherIdAndDayOfWeekAndStartTime(
        teacherId: UUID,
        dayOfWeek: Int,
        startTime: LocalTime
    ): Boolean
}
