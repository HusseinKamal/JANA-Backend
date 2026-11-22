package com.jana.feedback

import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.enrollment.TeacherStudentRepository
import com.jana.enrollment.TeacherStudentStatus
import com.jana.lesson.LessonRepository
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class FeedbackService(
    private val feedbackRepository: FeedbackRepository,
    private val teacherRepository: TeacherRepository,
    private val studentRepository: StudentRepository,
    private val lessonRepository: LessonRepository,
    private val enrollmentRepository: TeacherStudentRepository
) {

    @Transactional
    fun createFeedback(teacherUserId: UUID, request: CreateFeedbackRequest): FeedbackDto {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val student = studentRepository.findById(request.studentId)
            .orElseThrow { NotFoundException("Student not found") }

        // Verify student is enrolled with teacher
        if (!enrollmentRepository.existsByTeacherIdAndStudentIdAndStatus(
                teacher.id!!, student.id!!, TeacherStudentStatus.ACTIVE)) {
            throw ForbiddenException("Student is not enrolled with this teacher")
        }

        val lesson = request.lessonId?.let { lessonId ->
            val l = lessonRepository.findById(lessonId)
                .orElseThrow { NotFoundException("Lesson not found") }
            if (l.teacher.id != teacher.id) throw ForbiddenException("Lesson not owned by this teacher")
            l
        }

        val feedback = feedbackRepository.save(
            Feedback(
                teacher = teacher,
                student = student,
                lesson  = lesson,
                content = request.content,
                rating  = request.rating
            )
        )
        return feedback.toDto()
    }

    fun getFeedbackForStudent(teacherUserId: UUID, studentId: UUID): List<FeedbackDto> {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val student = studentRepository.findById(studentId)
            .orElseThrow { NotFoundException("Student not found") }
        return feedbackRepository.findAllByTeacherIdAndStudentId(teacher.id!!, student.id!!)
            .map { it.toDto() }
    }

    fun getMyFeedback(studentUserId: UUID): List<FeedbackDto> {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        return feedbackRepository.findAllByStudentId(student.id!!)
            .map { it.toDto() }
    }
}
