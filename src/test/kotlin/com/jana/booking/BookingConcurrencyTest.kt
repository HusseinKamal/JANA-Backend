package com.jana.booking

import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.auth.UserRole
import com.jana.common.ConflictException
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.lesson.LessonType
import com.jana.subject.Subject
import com.jana.subject.SubjectRepository
import com.jana.teacher.TeacherApprovalStatus
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.test.context.ActiveProfiles
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@Disabled("Requires Docker for Testcontainers - enable in CI where Docker is available")
// CI: To enable this test, remove @Disabled and ensure DOCKER_HOST is set.
// The test requires a live PostgreSQL container to verify PESSIMISTIC_WRITE locking.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@Testcontainers
class BookingConcurrencyTest {

    companion object {
        @Container
        @JvmStatic
        @ServiceConnection
        val postgres = PostgreSQLContainer<Nothing>("postgres:16-alpine").apply {
            withDatabaseName("jana_test")
            withUsername("jana")
            withPassword("jana_dev")
        }
    }

    @Autowired lateinit var bookingService: BookingService
    @Autowired lateinit var lessonRepository: LessonRepository
    @Autowired lateinit var bookingRepository: BookingRepository
    @Autowired lateinit var userRepository: UserRepository
    @Autowired lateinit var teacherRepository: TeacherRepository
    @Autowired lateinit var subjectRepository: SubjectRepository

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun createTestTeacher(): User {
        val teacher = userRepository.save(
            User(
                email         = "teacher_${UUID.randomUUID()}@test.com",
                role          = UserRole.TEACHER,
                emailVerified = true
            )
        )
        teacherRepository.save(TeacherProfile(user = teacher, teacherCode = "ABCD", approvalStatus = TeacherApprovalStatus.APPROVED))
        return teacher
    }

    private fun createTestStudent(n: Int): User =
        userRepository.save(
            User(
                email         = "student_${n}_${UUID.randomUUID()}@test.com",
                role          = UserRole.STUDENT,
                emailVerified = true
            )
        )

    private fun createTestLesson(teacher: User, subject: Subject, capacity: Int): Lesson {
        val teacherProfile = teacherRepository.findByUserId(teacher.id!!).orElseThrow()
        return lessonRepository.save(
            Lesson(
                teacher    = teacherProfile,
                subject    = subject,
                title      = "Concurrent Test Lesson ${UUID.randomUUID()}",
                startAt    = Instant.now().plusSeconds(3_600),
                endAt      = Instant.now().plusSeconds(7_200),
                timezone   = "UTC",
                price      = BigDecimal.ZERO,
                currency   = "EGP",
                capacity   = capacity,
                lessonType = if (capacity == 1) LessonType.ONE_TO_ONE else LessonType.GROUP,
                status     = LessonStatus.SCHEDULED
            )
        )
    }

    private fun runConcurrentBookings(
        lessonId: UUID,
        studentIds: List<UUID>,
        expectedSuccesses: Int
    ) {
        val threadCount  = studentIds.size
        val latch        = CountDownLatch(threadCount)
        val executor     = Executors.newFixedThreadPool(threadCount)
        val successCount = AtomicInteger(0)
        val conflictCount = AtomicInteger(0)

        studentIds.forEach { studentId ->
            executor.submit {
                try {
                    latch.countDown()
                    latch.await()          // all threads start at the same time
                    bookingService.bookLesson(studentId, CreateBookingRequest(lessonId))
                    successCount.incrementAndGet()
                } catch (ex: ConflictException) {
                    conflictCount.incrementAndGet()
                } catch (_: Exception) {
                    // other failures are unexpected but we count successes/conflicts
                }
            }
        }

        executor.shutdown()
        executor.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)

        assertEquals(expectedSuccesses, successCount.get(),
            "Expected exactly $expectedSuccesses successful booking(s)")
        assertEquals(threadCount - expectedSuccesses, conflictCount.get(),
            "Expected exactly ${threadCount - expectedSuccesses} ConflictException(s)")

        val lesson = lessonRepository.findById(lessonId).orElseThrow()
        assertEquals(expectedSuccesses, lesson.enrolledCount,
            "Expected enrolledCount=$expectedSuccesses")

        val confirmedCount = bookingRepository.countByLessonIdAndStatus(lessonId, BookingStatus.CONFIRMED)
        assertEquals(expectedSuccesses.toLong(), confirmedCount,
            "Expected $expectedSuccesses confirmed booking(s) in DB")
    }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    fun oneToOne_5ConcurrentStudents_exactly1Succeeds() {
        val subject  = subjectRepository.save(Subject("Concurrent Subject 1x1 ${UUID.randomUUID()}"))
        val teacher  = createTestTeacher()
        val lesson   = createTestLesson(teacher, subject, capacity = 1)
        val students = (1..5).map { createTestStudent(it) }

        runConcurrentBookings(
            lessonId          = lesson.id!!,
            studentIds        = students.map { it.id!! },
            expectedSuccesses = 1
        )
    }

    @Test
    fun group_6ConcurrentStudents_exactly3Succeed() {
        val subject  = subjectRepository.save(Subject("Concurrent Subject Group ${UUID.randomUUID()}"))
        val teacher  = createTestTeacher()
        val lesson   = createTestLesson(teacher, subject, capacity = 3)
        val students = (1..6).map { createTestStudent(it) }

        runConcurrentBookings(
            lessonId          = lesson.id!!,
            studentIds        = students.map { it.id!! },
            expectedSuccesses = 3
        )
    }
}
