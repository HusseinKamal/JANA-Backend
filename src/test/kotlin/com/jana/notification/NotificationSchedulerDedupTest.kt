package com.jana.notification

import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.teacher.TeacherProfile
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

class NotificationSchedulerDedupTest {

    private lateinit var lessonRepository: LessonRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository
    private lateinit var notificationService: NotificationService
    private lateinit var notificationRepository: NotificationRepository
    private lateinit var scheduler: NotificationScheduler

    private val lessonId      = UUID.randomUUID()
    private val teacherUserId = UUID.randomUUID()
    private val studentId1    = UUID.randomUUID()
    private val studentId2    = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        lessonRepository              = mockk()
        bookingRepository             = mockk()
        studentSubscriptionRepository = mockk()
        notificationService           = mockk()
        notificationRepository        = mockk()

        // createInternal is a no-op by default
        every {
            notificationService.createInternal(
                userId      = any(),
                type        = any(),
                title       = any(),
                body        = any(),
                actionType  = any(),
                actionValue = any(),
                imageUrl    = any(),
                meta        = any()
            )
        } just runs

        // Set up a lesson with 2 enrolled students
        val teacherProfile = mockk<TeacherProfile>().also { every { it.userId } returns teacherUserId }
        val lesson = mockk<Lesson>().also {
            every { it.id }            returns lessonId
            every { it.title }         returns "Math Lesson"
            every { it.enrolledCount } returns 2
            every { it.teacher }       returns teacherProfile
        }

        every { lessonRepository.findScheduledLessonsStartingBetween(any(), any()) } returns listOf(lesson)
        every {
            bookingRepository.findStudentIdsByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
        } returns listOf(studentId1, studentId2)

        scheduler = NotificationScheduler(
            lessonRepository              = lessonRepository,
            bookingRepository             = bookingRepository,
            studentSubscriptionRepository = studentSubscriptionRepository,
            notificationService           = notificationService,
            notificationRepository        = notificationRepository
        )
    }

    // ── Test 1: Dedup active → student notifications skipped, teacher still fires ──

    @Test
    fun sendLessonStartingReminders_alreadySentRecently_skipsNotification() {
        // Both students have already received a notification in the last 60 minutes
        every {
            notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
                any(), any(), any(), any()
            )
        } returns true

        scheduler.sendLessonStartingReminders()

        // No student notifications should fire
        verify(exactly = 0) {
            notificationService.createInternal(
                userId      = eq(studentId1),
                type        = any(),
                title       = any(),
                body        = any(),
                actionType  = any(),
                actionValue = any(),
                imageUrl    = any(),
                meta        = any()
            )
        }
        verify(exactly = 0) {
            notificationService.createInternal(
                userId      = eq(studentId2),
                type        = any(),
                title       = any(),
                body        = any(),
                actionType  = any(),
                actionValue = any(),
                imageUrl    = any(),
                meta        = any()
            )
        }

        // Teacher notification is not deduplicated — it must still fire
        verify(exactly = 1) {
            notificationService.createInternal(
                userId      = eq(teacherUserId),
                type        = any(),
                title       = any(),
                body        = any(),
                actionType  = any(),
                actionValue = any(),
                imageUrl    = any(),
                meta        = any()
            )
        }
    }

    // ── Test 2: No recent notification → all notifications sent ──────────────

    @Test
    fun sendLessonStartingReminders_notSentRecently_sendsNotification() {
        // No recent notifications for either student
        every {
            notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
                any(), any(), any(), any()
            )
        } returns false

        scheduler.sendLessonStartingReminders()

        // 2 students + 1 teacher = 3 notifications total
        verify(exactly = 3) {
            notificationService.createInternal(
                userId      = any(),
                type        = eq("LESSON_STARTING_SOON"),
                title       = any(),
                body        = any(),
                actionType  = any(),
                actionValue = any(),
                imageUrl    = any(),
                meta        = any()
            )
        }
    }
}
