package com.jana.config

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.io.File
import java.io.FileInputStream

@Configuration
@EnableConfigurationProperties(FcmProperties::class)
class FcmConfig(private val fcmProperties: FcmProperties) {

    private val log = LoggerFactory.getLogger(FcmConfig::class.java)

    /**
     * Initialises the Firebase Admin SDK for FCM push notifications.
     *
     * Credential resolution order:
     *  1. jana.fcm.credentials-path  (explicit path to service account JSON)
     *  2. GOOGLE_APPLICATION_CREDENTIALS  (standard Google env-var)
     *  3. Neither set → Firebase is NOT initialised. App still starts cleanly:
     *     - Push notifications silently no-op
     *
     * How to get the service account file:
     *   Firebase Console → Project Settings → Service Accounts → Generate New Private Key
     */
    @Bean
    fun firebaseApp(): FirebaseApp? {
        // Already initialised (e.g. by a test or another context)
        if (FirebaseApp.getApps().isNotEmpty()) {
            return FirebaseApp.getInstance()
        }

        val credPath = fcmProperties.credentialsPath.trim()
        val envPath  = System.getenv("GOOGLE_APPLICATION_CREDENTIALS")?.trim()

        val credentials: GoogleCredentials? = when {
            credPath.isNotBlank() -> {
                // Support both absolute paths and classpath-relative paths
                val file = if (credPath.startsWith("/") || credPath.contains(":")) {
                    File(credPath)
                } else {
                    // Relative path — resolve against working directory (project root)
                    File(System.getProperty("user.dir"), credPath)
                }

                if (!file.exists()) {
                    log.warn("⚠️  FCM: credentials file not found at: ${file.absolutePath} — running without push notifications")
                    null
                } else {
                    log.info("✅  FCM: initialising Firebase from: ${file.absolutePath}")
                    FileInputStream(file).use { GoogleCredentials.fromStream(it) }
                }
            }
            !envPath.isNullOrBlank() -> {
                log.info("✅  FCM: initialising Firebase from GOOGLE_APPLICATION_CREDENTIALS")
                GoogleCredentials.getApplicationDefault()
            }
            else -> {
                log.warn(
                    "⚠️  FCM: not configured — push notifications are disabled. " +
                    "Set FCM_CREDENTIALS_PATH or GOOGLE_APPLICATION_CREDENTIALS to enable."
                )
                null
            }
        }

        if (credentials == null) return null

        val options = FirebaseOptions.builder()
            .setCredentials(credentials)
            .build()

        return FirebaseApp.initializeApp(options)
    }
}
