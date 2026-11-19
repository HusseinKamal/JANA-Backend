package com.jana.booking

import com.jana.auth.User
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface BookingRepository : JpaRepository<Booking, UUID> {

    fun findAllByStudentIdOrderByBookedAtDesc(studentId: UUID, pageable: Pageable): Page<Booking>

    /** Returns true if a non-cancelled booking already exists for the given lesson and student. */
    fun existsByLessonIdAndStudentIdAndStatusNot(
        lessonId: UUID,
        studentId: UUID,
        status: BookingStatus
    ): Boolean

    /** Returns true if a CONFIRMED (or any specific-status) booking exists for the given lesson and student. */
    fun existsByLessonIdAndStudentIdAndStatus(
        lessonId: UUID,
        studentId: UUID,
        status: BookingStatus
    ): Boolean

    fun findAllByLessonIdAndStatus(lessonId: UUID, status: BookingStatus): List<Booking>

    @Query(
        value = """
            SELECT b FROM Booking b JOIN FETCH b.lesson l
            WHERE b.student.id = :studentId
              AND b.status = :status
              AND l.startAt >= :from
            ORDER BY l.startAt ASC
        """,
        countQuery = """
            SELECT COUNT(b) FROM Booking b JOIN b.lesson l
            WHERE b.student.id = :studentId
              AND b.status = :status
              AND l.startAt >= :from
        """
    )
    fun findUpcomingForStudent(
        @Param("studentId") studentId: UUID,
        @Param("from") from: Instant,
        @Param("status") status: BookingStatus,
        pageable: Pageable
    ): Page<Booking>

    @Query(
        value = """
            SELECT DISTINCT b.student FROM Booking b JOIN b.lesson l
            WHERE l.teacher.id = :teacherProfileId
              AND b.status = :status
        """,
        countQuery = """
            SELECT COUNT(DISTINCT b.student.id) FROM Booking b JOIN b.lesson l
            WHERE l.teacher.id = :teacherProfileId
              AND b.status = :status
        """
    )
    fun findStudentsByTeacher(
        @Param("teacherProfileId") teacherProfileId: UUID,
        @Param("status") status: BookingStatus,
        pageable: Pageable
    ): Page<User>

    fun countByLessonIdAndStatus(lessonId: UUID, status: BookingStatus): Long

    /**
     * Returns student User IDs for a given lesson and booking status.
     * Returns plain UUIDs to avoid lazy-loading the student association
     * in contexts without an active Hibernate session (e.g. NotificationScheduler).
     */
    @Query("SELECT b.student.id FROM Booking b WHERE b.lesson.id = :lessonId AND b.status = :status")
    fun findStudentIdsByLessonIdAndStatus(
        @Param("lessonId") lessonId: UUID,
        @Param("status") status: BookingStatus
    ): List<UUID>

    /**
     * Counts bookings for a lesson where payment has been made and the booking is not in [status].
     * Used for earnings calculations — counts only paid, non-cancelled bookings.
     */
    fun countByLessonIdAndPaymentStatusAndStatusNot(
        lessonId: UUID,
        paymentStatus: PaymentStatus,
        status: BookingStatus
    ): Long
}
