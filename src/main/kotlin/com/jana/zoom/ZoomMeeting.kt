package com.jana.zoom

import com.jana.common.BaseEntity
import com.jana.lesson.Lesson
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table

enum class ZoomMeetingStatus { WAITING, STARTED, ENDED, CANCELLED }

@Entity
@Table(name = "zoom_meetings")
class ZoomMeeting(

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lesson_id", nullable = false, unique = true)
    var lesson: Lesson,

    @Column(name = "zoom_meeting_id", nullable = false, unique = true)
    var zoomMeetingId: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "meeting_status", nullable = false)
    var meetingStatus: ZoomMeetingStatus = ZoomMeetingStatus.WAITING,

    @Column(name = "start_url_encrypted", nullable = false, columnDefinition = "TEXT")
    var startUrlEncrypted: String,

    @Column(name = "join_url", nullable = false, columnDefinition = "TEXT")
    var joinUrl: String

) : BaseEntity()
