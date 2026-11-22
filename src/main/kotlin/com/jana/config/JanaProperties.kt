package com.jana.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "jana.fcm")
data class FcmProperties(
    val credentialsPath: String = ""
)

@ConfigurationProperties(prefix = "jana.mail")
data class MailProperties(
    val fromAddress: String = "noreply@jana.com",
    val fromName: String = "JANA",
    val otpTtlMinutes: Long = 10
)

@ConfigurationProperties(prefix = "jana.upload")
data class UploadProperties(
    /** Filesystem directory where uploaded files are stored. */
    val dir: String = "./uploads",
    /**
     * Public base URL used to build the file access URL returned to clients.
     * Local dev:   http://localhost:8080/files
     * Emulator:    http://10.0.2.2:8080/files
     * Production:  https://api.jana.com/files
     */
    val baseUrl: String = "http://localhost:8080/files"
)

@ConfigurationProperties(prefix = "jana.zoom")
data class ZoomProperties(
    val accountId: String = "",
    val clientId: String = "",
    val clientSecret: String = "",
    val sdkKey: String = "",
    val sdkSecret: String = "",
    val webhookSecretToken: String = ""
)

@ConfigurationProperties(prefix = "jana.gemini")
data class GeminiProperties(
    val apiKey: String = "",
    val model: String = "gemini-2.0-flash"
)

/**
 * CORS allowed origins.
 * Override in application-prod.yml to restrict to actual frontend domains.
 * Example:
 *   jana.cors.allowed-origins:
 *     - "https://app.jana.com"
 *     - "https://teacher.jana.com"
 */
@ConfigurationProperties(prefix = "jana.cors")
data class CorsProperties(
    val allowedOrigins: List<String> = listOf("*")
)

@ConfigurationProperties(prefix = "jana.payment")
data class PaymentProperties(
    val successUrl: String = "http://localhost:8080/api/v1/payments/mock-callback",
    val failureUrl: String  = "http://localhost:8080/api/v1/payments/failed"
)

@ConfigurationProperties(prefix = "jana.ai")
data class AiProperties(
    val freeDailyLimit: Int = 20,
    val subscribedDailyLimit: Int = 100,
    val maxMessageLength: Int = 4000,
    val maxContextMessages: Int = 20
)

/** S3-compatible object storage configuration. Active when profile=s3. */
@ConfigurationProperties(prefix = "jana.storage.s3")
data class S3Properties(
    val bucket: String = "",
    val region: String = "us-east-1",
    /** Optional endpoint override for MinIO or other S3-compatible providers. */
    val endpoint: String = "",
    val accessKey: String = "",
    val secretKey: String = ""
)
