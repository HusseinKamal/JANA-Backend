package com.jana.zoom

import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface LessonAttendanceRepository : JpaRepository<LessonAttendance, UUID> {
    fun findByLessonIdAndStudentId(lessonId: UUID, studentId: UUID): Optional<LessonAttendance>
    fun findAllByLessonId(lessonId: UUID): List<LessonAttendance>
}
