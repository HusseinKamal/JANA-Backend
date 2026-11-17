package com.jana.config

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Stateless JWT authentication filter.
 * Declared as @Component so Spring can inject it into SecurityConfig's constructor.
 * Never instantiated directly as a @Bean in SecurityConfig.
 */
@Component
class JwtAuthFilter(private val jwtService: JwtService) : OncePerRequestFilter() {

    private val log = LoggerFactory.getLogger(JwtAuthFilter::class.java)

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val header = request.getHeader("Authorization")

        // No Authorization header — pass through, SecurityConfig handles the 401
        if (header == null || !header.startsWith("Bearer ")) {
            filterChain.doFilter(request, response)
            return
        }

        val token = header.substring(7)

        // Token present but expired or tampered
        if (!jwtService.isValid(token)) {
            log.warn("Expired/invalid JWT for [${request.method}] ${request.requestURI}")
            response.contentType = "application/json"
            response.status = HttpServletResponse.SC_UNAUTHORIZED   // 401
            response.writer.write(
                """{"code":"TOKEN_EXPIRED","message":"Access token expired. Call POST /api/v1/auth/refresh with your refreshToken."}"""
            )
            return
        }

        val claims = jwtService.parseClaims(token)

        // Refresh token used where access token is expected
        if (claims["type"] != "access") {
            response.contentType = "application/json"
            response.status = HttpServletResponse.SC_UNAUTHORIZED
            response.writer.write(
                """{"code":"WRONG_TOKEN_TYPE","message":"Use the accessToken, not the refreshToken."}"""
            )
            return
        }

        // Valid access token — set authentication context
        val userId = claims.subject
        val role   = claims["role"] as? String ?: "STUDENT"
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(
                userId, null, listOf(SimpleGrantedAuthority("ROLE_$role"))
            )

        filterChain.doFilter(request, response)
    }
}
