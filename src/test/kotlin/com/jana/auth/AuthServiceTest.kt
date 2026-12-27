package com.jana.auth

import com.jana.common.BadRequestException
import com.jana.common.ConflictException
import com.jana.common.EmailService
import com.jana.common.NotFoundException
import com.jana.common.UnauthorizedException
import com.jana.config.JwtProperties
import com.jana.config.JwtService
import com.jana.config.LoginRateLimiter
import com.jana.config.MailProperties
import com.jana.enrollment.TeacherStudentRepository
import com.jana.parent.ParentProfileRepository
import com.jana.student.StudentProfile
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherApprovalStatus
import com.jana.teacher.TeacherCodeGenerator
import com.jana.teacher.TeacherIdResolver
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import io.mockk.every
import io.mockk.slot
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.security.crypto.password.PasswordEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.Optional
import java.util.UUID

class AuthServiceTest {

    private val testJwtProperties = JwtProperties(
        secret                = "test-secret-key-long-enough-for-testing-purposes-min-256-bits",
        accessTokenTtlMinutes = 15,
        refreshTokenTtlDays   = 1
    )
    private val realJwtService = JwtService(testJwtProperties)

    private lateinit var userRepository: UserRepository
    private lateinit var refreshTokenRepository: RefreshTokenRepository
    private lateinit var passwordResetTokenRepository: PasswordResetTokenRepository
    private lateinit var emailVerificationTokenRepository: EmailVerificationTokenRepository
    private lateinit var studentRepository: StudentRepository
    private lateinit var teacherRepository: TeacherRepository
    private lateinit var parentProfileRepository: ParentProfileRepository
    private lateinit var teacherStudentRepository: TeacherStudentRepository
    private lateinit var passwordEncoder: PasswordEncoder
    private lateinit var jwtService: JwtService
    private lateinit var mailProperties: MailProperties
    private lateinit var emailService: EmailService
    private lateinit var loginRateLimiter: LoginRateLimiter
    private lateinit var teacherCodeGenerator: TeacherCodeGenerator
    private lateinit var teacherIdResolver: TeacherIdResolver
    private lateinit var authService: AuthService

    @BeforeEach
    fun setUp() {
        userRepository                   = mockk()
        refreshTokenRepository           = mockk()
        passwordResetTokenRepository     = mockk()
        emailVerificationTokenRepository = mockk()
        studentRepository                = mockk()
        teacherRepository                = mockk()
        parentProfileRepository          = mockk(relaxed = true)
        teacherStudentRepository         = mockk(relaxed = true)
        passwordEncoder                  = mockk()
        jwtService                       = mockk()
        mailProperties                   = MailProperties(
            fromAddress   = "test@jana.com",
            fromName      = "JANA Test",
            otpTtlMinutes = 10
        )
        emailService      = mockk()
        loginRateLimiter  = mockk()
        teacherCodeGenerator = mockk()
        teacherIdResolver    = mockk()

        justRun { loginRateLimiter.recordFailedAttempt(any()) }
        justRun { loginRateLimiter.reset(any()) }

        authService = AuthService(
            userRepository                   = userRepository,
            refreshTokenRepository           = refreshTokenRepository,
            passwordResetTokenRepository     = passwordResetTokenRepository,
            emailVerificationTokenRepository = emailVerificationTokenRepository,
            studentRepository                = studentRepository,
            teacherRepository                = teacherRepository,
            parentProfileRepository          = parentProfileRepository,
            teacherStudentRepository         = teacherStudentRepository,
            passwordEncoder                  = passwordEncoder,
            jwtService                       = jwtService,
            jwtProperties                    = testJwtProperties,
            mailProperties                   = mailProperties,
            emailService                     = emailService,
            loginRateLimiter                 = loginRateLimiter,
            teacherCodeGenerator             = teacherCodeGenerator,
            teacherIdResolver                = teacherIdResolver
        )
    }

    @Test
    fun register_success() {
        val userId  = UUID.randomUUID()
        val request = RegisterRequest(
            email    = "student@test.com",
            fullName = "Test Student",
            password = "password123",
            role     = UserRole.STUDENT
        )
        val savedUser = User(email = request.email, fullName = request.fullName, role = UserRole.STUDENT)
            .apply { id = userId }

        every { userRepository.existsByEmail(request.email) } returns false
        every { passwordEncoder.encode(request.password) } returns "hashed_password"
        every { userRepository.save(any()) } returns savedUser
        every { studentRepository.save(any()) } returns StudentProfile(user = savedUser)
        every { emailVerificationTokenRepository.deleteAllByUserId(userId) } returns Unit
        every { emailVerificationTokenRepository.save(any()) } answers { firstArg() }
        justRun { emailService.sendOtp(any(), any(), any(), any(), any()) }
        every { jwtService.generateAccessToken(userId, "STUDENT") } returns "access-token"
        every { jwtService.generateRefreshToken(userId) } returns "refresh-token"
        every { refreshTokenRepository.save(any()) } answers { firstArg() }
        every { studentRepository.existsByUserId(userId) } returns true

        val response = authService.register(request)

        assertNotNull(response.accessToken)
        assertTrue(response.isNewUser)

        verify(exactly = 1) { userRepository.save(any()) }
        verify(exactly = 1) { studentRepository.save(any()) }
        verify(exactly = 1) { emailVerificationTokenRepository.save(any()) }
        verify(exactly = 1) { emailService.sendOtp(any(), any(), any(), any(), any()) }
    }

