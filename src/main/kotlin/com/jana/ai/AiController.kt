package com.jana.ai

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/ai")
@Tag(name = "AI Assistant")
class AiController(private val learningAssistantService: LearningAssistantService) {

    @Operation(summary = "Get all AI conversations for the authenticated user")
    @GetMapping("/conversations")
    fun getConversations(auth: Authentication) =
        ResponseEntity.ok(learningAssistantService.getConversations(auth.userId()))

    @Operation(summary = "Start a new AI conversation")
    @PostMapping("/conversations")
    fun startConversation(
        auth: Authentication,
        @RequestBody request: StartConversationRequest = StartConversationRequest()
    ): ResponseEntity<AiConversationSummaryResponse> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(learningAssistantService.startConversation(auth.userId(), request))

    @Operation(summary = "Get AI conversation details with messages")
    @GetMapping("/conversations/{id}")
    fun getConversation(
        @PathVariable id: UUID,
        auth: Authentication
    ) = ResponseEntity.ok(learningAssistantService.getConversationDetail(id, auth.userId()))

    @Operation(summary = "Send a message in an AI conversation")
    @PostMapping("/conversations/{id}/messages")
    fun sendMessage(
        @PathVariable id: UUID,
        auth: Authentication,
        @Valid @RequestBody request: SendMessageRequest
    ) = ResponseEntity.ok(learningAssistantService.sendMessage(id, auth.userId(), request))

    @Operation(summary = "Delete an AI conversation")
    @DeleteMapping("/conversations/{id}")
    fun deleteConversation(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<Void> {
        learningAssistantService.deleteConversation(id, auth.userId())
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Generate a lesson summary via AI")
    @PostMapping("/lessons/{lessonId}/summarize")
    fun summarizeLesson(
        @PathVariable lessonId: UUID,
        auth: Authentication,
        @RequestBody(required = false) request: SummarizeLessonRequest?
    ) = ResponseEntity.ok(
        learningAssistantService.summarizeLesson(lessonId, auth.userId(), request ?: SummarizeLessonRequest())
    )

    @Operation(summary = "Generate practice questions for a lesson via AI")
    @PostMapping("/lessons/{lessonId}/practice-questions")
    fun generatePracticeQuestions(
        @PathVariable lessonId: UUID,
        auth: Authentication,
        @Valid @RequestBody(required = false) request: PracticeQuestionsRequest?
    ) = ResponseEntity.ok(
        learningAssistantService.generatePracticeQuestions(lessonId, auth.userId(), request ?: PracticeQuestionsRequest())
    )
}
