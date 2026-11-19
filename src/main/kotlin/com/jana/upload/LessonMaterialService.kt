package com.jana.upload

import com.jana.auth.UserRepository
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

@Service
class LessonMaterialService(
    private val lessonMaterialRepository: LessonMaterialRepository,
    private val lessonRepository: LessonRepository,
    private val bookingRepository: BookingRepository,
    private val userRepository: UserRepository,
    private val uploadService: UploadService
) {

    /**
     * Uploads a file as a lesson material. Only the lesson's teacher may call this.
     */
    @Transactional
    fun uploadMaterial(
        teacherUserId: UUID,
        lessonId: UUID,
        file: MultipartFile,
        description: String?
    ): LessonMaterialResponse {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        if (lesson.teacher.userId != teacherUserId) {
            throw ForbiddenException("Only the lesson's teacher can upload materials")
        }

        if (lesson.status == LessonStatus.CANCELLED) {
            throw BadRequestException("Cannot upload materials to a cancelled lesson")
        }

        if (description != null && description.length > 500) {
            throw BadRequestException("Description must not exceed 500 characters")
        }

        if (lessonMaterialRepository.countByLessonId(lessonId) >= 20) {
            throw BadRequestException("Maximum 20 materials per lesson")
        }

        val uploadResult = uploadService.upload(file, "materials")

        val uploader = userRepository.findById(teacherUserId)
            .orElseThrow { NotFoundException("User not found") }

        val material = lessonMaterialRepository.save(
            LessonMaterial(
                lesson      = lesson,
                uploadedBy  = uploader,
                fileName    = uploadResult.originalName,
                fileUrl     = uploadResult.fileUrl,
                fileType    = uploadResult.contentType,
                fileSize    = uploadResult.sizeBytes,
                description = description
            )
        )

        return material.toResponse()
    }

    /**
     * Returns materials for a lesson.
     * Accessible by the lesson's teacher, or any student with a non-cancelled booking.
     */
    @Transactional(readOnly = true)
    fun getMaterials(lessonId: UUID, requestingUserId: UUID): List<LessonMaterialResponse> {
        val lesson = lessonRepository.findById(lessonId)
            .orElseThrow { NotFoundException("Lesson not found") }

        val isTeacher = lesson.teacher.userId == requestingUserId
        val hasBooking = !isTeacher && bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
            lessonId, requestingUserId, BookingStatus.CANCELLED
        )

        if (!isTeacher && !hasBooking) {
            throw ForbiddenException("You must book this lesson to access its materials")
        }

        return lessonMaterialRepository.findAllByLessonIdOrderByCreatedAtDesc(lessonId)
            .map { it.toResponse() }
    }

    /**
     * Deletes a material. Only the lesson's teacher may call this.
     * File deletion is best-effort: entity is always removed even if the file is gone.
     */
    @Transactional
    fun deleteMaterial(teacherUserId: UUID, materialId: UUID) {
        val material = lessonMaterialRepository.findById(materialId)
            .orElseThrow { NotFoundException("Material not found") }

        if (material.lesson.teacher.userId != teacherUserId) {
            throw ForbiddenException("Only the lesson's teacher can delete materials")
        }

        uploadService.delete(material.fileUrl)
        lessonMaterialRepository.delete(material)
    }

    /**
     * Admin: deletes any material regardless of ownership.
     */
    @Transactional
    fun adminDeleteMaterial(materialId: UUID) {
        val material = lessonMaterialRepository.findById(materialId)
            .orElseThrow { NotFoundException("Material not found") }

        uploadService.delete(material.fileUrl)
        lessonMaterialRepository.delete(material)
    }

    /**
     * Returns a list of human-readable lines describing each material for the AI context.
     * No auth check — the AI module has already verified lesson access before calling this.
     */
    fun getMaterialsForAiContext(lessonId: UUID): List<String> =
        lessonMaterialRepository.findAllByLessonIdOrderByCreatedAtDesc(lessonId)
            .map { "- ${it.fileName}${it.description?.let { d -> ": $d" } ?: ""}" }
}
