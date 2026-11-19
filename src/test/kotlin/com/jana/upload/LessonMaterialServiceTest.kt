package com.jana.upload

import com.jana.auth.User
import com.jana.booking.BookingRepository
import com.jana.booking.BookingStatus
import com.jana.common.BadRequestException
import com.jana.common.ForbiddenException
import com.jana.common.NotFoundException
import com.jana.lesson.Lesson
import com.jana.lesson.LessonRepository
import com.jana.lesson.LessonStatus
import com.jana.teacher.TeacherProfile
import com.jana.auth.UserRepository
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.mock.web.MockMultipartFile
import java.time.Instant
import java.util.Optional
import java.util.UUID

class LessonMaterialServiceTest {

    // ── Mocks ─────────────────────────────────────────────────────────────────
    private lateinit var lessonMaterialRepository: LessonMaterialRepository
    private lateinit var lessonRepository: LessonRepository
    private lateinit var bookingRepository: BookingRepository
    private lateinit var userRepository: UserRepository
    private lateinit var uploadService: UploadService

    // ── SUT ───────────────────────────────────────────────────────────────────
    private lateinit var service: LessonMaterialService

    // ── Shared IDs ────────────────────────────────────────────────────────────
    private val teacherUserId    = UUID.randomUUID()
    private val otherUserId      = UUID.randomUUID()
    private val studentUserId    = UUID.randomUUID()
    private val lessonId         = UUID.randomUUID()
    private val materialId       = UUID.randomUUID()
    private val teacherProfileId = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        lessonMaterialRepository = mockk()
        lessonRepository         = mockk()
        bookingRepository        = mockk()
        userRepository           = mockk()
        uploadService            = mockk()

        service = LessonMaterialService(
            lessonMaterialRepository = lessonMaterialRepository,
            lessonRepository         = lessonRepository,
            bookingRepository        = bookingRepository,
            userRepository           = userRepository,
            uploadService            = uploadService
        )
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun buildTeacher(userId: UUID = teacherUserId): TeacherProfile =
        mockk<TeacherProfile>().also { t ->
            every { t.id }     returns teacherProfileId
            every { t.userId } returns userId
        }

    private fun buildLesson(
        id: UUID = lessonId,
        teacherUserId: UUID = this.teacherUserId,
        status: LessonStatus = LessonStatus.SCHEDULED
    ): Lesson = mockk<Lesson>().also { l ->
        every { l.id }      returns id
        every { l.title }   returns "Test Lesson"
        every { l.status }  returns status
        every { l.teacher } returns buildTeacher(teacherUserId)
    }

    private fun buildUser(id: UUID = teacherUserId): User =
        mockk<User>().also { u ->
            every { u.id } returns id
        }

    private fun buildMaterial(
        lesson: Lesson = buildLesson(),
        uploader: User = buildUser()
    ): LessonMaterial = mockk<LessonMaterial>().also { m ->
        every { m.id }          returns materialId
        every { m.lesson }      returns lesson
        every { m.uploadedBy }  returns uploader
        every { m.fileName }    returns "notes.pdf"
        every { m.fileUrl }     returns "http://localhost:8080/files/materials/abc.pdf"
        every { m.fileType }    returns "application/pdf"
        every { m.fileSize }    returns 1024L
        every { m.description } returns null
        every { m.createdAt }   returns Instant.now()
        every { m.updatedAt }   returns Instant.now()
    }

    private fun mockMultipartFile(
        name: String = "notes.pdf",
        contentType: String = "application/pdf",
        bytes: ByteArray = ByteArray(512)
    ) = MockMultipartFile("file", name, contentType, bytes)

    // ── uploadMaterial tests ──────────────────────────────────────────────────

