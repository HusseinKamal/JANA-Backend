package com.jana.student

import com.jana.booking.BookingResponse
import com.jana.booking.BookingService
import com.jana.subscription.SubscriptionResponse
import com.jana.subscription.SubscriptionService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/students")
@Tag(name = "Students")
class StudentController(
    private val studentService: StudentService,
    private val bookingService: BookingService,
    private val subscriptionService: SubscriptionService
) {

    @Operation(summary = "Get the authenticated student's profile")
    @GetMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    fun getMyProfile(auth: Authentication): ResponseEntity<StudentProfileResponse> =
        ResponseEntity.ok(studentService.getMyProfile(auth.userId()))

    @Operation(summary = "Update the authenticated student's profile")
    @PutMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    fun updateMyProfile(
        auth: Authentication,
        @Valid @RequestBody request: UpdateStudentProfileRequest
    ): ResponseEntity<StudentProfileResponse> =
        ResponseEntity.ok(studentService.updateMyProfile(auth.userId(), request))

    @Operation(summary = "Get all bookings for the authenticated student (paginated)")
    @GetMapping("/me/bookings")
    @PreAuthorize("hasRole('STUDENT')")
    fun getMyBookings(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<BookingResponse>> =
        ResponseEntity.ok(bookingService.getMyBookings(auth.userId(), PageRequest.of(page, size)))

    @Operation(summary = "Get upcoming confirmed lessons for the authenticated student (paginated)")
    @GetMapping("/me/lessons")
    @PreAuthorize("hasRole('STUDENT')")
    fun getUpcomingLessons(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<BookingResponse>> =
        ResponseEntity.ok(bookingService.getUpcomingLessons(auth.userId(), PageRequest.of(page, size)))

    @Operation(summary = "Get the authenticated student's active subscription")
    @GetMapping("/me/subscriptions")
    @PreAuthorize("hasRole('STUDENT')")
    fun getMySubscription(auth: Authentication): ResponseEntity<SubscriptionResponse?> =
        ResponseEntity.ok(subscriptionService.getMySubscription(auth.userId()))
}
