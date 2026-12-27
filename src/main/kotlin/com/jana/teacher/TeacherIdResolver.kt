package com.jana.teacher

import com.jana.common.NotFoundException
import org.springframework.stereotype.Component
import java.util.UUID

/** Resolves a teacher identifier given as either a UUID or a short teacher code to the teacher UUID. */
@Component
class TeacherIdResolver(private val teacherRepository: TeacherRepository) {

    fun resolve(raw: String): UUID {
        val value = raw.trim()
        if (UUID_REGEX.matches(value)) return UUID.fromString(value)
        return teacherRepository.findByTeacherCode(TeacherCodeGenerator.normalizeCode(value))
            .map { it.id!! }
            .orElseThrow { NotFoundException("Teacher not found") }
    }

    private companion object {
        val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    }
}
