package com.jana.storage

import com.jana.config.S3Properties
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest
import software.amazon.awssdk.services.s3.model.GetObjectRequest
import software.amazon.awssdk.services.s3.model.PutObjectRequest
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest
import java.net.URI
import java.time.Duration

/**
 * AWS S3 (or S3-compatible, e.g. MinIO) implementation of [StorageService].
 * Active only when the "s3" Spring profile is set via SPRING_PROFILES_ACTIVE=s3.
 *
 * Config keys (all in application.yml under jana.storage.s3.*):
 *   jana.storage.s3.bucket       — required
 *   jana.storage.s3.region       — required (e.g. us-east-1)
 *   jana.storage.s3.endpoint     — optional, for MinIO or other S3-compatible providers
 *   jana.storage.s3.access-key   — required
 *   jana.storage.s3.secret-key   — required
 *
 * Keys are stored directly as S3 object keys.
 * generatePresignedUrl produces a time-limited pre-signed GET URL.
 */
@Service
@Profile("s3")
class S3StorageService(
    private val s3Properties: S3Properties
) : StorageService {

    private val log = LoggerFactory.getLogger(S3StorageService::class.java)

    private val s3Client: S3Client by lazy { buildClient() }
    private val presigner: S3Presigner by lazy { buildPresigner() }

    override fun store(key: String, bytes: ByteArray, contentType: String): String {
        val request = PutObjectRequest.builder()
            .bucket(s3Properties.bucket)
            .key(key)
            .contentType(contentType)
            .contentLength(bytes.size.toLong())
            .build()
        s3Client.putObject(request, RequestBody.fromBytes(bytes))
        log.info("S3 stored: s3://${s3Properties.bucket}/$key")
        return buildPublicUrl(key)
    }

    override fun retrieve(key: String): ByteArray {
        val request = GetObjectRequest.builder()
            .bucket(s3Properties.bucket)
            .key(key)
            .build()
        return s3Client.getObjectAsBytes(request).asByteArray()
    }

    override fun delete(key: String) {
        val request = DeleteObjectRequest.builder()
            .bucket(s3Properties.bucket)
            .key(key)
            .build()
        s3Client.deleteObject(request)
        log.info("S3 deleted: s3://${s3Properties.bucket}/$key")
    }

    override fun generatePresignedUrl(key: String, expirySeconds: Long): String {
        val getRequest = GetObjectRequest.builder()
            .bucket(s3Properties.bucket)
            .key(key)
            .build()
        val presignRequest = GetObjectPresignRequest.builder()
            .signatureDuration(Duration.ofSeconds(expirySeconds))
            .getObjectRequest(getRequest)
            .build()
        return presigner.presignGetObject(presignRequest).url().toString()
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun buildClient(): S3Client {
        val credentials = StaticCredentialsProvider.create(
            AwsBasicCredentials.create(s3Properties.accessKey, s3Properties.secretKey)
        )
        val builder = S3Client.builder()
            .region(Region.of(s3Properties.region))
            .credentialsProvider(credentials)
        if (s3Properties.endpoint.isNotBlank()) {
            builder.endpointOverride(URI.create(s3Properties.endpoint))
                   .forcePathStyle(true)
        }
        return builder.build()
    }

    private fun buildPresigner(): S3Presigner {
        val credentials = StaticCredentialsProvider.create(
            AwsBasicCredentials.create(s3Properties.accessKey, s3Properties.secretKey)
        )
        val builder = S3Presigner.builder()
            .region(Region.of(s3Properties.region))
            .credentialsProvider(credentials)
        if (s3Properties.endpoint.isNotBlank()) {
            builder.endpointOverride(URI.create(s3Properties.endpoint))
        }
        return builder.build()
    }

    private fun buildPublicUrl(key: String): String {
        val endpoint = s3Properties.endpoint.trimEnd('/')
        return if (endpoint.isNotBlank()) {
            "$endpoint/${s3Properties.bucket}/$key"
        } else {
            "https://${s3Properties.bucket}.s3.${s3Properties.region}.amazonaws.com/$key"
        }
    }
}
