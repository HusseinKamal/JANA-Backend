package com.jana.auth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.test.context.ActiveProfiles
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
class AuthIntegrationTest {

    companion object {
        @Container
        @JvmStatic
        @ServiceConnection
        val postgres = PostgreSQLContainer<Nothing>("postgres:16-alpine").apply {
            withDatabaseName("jana_test")
            withUsername("jana")
            withPassword("jana_dev")
        }
    }

    @Autowired
    lateinit var restTemplate: TestRestTemplate

    private fun registerUser(email: String = "test@jana.com", password: String = "password123"): AuthResponse? {
        val request = RegisterRequest(
            email    = email,
            fullName = "Test User",
            password = password,
            role     = UserRole.STUDENT
        )
        val response = restTemplate.postForEntity(
            "/api/v1/auth/register",
            request,
            AuthResponse::class.java
        )
        return response.body
    }

    // ─── Test 1: register returns 200 with tokens ─────────────────────────────

    @Test
    fun register_returns200WithTokens() {
        val request = RegisterRequest(
            email    = "register_test@jana.com",
            fullName = "Register Test",
            password = "password123",
            role     = UserRole.STUDENT
        )

        val response = restTemplate.postForEntity(
            "/api/v1/auth/register",
            request,
            AuthResponse::class.java
        )

        assertEquals(HttpStatus.OK, response.statusCode)
        assertNotNull(response.body?.accessToken)
        assertNotNull(response.body?.refreshToken)
        assertEquals("register_test@jana.com", response.body?.user?.email)
    }

    // ─── Test 2: login returns 200 with tokens ────────────────────────────────

    @Test
    fun login_returns200WithTokens() {
        val email    = "login_test@jana.com"
        val password = "password123"
        registerUser(email, password)

        val loginRequest = LoginRequest(email = email, password = password)
        val response = restTemplate.postForEntity(
            "/api/v1/auth/login",
            loginRequest,
            AuthResponse::class.java
        )

        assertEquals(HttpStatus.OK, response.statusCode)
        assertNotNull(response.body?.accessToken)
        assertNotNull(response.body?.refreshToken)
    }

    // ─── Test 3: verifyEmail with wrong OTP returns 400 ──────────────────────

    @Test
    fun verifyEmail_wrongOtp_returns400() {
        val email = "verify_test@jana.com"
        val authResponse = registerUser(email, "password123")
        val accessToken  = authResponse?.accessToken ?: ""

        val headers = HttpHeaders()
        headers.setBearerAuth(accessToken)

        val verifyRequest = VerifyEmailRequest(otp = "000000")
        val response = restTemplate.postForEntity(
            "/api/v1/auth/verify-email",
            HttpEntity(verifyRequest, headers),
            Map::class.java
        )

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
    }

    // ─── Test 4: refresh returns 200 and old token is revoked ────────────────

    @Test
    fun refresh_returns200_andOldTokenIsRevoked() {
        val email = "refresh_test@jana.com"
        val authResponse = registerUser(email, "password123")
        val oldRefreshToken = authResponse?.refreshToken ?: ""

        // First refresh — should succeed
        val refreshRequest = RefreshRequest(refreshToken = oldRefreshToken)
        val firstRefreshResponse = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            refreshRequest,
            AuthResponse::class.java
        )
        assertEquals(HttpStatus.OK, firstRefreshResponse.statusCode)
        assertNotNull(firstRefreshResponse.body?.accessToken)

        // Second refresh with OLD token — should return 401
        val secondRefreshResponse = restTemplate.postForEntity(
            "/api/v1/auth/refresh",
            refreshRequest,
            Map::class.java
        )
        assertEquals(HttpStatus.UNAUTHORIZED, secondRefreshResponse.statusCode)
    }

    // ─── Test 5: duplicate registration returns 409 ───────────────────────────

    @Test
    fun duplicateRegistration_returns409() {
        val email = "duplicate_test@jana.com"
        registerUser(email, "password123")

        // Register again with same email
        val request = RegisterRequest(
            email    = email,
            fullName = "Duplicate User",
            password = "password456",
            role     = UserRole.STUDENT
        )
        val response = restTemplate.postForEntity(
            "/api/v1/auth/register",
            request,
            Map::class.java
        )

        assertEquals(HttpStatus.CONFLICT, response.statusCode)
    }
}
