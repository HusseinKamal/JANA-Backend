package com.jana.payout

import com.jana.audit.AuditLogService
import com.jana.auth.User
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.booking.PaymentStatus
import com.jana.common.NotFoundException
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import java.math.BigDecimal
import java.time.Instant
import java.util.Optional
import java.util.UUID

class PayoutServiceTest {

    // ── Mocks ─────────────────────────────────────────────────────────────────
    private lateinit var payoutRepository: PayoutRepository
    private lateinit var teacherRepository: TeacherRepository
    private lateinit var lessonRepository: LessonRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var auditLogService: AuditLogService

    // ── SUT ───────────────────────────────────────────────────────────────────
    private lateinit var payoutService: PayoutService

    // ── Shared IDs ────────────────────────────────────────────────────────────
    private val teacherUserId    = UUID.randomUUID()
    private val teacherProfileId = UUID.randomUUID()
    private val lesson1Id        = UUID.randomUUID()
    private val lesson2Id        = UUID.randomUUID()
    private val payoutId         = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        payoutRepository  = mockk()
        teacherRepository = mockk()
        lessonRepository  = mockk()
        bookingRepository = mockk()
        auditLogService   = mockk(relaxed = true)

        payoutService = PayoutService(
            payoutRepository  = payoutRepository,
            teacherRepository = teacherRepository,
            lessonRepository  = lessonRepository,
            bookingRepository = bookingRepository,
            auditLogService   = auditLogService
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildTeacher(revenueSharePct: Int = 92): TeacherProfile {
        val user = mockk<User> {
            every { fullName } returns "Test Teacher"
            every { id }       returns teacherUserId
        }
        return mockk<TeacherProfile> {
            every { id }                      returns teacherProfileId
            every { this@mockk.revenueSharePct } returns revenueSharePct
            every { this@mockk.user }            returns user
        }
    }

    private fun buildLesson(id: UUID, price: BigDecimal): Lesson =
        mockk<Lesson> {
            every { this@mockk.id }  returns id
            every { title }          returns "Lesson $id"
            every { endAt }          returns Instant.now()
            every { this@mockk.price }    returns price
            every { currency }       returns "EGP"
        }

    private fun buildPayout(teacher: TeacherProfile, amount: BigDecimal = BigDecimal("100.00")): TeacherPayout =
        mockk<TeacherPayout> {
            every { id }                      returns payoutId
            every { this@mockk.teacher }      returns teacher
            every { this@mockk.amount }       returns amount
            every { this@mockk.currency }     returns "EGP"
            every { this@mockk.channel }      returns PayoutChannel.BANK_TRANSFER
            every { this@mockk.status }       returns PayoutStatus.PENDING
            every { periodStart }             returns null
            every { periodEnd }               returns null
            every { notes }                   returns null
            every { createdAt }               returns Instant.now()
        }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    fun getEarningsSummary_noCompletedLessons_returnsZeroes() {
        val teacher = buildTeacher()
        every { teacherRepository.findByUserId(teacherUserId) } returns Optional.of(teacher)
        every {
            lessonRepository.findAllByTeacherIdAndStatusOrderByEndAtDesc(
                teacherProfileId, LessonStatus.COMPLETED, any()
            )
        } returns PageImpl(emptyList())
        every {
            payoutRepository.sumPaidByTeacherId(teacherProfileId, PayoutStatus.PAID)
        } returns null

        val result = payoutService.getEarningsSummary(teacherUserId)

        assertEquals(BigDecimal("0.00"), result.totalGrossEarnings)
        assertEquals(BigDecimal("0.00"), result.totalNetEarnings)
        assertEquals(BigDecimal("0.00"), result.totalPaidOut)
        assertEquals(BigDecimal("0.00"), result.pendingPayout)
        assertEquals(0L, result.completedLessonsCount)
        assertEquals(0L, result.paidBookingsCount)
        assertEquals("EGP", result.currency)
    }

    @Test
    fun getEarningsSummary_withCompletedLessons_calculatesCorrectly() {
        val teacher  = buildTeacher(revenueSharePct = 92)
        val lesson1  = buildLesson(lesson1Id, BigDecimal("100.00"))
        val lesson2  = buildLesson(lesson2Id, BigDecimal("150.00"))
        val paidOut  = BigDecimal("50.00")

        every { teacherRepository.findByUserId(teacherUserId) } returns Optional.of(teacher)
        every {
            lessonRepository.findAllByTeacherIdAndStatusOrderByEndAtDesc(
                teacherProfileId, LessonStatus.COMPLETED, any()
            )
        } returns PageImpl(listOf(lesson1, lesson2))
        every {
            bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(
                lesson1Id, PaymentStatus.PAID, BookingStatus.CANCELLED
            )
        } returns 2L
        every {
            bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(
                lesson2Id, PaymentStatus.PAID, BookingStatus.CANCELLED
            )
        } returns 1L
        every {
            payoutRepository.sumPaidByTeacherId(teacherProfileId, PayoutStatus.PAID)
        } returns paidOut

        val result = payoutService.getEarningsSummary(teacherUserId)

        // gross: lesson1=200 + lesson2=150 = 350
        assertEquals(BigDecimal("350.00"), result.totalGrossEarnings)
        // net: 350 * 0.92 = 322.00
        assertEquals(BigDecimal("322.00"), result.totalNetEarnings)
        assertEquals(paidOut, result.totalPaidOut)
        // pending: 322.00 - 50.00 = 272.00
        assertEquals(BigDecimal("272.00"), result.pendingPayout)
        assertEquals(2L, result.completedLessonsCount)
        assertEquals(3L, result.paidBookingsCount)
    }

    @Test
    fun getEarningsSummary_revenueShareApplied() {
        val teacher = buildTeacher(revenueSharePct = 80)
        val lesson  = buildLesson(lesson1Id, BigDecimal("100.00"))

        every { teacherRepository.findByUserId(teacherUserId) } returns Optional.of(teacher)
        every {
            lessonRepository.findAllByTeacherIdAndStatusOrderByEndAtDesc(
                teacherProfileId, LessonStatus.COMPLETED, any()
            )
        } returns PageImpl(listOf(lesson))
        every {
            bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(
                lesson1Id, PaymentStatus.PAID, BookingStatus.CANCELLED
            )
        } returns 1L
        every {
            payoutRepository.sumPaidByTeacherId(teacherProfileId, PayoutStatus.PAID)
        } returns BigDecimal.ZERO

        val result = payoutService.getEarningsSummary(teacherUserId)

        // gross = 100, net = 100 * 0.80 = 80.00
        assertEquals(BigDecimal("80.00"), result.totalNetEarnings)
        assertEquals(80, result.revenueSharePct)
    }

    @Test
    fun getEarningsSummary_pendingPayout_isNeverNegative() {
        val teacher = buildTeacher()
        val lesson  = buildLesson(lesson1Id, BigDecimal("100.00"))

        every { teacherRepository.findByUserId(teacherUserId) } returns Optional.of(teacher)
        every {
            lessonRepository.findAllByTeacherIdAndStatusOrderByEndAtDesc(
                teacherProfileId, LessonStatus.COMPLETED, any()
            )
        } returns PageImpl(listOf(lesson))
        every {
            bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(
                lesson1Id, PaymentStatus.PAID, BookingStatus.CANCELLED
            )
        } returns 1L
        // paidOut exceeds net earnings
        every {
            payoutRepository.sumPaidByTeacherId(teacherProfileId, PayoutStatus.PAID)
        } returns BigDecimal("999.00")

        val result = payoutService.getEarningsSummary(teacherUserId)

        assertTrue(result.pendingPayout >= BigDecimal.ZERO) { "pendingPayout must not be negative" }
        assertEquals(BigDecimal("0.00"), result.pendingPayout)
    }

    @Test
    fun getLessonEarnings_paginatedCorrectly() {
        val teacher  = buildTeacher()
        val lesson   = buildLesson(lesson1Id, BigDecimal("200.00"))
        val pageable = PageRequest.of(0, 10)
        val page     = PageImpl(listOf(lesson), pageable, 1)

        every { teacherRepository.findByUserId(teacherUserId) } returns Optional.of(teacher)
        every {
            lessonRepository.findAllByTeacherIdAndStatusOrderByEndAtDesc(
                teacherProfileId, LessonStatus.COMPLETED, pageable
            )
        } returns page
        every {
            bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(
                lesson1Id, PaymentStatus.PAID, BookingStatus.CANCELLED
            )
        } returns 3L

        val result = payoutService.getLessonEarnings(teacherUserId, pageable)

        assertEquals(1, result.totalElements)
        val item = result.content[0]
        assertEquals(lesson1Id, item.lessonId)
        assertEquals(3L, item.paidBookingsCount)
        // gross = 200 * 3 = 600
        assertEquals(BigDecimal("600.00"), item.grossEarnings)
        // net = 600 * 0.92 = 552.00
        assertEquals(BigDecimal("552.00"), item.netEarnings)
    }

    @Test
    fun createPayout_teacherNotFound_throwsNotFound() {
        val request = CreatePayoutRequest(
            teacherProfileId = UUID.randomUUID(),
            amount           = BigDecimal("100.00")
        )
        every { teacherRepository.findById(request.teacherProfileId) } returns Optional.empty()

        assertThrows<NotFoundException> {
            payoutService.createPayout(request)
        }
    }

    @Test
    fun createPayout_success_savesPayout() {
        val teacher = buildTeacher()
        val request = CreatePayoutRequest(
            teacherProfileId = teacherProfileId,
            amount           = BigDecimal("250.00"),
            currency         = "EGP",
            channel          = PayoutChannel.INSTAPAY,
            notes            = "Month 1"
        )
        val savedPayout = buildPayout(teacher, request.amount)

        every { teacherRepository.findById(teacherProfileId) } returns Optional.of(teacher)
        val payoutSlot = slot<TeacherPayout>()
        every { payoutRepository.save(capture(payoutSlot)) } returns savedPayout

        val result = payoutService.createPayout(request)

        assertEquals(payoutId, result.id)
        verify(exactly = 1) { payoutRepository.save(any()) }
        assertEquals(request.amount, payoutSlot.captured.amount)
        assertEquals(request.channel, payoutSlot.captured.channel)
    }

    @Test
    fun updatePayoutStatus_toPaid_success() {
        val teacher = buildTeacher()
        val payout  = mockk<TeacherPayout>(relaxed = true) {
            every { id }                 returns payoutId
            every { this@mockk.teacher } returns teacher
            every { amount }             returns BigDecimal("100.00")
            every { currency }           returns "EGP"
            every { channel }            returns PayoutChannel.BANK_TRANSFER
            every { status }             returns PayoutStatus.PAID
            every { periodStart }        returns null
            every { periodEnd }          returns null
            every { notes }              returns null
            every { createdAt }          returns Instant.now()
        }
        val request = UpdatePayoutStatusRequest(status = PayoutStatus.PAID)

        every { payoutRepository.findById(payoutId) } returns Optional.of(payout)
        every { payoutRepository.save(payout) }       returns payout

        val result = payoutService.updatePayoutStatus(payoutId, request)

        assertEquals(PayoutStatus.PAID, result.status)
        verify(exactly = 1) { payoutRepository.save(payout) }
    }

    @Test
    fun getMyPayouts_returnsPaginatedForTeacher() {
        val teacher  = buildTeacher()
        val payout   = buildPayout(teacher)
        val pageable = PageRequest.of(0, 10)
        val page     = PageImpl(listOf(payout), pageable, 1)

        every { teacherRepository.findByUserId(teacherUserId) } returns Optional.of(teacher)
        every {
            payoutRepository.findAllByTeacherIdOrderByCreatedAtDesc(teacherProfileId, pageable)
        } returns page

        val result = payoutService.getMyPayouts(teacherUserId, pageable)

        assertEquals(1, result.totalElements)
        assertEquals(payoutId, result.content[0].id)
        assertEquals(teacherProfileId, result.content[0].teacherId)
    }
}
