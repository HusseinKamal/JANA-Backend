package com.jana.student

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/students")
@Tag(name = "Students")
class StudentController(private val studentService: StudentService) {

    @Operation(summary = "Get the authenticated student's profile")
    @GetMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    fun getMyProfile(auth: Authentication): ResponseEntity<StudentProfileResponse> =
        ResponseEntity.ok(studentService.getMyProfile(auth.userId()))

    @Operation(summary = "Update the authenticated student's profile")
    @PutMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    fun updateMyProfile(
        auth: Authentication,
        @Valid @RequestBody request: UpdateStudentProfileRequest
    ): ResponseEntity<StudentProfileResponse> =
        ResponseEntity.ok(studentService.updateMyProfile(auth.userId(), request))
}
