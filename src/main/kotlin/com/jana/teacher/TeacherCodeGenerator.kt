package com.jana.teacher

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.security.SecureRandom
import java.util.Random

/** Generates unique short teacher codes such as `7K3Q`. */
@Component
class TeacherCodeGenerator(
    private val teacherRepository: TeacherRepository,
    private val random: Random
) {
    @Autowired
    constructor(teacherRepository: TeacherRepository) : this(teacherRepository, SecureRandom())

    fun generate(): String {
        repeat(MAX_ATTEMPTS) {
            val code = buildString(CODE_LENGTH) {
                repeat(CODE_LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
            }
            if (!teacherRepository.existsByTeacherCode(code)) return code
        }
        throw IllegalStateException("Could not generate a unique teacher code")
    }

    companion object {
        const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        const val CODE_LENGTH = 4
        private const val MAX_ATTEMPTS = 50

        fun normalizeCode(raw: String): String = raw.trim().uppercase()
    }
}
