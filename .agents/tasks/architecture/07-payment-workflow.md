# Jana Backend – Payment Workflow

> Cross-references: [03-database-erd.md](03-database-erd.md) · [04-api-endpoints.md](04-api-endpoints.md) · [05-auth-and-authorization.md](05-auth-and-authorization.md) · [06-multi-teacher-isolation.md](06-multi-teacher-isolation.md)

Claims marked **EXISTING** are verified from source files in `src/main/kotlin/com/jana/payment/` and Flyway migrations V1–V15. Claims marked **PROPOSED** or **NEW** are design decisions that do not yet exist in the codebase and require implementation.

---

## 1. Status Legend

| Label | Meaning |
|---|---|
| **EXISTING** | Implemented and verified from source. |
| **MODIFIED** | Exists but requires a Flyway migration or code change. |
| **PROPOSED** | Designed here; not yet implemented. |
| **NEW** | Does not exist; full implementation required. |

---

## 2. Gateway Abstraction Design

### 2.1 PaymentProvider Interface — EXISTING

The core abstraction is already in place at `com.jana.payment.PaymentProvider`:

```kotlin
interface PaymentProvider {
    val providerName: String
    fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult
    fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult?
}
```

- `initiatePayment` creates a checkout session and returns a redirect URL and a provider-side transaction ID.
- `verifyAndParseWebhook` performs signature verification and parses the event body. Returns `null` on invalid signature.

### 2.2 MockPaymentProvider — EXISTING

`MockPaymentProvider` is the only concrete implementation in `com.jana.payment.MockPaymentProvider`:
- `providerName = "MOCK"`.
- Generates a fake `checkoutUrl = http://localhost:8080/api/v1/payments/mock-callback?paymentId={id}`.
- `verifyAndParseWebhook` parses a JSON body matching the internal `WebhookParseResult` structure directly (no HMAC).

The mock provider is registered via `PaymentProviderConfig` (EXISTING). To replace it with a real gateway, provide an alternative `@Bean` of type `PaymentProvider`.

### 2.3 Per-Gateway Adapters — PROPOSED

Each real gateway requires its own adapter implementing `PaymentProvider`. The table below lists the adapters to be built:

| Provider | Class (proposed) | Egyptian market | Signature method |
|---|---|---|---|
| Fawry | `FawryPaymentProvider` | Yes | HMAC-SHA256 of sorted fields + apiKey |
| PayMob (Accept) | `PayMobPaymentProvider` | Yes | HMAC-SHA256 of sorted key-value pairs |
| Stripe | `StripePaymentProvider` | International | Webhook signing secret (`Stripe-Signature` header) |
| Kashier | `KashierPaymentProvider` | Yes | HMAC-SHA256 |

Each adapter must:
1. Load its credentials from the `payment_gateways.config` JSONB field (not from `application.yml`).
2. Implement HMAC signature verification inside `verifyAndParseWebhook`.
3. Normalize the gateway-specific event types to the internal values: `payment.success`, `payment.failed`, `payment.refunded`.
4. Never log credentials.

### 2.4 PaymentGateways Configuration Table — NEW (V28)

Defined in [03-database-erd.md §4 (payments section)](03-database-erd.md). Key design decisions:

| Column | Purpose |
|---|---|
| `provider_key` | Matches `PaymentProvider.providerName` (e.g., `"FAWRY"`, `"PAYMOB"`, `"MOCK"`) |
| `is_active` | Only active gateways may process new payments |
| `is_default` | Exactly one active gateway marked as default; used when student does not specify `gatewayId` |
| `config` JSONB | Provider-specific credentials. Must be stored encrypted (AES-256-GCM via the existing `jana.encryption-key`). Fields vary per provider, e.g. `{"apiKey": "...", "merchantId": "...", "secretKey": "..."}` |

**Security rule:** The `config` JSONB value must never appear in API responses. Admin endpoints return only `id`, `name`, `displayName`, `providerKey`, `isActive`, `isDefault`.

### 2.5 PaymentGatewayService — PROPOSED

