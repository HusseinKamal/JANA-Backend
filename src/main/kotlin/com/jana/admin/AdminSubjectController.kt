package com.jana.admin

import com.jana.subject.CreateSubjectRequest
import com.jana.subject.SubjectResponse
import com.jana.subject.SubjectService
import com.jana.subject.UpdateSubjectRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/admin/subjects")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
class AdminSubjectController(private val subjectService: SubjectService) {

    @Operation(summary = "List all subjects including INACTIVE")
    @GetMapping
    fun listAll(): ResponseEntity<List<SubjectResponse>> =
        ResponseEntity.ok(subjectService.getAll())

    @Operation(summary = "Create a new subject")
    @PostMapping
    fun create(
        @Valid @RequestBody req: CreateSubjectRequest
    ): ResponseEntity<SubjectResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(subjectService.create(req))

    @Operation(summary = "Update a subject")
    @PutMapping("/{id}")
    fun update(
        @PathVariable id: UUID,
        @Valid @RequestBody req: UpdateSubjectRequest
    ): ResponseEntity<SubjectResponse> =
        ResponseEntity.ok(subjectService.update(id, req))

    @Operation(summary = "Delete a subject (fails if teachers are assigned)")
    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: UUID): ResponseEntity<Void> {
        subjectService.delete(id)
        return ResponseEntity.noContent().build()
    }
}
