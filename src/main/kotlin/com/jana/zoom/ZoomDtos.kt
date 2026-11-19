package com.jana.zoom

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min

// ── Internal Zoom REST API DTOs (used only by ZoomClient, never exposed via REST) ─────

/** OAuth token response from Zoom. Fields map snake_case JSON via the SNAKE_CASE ObjectMapper in ZoomClient. */
data class ZoomTokenResponse(
    val accessToken: String,
    val tokenType: String = "",
    val expiresIn: Int
)

/** Settings block for a Zoom meeting create request. */
data class ZoomMeetingSettings(
    val hostVideo: Boolean = true,
    val participantVideo: Boolean = true,
    val waitingRoom: Boolean = true,
    val autoRecording: String = "none",
    val joinBeforeHost: Boolean = false
)

/** Request body sent to Zoom's create-meeting API. */
data class ZoomCreateMeetingRequest(
    val topic: String,
    val type: Int = 2,
    /** ISO-8601 start time formatted as "yyyy-MM-dd'T'HH:mm:ss'Z'" */
    val startTime: String,
    /** Duration in minutes */
    val duration: Int,
    val timezone: String = "UTC",
    val settings: ZoomMeetingSettings = ZoomMeetingSettings()
)

/** Response from Zoom's create-meeting API. */
data class ZoomMeetingApiResponse(
    val id: Long,
    val topic: String,
    val startUrl: String,
    val joinUrl: String,
    val startTime: String,
    val duration: Int
)

// ── API response DTOs returned to clients ─────────────────────────────────────────────

/** Credentials returned to the teacher (lesson owner) — includes the decrypted start URL. */
data class TeacherZoomCredentials(
    val meetingId: String,
    val meetingNumber: Long,
    /** Decrypted Zoom host-start URL — NEVER expose this to students. */
    val startUrl: String,
    val joinUrl: String,
    val sdkSignature: String,
    val sdkKey: String
)

/** Credentials returned to a student — join URL and attendee SDK signature only. No start URL. */
data class StudentZoomCredentials(
    val meetingId: String,
    val meetingNumber: Long,
    val joinUrl: String,
    val sdkSignature: String,
    val sdkKey: String
)

/** Request body for the on-demand SDK signature endpoint. */
data class SdkSignatureRequest(
    @field:Min(0) @field:Max(1)
    val role: Int = 0
)

/** Response from the SDK signature endpoint. */
data class SdkSignatureResponse(
    val signature: String,
    val sdkKey: String,
    /** Zoom meeting ID as a string (some SDK versions need it as a string). */
    val meetingNumber: String
)

/** Zoom meeting info embedded inside LessonResponse. */
data class LessonZoomInfo(
    val meetingId: String,
    val joinUrl: String,
    val status: ZoomMeetingStatus
)
