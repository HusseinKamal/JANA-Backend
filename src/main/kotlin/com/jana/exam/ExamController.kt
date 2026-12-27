package com.jana.exam

import com.jana.teacher.TeacherIdResolver
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@Tag(name = "Exams")
class ExamController(
    private val examService: ExamService,
    private val teacherIdResolver: TeacherIdResolver
) {

    // ── Teacher exam CRUD ─────────────────────────────────────────────────────

    @Operation(summary = "Teacher creates an exam")
    @PostMapping("/api/v1/exams")
    @PreAuthorize("hasRole('TEACHER')")
    fun createExam(
        auth: Authentication,
        @Valid @RequestBody request: CreateExamRequest
    ): ResponseEntity<ExamSummaryDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(examService.createExam(auth.userId(), request))

    @Operation(summary = "Teacher lists own exams")
    @GetMapping("/api/v1/exams")
    @PreAuthorize("hasRole('TEACHER')")
    fun listMyExams(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<ExamSummaryDto>> =
        ResponseEntity.ok(examService.listMyExams(auth.userId(), PageRequest.of(page, size)))

    @Operation(summary = "Teacher views exam detail with questions")
    @GetMapping("/api/v1/exams/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyExam(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<ExamDetailDto> =
        ResponseEntity.ok(examService.getMyExam(auth.userId(), id))

    @Operation(summary = "Teacher updates an exam")
    @PutMapping("/api/v1/exams/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateExam(
        auth: Authentication,
        @PathVariable id: UUID,
        @Valid @RequestBody request: UpdateExamRequest
    ): ResponseEntity<ExamSummaryDto> =
        ResponseEntity.ok(examService.updateExam(auth.userId(), id, request))

    @Operation(summary = "Teacher deletes an exam")
    @DeleteMapping("/api/v1/exams/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteExam(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        examService.deleteExam(auth.userId(), id)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Teacher publishes an exam")
    @PostMapping("/api/v1/exams/{id}/publish")
    @PreAuthorize("hasRole('TEACHER')")
    fun publishExam(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<ExamSummaryDto> =
        ResponseEntity.ok(examService.publishExam(auth.userId(), id))

    // ── Teacher question CRUD ─────────────────────────────────────────────────

    @Operation(summary = "Teacher adds a question to an exam")
    @PostMapping("/api/v1/exams/{examId}/questions")
    @PreAuthorize("hasRole('TEACHER')")
    fun addQuestion(
        auth: Authentication,
        @PathVariable examId: UUID,
        @Valid @RequestBody request: CreateQuestionRequest
    ): ResponseEntity<QuestionDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(examService.addQuestion(auth.userId(), examId, request))

    @Operation(summary = "Teacher updates a question")
    @PutMapping("/api/v1/exams/{examId}/questions/{questionId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateQuestion(
        auth: Authentication,
        @PathVariable examId: UUID,
        @PathVariable questionId: UUID,
        @Valid @RequestBody request: UpdateQuestionRequest
    ): ResponseEntity<QuestionDto> =
        ResponseEntity.ok(examService.updateQuestion(auth.userId(), examId, questionId, request))

    @Operation(summary = "Teacher deletes a question")
    @DeleteMapping("/api/v1/exams/{examId}/questions/{questionId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteQuestion(
        auth: Authentication,
        @PathVariable examId: UUID,
        @PathVariable questionId: UUID
    ): ResponseEntity<Void> {
        examService.deleteQuestion(auth.userId(), examId, questionId)
        return ResponseEntity.noContent().build()
    }

    // ── Student exam read ─────────────────────────────────────────────────────

    @Operation(summary = "Student lists published exams for an enrolled teacher")
    @GetMapping("/api/v1/teachers/{teacherId}/exams")
    @PreAuthorize("hasRole('STUDENT')")
    fun listPublishedExams(
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable teacherId: String
    ): ResponseEntity<List<ExamSummaryDto>> =
        ResponseEntity.ok(examService.listPublishedExams(teacherIdResolver.resolve(teacherId)))

    @Operation(summary = "Student views exam detail (no correct answers shown)")
    @GetMapping("/api/v1/exams/{id}/student")
    @PreAuthorize("hasRole('STUDENT')")
    fun getPublishedExam(@PathVariable id: UUID): ResponseEntity<ExamDetailDto> =
        ResponseEntity.ok(examService.getPublishedExam(id))

    // ── Student attempt lifecycle ─────────────────────────────────────────────

    @Operation(summary = "Student starts an exam attempt")
    @PostMapping("/api/v1/exams/{id}/attempt")
    @PreAuthorize("hasRole('STUDENT')")
    fun startAttempt(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<AttemptDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(examService.startAttempt(auth.userId(), id))

    @Operation(summary = "Student submits answers for one or more questions")
    @PostMapping("/api/v1/attempts/{attemptId}/answers")
    @PreAuthorize("hasRole('STUDENT')")
    fun submitAnswers(
        auth: Authentication,
        @PathVariable attemptId: UUID,
        @Valid @RequestBody answers: List<SubmitAnswerRequest>
    ): ResponseEntity<AttemptDto> =
        ResponseEntity.ok(examService.submitAnswers(auth.userId(), attemptId, answers))

    @Operation(summary = "Student finalizes attempt and triggers auto-grading")
    @PostMapping("/api/v1/attempts/{attemptId}/submit")
    @PreAuthorize("hasRole('STUDENT')")
    fun finalizeAttempt(
        auth: Authentication,
        @PathVariable attemptId: UUID
    ): ResponseEntity<AttemptDto> =
        ResponseEntity.ok(examService.finalizeAttempt(auth.userId(), attemptId))

    @Operation(summary = "Student views their attempt result")
    @GetMapping("/api/v1/attempts/{attemptId}/result")
    @PreAuthorize("hasRole('STUDENT')")
    fun getAttemptResult(
        auth: Authentication,
        @PathVariable attemptId: UUID
    ): ResponseEntity<AttemptResultDto> =
        ResponseEntity.ok(examService.getAttemptResult(auth.userId(), attemptId))

    // ── Teacher results ───────────────────────────────────────────────────────

    @Operation(summary = "Teacher lists all exam results (paged)")
    @GetMapping("/api/v1/exams/{examId}/results")
    @PreAuthorize("hasRole('TEACHER')")
    fun listExamResults(
        auth: Authentication,
        @PathVariable examId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<ExamResultSummaryDto>> =
        ResponseEntity.ok(examService.listExamResults(auth.userId(), examId, PageRequest.of(page, size)))

    @Operation(summary = "Teacher views full detail of a student attempt")
    @GetMapping("/api/v1/exams/{examId}/results/{attemptId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun getAttemptDetail(
        auth: Authentication,
        @PathVariable examId: UUID,
        @PathVariable attemptId: UUID
    ): ResponseEntity<AttemptResultDto> =
        ResponseEntity.ok(examService.getAttemptDetail(auth.userId(), examId, attemptId))

    @Operation(summary = "Teacher manually grades a SHORT_ANSWER question")
    @PutMapping("/api/v1/attempts/{attemptId}/answers/{answerId}/grade")
    @PreAuthorize("hasRole('TEACHER')")
    fun gradeAnswer(
        auth: Authentication,
        @PathVariable attemptId: UUID,
        @PathVariable answerId: UUID,
        @Valid @RequestBody request: GradeAnswerRequest
    ): ResponseEntity<StudentAnswerDto> =
        ResponseEntity.ok(examService.gradeAnswer(auth.userId(), attemptId, answerId, request))
}
