package com.jana.branding

import java.util.UUID

interface BrandingService {
    /** Public: get branding for any teacher by their profile ID. */
    fun getByTeacherId(teacherProfileId: UUID): BrandingDto

    /** Teacher upserts their own branding. */
    fun upsertMyBranding(teacherUserId: UUID, request: BrandingUpdateRequest): BrandingDto

    /** Admin reads any teacher's branding. */
    fun getByTeacherIdAdmin(teacherProfileId: UUID): BrandingDto

    /** Admin updates any teacher's branding. */
    fun upsertBrandingAdmin(teacherProfileId: UUID, request: BrandingUpdateRequest): BrandingDto
}
