package com.jana.exam

import com.jana.student.StudentProfile
import com.jana.teacher.TeacherProfile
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
import jakarta.persistence.Table
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.UpdateTimestamp
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

enum class ExamType { TIMED, OPEN }
enum class QuestionType { MCQ, TRUE_FALSE, SHORT_ANSWER }
enum class ExamAttemptStatus { IN_PROGRESS, SUBMITTED, GRADED, TIMED_OUT }
enum class ExamScopeType { LESSON, UNIT, COURSE, STANDALONE }

// ── Exam ─────────────────────────────────────────────────────────────────────

@Entity
@Table(name = "exams")
class Exam(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "teacher_id", nullable = false)
    var teacher: TeacherProfile,

    @Column(name = "teacher_id", insertable = false, updatable = false)
    val teacherId: UUID? = null,

    @Column(nullable = false)
    var title: String,

    @Column(columnDefinition = "TEXT")
    var description: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(name = "exam_type", nullable = false)
    var examType: ExamType,

    @Column(name = "duration_minutes")
    var durationMinutes: Int? = null,

    @Column(name = "deadline_at")
    var deadlineAt: Instant? = null,

    @Column(name = "is_published", nullable = false)
    var isPublished: Boolean = false,

    @Column(name = "pass_score", precision = 5, scale = 2)
    var passScore: BigDecimal? = null,

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type")
    var scopeType: ExamScopeType? = null,

    @Column(name = "scope_id")
    var scopeId: UUID? = null,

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

// ── Question ──────────────────────────────────────────────────────────────────

@Entity
@Table(name = "questions")
class Question(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "exam_id", nullable = false)
    var exam: Exam,

    @Column(name = "exam_id", insertable = false, updatable = false)
    val examId: UUID? = null,

    @Column(name = "question_text", nullable = false, columnDefinition = "TEXT")
    var questionText: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "question_type", nullable = false)
    var questionType: QuestionType,

    @Column(name = "sort_order", nullable = false)
    var sortOrder: Int = 0,

    @Column(nullable = false, precision = 5, scale = 2)
    var points: BigDecimal = BigDecimal.ONE,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)

// ── Answer ────────────────────────────────────────────────────────────────────

@Entity
@Table(name = "answers")
class Answer(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "question_id", nullable = false)
    var question: Question,

    @Column(name = "question_id", insertable = false, updatable = false)
    val questionId: UUID? = null,

    @Column(name = "answer_text", nullable = false, columnDefinition = "TEXT")
    var answerText: String,

    @Column(name = "is_correct", nullable = false)
    var isCorrect: Boolean = false,

    @Column(name = "sort_order", nullable = false)
    var sortOrder: Int = 0,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null
)

// ── ExamAttempt ───────────────────────────────────────────────────────────────

@Entity
@Table(name = "exam_attempts")
class ExamAttempt(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "exam_id", nullable = false)
    var exam: Exam,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    var student: StudentProfile,

    @CreationTimestamp
    @Column(name = "started_at", updatable = false, nullable = false)
    var startedAt: Instant? = null,

    @Column(name = "submitted_at")
    var submittedAt: Instant? = null,

    @Column(precision = 5, scale = 2)
    var score: BigDecimal? = null,

    var passed: Boolean? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ExamAttemptStatus = ExamAttemptStatus.IN_PROGRESS,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null
)

// ── StudentAnswer ─────────────────────────────────────────────────────────────

@Entity
@Table(name = "student_answers")
class StudentAnswer(
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "attempt_id", nullable = false)
    var attempt: ExamAttempt,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "question_id", nullable = false)
    var question: Question,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "selected_answer_id")
    var selectedAnswer: Answer? = null,

    @Column(name = "text_answer", columnDefinition = "TEXT")
    var textAnswer: String? = null,

    @Column(name = "is_correct")
    var isCorrect: Boolean? = null,

    @Column(name = "points_awarded", precision = 5, scale = 2)
    var pointsAwarded: BigDecimal? = null,

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    var createdAt: Instant? = null
)
