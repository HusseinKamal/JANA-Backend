package com.jana.upload

import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.util.UUID

private fun Authentication.userId(): UUID = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/lessons/{lessonId}/materials")
@Tag(name = "Lesson Materials")
class LessonMaterialController(private val lessonMaterialService: LessonMaterialService) {

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    fun upload(
        auth: Authentication,
        @PathVariable lessonId: UUID,
        @RequestPart("file") file: MultipartFile,
        @RequestPart("description", required = false) description: String?
    ): LessonMaterialResponse =
        lessonMaterialService.uploadMaterial(auth.userId(), lessonId, file, description)

    @GetMapping
    fun list(
        auth: Authentication,
        @PathVariable lessonId: UUID
    ): List<LessonMaterialResponse> =
        lessonMaterialService.getMaterials(lessonId, auth.userId())

    @DeleteMapping("/{materialId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(
        auth: Authentication,
        @PathVariable lessonId: UUID,
        @PathVariable materialId: UUID
    ) = lessonMaterialService.deleteMaterial(auth.userId(), materialId)
}