```kotlin
// com.jana.payment.PaymentGatewayService (PROPOSED)
@Service
class PaymentGatewayService(
    private val gatewayRepository: PaymentGatewayRepository,
    private val encryptionService: EncryptionService,
    private val providers: Map<String, PaymentProvider>  // keyed by providerName
) {
    fun resolveProvider(gatewayId: UUID?): PaymentProvider {
        val gateway = if (gatewayId != null) {
            gatewayRepository.findById(gatewayId)
                .orElseThrow { NotFoundException("Payment gateway not found") }
                .also { if (!it.isActive) throw BadRequestException("Gateway is not active") }
        } else {
            gatewayRepository.findDefaultActive()
                ?: throw BadRequestException("No default payment gateway configured")
        }
        return providers[gateway.providerKey]
            ?: throw BadRequestException("No provider registered for '${gateway.providerKey}'")
    }
}
```

`PaymentService` calls `gatewayService.resolveProvider(gatewayId)` instead of injecting `PaymentProvider` directly. This replaces the existing single-provider injection.

---

## 3. Full Payment Lifecycle Sequence

The diagram below covers the subscription purchase path. The course purchase path follows the same flow with a different purpose value and access-grant step.

```mermaid
sequenceDiagram
    participant C as Client (Student App)
    participant API as PaymentController
    participant PS as PaymentService
    participant GS as PaymentGatewayService [PROPOSED]
    participant PP as PaymentProvider (Gateway)
    participant DB as PostgreSQL
    participant WH as POST /payments/webhooks/{provider}
    participant SS as SubscriptionService / CoursePurchaseService

    C->>API: POST /api/v1/subscriptions {planId, gatewayId?}
    API->>PS: initiateSubscriptionPayment(userId, planId, gatewayId?)
    PS->>DB: SELECT subscription_plans WHERE id=planId AND teacher_id=X AND status=ACTIVE
    Note over PS,DB: PROPOSED: plan is teacher-scoped after V20 migration
    PS->>DB: SELECT student_subscriptions conflict check (plan already active?)
    PS->>DB: INSERT payments (status=PENDING, purpose=SUBSCRIPTION)
    PS->>GS: resolveProvider(gatewayId?) [PROPOSED]
    GS-->>PS: PaymentProvider instance
    PS->>PP: initiatePayment(paymentId, amountCents, currency, successUrl, failureUrl)
    PP-->>PS: {checkoutUrl, providerTransactionId}
    PS->>DB: UPDATE payments SET provider_transaction_id=X
    PS-->>API: PaymentCheckoutResponse
    API-->>C: 201 {paymentId, checkoutUrl, amount, currency, provider}

    Note over C,PP: User is redirected to the gateway's hosted checkout page

    PP->>WH: POST /api/v1/payments/webhooks/{provider}
    Note right of WH: Permit-all in SecurityConfig; signature verified inside PaymentService
    WH->>PS: handleWebhook(provider, payload, headers)
    PS->>PP: verifyAndParseWebhook(payload, headers)
    Note over PS,PP: Returns null on invalid HMAC → logged and dropped
    PP-->>PS: WebhookParseResult {eventId, eventType, providerTransactionId}
    PS->>DB: SELECT webhook_events WHERE provider=X AND event_id=Y AND processed=true
    alt Duplicate event (already processed successfully)
        PS-->>WH: return (idempotent skip)
    else New event
        PS->>DB: INSERT webhook_events (REQUIRES_NEW transaction via WebhookEventRecorder)
        Note over PS,DB: EXISTING: unique(provider, event_id) catches races; returns null on duplicate
        PS->>DB: SELECT payments WHERE provider_transaction_id=providerTransactionId
        alt payment.success
            PS->>DB: UPDATE payments SET status=PAID
            PS->>SS: activateSubscription(userId, planId) or activateCoursePurchase(purchaseId)
            SS->>DB: INSERT student_subscriptions (status=ACTIVE) or UPDATE course_purchases (status=ACTIVE)
            PS->>DB: UPDATE payments SET subscription_id=X (or course_purchase_id=X) [PROPOSED]
            PS->>DB: UPDATE webhook_events SET processed=true, processed_at=now()
            PS-->>PS: publishEvent(PaymentSuccessfulEvent)
        else payment.failed
            PS->>DB: UPDATE payments SET status=FAILED
            PS->>DB: UPDATE webhook_events SET processed=true
            PS-->>PS: publishEvent(PaymentFailedEvent)
        else payment.refunded
            PS->>DB: UPDATE payments SET status=REFUNDED
            PS->>DB: UPDATE webhook_events SET processed=true
            Note over PS: Subscription NOT auto-cancelled; requires admin review
        end
    end
    WH-->>PP: 200 {received: true}
    Note over WH,PP: Always 200; Zoom/provider retries on non-2xx
```

