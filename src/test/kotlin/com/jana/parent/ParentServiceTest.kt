package com.jana.parent

import com.jana.auth.User
import com.jana.auth.UserRepository
import com.jana.auth.UserRole
import com.jana.auth.UserStatus
import com.jana.booking.BookingRepository
import com.jana.common.ForbiddenException
import com.jana.course.CoursePurchaseRepository
import com.jana.enrollment.TeacherStudentRepository
import com.jana.exam.ExamAttemptRepository
import com.jana.feedback.FeedbackRepository
import com.jana.student.StudentProfile
import com.jana.student.StudentRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.util.Optional
import java.util.UUID

@ExtendWith(MockitoExtension::class)
class ParentServiceTest {

    @Mock
    private lateinit var parentProfileRepository: ParentProfileRepository

    @Mock
    private lateinit var parentStudentRepository: ParentStudentRepository

    @Mock
    private lateinit var studentRepository: StudentRepository

    @Mock
    private lateinit var userRepository: UserRepository

    @Mock
    private lateinit var teacherStudentRepository: TeacherStudentRepository

    @Mock
    private lateinit var feedbackRepository: FeedbackRepository

    @Mock
    private lateinit var bookingRepository: BookingRepository

    @Mock
    private lateinit var coursePurchaseRepository: CoursePurchaseRepository

    @Mock
    private lateinit var examAttemptRepository: ExamAttemptRepository

    private lateinit var parentService: ParentService

    private val parentUserId = UUID.randomUUID()
    private val parentProfileId = UUID.randomUUID()
    private val studentUserId = UUID.randomUUID()
    private val studentProfileId = UUID.randomUUID()

    private lateinit var parentUser: User
    private lateinit var parentProfile: ParentProfile
    private lateinit var studentUser: User
    private lateinit var studentProfile: StudentProfile

    @BeforeEach
    fun setUp() {
        parentService = ParentService(
            parentProfileRepository,
            parentStudentRepository,
            studentRepository,
            userRepository,
            teacherStudentRepository,
            feedbackRepository,
            bookingRepository,
            coursePurchaseRepository,
            examAttemptRepository
        )

        parentUser = User(
            email = "parent@example.com",
            passwordHash = "hash",
            fullName = "Parent Test",
            role = UserRole.PARENT,
            status = UserStatus.ACTIVE
        ).apply { id = parentUserId }

        parentProfile = ParentProfile(
            user = parentUser,
            fullName = "Parent Test"
        ).apply { id = parentProfileId }

        studentUser = User(
            email = "student@example.com",
            passwordHash = "hash",
            fullName = "Student Test",
            role = UserRole.STUDENT,
            status = UserStatus.ACTIVE
        ).apply { id = studentUserId }

        studentProfile = StudentProfile(
            user = studentUser
        ).apply { id = studentProfileId }
    }

    @Test
    fun `getProfile returns parent profile`() {
        `when`(parentProfileRepository.findByUserId(parentUserId)).thenReturn(Optional.of(parentProfile))

        val response = parentService.getProfile(parentUserId)

        assertNotNull(response)
        assertEquals(parentProfileId, response.id)
        assertEquals(parentUserId, response.userId)
        assertEquals("Parent Test", response.fullName)
    }

    @Test
    fun `linkChild links student successfully`() {
        val request = LinkChildRequest(email = "student@example.com")

        `when`(parentProfileRepository.findByUserId(parentUserId)).thenReturn(Optional.of(parentProfile))
        `when`(userRepository.findByEmail("student@example.com")).thenReturn(Optional.of(studentUser))
        `when`(studentRepository.findByUserId(studentUserId)).thenReturn(Optional.of(studentProfile))
        `when`(parentStudentRepository.existsByParentIdAndStudentId(parentProfileId, studentProfileId)).thenReturn(false)

        val link = ParentStudent(
            parent = parentProfile,
            student = studentProfile,
            verified = true
        ).apply { id = UUID.randomUUID() }

        `when`(parentStudentRepository.save(any(ParentStudent::class.java))).thenReturn(link)

        val result = parentService.linkChild(parentUserId, request)

        assertNotNull(result)
        assertEquals(studentProfileId, result.studentProfileId)
    }

    @Test
    fun `getChildProgress throws ForbiddenException if parent not linked`() {
        `when`(parentProfileRepository.findByUserId(parentUserId)).thenReturn(Optional.of(parentProfile))
        `when`(parentStudentRepository.existsByParentIdAndStudentId(parentProfileId, studentProfileId)).thenReturn(false)

        assertThrows(ForbiddenException::class.java) {
            parentService.getChildProgress(parentUserId, studentProfileId)
        }
    }
}
