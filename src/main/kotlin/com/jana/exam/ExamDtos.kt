package com.jana.exam

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

// ── Create/Update requests ────────────────────────────────────────────────────

data class CreateExamRequest(
    @field:NotBlank @field:Size(max = 255) val title: String,
    val description: String? = null,
    @field:NotNull val examType: ExamType,
    val durationMinutes: Int? = null,
    val deadlineAt: Instant? = null,
    val passScore: BigDecimal? = null,
    val scopeType: ExamScopeType? = null,
    val scopeId: UUID? = null
)

data class UpdateExamRequest(
    @field:Size(max = 255) val title: String? = null,
    val description: String? = null,
    val examType: ExamType? = null,
    val durationMinutes: Int? = null,
    val deadlineAt: Instant? = null,
    val passScore: BigDecimal? = null,
    val scopeType: ExamScopeType? = null,
    val scopeId: UUID? = null
)

data class CreateQuestionRequest(
    @field:NotBlank val questionText: String,
    @field:NotNull val questionType: QuestionType,
    val sortOrder: Int = 0,
    val points: BigDecimal = BigDecimal.ONE,
    val answers: List<CreateAnswerRequest> = emptyList()
)

data class UpdateQuestionRequest(
    val questionText: String? = null,
    val questionType: QuestionType? = null,
    val sortOrder: Int? = null,
    val points: BigDecimal? = null,
    val answers: List<CreateAnswerRequest>? = null
)

data class CreateAnswerRequest(
    @field:NotBlank val answerText: String,
    val isCorrect: Boolean = false,
    val sortOrder: Int = 0
)

// ── Attempt requests ──────────────────────────────────────────────────────────

data class SubmitAnswerRequest(
    @field:NotNull val questionId: UUID,
    val selectedAnswerId: UUID? = null,
    val textAnswer: String? = null
)

data class GradeAnswerRequest(
    @field:NotNull val isCorrect: Boolean,
    @field:NotNull val pointsAwarded: BigDecimal,
    val comment: String? = null
)

// ── Responses ─────────────────────────────────────────────────────────────────

data class AnswerDto(
    val id: UUID,
    val answerText: String,
    val sortOrder: Int,
    val isCorrect: Boolean?  // null when shown to student (hidden), not null for teacher
)

data class QuestionDto(
    val id: UUID,
    val examId: UUID,
    val questionText: String,
    val questionType: QuestionType,
    val sortOrder: Int,
    val points: BigDecimal,
    val answers: List<AnswerDto>
)

data class ExamSummaryDto(
    val id: UUID,
    val teacherId: UUID,
    val title: String,
    val examType: ExamType,
    val durationMinutes: Int?,
    val deadlineAt: Instant?,
    val isPublished: Boolean,
    val passScore: BigDecimal?,
    val scopeType: ExamScopeType?,
    val scopeId: UUID?,
    val questionCount: Int,
    val createdAt: Instant?
)

data class ExamDetailDto(
    val id: UUID,
    val teacherId: UUID,
    val title: String,
    val description: String?,
    val examType: ExamType,
    val durationMinutes: Int?,
    val deadlineAt: Instant?,
    val isPublished: Boolean,
    val passScore: BigDecimal?,
    val scopeType: ExamScopeType?,
    val scopeId: UUID?,
    val questions: List<QuestionDto>,
    val createdAt: Instant?,
    val updatedAt: Instant?
)

data class AttemptDto(
    val id: UUID,
    val examId: UUID,
    val studentId: UUID,
    val startedAt: Instant?,
    val submittedAt: Instant?,
    val score: BigDecimal?,
    val passed: Boolean?,
    val status: ExamAttemptStatus,
    val remainingSeconds: Long?  // for TIMED exams
)

data class StudentAnswerDto(
    val id: UUID,
    val questionId: UUID,
    val selectedAnswerId: UUID?,
    val textAnswer: String?,
    val isCorrect: Boolean?,
    val pointsAwarded: BigDecimal?
)

data class AttemptResultDto(
    val attempt: AttemptDto,
    val answers: List<StudentAnswerDto>
)

data class ExamResultSummaryDto(
    val attemptId: UUID,
    val studentName: String?,
    val score: BigDecimal?,
    val passed: Boolean?,
    val submittedAt: Instant?,
    val status: ExamAttemptStatus
)

// ── Extension helpers ─────────────────────────────────────────────────────────

fun Exam.toSummaryDto(questionCount: Int) = ExamSummaryDto(
    id              = id!!,
    teacherId       = teacherId!!,
    title           = title,
    examType        = examType,
    durationMinutes = durationMinutes,
    deadlineAt      = deadlineAt,
    isPublished     = isPublished,
    passScore       = passScore,
    scopeType       = scopeType,
    scopeId         = scopeId,
    questionCount   = questionCount,
    createdAt       = createdAt
)

fun Answer.toDto(hideCorrect: Boolean) = AnswerDto(
    id         = id!!,
    answerText = answerText,
    sortOrder  = sortOrder,
    isCorrect  = if (hideCorrect) null else isCorrect
)

fun Question.toDto(answers: List<Answer>, hideCorrect: Boolean = false) = QuestionDto(
    id           = id!!,
    examId       = examId!!,
    questionText = questionText,
    questionType = questionType,
    sortOrder    = sortOrder,
    points       = points,
    answers      = answers.map { it.toDto(hideCorrect) }
)

fun StudentAnswer.toDto() = StudentAnswerDto(
    id               = id!!,
    questionId       = question.id!!,
    selectedAnswerId = selectedAnswer?.id,
    textAnswer       = textAnswer,
    isCorrect        = isCorrect,
    pointsAwarded    = pointsAwarded
)

fun ExamAttempt.toDto() = AttemptDto(
    id               = id!!,
    examId           = exam.id!!,
    studentId        = student.id!!,
    startedAt        = startedAt,
    submittedAt      = submittedAt,
    score            = score,
    passed           = passed,
    status           = status,
    remainingSeconds = null
)
