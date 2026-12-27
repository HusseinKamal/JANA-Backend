package com.jana.branding

import com.jana.teacher.TeacherIdResolver
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@Tag(name = "Branding")
class BrandingController(
    private val brandingService: BrandingService,
    private val teacherIdResolver: TeacherIdResolver
) {

    @Operation(summary = "Get teacher branding (public)")
    @GetMapping("/api/v1/branding/{teacherId}")
    fun getTeacherBranding(
        @Parameter(description = "Teacher UUID or 4-character teacher code") @PathVariable teacherId: String
    ): ResponseEntity<BrandingDto> =
        ResponseEntity.ok(brandingService.getByTeacherId(teacherIdResolver.resolve(teacherId)))

    @Operation(summary = "Teacher upserts own branding")
    @PutMapping("/api/v1/branding")
    @PreAuthorize("hasRole('TEACHER')")
    fun upsertMyBranding(
        auth: Authentication,
        @RequestBody request: BrandingUpdateRequest
    ): ResponseEntity<BrandingDto> =
        ResponseEntity.ok(brandingService.upsertMyBranding(auth.userId(), request))

    @Operation(summary = "Admin reads any teacher's branding")
    @GetMapping("/api/v1/admin/teachers/{teacherId}/branding")
    @PreAuthorize("hasRole('ADMIN')")
    fun adminGetBranding(@PathVariable teacherId: UUID): ResponseEntity<BrandingDto> =
        ResponseEntity.ok(brandingService.getByTeacherIdAdmin(teacherId))

    @Operation(summary = "Admin updates any teacher's branding")
    @PutMapping("/api/v1/admin/teachers/{teacherId}/branding")
    @PreAuthorize("hasRole('ADMIN')")
    fun adminUpsertBranding(
        @PathVariable teacherId: UUID,
        @RequestBody request: BrandingUpdateRequest
    ): ResponseEntity<BrandingDto> =
        ResponseEntity.ok(brandingService.upsertBrandingAdmin(teacherId, request))
}