---

## 4. Payment Status State Machine

### 4.1 Payment record states — EXISTING (`payments.status`)

```mermaid
stateDiagram-v2
    [*] --> PENDING : initiatePayment()
    PENDING --> PAID : webhook payment.success
    PENDING --> FAILED : webhook payment.failed\nor initiation error
    PAID --> REFUNDED : webhook payment.refunded
    FAILED --> [*]
    REFUNDED --> [*]
```

**Rules verified from `PaymentService.kt`:**
- A payment starts as `PENDING` when the checkout session is created.
- Only a webhook event transitions it out of `PENDING`.
- `PAID → REFUNDED` is allowed; `FAILED → PAID` is not.
- If a `payment.success` webhook arrives for a non-`PENDING` payment, it is logged and skipped (idempotent).
- `payment.refunded` only marks the payment record. Subscription credits are **not** automatically revoked; an admin must review (documented in source comment).

### 4.2 Subscription states — EXISTING (`student_subscriptions.status`)

```mermaid
stateDiagram-v2
    [*] --> ACTIVE : activateSubscription() on PAID webhook
    ACTIVE --> EXPIRED : scheduler detects end_at < now()
    ACTIVE --> CANCELLED : admin or student cancels
    EXPIRED --> [*]
    CANCELLED --> [*]
```

### 4.3 Course purchase states — NEW (`course_purchases.status`, V27)

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAYMENT : POST /courses/{id}/purchase
    PENDING_PAYMENT --> ACTIVE : webhook payment.success → activateCoursePurchase()
    PENDING_PAYMENT --> FAILED : webhook payment.failed
    ACTIVE --> REFUNDED : webhook payment.refunded + admin action
    FAILED --> [*]
    REFUNDED --> [*]
