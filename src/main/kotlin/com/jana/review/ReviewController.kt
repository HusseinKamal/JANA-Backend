package com.jana.review

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/teachers/{teacherProfileId}/reviews")
@Tag(name = "Reviews")
class ReviewController(private val reviewService: ReviewService) {

    @Operation(summary = "List reviews for a teacher (public)")
    @GetMapping
    fun getReviews(
        @PathVariable teacherProfileId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<ReviewResponse>> =
        ResponseEntity.ok(
            reviewService.getReviewsForTeacher(
                teacherProfileId,
                PageRequest.of(page, size, Sort.by("createdAt").descending())
            )
        )

    @Operation(summary = "Get rating summary for a teacher (public)")
    @GetMapping("/summary")
    fun getSummary(
        @PathVariable teacherProfileId: UUID
    ): ResponseEntity<ReviewSummaryResponse> =
        ResponseEntity.ok(reviewService.getSummaryForTeacher(teacherProfileId))

    @Operation(summary = "Submit a review for a completed lesson (student only)")
    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    fun submitReview(
        auth: Authentication,
        @PathVariable teacherProfileId: UUID,
        @Valid @RequestBody request: SubmitReviewRequest
    ): ResponseEntity<ReviewResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(
            reviewService.submitReview(auth.userId(), teacherProfileId, request)
        )
}
