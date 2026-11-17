package com.jana.subject

import com.jana.teacher.TeacherSummaryResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/subjects")
@Tag(name = "Subjects")
class SubjectController(private val subjectService: SubjectService) {

    @Operation(summary = "List all active subjects")
    @GetMapping
    fun listActive(): ResponseEntity<List<SubjectResponse>> =
        ResponseEntity.ok(subjectService.getAllActive())

    @Operation(summary = "Get a subject by ID")
    @GetMapping("/{id}")
    fun getById(@PathVariable id: UUID): ResponseEntity<SubjectResponse> =
        ResponseEntity.ok(subjectService.getById(id))

    @Operation(summary = "List approved teachers for a subject (paginated)")
    @GetMapping("/{id}/teachers")
    fun getTeachers(
        @PathVariable id: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<TeacherSummaryResponse>> =
        ResponseEntity.ok(
            subjectService.getTeachersBySubject(
                id,
                PageRequest.of(page, size, Sort.by("averageRating").descending())
            )
        )
}
