package com.jana.upload

import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID

// ── Request DTOs ──────────────────────────────────────────────────────────────

data class UploadMaterialRequest(
    @field:Size(max = 500)
    val description: String? = null
)

// ── Response DTOs ─────────────────────────────────────────────────────────────

data class LessonMaterialResponse(
    val id: UUID,
    val lessonId: UUID,
    val fileName: String,
    val fileUrl: String,
    val fileType: String,
    val fileSizeBytes: Long,
    val description: String?,
    val uploadedBy: UUID,
    val createdAt: Instant?
)

data class GeneralUploadResponse(
    val fileUrl: String,
    val fileName: String,
    val fileType: String,
    val fileSizeBytes: Long
)

// ── Mapping extension ─────────────────────────────────────────────────────────

fun LessonMaterial.toResponse() = LessonMaterialResponse(
    id           = id!!,
    lessonId     = lesson.id!!,
    fileName     = fileName,
    fileUrl      = fileUrl,
    fileType     = fileType,
    fileSizeBytes = fileSize,
    description  = description,
    uploadedBy   = uploadedBy.id!!,
    createdAt    = createdAt
)
