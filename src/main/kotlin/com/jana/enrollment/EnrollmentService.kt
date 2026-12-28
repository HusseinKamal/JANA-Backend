package com.jana.enrollment

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import java.util.UUID

interface EnrollmentService {
    /** Student enrolls with a teacher. Creates or reactivates the enrollment. */
    fun enroll(studentUserId: UUID, teacherProfileId: UUID): EnrolledTeacherDto

    /** Ensures an ACTIVE link between the student and teacher: creates or reactivates it, no-op if already active. */
    fun ensureEnrolled(studentUserId: UUID, teacherProfileId: UUID)

    /** Student withdraws from a teacher. Sets status to WITHDRAWN. */
    fun withdraw(studentUserId: UUID, teacherProfileId: UUID)

    /** Student lists the teachers they are actively enrolled with. */
    fun listEnrolledTeachers(studentUserId: UUID): List<EnrolledTeacherDto>

    /** Teacher lists their actively enrolled students (paged). */
    fun listEnrolledStudents(teacherUserId: UUID, pageable: Pageable): Page<EnrolledStudentDto>
}
