package com.jana.zoom

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM encryption/decryption for the Zoom teacher start URL.
 *
 * Key derivation: SHA-256 of the raw key string → 32-byte AES key.
 * Ciphertext format: Base64(IV[12] || ciphertext).
 */
@Service
class ZoomEncryptionService(
    @Value("\${jana.encryption-key:}") private val rawKey: String
) {

    private val log = LoggerFactory.getLogger(ZoomEncryptionService::class.java)

    private val secretKey: SecretKeySpec by lazy {
        val effective = rawKey.ifBlank {
            log.warn("jana.encryption-key is not configured; using insecure default key. Set JANA_ENCRYPTION_KEY in production.")
            "default-dev-key-change-in-production"
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(effective.toByteArray(Charsets.UTF_8))
        SecretKeySpec(digest, "AES")
    }

    fun encrypt(value: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + ciphertext)
    }

    fun decrypt(encoded: String): String {
        val bytes = Base64.getDecoder().decode(encoded)
        val iv = bytes.copyOfRange(0, 12)
        val ciphertext = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}
