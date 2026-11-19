package com.jana.payout

import com.jana.audit.AuditAction
import com.jana.audit.AuditLogService
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.booking.PaymentStatus
import com.jana.common.NotFoundException
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.util.UUID

@Service
class PayoutService(
    private val payoutRepository: PayoutRepository,
    private val teacherRepository: TeacherRepository,
    private val lessonRepository: LessonRepository,
    private val bookingRepository: BookingRepository,
    private val auditLogService: AuditLogService
) {

    // ── Teacher-facing ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    fun getEarningsSummary(teacherUserId: UUID): EarningsSummaryResponse {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return buildEarningsSummary(teacher)
    }

    @Transactional(readOnly = true)
    fun getLessonEarnings(teacherUserId: UUID, pageable: Pageable): Page<LessonEarningsResponse> {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return buildLessonEarningsPage(teacher, pageable)
    }

    @Transactional(readOnly = true)
    fun getMyPayouts(teacherUserId: UUID, pageable: Pageable): Page<PayoutResponse> {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return payoutRepository
            .findAllByTeacherIdOrderByCreatedAtDesc(teacher.id!!, pageable)
            .map { it.toResponse() }
    }

    // ── Admin-facing ──────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    fun getAdminPayoutsList(pageable: Pageable): Page<PayoutResponse> =
        payoutRepository.findAllByOrderByCreatedAtDesc(pageable).map { it.toResponse() }

    @Transactional
    fun createPayout(request: CreatePayoutRequest, actorId: UUID? = null): PayoutResponse {
        val teacher = teacherRepository.findById(request.teacherProfileId)
            .orElseThrow { NotFoundException("Teacher profile not found") }

        val payout = TeacherPayout(
            teacher     = teacher,
            amount      = request.amount,
            currency    = request.currency,
            channel     = request.channel,
            periodStart = request.periodStart?.let { Instant.parse(it) },
            periodEnd   = request.periodEnd?.let { Instant.parse(it) },
            notes       = request.notes
        )

        val saved = payoutRepository.save(payout)
        auditLogService.record(
            actorId    = actorId,
            action     = AuditAction.PAYOUT_CREATED,
            entityType = "TeacherPayout",
            entityId   = saved.id!!.toString(),
            newValue   = mapOf(
                "teacherId" to request.teacherProfileId.toString(),
                "amount"    to request.amount.toString(),
                "channel"   to (request.channel?.name ?: "BANK_TRANSFER")
            )
        )
        return saved.toResponse()
    }

    @Transactional
    fun updatePayoutStatus(payoutId: UUID, request: UpdatePayoutStatusRequest, actorId: UUID? = null): PayoutResponse {
        val payout = payoutRepository.findById(payoutId)
            .orElseThrow { NotFoundException("Payout not found") }

        val oldStatus = payout.status
        payout.status = request.status
        request.notes?.let { payout.notes = it }

        val saved = payoutRepository.save(payout)
        auditLogService.record(
            actorId    = actorId,
            action     = AuditAction.PAYOUT_STATUS_CHANGED,
            entityType = "TeacherPayout",
            entityId   = payoutId.toString(),
            oldValue   = mapOf("status" to oldStatus.name),
            newValue   = mapOf("status" to request.status.name)
        )
        return saved.toResponse()
    }

    @Transactional(readOnly = true)
    fun getTeacherEarningsSummaryForAdmin(teacherProfileId: UUID): EarningsSummaryResponse {
        val teacher = teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return buildEarningsSummary(teacher)
    }

    @Transactional(readOnly = true)
    fun getTeacherLessonEarningsForAdmin(teacherProfileId: UUID, pageable: Pageable): Page<LessonEarningsResponse> {
        val teacher = teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return buildLessonEarningsPage(teacher, pageable)
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun buildEarningsSummary(teacher: TeacherProfile): EarningsSummaryResponse {
        val lessonEarnings = calculateLessonEarnings(teacher)
        val shareMultiplier = BigDecimal(teacher.revenueSharePct)
            .divide(BigDecimal(100), 10, RoundingMode.HALF_UP)

        val totalGross = lessonEarnings
            .fold(BigDecimal.ZERO) { acc, it -> acc + it.grossEarnings }
            .setScale(2, RoundingMode.HALF_UP)
        val totalNet   = (totalGross * shareMultiplier).setScale(2, RoundingMode.HALF_UP)

        val totalPaidOut  = (payoutRepository.sumPaidByTeacherId(teacher.id!!, PayoutStatus.PAID)
            ?: BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        val pendingPayout = (totalNet - totalPaidOut).max(BigDecimal.ZERO)
            .setScale(2, RoundingMode.HALF_UP)

        return EarningsSummaryResponse(
            teacherId             = teacher.id!!,
            revenueSharePct       = teacher.revenueSharePct,
            totalGrossEarnings    = totalGross,
            totalNetEarnings      = totalNet,
            totalPaidOut          = totalPaidOut,
            pendingPayout         = pendingPayout,
            completedLessonsCount = lessonEarnings.size.toLong(),
            paidBookingsCount     = lessonEarnings.sumOf { it.paidBookingsCount },
            currency              = "EGP"
        )
    }

    /** Returns a paginated page of lesson earnings for teacher-facing endpoints. */
    private fun buildLessonEarningsPage(
        teacher: TeacherProfile,
        pageable: Pageable
    ): Page<LessonEarningsResponse> {
        val shareMultiplier = BigDecimal(teacher.revenueSharePct)
            .divide(BigDecimal(100), 10, RoundingMode.HALF_UP)

        return lessonRepository
            .findAllByTeacherIdAndStatusOrderByEndAtDesc(teacher.id!!, LessonStatus.COMPLETED, pageable)
            .map { lesson ->
                val paidCount = bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(
                    lesson.id!!, PaymentStatus.PAID, BookingStatus.CANCELLED
                )
                val gross = lesson.price.multiply(BigDecimal(paidCount))
                val net   = gross.multiply(shareMultiplier).setScale(2, RoundingMode.HALF_UP)
                LessonEarningsResponse(
                    lessonId          = lesson.id!!,
                    lessonTitle       = lesson.title,
                    completedAt       = lesson.endAt,
                    lessonPrice       = lesson.price,
                    currency          = lesson.currency,
                    paidBookingsCount = paidCount,
                    grossEarnings     = gross,
                    netEarnings       = net
                )
            }
    }

    /**
     * Fetches ALL completed lessons (unpaged) and computes per-lesson earnings.
     * Used internally by [buildEarningsSummary] to aggregate totals.
     */
    private fun calculateLessonEarnings(teacher: TeacherProfile): List<LessonEarningsResponse> {
        val shareMultiplier = BigDecimal(teacher.revenueSharePct)
            .divide(BigDecimal(100), 10, RoundingMode.HALF_UP)

        return lessonRepository
            .findAllByTeacherIdAndStatusOrderByEndAtDesc(
                teacher.id!!, LessonStatus.COMPLETED, Pageable.unpaged()
            )
            .content
            .map { lesson ->
                val paidCount = bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(
                    lesson.id!!, PaymentStatus.PAID, BookingStatus.CANCELLED
                )
                val gross = lesson.price.multiply(BigDecimal(paidCount))
                val net   = gross.multiply(shareMultiplier).setScale(2, RoundingMode.HALF_UP)
                LessonEarningsResponse(
                    lessonId          = lesson.id!!,
                    lessonTitle       = lesson.title,
                    completedAt       = lesson.endAt,
                    lessonPrice       = lesson.price,
                    currency          = lesson.currency,
                    paidBookingsCount = paidCount,
                    grossEarnings     = gross,
                    netEarnings       = net
                )
            }
    }
}
