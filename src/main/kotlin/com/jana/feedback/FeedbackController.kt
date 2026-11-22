package com.jana.feedback

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/feedback")
@Tag(name = "Feedback")
class FeedbackController(
    private val feedbackService: FeedbackService
) {

    @Operation(summary = "Teacher submits feedback for a student")
    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    fun createFeedback(
        auth: Authentication,
        @Valid @RequestBody request: CreateFeedbackRequest
    ): ResponseEntity<FeedbackDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(feedbackService.createFeedback(auth.userId(), request))

    @Operation(summary = "Teacher views own feedback for a specific student")
    @GetMapping("/students/{studentId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun getFeedbackForStudent(
        auth: Authentication,
        @PathVariable studentId: UUID
    ): ResponseEntity<List<FeedbackDto>> =
        ResponseEntity.ok(feedbackService.getFeedbackForStudent(auth.userId(), studentId))

    @Operation(summary = "Student views all feedback they have received")
    @GetMapping("/my")
    @PreAuthorize("hasRole('STUDENT')")
    fun getMyFeedback(auth: Authentication): ResponseEntity<List<FeedbackDto>> =
        ResponseEntity.ok(feedbackService.getMyFeedback(auth.userId()))
}
