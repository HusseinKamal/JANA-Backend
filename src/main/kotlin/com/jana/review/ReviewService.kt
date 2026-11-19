package com.jana.review

import com.jana.audit.AuditAction
import com.jana.audit.AuditLogService
import com.jana.auth.UserRepository
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.BadRequestException
import com.jana.common.NotFoundException
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.teacher.TeacherService
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class ReviewService(
    private val reviewRepository: ReviewRepository,
    private val lessonRepository: LessonRepository,
    private val bookingRepository: BookingRepository,
    private val userRepository: UserRepository,
    private val teacherService: TeacherService,
    private val auditLogService: AuditLogService
) {

    fun getReviewsForTeacher(teacherProfileId: UUID, pageable: Pageable): Page<ReviewResponse> =
        reviewRepository.findAllByTeacherId(teacherProfileId, pageable).map { it.toResponse() }

    fun getSummaryForTeacher(teacherProfileId: UUID): ReviewSummaryResponse {
        val avg   = reviewRepository.avgRatingByTeacher(teacherProfileId) ?: 0.0
        val total = reviewRepository.countByTeacherProfileId(teacherProfileId)
        return ReviewSummaryResponse(averageRating = avg, totalReviews = total)
    }

    fun getAllReviews(pageable: Pageable): Page<ReviewResponse> =
        reviewRepository.findAll(pageable).map { it.toResponse() }

    @Transactional
    fun submitReview(studentUserId: UUID, teacherProfileId: UUID, req: SubmitReviewRequest): ReviewResponse {
        // 1. Load lesson
        val lesson = lessonRepository.findById(req.lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        // 2. Lesson belongs to this teacher
        if (lesson.teacher.id != teacherProfileId)
            throw BadRequestException("Lesson does not belong to this teacher")

        // 3. Lesson must be completed
        if (lesson.status != LessonStatus.COMPLETED)
            throw BadRequestException("Can only review completed lessons")

        // 4. Explicit self-review guard
        if (lesson.teacher.userId == studentUserId)
            throw ForbiddenException("Cannot review your own lesson")

        // 5. Student must have a non-cancelled booking (CONFIRMED or ATTENDED)
        if (!bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
                req.lessonId, studentUserId, BookingStatus.CANCELLED
            )
        ) throw ForbiddenException("You were not enrolled in this lesson")

        // 6. Duplicate review guard
        if (reviewRepository.existsByStudentIdAndLessonId(studentUserId, req.lessonId))
            throw ConflictException("You have already reviewed this lesson")

        // 7. Load student
        val student = userRepository.findById(studentUserId)
            .orElseThrow { NotFoundException("Student not found") }

        // 8. Save review
        val review = reviewRepository.save(
            Review(
                lesson  = lesson,
                student = student,
                teacher = lesson.teacher,
                rating  = req.rating,
                comment = req.comment
            )
        )

        // 9. Recalculate teacher average rating
        teacherService.recalculateAverageRating(teacherProfileId)

        return review.toResponse()
    }

    @Transactional
    fun adminDeleteReview(reviewId: UUID, actorId: UUID? = null) {
        val review = reviewRepository.findById(reviewId)
            .orElseThrow { NotFoundException("Review not found") }
        val teacherProfileId = review.teacher.id!!
        reviewRepository.delete(review)
        auditLogService.record(
            actorId    = actorId,
            action     = AuditAction.REVIEW_DELETED,
            entityType = "Review",
            entityId   = reviewId.toString()
        )
        teacherService.recalculateAverageRating(teacherProfileId)
    }
}
