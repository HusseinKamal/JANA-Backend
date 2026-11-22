package com.jana.course

import com.jana.student.StudentProfile
import com.jana.teacher.TeacherProfile
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.UpdateTimestamp
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

enum class CourseLevel { BEGINNER, INTERMEDIATE, ADVANCED }
enum class VideoStatus { PROCESSING, READY, FAILED }
enum class CoursePurchaseStatus { PENDING, COMPLETED, REFUNDED }

// ── Course ───────────────────────────────────────────────────────────────────

@Entity
@Table(name = "courses")
class Course(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @Column(name = "teacher_id", insertable = false, updatable = false)
    val teacherId: UUID? = null,

    @Column(nullable = false)
    var title: String,

    @Column(columnDefinition = "TEXT")
    var description: String? = null,

    @Column(name = "thumbnail_url")
    var thumbnailUrl: String? = null,

    @Column(nullable = false, precision = 10, scale = 2)
    var price: BigDecimal = BigDecimal.ZERO,

    @Column(nullable = false, length = 3)
    var currency: String = "EGP",

    @Enumerated(EnumType.STRING)
    @Column
    var level: CourseLevel? = null,

    @Column(name = "is_published", nullable = false)
    var isPublished: Boolean = false,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null,

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant? = null
)

// ── Unit ─────────────────────────────────────────────────────────────────────

@Entity
@Table(name = "units")
class CourseUnit(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    var course: Course,

    @Column(name = "course_id", insertable = false, updatable = false)
    val courseId: UUID? = null,

    @Column(nullable = false)
    var title: String,

    @Column(columnDefinition = "TEXT")
    var description: String? = null,

    @Column(name = "sort_order", nullable = false)
    var sortOrder: Int = 0,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null,

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant? = null
)

// ── RecordedLesson ────────────────────────────────────────────────────────────

@Entity
@Table(name = "recorded_lessons")
class RecordedLesson(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    var unit: CourseUnit,

    @Column(name = "unit_id", insertable = false, updatable = false)
    val unitId: UUID? = null,

    @Column(nullable = false)
    var title: String,

    @Column(columnDefinition = "TEXT")
    var description: String? = null,

    @Column(name = "sort_order", nullable = false)
    var sortOrder: Int = 0,

    @Column(name = "duration_seconds")
    var durationSeconds: Int? = null,

    @Column(name = "is_free_preview", nullable = false)
    var isFreePreview: Boolean = false,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null,

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant? = null
)

// ── Video ─────────────────────────────────────────────────────────────────────

@Entity
@Table(name = "videos")
class Video(
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_lesson_id", nullable = false, unique = true)
    var recordedLesson: RecordedLesson,

    @Column(name = "recorded_lesson_id", insertable = false, updatable = false)
    val recordedLessonId: UUID? = null,

    @Column(name = "storage_key", nullable = false)
    var storageKey: String,

    @Column(name = "original_filename")
    var originalFilename: String? = null,

    @Column(name = "content_type")
    var contentType: String? = null,

    @Column(name = "size_bytes")
    var sizeBytes: Long? = null,

    @Column(name = "duration_seconds")
    var durationSeconds: Int? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: VideoStatus = VideoStatus.PROCESSING,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)

// ── LessonFile ────────────────────────────────────────────────────────────────

@Entity
@Table(name = "lesson_files")
class LessonFile(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_lesson_id", nullable = false)
    var recordedLesson: RecordedLesson,

    @Column(name = "recorded_lesson_id", insertable = false, updatable = false)
    val recordedLessonId: UUID? = null,

    @Column(name = "storage_key", nullable = false)
    var storageKey: String,

    @Column(name = "original_filename", nullable = false)
    var originalFilename: String,

    @Column(name = "content_type")
    var contentType: String? = null,

    @Column(name = "size_bytes")
    var sizeBytes: Long? = null,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)

// ── CoursePurchase ────────────────────────────────────────────────────────────

@Entity
@Table(name = "course_purchases")
class CoursePurchase(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    var student: StudentProfile,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    var course: Course,

    @Column(nullable = false, precision = 10, scale = 2)
    var amount: BigDecimal,

    @Column(nullable = false, length = 3)
    var currency: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: CoursePurchaseStatus = CoursePurchaseStatus.PENDING,

    @Column(name = "purchased_at")
    var purchasedAt: Instant? = null,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)