    @Test
    fun register_withTeacherId_autoEnrollsStudent() {
        val userId = UUID.randomUUID()
        val teacherProfileId = UUID.randomUUID()

        val request = RegisterRequest(
            email = "student@test.com",
            fullName = "Test Student",
            password = "password123",
            role = UserRole.STUDENT,
            teacherId = teacherProfileId.toString()
        )

        val teacherUser = User(email = "teacher@test.com", role = UserRole.TEACHER)
        val teacherProfile = TeacherProfile(user = teacherUser, teacherCode = "7K3Q", approvalStatus = TeacherApprovalStatus.APPROVED)
            .apply { id = teacherProfileId }

        val savedUser = User(email = request.email, fullName = request.fullName, role = UserRole.STUDENT)
            .apply { id = userId }
        val studentProfile = StudentProfile(user = savedUser).apply { id = UUID.randomUUID() }

        every { userRepository.existsByEmail(request.email) } returns false
        every { teacherIdResolver.resolve(teacherProfileId.toString()) } returns teacherProfileId
        every { teacherRepository.findById(teacherProfileId) } returns Optional.of(teacherProfile)
        every { passwordEncoder.encode(request.password) } returns "hashed_password"
        every { userRepository.save(any()) } returns savedUser
        every { studentRepository.save(any()) } returns studentProfile
        every { teacherStudentRepository.save(any()) } answers { firstArg() }
        every { emailVerificationTokenRepository.deleteAllByUserId(userId) } returns Unit
        every { emailVerificationTokenRepository.save(any()) } answers { firstArg() }
        justRun { emailService.sendOtp(any(), any(), any(), any(), any()) }
        every { jwtService.generateAccessToken(userId, "STUDENT") } returns "access-token"
        every { jwtService.generateRefreshToken(userId) } returns "refresh-token"
        every { refreshTokenRepository.save(any()) } answers { firstArg() }
        every { studentRepository.existsByUserId(userId) } returns true

        val response = authService.register(request)

        assertNotNull(response.accessToken)
        verify(exactly = 1) { teacherStudentRepository.save(any()) }
    }

    @Test
    fun register_withTeacherCode_linksCorrectTeacher() {
        val userId = UUID.randomUUID()
        val teacherProfileId = UUID.randomUUID()
        val request = RegisterRequest(
            email = "student@test.com",
            fullName = "Test Student",
            password = "password123",
            role = UserRole.STUDENT,
            teacherId = "7k3q"
        )
        val teacherProfile = TeacherProfile(
            user = User(email = "teacher@test.com", role = UserRole.TEACHER),
            teacherCode = "7K3Q",
            approvalStatus = TeacherApprovalStatus.APPROVED
        ).apply { id = teacherProfileId }
        val savedUser = User(email = request.email, fullName = request.fullName, role = UserRole.STUDENT)
            .apply { id = userId }
        val studentProfile = StudentProfile(user = savedUser).apply { id = UUID.randomUUID() }
        val saved = slot<com.jana.enrollment.TeacherStudent>()

        every { userRepository.existsByEmail(request.email) } returns false
        every { teacherIdResolver.resolve("7k3q") } returns teacherProfileId
        every { teacherRepository.findById(teacherProfileId) } returns Optional.of(teacherProfile)
        every { passwordEncoder.encode(request.password) } returns "hashed_password"
        every { userRepository.save(any()) } returns savedUser
        every { studentRepository.save(any()) } returns studentProfile
        every { teacherStudentRepository.save(capture(saved)) } answers { firstArg() }
        every { emailVerificationTokenRepository.deleteAllByUserId(userId) } returns Unit
        every { emailVerificationTokenRepository.save(any()) } answers { firstArg() }
        justRun { emailService.sendOtp(any(), any(), any(), any(), any()) }
        every { jwtService.generateAccessToken(userId, "STUDENT") } returns "access-token"
        every { jwtService.generateRefreshToken(userId) } returns "refresh-token"
        every { refreshTokenRepository.save(any()) } answers { firstArg() }
        every { studentRepository.existsByUserId(userId) } returns true

        authService.register(request)

        assertEquals(teacherProfileId, saved.captured.teacher.id)
        assertEquals(studentProfile, saved.captured.student)
    }

