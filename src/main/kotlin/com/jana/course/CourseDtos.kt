package com.jana.course

import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

// ── Course requests ───────────────────────────────────────────────────────────

data class CreateCourseRequest(
    @field:NotBlank @field:Size(max = 255) val title: String,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    @field:DecimalMin("0.0") val price: BigDecimal = BigDecimal.ZERO,
    val currency: String = "EGP",
    val level: CourseLevel? = null
)

data class UpdateCourseRequest(
    @field:Size(max = 255) val title: String? = null,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    @field:DecimalMin("0.0") val price: BigDecimal? = null,
    val currency: String? = null,
    val level: CourseLevel? = null
)

// ── Unit requests ─────────────────────────────────────────────────────────────

data class CreateUnitRequest(
    @field:NotBlank @field:Size(max = 255) val title: String,
    val description: String? = null,
    val sortOrder: Int = 0
)

data class UpdateUnitRequest(
    @field:Size(max = 255) val title: String? = null,
    val description: String? = null,
    val sortOrder: Int? = null
)

// ── RecordedLesson requests ───────────────────────────────────────────────────

data class CreateRecordedLessonRequest(
    @field:NotBlank @field:Size(max = 255) val title: String,
    val description: String? = null,
    val sortOrder: Int = 0,
    val isFreePreview: Boolean = false
)

data class UpdateRecordedLessonRequest(
    @field:Size(max = 255) val title: String? = null,
    val description: String? = null,
    val sortOrder: Int? = null,
    val isFreePreview: Boolean? = null
)

// ── Responses ─────────────────────────────────────────────────────────────────

data class CourseSummaryDto(
    val id: UUID,
    val teacherId: UUID,
    val title: String,
    val thumbnailUrl: String?,
    val price: BigDecimal,
    val currency: String,
    val level: CourseLevel?,
    val isPublished: Boolean,
    val createdAt: Instant?
)

data class CourseDetailDto(
    val id: UUID,
    val teacherId: UUID,
    val title: String,
    val description: String?,
    val thumbnailUrl: String?,
    val price: BigDecimal,
    val currency: String,
    val level: CourseLevel?,
    val isPublished: Boolean,
    val units: List<UnitDto>,
    val createdAt: Instant?,
    val updatedAt: Instant?
)

data class UnitDto(
    val id: UUID,
    val courseId: UUID,
    val title: String,
    val description: String?,
    val sortOrder: Int,
    val lessons: List<RecordedLessonDto>?,
    val createdAt: Instant?
)

data class RecordedLessonDto(
    val id: UUID,
    val unitId: UUID,
    val title: String,
    val description: String?,
    val sortOrder: Int,
    val durationSeconds: Int?,
    val isFreePreview: Boolean,
    val hasVideo: Boolean,
    val createdAt: Instant?
)

data class VideoDto(
    val id: UUID,
    val recordedLessonId: UUID,
    val storageKey: String,
    val originalFilename: String?,
    val contentType: String?,
    val sizeBytes: Long?,
    val status: VideoStatus,
    val createdAt: Instant?
)

data class LessonFileDto(
    val id: UUID,
    val recordedLessonId: UUID,
    val storageKey: String,
    val originalFilename: String,
    val contentType: String?,
    val sizeBytes: Long?,
    val downloadUrl: String,
    val createdAt: Instant?
)

// ── Purchase DTOs ─────────────────────────────────────────────────────────────

data class PurchaseReceiptDto(
    val id: UUID,
    val courseId: UUID,
    val courseTitle: String,
    val amount: BigDecimal,
    val currency: String,
    val status: CoursePurchaseStatus,
    val purchasedAt: Instant?
)

// ── Extension helpers ─────────────────────────────────────────────────────────

fun Course.toSummaryDto() = CourseSummaryDto(
    id           = id!!,
    teacherId    = teacherId!!,
    title        = title,
    thumbnailUrl = thumbnailUrl,
    price        = price,
    currency     = currency,
    level        = level,
    isPublished  = isPublished,
    createdAt    = createdAt
)

fun CourseUnit.toDto(lessons: List<RecordedLessonDto>? = null) = UnitDto(
    id          = id!!,
    courseId    = courseId!!,
    title       = title,
    description = description,
    sortOrder   = sortOrder,
    lessons     = lessons,
    createdAt   = createdAt
)

fun RecordedLesson.toDto(hasVideo: Boolean = false) = RecordedLessonDto(
    id              = id!!,
    unitId          = unitId!!,
    title           = title,
    description     = description,
    sortOrder       = sortOrder,
    durationSeconds = durationSeconds,
    isFreePreview   = isFreePreview,
    hasVideo        = hasVideo,
    createdAt       = createdAt
)

fun Video.toDto() = VideoDto(
    id               = id!!,
    recordedLessonId = recordedLessonId!!,
    storageKey       = storageKey,
    originalFilename = originalFilename,
    contentType      = contentType,
    sizeBytes        = sizeBytes,
    status           = status,
    createdAt        = createdAt
)

fun LessonFile.toDto(downloadUrl: String) = LessonFileDto(
    id               = id!!,
    recordedLessonId = recordedLessonId!!,
    storageKey       = storageKey,
    originalFilename = originalFilename,
    contentType      = contentType,
    sizeBytes        = sizeBytes,
    downloadUrl      = downloadUrl,
    createdAt        = createdAt
)

fun CoursePurchase.toReceiptDto() = PurchaseReceiptDto(
    id          = id!!,
    courseId    = course.id!!,
    courseTitle = course.title,
    amount      = amount,
    currency    = currency,
    status      = status,
    purchasedAt = createdAt
)
