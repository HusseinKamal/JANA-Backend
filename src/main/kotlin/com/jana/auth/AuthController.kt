package com.jana.auth

import com.jana.common.UnauthorizedException
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

// Nullable extension: extracts userId from SecurityContext, or throws 401 for anonymous callers.
// Required because verify-email and resend-verification are under /api/v1/auth/... (permitAll),
// but we still want to enforce authentication at the service boundary.
private fun Authentication?.userId(): UUID {
    if (this == null || !isAuthenticated || principal == "anonymousUser") {
        throw UnauthorizedException("Authentication required. Please log in.")
    }
    return UUID.fromString(principal as String)
}

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth", description = "Register, login, social sign-in, token refresh, password reset")
class AuthController(private val authService: AuthService) {

    @Operation(summary = "Register with email and password")
    @PostMapping("/register")
    fun register(@Valid @RequestBody request: RegisterRequest): ResponseEntity<AuthResponse> =
        ResponseEntity.ok(authService.register(request))

    @Operation(summary = "Login with email and password")
    @PostMapping("/login")
    fun login(
        request: HttpServletRequest,
        @Valid @RequestBody body: LoginRequest
    ): ResponseEntity<AuthResponse> {
        val clientIp = request.getHeader("X-Forwarded-For")?.split(",")?.firstOrNull()?.trim()
            ?: request.remoteAddr
        return ResponseEntity.ok(authService.login(body, clientIp))
    }

    @Operation(summary = "Login or register with Google")
    @PostMapping("/google")
    fun loginWithGoogle(@Valid @RequestBody request: GoogleLoginRequest): ResponseEntity<AuthResponse> =
        ResponseEntity.ok(authService.loginWithGoogle(request))

    @Operation(summary = "Refresh access token using a valid refresh token")
    @PostMapping("/refresh")
    fun refresh(@Valid @RequestBody request: RefreshRequest): ResponseEntity<AuthResponse> =
        ResponseEntity.ok(authService.refresh(request))

    @Operation(summary = "Logout — invalidates the provided refresh token")
    @PostMapping("/logout")
    fun logout(@Valid @RequestBody request: RefreshRequest): ResponseEntity<Void> {
        authService.logout(request.refreshToken)
        return ResponseEntity.noContent().build()
    }

    @Operation(summary = "Request a password reset OTP by email")
    @PostMapping("/forgot-password")
    fun forgotPassword(@Valid @RequestBody request: ForgotPasswordRequest): ResponseEntity<Void> {
        authService.forgotPassword(request)
        return ResponseEntity.ok().build()
    }

    @Operation(summary = "Reset password using OTP from email")
    @PostMapping("/reset-password")
    fun resetPassword(@Valid @RequestBody request: ResetPasswordRequest): ResponseEntity<AuthResponse> =
        ResponseEntity.ok(authService.resetPassword(request))

    @Operation(summary = "Verify email address using OTP (requires auth)")
    @PostMapping("/verify-email")
    fun verifyEmail(
        auth: Authentication?,
        @Valid @RequestBody request: VerifyEmailRequest
    ): ResponseEntity<Void> {
        authService.verifyEmail(auth.userId(), request)
        return ResponseEntity.ok().build()
    }

    @Operation(summary = "Resend email verification OTP (requires auth)")
    @PostMapping("/resend-verification")
    fun resendVerification(auth: Authentication?): ResponseEntity<Void> {
        authService.resendVerification(auth.userId())
        return ResponseEntity.ok().build()
    }
}