    @Test
    fun register_withUnknownTeacherCode_throwsNotFound() {
        val request = RegisterRequest(
            email = "student@test.com",
            fullName = "Test Student",
            password = "password123",
            role = UserRole.STUDENT,
            teacherId = "ZZZZ"
        )

        every { userRepository.existsByEmail(request.email) } returns false
        every { teacherIdResolver.resolve("ZZZZ") } throws NotFoundException("Teacher not found")

        assertThrows<NotFoundException> { authService.register(request) }
        verify(exactly = 0) { userRepository.save(any()) }
    }

    @Test
    fun register_newTeacher_getsGeneratedTeacherCode() {
        val userId = UUID.randomUUID()
        val request = RegisterRequest(
            email = "teacher@test.com",
            fullName = "New Teacher",
            password = "password123",
            role = UserRole.TEACHER
        )
        val savedUser = User(email = request.email, fullName = request.fullName, role = UserRole.TEACHER)
            .apply { id = userId }
        val saved = slot<TeacherProfile>()

        every { userRepository.existsByEmail(request.email) } returns false
        every { passwordEncoder.encode(request.password) } returns "hashed_password"
        every { userRepository.save(any()) } returns savedUser
        every { teacherCodeGenerator.generate() } returns "7K3Q"
        every { teacherRepository.save(capture(saved)) } answers { firstArg() }
        every { emailVerificationTokenRepository.deleteAllByUserId(userId) } returns Unit
        every { emailVerificationTokenRepository.save(any()) } answers { firstArg() }
        justRun { emailService.sendOtp(any(), any(), any(), any(), any()) }
        every { jwtService.generateAccessToken(userId, "TEACHER") } returns "access-token"
        every { jwtService.generateRefreshToken(userId) } returns "refresh-token"
        every { refreshTokenRepository.save(any()) } answers { firstArg() }
        every { teacherRepository.existsByUserId(userId) } returns true

        authService.register(request)

        assertEquals("7K3Q", saved.captured.teacherCode)
    }

    @Test
    fun register_withInvalidTeacherId_throwsNotFound() {
        val teacherProfileId = UUID.randomUUID()
        val request = RegisterRequest(
            email = "student@test.com",
            fullName = "Test Student",
            password = "password123",
            role = UserRole.STUDENT,
            teacherId = teacherProfileId.toString()
        )

        every { userRepository.existsByEmail(request.email) } returns false
        every { teacherIdResolver.resolve(teacherProfileId.toString()) } returns teacherProfileId
        every { teacherRepository.findById(teacherProfileId) } returns Optional.empty()

        assertThrows<NotFoundException> { authService.register(request) }
    }

    @Test
    fun register_duplicateEmail_throwsConflict() {
        val request = RegisterRequest(
            email    = "existing@test.com",
            fullName = "Existing User",
            password = "password123"
        )

        every { userRepository.existsByEmail(request.email) } returns true

        assertThrows<ConflictException> { authService.register(request) }

        verify(exactly = 0) { userRepository.save(any()) }
    }

    @Test
    fun register_adminRole_throwsBadRequest() {
        val request = RegisterRequest(
            email    = "admin@test.com",
            fullName = "Admin User",
            password = "password123",
            role     = UserRole.ADMIN
        )

        assertThrows<BadRequestException> { authService.register(request) }

        verify(exactly = 0) { userRepository.existsByEmail(any()) }
        verify(exactly = 0) { userRepository.save(any()) }
    }

    @Test
    fun login_success() {
        val userId = UUID.randomUUID()
        val user   = User(
            email        = "student@test.com",
            passwordHash = "hashed_password",
            role         = UserRole.STUDENT,
            status       = UserStatus.ACTIVE
        ).apply { id = userId }

        val request = LoginRequest(email = "student@test.com", password = "password123")

        every { userRepository.findByEmail(request.email) } returns Optional.of(user)
        every { passwordEncoder.matches(request.password, "hashed_password") } returns true
        every { jwtService.generateAccessToken(userId, "STUDENT") } returns "access-token"
        every { jwtService.generateRefreshToken(userId) } returns "refresh-token"
        every { refreshTokenRepository.save(any()) } answers { firstArg() }
        every { studentRepository.existsByUserId(userId) } returns true

        val response = authService.login(request, "127.0.0.1")

        assertNotNull(response.accessToken)
        assertFalse(response.isNewUser)
    }

