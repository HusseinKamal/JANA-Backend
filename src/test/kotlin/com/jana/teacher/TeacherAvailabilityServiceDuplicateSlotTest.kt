package com.jana.teacher

import com.jana.auth.User
import com.jana.auth.UserRole
import com.jana.common.ConflictException
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalTime
import java.util.Optional
import java.util.UUID

class TeacherAvailabilityServiceDuplicateSlotTest {

    private lateinit var teacherRepository: TeacherRepository
    private lateinit var availabilityRepository: TeacherAvailabilityRepository
    private lateinit var exceptionRepository: TeacherAvailabilityExceptionRepository
    private lateinit var availabilityService: TeacherAvailabilityService

    @BeforeEach
    fun setUp() {
        teacherRepository      = mockk()
        availabilityRepository = mockk()
        exceptionRepository    = mockk()
        availabilityService    = TeacherAvailabilityService(
            teacherRepository, availabilityRepository, exceptionRepository
        )
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private fun makeUser(userId: UUID = UUID.randomUUID()): User =
        User(email = "teacher@test.com", role = UserRole.TEACHER).apply { id = userId }

    private fun makeProfile(user: User, profileId: UUID = UUID.randomUUID()): TeacherProfile =
        TeacherProfile(user = user, teacherCode = "ABCD").apply { id = profileId }

    // ─── Test 1: Changing start time to a conflicting slot throws ConflictException ──

    @Test
    fun updateAvailability_changingStartTime_duplicateSlot_throwsConflict() {
        val userId    = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val slotId    = UUID.randomUUID()

        val user    = makeUser(userId)
        val profile = makeProfile(user, profileId)

        // Existing slot: Monday 09:00 – 11:00
        val av = TeacherAvailability(
            teacher     = profile,
            dayOfWeek   = 1,
            startTime   = LocalTime.of(9, 0),
            endTime     = LocalTime.of(11, 0),
            timezone    = "UTC",
            isAvailable = true
        ).apply { id = slotId }

        // Request: change start time to 10:00 (same day)
        val req = UpdateAvailabilityRequest(startTime = "10:00")

        every { availabilityRepository.findById(slotId) } returns Optional.of(av)
        // Another slot already exists at Monday 10:00
        every {
            availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(
                profileId, 1, LocalTime.of(10, 0)
            )
        } returns true

        assertThrows<ConflictException> {
            availabilityService.updateAvailability(userId, slotId, req)
        }
    }

    // ─── Test 2: Changing start time to a free slot succeeds ──────────────────

    @Test
    fun updateAvailability_changingStartTime_noConflict_succeeds() {
        val userId    = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val slotId    = UUID.randomUUID()

        val user    = makeUser(userId)
        val profile = makeProfile(user, profileId)

        // Existing slot: Monday 09:00 – 11:00
        val av = TeacherAvailability(
            teacher     = profile,
            dayOfWeek   = 1,
            startTime   = LocalTime.of(9, 0),
            endTime     = LocalTime.of(11, 0),
            timezone    = "UTC",
            isAvailable = true
        ).apply { id = slotId }

        // Request: change start time to 10:00 (same day)
        val req = UpdateAvailabilityRequest(startTime = "10:00")

        every { availabilityRepository.findById(slotId) } returns Optional.of(av)
        // No conflict at Monday 10:00
        every {
            availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(
                profileId, 1, LocalTime.of(10, 0)
            )
        } returns false
        every { availabilityRepository.save(any()) } returns av

        val result = availabilityService.updateAvailability(userId, slotId, req)

        assertNotNull(result)
    }
}
