package com.jana.teacher

import com.jana.common.NotFoundException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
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
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/teachers")
@Tag(name = "Teachers")
class TeacherAvailabilityController(
    private val availabilityService: TeacherAvailabilityService,
    private val teacherRepository: TeacherRepository,
    private val teacherIdResolver: TeacherIdResolver
) {

    // ── Public ────────────────────────────────────────────────────────────────

    @Operation(summary = "Get a teacher's weekly availability (public)")
    @GetMapping("/{id}/availability")
    fun getAvailability(
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable id: String
    ): ResponseEntity<List<AvailabilityResponse>> =
        ResponseEntity.ok(availabilityService.getAvailability(teacherIdResolver.resolve(id)))

    // ── Teacher self-management ────────────────────────────────────────────────

    @Operation(summary = "Get the authenticated teacher's availability slots")
    @GetMapping("/me/availability")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyAvailability(auth: Authentication): ResponseEntity<List<AvailabilityResponse>> =
        ResponseEntity.ok(availabilityService.getAvailability(resolveProfileId(auth)))

    @Operation(summary = "Add a weekly availability slot")
    @PostMapping("/me/availability")
    @PreAuthorize("hasRole('TEACHER')")
    fun addAvailability(
        auth: Authentication,
        @Valid @RequestBody req: CreateAvailabilityRequest
    ): ResponseEntity<AvailabilityResponse> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(availabilityService.addAvailability(auth.userId(), req))

    @Operation(summary = "Update an availability slot")
    @PutMapping("/me/availability/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun updateAvailability(
        auth: Authentication,
        @PathVariable id: UUID,
        @Valid @RequestBody req: UpdateAvailabilityRequest
    ): ResponseEntity<AvailabilityResponse> =
        ResponseEntity.ok(availabilityService.updateAvailability(auth.userId(), id, req))

    @Operation(summary = "Delete an availability slot")
    @DeleteMapping("/me/availability/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteAvailability(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        availabilityService.deleteAvailability(auth.userId(), id)
        return ResponseEntity.noContent().build()
    }

    // ── Availability exceptions ────────────────────────────────────────────────

    @Operation(summary = "Get the authenticated teacher's availability exceptions")
    @GetMapping("/me/availability/exceptions")
    @PreAuthorize("hasRole('TEACHER')")
    fun getExceptions(auth: Authentication): ResponseEntity<List<AvailabilityExceptionResponse>> =
        ResponseEntity.ok(availabilityService.getExceptions(resolveProfileId(auth)))

    @Operation(summary = "Add an availability exception date")
    @PostMapping("/me/availability/exceptions")
    @PreAuthorize("hasRole('TEACHER')")
    fun addException(
        auth: Authentication,
        @Valid @RequestBody req: CreateAvailabilityExceptionRequest
    ): ResponseEntity<AvailabilityExceptionResponse> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(availabilityService.addException(auth.userId(), req))

    @Operation(summary = "Delete an availability exception")
    @DeleteMapping("/me/availability/exceptions/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    fun deleteException(
        auth: Authentication,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        availabilityService.deleteException(auth.userId(), id)
        return ResponseEntity.noContent().build()
    }

    // ── Private helpers ────────────────────────────────────────────────────────

    private fun resolveProfileId(auth: Authentication): UUID =
        teacherRepository.findByUserId(auth.userId())
            .orElseThrow { NotFoundException("Teacher profile not found") }
            .id!!
}
