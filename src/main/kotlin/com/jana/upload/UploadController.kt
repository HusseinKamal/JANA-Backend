package com.jana.upload

import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/v1/upload")
@Tag(name = "Upload")
class UploadController(private val uploadService: UploadService) {

    /**
     * General-purpose file upload endpoint.
     * Stores the file under the given [folder] (sanitized to alphanumerics and hyphens).
     * Returns the public URL and metadata.
     */
    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun upload(
        auth: Authentication,
        @RequestPart("file") file: MultipartFile,
        @RequestParam(defaultValue = "general") folder: String
    ): GeneralUploadResponse {
        val safeFolder = folder.replace(Regex("[^a-zA-Z0-9-]"), "").take(30).ifBlank { "general" }
        val result = uploadService.upload(file, safeFolder)
        return GeneralUploadResponse(
            fileUrl      = result.fileUrl,
            fileName     = result.originalName,
            fileType     = result.contentType,
            fileSizeBytes = result.sizeBytes
        )
    }
}
