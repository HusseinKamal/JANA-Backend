package com.jana.ai

import com.jana.auth.User
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.config.AiProperties
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.student.StudentProfile
import com.jana.student.StudentRepository
import com.jana.subscription.StudentSubscription
import com.jana.subscription.StudentSubscriptionRepository
import com.jana.upload.LessonMaterialService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.Optional
import java.util.UUID

class LearningAssistantServiceImplTest {

    // ── Mocks ─────────────────────────────────────────────────────────────────
    private lateinit var aiConversationRepository: AiConversationRepository
    private lateinit var aiMessageRepository: AiMessageRepository
    private lateinit var lessonRepository: LessonRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var studentRepository: StudentRepository
    private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository
    private lateinit var geminiClient: GeminiClient
    private lateinit var aiProperties: AiProperties
    private lateinit var lessonMaterialService: LessonMaterialService

    // ── SUT ───────────────────────────────────────────────────────────────────
    private lateinit var service: LearningAssistantServiceImpl

    // ── Shared fixtures ───────────────────────────────────────────────────────
    private val studentId        = UUID.randomUUID()
    private val conversationId   = UUID.randomUUID()
    private val lessonId         = UUID.randomUUID()
    private val anotherStudentId = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        aiConversationRepository      = mockk()
        aiMessageRepository           = mockk()
        lessonRepository              = mockk()
        bookingRepository             = mockk()
        studentRepository             = mockk()
        studentSubscriptionRepository = mockk()
        geminiClient                  = mockk()
        aiProperties                  = buildAiProperties()
        lessonMaterialService         = mockk()

        service = LearningAssistantServiceImpl(
            aiConversationRepository      = aiConversationRepository,
            aiMessageRepository           = aiMessageRepository,
            lessonRepository              = lessonRepository,
            bookingRepository             = bookingRepository,
            studentRepository             = studentRepository,
            studentSubscriptionRepository = studentSubscriptionRepository,
            geminiClient                  = geminiClient,
            aiProperties                  = aiProperties,
            lessonMaterialService         = lessonMaterialService
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildUser(id: UUID = studentId): User = mockk<User>().also { user ->
        every { user.id }       returns id
        every { user.fullName } returns "Test Student"
    }

    private fun buildStudentProfile(userId: UUID = studentId): StudentProfile =
        mockk<StudentProfile>().also { profile ->
            every { profile.preferredLanguage } returns "en"
            every { profile.user }              returns buildUser(userId)
        }

    private fun buildLesson(id: UUID = lessonId): Lesson {
        val subjectMock = mockk<com.jana.subject.Subject>()
        every { subjectMock.name } returns "Math"

        val teacherUserMock = mockk<User>()
        every { teacherUserMock.fullName } returns "Teacher Name"

        val teacherMock = mockk<com.jana.teacher.TeacherProfile>()
        every { teacherMock.user } returns teacherUserMock

        return mockk<Lesson>().also { lesson ->
            every { lesson.id }          returns id
            every { lesson.title }       returns "Algebra 101"
            every { lesson.description } returns "Learn algebra"
            every { lesson.subject }     returns subjectMock
            every { lesson.teacher }     returns teacherMock
        }
    }

    private fun buildConversation(
        id: UUID = conversationId,
        studentUserId: UUID = studentId
    ): AiConversation = mockk<AiConversation>().also { conv ->
        every { conv.id }        returns id
        every { conv.title }     returns "Test"
        every { conv.lesson }    returns null
        every { conv.createdAt } returns Instant.now()
        every { conv.updatedAt } returns Instant.now()
        every { conv.student }   returns buildUser(studentUserId)
    }

    private fun buildAiProperties() = AiProperties(
        freeDailyLimit       = 5,
        subscribedDailyLimit = 20,
        maxMessageLength     = 4000,
        maxContextMessages   = 10
    )

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    fun `startConversation_withoutLesson_success`() {
        val profile      = buildStudentProfile()
        val conversation = buildConversation()

        every { studentRepository.findByUserId(studentId) } returns Optional.of(profile)
        every { aiConversationRepository.save(any()) }       returns conversation

        val result = service.startConversation(studentId, StartConversationRequest())

        assertEquals(0, result.messageCount)
        assertNull(result.lessonId)
    }

    @Test
    fun `startConversation_withLesson_requiresBooking_throwsForbidden`() {
        val lesson = buildLesson()

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every {
            bookingRepository.existsByLessonIdAndStudentIdAndStatus(
                lessonId, studentId, BookingStatus.CONFIRMED
            )
        } returns false

        assertThrows<ForbiddenException> {
            service.startConversation(studentId, StartConversationRequest(lessonId = lessonId))
        }
    }

    @Test
    fun `startConversation_withLesson_hasBooking_success`() {
        val lesson   = buildLesson()
        val profile  = buildStudentProfile()
        val conversation = mockk<AiConversation>().also { conv ->
            every { conv.id }        returns conversationId
            every { conv.title }     returns "Lesson: Algebra 101"
            every { conv.lesson }    returns lesson
            every { conv.createdAt } returns Instant.now()
            every { conv.updatedAt } returns Instant.now()
        }

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every {
            bookingRepository.existsByLessonIdAndStudentIdAndStatus(
                lessonId, studentId, BookingStatus.CONFIRMED
            )
        } returns true
        every { studentRepository.findByUserId(studentId) } returns Optional.of(profile)
        every { aiConversationRepository.save(any()) }       returns conversation

        val result = service.startConversation(studentId, StartConversationRequest(lessonId = lessonId))

        assertEquals(lessonId, result.lessonId)
    }

    @Test
    fun `sendMessage_success_persists_userAndAssistantMessages`() {
        val conversation = buildConversation()
        val userMsg      = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.USER
            every { it.content }    returns "Question"
            every { it.tokenUsage } returns null
            every { it.createdAt }  returns Instant.now()
        }
        val assistantMsg = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.ASSISTANT
            every { it.content }    returns "Answer text"
            every { it.tokenUsage } returns 42
            every { it.createdAt }  returns Instant.now()
        }

