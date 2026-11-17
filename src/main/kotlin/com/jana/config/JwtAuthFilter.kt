package com.jana.config

import io.jsonwebtoken.ExpiredJwtException
import io.jsonwebtoken.JwtException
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
 *
 * Token parsing distinguishes between expired tokens (TOKEN_EXPIRED) and
 * tampered / malformed tokens (TOKEN_INVALID) so clients can act accordingly.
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

        // Parse claims, distinguishing expiry from signature/format failures
        val claims = try {
            jwtService.parseClaims(token)
        } catch (ex: ExpiredJwtException) {
            log.warn("Expired JWT for [${request.method}] ${request.requestURI}")
            response.contentType = "application/json"
            response.status = HttpServletResponse.SC_UNAUTHORIZED
            response.writer.write(
                """{"code":"TOKEN_EXPIRED","message":"Access token expired. Call POST /api/v1/auth/refresh with your refreshToken."}"""
            )
            return
        } catch (ex: JwtException) {
            log.warn("Invalid JWT for [${request.method}] ${request.requestURI}: ${ex.message}")
            response.contentType = "application/json"
            response.status = HttpServletResponse.SC_UNAUTHORIZED
            response.writer.write(
                """{"code":"TOKEN_INVALID","message":"Invalid or malformed access token."}"""
            )
            return
        }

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
