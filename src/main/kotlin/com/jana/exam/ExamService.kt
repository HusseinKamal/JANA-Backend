package com.jana.exam

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import java.util.UUID

interface ExamService {
    // ── Teacher exam CRUD ─────────────────────────────────────────────────────
    fun createExam(teacherUserId: UUID, request: CreateExamRequest): ExamSummaryDto
    fun listMyExams(teacherUserId: UUID, pageable: Pageable): Page<ExamSummaryDto>
    fun getMyExam(teacherUserId: UUID, examId: UUID): ExamDetailDto
    fun updateExam(teacherUserId: UUID, examId: UUID, request: UpdateExamRequest): ExamSummaryDto
    fun deleteExam(teacherUserId: UUID, examId: UUID)
    fun publishExam(teacherUserId: UUID, examId: UUID): ExamSummaryDto

    // ── Teacher question CRUD ─────────────────────────────────────────────────
    fun addQuestion(teacherUserId: UUID, examId: UUID, request: CreateQuestionRequest): QuestionDto
    fun updateQuestion(teacherUserId: UUID, examId: UUID, questionId: UUID, request: UpdateQuestionRequest): QuestionDto
    fun deleteQuestion(teacherUserId: UUID, examId: UUID, questionId: UUID)

    // ── Student exam read ─────────────────────────────────────────────────────
    fun listPublishedExams(teacherProfileId: UUID): List<ExamSummaryDto>
    fun getPublishedExam(examId: UUID): ExamDetailDto  // questions without is_correct

    // ── Student attempt lifecycle ─────────────────────────────────────────────
    fun startAttempt(studentUserId: UUID, examId: UUID): AttemptDto
    fun submitAnswers(studentUserId: UUID, attemptId: UUID, answers: List<SubmitAnswerRequest>): AttemptDto
    fun finalizeAttempt(studentUserId: UUID, attemptId: UUID): AttemptDto
    fun getAttemptResult(studentUserId: UUID, attemptId: UUID): AttemptResultDto

    // ── Teacher results ───────────────────────────────────────────────────────
    fun listExamResults(teacherUserId: UUID, examId: UUID, pageable: Pageable): Page<ExamResultSummaryDto>
    fun getAttemptDetail(teacherUserId: UUID, examId: UUID, attemptId: UUID): AttemptResultDto
    fun gradeAnswer(teacherUserId: UUID, attemptId: UUID, studentAnswerId: UUID, request: GradeAnswerRequest): StudentAnswerDto
}
