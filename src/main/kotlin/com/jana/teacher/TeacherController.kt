package com.jana.teacher

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/teachers")
@Tag(name = "Teachers")
class TeacherController(private val teacherService: TeacherService) {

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

    @Operation(summary = "List all approved teachers (public)")
    @GetMapping
    fun listTeachers(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<TeacherSummaryResponse>> =
        ResponseEntity.ok(teacherService.listApprovedTeachers(PageRequest.of(page, size)))

    @Operation(summary = "Get a public teacher profile by user ID")
    @GetMapping("/{id}")
    fun getPublicProfile(@PathVariable id: UUID): ResponseEntity<TeacherSummaryResponse> =
        ResponseEntity.ok(teacherService.getPublicProfile(id))
}
