package com.jana.review

import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherService
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import com.jana.auth.UserRepository
import java.time.Instant
import java.util.Optional
import java.util.UUID

class ReviewServiceTest {

    // ── Mocks ─────────────────────────────────────────────────────────────────
    private lateinit var reviewRepository: ReviewRepository
    private lateinit var lessonRepository: LessonRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var userRepository: UserRepository
    private lateinit var teacherService: TeacherService
    private lateinit var auditLogService: AuditLogService

    // ── SUT ───────────────────────────────────────────────────────────────────
    private lateinit var reviewService: ReviewService

    // ── Shared IDs ────────────────────────────────────────────────────────────
    private val studentUserId    = UUID.randomUUID()
    private val teacherProfileId = UUID.randomUUID()
    private val teacherUserUUID  = UUID.randomUUID()   // teacher's user-account ID, never equals studentUserId
    private val lessonId         = UUID.randomUUID()
    private val reviewId         = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        reviewRepository = mockk()
        lessonRepository = mockk()
        bookingRepository = mockk()
        userRepository = mockk()
        teacherService = mockk()
        auditLogService = mockk(relaxed = true)

        reviewService = ReviewService(
            reviewRepository = reviewRepository,
            lessonRepository = lessonRepository,
            bookingRepository = bookingRepository,
            userRepository = userRepository,
            teacherService = teacherService,
            auditLogService = auditLogService
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Build a TeacherProfile mock with a stubbed profile ID and user-account ID.
     * [userUid] defaults to [teacherUserUUID], which is always different from [studentUserId].
     */
    private fun buildTeacherMock(id: UUID = teacherProfileId, userUid: UUID = teacherUserUUID): TeacherProfile =
        mockk<TeacherProfile>().also { t ->
            every { t.id }     returns id
            every { t.userId } returns userUid
        }

    private fun buildStudentMock(): User = mockk<User>().also { u ->
        every { u.id }        returns studentUserId
        every { u.fullName }  returns "Test Student"
        every { u.avatarUrl } returns null
    }

    private fun buildLessonMock(
        status: LessonStatus = LessonStatus.COMPLETED,
        teacherId: UUID = teacherProfileId
    ): Lesson {
        val teacher = buildTeacherMock(teacherId)
        return mockk<Lesson>().also { l ->
            every { l.id }      returns lessonId
            every { l.title }   returns "Test Lesson"
            every { l.status }  returns status
            every { l.teacher } returns teacher
        }
    }

    private fun buildReviewMock(lesson: Lesson, student: User, teacher: TeacherProfile): Review =
        mockk<Review>().also { r ->
            every { r.id }        returns reviewId
            every { r.lesson }    returns lesson
            every { r.student }   returns student
            every { r.teacher }   returns teacher
            every { r.rating }    returns 5
            every { r.comment }   returns "Great lesson!"
            every { r.createdAt } returns Instant.now()
        }

    // ── Test Cases ────────────────────────────────────────────────────────────

    @Test
    fun submitReview_success_returnsReview() {
        val lesson  = buildLessonMock()
        val student = buildStudentMock()
        val teacher = buildTeacherMock()
        val request = SubmitReviewRequest(lessonId = lessonId, rating = 5, comment = "Great lesson!")
        val saved   = buildReviewMock(lesson, student, teacher)

        every { lessonRepository.findById(lessonId) }     returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
            lessonId, studentUserId, BookingStatus.CANCELLED
        ) } returns true
        every { reviewRepository.existsByStudentIdAndLessonId(studentUserId, lessonId) } returns false
        every { userRepository.findById(studentUserId) }  returns Optional.of(student)
        every { reviewRepository.save(any()) }            returns saved
        every { teacherService.recalculateAverageRating(teacherProfileId) } just runs

        val result = reviewService.submitReview(studentUserId, teacherProfileId, request)

