package com.jana.payout

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/teachers/me")
@Tag(name = "Teacher Earnings")
class PayoutController(
    private val payoutService: PayoutService
) {

    @Operation(summary = "Get the authenticated teacher's earnings summary")
    @GetMapping("/earnings")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyEarningsSummary(auth: Authentication): ResponseEntity<EarningsSummaryResponse> =
        ResponseEntity.ok(payoutService.getEarningsSummary(auth.userId()))

    @Operation(summary = "Get the authenticated teacher's per-lesson earnings (paginated)")
    @GetMapping("/earnings/lessons")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyLessonEarnings(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<LessonEarningsResponse>> =
        ResponseEntity.ok(
            payoutService.getLessonEarnings(
                auth.userId(),
                PageRequest.of(page, size, Sort.by("endAt").descending())
            )
        )

    @Operation(summary = "Get the authenticated teacher's payout history (paginated)")
    @GetMapping("/payouts")
    @PreAuthorize("hasRole('TEACHER')")
    fun getMyPayouts(
        auth: Authentication,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<PayoutResponse>> =
        ResponseEntity.ok(
            payoutService.getMyPayouts(
                auth.userId(),
                PageRequest.of(page, size)
            )
        )
}
