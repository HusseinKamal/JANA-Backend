package com.jana.payout

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.util.UUID

interface PayoutRepository : JpaRepository<TeacherPayout, UUID> {

    fun findAllByTeacherIdOrderByCreatedAtDesc(teacherId: UUID, pageable: Pageable): Page<TeacherPayout>

    fun findAllByOrderByCreatedAtDesc(pageable: Pageable): Page<TeacherPayout>

    @Query("""
        SELECT SUM(p.amount)
        FROM TeacherPayout p
        WHERE p.teacher.id = :teacherId
          AND p.status = :status
    """)
    fun sumPaidByTeacherId(
        @Param("teacherId") teacherId: UUID,
        @Param("status") status: PayoutStatus
    ): BigDecimal?

    fun findAllByTeacherIdAndStatusOrderByCreatedAtDesc(
        teacherId: UUID,
        status: PayoutStatus
    ): List<TeacherPayout>
}
