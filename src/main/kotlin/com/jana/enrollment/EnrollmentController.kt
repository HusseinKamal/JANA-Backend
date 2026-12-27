package com.jana.enrollment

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
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/enrollment")
@Tag(name = "Enrollment")
class EnrollmentController(
    private val enrollmentService: EnrollmentService,
    private val teacherIdResolver: TeacherIdResolver
) {

    @Operation(summary = "Student enrolls with a teacher")
    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    fun enroll(
        auth: Authentication,
        @Valid @RequestBody request: EnrollRequest
    ): ResponseEntity<EnrolledTeacherDto> {
        val dto = enrollmentService.enroll(auth.userId(), teacherIdResolver.resolve(request.teacherId))
        return ResponseEntity.status(HttpStatus.CREATED).body(dto)
    }

    @Operation(summary = "Student withdraws from a teacher")
    @DeleteMapping("/{teacherId}")
    @PreAuthorize("hasRole('STUDENT')")
    fun withdraw(
        auth: Authentication,
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable teacherId: String
    ): ResponseEntity<Void> {
        enrollmentService.withdraw(auth.userId(), teacherIdResolver.resolve(teacherId))
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Student lists their actively enrolled teachers")
    @GetMapping("/teachers")
    @PreAuthorize("hasRole('STUDENT')")
    fun listMyTeachers(auth: Authentication): ResponseEntity<List<EnrolledTeacherDto>> =
        ResponseEntity.ok(enrollmentService.listEnrolledTeachers(auth.userId()))

    @Operation(summary = "Teacher lists their actively enrolled students (paged)")
    @GetMapping("/students")
    @PreAuthorize("hasRole('TEACHER')")
    fun listMyStudents(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<EnrolledStudentDto>> =
        ResponseEntity.ok(
            enrollmentService.listEnrolledStudents(
                auth.userId(),
                PageRequest.of(page, size, Sort.by("enrolledAt").descending())
            )
        )
}
