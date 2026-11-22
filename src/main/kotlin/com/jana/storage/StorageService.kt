package com.jana.storage

/**
 * Abstraction over object storage (local filesystem or S3-compatible).
 * Key is a path/filename string used to store and retrieve objects.
 */
interface StorageService {
    /**
     * Stores [bytes] under [key] with the given [contentType].
     * Returns the public URL to access the stored object.
     */
    fun store(key: String, bytes: ByteArray, contentType: String): String

    /** Retrieves the bytes for the object identified by [key]. */
    fun retrieve(key: String): ByteArray

    /** Deletes the object identified by [key]. Best-effort — does not throw if not found. */
    fun delete(key: String)

    /**
     * Generates a pre-signed URL valid for [expirySeconds] seconds.
     * For local storage, this returns the same public URL with no actual signing.
     */
    fun generatePresignedUrl(key: String, expirySeconds: Long): String
}
