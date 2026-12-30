package com.jana.teacher

import com.jana.booking.BookingService
import com.jana.booking.StudentSummaryResponse
import com.jana.lesson.LessonService
import com.jana.lesson.LessonSummaryResponse
import com.jana.messaging.MessageDto
import com.jana.messaging.MessagingService
import com.jana.messaging.SendMessageRequest
import com.jana.subject.SubjectResponse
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
import java.math.BigDecimal
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/teachers")
@Tag(name = "Teachers")
class TeacherController(
    private val teacherService: TeacherService,
    private val lessonService: LessonService,
    private val bookingService: BookingService,
    private val messagingService: MessagingService,
    private val teacherIdResolver: TeacherIdResolver
) {

    @Operation(summary = "Get the authenticated teacher's full profile")
    @GetMapping("/me")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyProfile(auth: Authentication): ResponseEntity<TeacherProfileResponse> =
        ResponseEntity.ok(teacherService.getMyProfile(auth.userId()))

    @Operation(summary = "Update the authenticated teacher's profile")
    @PutMapping("/me")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateMyProfile(
        auth: Authentication,
        @Valid @RequestBody request: UpdateTeacherProfileRequest
    ): ResponseEntity<TeacherProfileResponse> =
        ResponseEntity.ok(teacherService.updateMyProfile(auth.userId(), request))

    @Operation(summary = "List approved teachers with optional filters (public)")
    @GetMapping
    fun listTeachers(
        @RequestParam(required = false) subjectId: UUID?,
        @RequestParam(required = false) search: String?,
        @RequestParam(required = false) minRating: BigDecimal?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<TeacherSummaryResponse>> =
        ResponseEntity.ok(
            teacherService.browseTeachers(
                subjectId, search, minRating,
                PageRequest.of(page, size, Sort.by("averageRating").descending())
            )
        )

    @Operation(summary = "Get a public teacher profile by profile ID or code")
    @GetMapping("/{id}")
    fun getPublicProfile(
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable id: String
    ): ResponseEntity<TeacherPublicResponse> =
        ResponseEntity.ok(teacherService.getPublicProfile(teacherIdResolver.resolve(id)))

    @Operation(summary = "Get message history with a teacher by teacher ID or code")
    @GetMapping("/{id}/messages")
    fun getTeacherMessages(
        auth: Authentication,
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable id: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "50") size: Int
    ): ResponseEntity<Page<MessageDto>> {
        val teacherProfileId = teacherIdResolver.resolve(id)
        return ResponseEntity.ok(
            messagingService.getMessages(
                auth.userId(),
                teacherProfileId,
                PageRequest.of(page, size, Sort.by("createdAt").descending())
            )
        )
    }

    @Operation(summary = "Send a message to a teacher by teacher ID or code")
    @PostMapping("/{id}/messages")
    fun sendMessageToTeacher(
        auth: Authentication,
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable id: String,
        @RequestBody request: SendMessageRequest
    ): ResponseEntity<MessageDto> {
        val teacherProfileId = teacherIdResolver.resolve(id)
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(messagingService.sendMessage(auth.userId(), teacherProfileId, request.content))
    }

    @Operation(summary = "Get the authenticated teacher's subjects")
    @GetMapping("/me/subjects")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMySubjects(auth: Authentication): ResponseEntity<List<SubjectResponse>> =
        ResponseEntity.ok(teacherService.getMySubjects(auth.userId()))

    @Operation(summary = "Add a subject to the authenticated teacher's profile")
    @PostMapping("/me/subjects/{subjectId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun addSubject(
        auth: Authentication,
        @PathVariable subjectId: UUID
    ): ResponseEntity<SubjectResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(
            teacherService.addSubject(auth.userId(), subjectId)
        )

    @Operation(summary = "Remove a subject from the authenticated teacher's profile")
    @DeleteMapping("/me/subjects/{subjectId}")
    @PreAuthorize("hasRole('TEACHER')")
    fun removeSubject(
        auth: Authentication,
        @PathVariable subjectId: UUID
    ): ResponseEntity<Void> {
        teacherService.removeSubject(auth.userId(), subjectId)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Get all lessons for the authenticated teacher (paginated)")
    @GetMapping("/me/lessons")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyLessons(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<LessonSummaryResponse>> =
        ResponseEntity.ok(
            lessonService.getMyLessons(
                auth.userId(),
                PageRequest.of(page, size, Sort.by("startAt").descending())
            )
        )

    @Operation(summary = "Get all students who have confirmed bookings with the authenticated teacher")
    @GetMapping("/me/students")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyStudents(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<StudentSummaryResponse>> =
        ResponseEntity.ok(
            bookingService.getStudentsByTeacher(
                auth.userId(),
                PageRequest.of(page, size)
            )
        )
}
