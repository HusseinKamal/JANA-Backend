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
                .title("JANA Educational Platform API")
                .version("1.0.0")
                .description(
                    """
                    **JANA** — Multi-Teacher Educational & Live Tutoring Platform Backend.
                    
                    ## Overview
                    JANA is a multi-tenant educational platform supporting Student/Client, Teacher, Parent, and Admin applications.
                    It combines live Zoom tutoring, LMS recorded courses, exams & automated grading, teacher branding,
                    parent monitoring, AI learning assistance via Gemini, real-time messaging, and multi-gateway payments.
                    
                    ## Role-Based Access
                    - **STUDENT** — Access student portal, live lessons, LMS courses, exams, AI assistant, and messaging.
                    - **TEACHER** — Manage schedule, live tutoring, custom branding, course content, exam banks, student feedback, and payouts.
                    - **PARENT** — Monitor linked children's learning progress, upcoming lessons, course purchases, exam scores, and teacher feedback.
                    - **ADMIN** — Full platform administration, teacher verification, review moderation, subject catalogue, payout processing, and audit logs.
                    
                    ## Authentication
                    Most endpoints require a **Bearer JWT token**.
                    1. Call `POST /api/v1/auth/login` (or `/api/v1/auth/register`)
                    2. Copy the `accessToken` from the response
                    3. Click **Authorize** (🔒) and enter: `<your_token>` (without 'Bearer ' prefix)
                    
                    ## Base URLs
                    - Local Dev: `http://localhost:8080`
                    - Android Emulator: `http://10.0.2.2:8080`
                    """.trimIndent()
                )
                .contact(
                    Contact()
                        .name("JANA Development Team")
                        .email("dev@jana.com")
                )
                .license(
                    License()
                        .name("Private")
                )
        )

        // ── Servers ───────────────────────────────────────────────
        .addServersItem(Server().url("http://localhost:8080").description("Local Development Server"))
        .addServersItem(Server().url("http://10.0.2.2:8080").description("Android Emulator Server"))

        // ── JWT Bearer security scheme ────────────────────────────
        .components(
            Components().addSecuritySchemes(
                "bearerAuth",
                SecurityScheme()
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("bearer")
                    .bearerFormat("JWT")
                    .description("Enter your JWT access token (without 'Bearer ' prefix)")
            )
        )
        .addSecurityItem(SecurityRequirement().addList("bearerAuth"))

        // ── Tags (groups in Swagger UI) ───────────────────────────
        .addTagsItem(Tag().name("Auth").description("Register, login, Google OAuth, token refresh, email verification, password reset"))
        .addTagsItem(Tag().name("Students").description("Student profile and personal dashboard"))
        .addTagsItem(Tag().name("Teachers").description("Teacher profiles, availability, and scheduling"))
        .addTagsItem(Tag().name("Parents").description("Parent portal for monitoring linked children's learning, exam scores, and feedback"))
        .addTagsItem(Tag().name("Branding").description("Teacher custom tenant branding (subdomains, themes, logos)"))
        .addTagsItem(Tag().name("Enrollment").description("Student-teacher roster and enrollment isolation"))
        .addTagsItem(Tag().name("Courses").description("Recorded LMS courses, units, video streaming, downloadable files, and course purchases"))
        .addTagsItem(Tag().name("Exams").description("Exam banks, questions, student attempts, and automated grading"))
        .addTagsItem(Tag().name("Subjects").description("Subject catalogue — list, search, details"))
        .addTagsItem(Tag().name("Lessons").description("Live Zoom tutoring sessions — creation, booking, and management"))
        .addTagsItem(Tag().name("Bookings").description("Seat reservations and booking lifecycle for live lessons"))
        .addTagsItem(Tag().name("Subscriptions").description("Teacher-scoped subscription plans, active subscriptions, and credit ledger"))
        .addTagsItem(Tag().name("Payments").description("Payment transactions, checkout sessions, and webhook processing"))
        .addTagsItem(Tag().name("Payment Gateways").description("Admin management of real and mock payment gateway configurations"))
        .addTagsItem(Tag().name("Payouts").description("Teacher earnings calculation and payout request processing"))
        .addTagsItem(Tag().name("Zoom").description("Zoom Server-to-Server OAuth, meeting creation, encrypted SDK start URLs, and webhooks"))
        .addTagsItem(Tag().name("AI Assistant").description("Gemini-powered educational assistant, chat conversations, and daily rate limits"))
        .addTagsItem(Tag().name("Messaging").description("Direct student-teacher messaging and real-time WebSocket chat"))
        .addTagsItem(Tag().name("Notifications").description("In-app notifications and Firebase Cloud Messaging (FCM) push alerts"))
        .addTagsItem(Tag().name("Reviews").description("Student ratings & reviews for teachers"))
        .addTagsItem(Tag().name("Feedback").description("Teacher-to-student private and public performance feedback"))
        .addTagsItem(Tag().name("Admin").description("Admin portal — user management, permission system, payout approvals, review moderation"))
        .addTagsItem(Tag().name("Upload").description("File storage and uploads — avatars, lesson materials, recorded videos"))
        .addTagsItem(Tag().name("Audit Logs").description("Immutable audit trail for security and regulatory compliance"))
}
