package com.jana.lesson

import com.jana.zoom.SdkSignatureRequest
import com.jana.zoom.SdkSignatureResponse
import com.jana.zoom.StudentZoomCredentials
import com.jana.zoom.TeacherZoomCredentials
import com.jana.zoom.ZoomMeetingService
import com.jana.teacher.TeacherIdResolver
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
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
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/lessons")
@Tag(name = "Lessons")
class LessonController(
    private val lessonService: LessonService,
    private val zoomMeetingService: ZoomMeetingService,
    private val teacherIdResolver: TeacherIdResolver
) {

    @Operation(summary = "Browse scheduled lessons (public, filterable by subject and teacher)")
    @GetMapping
    fun browseScheduledLessons(
        @RequestParam(required = false) subjectId: UUID?,
        @Parameter(description = "Teacher UUID or 4-character teacher code") @RequestParam(required = false) teacherId: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<LessonSummaryResponse>> =
        ResponseEntity.ok(
            lessonService.browseScheduledLessons(
                subjectId,
                teacherId?.takeIf { it.isNotBlank() }?.let(teacherIdResolver::resolve),
                PageRequest.of(page, size, Sort.by("startAt").ascending())
            )
        )

    @Operation(summary = "Get a lesson by ID (public)")
    @GetMapping("/{id}")
    fun getLesson(@PathVariable id: UUID): ResponseEntity<LessonResponse> =
        ResponseEntity.ok(lessonService.getLesson(id))

    @Operation(summary = "Get all lessons for the authenticated teacher")
    @GetMapping("/me")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyLessons(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<LessonSummaryResponse>> =
        ResponseEntity.ok(
            lessonService.getMyLessons(
                auth.userId(),
                PageRequest.of(page, size)
            )
        )

    @Operation(summary = "Create a new lesson")
    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    fun createLesson(
        auth: Authentication,
        @Valid @RequestBody request: CreateLessonRequest
    ): ResponseEntity<LessonResponse> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(lessonService.createLesson(auth.userId(), request))

    @Operation(summary = "Update a lesson (DRAFT or SCHEDULED only)")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateLesson(
        @PathVariable id: UUID,
        auth: Authentication,
        @Valid @RequestBody request: UpdateLessonRequest
    ): ResponseEntity<LessonResponse> =
        ResponseEntity.ok(lessonService.updateLesson(auth.userId(), id, request))

    @Operation(summary = "Delete a lesson (DRAFT only)")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteLesson(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<Void> {
        lessonService.deleteLesson(auth.userId(), id)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Start a scheduled lesson (transitions SCHEDULED → LIVE)")
    @PostMapping("/{id}/start")
    @PreAuthorize("hasRole('TEACHER')")
    fun startLesson(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<LessonResponse> =
        ResponseEntity.ok(lessonService.startLesson(auth.userId(), id))

    @Operation(summary = "Complete a live lesson (transitions LIVE → COMPLETED)")
    @PostMapping("/{id}/complete")
    @PreAuthorize("hasRole('TEACHER')")
    fun completeLesson(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<LessonResponse> =
        ResponseEntity.ok(lessonService.completeLesson(auth.userId(), id))

    @Operation(summary = "Cancel a lesson (DRAFT or SCHEDULED only, cascades to confirmed bookings)")
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasRole('TEACHER')")
    fun cancelLesson(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<LessonResponse> =
        ResponseEntity.ok(lessonService.cancelLesson(auth.userId(), id))

    // ── Zoom sub-endpoints ────────────────────────────────────────────────────

    @Operation(summary = "Get Zoom join credentials for a confirmed student")
    @GetMapping("/{id}/zoom/join")
    @PreAuthorize("hasRole('STUDENT')")
    fun getZoomJoinCredentials(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<StudentZoomCredentials> =
        ResponseEntity.ok(zoomMeetingService.getStudentCredentials(id, auth.userId()))

    @Operation(summary = "Get Zoom start credentials for the lesson owner (teacher)")
    @GetMapping("/{id}/zoom/start")
    @PreAuthorize("hasRole('TEACHER')")
    fun getZoomStartCredentials(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<TeacherZoomCredentials> =
        ResponseEntity.ok(zoomMeetingService.getTeacherCredentials(id, auth.userId()))

    @Operation(summary = "Generate a Zoom SDK signature on demand (role 0 = attendee, 1 = host)")
    @PostMapping("/{id}/zoom/signature")
    @PreAuthorize("isAuthenticated()")
    fun generateZoomSdkSignature(
        @PathVariable id: UUID,
        auth: Authentication,
        @Valid @RequestBody request: SdkSignatureRequest
    ): ResponseEntity<SdkSignatureResponse> =
        ResponseEntity.ok(zoomMeetingService.generateSdkSignature(id, auth.userId(), request.role))
}
