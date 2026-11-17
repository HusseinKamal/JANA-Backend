package com.jana.subject

import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.NotFoundException
import com.jana.teacher.TeacherRepository
import com.jana.teacher.TeacherSubjectRepository
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Optional
import java.util.UUID

class SubjectServiceTest {

    private lateinit var subjectRepository: SubjectRepository
    private lateinit var teacherSubjectRepository: TeacherSubjectRepository
    private lateinit var teacherRepository: TeacherRepository
    private lateinit var subjectService: SubjectService

    @BeforeEach
    fun setUp() {
        subjectRepository        = mockk()
        teacherSubjectRepository = mockk()
        teacherRepository        = mockk()
        subjectService = SubjectService(subjectRepository, teacherSubjectRepository, teacherRepository)
    }

    // ─── Test 1: getAllActive returns only active subjects ─────────────────────

    @Test
    fun getAllActive_returnsOnlyActiveSubjects() {
        val subject = Subject(name = "Math").apply { id = UUID.randomUUID() }

        every { subjectRepository.findAllByStatusOrderByName(SubjectStatus.ACTIVE) } returns listOf(subject)

        val result = subjectService.getAllActive()

        assertEquals(1, result.size)
        assertEquals(SubjectStatus.ACTIVE, result[0].status)
    }

    // ─── Test 2: create success ────────────────────────────────────────────────

    @Test
    fun create_success() {
        val req = CreateSubjectRequest(name = "Math")
        val saved = Subject(name = "Math").apply { id = UUID.randomUUID() }

        every { subjectRepository.existsByNameIgnoreCase("Math") } returns false
        every { subjectRepository.save(any()) } returns saved

        val result = subjectService.create(req)

        assertEquals("Math", result.name)
        assertEquals(SubjectStatus.ACTIVE, result.status)
    }

    // ─── Test 3: create duplicate name throws ConflictException ───────────────

    @Test
    fun create_duplicateName_throwsConflict() {
        val req = CreateSubjectRequest(name = "Math")

        every { subjectRepository.existsByNameIgnoreCase("Math") } returns true

        assertThrows<ConflictException> { subjectService.create(req) }
    }

    // ─── Test 4: delete with teachers assigned throws BadRequestException ──────

    @Test
    fun delete_withTeachersAssigned_throwsBadRequest() {
        val id      = UUID.randomUUID()
        val subject = Subject(name = "Math").apply { this.id = id }

        every { subjectRepository.findById(id) } returns Optional.of(subject)
        every { teacherSubjectRepository.countBySubjectId(id) } returns 2L

        assertThrows<BadRequestException> { subjectService.delete(id) }
    }

    // ─── Test 5: delete with no teachers succeeds ──────────────────────────────

    @Test
    fun delete_noTeachers_succeeds() {
        val id      = UUID.randomUUID()
        val subject = Subject(name = "Math").apply { this.id = id }

        every { subjectRepository.findById(id) } returns Optional.of(subject)
        every { teacherSubjectRepository.countBySubjectId(id) } returns 0L
        justRun { subjectRepository.delete(any()) }

        subjectService.delete(id)

        verify(exactly = 1) { subjectRepository.delete(any()) }
    }
}
