package com.jana.upload

import com.jana.common.BadRequestException
import com.jana.config.UploadProperties
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.springframework.mock.web.MockMultipartFile
import java.nio.file.Path
import java.util.UUID

class UploadServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private fun buildService(): UploadService {
        val props = UploadProperties(
            dir     = tempDir.toString(),
            baseUrl = "http://localhost:8080/files"
        )
        return UploadService(props)
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun pdfFile(sizeBytes: Int = 512) = MockMultipartFile(
        "file", "lecture-notes.pdf", "application/pdf", ByteArray(sizeBytes)
    )

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    fun upload_emptyFile_throwsBadRequest() {
        val service = buildService()
        val empty   = MockMultipartFile("file", "empty.pdf", "application/pdf", ByteArray(0))

        val ex = assertThrows<BadRequestException> {
            service.upload(empty)
        }
        assertTrue(ex.message.contains("empty", ignoreCase = true))
    }

    @Test
    fun upload_invalidFileType_throwsBadRequest() {
        val service     = buildService()
        val execFile    = MockMultipartFile(
            "file", "malware.exe", "application/octet-stream", ByteArray(512)
        )

        val ex = assertThrows<BadRequestException> {
            service.upload(execFile)
        }
        assertTrue(ex.message.contains("not allowed", ignoreCase = true))
    }

    @Test
    fun upload_exceedsMaxSize_throwsBadRequest() {
        val service      = buildService()
        val overSizeFile = MockMultipartFile(
            "file", "big.pdf", "application/pdf",
            ByteArray((UploadService.MAX_SIZE_BYTES + 1).toInt())
        )

        val ex = assertThrows<BadRequestException> {
            service.upload(overSizeFile)
        }
        assertTrue(ex.message.contains("10 MB", ignoreCase = true))
    }

    @Test
    fun upload_success_returnsUrlWithUuidFilename() {
        val service  = buildService()
        val file     = pdfFile()

        // No exception expected — call directly
        val result = service.upload(file, "materials")

        // URL must contain the base URL and subfolder
        assertTrue(result.fileUrl.startsWith("http://localhost:8080/files/materials/"))

        // The filename segment must be a valid UUID (original name must NOT appear in the URL)
        val segment = result.fileUrl.substringAfterLast('/')
        val nameWithoutExt = segment.substringBeforeLast('.')
        // throws IllegalArgumentException if not a valid UUID — that is the assertion
        UUID.fromString(nameWithoutExt)

        // Original name must be preserved in the response
        assertTrue(result.originalName == "lecture-notes.pdf")

        // File must actually be written to disk
        val written = tempDir.resolve("materials").resolve(segment)
        assertTrue(written.toFile().exists(), "Uploaded file should be on disk")
    }
}
