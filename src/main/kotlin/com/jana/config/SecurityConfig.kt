package com.jana.config

import jakarta.servlet.http.HttpServletResponse
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

/**
 * Purely infrastructure security configuration.
 * Does NOT reference any entity, repository, or domain class.
 * Teacher-only endpoints are secured via @PreAuthorize("hasRole('TEACHER')") in controllers.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig(
    private val jwtAuthFilter: JwtAuthFilter,
    private val corsProperties: CorsProperties,
) {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .cors { it.configurationSource(corsConfigurationSource()) }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }

            // ── 401 (not redirect) when no valid token is provided ────────
            .exceptionHandling { ex ->
                // No authentication at all → 401
                ex.authenticationEntryPoint { _, response, _ ->
                    response.contentType = "application/json"
                    response.status = HttpServletResponse.SC_UNAUTHORIZED
                    response.writer.write(
                        """{"code":"UNAUTHORIZED","message":"Authentication required. Please log in."}"""
                    )
                }
                // Authenticated but lacks permission → 403
                ex.accessDeniedHandler { _, response, _ ->
                    response.contentType = "application/json"
                    response.status = HttpServletResponse.SC_FORBIDDEN
                    response.writer.write(
                        """{"code":"FORBIDDEN","message":"You do not have permission to access this resource."}"""
                    )
                }
            }

            .authorizeHttpRequests { auth ->
                auth
                    // ── Preflight (OPTIONS) always allowed ─────────────────
                    .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                    // ── Public endpoints ───────────────────────────────────
                    // Auth
                    .requestMatchers(HttpMethod.POST, "/api/v1/auth/**").permitAll()
                    // Teacher catalogue (read-only GET — write and /me/** are secured via @PreAuthorize)
                    .requestMatchers(HttpMethod.GET, "/api/v1/teachers/**").permitAll()
                    // Subjects
                    .requestMatchers(HttpMethod.GET, "/api/v1/subjects/**").permitAll()
                    // Lessons (read-only browse)
                    .requestMatchers(HttpMethod.GET, "/api/v1/lessons").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/v1/lessons/{id}").permitAll()
                    // Subscription plans (read-only)
                    .requestMatchers(HttpMethod.GET, "/api/v1/subscription-plans/**").permitAll()
                    // Teacher branding (public read)
                    .requestMatchers(HttpMethod.GET, "/api/v1/branding/**").permitAll()
                    // API docs / Swagger
                    .requestMatchers("/docs/**", "/v3/api-docs/**", "/swagger-ui/**").permitAll()
                    // Uploaded files
                    .requestMatchers("/files/**").permitAll()
                    // Payment webhooks
                    .requestMatchers(HttpMethod.POST, "/api/v1/payments/webhooks/**").permitAll()
                    // Mock payment callback (dev profile only, but security rule is harmless in prod)
                    .requestMatchers(HttpMethod.GET, "/api/v1/payments/mock-callback").permitAll()
                    // Zoom webhooks
                    .requestMatchers(HttpMethod.POST, "/api/v1/zoom/webhooks").permitAll()
                    // Actuator health
                    .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()

                    // ── Admin-only paths ───────────────────────────────────
                    .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")

                    // ── Parent-only paths ──────────────────────────────────
                    .requestMatchers("/api/v1/parents/**").hasAnyRole("PARENT", "ADMIN")

                    // ── Everything else requires a valid JWT ───────────────
                    .anyRequest().authenticated()
            }
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter::class.java)

        return http.build()
    }

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val config = CorsConfiguration().apply {
            // Allowed origins are driven by jana.cors.allowed-origins in application.yml.
            // Set to ["*"] in dev; restrict to actual frontend domains in production.
            allowedOriginPatterns = corsProperties.allowedOrigins
            allowedMethods        = listOf("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
            allowedHeaders        = listOf("*")
            exposedHeaders        = listOf("Authorization", "Content-Type")
            allowCredentials      = true
            maxAge                = 3600L   // cache preflight for 1 hour
        }
        val source = UrlBasedCorsConfigurationSource()
        source.registerCorsConfiguration("/**", config)
        return source
    }
}
