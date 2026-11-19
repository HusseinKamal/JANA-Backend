package com.jana.zoom

import com.jana.common.ServiceUnavailableException
import com.jana.lesson.Lesson
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * No-op implementation of [ZoomMeetingService] used when Zoom is not configured
 * (`jana.zoom.account-id` is blank). Read/credential operations return HTTP 503.
 * Write/event operations log a warning and return silently to avoid breaking
 * lesson creation and webhook delivery.
 */
class ZoomNoOpMeetingService : ZoomMeetingService {

    private val log = LoggerFactory.getLogger(ZoomNoOpMeetingService::class.java)

    override fun createMeetingForLesson(lesson: Lesson): ZoomMeeting {
        log.warn("Zoom not configured, skipping meeting creation for lesson ${lesson.id}")
        throw ServiceUnavailableException("Zoom integration is not configured")
    }

    override fun deleteMeetingForLesson(lessonId: UUID) {
        log.warn("Zoom not configured, skipping meeting deletion for lesson $lessonId")
    }

    override fun getTeacherCredentials(lessonId: UUID, teacherUserId: UUID): TeacherZoomCredentials {
        throw ServiceUnavailableException("Zoom integration is not configured")
    }

    override fun getStudentCredentials(lessonId: UUID, studentUserId: UUID): StudentZoomCredentials {
        throw ServiceUnavailableException("Zoom integration is not configured")
    }

    override fun generateSdkSignature(lessonId: UUID, requestingUserId: UUID, role: Int): SdkSignatureResponse {
        throw ServiceUnavailableException("Zoom integration is not configured")
    }

    override fun handleWebhook(eventType: String, payload: Map<String, Any>) {
        log.warn("Zoom not configured, ignoring webhook event '$eventType'")
    }
}
