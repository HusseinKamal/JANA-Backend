package com.jana.teacher

import com.jana.auth.User
import com.jana.auth.UserRole
import com.jana.common.NotFoundException
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Optional
import java.util.UUID

class TeacherIdResolverTest {

    private val teacherRepository: TeacherRepository = mockk()
    private val resolver = TeacherIdResolver(teacherRepository)

    private fun profile(id: UUID) =
        TeacherProfile(user = User(email = "t@test.com", role = UserRole.TEACHER), teacherCode = "7K3Q")
            .apply { this.id = id }

    @Test
    fun uuid_passesThroughWithoutRepositoryCall() {
        val id = UUID.randomUUID()

        assertEquals(id, resolver.resolve(id.toString()))

        verify(exactly = 0) { teacherRepository.findByTeacherCode(any()) }
    }

    @Test
    fun code_resolvesToTeacherId() {
        val id = UUID.randomUUID()
        every { teacherRepository.findByTeacherCode("7K3Q") } returns Optional.of(profile(id))

        assertEquals(id, resolver.resolve("7K3Q"))
    }

    @Test
    fun lowercaseAndPaddedCode_isNormalized() {
        val id = UUID.randomUUID()
        every { teacherRepository.findByTeacherCode("7K3Q") } returns Optional.of(profile(id))

        assertEquals(id, resolver.resolve(" 7k3q "))
    }

    @Test
    fun unknownCode_throwsNotFound() {
        every { teacherRepository.findByTeacherCode("ZZZZ") } returns Optional.empty()

        assertThrows<NotFoundException> { resolver.resolve("ZZZZ") }
    }

    @Test
    fun blank_throwsNotFound() {
        every { teacherRepository.findByTeacherCode("") } returns Optional.empty()

        assertThrows<NotFoundException> { resolver.resolve("  ") }
    }

    @Test
    fun malformedUuid_isTreatedAsCodeAndThrowsNotFound() {
        every { teacherRepository.findByTeacherCode("1-1-1-1-1") } returns Optional.empty()

        assertThrows<NotFoundException> { resolver.resolve("1-1-1-1-1") }
    }
}