```

---

## 5. Webhook Signature Verification & Idempotency — EXISTING

### 5.1 Signature verification

Signature verification is delegated to each `PaymentProvider.verifyAndParseWebhook()` implementation. The contract:

- If the `headers` map does not contain the expected signature header, return `null`.
- Compute the expected HMAC using the gateway's secret (from `payment_gateways.config` JSONB).
- Use `MessageDigest.isEqual()` (constant-time comparison) to prevent timing attacks.
- Return `null` on any failure. `PaymentService.handleWebhook()` logs and returns on `null`.

The `MockPaymentProvider` performs no HMAC verification. It must never be active in production (`payment_gateways.is_active = false` for the MOCK gateway in non-dev environments).

### 5.2 Idempotency — EXISTING

`WebhookEventRecorder` (EXISTING, `com.jana.payment.WebhookEventRecorder`) handles idempotency:

1. Before processing, check: `webhook_events WHERE provider=X AND event_id=Y AND processed=true`. If found, skip silently.
2. `WebhookEventRecorder.record()` inserts the event inside a `REQUIRES_NEW` transaction using `saveAndFlush()`. This forces the INSERT immediately so the `UNIQUE(provider, event_id)` constraint violation is caught here, not deferred.
3. On `DataIntegrityViolationException` (race condition: two concurrent requests for the same event), `record()` returns `null` and `handleWebhook()` returns without processing.
4. After successful processing, `webhook_events.processed = true` and `processed_at = now()`.

This scheme tolerates:
- Gateway retries (same event delivered multiple times) — caught by step 1.
- Concurrent delivery of the same event — caught by step 3.
- Partial failure (outer transaction rolled back after inner REQUIRES_NEW committed) — the `processed=false` row is treated as a retry candidate, not as "already done".

---

## 6. Teacher-Scoped Subscriptions — MODIFIED / PROPOSED

The existing `subscription_plans` and `student_subscriptions` tables are global. The spec requires per-teacher scoping. The required migrations are V20 and V21 (defined in [03-database-erd.md §4.9 and §4.10](03-database-erd.md)).

### 6.1 After V20/V21: plan purchase flow

| Step | Service call | Description |
|---|---|---|
| 1 | `enrollmentService.requireActiveEnrollment(studentId, teacherId)` | Student must be enrolled before purchasing |
| 2 | `subscriptionPlanRepository.findByIdAndTeacherId(planId, teacherId)` | Prevents buying a plan from a teacher the student is not enrolled with |
| 3 | Conflict check | `UNIQUE(student_id, plan_id, teacher_id) WHERE status='ACTIVE'` (V21 index) |
| 4 | `payments.teacher_id = plan.teacherId` | Payment scoped to teacher for earnings attribution |
| 5 | `student_subscriptions.teacher_id = plan.teacherId` | Subscription scoped to teacher |

**teacherId derivation rule (never trust client input):** `PaymentService` resolves `teacherId` from `subscriptionPlanRepository.findById(planId).teacherId`. It never reads `teacherId` from the request body.

### 6.2 After V21: subscription access check

The existing `checkRateLimit()` in `LearningAssistantServiceImpl` calls `studentSubscriptionRepository.findActiveByStudentId(studentId, now())`. After V21 this query must accept an optional `teacherId` filter to check whether a student has an active subscription for the specific teacher context, not just any active subscription.

---

## 7. Course Purchases — NEW

### 7.1 Initiation (POST /api/v1/courses/{courseId}/purchase — NEW)

```
1. Verify student is enrolled with the course's teacher.
2. Verify course status = PUBLISHED.
3. Conflict check: SELECT course_purchases WHERE student_id=X AND course_id=Y AND status=ACTIVE.
4. INSERT course_purchases (status=PENDING_PAYMENT, teacher_id=course.teacherId, payment_id=null).
5. INSERT payments (status=PENDING, purpose=COURSE_PURCHASE, metadata={courseId, coursePurchaseId}).
6. Call PaymentProvider.initiatePayment().
7. UPDATE payments.provider_transaction_id.
8. Return {paymentId, checkoutUrl}.
```

### 7.2 Activation (webhook payment.success — PROPOSED)

```
1. Load payment.metadata["coursePurchaseId"].
2. UPDATE course_purchases SET status=ACTIVE, payment_id=payment.id.
3. UPDATE payments SET course_purchase_id=coursePurchaseId.
4. Publish CoursePurchaseActivatedEvent → FCM notification.
```

### 7.3 Access validation

Every service method returning recorded lesson or course content to a student must call:

```kotlin
// PROPOSED
fun requireCourseAccess(studentId: UUID, courseId: UUID, teacherId: UUID) {
    enrollmentService.requireActiveEnrollment(studentId, teacherId)
    val hasPurchase = coursePurchaseRepository
        .existsByStudentIdAndCourseIdAndStatus(studentId, courseId, CoursePurchaseStatus.ACTIVE)
    val hasSubscription = studentSubscriptionRepository
        .existsActiveByStudentIdAndTeacherId(studentId, teacherId, Instant.now())
    if (!hasPurchase && !hasSubscription)
        throw ForbiddenException("Purchase this course or subscribe to access it")
}
```

A teacher subscription grants access to all courses from that teacher. An individual course purchase is an alternative for students who want a single course without a subscription.

---

## 8. Refund Handling — PROPOSED

The existing code (EXISTING) only marks `payments.status = REFUNDED` and logs a note that manual admin review is required. The proposed full refund workflow:

| Step | Action | Table changed |
|---|---|---|
| 1 | Provider sends `payment.refunded` webhook | `payments.status = REFUNDED` |
| 2 | Admin reviews refund in admin dashboard | — |
| 3 | Admin approves refund via `POST /api/v1/admin/payments/{id}/process-refund` [PROPOSED] | — |
| 4 | Service calls `subscriptionService.cancelSubscription(subscriptionId, reason=REFUND)` or `coursePurchaseService.revokeAccess(purchasePurchaseId)` | `student_subscriptions.status = CANCELLED` or `course_purchases.status = REFUNDED` |
| 5 | `auditLogService.record(PAYMENT_REFUNDED)` | `audit_logs` |
| 6 | FCM notification to student | `notifications` |

The manual review step prevents automatic revocation for cases where the student has already consumed credits or watched significant course content.

---

## 9. Payment History & Transactions — EXISTING / PROPOSED

### 9.1 Student payment history (EXISTING)

| Endpoint | Method | Auth | Returns |
|---|---|---|---|
| `GET /api/v1/payments/{id}` | GET | Any (owner check) | Single payment with status |

Proposed additions per [04-api-endpoints.md](04-api-endpoints.md):

| Endpoint | Returns |
|---|---|
| `GET /api/v1/students/me/payments` [PROPOSED] | Paginated list of own payments |

### 9.2 Teacher earnings (EXISTING)

| Endpoint | Returns |
|---|---|
| `GET /api/v1/teachers/me/earnings` | Total earnings, pending payout, paid out |
| `GET /api/v1/teachers/me/earnings/lessons` | Per-lesson earnings breakdown |
| `GET /api/v1/teachers/me/payouts` | Payout history |

After V28, teacher earnings calculations will sum `payments.amount` where `payments.teacher_id = teacherProfileId AND payments.status = PAID`, applying `teacher_profiles.revenue_share_pct` (EXISTING, V14).

### 9.3 Admin payment management — PROPOSED

| Endpoint | Purpose |
|---|---|
| `GET /api/v1/admin/payment-gateways` | List all gateways |
| `POST /api/v1/admin/payment-gateways` | Create a new gateway |
| `PUT /api/v1/admin/payment-gateways/{id}` | Update gateway config / activate / deactivate |
| `DELETE /api/v1/admin/payment-gateways/{id}` | Soft-delete (set `is_active = false`) |
| `GET /api/v1/admin/payments` | Paginated payment list with filters (userId, status, provider, dateRange) |
| `GET /api/v1/admin/payments/{id}` | Payment detail |
| `POST /api/v1/admin/payments/{id}/process-refund` | Complete refund and revoke access |

All admin payment endpoints must call `auditLogService.record(...)` and use `hasRole("ADMIN")` protection already enforced at the `HttpSecurity` level.

---

## 10. Admin Payment Gateway Management — PROPOSED

### 10.1 Gateway configuration lifecycle

```
Admin: POST /api/v1/admin/payment-gateways
  body: { name, displayName, providerKey, config: { ... }, isDefault }
  → INSERT payment_gateways (is_active=true initially)

