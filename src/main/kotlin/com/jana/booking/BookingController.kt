package com.jana.booking

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/bookings")
@Tag(name = "Bookings")
class BookingController(private val bookingService: BookingService) {

    @Operation(summary = "Book a lesson (authenticated user)")
    @PostMapping
    fun bookLesson(
        auth: Authentication,
        @Valid @RequestBody req: CreateBookingRequest
    ): ResponseEntity<BookingResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(bookingService.bookLesson(auth.userId(), req))

    @Operation(summary = "Get a booking by ID (student who booked or the lesson's teacher)")
    @GetMapping("/{id}")
    fun getBooking(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<BookingResponse> =
        ResponseEntity.ok(bookingService.getBooking(id, auth.userId()))

    @Operation(summary = "Get the authenticated user's bookings (paginated)")
    @GetMapping("/me")
    fun getMyBookings(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<BookingResponse>> =
        ResponseEntity.ok(bookingService.getMyBookings(auth.userId(), PageRequest.of(page, size)))

    @Operation(summary = "Cancel a confirmed booking (student only)")
    @PostMapping("/{id}/cancel")
    fun cancelBooking(
        @PathVariable id: UUID,
        auth: Authentication
    ): ResponseEntity<BookingResponse> =
        ResponseEntity.ok(bookingService.cancelBooking(auth.userId(), id))
}
