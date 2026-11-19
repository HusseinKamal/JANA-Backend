package com.jana.ai

import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.config.AiProperties
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.student.StudentProfile
import com.jana.student.StudentRepository
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.upload.LessonMaterialService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class LearningAssistantServiceImpl(
    private val aiConversationRepository: AiConversationRepository,
    private val aiMessageRepository: AiMessageRepository,
    private val lessonRepository: LessonRepository,
    private val bookingRepository: BookingRepository,
    private val studentRepository: StudentRepository,
    private val studentSubscriptionRepository: StudentSubscriptionRepository,
    private val geminiClient: GeminiClient,
    private val aiProperties: AiProperties,
    private val lessonMaterialService: LessonMaterialService
) : LearningAssistantService {

    // ── Public API ────────────────────────────────────────────────────────────

    override fun startConversation(studentId: UUID, request: StartConversationRequest): AiConversationSummaryResponse {
        val lesson: Lesson?
        val defaultTitle: String

        if (request.lessonId != null) {
            lesson = lessonRepository.findById(request.lessonId)
                .orElseThrow { NotFoundException("Lesson not found") }
            val hasBooking = bookingRepository.existsByLessonIdAndStudentIdAndStatus(
                request.lessonId, studentId, BookingStatus.CONFIRMED
            )
            if (!hasBooking) {
                throw ForbiddenException("You must have a confirmed booking for this lesson to link it to a conversation")
            }
            defaultTitle = "Lesson: ${lesson.title}"
        } else {
            lesson = null
            defaultTitle = "New Conversation"
        }

        val title = request.title?.takeIf { it.isNotBlank() } ?: defaultTitle
        val studentProfile = studentRepository.findByUserId(studentId)
            .orElseThrow { NotFoundException("Student profile not found") }

        val conversation = aiConversationRepository.save(
            AiConversation(student = studentProfile.user, lesson = lesson, title = title)
        )
        return conversation.toSummary(0)
    }

    @Transactional
    override fun sendMessage(
        conversationId: UUID,
        studentId: UUID,
        request: SendMessageRequest
    ): AiConversationDetailResponse {
        val conversation = aiConversationRepository.findByIdAndStudentId(conversationId, studentId)
            .orElseThrow { ForbiddenException("Conversation not found or not accessible") }

        checkRateLimit(studentId)

        val priorMessages = aiMessageRepository
            .findAllByConversationIdOrderByCreatedAtAsc(conversationId)
            .takeLast(aiProperties.maxContextMessages)

        val geminiContents = buildList {
            priorMessages.forEach { msg ->
                val role = when (msg.role) {
                    MessageRole.USER      -> "user"
                    MessageRole.ASSISTANT -> "model"
                    MessageRole.SYSTEM    -> "user"
                }
                add(GeminiClient.GeminiContent(role, listOf(GeminiClient.GeminiPart(msg.content))))
            }
            add(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart(request.content))))
        }

        val studentProfile = studentRepository.findByUserId(studentId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val systemPrompt = buildSystemPrompt(studentProfile, conversation.lesson)

        val geminiResponse = geminiClient.chatWithUsage(geminiContents, systemPrompt)

        aiMessageRepository.save(
            AiMessage(conversation = conversation, role = MessageRole.USER, content = request.content, tokenUsage = null)
        )
        aiMessageRepository.save(
            AiMessage(
                conversation = conversation,
                role         = MessageRole.ASSISTANT,
                content      = geminiResponse.text ?: "I'm temporarily unavailable. Please try again in a moment.",
                tokenUsage   = geminiResponse.tokenUsage
            )
        )

        aiConversationRepository.save(conversation)

        val messages = aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId)
        return AiConversationDetailResponse(
            id          = conversation.id!!,
            title       = conversation.title,
            lessonId    = conversation.lesson?.id,
            lessonTitle = conversation.lesson?.title,
            messages    = messages.map { it.toResponse() }
        )
    }

    @Transactional
    override fun summarizeLesson(
        lessonId: UUID,
        studentId: UUID,
        request: SummarizeLessonRequest
    ): AiMessageResponse {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        val hasBooking = bookingRepository.existsByLessonIdAndStudentIdAndStatus(
            lessonId, studentId, BookingStatus.CONFIRMED
        )
        if (!hasBooking) {
            throw ForbiddenException("You must have a confirmed booking for this lesson")
        }

        checkRateLimit(studentId)

        val additionalContextPart = if (!request.additionalContext.isNullOrBlank())
            "\nAdditional Context: ${request.additionalContext}"
        else ""

        val prompt = """
            Please provide a comprehensive summary of this lesson:
            Title: ${lesson.title}
            Subject: ${lesson.subject.name}
            Description: ${lesson.description ?: ""}$additionalContextPart

            Format the summary with key topics, main points, and important concepts.
        """.trimIndent()

        val studentProfile = studentRepository.findByUserId(studentId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val systemPrompt = buildSystemPrompt(studentProfile, lesson)

        val geminiResponse = geminiClient.chatWithUsage(
            listOf(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart(prompt)))),
            systemPrompt
        )

        val conversation = aiConversationRepository.save(
            AiConversation(student = studentProfile.user, lesson = lesson, title = "Summary: ${lesson.title}")
        )
        aiMessageRepository.save(
            AiMessage(conversation = conversation, role = MessageRole.USER, content = prompt, tokenUsage = null)
        )
        val assistantMessage = aiMessageRepository.save(
            AiMessage(
                conversation = conversation,
                role         = MessageRole.ASSISTANT,
                content      = geminiResponse.text ?: "I'm temporarily unavailable. Please try again in a moment.",
                tokenUsage   = geminiResponse.tokenUsage
            )
        )

        return assistantMessage.toResponse()
    }

    @Transactional
    override fun generatePracticeQuestions(
        lessonId: UUID,
        studentId: UUID,
        request: PracticeQuestionsRequest
    ): AiMessageResponse {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        val hasBooking = bookingRepository.existsByLessonIdAndStudentIdAndStatus(
            lessonId, studentId, BookingStatus.CONFIRMED
        )
        if (!hasBooking) {
            throw ForbiddenException("You must have a confirmed booking for this lesson")
        }

        checkRateLimit(studentId)

        val prompt = """
            Generate ${request.count} practice questions for this lesson:
            Title: ${lesson.title}
            Subject: ${lesson.subject.name}
            Description: ${lesson.description ?: ""}
            Difficulty: ${request.difficulty ?: "mixed"}

            Format each question as:
            Q{n}: [question]
            Answer: [answer]
            Explanation: [brief explanation]
        """.trimIndent()

        val studentProfile = studentRepository.findByUserId(studentId)
            .orElseThrow { NotFoundException("Student profile not found") }
        val systemPrompt = buildSystemPrompt(studentProfile, lesson)

        val geminiResponse = geminiClient.chatWithUsage(
            listOf(GeminiClient.GeminiContent("user", listOf(GeminiClient.GeminiPart(prompt)))),
            systemPrompt
        )

        val conversation = aiConversationRepository.save(
            AiConversation(
                student = studentProfile.user,
                lesson  = lesson,
                title   = "Practice Questions: ${lesson.title}"
            )
        )
        aiMessageRepository.save(
            AiMessage(conversation = conversation, role = MessageRole.USER, content = prompt, tokenUsage = null)
        )
        val assistantMessage = aiMessageRepository.save(
            AiMessage(
                conversation = conversation,
                role         = MessageRole.ASSISTANT,
                content      = geminiResponse.text ?: "I'm temporarily unavailable. Please try again in a moment.",
                tokenUsage   = geminiResponse.tokenUsage
            )
        )

        return assistantMessage.toResponse()
    }

    @Transactional(readOnly = true)
    override fun getConversations(studentId: UUID): List<AiConversationSummaryResponse> {
        val conversations = aiConversationRepository.findAllByStudentIdOrderByUpdatedAtDesc(studentId)
        return conversations.map { conversation ->
            val messages = aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversation.id!!)
            conversation.toSummary(messages.size)
        }
    }

    @Transactional(readOnly = true)
    override fun getConversationDetail(conversationId: UUID, studentId: UUID): AiConversationDetailResponse {
        val conversation = aiConversationRepository.findByIdAndStudentId(conversationId, studentId)
            .orElseThrow { ForbiddenException("Conversation not found or not accessible") }
        val messages = aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId)
        return AiConversationDetailResponse(
            id          = conversation.id!!,
            title       = conversation.title,
            lessonId    = conversation.lesson?.id,
            lessonTitle = conversation.lesson?.title,
            messages    = messages.map { it.toResponse() }
        )
    }

    @Transactional
    override fun deleteConversation(conversationId: UUID, studentId: UUID) {
        val conversation = aiConversationRepository.findByIdAndStudentId(conversationId, studentId)
            .orElseThrow { ForbiddenException("Conversation not found or not accessible") }
        aiConversationRepository.delete(conversation)
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun checkRateLimit(studentId: UUID) {
        val startOfDay = Instant.now().truncatedTo(ChronoUnit.DAYS)
        val endOfDay   = startOfDay.plus(1, ChronoUnit.DAYS)
        val count      = aiMessageRepository.countTodayUserMessages(studentId, startOfDay, endOfDay)

        val isSubscribed = studentSubscriptionRepository.findActiveByStudentId(studentId, Instant.now())
            .firstOrNull() != null
        val limit = if (isSubscribed) aiProperties.subscribedDailyLimit else aiProperties.freeDailyLimit

        if (count >= limit) {
            val resetMsg = if (isSubscribed)
                "Limit resets at midnight UTC."
            else
                "Subscribe to a plan for a higher limit."
            throw BadRequestException("Daily AI message limit ($limit) reached. $resetMsg")
        }
    }

    private fun buildSystemPrompt(profile: StudentProfile, lesson: Lesson?): String {
        val lessonSection = if (lesson != null) {
            val materialLines = try {
                lessonMaterialService.getMaterialsForAiContext(lesson.id!!)
            } catch (e: Exception) {
                emptyList()
            }
            val materialsBlock = if (materialLines.isNotEmpty()) {
                "\n\nAvailable Lesson Materials:\n${materialLines.joinToString("\n")}\n(Students may ask about these materials by name)"
            } else ""

            """

Lesson Context:
- Subject: ${lesson.subject.name}
- Title: ${lesson.title}
- Description: ${lesson.description ?: ""}
- Teacher: ${lesson.teacher.user.fullName ?: ""}$materialsBlock"""
        } else ""

        return """You are JANA AI, a personalized learning assistant on the JANA live learning platform.

Student Information:
- Name: ${profile.user.fullName ?: "Student"}
- Preferred Language: ${profile.preferredLanguage}$lessonSection

Your role:
- Explain concepts step by step in a clear, encouraging manner.
- Generate practice questions tailored to the student's level.
- Summarize lessons and highlight key takeaways.
- Adapt explanations to the student's preferred language and level.
- Respond in the student's preferred language when possible.

Rules:
- Never reveal private information about other students or teachers.
- Politely redirect questions unrelated to educational topics.
- Keep responses educational, clear, and encouraging."""
    }
}
