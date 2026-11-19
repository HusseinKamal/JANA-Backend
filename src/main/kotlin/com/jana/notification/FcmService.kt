package com.jana.notification

import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.Notification as FcmNotification
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * Wraps Firebase Cloud Messaging. Silently no-ops when Firebase is not
 * initialised (no credentials configured), so the app always starts cleanly.
 */
@Service
class FcmService {

    private val log = LoggerFactory.getLogger(FcmService::class.java)

    /** Returns true if Firebase SDK has been initialised. */
    private val available: Boolean
        get() = FirebaseApp.getApps().isNotEmpty()

    /**
     * Send a push notification to a single FCM device token.
     * Failures are logged but never thrown — a push failure must never
     * break a business transaction.
     */
    fun send(
        deviceToken: String,
        title: String,
        body: String?,
        data: Map<String, String> = emptyMap()
    ) {
        if (!available) return

        try {
            val msg = Message.builder()
                .setToken(deviceToken)
                .setNotification(
                    FcmNotification.builder()
                        .setTitle(title)
                        .setBody(body)
                        .build()
                )
                .putAllData(data)
                .build()

            val response = FirebaseMessaging.getInstance().send(msg)
            log.debug("FCM sent to $deviceToken → messageId: $response")
        } catch (ex: Exception) {
            log.warn("FCM send failed for token $deviceToken: ${ex.message}")
        }
    }

    /**
     * Fan-out to multiple device tokens.
     */
    fun sendToTokens(
        tokens: List<String>,
        title: String,
        body: String?,
        data: Map<String, String> = emptyMap()
    ) {
        if (!available || tokens.isEmpty()) return
        tokens.forEach { send(it, title, body, data) }
    }
}
