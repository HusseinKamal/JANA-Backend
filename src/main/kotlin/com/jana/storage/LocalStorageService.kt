package com.jana.storage

import com.jana.config.UploadProperties
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Primary
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Local filesystem implementation of [StorageService].
 * Active when the "s3" Spring profile is NOT active (default).
 * Keys become filenames under [UploadProperties.dir].
 */
@Service
@Primary
@Profile("!s3")
class LocalStorageService(
    private val uploadProperties: UploadProperties
) : StorageService {

    private val log = LoggerFactory.getLogger(LocalStorageService::class.java)

    override fun store(key: String, bytes: ByteArray, contentType: String): String {
        val targetPath = resolveKey(key)
        Files.createDirectories(targetPath.parent)
        Files.write(targetPath, bytes)
        log.info("LocalStorage stored: $key")
        return buildUrl(key)
    }

    override fun retrieve(key: String): ByteArray {
        val path = resolveKey(key)
        require(path.toFile().exists()) { "Object not found: $key" }
        return Files.readAllBytes(path)
    }

    override fun delete(key: String) {
        val file = resolveKey(key).toFile()
        if (file.exists()) {
            file.delete()
            log.info("LocalStorage deleted: $key")
        }
    }

    override fun generatePresignedUrl(key: String, expirySeconds: Long): String =
        buildUrl(key)

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun resolveKey(key: String): java.nio.file.Path {
        val uploadDir = resolveUploadDir()
        val resolved = Paths.get(uploadDir.absolutePath, key).normalize()
        // Guard against path traversal
        require(resolved.startsWith(uploadDir.toPath().normalize())) {
            "Path traversal detected for key: $key"
        }
        return resolved
    }

    private fun buildUrl(key: String): String =
        "${uploadProperties.baseUrl.trimEnd('/')}/$key"

    private fun resolveUploadDir(): File =
        File(uploadProperties.dir).let {
            if (it.isAbsolute) it else File(System.getProperty("user.dir"), uploadProperties.dir)
        }
}
