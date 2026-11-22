package com.jana.zoom

import com.jana.auth.UserRepository
import com.jana.booking.BookingRepository
import com.jana.config.ZoomProperties
import com.jana.lesson.LessonRepository
import com.jana.student.StudentRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Wires exactly one [ZoomMeetingService] bean:
 * - [ZoomMeetingServiceImpl] when `jana.zoom.account-id` is non-blank.
 * - [ZoomNoOpMeetingService] otherwise.
 *
 * We cannot use `@ConditionalOnProperty` here because the YAML sets
 * `account-id: ${ZOOM_ACCOUNT_ID:}`, which always produces an empty-string
 * property when the env var is unset — making `@ConditionalOnProperty` match
 * even when Zoom is not configured. Instead we inspect the value at bean-creation time.
 */
@Configuration
@EnableConfigurationProperties(ZoomProperties::class)
class ZoomConfig {

    private val log = LoggerFactory.getLogger(ZoomConfig::class.java)

    @Bean
    fun zoomMeetingService(
        zoomProperties: ZoomProperties,
        zoomMeetingRepository: ZoomMeetingRepository,
        lessonRepository: LessonRepository,
        zoomClient: ZoomClient,
        zoomEncryptionService: ZoomEncryptionService,
        bookingRepository: BookingRepository,
        attendanceRepository: LessonAttendanceRepository,
        userRepository: UserRepository,
        studentRepository: StudentRepository
    ): ZoomMeetingService {
        return if (zoomProperties.accountId.isNotBlank()) {
            log.info("Zoom integration ENABLED (account-id is configured)")
            ZoomMeetingServiceImpl(
                zoomClient            = zoomClient,
                zoomEncryptionService  = zoomEncryptionService,
                zoomMeetingRepository  = zoomMeetingRepository,
                lessonRepository      = lessonRepository,
                bookingRepository     = bookingRepository,
                attendanceRepository  = attendanceRepository,
                userRepository        = userRepository,
                studentRepository     = studentRepository,
                props                 = zoomProperties
            )
        } else {
            log.warn("Zoom integration DISABLED (jana.zoom.account-id is not set). Zoom features will return 503.")
            ZoomNoOpMeetingService()
        }
    }
}
