# Audit Logs module

This change adds an immutable audit trail to the JANA backend, recording every critical write operation — user role/status changes, lesson lifecycle events, booking confirmations and cancellations, payment webhooks, subscription activations, payout management, and admin review deletions. The approach is a standalone `AuditLog` entity (V15 migration, no BaseEntity, no `updated_at`) with a service that runs in `REQUIRES_NEW` and never throws, so a failed audit write can never roll back a caller's transaction. The read side is a single paginated admin-only endpoint with fully optional filters.

Watch for: **confirmed** — JPQL `findFiltered` query uses `(:param IS NULL OR field = :param)` on a UUID column; this pattern is never exercised against a real PostgreSQL instance (the Docker-dependent integration test is disabled). **confirmed** — AuditAction constant names deviate from the plan spec (`USER_ROLE_CHANGED` / `USER_STATUS_CHANGED` / `TEACHER_APPROVED` instead of `ADMIN_ROLE_CHANGED` / `ADMIN_STATUS_CHANGED` / `ADMIN_TEACHER_APPROVED`); the string values stored in the DB differ from what the plan specified, which matters if any external tooling is scripted against those action name strings.

**Verdict**: APPROVED

---

## High-level view

`AuditLogService.record()` runs in `REQUIRES_NEW` with a `try/catch(Exception)` around the entire body, isolating audit writes into their own transaction that never rolls back the caller. Actor denormalization loads `email` and `role` from `UserRepository` at write time, including the edge case where the actor UUID is not found.

All six services and three admin controllers are wired. `PayoutService.createPayout` / `updatePayoutStatus` and `ReviewService.adminDeleteReview` gained a default-null `actorId` parameter, with controllers passing `auth.userId()` via the established `private fun Authentication.userId()` extension.

The `AuditAction` object uses `const val` throughout — no service passes a raw string to `record()`. However, the constant names were renamed from the plan-specified `ADMIN_ROLE_CHANGED` / `ADMIN_STATUS_CHANGED` / `ADMIN_TEACHER_APPROVED` to `USER_ROLE_CHANGED` / `USER_STATUS_CHANGED` / `TEACHER_APPROVED`. The stored action strings in the DB differ from what the plan specified. Any analytics query, alert rule, or ops runbook written against the plan names would silently find no rows.

The `findFiltered` JPQL query is never executed against a real PostgreSQL database — the Testcontainers integration test is disabled. The pattern `(:actorId IS NULL OR a.actorId = :actorId)` with a nullable UUID parameter can fail in Hibernate 6 / PostgreSQL configurations where the driver cannot infer the SQL type of a null UUID value.

`SubscriptionService.activateSubscription` passes `actorId = studentId` rather than the plan-specified `null`. The student is semantically the correct actor, but the activation is system-driven by a webhook, creating a minor inconsistency with the payment audit records which correctly pass `null`.

---

<details>
<summary>Issues (2)</summary>

1. **JPQL UUID nullable parameter — no PostgreSQL coverage** — `AuditLogRepository.findFiltered` uses `(:actorId IS NULL OR a.actorId = :actorId)` for a UUID column. Hibernate 6 may fail to bind a null UUID parameter against PostgreSQL because it cannot infer `Types.OTHER` vs `Types.NULL` without a type hint. All test coverage is mock-based; the Docker-dependent integration test is disabled. Exercise this query against a live PostgreSQL instance (staging or Testcontainers with Docker available) before the first production admin query.

2. **Action constant name drift** — The stored action strings (`USER_ROLE_CHANGED`, `USER_STATUS_CHANGED`, `TEACHER_APPROVED`) differ from the plan-specified names (`ADMIN_ROLE_CHANGED`, `ADMIN_STATUS_CHANGED`, `ADMIN_TEACHER_APPROVED`). Any analytics query, alert rule, or ops runbook written against the plan names would silently find no rows. Confirm the new names are reflected in all consumer documentation before the module ships.

</details>

---

<details>
<summary>Details</summary>

## Double-activation guard bypasses the audit trail

`SubscriptionService.activateSubscription()` has an early-return guard: if the student already has an active subscription for the requested plan, it returns `existing` immediately without calling `record()`. The only signal is a `log.warn`. A duplicate activation attempt — whether from a webhook retry, a client race, or a provider duplicate event — leaves no tamper-evident audit record. Whether this is acceptable depends on whether the ops team needs to detect provider-side duplicate events.

## JPQL nullable UUID binding

```kotlin
fun findFiltered(
    @Param("actorId") actorId: UUID?,
    ...
): Page<AuditLog>
```

