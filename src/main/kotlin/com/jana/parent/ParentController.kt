package com.jana.parent

import com.jana.booking.BookingResponse
import com.jana.course.PurchaseReceiptDto
import com.jana.exam.AttemptDto
import com.jana.feedback.Feedback
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/parents")
@Tag(name = "Parents", description = "Parent portal for monitoring children")
class ParentController(
    private val parentService: ParentService
) {

    @Operation(summary = "Get current parent profile")
    @GetMapping("/me")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun getMyProfile(auth: Authentication): ResponseEntity<ParentProfileResponse> =
        ResponseEntity.ok(parentService.getProfile(auth.userId()))

    @Operation(summary = "Update current parent profile")
    @PutMapping("/me")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun updateMyProfile(
        auth: Authentication,
        @Valid @RequestBody request: UpdateParentProfileRequest
    ): ResponseEntity<ParentProfileResponse> =
        ResponseEntity.ok(parentService.updateProfile(auth.userId(), request))

    @Operation(summary = "Get list of linked children")
    @GetMapping("/me/children")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun getChildren(auth: Authentication): ResponseEntity<List<ChildSummaryDto>> =
        ResponseEntity.ok(parentService.getChildren(auth.userId()))

    @Operation(summary = "Link a child by email")
    @PostMapping("/me/children")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun linkChild(
        auth: Authentication,
        @Valid @RequestBody request: LinkChildRequest
    ): ResponseEntity<ChildSummaryDto> =
        ResponseEntity.status(HttpStatus.CREATED).body(parentService.linkChild(auth.userId(), request))

    @Operation(summary = "Unlink a child")
    @DeleteMapping("/me/children/{studentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun unlinkChild(
        auth: Authentication,
        @PathVariable studentId: UUID
    ) {
        parentService.unlinkChild(auth.userId(), studentId)
    }

    @Operation(summary = "Get a child's overall learning progress summary")
    @GetMapping("/me/children/{studentId}/progress")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun getChildProgress(
        auth: Authentication,
        @PathVariable studentId: UUID
    ): ResponseEntity<ChildProgressDto> =
        ResponseEntity.ok(parentService.getChildProgress(auth.userId(), studentId))

    @Operation(summary = "Get upcoming live lessons for a child")
    @GetMapping("/me/children/{studentId}/upcoming-lessons")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun getChildUpcomingLessons(
        auth: Authentication,
        @PathVariable studentId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<BookingResponse>> =
        ResponseEntity.ok(parentService.getChildUpcomingLessons(auth.userId(), studentId, PageRequest.of(page, size)))

    @Operation(summary = "Get enrolled courses/purchases for a child")
    @GetMapping("/me/children/{studentId}/courses")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun getChildCourses(
        auth: Authentication,
        @PathVariable studentId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<PurchaseReceiptDto>> =
        ResponseEntity.ok(parentService.getChildCourses(auth.userId(), studentId, PageRequest.of(page, size)))

    @Operation(summary = "Get exam results for a child")
    @GetMapping("/me/children/{studentId}/exam-results")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun getChildExamResults(
        auth: Authentication,
        @PathVariable studentId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<AttemptDto>> =
        ResponseEntity.ok(parentService.getChildExamResults(auth.userId(), studentId, PageRequest.of(page, size)))

    @Operation(summary = "Get teacher feedback for a child")
    @GetMapping("/me/children/{studentId}/feedback")
    @PreAuthorize("hasAnyRole('PARENT', 'ADMIN')")
    fun getChildFeedback(
        auth: Authentication,
        @PathVariable studentId: UUID
    ): ResponseEntity<List<Feedback>> =
        ResponseEntity.ok(parentService.getChildFeedback(auth.userId(), studentId))
}
