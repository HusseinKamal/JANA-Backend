package com.jana.branding

import com.jana.common.NotFoundException
import com.jana.teacher.TeacherRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class BrandingServiceImpl(
    private val brandingRepository: TeacherBrandingRepository,
    private val teacherRepository: TeacherRepository
) : BrandingService {

    @Transactional(readOnly = true)
    override fun getByTeacherId(teacherProfileId: UUID): BrandingDto =
        brandingRepository.findByTeacherId(teacherProfileId)
            .map { it.toDto() }
            .orElseThrow { NotFoundException("Branding not configured for this teacher") }

    @Transactional
    override fun upsertMyBranding(teacherUserId: UUID, request: BrandingUpdateRequest): BrandingDto {
        val teacher = teacherRepository.findByUserId(teacherUserId)
            .orElseThrow { NotFoundException("Teacher profile not found") }
        return upsert(teacher.id!!, request)
    }

    override fun getByTeacherIdAdmin(teacherProfileId: UUID): BrandingDto =
        getByTeacherId(teacherProfileId)

    @Transactional
    override fun upsertBrandingAdmin(teacherProfileId: UUID, request: BrandingUpdateRequest): BrandingDto {
        // Verify teacher exists
        teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }
        return upsert(teacherProfileId, request)
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun upsert(teacherProfileId: UUID, request: BrandingUpdateRequest): BrandingDto {
        val teacher = teacherRepository.findById(teacherProfileId)
            .orElseThrow { NotFoundException("Teacher not found") }

        val branding = brandingRepository.findByTeacherId(teacherProfileId)
            .orElseGet { TeacherBranding(teacher = teacher) }

        request.displayName?.let   { branding.displayName    = it }
        request.tagline?.let       { branding.tagline         = it }
        request.logoUrl?.let       { branding.logoUrl         = it }
        request.bannerUrl?.let     { branding.bannerUrl       = it }
        request.primaryColor?.let  { branding.primaryColor    = it }
        request.secondaryColor?.let { branding.secondaryColor = it }
        request.aboutHtml?.let     { branding.aboutHtml       = it }
        request.socialLinks?.let   { branding.socialLinks     = it }

        return brandingRepository.save(branding).toDto()
    }
}
