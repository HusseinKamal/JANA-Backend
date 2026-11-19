package com.jana.upload

import com.jana.common.BadRequestException
import com.jana.config.UploadProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.util.UUID

data class UploadResult(
    val originalName: String,
    val fileUrl: String,
    val contentType: String,
    val sizeBytes: Long
)

@Service
class UploadService(private val uploadProperties: UploadProperties) {

    private val log = LoggerFactory.getLogger(UploadService::class.java)

    companion object {
        val ALLOWED_TYPES: Set<String> = setOf(
            "image/jpeg",
            "image/png",
            "image/gif",
            "image/webp",
            "application/pdf",
            "text/plain",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        )
        const val MAX_SIZE_BYTES: Long = 10 * 1024 * 1024L
    }

    /**
     * Validates and stores [file] under [subfolder].
     * The stored filename is always a UUID to prevent path traversal via the filename.
     * Returns an [UploadResult] with the original name, public URL, content type, and size.
     */
    fun upload(file: MultipartFile, subfolder: String = "general"): UploadResult {
        if (file.isEmpty) throw BadRequestException("File is empty")

        val contentType = (file.contentType ?: "").lowercase().trim()
        if (contentType !in ALLOWED_TYPES) {
            throw BadRequestException(
                "File type '$contentType' is not allowed. " +
                "Allowed: images, PDF, Word, PowerPoint, text files."
            )
        }

        if (file.size > MAX_SIZE_BYTES) {
            throw BadRequestException("File size exceeds the 10 MB limit")
        }

        // Extract extension from the original filename; sanitize to alphanumeric only
        // so it can never carry path characters or shell-special chars.
        val rawExt = (file.originalFilename ?: "").substringAfterLast('.', "")
        val ext = rawExt.replace(Regex("[^a-zA-Z0-9]"), "").take(10).ifBlank { "bin" }

        val storedName = "${UUID.randomUUID()}.$ext"

        val uploadDir = resolveUploadDir()
        val targetDir = Paths.get(uploadDir.absolutePath, subfolder)
        Files.createDirectories(targetDir)

        file.transferTo(targetDir.resolve(storedName).toFile())

        val fileUrl = "${uploadProperties.baseUrl.trimEnd('/')}/$subfolder/$storedName"
        log.info("Saved upload → $fileUrl")

        return UploadResult(
            originalName = file.originalFilename ?: storedName,
            fileUrl      = fileUrl,
            contentType  = contentType,
            sizeBytes    = file.size
        )
    }

    /**
     * Deletes the file at [fileUrl] on a best-effort basis.
     * Guards against path traversal: the resolved path must stay inside the upload directory.
     * Logs a warning if the file is missing or deletion fails; never throws.
     */
    fun delete(fileUrl: String) {
        try {
            val baseUrl = uploadProperties.baseUrl.trimEnd('/')
            if (!fileUrl.startsWith(baseUrl)) {
                log.warn("delete: fileUrl '$fileUrl' does not start with configured baseUrl — skipping")
                return
            }

            val relativePath = fileUrl.removePrefix(baseUrl).trimStart('/')

            val uploadDir  = resolveUploadDir()
            val uploadRoot = uploadDir.toPath().normalize()
            val resolved   = Paths.get(uploadDir.absolutePath, relativePath).normalize()

            // Guard against path traversal: resolved path must be inside the upload directory.
            if (!resolved.startsWith(uploadRoot)) {
                log.warn("delete: path traversal attempt detected for '$fileUrl' — skipping")
                return
            }

            val file = resolved.toFile()
            if (!file.exists()) {
                log.warn("delete: file not found at '${file.absolutePath}' — skipping")
                return
            }

            file.delete()
            log.info("Deleted file → ${file.absolutePath}")
        } catch (e: Exception) {
            log.warn("delete: failed to delete file '$fileUrl': ${e.message}")
        }
    }

    private fun resolveUploadDir(): File =
        File(uploadProperties.dir).let {
            if (it.isAbsolute) it else File(System.getProperty("user.dir"), uploadProperties.dir)
        }
}
