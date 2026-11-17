package com.jana.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Contact
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.info.License
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import io.swagger.v3.oas.models.servers.Server
import io.swagger.v3.oas.models.tags.Tag
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    @Bean
    fun openAPI(): OpenAPI = OpenAPI()

        // ── API info ──────────────────────────────────────────────
        .info(
            Info()
                .title("JANA API")
                .version("1.0.0")
                .description(
                    """
                    **JANA** — Live online learning platform backend.
                    
                    ## Overview
                    JANA connects students with teachers through scheduled live lessons.
                    It is NOT a traditional recorded-course or LMS platform; the primary focus 
                    is live lessons, teacher-student interaction, subscriptions, and personalized 
                    AI learning assistance.
                    
                    ## Authentication
                    Most endpoints require a **Bearer JWT token**.
                    1. Call `POST /api/v1/auth/login` (or `/api/v1/auth/register`)
                    2. Copy the `accessToken` from the response
                    3. Click **Authorize** (🔒) and enter: `Bearer <your_token>`
                    
                    ## Token Expiry
                    Access tokens expire after **15 minutes** (production). Use `POST /api/v1/auth/refresh` to get a new one.
                    
                    ## Base URL
                    - Local: `http://localhost:8080`
                    - Emulator: `http://10.0.2.2:8080`
                    """.trimIndent()
                )
                .contact(
                    Contact()
                        .name("JANA Team")
                        .email("dev@jana.com")
                )
                .license(
                    License()
                        .name("Private")
                )
        )

        // ── Servers ───────────────────────────────────────────────
        .addServersItem(Server().url("http://localhost:8080").description("Local dev"))
        .addServersItem(Server().url("http://10.0.2.2:8080").description("Android Emulator"))

        // ── JWT Bearer security scheme ────────────────────────────
        .components(
            Components().addSecuritySchemes(
                "bearerAuth",
                SecurityScheme()
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("bearer")
                    .bearerFormat("JWT")
                    .description("Enter your access token (without 'Bearer ' prefix)")
            )
        )
        .addSecurityItem(SecurityRequirement().addList("bearerAuth"))

        // ── Tags (groups in Swagger UI) ───────────────────────────
        .addTagsItem(Tag().name("Auth").description("Register, login, token refresh, email verification, password reset"))
        .addTagsItem(Tag().name("Students").description("Student profile — get, update"))
        .addTagsItem(Tag().name("Teachers").description("Teacher profiles, subjects, availability management"))
        .addTagsItem(Tag().name("Subjects").description("Subject catalogue — list, get, search"))
        .addTagsItem(Tag().name("Lessons").description("Live lessons — browse, detail, create, manage"))
        .addTagsItem(Tag().name("Bookings").description("Book and cancel lesson seats"))
        .addTagsItem(Tag().name("Subscriptions").description("Subscription plans and student subscription management"))
        .addTagsItem(Tag().name("Payments").description("Payments and payment webhooks"))
        .addTagsItem(Tag().name("Zoom").description("Zoom meeting creation, join URLs, and webhooks"))
        .addTagsItem(Tag().name("AI Assistant").description("Gemini-powered personalized learning assistant chat sessions"))
        .addTagsItem(Tag().name("Notifications").description("In-app notifications — list, mark read, unread count"))
        .addTagsItem(Tag().name("Reviews").description("Lesson and teacher reviews — submit, list"))
        .addTagsItem(Tag().name("Admin").description("Admin-only APIs — user management, teacher approval, analytics, platform settings. All require ADMIN role."))
        .addTagsItem(Tag().name("Upload").description("File upload — lesson materials, avatars"))
}
