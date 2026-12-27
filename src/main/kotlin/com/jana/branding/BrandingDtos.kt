package com.jana.branding

import java.time.Instant
import java.util.UUID

// ── Request ───────────────────────────────────────────────────────────────────

data class BrandingUpdateRequest(
    val displayName: String? = null,
    val tagline: String? = null,
    val logoUrl: String? = null,
    val bannerUrl: String? = null,
    val primaryColor: String? = null,
    val secondaryColor: String? = null,
    val aboutHtml: String? = null,
    val socialLinks: Map<String, Any>? = null
)

// ── Response ──────────────────────────────────────────────────────────────────

data class BrandingDto(
    val id: UUID,
    val teacherId: UUID,
    val teacherCode: String,
    val displayName: String?,
    val tagline: String?,
    val logoUrl: String?,
    val bannerUrl: String?,
    val primaryColor: String?,
    val secondaryColor: String?,
    val aboutHtml: String?,
    val socialLinks: Map<String, Any>?,
    val createdAt: Instant?,
    val updatedAt: Instant?
)

// ── Extension ─────────────────────────────────────────────────────────────────

fun TeacherBranding.toDto() = BrandingDto(
    id             = id!!,
    teacherId      = teacherId!!,
    teacherCode    = teacher.teacherCode,
    displayName    = displayName,
    tagline        = tagline,
    logoUrl        = logoUrl,
    bannerUrl      = bannerUrl,
    primaryColor   = primaryColor,
    secondaryColor = secondaryColor,
    aboutHtml      = aboutHtml,
    socialLinks    = socialLinks,
    createdAt      = createdAt,
    updatedAt      = updatedAt
)
