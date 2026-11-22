package com.jana.subscription

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.Optional
import java.util.UUID

interface SubscriptionPlanRepository : JpaRepository<SubscriptionPlan, UUID> {
    fun findAllByStatus(status: PlanStatus): List<SubscriptionPlan>
    fun findAllByOrderByPriceAsc(): List<SubscriptionPlan>
    fun existsByNameIgnoreCase(name: String): Boolean
    fun findAllByTeacherIdAndStatus(teacherId: UUID, status: PlanStatus): List<SubscriptionPlan>
    fun findAllByTeacherId(teacherId: UUID): List<SubscriptionPlan>
}

interface StudentSubscriptionRepository : JpaRepository<StudentSubscription, UUID> {

    /**
     * Returns all ACTIVE subscriptions for a student whose endAt is after [now],
     * ordered by endAt descending (most recently expiring last).
     * Callers must call .firstOrNull() to get the single "current" subscription.
     * Returning a List instead of Optional avoids a NonUniqueResultException if
     * duplicate active rows somehow exist.
     */
    @Query("""
        SELECT s FROM StudentSubscription s
        WHERE s.student.id = :studentId
          AND s.status = 'ACTIVE'
          AND s.endAt > :now
        ORDER BY s.endAt DESC
    """)
    fun findActiveByStudentId(
        @Param("studentId") studentId: UUID,
        @Param("now") now: Instant
    ): List<StudentSubscription>

    fun findAllByStudentIdOrderByCreatedAtDesc(studentId: UUID): List<StudentSubscription>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StudentSubscription s WHERE s.id = :id")
    fun findByIdForUpdate(@Param("id") id: UUID): Optional<StudentSubscription>

    /**
     * Returns ACTIVE subscriptions expiring in [windowStart, windowEnd).
     * JOIN FETCH student and plan so their fields are accessible outside a transaction
     * in NotificationScheduler.
     */
    @Query("""
        SELECT s FROM StudentSubscription s
        JOIN FETCH s.student
        JOIN FETCH s.plan
        WHERE s.status = 'ACTIVE'
          AND s.endAt >= :windowStart
          AND s.endAt < :windowEnd
    """)
    fun findExpiringBetween(
        @Param("windowStart") windowStart: Instant,
        @Param("windowEnd") windowEnd: Instant
    ): List<StudentSubscription>
}
