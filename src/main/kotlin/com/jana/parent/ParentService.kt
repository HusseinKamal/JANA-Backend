package com.jana.parent

import com.jana.auth.UserRepository
import com.jana.auth.UserRole
import com.jana.booking.BookingRepository
import com.jana.booking.BookingResponse
import com.jana.booking.BookingStatus
import com.jana.booking.toResponse
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.course.CoursePurchaseRepository
import com.jana.course.PurchaseReceiptDto
import com.jana.course.toReceiptDto
import com.jana.enrollment.TeacherStudentRepository
import com.jana.enrollment.TeacherStudentStatus
import com.jana.exam.AttemptDto
import com.jana.exam.ExamAttemptRepository
import com.jana.exam.toDto
import com.jana.feedback.Feedback
import com.jana.feedback.FeedbackRepository
import com.jana.student.StudentRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
@Transactional
class ParentService(
    private val parentProfileRepository: ParentProfileRepository,
    private val parentStudentRepository: ParentStudentRepository,
    private val studentRepository: StudentRepository,
    private val userRepository: UserRepository,
    private val teacherStudentRepository: TeacherStudentRepository,
    private val feedbackRepository: FeedbackRepository,
    private val bookingRepository: BookingRepository,
    private val coursePurchaseRepository: CoursePurchaseRepository,
    private val examAttemptRepository: ExamAttemptRepository
) {

    @Transactional(readOnly = true)
    fun getProfile(userId: UUID): ParentProfileResponse {
        val parent = getOrCreateParentProfile(userId)
        return parent.toResponse()
    }

    fun updateProfile(userId: UUID, request: UpdateParentProfileRequest): ParentProfileResponse {
        val parent = getOrCreateParentProfile(userId)
        request.fullName?.let { parent.fullName = it }
        request.phone?.let { parent.phone = it }
        return parentProfileRepository.save(parent).toResponse()
    }

    @Transactional(readOnly = true)
    fun getChildren(userId: UUID): List<ChildSummaryDto> {
        val parent = getOrCreateParentProfile(userId)
        return parentStudentRepository.findAllByParentId(parent.id!!)
            .map { it.toChildSummaryDto() }
    }

    fun linkChild(userId: UUID, request: LinkChildRequest): ChildSummaryDto {
        val parent = getOrCreateParentProfile(userId)

        val email = request.email?.trim()
            ?: throw IllegalArgumentException("Student email must be provided to link a child")

        val studentUser = userRepository.findByEmail(email)
            .orElseThrow { NotFoundException("Student user not found with email $email") }

        if (studentUser.role != UserRole.STUDENT) {
            throw IllegalArgumentException("User with email $email is not a student")
        }

        val studentProfile = studentRepository.findByUserId(studentUser.id!!)
            .orElseThrow { NotFoundException("Student profile not found for user ${studentUser.id}") }

        if (parentStudentRepository.existsByParentIdAndStudentId(parent.id!!, studentProfile.id!!)) {
            val existingLink = parentStudentRepository.findByParentIdAndStudentId(parent.id!!, studentProfile.id!!).get()
            return existingLink.toChildSummaryDto()
        }

        val link = ParentStudent(
            parent = parent,
            student = studentProfile,
            verified = true
        )
        return parentStudentRepository.save(link).toChildSummaryDto()
    }

    fun unlinkChild(userId: UUID, studentId: UUID) {
        val parent = getOrCreateParentProfile(userId)
        val link = parentStudentRepository.findByParentIdAndStudentId(parent.id!!, studentId)
            .orElseThrow { NotFoundException("Link between parent and student $studentId not found") }

        parentStudentRepository.delete(link)
    }

    @Transactional(readOnly = true)
    fun getChildProgress(userId: UUID, studentId: UUID): ChildProgressDto {
        val parent = getOrCreateParentProfile(userId)
        verifyParentAccess(parent.id!!, studentId)

        val student = studentRepository.findById(studentId)
            .orElseThrow { NotFoundException("Student profile not found: $studentId") }

        val enrolledTeachersCount = teacherStudentRepository.findAllByStudentIdAndStatus(studentId, TeacherStudentStatus.ACTIVE).size.toLong()

        return ChildProgressDto(
            studentId = studentId,
            studentName = student.user.fullName,
            enrolledTeachersCount = enrolledTeachersCount,
            activeSubscriptionsCount = 0L,
            upcomingLessonsCount = 0L,
            completedExamAttemptsCount = 0L
        )
    }

    @Transactional(readOnly = true)
    fun getChildUpcomingLessons(userId: UUID, studentId: UUID, pageable: Pageable): Page<BookingResponse> {
        val parent = getOrCreateParentProfile(userId)
        verifyParentAccess(parent.id!!, studentId)

        return bookingRepository.findUpcomingForStudent(
            studentId = studentId,
            from = Instant.now(),
            status = BookingStatus.CONFIRMED,
            pageable = pageable
        ).map { it.toResponse() }
    }

    @Transactional(readOnly = true)
    fun getChildCourses(userId: UUID, studentId: UUID, pageable: Pageable): Page<PurchaseReceiptDto> {
        val parent = getOrCreateParentProfile(userId)
        verifyParentAccess(parent.id!!, studentId)

        return coursePurchaseRepository.findAllByStudentId(studentId, pageable)
            .map { it.toReceiptDto() }
    }

    @Transactional(readOnly = true)
    fun getChildExamResults(userId: UUID, studentId: UUID, pageable: Pageable): Page<AttemptDto> {
        val parent = getOrCreateParentProfile(userId)
        verifyParentAccess(parent.id!!, studentId)

        return examAttemptRepository.findAllByStudentId(studentId, pageable)
            .map { it.toDto() }
    }

    @Transactional(readOnly = true)
    fun getChildFeedback(userId: UUID, studentId: UUID): List<Feedback> {
        val parent = getOrCreateParentProfile(userId)
        verifyParentAccess(parent.id!!, studentId)

        return feedbackRepository.findAllByStudentId(studentId)
    }

    private fun getOrCreateParentProfile(userId: UUID): ParentProfile {
        return parentProfileRepository.findByUserId(userId).orElseGet {
            val user = userRepository.findById(userId)
                .orElseThrow { NotFoundException("User not found: $userId") }
            parentProfileRepository.save(
                ParentProfile(
                    user = user,
                    fullName = user.fullName
                )
            )
        }
    }

    private fun verifyParentAccess(parentId: UUID, studentId: UUID) {
        if (!parentStudentRepository.existsByParentIdAndStudentId(parentId, studentId)) {
            throw ForbiddenException("Parent does not have permission to access student $studentId")
        }
    }
}