        every { aiConversationRepository.findByIdAndStudentId(conversationId, studentId) } returns Optional.of(conversation)
        every { aiMessageRepository.countTodayUserMessages(studentId, any(), any()) }       returns 0L
        every { studentSubscriptionRepository.findActiveByStudentId(studentId, any()) }     returns emptyList()
        every { aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId) } returns emptyList()
        every { studentRepository.findByUserId(studentId) }     returns Optional.of(buildStudentProfile())
        every { geminiClient.chatWithUsage(any(), any()) }       returns GeminiClient.GeminiResponse("Answer text", 42)
        every { aiMessageRepository.save(match { it.role == MessageRole.USER }) }      returns userMsg
        every { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT }) } returns assistantMsg
        every { aiConversationRepository.save(any()) }           returns conversation
        every { aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId) } returns listOf(userMsg, assistantMsg)

        service.sendMessage(conversationId, studentId, SendMessageRequest("Question"))

        verify { aiMessageRepository.save(match { it.role == MessageRole.USER }) }
        verify { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT && it.content == "Answer text" }) }
    }

    @Test
    fun `sendMessage_geminiReturnsNull_persistsFallbackMessage`() {
        val conversation = buildConversation()
        val userMsg      = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.USER
            every { it.content }    returns "Question"
            every { it.tokenUsage } returns null
            every { it.createdAt }  returns Instant.now()
        }
        val fallbackMsg  = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.ASSISTANT
            every { it.content }    returns "I'm temporarily unavailable. Please try again in a moment."
            every { it.tokenUsage } returns null
            every { it.createdAt }  returns Instant.now()
        }

        every { aiConversationRepository.findByIdAndStudentId(conversationId, studentId) } returns Optional.of(conversation)
        every { aiMessageRepository.countTodayUserMessages(studentId, any(), any()) }       returns 0L
        every { studentSubscriptionRepository.findActiveByStudentId(studentId, any()) }     returns emptyList()
        every { aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId) } returns emptyList()
        every { studentRepository.findByUserId(studentId) }  returns Optional.of(buildStudentProfile())
        every { geminiClient.chatWithUsage(any(), any()) }    returns GeminiClient.GeminiResponse(null, null)
        every { aiMessageRepository.save(match { it.role == MessageRole.USER }) }      returns userMsg
        every { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT }) } returns fallbackMsg
        every { aiConversationRepository.save(any()) }        returns conversation
        every { aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId) } returns listOf(userMsg, fallbackMsg)

        service.sendMessage(conversationId, studentId, SendMessageRequest("Question"))

        verify { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT && it.content.contains("unavailable") }) }
    }

    @Test
    fun `sendMessage_rateLimitExceeded_throwsBadRequest`() {
        val conversation = buildConversation()

        every { aiConversationRepository.findByIdAndStudentId(conversationId, studentId) } returns Optional.of(conversation)
        every { aiMessageRepository.countTodayUserMessages(studentId, any(), any()) }       returns 5L  // == freeDailyLimit=5
        every { studentSubscriptionRepository.findActiveByStudentId(studentId, any()) }     returns emptyList()

        val ex = assertThrows<BadRequestException> {
            service.sendMessage(conversationId, studentId, SendMessageRequest("Question"))
        }
        assert(ex.message.contains("Daily AI message limit"))
    }

    @Test
    fun `sendMessage_wrongConversationOwner_throwsForbidden`() {
        every { aiConversationRepository.findByIdAndStudentId(conversationId, studentId) } returns Optional.empty()

        assertThrows<ForbiddenException> {
            service.sendMessage(conversationId, studentId, SendMessageRequest("Question"))
        }
    }

    @Test
    fun `sendMessage_subscribedUser_hasHigherLimit`() {
        val conversation   = buildConversation()
        val subscription   = mockk<StudentSubscription>()
        val userMsg        = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.USER
            every { it.content }    returns "Question"
            every { it.tokenUsage } returns null
            every { it.createdAt }  returns Instant.now()
        }
        val assistantMsg   = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.ASSISTANT
            every { it.content }    returns "Answer"
            every { it.tokenUsage } returns 10
            every { it.createdAt }  returns Instant.now()
        }

        every { aiConversationRepository.findByIdAndStudentId(conversationId, studentId) } returns Optional.of(conversation)
        // 10 messages today — above free limit (5) but below subscribed limit (20)
        every { aiMessageRepository.countTodayUserMessages(studentId, any(), any()) }       returns 10L
        every { studentSubscriptionRepository.findActiveByStudentId(studentId, any()) }     returns listOf(subscription)
        every { aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId) } returns emptyList()
        every { studentRepository.findByUserId(studentId) }     returns Optional.of(buildStudentProfile())
        every { geminiClient.chatWithUsage(any(), any()) }       returns GeminiClient.GeminiResponse("Answer", 10)
        every { aiMessageRepository.save(match { it.role == MessageRole.USER }) }      returns userMsg
        every { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT }) } returns assistantMsg
        every { aiConversationRepository.save(any()) }           returns conversation
        every { aiMessageRepository.findAllByConversationIdOrderByCreatedAtAsc(conversationId) } returns listOf(userMsg, assistantMsg)

        service.sendMessage(conversationId, studentId, SendMessageRequest("Question"))

        verify { geminiClient.chatWithUsage(any(), any()) }
    }

    @Test
    fun `summarizeLesson_noBooking_throwsForbidden`() {
        val lesson = buildLesson()

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every {
            bookingRepository.existsByLessonIdAndStudentIdAndStatus(
                lessonId, studentId, BookingStatus.CONFIRMED
            )
        } returns false

        assertThrows<ForbiddenException> {
            service.summarizeLesson(lessonId, studentId, SummarizeLessonRequest())
        }
    }

    @Test
    fun `summarizeLesson_withBooking_returnsAssistantMessage`() {
        val lesson   = buildLesson()
        val profile  = buildStudentProfile()
        val conversation = buildConversation()
        val userMsg  = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.USER
            every { it.content }    returns "prompt"
            every { it.tokenUsage } returns null
            every { it.createdAt }  returns Instant.now()
        }
        val assistantMsg = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.ASSISTANT
            every { it.content }    returns "Summary..."
            every { it.tokenUsage } returns 50
            every { it.createdAt }  returns Instant.now()
        }

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every {
            bookingRepository.existsByLessonIdAndStudentIdAndStatus(
                lessonId, studentId, BookingStatus.CONFIRMED
            )
        } returns true
        every { aiMessageRepository.countTodayUserMessages(studentId, any(), any()) } returns 0L
        every { studentSubscriptionRepository.findActiveByStudentId(studentId, any()) } returns emptyList()
        every { studentRepository.findByUserId(studentId) } returns Optional.of(profile)
        every { lessonMaterialService.getMaterialsForAiContext(lessonId) } returns emptyList()
        every { geminiClient.chatWithUsage(any(), any()) }   returns GeminiClient.GeminiResponse("Summary...", 50)
        every { aiConversationRepository.save(any()) }       returns conversation
        every { aiMessageRepository.save(match { it.role == MessageRole.USER }) }      returns userMsg
        every { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT }) } returns assistantMsg

        val result = service.summarizeLesson(lessonId, studentId, SummarizeLessonRequest())

        assertEquals(MessageRole.ASSISTANT, result.role)
        assertEquals("Summary...", result.content)
    }

    @Test
    fun `generatePracticeQuestions_success`() {
        val lesson   = buildLesson()
        val profile  = buildStudentProfile()
        val conversation = buildConversation()
        val userMsg  = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.USER
            every { it.content }    returns "prompt"
            every { it.tokenUsage } returns null
            every { it.createdAt }  returns Instant.now()
        }
        val assistantMsg = mockk<AiMessage>().also {
            every { it.id }         returns UUID.randomUUID()
            every { it.role }       returns MessageRole.ASSISTANT
            every { it.content }    returns "Q1: ..."
            every { it.tokenUsage } returns 60
            every { it.createdAt }  returns Instant.now()
        }
        val savedConversation = mockk<AiConversation>().also { conv ->
            every { conv.id }    returns UUID.randomUUID()
            every { conv.title } returns "Practice Questions: Algebra 101"
        }

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every {
            bookingRepository.existsByLessonIdAndStudentIdAndStatus(
                lessonId, studentId, BookingStatus.CONFIRMED
            )
        } returns true
        every { aiMessageRepository.countTodayUserMessages(studentId, any(), any()) } returns 0L
        every { studentSubscriptionRepository.findActiveByStudentId(studentId, any()) } returns emptyList()
        every { studentRepository.findByUserId(studentId) } returns Optional.of(profile)
        every { lessonMaterialService.getMaterialsForAiContext(lessonId) } returns emptyList()
        every { geminiClient.chatWithUsage(any(), any()) }   returns GeminiClient.GeminiResponse("Q1: ...", 60)
        every { aiConversationRepository.save(any()) }       returns savedConversation
        every { aiMessageRepository.save(match { it.role == MessageRole.USER }) }      returns userMsg
        every { aiMessageRepository.save(match { it.role == MessageRole.ASSISTANT }) } returns assistantMsg

        val result = service.generatePracticeQuestions(lessonId, studentId, PracticeQuestionsRequest())

        assertEquals(MessageRole.ASSISTANT, result.role)
        assert(savedConversation.title.startsWith("Practice Questions:"))
    }

    @Test
    fun `deleteConversation_wrongOwner_throwsForbidden`() {
        every { aiConversationRepository.findByIdAndStudentId(conversationId, studentId) } returns Optional.empty()

        assertThrows<ForbiddenException> {
            service.deleteConversation(conversationId, studentId)
        }
    }

    @Test
    fun `deleteConversation_success`() {
        val conversation = buildConversation()

        every { aiConversationRepository.findByIdAndStudentId(conversationId, studentId) } returns Optional.of(conversation)
        every { aiConversationRepository.delete(conversation) }                             returns Unit

        service.deleteConversation(conversationId, studentId)

        verify { aiConversationRepository.delete(conversation) }
    }
}
