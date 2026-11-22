package com.jana.feedback

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface FeedbackRepository : JpaRepository<Feedback, UUID> {
    fun findAllByTeacherIdAndStudentId(teacherId: UUID, studentId: UUID): List<Feedback>
    fun findAllByStudentId(studentId: UUID): List<Feedback>
    fun findAllByTeacherId(teacherId: UUID): List<Feedback>
}