        assert(result.id == reviewId)
        verify(exactly = 1) { reviewRepository.save(any()) }
        verify(exactly = 1) { teacherService.recalculateAverageRating(teacherProfileId) }
    }

    @Test
    fun submitReview_lessonNotFound_throwsNotFoundException() {
        val request = SubmitReviewRequest(lessonId = lessonId, rating = 4)

        every { lessonRepository.findById(lessonId) } returns Optional.empty()

        assertThrows<NotFoundException> {
            reviewService.submitReview(studentUserId, teacherProfileId, request)
        }
    }

    @Test
    fun submitReview_lessonBelongsToDifferentTeacher_throwsBadRequest() {
        val differentTeacherId = UUID.randomUUID()
        val lesson  = buildLessonMock(teacherId = differentTeacherId)
        val request = SubmitReviewRequest(lessonId = lessonId, rating = 4)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<BadRequestException> {
            reviewService.submitReview(studentUserId, teacherProfileId, request)
        }
        assert(ex.message == "Lesson does not belong to this teacher")
    }

    @Test
    fun submitReview_lessonNotCompleted_throwsBadRequest() {
        val lesson  = buildLessonMock(status = LessonStatus.SCHEDULED)
        val request = SubmitReviewRequest(lessonId = lessonId, rating = 3)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<BadRequestException> {
            reviewService.submitReview(studentUserId, teacherProfileId, request)
        }
        assert(ex.message == "Can only review completed lessons")
    }

    @Test
    fun submitReview_selfReview_throwsForbidden() {
        // Teacher whose user-account ID matches the student — explicit self-review guard
        val selfTeacher = mockk<TeacherProfile>().also { t ->
            every { t.id }     returns teacherProfileId
            every { t.userId } returns studentUserId   // same person as the submitting student
        }
        val lesson = mockk<Lesson>().also { l ->
            every { l.id }      returns lessonId
            every { l.title }   returns "Test Lesson"
            every { l.status }  returns LessonStatus.COMPLETED
            every { l.teacher } returns selfTeacher
        }
        val request = SubmitReviewRequest(lessonId = lessonId, rating = 5)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<ForbiddenException> {
            reviewService.submitReview(studentUserId, teacherProfileId, request)
        }
        assert(ex.message?.contains("own lesson") == true)
    }

    @Test
    fun submitReview_studentNotEnrolled_throwsForbidden() {
        val lesson  = buildLessonMock()
        val request = SubmitReviewRequest(lessonId = lessonId, rating = 4)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
            lessonId, studentUserId, BookingStatus.CANCELLED
        ) } returns false

        assertThrows<ForbiddenException> {
            reviewService.submitReview(studentUserId, teacherProfileId, request)
        }
    }

    @Test
    fun submitReview_duplicateReview_throwsConflict() {
        val lesson  = buildLessonMock()
        val request = SubmitReviewRequest(lessonId = lessonId, rating = 5)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
            lessonId, studentUserId, BookingStatus.CANCELLED
        ) } returns true
        every { reviewRepository.existsByStudentIdAndLessonId(studentUserId, lessonId) } returns true

        assertThrows<ConflictException> {
            reviewService.submitReview(studentUserId, teacherProfileId, request)
        }
    }

    @Test
    fun adminDeleteReview_success_deletesAndRecalculates() {
        val lesson  = buildLessonMock()
        val student = buildStudentMock()
        val teacher = buildTeacherMock()
        val review  = buildReviewMock(lesson, student, teacher)

        every { reviewRepository.findById(reviewId) }                       returns Optional.of(review)
        every { reviewRepository.delete(review) }                           just runs
        every { teacherService.recalculateAverageRating(teacherProfileId) } just runs

        reviewService.adminDeleteReview(reviewId)

        verify(exactly = 1) { reviewRepository.delete(any()) }
        verify(exactly = 1) { teacherService.recalculateAverageRating(teacherProfileId) }
    }

    @Test
    fun adminDeleteReview_reviewNotFound_throwsNotFoundException() {
        every { reviewRepository.findById(reviewId) } returns Optional.empty()

        assertThrows<NotFoundException> {
            reviewService.adminDeleteReview(reviewId)
        }
    }
}
