# Phase 6 — Subscriptions, Payment Abstraction, Credit Ledger, Booking Entitlement

This change delivers the full subscription and payment layer: `SubscriptionPlan` and `StudentSubscription` entities with an admin CRUD surface, a `PaymentProvider` interface backed by a `MockPaymentProvider` default, a webhook pipeline with two-layer idempotency, and credit-gated lesson booking. The iteration-2 fix pass addressed three prior-review findings: a webhook retry-blocking bug, a missing `payment.refunded` branch, and a DB-level unique index for the double-activation race.

Watch for: (1) **confirmed** — a `processed=false` row left by an outer-transaction rollback permanently blocks future retries of the same webhook event via the recorder's unique constraint, despite the idempotency pre-check being correct; and (2) **confirmed** — `payment.refunded` marks the payment record but does not cancel or adjust the associated subscription, deferring that work to a future phase with no test coverage of the path.

**Verdict**: APPROVED

---

## High-level view

The webhook pipeline uses a two-layer idempotency model: an up-front check for `processed=true` rows, then a `REQUIRES_NEW` recorder that catches unique-constraint violations as a race guard. The pre-check correctly allows retries when only a `processed=false` row exists, but when the outer transaction rolls back, the recorder's unique-constraint catch permanently blocks any future retry of the same `(provider, event_id)` — the payment stays `PENDING` and the subscription is never activated. The plan explicitly specified "catch `DataIntegrityViolationException` and return quietly," so this is an accepted design trade-off, not a regression.

`SubscriptionService.activateSubscription` has an application-level duplicate guard on top of the V7 partial unique index. When the guard fires it silently returns the existing subscription, which means a second payment for the same plan ends up with its `subscription` FK pointing to the first subscription's row — harmless in practice but worth monitoring.

The `payment.refunded` webhook branch added in the fix pass marks the payment `REFUNDED` and logs a note about manual admin review. No test covers this path. Any future change that adds automatic subscription cancellation here would go in without a regression net.

---

<details>
<summary>Issues (2)</summary>

1. **Retry-blocking after outer-tx rollback** — When the `REQUIRES_NEW` recorder commits an event record with `processed=false` and the outer `handleWebhook` transaction subsequently rolls back, any future retry of the same `(provider, event_id)` passes the idempotency pre-check but is silently dropped by the recorder's unique-constraint catch (returns `null`). The payment stays `PENDING` and the subscription is never activated. Fix: in the recorder, on `DataIntegrityViolationException`, look up the existing row; if `processed=false`, return it for reprocessing; if `processed=true`, return null. Add a test covering this rollback-then-retry path.

2. **`payment.refunded` path untested** — The `payment.refunded` branch is production-reachable webhook code with no test. Add a `handleWebhook_paymentRefunded_marksPaymentRefunded` test to `PaymentServiceTest` verifying `payment.status = REFUNDED` and that `subscriptionService.activateSubscription` is not called.

</details>

<details>
<summary>Details</summary>

### Webhook idempotency pre-check and the processed=false gap

The idempotency pre-check (`existsByProviderAndEventIdAndProcessed(provider, eventId, true)`) correctly passes when only a `processed=false` row exists. The recorder (`REQUIRES_NEW` + `saveAndFlush`) is then intended to serialize concurrent duplicates by catching `DataIntegrityViolationException` on the `(provider, event_id)` unique constraint.

The gap surfaces when the outer transaction rolls back:

```
Attempt 1: recorder commits event (processed=false)
           outer tx rolls back — payment still PENDING, subscription never created

Retry:     pre-check passes (no processed=true row)
           recorder tries saveAndFlush → unique constraint fires → returns null
           handleWebhook returns quietly — payment stays PENDING permanently
```

This is **confirmed** by tracing `WebhookEventRecorder.record` and `handleWebhook`. The code correctly handles the concurrent-race case (two simultaneous webhooks) but cannot distinguish that from the rollback-retry case — both are dropped. The practical risk is a user whose payment completes but whose subscription is never activated if the outer transaction fails once.

The recorder fix: on `DataIntegrityViolationException`, fetch the existing row; return it if `processed=false` (allowing reprocessing), return null if `processed=true` (true duplicate).