    @Test
    fun login_wrongPassword_throwsUnauthorized() {
        val userId = UUID.randomUUID()
        val user   = User(
            email        = "student@test.com",
            passwordHash = "hashed_password",
            status       = UserStatus.ACTIVE
        ).apply { id = userId }

        val request = LoginRequest(email = "student@test.com", password = "wrong_password")

        every { userRepository.findByEmail(request.email) } returns Optional.of(user)
        every { passwordEncoder.matches(request.password, "hashed_password") } returns false

        assertThrows<UnauthorizedException> { authService.login(request, "127.0.0.1") }
    }

    @Test
    fun login_suspendedUser_throwsUnauthorized() {
        val userId = UUID.randomUUID()
        val user   = User(
            email        = "suspended@test.com",
            passwordHash = "hashed_password",
            status       = UserStatus.SUSPENDED
        ).apply { id = userId }

        val request = LoginRequest(email = "suspended@test.com", password = "password123")

        every { userRepository.findByEmail(request.email) } returns Optional.of(user)

        assertThrows<UnauthorizedException> { authService.login(request, "127.0.0.1") }

        verify(exactly = 0) { passwordEncoder.matches(any(), any()) }
    }

    @Test
    fun refresh_success_rotatesToken() {
        val userId = UUID.randomUUID()
        val user   = User(email = "student@test.com", role = UserRole.STUDENT).apply { id = userId }

        val realRefreshToken = realJwtService.generateRefreshToken(userId)
        val tokenHash        = sha256Base64(realRefreshToken)

        val storedToken = RefreshToken(
            user      = user,
            tokenHash = tokenHash,
            expiresAt = Instant.now().plusSeconds(3600),
            revoked   = false
        ).apply { id = UUID.randomUUID() }

        val request = RefreshRequest(refreshToken = realRefreshToken)

        every { jwtService.isValid(realRefreshToken) }     returns true
        every { jwtService.parseClaims(realRefreshToken) } answers { realJwtService.parseClaims(realRefreshToken) }
        every { refreshTokenRepository.findByTokenHash(tokenHash) } returns Optional.of(storedToken)
        every { refreshTokenRepository.save(any()) } answers { firstArg() }
        every { jwtService.generateAccessToken(userId, "STUDENT") } returns "new-access-token"
        every { jwtService.generateRefreshToken(userId) }            returns "new-refresh-token"
        every { studentRepository.existsByUserId(userId) }           returns true

        val response = authService.refresh(request)

        assertNotNull(response.accessToken)
        assertTrue(storedToken.revoked)
        verify(exactly = 2) { refreshTokenRepository.save(any()) }
    }

    @Test
    fun refresh_revokedToken_throwsUnauthorized() {
        val userId = UUID.randomUUID()
        val user   = User(email = "student@test.com").apply { id = userId }

        val realRefreshToken = realJwtService.generateRefreshToken(userId)
        val tokenHash        = sha256Base64(realRefreshToken)

        val revokedToken = RefreshToken(
            user      = user,
            tokenHash = tokenHash,
            expiresAt = Instant.now().plusSeconds(3600),
            revoked   = true
        )

        val request = RefreshRequest(refreshToken = realRefreshToken)

        every { jwtService.isValid(realRefreshToken) }     returns true
        every { jwtService.parseClaims(realRefreshToken) } answers { realJwtService.parseClaims(realRefreshToken) }
        every { refreshTokenRepository.findByTokenHash(tokenHash) } returns Optional.of(revokedToken)

        assertThrows<UnauthorizedException> { authService.refresh(request) }
    }

    @Test
    fun forgotPassword_unknownEmail_silentlySucceeds() {
        val request = ForgotPasswordRequest(email = "unknown@test.com")

        every { userRepository.findByEmail(request.email) } returns Optional.empty()

        authService.forgotPassword(request)

        verify(exactly = 0) { emailService.sendOtp(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { passwordResetTokenRepository.save(any()) }
    }

    @Test
    fun verifyEmail_invalidOtp_throwsBadRequest() {
        val userId = UUID.randomUUID()
        val user   = User(email = "student@test.com", emailVerified = false).apply { id = userId }

        val correctHash = sha256Base64("123456")
        val storedToken = EmailVerificationToken(
            user      = user,
            otpHash   = correctHash,
            expiresAt = Instant.now().plusSeconds(600),
            used      = false
        )

        every { userRepository.findById(userId) } returns Optional.of(user)
        every { emailVerificationTokenRepository.findTopByUserIdOrderByCreatedAtDesc(userId) } returns
            Optional.of(storedToken)

        val request = VerifyEmailRequest(otp = "000000")

        assertThrows<BadRequestException> { authService.verifyEmail(userId, request) }

        assertFalse(user.emailVerified)
    }

    private fun sha256Base64(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return Base64.getEncoder().encodeToString(digest)
    }
}
