# Phase 6 – Verification Record

## Iteration 2 (review-fix pass)

### Commands run

```
cd d:\AndroidApps\JANA\jana-backend
.\gradlew.bat compileKotlin --no-daemon
.\gradlew.bat test --no-daemon
```

### compileKotlin result

**BUILD SUCCESSFUL** — 0 errors, 0 warnings that affect compilation.

### test result

| Total | Passed | Failed | Skipped |
|-------|--------|--------|---------|
| 76    | 75     | 1      | 2       |

**Failing test**: `AuthIntegrationTest > initializationError`  
**Cause**: `org.testcontainers.containers.ContainerFetchException` → Docker not available in this environment.  
**Disposition**: Docker-dependent test failure — explicitly acceptable per the phase plan.

All unit tests pass, including:
- `PaymentServiceTest` (7/7)
- `SubscriptionServiceTest` (5/5)
- `BookingServiceEntitlementTest` (6/6)
- `BookingServiceTest`, `LessonServiceTest`, `TeacherServiceTest`, `SubjectServiceTest`, `ZoomServiceTest`, etc.

---

## Review findings fixed (iteration 2)

### Finding 1 — Webhook partial-failure permanently blocks retries

**Root cause**: `existsByProviderAndEventId` returned `true` for rows with `processed=false`,
so any outer-transaction rollback after the REQUIRES_NEW INSERT left a permanent duplicate-block.

**Fix**:
- Removed `existsByProviderAndEventId` from `WebhookEventRepository`.
- Added `existsByProviderAndEventIdAndProcessed(provider, eventId, processed)`.
- Updated `PaymentService.handleWebhook` to call
  `existsByProviderAndEventIdAndProcessed(providerName, parsed.eventId, true)`.
- Updated `PaymentServiceTest` mocks (tests 3, 4, 5, 6) to reference the new method.

**Files changed**:
- `src/main/kotlin/com/jana/payment/PaymentRepository.kt`
- `src/main/kotlin/com/jana/payment/PaymentService.kt`
- `src/test/kotlin/com/jana/payment/PaymentServiceTest.kt`

---

### Finding 2 — `payment.refunded` webhook event unhandled

**Root cause**: The `when` block had no `"payment.refunded"` branch; provider-initiated refunds
hit `else`, logged a message, and left `payment.status` unchanged.

**Fix**: Added a `"payment.refunded"` branch that sets `payment.status = PaymentStatus.REFUNDED`,
saves the payment, and logs a note that manual admin review of subscription credits is required.
Full automatic subscription cancellation deferred to a future billing phase.

**Files changed**:
- `src/main/kotlin/com/jana/payment/PaymentService.kt`

---

### Finding 3 — `activateSubscription` double-activation guard is application-level only

**Root cause**: The `findActiveByStudentId` guard and subsequent `save` in `SubscriptionService`
are not atomic at the DB level; two concurrent activations could both pass before either commits.

**Fix**: Added `V7__active_subscription_unique_index.sql` with:
```sql
CREATE UNIQUE INDEX uq_active_student_plan
    ON student_subscriptions (student_id, plan_id)
    WHERE status = 'ACTIVE';
```
This makes the constraint DB-enforced. Only `ACTIVE` rows are covered so expired/cancelled
subscriptions do not block re-purchase of the same plan.

**Files changed**:
- `src/main/resources/db/migration/V7__active_subscription_unique_index.sql` (new)

---

## Iteration 1 (original implementation)

### Commands run

```
cd d:\AndroidApps\JANA\jana-backend
.\gradlew.bat compileKotlin --no-daemon
.\gradlew.bat test --no-daemon
```

### compileKotlin result

**BUILD SUCCESSFUL**

### test result

76 tests, 1 Docker-dependent failure (`AuthIntegrationTest`), 75 passed, 2 skipped.
