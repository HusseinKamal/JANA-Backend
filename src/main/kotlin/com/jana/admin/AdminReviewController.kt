package com.jana.admin

import com.jana.review.ReviewResponse
import com.jana.review.ReviewService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/admin/reviews")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
class AdminReviewController(private val reviewService: ReviewService) {

    @Operation(summary = "List reviews (optionally filtered by teacher)")
    @GetMapping
    fun listReviews(
        @RequestParam teacherProfileId: UUID?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<ReviewResponse>> {
        val pageable = PageRequest.of(page, size, Sort.by("createdAt").descending())
        val result = if (teacherProfileId != null) {
            reviewService.getReviewsForTeacher(teacherProfileId, pageable)
        } else {
            reviewService.getAllReviews(pageable)
        }
        return ResponseEntity.ok(result)
    }

    @Operation(summary = "Delete a review by ID")
    @DeleteMapping("/{reviewId}")
    fun deleteReview(
        auth: Authentication,
        @PathVariable reviewId: UUID
    ): ResponseEntity<Void> {
        reviewService.adminDeleteReview(reviewId, auth.userId())
        return ResponseEntity.noContent().build()
    }
}