    @Test
    fun uploadMaterial_success_savesAndReturnsResponse() {
        val lesson   = buildLesson()
        val uploader = buildUser()
        val file     = mockMultipartFile()
        val saved    = buildMaterial(lesson, uploader)
        val uploadResult = UploadResult(
            originalName = "notes.pdf",
            fileUrl      = "http://localhost:8080/files/materials/abc.pdf",
            contentType  = "application/pdf",
            sizeBytes    = 512L
        )

        every { lessonRepository.findById(lessonId) }              returns Optional.of(lesson)
        every { lessonMaterialRepository.countByLessonId(lessonId) } returns 0L
        every { uploadService.upload(file, "materials") }          returns uploadResult
        every { userRepository.findById(teacherUserId) }           returns Optional.of(uploader)
        every { lessonMaterialRepository.save(any()) }             returns saved

        val result = service.uploadMaterial(teacherUserId, lessonId, file, null)

        assert(result.id == materialId)
        verify(exactly = 1) { lessonMaterialRepository.save(any()) }
    }

    @Test
    fun uploadMaterial_notTeacherOwner_throwsForbidden() {
        val lesson = buildLesson(teacherUserId = teacherUserId)
        val file   = mockMultipartFile()

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        assertThrows<ForbiddenException> {
            service.uploadMaterial(otherUserId, lessonId, file, null)
        }
    }

    @Test
    fun uploadMaterial_cancelledLesson_throwsBadRequest() {
        val lesson = buildLesson(status = LessonStatus.CANCELLED)
        val file   = mockMultipartFile()

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)

        val ex = assertThrows<BadRequestException> {
            service.uploadMaterial(teacherUserId, lessonId, file, null)
        }
        assert(ex.message.contains("cancelled"))
    }

    @Test
    fun uploadMaterial_exceeds20Materials_throwsBadRequest() {
        val lesson = buildLesson()
        val file   = mockMultipartFile()

        every { lessonRepository.findById(lessonId) }               returns Optional.of(lesson)
        every { lessonMaterialRepository.countByLessonId(lessonId) } returns 20L

        val ex = assertThrows<BadRequestException> {
            service.uploadMaterial(teacherUserId, lessonId, file, null)
        }
        assert(ex.message.contains("20"))
    }

    // ── getMaterials tests ────────────────────────────────────────────────────

    @Test
    fun getMaterials_teacherCanAccess() {
        val lesson   = buildLesson()
        val material = buildMaterial(lesson)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every { lessonMaterialRepository.findAllByLessonIdOrderByCreatedAtDesc(lessonId) } returns listOf(material)

        val result = service.getMaterials(lessonId, teacherUserId)

        assert(result.size == 1)
    }

    @Test
    fun getMaterials_studentWithBookingCanAccess() {
        val lesson   = buildLesson()
        val material = buildMaterial(lesson)

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
            lessonId, studentUserId, BookingStatus.CANCELLED
        ) } returns true
        every { lessonMaterialRepository.findAllByLessonIdOrderByCreatedAtDesc(lessonId) } returns listOf(material)

        val result = service.getMaterials(lessonId, studentUserId)

        assert(result.size == 1)
    }

    @Test
    fun getMaterials_studentWithoutBooking_throwsForbidden() {
        val lesson = buildLesson()

        every { lessonRepository.findById(lessonId) } returns Optional.of(lesson)
        every { bookingRepository.existsByLessonIdAndStudentIdAndStatusNot(
            lessonId, studentUserId, BookingStatus.CANCELLED
        ) } returns false

        assertThrows<ForbiddenException> {
            service.getMaterials(lessonId, studentUserId)
        }
    }

    // ── deleteMaterial tests ──────────────────────────────────────────────────

    @Test
    fun deleteMaterial_wrongTeacher_throwsForbidden() {
        val lesson   = buildLesson(teacherUserId = teacherUserId)
        val material = buildMaterial(lesson)

        every { lessonMaterialRepository.findById(materialId) } returns Optional.of(material)

        assertThrows<ForbiddenException> {
            service.deleteMaterial(otherUserId, materialId)
        }
    }

    @Test
    fun deleteMaterial_success_deletesFileAndEntity() {
        val lesson   = buildLesson()
        val material = buildMaterial(lesson)

        every { lessonMaterialRepository.findById(materialId) }  returns Optional.of(material)
        every { uploadService.delete(any()) }                     just runs
        every { lessonMaterialRepository.delete(material) }      just runs

        service.deleteMaterial(teacherUserId, materialId)

        verify(exactly = 1) { uploadService.delete(any()) }
        verify(exactly = 1) { lessonMaterialRepository.delete(material) }
    }
}
