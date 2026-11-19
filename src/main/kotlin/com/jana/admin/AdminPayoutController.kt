package com.jana.admin

import com.jana.payout.CreatePayoutRequest
import com.jana.payout.EarningsSummaryResponse
import com.jana.payout.LessonEarningsResponse
import com.jana.payout.PayoutResponse
import com.jana.payout.PayoutService
import com.jana.payout.UpdatePayoutStatusRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private fun Authentication.userId() = UUID.fromString(principal as String)

@RestController
@RequestMapping("/api/v1/admin/payouts")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
class AdminPayoutController(
    private val payoutService: PayoutService
) {

    @Operation(summary = "List all payouts (paginated)")
    @GetMapping
    fun listPayouts(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<PayoutResponse>> =
        ResponseEntity.ok(
            payoutService.getAdminPayoutsList(
                PageRequest.of(page, size)
            )
        )

    @Operation(summary = "Create a manual payout for a teacher")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun createPayout(
        auth: Authentication,
        @Valid @RequestBody request: CreatePayoutRequest
    ): ResponseEntity<PayoutResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(payoutService.createPayout(request, auth.userId()))

    @Operation(summary = "Update the status of a payout")
    @PutMapping("/{id}/status")
    fun updatePayoutStatus(
        auth: Authentication,
        @PathVariable id: UUID,
        @Valid @RequestBody request: UpdatePayoutStatusRequest
    ): ResponseEntity<PayoutResponse> =
        ResponseEntity.ok(payoutService.updatePayoutStatus(id, request, auth.userId()))

    @Operation(summary = "Get earnings summary for a specific teacher (by profile ID)")
    @GetMapping("/teacher/{teacherProfileId}/earnings")
    fun getTeacherEarnings(@PathVariable teacherProfileId: UUID): ResponseEntity<EarningsSummaryResponse> =
        ResponseEntity.ok(payoutService.getTeacherEarningsSummaryForAdmin(teacherProfileId))

    @Operation(summary = "Get per-lesson earnings for a specific teacher (by profile ID, paginated)")
    @GetMapping("/teacher/{teacherProfileId}/lessons")
    fun getTeacherLessonEarnings(
        @PathVariable teacherProfileId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<LessonEarningsResponse>> =
        ResponseEntity.ok(
            payoutService.getTeacherLessonEarningsForAdmin(
                teacherProfileId,
                PageRequest.of(page, size, Sort.by("endAt").descending())
            )
        )
}
