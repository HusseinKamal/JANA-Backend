package com.jana.notification

import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.subscription.StudentSubscription
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.subscription.SubscriptionPlan
import com.jana.teacher.TeacherProfile
import com.jana.auth.User
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

class NotificationSchedulerTest {

    private lateinit var lessonRepository: LessonRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository
    private lateinit var notificationService: NotificationService
    private lateinit var notificationRepository: NotificationRepository

    private lateinit var scheduler: NotificationScheduler

    @BeforeEach
    fun setUp() {
        lessonRepository              = mockk()
        bookingRepository             = mockk()
        studentSubscriptionRepository = mockk()
        notificationService           = mockk()
        notificationRepository        = mockk()

        // Dedup check returns false by default: all notifications pass through
        every {
            notificationRepository.existsByUserIdAndTypeAndActionValueAndCreatedAtAfter(
                any(), any(), any(), any()
            )
        } returns false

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

        scheduler = NotificationScheduler(
            lessonRepository              = lessonRepository,
            bookingRepository             = bookingRepository,
            studentSubscriptionRepository = studentSubscriptionRepository,
            notificationService           = notificationService,
            notificationRepository        = notificationRepository
        )
    }

    // ── 1: Finds upcoming lessons and sends notifications ─────────────────────

    @Test
    fun sendLessonStartingReminders_findsUpcomingLessons_sendsNotifications() {
        val lessonId      = UUID.randomUUID()
        val teacherUserId = UUID.randomUUID()
        val studentId1    = UUID.randomUUID()
        val studentId2    = UUID.randomUUID()

        val teacherProfile = mockk<TeacherProfile>().also { every { it.userId } returns teacherUserId }
        val lesson = mockk<Lesson>().also {
            every { it.id }           returns lessonId
            every { it.title }        returns "Math Lesson"
            every { it.enrolledCount } returns 2
            every { it.teacher }      returns teacherProfile
        }

        every { lessonRepository.findScheduledLessonsStartingBetween(any(), any()) } returns listOf(lesson)
        every { bookingRepository.findStudentIdsByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED) } returns listOf(studentId1, studentId2)

        scheduler.sendLessonStartingReminders()

        // 2 students + 1 teacher = 3 notifications
        verify(exactly = 3) {
            notificationService.createInternal(
                userId      = any(),
                type        = "LESSON_STARTING_SOON",
                title       = any(),
                body        = any(),
                actionType  = any(),
                actionValue = any(),
                imageUrl    = any(),
                meta        = any()
            )
        }

        // Teacher notification mentions enrolled count
        verify {
            notificationService.createInternal(
                userId     = teacherUserId,
                type       = "LESSON_STARTING_SOON",
                title      = any(),
                body       = match { it != null && it.contains("2 student(s)") },
                actionType = any(),
                actionValue = any(),
                imageUrl   = any(),
                meta       = any()
            )
        }
    }

    // ── 2: Finds expiring subscriptions and sends reminders ───────────────────

    @Test
    fun sendSubscriptionExpiryReminders_findsExpiringSubscriptions_sendsNotifications() {
        val studentId = UUID.randomUUID()
        val student   = mockk<User>().also { every { it.id } returns studentId }
        val plan      = mockk<SubscriptionPlan>().also { every { it.name } returns "Basic" }

        val subscription = mockk<StudentSubscription>().also {
            every { it.id }      returns UUID.randomUUID()
            every { it.student } returns student
            every { it.plan }    returns plan
        }

        every { studentSubscriptionRepository.findExpiringBetween(any(), any()) } returns listOf(subscription)

        scheduler.sendSubscriptionExpiryReminders()

        verify {
            notificationService.createInternal(
                userId     = studentId,
                type       = "SUBSCRIPTION_EXPIRING",
                title      = any(),
                body       = match { it != null && it.contains("Basic") },
                actionType = any(),
                actionValue = any(),
                imageUrl   = any(),
                meta       = any()
            )
        }
    }

    // ── 3: No upcoming lessons — sends nothing ────────────────────────────────

    @Test
    fun sendLessonStartingReminders_noUpcomingLessons_sendsNothing() {
        every { lessonRepository.findScheduledLessonsStartingBetween(any(), any()) } returns emptyList()

        scheduler.sendLessonStartingReminders()

        verify(exactly = 0) {
            notificationService.createInternal(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }
}
