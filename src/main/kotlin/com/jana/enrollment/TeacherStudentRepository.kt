package com.jana.enrollment

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface TeacherStudentRepository : JpaRepository<TeacherStudent, UUID> {
    fun findByTeacherIdAndStudentId(teacherId: UUID, studentId: UUID): Optional<TeacherStudent>
    fun findAllByStudentIdAndStatus(studentId: UUID, status: TeacherStudentStatus): List<TeacherStudent>
    fun findAllByTeacherIdAndStatus(teacherId: UUID, status: TeacherStudentStatus, pageable: Pageable): Page<TeacherStudent>
    fun existsByTeacherIdAndStudentIdAndStatus(teacherId: UUID, studentId: UUID, status: TeacherStudentStatus): Boolean
}
