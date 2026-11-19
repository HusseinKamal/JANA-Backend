package com.jana.zoom

import com.jana.lesson.Lesson
import java.util.UUID

/**
 * Contract for Zoom meeting lifecycle management.
 *
 * Two implementations exist:
 * - [ZoomMeetingServiceImpl]: live Zoom integration, registered when `jana.zoom.account-id` is set.
 * - [ZoomNoOpMeetingService]: no-op fallback that returns 503, registered when Zoom is not configured.
 */
interface ZoomMeetingService {

    /** Creates a Zoom meeting for the given lesson and persists a [ZoomMeeting] record. */
    fun createMeetingForLesson(lesson: Lesson): ZoomMeeting

    /** Cancels the Zoom meeting for the given lesson (best-effort, never throws). */
    fun deleteMeetingForLesson(lessonId: UUID)

    /**
     * Returns the teacher's Zoom credentials including the decrypted start URL.
     * Only the owning teacher may call this.
     */
    fun getTeacherCredentials(lessonId: UUID, teacherUserId: UUID): TeacherZoomCredentials

    /**
     * Returns the student's Zoom join credentials (no start URL).
     * Student must have a CONFIRMED booking for the lesson.
     */
    fun getStudentCredentials(lessonId: UUID, studentUserId: UUID): StudentZoomCredentials

    /**
     * Generates an SDK JWT signature for the given lesson and role.
     * @param role 0 = attendee, 1 = host
     */
    fun generateSdkSignature(lessonId: UUID, requestingUserId: UUID, role: Int): SdkSignatureResponse

    /** Processes an inbound Zoom webhook event. Must be idempotent. */
    fun handleWebhook(eventType: String, payload: Map<String, Any>)
}
