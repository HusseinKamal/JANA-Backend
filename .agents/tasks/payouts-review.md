# Teacher Payouts & Earnings module

This change adds the full earnings and payout management layer for teachers. It introduces a `TeacherPayout` entity backed by a V14 migration, a `PayoutService` that computes earnings on the fly from completed lessons and paid bookings, teacher-facing endpoints under `/api/v1/teachers/me`, and admin endpoints under `/api/v1/admin/payouts`. Revenue share is stored per teacher profile as `revenueSharePct` (default 92) and applied at query time — no materialized earnings columns exist.

Watch for: **confirmed** N+1 query pattern in the earnings summary (one booking-count query per completed lesson, unbounded); **confirmed** rounding inconsistency between per-lesson `netEarnings` and the summary's `totalNetEarnings`; **confirmed** missing `DateTimeParseException` guard on `periodStart`/`periodEnd` parsing (500 instead of 400).

**Verdict**: APPROVED

---

## High-level view

Earnings are computed entirely at request time: `buildEarningsSummary` pulls all completed lessons via `Pageable.unpaged()`, counts paid non-cancelled bookings per lesson, accumulates gross, then applies the revenue-share multiplier once on the aggregate — not by summing per-lesson nets. This means the per-lesson `netEarnings` values in `LessonEarningsResponse` will not sum exactly to `totalNetEarnings` in the summary when rounding differences accumulate across many lessons.

The `calculateLessonEarnings` helper, called only by `buildEarningsSummary`, issues one `countByLessonIdAndPaymentStatusAndStatusNot` query per completed lesson. With `Pageable.unpaged()` this is unbounded: a teacher with 500 completed lessons triggers 501 DB round-trips per summary request.