The JPQL clause `(:actorId IS NULL OR a.actorId = :actorId)` relies on Hibernate correctly typing a null `UUID?` Kotlin parameter when binding to PostgreSQL. With Hibernate 6 + the PostgreSQL JDBC driver, null UUID parameters are sometimes bound as `Types.OTHER` rather than a typed null, causing a PostgreSQL type inference error at the driver level. `AuditLogServiceTest` and `AuditLogControllerTest` both mock the repository. The H2 in-memory database exercises only the V15 DDL via Flyway, not this query path.

The safe remediation is a `@Query` hint (e.g., `CAST(:actorId AS uuid)`) or switching to a `Specification`-based approach for nullable UUID parameters.

## Test coverage gaps

The `@PreAuthorize("hasRole('ADMIN')")` constraint on `AuditLogController` is not tested — standalone MockMvc bypasses Spring Security. The `REQUIRES_NEW` propagation on `AuditLogService.record()` is not tested under a real Spring transaction context since the service is instantiated directly (no Spring proxy). Both gaps require a `@WebMvcTest` or Testcontainers-based integration test.

`BookingServiceEntitlementTest` was updated with the relaxed `auditLogService` mock even though it was not listed in the plan's Step 11 — that omission in the plan was an oversight; the update was required and correct.

</details>

---

<details>
<summary>Files changed</summary>

| File | What changed |
|------|-------------|
| `src/main/resources/db/migration/V15__audit_logs.sql` | New: audit_logs table and four indexes |
| `src/main/kotlin/com/jana/audit/AuditAction.kt` | New: 16 const val action string constants |
| `src/main/kotlin/com/jana/audit/AuditLog.kt` | New: JPA entity, no BaseEntity, JSONB oldValue/newValue |
| `src/main/kotlin/com/jana/audit/AuditLogRepository.kt` | New: JpaRepository with findFiltered JPQL |
| `src/main/kotlin/com/jana/audit/AuditLogDtos.kt` | New: AuditLogResponse data class and toResponse() extension |
| `src/main/kotlin/com/jana/audit/AuditLogService.kt` | New: record() (REQUIRES_NEW + never-throws), findFiltered() |
| `src/main/kotlin/com/jana/audit/AuditLogController.kt` | New: read-only GET /api/v1/admin/audit-logs with all-optional filters |
| `src/main/kotlin/com/jana/lesson/LessonService.kt` | Added auditLogService constructor param; 4 record() calls |
| `src/main/kotlin/com/jana/booking/BookingService.kt` | Added auditLogService; BOOKING_CONFIRMED and BOOKING_CANCELLED calls |
| `src/main/kotlin/com/jana/payment/PaymentService.kt` | Added auditLogService; 3 record() calls in webhook handler |
| `src/main/kotlin/com/jana/subscription/SubscriptionService.kt` | Added auditLogService; SUBSCRIPTION_ACTIVATED call |
| `src/main/kotlin/com/jana/payout/PayoutService.kt` | Added auditLogService; actorId param on createPayout/updatePayoutStatus |
| `src/main/kotlin/com/jana/review/ReviewService.kt` | Added auditLogService; actorId param on adminDeleteReview |
| `src/main/kotlin/com/jana/admin/AdminUserController.kt` | Added AuditLogService injection; auth param on all 3 mutation endpoints |
| `src/main/kotlin/com/jana/admin/AdminPayoutController.kt` | Added Authentication.userId() extension; auth param on 2 endpoints |
| `src/main/kotlin/com/jana/admin/AdminReviewController.kt` | Added Authentication.userId() extension; auth param on deleteReview |
| `src/test/kotlin/com/jana/audit/AuditLogServiceTest.kt` | New: 5 unit tests |
| `src/test/kotlin/com/jana/audit/AuditLogControllerTest.kt` | New: 3 standalone MockMvc tests |
| `src/test/kotlin/com/jana/lesson/LessonServiceTest.kt` | Updated: relaxed auditLogService mock in setUp |
| `src/test/kotlin/com/jana/booking/BookingServiceTest.kt` | Updated: relaxed mock |
| `src/test/kotlin/com/jana/booking/BookingServiceEntitlementTest.kt` | Updated: relaxed mock |
| `src/test/kotlin/com/jana/payment/PaymentServiceTest.kt` | Updated: relaxed mock |
| `src/test/kotlin/com/jana/subscription/SubscriptionServiceTest.kt` | Updated: relaxed mock |
| `src/test/kotlin/com/jana/payout/PayoutServiceTest.kt` | Updated: relaxed mock |
| `src/test/kotlin/com/jana/review/ReviewServiceTest.kt` | Updated: relaxed mock |
| `README.md` | Added V15 migration row, Phase 13 status row, Audit Logs section |

Full diff: `git -C d:\AndroidApps\JANA\jana-backend diff HEAD~1`

</details>
