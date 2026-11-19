package com.jana.lesson

import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.Optional
import java.util.UUID



interface LessonRepository : JpaRepository<Lesson, UUID> {

    fun findAllByTeacherIdOrderByStartAtDesc(teacherId: UUID, pageable: Pageable): Page<Lesson>

    @Query(
        """
        SELECT l FROM Lesson l
        WHERE l.status = :status
          AND l.startAt >= :from
          AND (:subjectId IS NULL OR l.subject.id = :subjectId)
          AND (:teacherId IS NULL OR l.teacher.id = :teacherId)
        ORDER BY l.startAt ASC
        """
    )
    fun findScheduled(
        @Param("subjectId") subjectId: UUID?,
        @Param("teacherId") teacherId: UUID?,
        @Param("from") from: Instant,
        @Param("status") status: LessonStatus,
        pageable: Pageable
    ): Page<Lesson>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Lesson l WHERE l.id = :id")
    fun findByIdForUpdate(@Param("id") id: UUID): Optional<Lesson>

    @Query(
        """
        SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END
        FROM Lesson l
        WHERE l.teacher.id = :teacherId
          AND l.status IN :statuses
          AND l.startAt < :endAt
          AND l.endAt > :startAt
        """
    )
    fun hasConflict(
        @Param("teacherId") teacherId: UUID,
        @Param("statuses") statuses: Collection<LessonStatus>,
        @Param("startAt") startAt: Instant,
        @Param("endAt") endAt: Instant
    ): Boolean

    @Query(
        """
        SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END
        FROM Lesson l
        WHERE l.teacher.id = :teacherId
          AND l.status IN :statuses
          AND l.startAt < :endAt
          AND l.endAt > :startAt
          AND l.id != :excludeId
        """
    )
    fun hasConflictExcluding(
        @Param("teacherId") teacherId: UUID,
        @Param("statuses") statuses: Collection<LessonStatus>,
        @Param("startAt") startAt: Instant,
        @Param("endAt") endAt: Instant,
        @Param("excludeId") excludeId: UUID
    ): Boolean

    /**
     * Finds SCHEDULED lessons whose startAt falls in [windowStart, windowEnd).
     * JOIN FETCH teacher so lesson.teacher.userId is accessible outside a transaction
     * (used by NotificationScheduler which is not @Transactional).
     */
    @Query("""
        SELECT l FROM Lesson l JOIN FETCH l.teacher t
        WHERE l.status = 'SCHEDULED'
          AND l.startAt >= :windowStart
          AND l.startAt < :windowEnd
    """)
    fun findScheduledLessonsStartingBetween(
        @Param("windowStart") windowStart: Instant,
        @Param("windowEnd") windowEnd: Instant
    ): List<Lesson>

    fun findAllByTeacherIdAndStatusOrderByEndAtDesc(
        teacherId: UUID,
        status: LessonStatus,
        pageable: Pageable
    ): Page<Lesson>
}