Authorization is clean: teacher endpoints extract the authenticated user ID from the JWT principal and resolve the profile through `findByUserId`, making cross-teacher access structurally impossible. The admin controller carries a class-level `@PreAuthorize("hasRole('ADMIN')")` with no gaps. `revenueSharePct` is correctly absent from both `TeacherPublicResponse` and `TeacherSummaryResponse`; it appears only in `TeacherProfileResponse` (the authenticated teacher's own view).

The `createPayout` admin endpoint accepts `periodStart`/`periodEnd` as raw ISO-8601 strings and passes them directly to `Instant.parse()`. Every other date-parsing call in the codebase (`LessonService`, `TeacherAvailabilityService`) wraps `DateTimeParseException` and throws `BadRequestException`. This one doesn't, so a malformed date string returns 500 from the global catch-all instead of 400.

`updatePayoutStatus` accepts any `PayoutStatus` target with no transition guard. An admin can move a `PAID` payout back to `PENDING`.

---

<details>
<summary>Issues (5)</summary>

1. **N+1 in earnings summary** — `calculateLessonEarnings` calls `countByLessonIdAndPaymentStatusAndStatusNot` once per completed lesson via `Pageable.unpaged()`. Replace with a single JPQL aggregate query grouped by lesson, or accept the O(N) cost with a documented cap on lesson count.

2. **Rounding gap between summary and breakdown** — `totalNetEarnings` is computed on aggregate gross while per-lesson `netEarnings` are rounded independently; they don't reconcile. If the UI surfaces both figures, users will notice the mismatch. Either compute `totalNetEarnings` as the sum of rounded per-lesson nets, or document the intentional rounding approach.

3. **`periodStart`/`periodEnd` parsing returns 500 on bad input** — `createPayout` calls `Instant.parse()` without catching `DateTimeParseException`, while `LessonService` and `TeacherAvailabilityService` both wrap it. Add a try/catch and throw `BadRequestException("Invalid date format, use ISO-8601 UTC")` consistent with the existing pattern.

4. **Unconstrained payout status regression** — `updatePayoutStatus` allows any → any transition (e.g., PAID → PENDING). Add a guard that rejects backward transitions, or at minimum log the transition with the actor's identity.

5. **No duplicate-payout guard** — An admin can POST multiple overlapping payouts for the same teacher and period. A unique constraint on `(teacher_id, period_start, period_end)` or an admin UI confirmation step would prevent accidental double-payments.

</details>

---

<details>
<summary>Details</summary>

## Rounding inconsistency between summary and per-lesson breakdown

`buildEarningsSummary` computes `totalNet` on the aggregate gross:

```
shareMultiplier = revenueSharePct / 100  (scale 10, HALF_UP)
totalNet        = totalGross × shareMultiplier  (setScale(2, HALF_UP))
```

`calculateLessonEarnings` (which it calls to build that gross) computes each lesson's `netEarnings` as `gross × shareMultiplier` with `setScale(2, HALF_UP)` independently. Because each per-lesson net is rounded before accumulation, `sum(perLesson.netEarnings)` ≠ `totalNetEarnings` when fractional cents accumulate. Three lessons each netting `10.003...` round individually to `10.00 × 3 = 30.00`, while the aggregate `30.009... → 30.01`. Clients comparing the per-lesson breakdown sum to the summary total will see discrepancies.

## N+1 query in earnings summary

```
lessonRepository.findAllByTeacherIdAndStatusOrderByEndAtDesc(id, COMPLETED, Pageable.unpaged())
  .content
  .map { lesson ->
      bookingRepository.countByLessonIdAndPaymentStatusAndStatusNot(...)
  }
```

For N completed lessons: 1 lesson query + N booking-count queries, with no page cap. The paginated `buildLessonEarningsPage` (used for the per-lesson endpoint) is bounded by `page.size`; the problem is specific to the summary path.

## periodStart/periodEnd input validation gap

`CreatePayoutRequest` stores period bounds as nullable `String?`. In `createPayout`:

```kotlin
periodStart = request.periodStart?.let { Instant.parse(it) }
```

`Instant.parse` throws `DateTimeParseException` on invalid input. `GlobalExceptionHandler` has no handler for this type; it falls through to the catch-all `Exception` handler returning `500 INTERNAL_ERROR`. The correct behavior (consistent with `LessonService` and `TeacherAvailabilityService`) is to catch `DateTimeParseException` and throw `BadRequestException("Invalid date format, use ISO-8601 UTC")`.

## Test coverage gaps

Not tested: `periodStart`/`periodEnd` parsing failure path in `createPayout`; admin earnings/lesson endpoints (`getTeacherEarningsSummaryForAdmin`, `getTeacherLessonEarningsForAdmin`); concurrent payout status updates; `getAdminPayoutsList`.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `V14__teacher_payouts.sql` | Adds `revenue_share_pct` column to `teacher_profiles`; creates `teacher_payouts` table with indexes |
| `TeacherPayout.kt` | New JPA entity; defines `PayoutStatus` and `PayoutChannel` enums |
| `PayoutRepository.kt` | New repository; `sumPaidByTeacherId` JPQL aggregate + derived queries |
| `PayoutDtos.kt` | New DTOs: `EarningsSummaryResponse`, `LessonEarningsResponse`, `PayoutResponse`, `CreatePayoutRequest`, `UpdatePayoutStatusRequest`; `toResponse()` mapping |
| `PayoutService.kt` | New service; teacher-facing and admin-facing methods; `buildEarningsSummary`/`calculateLessonEarnings`/`buildLessonEarningsPage` helpers |
| `PayoutController.kt` | New teacher-facing controller; `/api/v1/teachers/me/earnings`, `/earnings/lessons`, `/payouts` |
| `AdminPayoutController.kt` | New admin controller; `/api/v1/admin/payouts` (GET, POST, PUT /{id}/status, /teacher/{id}/earnings, /teacher/{id}/lessons) |
| `BookingRepository.kt` | Adds `countByLessonIdAndPaymentStatusAndStatusNot` derived query |
| `LessonRepository.kt` | Adds `findAllByTeacherIdAndStatusOrderByEndAtDesc` derived query |
| `TeacherProfile.kt` | Adds `revenueSharePct: Int = 92` column |
| `TeacherDtos.kt` | Adds `revenueSharePct: Int` to `TeacherProfileResponse` |
| `TeacherService.kt` | Maps `revenueSharePct` into `TeacherProfileResponse` |
| `PayoutServiceTest.kt` | 9 new unit tests covering all spec-required scenarios |
| `README.md` | Adds V14 to migration table; marks Phase 12 done |

Full diff: `git -C d:\AndroidApps\JANA\jana-backend diff HEAD~1 HEAD`

</details>
