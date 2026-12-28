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
import com.jana.enrollment.EnrollmentService
import com.jana.enrollment.TeacherStudent
import com.jana.enrollment.TeacherStudentRepository
import com.jana.enrollment.TeacherStudentStatus
import com.jana.parent.ParentProfile
import com.jana.parent.ParentProfileRepository
import com.jana.student.StudentProfile
import com.jana.student.StudentRepository
import com.jana.teacher.TeacherApprovalStatus
import com.jana.teacher.TeacherCodeGenerator
import com.jana.teacher.TeacherIdResolver
import com.jana.teacher.TeacherProfile
import com.jana.teacher.TeacherRepository
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID

@Service
@EnableConfigurationProperties(MailProperties::class)
class AuthService(
    private val userRepository: UserRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val passwordResetTokenRepository: PasswordResetTokenRepository,
    private val emailVerificationTokenRepository: EmailVerificationTokenRepository,
    private val studentRepository: StudentRepository,
    private val teacherRepository: TeacherRepository,
    private val parentProfileRepository: ParentProfileRepository,
    private val teacherStudentRepository: TeacherStudentRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtService: JwtService,
    private val jwtProperties: JwtProperties,
    private val mailProperties: MailProperties,
    private val emailService: EmailService,
    private val loginRateLimiter: LoginRateLimiter,
    private val teacherCodeGenerator: TeacherCodeGenerator,
    private val teacherIdResolver: TeacherIdResolver,
    private val enrollmentService: EnrollmentService
) {

    @Transactional
    fun register(request: RegisterRequest): AuthResponse {
        if (request.role == UserRole.ADMIN) {
            throw BadRequestException("Cannot register with ADMIN role")
        }
        if (userRepository.existsByEmail(request.email)) {
            throw ConflictException("An account with this email already exists")
        }

        // Validate teacherId if provided for student registration
        val targetTeacher = if (request.role == UserRole.STUDENT) {
            resolveApprovedTeacher(request.teacherCode, request.teacherId)
        } else null

        val user = userRepository.save(
            User(
                email        = request.email,
                passwordHash = passwordEncoder.encode(request.password),
                fullName     = request.fullName,
                role         = request.role,
                provider     = AuthProvider.LOCAL
            )
        )

        // Auto-create profile on registration and link to teacher if specified
        when (request.role) {
            UserRole.STUDENT -> {
                val studentProfile = studentRepository.save(StudentProfile(user = user))
                if (targetTeacher != null) {
                    teacherStudentRepository.save(
                        TeacherStudent(
                            teacher = targetTeacher,
                            student = studentProfile,
                            status = TeacherStudentStatus.ACTIVE
                        )
                    )
                }
            }
            UserRole.TEACHER -> teacherRepository.save(
                TeacherProfile(user = user, teacherCode = teacherCodeGenerator.generate(), approvalStatus = TeacherApprovalStatus.PENDING)
            )
            UserRole.PARENT -> parentProfileRepository.save(ParentProfile(user = user))
            else -> Unit
        }

        sendVerificationOtp(user)
        return issueTokens(user, isNewUser = true, teacherCode = targetTeacher?.teacherCode)
    }

    fun login(request: LoginRequest, clientIp: String): AuthResponse {
        val user = userRepository.findByEmail(request.email).orElse(null)
        if (user == null) {
            loginRateLimiter.recordFailedAttempt(clientIp)
            throw UnauthorizedException("Invalid email or password")
        }

        if (user.status != UserStatus.ACTIVE) {
            loginRateLimiter.recordFailedAttempt(clientIp)
            throw UnauthorizedException("Account is suspended or deleted")
        }

        val hash = user.passwordHash
        if (hash == null) {
            loginRateLimiter.recordFailedAttempt(clientIp)
            throw UnauthorizedException("This account uses social sign-in")
        }

        val passwordMatches = try {
            passwordEncoder.matches(request.password, hash)
        } catch (e: Exception) {
            false
        }

        if (!passwordMatches) {
            loginRateLimiter.recordFailedAttempt(clientIp)
            throw UnauthorizedException("Invalid email or password")
        }

        loginRateLimiter.reset(clientIp)

        var linkedTeacherCode: String? = null
        if (user.role == UserRole.STUDENT && !request.teacherCode.isNullOrBlank()) {
            val teacher = resolveApprovedTeacher(request.teacherCode, null)!!
            enrollmentService.ensureEnrolled(user.id!!, teacher.id!!)
            linkedTeacherCode = teacher.teacherCode
        }
        return issueTokens(user, isNewUser = false, teacherCode = linkedTeacherCode)
    }

    @Transactional
    fun loginWithGoogle(request: GoogleLoginRequest): AuthResponse {
        val (user, isNew) = findOrCreateOAuthUser(
            provider   = AuthProvider.GOOGLE,
            providerId = request.providerId,
            email      = request.email,
            fullName   = request.fullName,
            avatarUrl  = request.avatarUrl,
            role       = request.role,
            teacherCode = request.teacherCode,
            teacherId  = request.teacherId
        )
        return issueTokens(user, isNew)
    }

    @Transactional
    fun refresh(request: RefreshRequest): AuthResponse {
        if (!jwtService.isValid(request.refreshToken)) {
            throw UnauthorizedException("Invalid or expired refresh token")
        }

        val claims = jwtService.parseClaims(request.refreshToken)
        if (claims["type"] != "refresh") {
            throw UnauthorizedException("Not a refresh token")
        }

        val hash = hashToken(request.refreshToken)
        val stored = refreshTokenRepository.findByTokenHash(hash)
            .orElseThrow { UnauthorizedException("Refresh token not recognized") }

        if (stored.revoked || stored.expiresAt.isBefore(Instant.now())) {
            throw UnauthorizedException("Refresh token expired or revoked")
        }

        stored.revoked = true
        refreshTokenRepository.save(stored)

        return issueTokens(stored.user)
    }

    @Transactional
    fun logout(refreshToken: String) {
        val hash = hashToken(refreshToken)
        refreshTokenRepository.findByTokenHash(hash).ifPresent {
            it.revoked = true
            refreshTokenRepository.save(it)
        }
    }

    @Transactional
    fun forgotPassword(request: ForgotPasswordRequest) {
        val user = userRepository.findByEmail(request.email).orElse(null) ?: return
        if (user.provider != AuthProvider.LOCAL) return

        passwordResetTokenRepository.deleteAllByUserId(user.id!!)

        val otp = generateOtp()
        passwordResetTokenRepository.save(
            PasswordResetToken(
                user      = user,
                otpHash   = hashOtp(otp),
                expiresAt = Instant.now().plusSeconds(mailProperties.otpTtlMinutes * 60)
            )
        )

        emailService.sendOtp(
            toEmail  = user.email,
            toName   = user.fullName,
            otp      = otp,
            subject  = "JANA — Reset Your Password",
            bodyHtml = passwordResetEmailHtml(user.fullName ?: "there", otp, mailProperties.otpTtlMinutes)
        )
    }

    @Transactional
    fun resetPassword(request: ResetPasswordRequest): AuthResponse {
        val user = userRepository.findByEmail(request.email)
            .orElseThrow { BadRequestException("Invalid request") }

        val token = passwordResetTokenRepository
            .findTopByUserIdOrderByCreatedAtDesc(user.id!!)
            .orElseThrow { BadRequestException("No reset request found for this email") }

        if (token.used) throw BadRequestException("OTP already used")
        if (token.expiresAt.isBefore(Instant.now())) throw BadRequestException("OTP expired")
        if (token.otpHash != hashOtp(request.otp)) throw BadRequestException("Invalid OTP")

        user.passwordHash = passwordEncoder.encode(request.newPassword)
        userRepository.save(user)

        token.used = true
        passwordResetTokenRepository.save(token)

        refreshTokenRepository.deleteAllByUserId(user.id!!)

        return issueTokens(user)
    }

    @Transactional
    fun verifyEmail(userId: UUID, request: VerifyEmailRequest) {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        if (user.emailVerified) throw BadRequestException("Email already verified")

        val token = emailVerificationTokenRepository
            .findTopByUserIdOrderByCreatedAtDesc(user.id!!)
            .orElseThrow { BadRequestException("No verification request found") }

        if (token.used) throw BadRequestException("OTP already used")
        if (token.expiresAt.isBefore(Instant.now())) throw BadRequestException("OTP expired")
        if (token.otpHash != hashOtp(request.otp)) throw BadRequestException("Invalid OTP")

        user.emailVerified = true
        userRepository.save(user)
        token.used = true
        emailVerificationTokenRepository.save(token)
    }

    @Transactional
    fun resendVerification(userId: UUID) {
        val user = userRepository.findById(userId)
            .orElseThrow { NotFoundException("User not found") }

        if (user.emailVerified) throw BadRequestException("Email already verified")

        emailVerificationTokenRepository.deleteAllByUserId(userId)
        sendVerificationOtp(user)
    }

    // ─── Private helpers ──────────────────────────────────────────────────────

    @Transactional
    private fun findOrCreateOAuthUser(
        provider: AuthProvider,
        providerId: String,
        email: String,
        fullName: String?,
        avatarUrl: String?,
        role: UserRole,
        teacherCode: String? = null,
        teacherId: String? = null
    ): Pair<User, Boolean> {
        if (role == UserRole.ADMIN) {
            throw BadRequestException("Cannot register as ADMIN via social login")
        }

        // Validate teacherId if provided
        val targetTeacher = if (role == UserRole.STUDENT) {
            resolveApprovedTeacher(teacherCode, teacherId)
        } else null

        // Existing by provider + providerId
        val byProvider = userRepository.findByProviderAndProviderId(provider, providerId)
        if (byProvider.isPresent) {
            val user = byProvider.get()
            fullName?.let { if (user.fullName == null) user.fullName = it }
            avatarUrl?.let { if (user.avatarUrl == null) user.avatarUrl = it }
            return Pair(userRepository.save(user), false)
        }

        // Existing by email
        val byEmail = userRepository.findByEmail(email)
        if (byEmail.isPresent) {
            val user = byEmail.get()
            user.providerId    = providerId
            user.emailVerified = true
            fullName?.let { if (user.fullName == null) user.fullName = it }
            avatarUrl?.let { if (user.avatarUrl == null) user.avatarUrl = it }
            return Pair(userRepository.save(user), false)
        }

        // Brand new user
        val newUser = userRepository.save(
            User(
                email         = email,
                fullName      = fullName,
                avatarUrl     = avatarUrl,
                provider      = provider,
                providerId    = providerId,
                emailVerified = true,
                role          = role
            )
        )

        // Auto-create profile and link student to teacher if specified
        when (role) {
            UserRole.STUDENT -> {
                val studentProfile = studentRepository.save(StudentProfile(user = newUser))
                if (targetTeacher != null) {
                    teacherStudentRepository.save(
                        TeacherStudent(
                            teacher = targetTeacher,
                            student = studentProfile,
                            status = TeacherStudentStatus.ACTIVE
                        )
                    )
                }
            }
            UserRole.TEACHER -> teacherRepository.save(
                TeacherProfile(user = newUser, teacherCode = teacherCodeGenerator.generate(), approvalStatus = TeacherApprovalStatus.PENDING)
            )
            UserRole.PARENT -> parentProfileRepository.save(ParentProfile(user = newUser))
            else -> Unit
        }

        return Pair(newUser, true)
    }

    /**
     * Resolves the teacher from `teacherCode` and/or the deprecated `teacherId` (UUID or code).
     * Returns null when neither is given. Both given must refer to the same teacher.
     */
    private fun resolveApprovedTeacher(teacherCode: String?, teacherId: String?): TeacherProfile? {
        val code = teacherCode?.takeIf { it.isNotBlank() }
        val legacy = teacherId?.takeIf { it.isNotBlank() }
        if (code == null && legacy == null) return null

        val fromCode = code?.let { teacherIdResolver.resolve(it) }
        val fromLegacy = legacy?.let { teacherIdResolver.resolve(it) }
        if (fromCode != null && fromLegacy != null && fromCode != fromLegacy) {
            throw BadRequestException("teacherCode and teacherId refer to different teachers")
        }
        val teacherUuid = (fromCode ?: fromLegacy)!!
        val teacher = teacherRepository.findById(teacherUuid)
            .orElseThrow { NotFoundException("Teacher with ID $teacherUuid not found") }
        if (teacher.approvalStatus != TeacherApprovalStatus.APPROVED) {
            throw BadRequestException("Teacher with ID $teacherUuid is not approved")
        }
        return teacher
    }

    private fun issueTokens(user: User, isNewUser: Boolean = false, teacherCode: String? = null): AuthResponse {
        val access  = jwtService.generateAccessToken(user.id!!, user.role.name)
        val refresh = jwtService.generateRefreshToken(user.id!!)

        refreshTokenRepository.save(
            RefreshToken(
                user      = user,
                tokenHash = hashToken(refresh),
                expiresAt = Instant.now().plusSeconds(jwtProperties.refreshTokenTtlDays * 24 * 60 * 60)
            )
        )

        val profileComplete = when (user.role) {
            UserRole.STUDENT -> studentRepository.existsByUserId(user.id!!)
            UserRole.TEACHER -> teacherRepository.existsByUserId(user.id!!)
            UserRole.ADMIN   -> true
            UserRole.PARENT  -> parentProfileRepository.existsByUserId(user.id!!)
        }

        return AuthResponse(
            accessToken  = access,
            refreshToken = refresh,
            user         = user.toSummary(profileComplete),
            isNewUser    = isNewUser,
            teacherCode  = teacherCode
        )
    }

    private fun sendVerificationOtp(user: User) {
        emailVerificationTokenRepository.deleteAllByUserId(user.id!!)

        val otp = generateOtp()
        emailVerificationTokenRepository.save(
            EmailVerificationToken(
                user      = user,
                otpHash   = hashOtp(otp),
                expiresAt = Instant.now().plusSeconds(mailProperties.otpTtlMinutes * 60)
            )
        )

        emailService.sendOtp(
            toEmail  = user.email,
            toName   = user.fullName,
            otp      = otp,
            subject  = "JANA — Verify Your Email",
            bodyHtml = verificationEmailHtml(user.fullName ?: "there", otp, mailProperties.otpTtlMinutes)
        )
    }

    private fun hashToken(token: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
        return Base64.getEncoder().encodeToString(digest)
    }

    private fun hashOtp(otp: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(otp.toByteArray())
        return Base64.getEncoder().encodeToString(digest)
    }

    private fun generateOtp(): String {
        return String.format("%06d", SecureRandom().nextInt(1_000_000))
    }

    private fun passwordResetEmailHtml(name: String, otp: String, ttlMinutes: Long) = """
        <!DOCTYPE html><html><body style="font-family:sans-serif;max-width:480px;margin:auto">
        <h2>Password Reset</h2>
        <p>Hi $name,</p>
        <p>Use the code below to reset your JANA password.
           It expires in <strong>$ttlMinutes minutes</strong>.</p>
        <div style="font-size:2rem;font-weight:bold;letter-spacing:8px;padding:16px;
                    background:#f5f5f5;border-radius:8px;text-align:center">$otp</div>
        <p>If you didn't request this, ignore this email.</p>
        </body></html>
    """.trimIndent()

    private fun verificationEmailHtml(name: String, otp: String, ttlMinutes: Long) = """
        <!DOCTYPE html><html><body style="font-family:sans-serif;max-width:480px;margin:auto">
        <h2>Verify Your Email</h2>
        <p>Hi $name,</p>
        <p>Use the code below to verify your JANA account.
           It expires in <strong>$ttlMinutes minutes</strong>.</p>
        <div style="font-size:2rem;font-weight:bold;letter-spacing:8px;padding:16px;
                    background:#f5f5f5;border-radius:8px;text-align:center">$otp</div>
        </body></html>
    """.trimIndent()
}
