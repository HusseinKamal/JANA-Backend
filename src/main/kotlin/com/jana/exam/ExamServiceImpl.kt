package com.jana.exam

import com.jana.common.ApiException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class ExamServiceImpl(
    private val examRepository: ExamRepository,
    private val questionRepository: QuestionRepository,
    private val answerRepository: AnswerRepository,
    private val attemptRepository: ExamAttemptRepository,
    private val studentAnswerRepository: StudentAnswerRepository,
    private val teacherRepository: TeacherRepository,
    private val studentRepository: StudentRepository
) : ExamService {

    // ── Teacher exam CRUD ─────────────────────────────────────────────────────

    @Transactional
    override fun createExam(teacherUserId: UUID, request: CreateExamRequest): ExamSummaryDto {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val exam = examRepository.save(
            Exam(
                teacher         = teacher,
                title           = request.title,
                description     = request.description,
                examType        = request.examType,
                durationMinutes = request.durationMinutes,
                deadlineAt      = request.deadlineAt,
                passScore       = request.passScore,
                scopeType       = request.scopeType,
                scopeId         = request.scopeId
            )
        )
        return exam.toSummaryDto(0)
    }

    override fun listMyExams(teacherUserId: UUID, pageable: Pageable): Page<ExamSummaryDto> {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return examRepository.findAllByTeacherId(teacher.id!!, pageable).map { exam ->
            exam.toSummaryDto(questionRepository.findAllByExamIdOrderBySortOrder(exam.id!!).size)
        }
    }

    override fun getMyExam(teacherUserId: UUID, examId: UUID): ExamDetailDto {
        val exam = findTeacherExam(teacherUserId, examId)
        return toDetailDto(exam, hideCorrect = false)
    }

    @Transactional
    override fun updateExam(teacherUserId: UUID, examId: UUID, request: UpdateExamRequest): ExamSummaryDto {
        val exam = findTeacherExam(teacherUserId, examId)
        request.title?.let           { exam.title           = it }
        request.description?.let     { exam.description     = it }
        request.examType?.let        { exam.examType        = it }
        request.durationMinutes?.let { exam.durationMinutes = it }
        request.deadlineAt?.let      { exam.deadlineAt      = it }
        request.passScore?.let       { exam.passScore       = it }
        request.scopeType?.let       { exam.scopeType       = it }
        request.scopeId?.let         { exam.scopeId         = it }
        val saved = examRepository.save(exam)
        val count = questionRepository.findAllByExamIdOrderBySortOrder(saved.id!!).size
        return saved.toSummaryDto(count)
    }

    @Transactional
    override fun deleteExam(teacherUserId: UUID, examId: UUID) {
        val exam = findTeacherExam(teacherUserId, examId)
        examRepository.delete(exam)
    }

    @Transactional
    override fun publishExam(teacherUserId: UUID, examId: UUID): ExamSummaryDto {
        val exam = findTeacherExam(teacherUserId, examId)
        exam.isPublished = true
        val saved = examRepository.save(exam)
        val count = questionRepository.findAllByExamIdOrderBySortOrder(saved.id!!).size
        return saved.toSummaryDto(count)
    }

    // ── Teacher question CRUD ─────────────────────────────────────────────────

    @Transactional
    override fun addQuestion(teacherUserId: UUID, examId: UUID, request: CreateQuestionRequest): QuestionDto {
        val exam = findTeacherExam(teacherUserId, examId)
        val question = questionRepository.save(
            Question(
                exam         = exam,
                questionText = request.questionText,
                questionType = request.questionType,
                sortOrder    = request.sortOrder,
                points       = request.points
            )
        )
        val answers = request.answers.map { a ->
            answerRepository.save(
                Answer(
                    question   = question,
                    answerText = a.answerText,
                    isCorrect  = a.isCorrect,
                    sortOrder  = a.sortOrder
                )
            )
        }
        return question.toDto(answers)
    }

    @Transactional
    override fun updateQuestion(
        teacherUserId: UUID, examId: UUID, questionId: UUID, request: UpdateQuestionRequest
    ): QuestionDto {
        findTeacherExam(teacherUserId, examId)
        val question = findQuestion(questionId, examId)
        request.questionText?.let { question.questionText = it }
        request.questionType?.let { question.questionType = it }
        request.sortOrder?.let    { question.sortOrder    = it }
        request.points?.let       { question.points       = it }
        questionRepository.save(question)

        // Replace answers if provided
        val answers = if (request.answers != null) {
            answerRepository.deleteAllByQuestionId(question.id!!)
            request.answers.map { a ->
                answerRepository.save(
                    Answer(
                        question   = question,
                        answerText = a.answerText,
                        isCorrect  = a.isCorrect,
                        sortOrder  = a.sortOrder
                    )
                )
            }
        } else {
            answerRepository.findAllByQuestionIdOrderBySortOrder(question.id!!)
        }

        return question.toDto(answers)
    }

    @Transactional
    override fun deleteQuestion(teacherUserId: UUID, examId: UUID, questionId: UUID) {
        findTeacherExam(teacherUserId, examId)
        val question = findQuestion(questionId, examId)
        questionRepository.delete(question)
    }

    // ── Student exam read ─────────────────────────────────────────────────────

    override fun listPublishedExams(teacherProfileId: UUID): List<ExamSummaryDto> {
        teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }
        return examRepository.findAllByTeacherIdAndIsPublished(teacherProfileId, true)
            .map { exam ->
                exam.toSummaryDto(questionRepository.findAllByExamIdOrderBySortOrder(exam.id!!).size)
            }
    }

    override fun getPublishedExam(examId: UUID): ExamDetailDto {
        val exam = examRepository.findById(examId)
            .orElseThrow { NotFoundException("Exam not found") }
        if (!exam.isPublished) throw NotFoundException("Exam not found")
        return toDetailDto(exam, hideCorrect = true)
    }

    // ── Student attempt lifecycle ─────────────────────────────────────────────

    @Transactional
    override fun startAttempt(studentUserId: UUID, examId: UUID): AttemptDto {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val exam = examRepository.findById(examId)
            .orElseThrow { NotFoundException("Exam not found") }
        if (!exam.isPublished) throw NotFoundException("Exam not found")

        if (attemptRepository.findByExamIdAndStudentId(exam.id!!, student.id!!).isPresent) {
            throw ConflictException("You already have an attempt for this exam")
        }

        val attempt = attemptRepository.save(
            ExamAttempt(exam = exam, student = student)
        )
        return attempt.toAttemptDto(exam)
    }

    @Transactional
    override fun submitAnswers(
        studentUserId: UUID, attemptId: UUID, answers: List<SubmitAnswerRequest>
    ): AttemptDto {
        val (attempt, exam) = resolveStudentAttempt(studentUserId, attemptId)

        // Check timed-out
        if (exam.examType == ExamType.TIMED && exam.durationMinutes != null) {
            val deadline = attempt.startedAt!!.plus(exam.durationMinutes!!.toLong(), ChronoUnit.MINUTES)
            if (Instant.now().isAfter(deadline)) {
                attempt.status = ExamAttemptStatus.TIMED_OUT
                attemptRepository.save(attempt)
                throw ApiException(HttpStatus.GONE, "Exam time has expired", "EXAM_TIMED_OUT")
            }
        }

        for (req in answers) {
            val question = questionRepository.findById(req.questionId)
                .orElseThrow { NotFoundException("Question not found: ${req.questionId}") }
            if (question.examId != exam.id) throw NotFoundException("Question not in this exam")

            val selectedAnswer = req.selectedAnswerId?.let {
                answerRepository.findById(it).orElseThrow { NotFoundException("Answer not found") }
            }

            val existing = studentAnswerRepository.findByAttemptIdAndQuestionId(attempt.id!!, question.id!!)
            if (existing.isPresent) {
                val sa = existing.get()
                sa.selectedAnswer = selectedAnswer
                sa.textAnswer = req.textAnswer
                studentAnswerRepository.save(sa)
            } else {
                studentAnswerRepository.save(
                    StudentAnswer(
                        attempt        = attempt,
                        question       = question,
                        selectedAnswer = selectedAnswer,
                        textAnswer     = req.textAnswer
                    )
                )
            }
        }
        return attempt.toAttemptDto(exam)
    }

    @Transactional
    override fun finalizeAttempt(studentUserId: UUID, attemptId: UUID): AttemptDto {
        val (attempt, exam) = resolveStudentAttempt(studentUserId, attemptId)

        val studentAnswers = studentAnswerRepository.findAllByAttemptId(attempt.id!!)
        var totalScore = BigDecimal.ZERO
        var hasShortAnswer = false

        for (sa in studentAnswers) {
            when (sa.question.questionType) {
                QuestionType.MCQ, QuestionType.TRUE_FALSE -> {
                    val correctAnswer = answerRepository
                        .findAllByQuestionIdOrderBySortOrder(sa.question.id!!)
                        .firstOrNull { it.isCorrect }
                    val isCorrect = sa.selectedAnswer?.id == correctAnswer?.id
                    sa.isCorrect = isCorrect
                    sa.pointsAwarded = if (isCorrect) sa.question.points else BigDecimal.ZERO
                    totalScore = totalScore.add(sa.pointsAwarded!!)
                    studentAnswerRepository.save(sa)
                }
                QuestionType.SHORT_ANSWER -> {
                    sa.isCorrect = null  // requires manual grading
                    hasShortAnswer = true
                    studentAnswerRepository.save(sa)
                }
            }
        }

        attempt.score = totalScore
        attempt.submittedAt = Instant.now()
        attempt.status = if (hasShortAnswer) ExamAttemptStatus.SUBMITTED else ExamAttemptStatus.GRADED
        attempt.passed = exam.passScore?.let { totalScore >= it }
        attemptRepository.save(attempt)

        return attempt.toAttemptDto(exam)
    }

    override fun getAttemptResult(studentUserId: UUID, attemptId: UUID): AttemptResultDto {
        val (attempt, exam) = resolveStudentAttempt(studentUserId, attemptId, requireInProgress = false)
        val answers = studentAnswerRepository.findAllByAttemptId(attempt.id!!).map { it.toDto() }
        return AttemptResultDto(attempt = attempt.toAttemptDto(exam), answers = answers)
    }

    // ── Teacher results ───────────────────────────────────────────────────────

    override fun listExamResults(teacherUserId: UUID, examId: UUID, pageable: Pageable): Page<ExamResultSummaryDto> {
        val exam = findTeacherExam(teacherUserId, examId)
        return attemptRepository.findAllByExamId(exam.id!!, pageable).map { attempt ->
            ExamResultSummaryDto(
                attemptId   = attempt.id!!,
                studentName = attempt.student.user.fullName,
                score       = attempt.score,
                passed      = attempt.passed,
                submittedAt = attempt.submittedAt,
                status      = attempt.status
            )
        }
    }

    override fun getAttemptDetail(teacherUserId: UUID, examId: UUID, attemptId: UUID): AttemptResultDto {
        val exam = findTeacherExam(teacherUserId, examId)
        val attempt = attemptRepository.findById(attemptId)
            .orElseThrow { NotFoundException("Attempt not found") }
        if (attempt.exam.id != exam.id) throw NotFoundException("Attempt not found")
        val answers = studentAnswerRepository.findAllByAttemptId(attempt.id!!).map { it.toDto() }
        return AttemptResultDto(attempt = attempt.toAttemptDto(exam), answers = answers)
    }

    @Transactional
    override fun gradeAnswer(
        teacherUserId: UUID, attemptId: UUID, studentAnswerId: UUID, request: GradeAnswerRequest
    ): StudentAnswerDto {
        val attempt = attemptRepository.findById(attemptId)
            .orElseThrow { NotFoundException("Attempt not found") }
        findTeacherExam(teacherUserId, attempt.exam.id!!)

        val sa = studentAnswerRepository.findById(studentAnswerId)
            .orElseThrow { NotFoundException("Student answer not found") }
        if (sa.attempt.id != attempt.id) throw NotFoundException("Answer not in this attempt")

        sa.isCorrect     = request.isCorrect
        sa.pointsAwarded = request.pointsAwarded
        studentAnswerRepository.save(sa)

        // Check if all questions are now graded
        val allAnswers = studentAnswerRepository.findAllByAttemptId(attempt.id!!)
        val allGraded = allAnswers.all { it.isCorrect != null }
        if (allGraded && attempt.status == ExamAttemptStatus.SUBMITTED) {
            val totalScore = allAnswers.sumOf { it.pointsAwarded ?: BigDecimal.ZERO }
            attempt.score  = totalScore
            attempt.passed = attempt.exam.passScore?.let { totalScore >= it }
            attempt.status = ExamAttemptStatus.GRADED
            attemptRepository.save(attempt)
        }

        return sa.toDto()
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun findTeacherExam(teacherUserId: UUID, examId: UUID): Exam {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        val exam = examRepository.findById(examId)
            .orElseThrow { NotFoundException("Exam not found") }
        if (exam.teacherId != teacher.id) throw ForbiddenException("Exam not owned by this teacher")
        return exam
    }

    private fun findQuestion(questionId: UUID, examId: UUID): Question {
        val question = questionRepository.findById(questionId)
            .orElseThrow { NotFoundException("Question not found") }
        if (question.examId != examId) throw NotFoundException("Question not in this exam")
        return question
    }

    private fun resolveStudentAttempt(
        studentUserId: UUID,
        attemptId: UUID,
        requireInProgress: Boolean = true
    ): Pair<ExamAttempt, Exam> {
        val student = studentRepository.findByUserId(studentUserId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val attempt = attemptRepository.findById(attemptId)
            .orElseThrow { NotFoundException("Attempt not found") }
        if (attempt.student.id != student.id) throw ForbiddenException("Attempt not owned by this student")
        if (requireInProgress && attempt.status != ExamAttemptStatus.IN_PROGRESS) {
            throw ApiException(HttpStatus.CONFLICT, "Attempt is not in progress", "ATTEMPT_NOT_IN_PROGRESS")
        }
        return Pair(attempt, attempt.exam)
    }

    private fun toDetailDto(exam: Exam, hideCorrect: Boolean): ExamDetailDto {
        val questions = questionRepository.findAllByExamIdOrderBySortOrder(exam.id!!)
            .map { q ->
                val answers = answerRepository.findAllByQuestionIdOrderBySortOrder(q.id!!)
                q.toDto(answers, hideCorrect)
            }
        return ExamDetailDto(
            id              = exam.id!!,
            teacherId       = exam.teacherId!!,
            title           = exam.title,
            description     = exam.description,
            examType        = exam.examType,
            durationMinutes = exam.durationMinutes,
            deadlineAt      = exam.deadlineAt,
            isPublished     = exam.isPublished,
            passScore       = exam.passScore,
            scopeType       = exam.scopeType,
            scopeId         = exam.scopeId,
            questions       = questions,
            createdAt       = exam.createdAt,
            updatedAt       = exam.updatedAt
        )
    }

    private fun ExamAttempt.toAttemptDto(exam: Exam): AttemptDto {
        val remainingSeconds = if (exam.examType == ExamType.TIMED && exam.durationMinutes != null && startedAt != null) {
            val deadline = startedAt!!.plus(exam.durationMinutes!!.toLong(), ChronoUnit.MINUTES)
            maxOf(0L, deadline.epochSecond - Instant.now().epochSecond)
        } else null

        return AttemptDto(
            id               = id!!,
            examId           = exam.id!!,
            studentId        = student.id!!,
            startedAt        = startedAt,
            submittedAt      = submittedAt,
            score            = score,
            passed           = passed,
            status           = status,
            remainingSeconds = remainingSeconds
        )
    }
}
