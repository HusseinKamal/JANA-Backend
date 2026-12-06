package com.jana.exam

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface ExamRepository : JpaRepository<Exam, UUID> {
    fun findAllByTeacherId(teacherId: UUID, pageable: Pageable): Page<Exam>
    fun findAllByTeacherIdAndIsPublished(teacherId: UUID, isPublished: Boolean): List<Exam>
}

interface QuestionRepository : JpaRepository<Question, UUID> {
    fun findAllByExamIdOrderBySortOrder(examId: UUID): List<Question>
    fun deleteAllByExamId(examId: UUID)
}

interface AnswerRepository : JpaRepository<Answer, UUID> {
    fun findAllByQuestionIdOrderBySortOrder(questionId: UUID): List<Answer>
    fun deleteAllByQuestionId(questionId: UUID)
}

interface ExamAttemptRepository : JpaRepository<ExamAttempt, UUID> {
    fun findByExamIdAndStudentId(examId: UUID, studentId: UUID): Optional<ExamAttempt>
    fun findAllByExamId(examId: UUID, pageable: Pageable): Page<ExamAttempt>
    fun findAllByStudentId(studentId: UUID, pageable: Pageable): Page<ExamAttempt>
}

interface StudentAnswerRepository : JpaRepository<StudentAnswer, UUID> {
    fun findAllByAttemptId(attemptId: UUID): List<StudentAnswer>
    fun findByAttemptIdAndQuestionId(attemptId: UUID, questionId: UUID): Optional<StudentAnswer>
}
