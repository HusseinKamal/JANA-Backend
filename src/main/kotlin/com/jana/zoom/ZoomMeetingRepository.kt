package com.jana.zoom

import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional
import java.util.UUID

interface ZoomMeetingRepository : JpaRepository<ZoomMeeting, UUID> {

    fun findByLessonId(lessonId: UUID): Optional<ZoomMeeting>

    fun findByZoomMeetingId(zoomMeetingId: String): Optional<ZoomMeeting>
}
