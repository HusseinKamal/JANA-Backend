package com.jana.teacher

import com.jana.auth.User
import com.jana.auth.UserRole
import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalTime
import java.util.Optional
import java.util.UUID

class TeacherAvailabilityServiceTest {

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

    // ─── Test 1: addAvailability success ──────────────────────────────────────

    @Test
    fun addAvailability_success() {
        val userId    = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val profile   = makeProfile(makeUser(userId), profileId)

        val req = CreateAvailabilityRequest(
            dayOfWeek   = 1,
            startTime   = "09:00",
            endTime     = "10:00",
            timezone    = "UTC",
            isAvailable = true
        )

        val savedSlot = TeacherAvailability(
            teacher     = profile,
            dayOfWeek   = 1,
            startTime   = LocalTime.of(9, 0),
            endTime     = LocalTime.of(10, 0),
            timezone    = "UTC",
            isAvailable = true
        ).apply { id = UUID.randomUUID() }

        every { teacherRepository.findByUserId(userId) } returns Optional.of(profile)
        every {
            availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(
                profileId, 1, LocalTime.of(9, 0)
            )
        } returns false
        every { availabilityRepository.save(any()) } returns savedSlot

        val result = availabilityService.addAvailability(userId, req)

        assertEquals(1, result.dayOfWeek)
        assertEquals(LocalTime.of(9, 0), result.startTime)
        assertEquals(LocalTime.of(10, 0), result.endTime)
    }

    // ─── Test 2: addAvailability duplicate slot throws ConflictException ───────

    @Test
    fun addAvailability_duplicateSlot_throwsConflict() {
        val userId    = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val profile   = makeProfile(makeUser(userId), profileId)

        val req = CreateAvailabilityRequest(
            dayOfWeek   = 1,
            startTime   = "09:00",
            endTime     = "10:00"
        )

        every { teacherRepository.findByUserId(userId) } returns Optional.of(profile)
        every {
            availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(
                profileId, 1, LocalTime.of(9, 0)
            )
        } returns true

        assertThrows<ConflictException> { availabilityService.addAvailability(userId, req) }
    }

    // ─── Test 3: addAvailability end before start throws BadRequestException ───

    @Test
    fun addAvailability_endTimeBeforeStartTime_throwsBadRequest() {
        val userId    = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val profile   = makeProfile(makeUser(userId), profileId)

        val req = CreateAvailabilityRequest(
            dayOfWeek   = 1,
            startTime   = "10:00",
            endTime     = "09:00"
        )

        every { teacherRepository.findByUserId(userId) } returns Optional.of(profile)

        val ex = assertThrows<BadRequestException> { availabilityService.addAvailability(userId, req) }
        assertEquals("End time must be after start time", ex.message)
    }

    // ─── Test 4: deleteAvailability wrong teacher throws ForbiddenException ────

    @Test
    fun deleteAvailability_wrongTeacher_throwsForbidden() {
        val ownerUserId  = UUID.randomUUID()
        val callerUserId = UUID.randomUUID()   // different user

        val ownerUser    = makeUser(ownerUserId)
        val ownerProfile = makeProfile(ownerUser)

        val slotId = UUID.randomUUID()
        val slot   = TeacherAvailability(
            teacher     = ownerProfile,
            dayOfWeek   = 1,
            startTime   = LocalTime.of(9, 0),
            endTime     = LocalTime.of(10, 0)
        ).apply { id = slotId }

        every { availabilityRepository.findById(slotId) } returns Optional.of(slot)

        assertThrows<ForbiddenException> {
            availabilityService.deleteAvailability(callerUserId, slotId)
        }
    }

    // ─── Test 5: addException duplicate date throws ConflictException ──────────

    @Test
    fun addException_duplicateDate_throwsConflict() {
        val userId    = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val profile   = makeProfile(makeUser(userId), profileId)

        val req = CreateAvailabilityExceptionRequest(
            exceptionDate = java.time.LocalDate.of(2025, 12, 25),
            reason        = "Christmas"
        )

        every { teacherRepository.findByUserId(userId) } returns Optional.of(profile)
        every {
            exceptionRepository.existsByTeacherIdAndExceptionDate(
                profileId, req.exceptionDate
            )
        } returns true

        assertThrows<ConflictException> { availabilityService.addException(userId, req) }
    }
}