Admin: PUT /api/v1/admin/payment-gateways/{id}
  → UPDATE payment_gateways
  → If setting is_default=true: UPDATE all others SET is_default=false first (single default rule)

Admin: DELETE /api/v1/admin/payment-gateways/{id}
  → UPDATE payment_gateways SET is_active=false (soft deactivation)
  → Reject if gateway has PENDING payments (prevent orphaned checkout sessions)
```

### 10.2 Security of gateway credentials

- `payment_gateways.config` JSONB stores credentials encrypted using AES-256-GCM via the existing `jana.encryption-key` and `ZoomEncryptionService`-style pattern.
- The raw `config` value is decrypted only inside `PaymentGatewayService.resolveProvider()`.
- GET responses for gateway records return only: `id`, `name`, `displayName`, `providerKey`, `isActive`, `isDefault`, `createdAt`. Never the `config` field.
- All gateway mutations are logged to `audit_logs` with `action = GATEWAY_CREATED / GATEWAY_UPDATED / GATEWAY_DELETED`.

---

## 11. Environment Variables

| Variable | Purpose | Required |
|---|---|---|
| `PAYMENT_SUCCESS_URL` | Redirect URL after successful payment on hosted gateway page | No (defaults to mock callback) |
| `PAYMENT_FAILURE_URL` | Redirect URL after failed payment | No (defaults to mock failure page) |
| Per-gateway credentials | Stored in `payment_gateways.config` (DB), not in environment | — |

The existing `PaymentProperties` (`jana.payment.success-url`, `jana.payment.failure-url`) remain in use for the callback URLs passed to each gateway.

---

## 12. Implementation Checklist

When implementing a real gateway adapter:

- [ ] Class implements `PaymentProvider` interface.
- [ ] `verifyAndParseWebhook` uses constant-time comparison (`MessageDigest.isEqual`).
- [ ] Credentials loaded from `payment_gateways.config` via `PaymentGatewayService`; not from `application.yml`.
- [ ] Event types normalized to `payment.success`, `payment.failed`, `payment.refunded`.
- [ ] `providerName` matches `payment_gateways.provider_key` exactly.
- [ ] No credential values logged.
- [ ] Integration test covers: successful payment, failed payment, duplicate webhook (idempotency), invalid signature.
- [ ] `PaymentGatewayService.resolveProvider()` registered as a Spring bean.
- [ ] Admin endpoints for gateway CRUD added to `SecurityConfig` admin path list.
