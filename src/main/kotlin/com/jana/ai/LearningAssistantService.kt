package com.jana.ai

import java.util.UUID

interface LearningAssistantService {
    fun startConversation(studentId: UUID, request: StartConversationRequest): AiConversationSummaryResponse
    fun sendMessage(conversationId: UUID, studentId: UUID, request: SendMessageRequest): AiConversationDetailResponse
    fun summarizeLesson(lessonId: UUID, studentId: UUID, request: SummarizeLessonRequest): AiMessageResponse
    fun generatePracticeQuestions(lessonId: UUID, studentId: UUID, request: PracticeQuestionsRequest): AiMessageResponse
    fun getConversations(studentId: UUID): List<AiConversationSummaryResponse>
    fun getConversationDetail(conversationId: UUID, studentId: UUID): AiConversationDetailResponse
    fun deleteConversation(conversationId: UUID, studentId: UUID)
}
