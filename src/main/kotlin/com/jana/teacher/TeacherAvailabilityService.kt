package com.jana.teacher

import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID

@Service
class TeacherAvailabilityService(
    private val teacherRepository: TeacherRepository,
    private val availabilityRepository: TeacherAvailabilityRepository,
    private val exceptionRepository: TeacherAvailabilityExceptionRepository
) {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    private fun resolveProfile(userId: UUID): TeacherProfile =
        teacherRepository.findByUserId(userId)
            .orElseThrow { NotFoundException("Teacher profile not found") }

    private fun parseTime(value: String): LocalTime =
        try {
            LocalTime.parse(value, timeFormatter)
        } catch (ex: DateTimeParseException) {
            throw BadRequestException("Invalid time format: $value. Expected HH:mm")
        }

    // ── Availability CRUD ──────────────────────────────────────────────────────

    fun getAvailability(teacherProfileId: UUID): List<AvailabilityResponse> =
        availabilityRepository.findAllByTeacherId(teacherProfileId).map { it.toResponse() }

    @Transactional
    fun addAvailability(userId: UUID, req: CreateAvailabilityRequest): AvailabilityResponse {
        val profile = resolveProfile(userId)
        val start   = parseTime(req.startTime)
        val end     = parseTime(req.endTime)

        if (!end.isAfter(start))
            throw BadRequestException("End time must be after start time")

        if (availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(
                profile.id!!, req.dayOfWeek, start
            )
        ) throw ConflictException("Availability slot already exists for this day and time")

        val av = availabilityRepository.save(
            TeacherAvailability(
                teacher     = profile,
                dayOfWeek   = req.dayOfWeek,
                startTime   = start,
                endTime     = end,
                timezone    = req.timezone,
                isAvailable = req.isAvailable
            )
        )
        return av.toResponse()
    }

    @Transactional
    fun updateAvailability(
        userId: UUID,
        availabilityId: UUID,
        req: UpdateAvailabilityRequest
    ): AvailabilityResponse {
        val av = availabilityRepository.findById(availabilityId)
            .orElseThrow { NotFoundException("Availability slot not found") }

        if (av.teacher.user.id != userId)
            throw ForbiddenException()

        // Duplicate-slot guard: check only when day or start time is actually changing.
        val newDay       = req.dayOfWeek ?: av.dayOfWeek
        val newStartTime = req.startTime?.let { parseTime(it) } ?: av.startTime
        if ((req.dayOfWeek != null || req.startTime != null) &&
            (newDay != av.dayOfWeek || newStartTime != av.startTime)
        ) {
            if (availabilityRepository.existsByTeacherIdAndDayOfWeekAndStartTime(
                    av.teacher.id!!, newDay, newStartTime
                )
            ) {
                throw ConflictException("An availability slot already exists for day $newDay at $newStartTime")
            }
        }

        req.dayOfWeek?.let  { av.dayOfWeek   = it }
        req.startTime?.let  { av.startTime   = parseTime(it) }
        req.endTime?.let    { av.endTime     = parseTime(it) }
        req.timezone?.let   { av.timezone    = it }
        req.isAvailable?.let { av.isAvailable = it }

        if (!av.endTime.isAfter(av.startTime))
            throw BadRequestException("End time must be after start time")

        availabilityRepository.save(av)
        return av.toResponse()
    }

    @Transactional
    fun deleteAvailability(userId: UUID, availabilityId: UUID) {
        val av = availabilityRepository.findById(availabilityId)
            .orElseThrow { NotFoundException("Availability slot not found") }

        if (av.teacher.user.id != userId)
            throw ForbiddenException()

        availabilityRepository.delete(av)
    }

    // ── Exceptions CRUD ────────────────────────────────────────────────────────

    fun getExceptions(teacherProfileId: UUID): List<AvailabilityExceptionResponse> =
        exceptionRepository.findAllByTeacherIdOrderByExceptionDate(teacherProfileId)
            .map { it.toResponse() }

    @Transactional
    fun addException(
        userId: UUID,
        req: CreateAvailabilityExceptionRequest
    ): AvailabilityExceptionResponse {
        val profile = resolveProfile(userId)

        if (exceptionRepository.existsByTeacherIdAndExceptionDate(
                profile.id!!, req.exceptionDate
            )
        ) throw ConflictException("Exception already exists for this date")

        val ex = exceptionRepository.save(
            TeacherAvailabilityException(
                teacher       = profile,
                exceptionDate = req.exceptionDate,
                reason        = req.reason
            )
        )
        return ex.toResponse()
    }

    @Transactional
    fun deleteException(userId: UUID, exceptionId: UUID) {
        val ex = exceptionRepository.findById(exceptionId)
            .orElseThrow { NotFoundException("Availability exception not found") }

        if (ex.teacher.user.id != userId)
            throw ForbiddenException()

        exceptionRepository.delete(ex)
    }
}
