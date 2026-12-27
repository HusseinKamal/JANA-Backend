package com.jana.teacher

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Random

class TeacherCodeGeneratorTest {

    private val teacherRepository: TeacherRepository = mockk()

    @Test
    fun generate_returnsFourCharsFromAlphabet() {
        every { teacherRepository.existsByTeacherCode(any()) } returns false
        val generator = TeacherCodeGenerator(teacherRepository, Random(42))

        repeat(500) {
            val code = generator.generate()
            assertEquals(TeacherCodeGenerator.CODE_LENGTH, code.length)
            assertTrue(code.all { it in TeacherCodeGenerator.ALPHABET }, "unexpected char in $code")
        }
    }

    @Test
    fun generate_retriesOnCollision() {
        every { teacherRepository.existsByTeacherCode(any()) } returnsMany listOf(true, true, false)
        val generator = TeacherCodeGenerator(teacherRepository, Random(1))

        val code = generator.generate()

        assertEquals(4, code.length)
        verify(exactly = 3) { teacherRepository.existsByTeacherCode(any()) }
    }

    @Test
    fun generate_throwsWhenAllAttemptsCollide() {
        every { teacherRepository.existsByTeacherCode(any()) } returns true
        val generator = TeacherCodeGenerator(teacherRepository, Random(1))

        assertThrows<IllegalStateException> { generator.generate() }
    }
}