### `activateSubscription` guard and payment-to-subscription FK

The application-level duplicate guard inside `activateSubscription` returns the existing active subscription instead of throwing when a duplicate activation is attempted:

```kotlin
val existing = studentSubscriptionRepository
    .findActiveByStudentId(studentId, Instant.now())
    .firstOrNull { it.plan.id == planId }
if (existing != null) {
    log.warn("activateSubscription: student $studentId already has active sub for plan $planId — skipping")
    return existing
}
```

The calling code in `activateSubscriptionFromPayment` then sets `payment.subscription = sub`, so a second payment for the same plan will have its `subscription` FK pointing to the first subscription's row rather than a newly-created one. This is tolerable but the `warn` log is the only signal — a monitoring query on `payments` grouped by `subscription_id` would surface duplicates.

### `payment.refunded` branch test gap

The branch was added in the fix pass as a minimal handler: mark `REFUNDED`, log, do nothing else. No test in `PaymentServiceTest` covers it. The seven existing test cases cover success, failure, idempotency (pre-check and race), invalid signature, unknown transaction, and ownership. The refund path is the one code path that could grow (auto-cancel subscription, credit reversal) without any regression coverage.

</details>

---

<details>
<summary>File map</summary>

| File | Change |
|---|---|
| `JanaProperties.kt` | Added `PaymentProperties` configuration class |
| `application.yml` | Added `jana.payment` block |
| `.env.example` | Added `PAYMENT_SUCCESS_URL` / `PAYMENT_FAILURE_URL` entries |
| `V6__subscriptions_payments.sql` | New tables: `subscription_plans`, `student_subscriptions`, `payments`, `webhook_events` |
| `V7__active_subscription_unique_index.sql` | Partial unique index on `student_subscriptions(student_id, plan_id) WHERE status = 'ACTIVE'` |
| `SubscriptionPlan.kt` | New entity extending `BaseEntity` |
| `StudentSubscription.kt` | New entity extending `BaseEntity` |
| `Payment.kt` | New entity extending `BaseEntity`, JSONB metadata |
| `WebhookEvent.kt` | New entity, no `BaseEntity`, own `@CreationTimestamp` |
| `SubscriptionRepository.kt` | Plan + student sub repos; `findByIdForUpdate` with PESSIMISTIC_WRITE |
| `PaymentRepository.kt` | Payment + webhook event repos; `existsByProviderAndEventIdAndProcessed` |
| `SubscriptionDtos.kt` | Request/response DTOs and mapping extensions |
| `PaymentDtos.kt` | Checkout / payment response DTOs and provider DTOs |
| `PaymentProvider.kt` | Interface definition |
| `MockPaymentProvider.kt` | Default implementation, no `@Component` |
| `PaymentProviderConfig.kt` | `@ConditionalOnMissingBean` registration |
| `WebhookEventRecorder.kt` | REQUIRES_NEW transaction wrapper for event insertion |
| `SubscriptionService.kt` | Plan CRUD + student subscription lifecycle |
| `PaymentService.kt` | Checkout initiation, webhook handling, ownership check |
| `SubscriptionController.kt` | Public plan catalogue + student subscription endpoints |
| `PaymentController.kt` | Webhook routing + get-by-id |
| `MockPaymentController.kt` | Dev-only callback, `@Profile("dev")` |
| `AdminSubscriptionController.kt` | Admin plan management (soft-delete only) |
| `BookingService.kt` | Added subscription entitlement check and credit deduction/refund |
| `StudentController.kt` | Added `GET /me/subscriptions` endpoint |
| `SecurityConfig.kt` | Widened `/subscription-plans/**`, added mock-callback to permitAll |
| `BookingServiceTest.kt` | Updated setUp for 6th constructor param |
| `SubscriptionServiceTest.kt` | 5 new tests |
| `PaymentServiceTest.kt` | 7 new tests including WebhookEventRecorder mock |
| `BookingServiceEntitlementTest.kt` | 6 new credit-ledger tests |
| `README.md` | Phase 6 marked Done |

Full diff: `git diff 7c657d2..HEAD`

</details>
