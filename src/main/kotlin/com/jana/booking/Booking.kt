package com.jana.booking

import com.jana.auth.User
import com.jana.common.BaseEntity
import com.jana.lesson.Lesson
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant

enum class BookingStatus { CONFIRMED, CANCELLED, ATTENDED }

enum class PaymentStatus { PENDING, PAID, REFUNDED, WAIVED }

/**
 * Stub entity — FEAT-002 completes the full implementation.
 * Exists here so LessonService can reference BookingStatus and cascade cancellations.
 */
@Entity
@Table(name = "bookings")
class Booking(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lesson_id", nullable = false)
    var lesson: Lesson,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    var student: User,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: BookingStatus = BookingStatus.CONFIRMED,

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false)
    var paymentStatus: PaymentStatus = PaymentStatus.PENDING,

    @Column(name = "booked_at", nullable = false)
    var bookedAt: Instant = Instant.now(),

    @Column(name = "cancelled_at")
    var cancelledAt: Instant? = null

) : BaseEntity()
