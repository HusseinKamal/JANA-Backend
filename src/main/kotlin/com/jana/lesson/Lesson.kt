package com.jana.lesson

import com.jana.common.BaseEntity
import com.jana.subject.Subject
import com.jana.teacher.TeacherProfile
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.math.BigDecimal
import java.time.Instant

enum class LessonType { ONE_TO_ONE, GROUP }

enum class LessonStatus { DRAFT, SCHEDULED, LIVE, COMPLETED, CANCELLED }

@Entity
@Table(name = "lessons")
class Lesson(

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subject_id", nullable = false)
    var subject: Subject,

    @Column(nullable = false, length = 255)
    var title: String,

    @Column(columnDefinition = "TEXT")
    var description: String? = null,

    @Column(name = "start_at", nullable = false)
    var startAt: Instant,

    @Column(name = "end_at", nullable = false)
    var endAt: Instant,

    @Column(nullable = false)
    var timezone: String = "UTC",

    @Column(nullable = false, precision = 10, scale = 2)
    var price: BigDecimal = BigDecimal.ZERO,

    @Column(nullable = false, length = 10)
    var currency: String = "EGP",

    @Column(nullable = false)
    var capacity: Int = 1,

    @Column(name = "enrolled_count", nullable = false)
    var enrolledCount: Int = 0,

    @Enumerated(EnumType.STRING)
    @Column(name = "lesson_type", nullable = false)
    var lessonType: LessonType = LessonType.ONE_TO_ONE,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: LessonStatus = LessonStatus.DRAFT

) : BaseEntity()
