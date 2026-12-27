package com.jana.enrollment

import com.jana.branding.TeacherBrandingRepository
import com.jana.common.ConflictException
import com.jana.common.NotFoundException
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class EnrollmentServiceImpl(
    private val teacherStudentRepository: TeacherStudentRepository,
    private val studentRepository: StudentRepository,
    private val teacherRepository: TeacherRepository,
    private val brandingRepository: TeacherBrandingRepository
) : EnrollmentService {

    @Transactional
    override fun enroll(studentUserId: UUID, teacherProfileId: UUID): EnrolledTeacherDto {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val teacher = teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }

        val existing = teacherStudentRepository.findByTeacherIdAndStudentId(teacher.id!!, student.id!!)
        if (existing.isPresent) {
            val enrollment = existing.get()
            if (enrollment.status == TeacherStudentStatus.ACTIVE) {
                throw ConflictException("Already enrolled with this teacher")
            }
            // Reactivate withdrawn enrollment
            enrollment.status = TeacherStudentStatus.ACTIVE
            val saved = teacherStudentRepository.save(enrollment)
            val branding = brandingRepository.findByTeacherId(teacher.id!!).orElse(null)
            return saved.toEnrolledTeacherDto(branding)
        }

        val enrollment = teacherStudentRepository.save(
            TeacherStudent(teacher = teacher, student = student)
        )
        val branding = brandingRepository.findByTeacherId(teacher.id!!).orElse(null)
        return enrollment.toEnrolledTeacherDto(branding)
    }

    @Transactional
    override fun withdraw(studentUserId: UUID, teacherProfileId: UUID) {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val teacher = teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }

        val enrollment = teacherStudentRepository
            .findByTeacherIdAndStudentId(teacher.id!!, student.id!!)
            .orElseThrow { NotFoundException("Enrollment not found") }

        enrollment.status = TeacherStudentStatus.WITHDRAWN
        teacherStudentRepository.save(enrollment)
    }

    @Transactional(readOnly = true)
    override fun listEnrolledTeachers(studentUserId: UUID): List<EnrolledTeacherDto> {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }

        return teacherStudentRepository
            .findAllByStudentIdAndStatus(student.id!!, TeacherStudentStatus.ACTIVE)
            .map { enrollment ->
                val branding = brandingRepository.findByTeacherId(enrollment.teacher.id!!).orElse(null)
                enrollment.toEnrolledTeacherDto(branding)
            }
    }

    @Transactional(readOnly = true)
    override fun listEnrolledStudents(teacherUserId: UUID, pageable: Pageable): Page<EnrolledStudentDto> {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }

        return teacherStudentRepository
            .findAllByTeacherIdAndStatus(teacher.id!!, TeacherStudentStatus.ACTIVE, pageable)
            .map { it.toEnrolledStudentDto() }
    }
}
