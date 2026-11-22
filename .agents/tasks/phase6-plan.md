# Implementation Plan — Phase 6: Subscriptions, Payment Abstraction, Credit Ledger, Booking Entitlement

## Codebase findings that affect every step

| Finding | Impact |
|---|---|
| `@ConfigurationPropertiesScan` is on `JanaApplication.kt` | Any new `@ConfigurationProperties` class anywhere under `com.jana` is auto-registered; no `@EnableConfigurationProperties` needed. |
| `BaseEntity` maps `id UUID`, `createdAt Instant?` (`@CreationTimestamp`), `updatedAt Instant?` (`@UpdateTimestamp`) | `SubscriptionPlan`, `StudentSubscription`, `Payment` extend it. `WebhookEvent` does NOT (no `updated_at` column). |
| `JsonbMapType` is in `com.jana.common` and uses `Types.VARCHAR` for `getSqlType()` but `Types.OTHER` on set | `Payment.metadata` column in SQL must be `jsonb` (or `text`); Kotlin field uses `@org.hibernate.annotations.Type(JsonbMapType::class)` and `@Column(columnDefinition = "jsonb")`. |
| `booking.PaymentStatus` enum (`PENDING, PAID, REFUNDED, WAIVED`) already exists and its CHECK constraint in V4 already includes `PAID` | The new `payment.PaymentStatus` (`PENDING, PAID, FAILED, REFUNDED`) lives in the `payment` package — different enum, same simple name. Any file importing both needs an import alias: `import com.jana.payment.PaymentStatus as ProviderPaymentStatus` or `import com.jana.booking.PaymentStatus as BookingPaymentStatus`. In practice `BookingService` only uses `booking.PaymentStatus` and `PaymentService` only uses `payment.PaymentStatus`, so the clash only surfaces at import time in each file. |
| `SecurityConfig` already has `permitAll` for `POST /api/v1/payments/webhooks/**` and `GET /api/v1/subscription-plans` (base path only) | Need to widen the subscription-plans rule from the bare path to `/**` and add `GET /api/v1/payments/mock-callback` to `permitAll`. |
| `ZoomConfig` registers its bean via a factory method that picks an impl based on a property value — the `@ConditionalOnMissingBean` pattern provides an overridable default | Use identical pattern for `MockPaymentProvider`: define the bean only in `PaymentProviderConfig.@Bean`, do NOT annotate `MockPaymentProvider` with `@Component`. |
| `@Profile("dev")` works at class level on `@RestController` but NOT at method level | `MockPaymentController` must be a separate class annotated `@Profile("dev")`. |
| Existing `BookingServiceTest` instantiates `BookingService` with 5 explicit constructor params | Adding `StudentSubscriptionRepository` as a 6th param will break compilation; the test's `setUp()` must be updated. All existing test cases use `price = BigDecimal.ZERO`, so no subscription mocking is needed for those cases — just add `mockk<StudentSubscriptionRepository>()` to the constructor call. |
| `BigDecimal` comparisons in Kotlin: `>` works because `BigDecimal` implements `Comparable<BigDecimal>` | `lesson.price > BigDecimal.ZERO` is idiomatic and compiles. |

---

## Ordered implementation items

- [ ] 1. **Add `PaymentProperties` to `JanaProperties.kt`**

  Append a new `@ConfigurationProperties(prefix = "jana.payment")` data class at the bottom of the existing `JanaProperties.kt`. Because `@ConfigurationPropertiesScan` is already on `JanaApplication`, no explicit registration is required.

  ```kotlin
  @ConfigurationProperties(prefix = "jana.payment")
  data class PaymentProperties(
      val successUrl: String = "http://localhost:8080/api/v1/payments/mock-callback",
      val failureUrl: String  = "http://localhost:8080/api/v1/payments/failed"
  )
  ```

  Files: `src/main/kotlin/com/jana/config/JanaProperties.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — compiles without errors.

---

- [ ] 2. **Update `application.yml` and `.env.example`**

  In `application.yml`, under the `jana:` block (after the existing `mail:` section), add:

  ```yaml
  payment:
    success-url: ${PAYMENT_SUCCESS_URL:http://localhost:8080/api/v1/payments/mock-callback}
    failure-url:  ${PAYMENT_FAILURE_URL:http://localhost:8080/api/v1/payments/failed}
  ```

  In `.env.example`, append at the end:

  ```
  # ── Payment provider ──────────────────────────────────────────────────────────
  PAYMENT_SUCCESS_URL=
  PAYMENT_FAILURE_URL=
  ```

  Files: `src/main/resources/application.yml`, `.env.example`

  Verify: `.\gradlew.bat compileKotlin --no-daemon` — compiles; application starts without binding errors.

---

- [ ] 3. **Write Flyway migration `V6__subscriptions_payments.sql`**

  Create the file at `src/main/resources/db/migration/V6__subscriptions_payments.sql`. Check V1–V5 for all existing table names before writing to avoid conflicts; the new tables are: `subscription_plans`, `student_subscriptions`, `payments`, `webhook_events`.

  Important details:
  - `subscription_plans.name` has a `UNIQUE` constraint (supports `existsByNameIgnoreCase`).
  - `student_subscriptions.remaining_credits` has `CHECK (remaining_credits >= 0)`.
  - `payments.provider_transaction_id` has a `UNIQUE` constraint (supports idempotency).
  - `webhook_events` has `UNIQUE(provider, event_id)` (the idempotency key).
  - `payments.metadata` column type is `JSONB` (nullable), not `TEXT`.
  - `webhook_events` has `created_at` but **no** `updated_at` (do not add one — it has no BaseEntity).
  - Both `created_at` and `updated_at` columns that back `BaseEntity` must be `TIMESTAMPTZ NOT NULL DEFAULT now()` to match `@CreationTimestamp`/`@UpdateTimestamp`.

  ```sql
  -- Phase 6: Subscriptions, payments, webhook events.

  CREATE TABLE subscription_plans (
      id              UUID            PRIMARY KEY DEFAULT gen_random_uuid(),
      name            VARCHAR(100)    NOT NULL UNIQUE,
      description     TEXT,
      price           NUMERIC(10,2)   NOT NULL,
      currency        VARCHAR(10)     NOT NULL DEFAULT 'EGP',
      duration_days   INT             NOT NULL,
      lesson_credits  INT             NOT NULL,
      status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE'
                                      CHECK (status IN ('ACTIVE', 'INACTIVE')),
      created_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
      updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
  );

  CREATE TABLE student_subscriptions (
      id                  UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
      student_id          UUID        NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
      plan_id             UUID        NOT NULL REFERENCES subscription_plans(id) ON DELETE RESTRICT,
      start_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
      end_at              TIMESTAMPTZ NOT NULL,
      status              VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
                                      CHECK (status IN ('ACTIVE', 'EXPIRED', 'CANCELLED')),
      remaining_credits   INT         NOT NULL,
      created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
      updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
      CONSTRAINT chk_credits_non_negative CHECK (remaining_credits >= 0)
  );
  CREATE INDEX idx_student_subs_student ON student_subscriptions(student_id);
  CREATE INDEX idx_student_subs_status  ON student_subscriptions(status, end_at);

  CREATE TABLE payments (
      id                      UUID            PRIMARY KEY DEFAULT gen_random_uuid(),
      user_id                 UUID            NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
      subscription_id         UUID            REFERENCES student_subscriptions(id) ON DELETE RESTRICT,
      amount                  NUMERIC(10,2)   NOT NULL,
      currency                VARCHAR(10)     NOT NULL DEFAULT 'EGP',
      payment_provider        VARCHAR(50)     NOT NULL,
      provider_transaction_id VARCHAR(255)    UNIQUE,
      status                  VARCHAR(20)     NOT NULL DEFAULT 'PENDING'
                                              CHECK (status IN ('PENDING', 'PAID', 'FAILED', 'REFUNDED')),
      metadata                JSONB,
      created_at              TIMESTAMPTZ     NOT NULL DEFAULT now(),
      updated_at              TIMESTAMPTZ     NOT NULL DEFAULT now()
  );
  CREATE INDEX idx_payments_user_id ON payments(user_id);
  CREATE INDEX idx_payments_status  ON payments(status);

  CREATE TABLE webhook_events (
      id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
      provider        VARCHAR(50) NOT NULL,
      event_id        VARCHAR(255) NOT NULL,
      event_type      VARCHAR(100) NOT NULL,
      processed       BOOLEAN     NOT NULL DEFAULT false,
      processed_at    TIMESTAMPTZ,
      created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
      CONSTRAINT uq_webhook_provider_event UNIQUE (provider, event_id)
  );
  CREATE INDEX idx_webhook_events_lookup ON webhook_events(provider, event_id);
  ```

  Files: `src/main/resources/db/migration/V6__subscriptions_payments.sql`

  Verify: `.\gradlew.bat compileKotlin --no-daemon` (Flyway validates schema at startup, so a Docker-based integration test or a full `bootRun` would be the final check; compilation alone is sufficient at this stage).

---

- [ ] 4. **Create `SubscriptionPlan` entity**

  File: `src/main/kotlin/com/jana/subscription/SubscriptionPlan.kt`

  ```kotlin
  package com.jana.subscription

  import com.jana.common.BaseEntity
  import jakarta.persistence.*
  import java.math.BigDecimal

  enum class PlanStatus { ACTIVE, INACTIVE }

  @Entity
  @Table(name = "subscription_plans")
  class SubscriptionPlan(

      @Column(nullable = false, unique = true, length = 100)
      var name: String,

      @Column(columnDefinition = "TEXT")
      var description: String? = null,

      @Column(nullable = false, precision = 10, scale = 2)
      var price: BigDecimal,

      @Column(nullable = false, length = 10)
      var currency: String = "EGP",

      @Column(name = "duration_days", nullable = false)
      var durationDays: Int,

      @Column(name = "lesson_credits", nullable = false)
      var lessonCredits: Int,

      @Enumerated(EnumType.STRING)
      @Column(nullable = false)
      var status: PlanStatus = PlanStatus.ACTIVE

  ) : BaseEntity()
  ```

  Files: `src/main/kotlin/com/jana/subscription/SubscriptionPlan.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 5. **Create `StudentSubscription` entity**

  File: `src/main/kotlin/com/jana/subscription/StudentSubscription.kt`

  ```kotlin
  package com.jana.subscription

  import com.jana.auth.User
  import com.jana.common.BaseEntity
  import jakarta.persistence.*
  import java.time.Instant

  enum class SubscriptionStatus { ACTIVE, EXPIRED, CANCELLED }

  @Entity
  @Table(name = "student_subscriptions")
  class StudentSubscription(

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "student_id", nullable = false)
      var student: User,

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "plan_id", nullable = false)
      var plan: SubscriptionPlan,

      @Column(name = "start_at", nullable = false)
      var startAt: Instant = Instant.now(),

      @Column(name = "end_at", nullable = false)
      var endAt: Instant,

      @Enumerated(EnumType.STRING)
      @Column(nullable = false)
      var status: SubscriptionStatus = SubscriptionStatus.ACTIVE,

      @Column(name = "remaining_credits", nullable = false)
      var remainingCredits: Int

  ) : BaseEntity()
  ```

  Files: `src/main/kotlin/com/jana/subscription/StudentSubscription.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 6. **Create `Payment` entity and `WebhookEvent` entity**

  ### `Payment` entity — `src/main/kotlin/com/jana/payment/Payment.kt`

  ```kotlin
  package com.jana.payment

  import com.jana.auth.User
  import com.jana.common.BaseEntity
  import com.jana.common.JsonbMapType
  import com.jana.subscription.StudentSubscription
  import jakarta.persistence.*
  import org.hibernate.annotations.Type
  import java.math.BigDecimal

  // NOTE: com.jana.booking.PaymentStatus is a DIFFERENT enum.
  // In any file that imports both, use an import alias to disambiguate.
  enum class PaymentStatus { PENDING, PAID, FAILED, REFUNDED }

  @Entity
  @Table(name = "payments")
  class Payment(

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "user_id", nullable = false)
      var user: User,

      @ManyToOne(fetch = FetchType.LAZY)
      @JoinColumn(name = "subscription_id")
      var subscription: StudentSubscription? = null,

      @Column(nullable = false, precision = 10, scale = 2)
      var amount: BigDecimal,

      @Column(nullable = false, length = 10)
      var currency: String = "EGP",

      @Column(name = "payment_provider", nullable = false, length = 50)
      var paymentProvider: String,

      @Column(name = "provider_transaction_id", unique = true, length = 255)
      var providerTransactionId: String? = null,

      @Enumerated(EnumType.STRING)
      @Column(nullable = false)
      var status: PaymentStatus = PaymentStatus.PENDING,

      @Type(JsonbMapType::class)
      @Column(columnDefinition = "jsonb")
      var metadata: Map<String, Any> = emptyMap()

  ) : BaseEntity()
  ```

  ### `WebhookEvent` entity — `src/main/kotlin/com/jana/payment/WebhookEvent.kt`

  `WebhookEvent` does **not** extend `BaseEntity` because the `webhook_events` table has no `updated_at` column.

  ```kotlin
  package com.jana.payment

  import jakarta.persistence.*
  import org.hibernate.annotations.CreationTimestamp
  import java.time.Instant
  import java.util.UUID

  @Entity
  @Table(
      name = "webhook_events",
      uniqueConstraints = [UniqueConstraint(columnNames = ["provider", "event_id"])]
  )
  class WebhookEvent(

      @Id
      @GeneratedValue(strategy = GenerationType.UUID)
      var id: UUID? = null,

      @Column(nullable = false, length = 50)
      var provider: String,

      @Column(name = "event_id", nullable = false, length = 255)
      var eventId: String,

      @Column(name = "event_type", nullable = false, length = 100)
      var eventType: String,

      @Column(nullable = false)
      var processed: Boolean = false,

      @Column(name = "processed_at")
      var processedAt: Instant? = null,

      @CreationTimestamp
      @Column(name = "created_at", updatable = false, nullable = false)
      var createdAt: Instant? = null
  )
  ```

  Files: `src/main/kotlin/com/jana/payment/Payment.kt`, `src/main/kotlin/com/jana/payment/WebhookEvent.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 7. **Create subscription and payment repositories**

  ### `src/main/kotlin/com/jana/subscription/SubscriptionRepository.kt`

  ```kotlin
  package com.jana.subscription

  import jakarta.persistence.LockModeType
  import org.springframework.data.jpa.repository.JpaRepository
  import org.springframework.data.jpa.repository.Lock
  import org.springframework.data.jpa.repository.Query
  import org.springframework.data.repository.query.Param
  import java.time.Instant
  import java.util.Optional
  import java.util.UUID

  interface SubscriptionPlanRepository : JpaRepository<SubscriptionPlan, UUID> {
      fun findAllByStatus(status: PlanStatus): List<SubscriptionPlan>
      fun findAllByOrderByPriceAsc(): List<SubscriptionPlan>
      fun existsByNameIgnoreCase(name: String): Boolean
  }

  interface StudentSubscriptionRepository : JpaRepository<StudentSubscription, UUID> {

      /**
       * Returns all ACTIVE subscriptions for a student whose endAt is after [now],
       * ordered by endAt descending (most recently expiring last).
       * Callers must call .firstOrNull() to get the single "current" subscription.
       * Returning a List instead of Optional avoids a NonUniqueResultException if
       * duplicate active rows somehow exist.
       */
      @Query("""
          SELECT s FROM StudentSubscription s
          WHERE s.student.id = :studentId
            AND s.status = 'ACTIVE'
            AND s.endAt > :now
          ORDER BY s.endAt DESC
      """)
      fun findActiveByStudentId(
          @Param("studentId") studentId: UUID,
          @Param("now") now: Instant
      ): List<StudentSubscription>

      fun findAllByStudentIdOrderByCreatedAtDesc(studentId: UUID): List<StudentSubscription>

      @Lock(LockModeType.PESSIMISTIC_WRITE)
      @Query("SELECT s FROM StudentSubscription s WHERE s.id = :id")
      fun findByIdForUpdate(@Param("id") id: UUID): Optional<StudentSubscription>
  }
  ```

  ### `src/main/kotlin/com/jana/payment/PaymentRepository.kt`

  ```kotlin
  package com.jana.payment

  import org.springframework.data.domain.Page
  import org.springframework.data.domain.Pageable
  import org.springframework.data.jpa.repository.JpaRepository
  import java.util.Optional
  import java.util.UUID

  interface PaymentRepository : JpaRepository<Payment, UUID> {
      fun findByProviderTransactionId(txnId: String): Optional<Payment>
      fun findAllByUserIdOrderByCreatedAtDesc(userId: UUID, pageable: Pageable): Page<Payment>
  }

  interface WebhookEventRepository : JpaRepository<WebhookEvent, UUID> {
      fun existsByProviderAndEventId(provider: String, eventId: String): Boolean
      fun findByProviderAndEventId(provider: String, eventId: String): Optional<WebhookEvent>
  }
  ```

  Files: `src/main/kotlin/com/jana/subscription/SubscriptionRepository.kt`, `src/main/kotlin/com/jana/payment/PaymentRepository.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 8. **Create subscription DTOs**

  File: `src/main/kotlin/com/jana/subscription/SubscriptionDtos.kt`

  ```kotlin
  package com.jana.subscription

  import jakarta.validation.constraints.DecimalMin
  import jakarta.validation.constraints.Min
  import jakarta.validation.constraints.NotBlank
  import jakarta.validation.constraints.NotNull
  import jakarta.validation.constraints.Size
  import java.math.BigDecimal
  import java.time.Instant
  import java.time.temporal.ChronoUnit
  import java.util.UUID

  // ── Request DTOs ──────────────────────────────────────────────────────────────

  data class CreatePlanRequest(
      @field:NotBlank @field:Size(max = 100)
      val name: String,
      val description: String? = null,
      @field:DecimalMin("0.01") val price: BigDecimal,
      val currency: String = "EGP",
      @field:Min(1) val durationDays: Int,
      @field:Min(1) val lessonCredits: Int
  )

  data class UpdatePlanRequest(
      val name: String? = null,
      val description: String? = null,
      val price: BigDecimal? = null,
      val currency: String? = null,
      val durationDays: Int? = null,
      val lessonCredits: Int? = null,
      val status: PlanStatus? = null
  )

  data class PurchaseSubscriptionRequest(
      @field:NotNull val planId: UUID
  )

  // ── Response DTOs ─────────────────────────────────────────────────────────────

  data class PlanResponse(
      val id: UUID,
      val name: String,
      val description: String?,
      val price: BigDecimal,
      val currency: String,
      val durationDays: Int,
      val lessonCredits: Int,
      val status: PlanStatus
  )

  data class SubscriptionResponse(
      val id: UUID,
      val planId: UUID,
      val planName: String,
      val startAt: Instant,
      val endAt: Instant,
      val status: SubscriptionStatus,
      val remainingCredits: Int,
      val totalCredits: Int,
      val daysRemaining: Long
  )

  // ── Mapping extensions ────────────────────────────────────────────────────────

  fun SubscriptionPlan.toResponse() = PlanResponse(
      id            = id!!,
      name          = name,
      description   = description,
      price         = price,
      currency      = currency,
      durationDays  = durationDays,
      lessonCredits = lessonCredits,
      status        = status
  )

  fun StudentSubscription.toResponse() = SubscriptionResponse(
      id               = id!!,
      planId           = plan.id!!,
      planName         = plan.name,
      startAt          = startAt,
      endAt            = endAt,
      status           = status,
      remainingCredits = remainingCredits,
      totalCredits     = plan.lessonCredits,
      daysRemaining    = maxOf(0L, ChronoUnit.DAYS.between(Instant.now(), endAt))
  )
  ```

  Files: `src/main/kotlin/com/jana/subscription/SubscriptionDtos.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 9. **Create payment DTOs and `PaymentProvider` interface**

  File: `src/main/kotlin/com/jana/payment/PaymentDtos.kt`

  ```kotlin
  package com.jana.payment

  import java.math.BigDecimal
  import java.time.Instant
  import java.util.UUID

  // ── API response DTOs ─────────────────────────────────────────────────────────

  data class PaymentCheckoutResponse(
      val paymentId: UUID,
      val checkoutUrl: String,
      val amount: BigDecimal,
      val currency: String,
      val provider: String
  )

  data class PaymentResponse(
      val id: UUID,
      val amount: BigDecimal,
      val currency: String,
      val provider: String,
      val providerTransactionId: String?,
      val status: PaymentStatus,
      val createdAt: Instant?
  )

  // ── Provider abstraction DTOs ─────────────────────────────────────────────────

  /** Request sent to a PaymentProvider to initiate a checkout session. */
  data class InitiatePaymentRequest(
      val paymentId: UUID,
      val amountCents: Long,
      val currency: String,
      val description: String,
      val customerEmail: String,
      val successUrl: String? = null,
      val failureUrl: String? = null
  )

  /** Result returned by a PaymentProvider after creating a checkout session. */
  data class PaymentInitiationResult(
      val checkoutUrl: String,
      val providerTransactionId: String? = null
  )

  /**
   * Parsed representation of an inbound webhook event from a payment provider.
   * eventType is one of: "payment.success", "payment.failed", "payment.refunded".
   */
  data class WebhookParseResult(
      val eventId: String,
      val eventType: String,
      val providerTransactionId: String,
      val amountCents: Long,
      val currency: String,
      val metadata: Map<String, Any> = emptyMap()
  )

  // ── Mapping extension ─────────────────────────────────────────────────────────

  fun Payment.toResponse() = PaymentResponse(
      id                    = id!!,
      amount                = amount,
      currency              = currency,
      provider              = paymentProvider,
      providerTransactionId = providerTransactionId,
      status                = status,
      createdAt             = createdAt
  )
  ```

  File: `src/main/kotlin/com/jana/payment/PaymentProvider.kt`

  ```kotlin
  package com.jana.payment

  /**
   * Abstraction over payment gateways.
   * Implement this interface and define a @Bean to override MockPaymentProvider.
   */
  interface PaymentProvider {
      val providerName: String
      fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult
      fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult?
  }
  ```

  Files: `src/main/kotlin/com/jana/payment/PaymentDtos.kt`, `src/main/kotlin/com/jana/payment/PaymentProvider.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 10. **Create `MockPaymentProvider` and `PaymentProviderConfig`**

  ### `src/main/kotlin/com/jana/payment/MockPaymentProvider.kt`

  Do **not** annotate this class with `@Component`. The bean is registered only in `PaymentProviderConfig` via `@ConditionalOnMissingBean`, which allows a real provider to override it.

  ```kotlin
  package com.jana.payment

  import com.fasterxml.jackson.databind.ObjectMapper
  import com.fasterxml.jackson.module.kotlin.registerKotlinModule
  import org.slf4j.LoggerFactory
  import java.util.UUID

  class MockPaymentProvider : PaymentProvider {

      private val log = LoggerFactory.getLogger(MockPaymentProvider::class.java)
      private val mapper = ObjectMapper().apply { registerKotlinModule() }

      override val providerName: String = "MOCK"

      override fun initiatePayment(request: InitiatePaymentRequest): PaymentInitiationResult {
          log.info("MockPaymentProvider: initiating payment for paymentId=${request.paymentId}")
          return PaymentInitiationResult(
              checkoutUrl           = "http://localhost:8080/api/v1/payments/mock-callback?paymentId=${request.paymentId}",
              providerTransactionId = "MOCK-TXN-${request.paymentId}"
          )
      }

      override fun verifyAndParseWebhook(payload: String, headers: Map<String, String>): WebhookParseResult? {
          return try {
              @Suppress("UNCHECKED_CAST")
              val map = mapper.readValue(payload, Map::class.java) as Map<String, Any>
              WebhookParseResult(
                  eventId               = map["eventId"] as? String ?: return null,
                  eventType             = map["eventType"] as? String ?: return null,
                  providerTransactionId = map["providerTransactionId"] as? String ?: return null,
                  amountCents           = (map["amountCents"] as? Number)?.toLong() ?: 0L,
                  currency              = map["currency"] as? String ?: "EGP",
                  metadata              = @Suppress("UNCHECKED_CAST") (map["metadata"] as? Map<String, Any>) ?: emptyMap()
              )
          } catch (e: Exception) {
              log.warn("MockPaymentProvider: failed to parse webhook payload: ${e.message}")
              null
          }
      }
  }
  ```

  ### `src/main/kotlin/com/jana/payment/PaymentProviderConfig.kt`

  ```kotlin
  package com.jana.payment

  import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
  import org.springframework.context.annotation.Bean
  import org.springframework.context.annotation.Configuration

  /**
   * Registers MockPaymentProvider as the default PaymentProvider.
   * To use a real gateway, declare a @Bean of type PaymentProvider elsewhere;
   * @ConditionalOnMissingBean will then suppress this default.
   */
  @Configuration
  class PaymentProviderConfig {

      @Bean
      @ConditionalOnMissingBean(PaymentProvider::class)
      fun mockPaymentProvider(): PaymentProvider = MockPaymentProvider()
  }
  ```

  Files: `src/main/kotlin/com/jana/payment/MockPaymentProvider.kt`, `src/main/kotlin/com/jana/payment/PaymentProviderConfig.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 11. **Create `SubscriptionService`**

  File: `src/main/kotlin/com/jana/subscription/SubscriptionService.kt`

  ```kotlin
  package com.jana.subscription

  import com.jana.common.BadRequestException
  import com.jana.common.ConflictException
  import com.jana.common.NotFoundException
  import com.jana.auth.UserRepository
  import org.springframework.stereotype.Service
  import org.springframework.transaction.annotation.Transactional
  import java.time.Instant
  import java.time.temporal.ChronoUnit
  import java.util.UUID

  @Service
  class SubscriptionService(
      private val subscriptionPlanRepository: SubscriptionPlanRepository,
      private val studentSubscriptionRepository: StudentSubscriptionRepository,
      private val userRepository: UserRepository
  ) {

      fun getAllActivePlans(): List<PlanResponse> =
          subscriptionPlanRepository.findAllByStatus(PlanStatus.ACTIVE)
              .sortedBy { it.price }
              .map { it.toResponse() }

      fun getAllPlans(): List<PlanResponse> =
          subscriptionPlanRepository.findAllByOrderByPriceAsc().map { it.toResponse() }

      fun getPlanById(id: UUID): PlanResponse =
          subscriptionPlanRepository.findById(id)
              .orElseThrow { NotFoundException("Subscription plan not found") }
              .toResponse()

      @Transactional
      fun createPlan(req: CreatePlanRequest): PlanResponse {
          if (subscriptionPlanRepository.existsByNameIgnoreCase(req.name))
              throw ConflictException("A plan with this name already exists")
          val plan = subscriptionPlanRepository.save(
              SubscriptionPlan(
                  name          = req.name.trim(),
                  description   = req.description,
                  price         = req.price,
                  currency      = req.currency,
                  durationDays  = req.durationDays,
                  lessonCredits = req.lessonCredits
              )
          )
          return plan.toResponse()
      }

      @Transactional
      fun updatePlan(id: UUID, req: UpdatePlanRequest): PlanResponse {
          val plan = subscriptionPlanRepository.findById(id)
              .orElseThrow { NotFoundException("Subscription plan not found") }

          if (req.name != null && !req.name.equals(plan.name, ignoreCase = true)
              && subscriptionPlanRepository.existsByNameIgnoreCase(req.name)) {
              throw ConflictException("A plan with this name already exists")
          }

          req.name?.let          { plan.name         = it.trim() }
          req.description?.let   { plan.description  = it }
          req.price?.let         { plan.price        = it }
          req.currency?.let      { plan.currency     = it }
          req.durationDays?.let  { plan.durationDays = it }
          req.lessonCredits?.let { plan.lessonCredits = it }
          req.status?.let        { plan.status       = it }

          return subscriptionPlanRepository.save(plan).toResponse()
      }

      @Transactional
      fun deactivatePlan(id: UUID) {
          val plan = subscriptionPlanRepository.findById(id)
              .orElseThrow { NotFoundException("Subscription plan not found") }
          plan.status = PlanStatus.INACTIVE
          subscriptionPlanRepository.save(plan)
      }

      @Transactional(readOnly = true)
      fun getMySubscription(studentId: UUID): SubscriptionResponse? =
          studentSubscriptionRepository.findActiveByStudentId(studentId, Instant.now())
              .firstOrNull()
              ?.toResponse()

      @Transactional(readOnly = true)
      fun getMySubscriptionHistory(studentId: UUID): List<SubscriptionResponse> =
          studentSubscriptionRepository.findAllByStudentIdOrderByCreatedAtDesc(studentId)
              .map { it.toResponse() }

      /**
       * Called by PaymentService after successful payment confirmation.
       * Creates a new ACTIVE subscription for the student.
       * Business rule: endAt = now + plan.durationDays days.
       */
      @Transactional
      fun activateSubscription(studentId: UUID, planId: UUID): StudentSubscription {
          val student = userRepository.findById(studentId)
              .orElseThrow { NotFoundException("User not found") }
          val plan = subscriptionPlanRepository.findById(planId)
              .orElseThrow { NotFoundException("Subscription plan not found") }

          val now = Instant.now()
          val sub = StudentSubscription(
              student          = student,
              plan             = plan,
              startAt          = now,
              endAt            = now.plus(plan.durationDays.toLong(), ChronoUnit.DAYS),
              status           = SubscriptionStatus.ACTIVE,
              remainingCredits = plan.lessonCredits
          )
          return studentSubscriptionRepository.save(sub)
      }
  }
  ```

  Files: `src/main/kotlin/com/jana/subscription/SubscriptionService.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 12. **Create `PaymentService`**

  File: `src/main/kotlin/com/jana/payment/PaymentService.kt`

  Key details:
  - Import `com.jana.booking.PaymentStatus as BookingPaymentStatus` is NOT needed here since `PaymentService` does not use `booking.PaymentStatus`. It uses `payment.PaymentStatus` from the same package.
  - `handleWebhook` saves the `WebhookEvent` with `processed = false` **before** processing, then sets `processed = true` and `processedAt = Instant.now()` after.
  - Race condition: `DataIntegrityViolationException` on the unique constraint of `(provider, event_id)` is treated as a duplicate; catch it and return quietly.
  - `activateSubscriptionFromPayment`: reads `planId` from `payment.metadata["planId"]`; this was stored as a `String` (UUID.toString()), so parse it back with `UUID.fromString(...)`.
  - `payment.metadata["planId"]` will be cast from `Any` via `as? String`.

  ```kotlin
  package com.jana.payment

  import com.jana.auth.UserRepository
  import com.jana.common.BadRequestException
  import com.jana.common.ForbiddenException
  import com.jana.common.NotFoundException
  import com.jana.config.PaymentProperties
  import com.jana.subscription.SubscriptionPlanRepository
  import com.jana.subscription.StudentSubscriptionRepository
  import com.jana.subscription.SubscriptionService
  import org.slf4j.LoggerFactory
  import org.springframework.dao.DataIntegrityViolationException
  import org.springframework.stereotype.Service
  import org.springframework.transaction.annotation.Transactional
  import java.time.Instant
  import java.util.UUID

  @Service
  class PaymentService(
      private val paymentProvider: PaymentProvider,
      private val paymentRepository: PaymentRepository,
      private val webhookEventRepository: WebhookEventRepository,
      private val subscriptionPlanRepository: SubscriptionPlanRepository,
      private val studentSubscriptionRepository: StudentSubscriptionRepository,
      private val subscriptionService: SubscriptionService,
      private val userRepository: UserRepository,
      private val paymentProperties: PaymentProperties
  ) {

      private val log = LoggerFactory.getLogger(PaymentService::class.java)

      @Transactional
      fun initiateSubscriptionPayment(userId: UUID, planId: UUID): PaymentCheckoutResponse {
          val user = userRepository.findById(userId)
              .orElseThrow { NotFoundException("User not found") }
          val plan = subscriptionPlanRepository.findById(planId)
              .orElseThrow { NotFoundException("Subscription plan not found") }

          if (plan.status.name != "ACTIVE")
              throw BadRequestException("This subscription plan is not currently available")

          // Business rule: cannot repurchase the same plan while active
          val activeSubs = studentSubscriptionRepository.findActiveByStudentId(userId, Instant.now())
          if (activeSubs.any { it.plan.id == planId })
              throw BadRequestException("You already have an active subscription for this plan")

          val payment = paymentRepository.save(
              Payment(
                  user            = user,
                  amount          = plan.price,
                  currency        = plan.currency,
                  paymentProvider = paymentProvider.providerName,
                  status          = PaymentStatus.PENDING,
                  metadata        = mapOf("planId" to plan.id!!.toString(), "purpose" to "SUBSCRIPTION")
              )
          )

          val request = InitiatePaymentRequest(
              paymentId    = payment.id!!,
              amountCents  = (plan.price * java.math.BigDecimal(100)).toLong(),
              currency     = plan.currency,
              description  = "Subscription: ${plan.name}",
              customerEmail = user.email,
              successUrl   = paymentProperties.successUrl,
              failureUrl   = paymentProperties.failureUrl
          )

          val result = try {
              paymentProvider.initiatePayment(request)
          } catch (e: Exception) {
              log.error("Payment provider error for paymentId=${payment.id}: ${e.message}", e)
              payment.status = PaymentStatus.FAILED
              paymentRepository.save(payment)
              throw BadRequestException("Payment initiation failed: ${e.message}")
          }

          payment.providerTransactionId = result.providerTransactionId
          paymentRepository.save(payment)

          return PaymentCheckoutResponse(
              paymentId   = payment.id!!,
              checkoutUrl = result.checkoutUrl,
              amount      = plan.price,
              currency    = plan.currency,
              provider    = paymentProvider.providerName
          )
      }

      @Transactional(readOnly = true)
      fun getPayment(id: UUID, userId: UUID): PaymentResponse {
          val payment = paymentRepository.findById(id)
              .orElseThrow { NotFoundException("Payment not found") }
          if (payment.user.id != userId)
              throw ForbiddenException("You do not have permission to access this payment")
          return payment.toResponse()
      }

      @Transactional
      fun handleWebhook(providerName: String, payload: String, headers: Map<String, String>) {
          val parsed = paymentProvider.verifyAndParseWebhook(payload, headers)
          if (parsed == null) {
              log.warn("Webhook from provider '$providerName': failed to parse or invalid signature")
              return
          }

          // Idempotency check
          if (webhookEventRepository.existsByProviderAndEventId(providerName, parsed.eventId)) {
              log.info("Duplicate webhook event: provider=$providerName eventId=${parsed.eventId}")
              return
          }

          // Save event record BEFORE processing (the unique constraint prevents duplicate processing)
          val webhookEvent = try {
              webhookEventRepository.save(
                  WebhookEvent(
                      provider  = providerName,
                      eventId   = parsed.eventId,
                      eventType = parsed.eventType,
                      processed = false
                  )
              )
          } catch (e: DataIntegrityViolationException) {
              log.info("Race condition: duplicate webhook event: provider=$providerName eventId=${parsed.eventId}")
              return
          }

          // Find payment by providerTransactionId
          val payment = paymentRepository.findByProviderTransactionId(parsed.providerTransactionId)
              .orElse(null)

          if (payment == null) {
              log.warn("Webhook: no payment found for providerTransactionId=${parsed.providerTransactionId}")
              webhookEvent.processed   = true
              webhookEvent.processedAt = Instant.now()
              webhookEventRepository.save(webhookEvent)
              return
          }

          when (parsed.eventType) {
              "payment.success" -> {
                  if (payment.status != PaymentStatus.PENDING) {
                      log.info("Webhook: payment ${payment.id} already processed (status=${payment.status}), skipping")
                  } else {
                      payment.status = PaymentStatus.PAID
                      paymentRepository.save(payment)
                      activateSubscriptionFromPayment(payment)
                  }
              }
              "payment.failed"  -> {
                  payment.status = PaymentStatus.FAILED
                  paymentRepository.save(payment)
              }
              else -> log.info("Webhook: unhandled event type '${parsed.eventType}' for provider=$providerName")
          }

          webhookEvent.processed   = true
          webhookEvent.processedAt = Instant.now()
          webhookEventRepository.save(webhookEvent)
      }

      private fun activateSubscriptionFromPayment(payment: Payment) {
          val planIdStr = payment.metadata["planId"] as? String
              ?: run {
                  log.error("Payment ${payment.id} metadata missing planId")
                  return
              }
          val planId = try {
              UUID.fromString(planIdStr)
          } catch (e: IllegalArgumentException) {
              log.error("Payment ${payment.id} metadata planId is not a valid UUID: $planIdStr")
              return
          }

          val sub = subscriptionService.activateSubscription(payment.user.id!!, planId)
          payment.subscription = sub
          paymentRepository.save(payment)
      }
  }
  ```

  Files: `src/main/kotlin/com/jana/payment/PaymentService.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 13. **Create `SubscriptionController`**

  File: `src/main/kotlin/com/jana/subscription/SubscriptionController.kt`

  ```kotlin
  package com.jana.subscription

  import com.jana.payment.PaymentCheckoutResponse
  import com.jana.payment.PaymentService
  import io.swagger.v3.oas.annotations.Operation
  import io.swagger.v3.oas.annotations.tags.Tag
  import jakarta.validation.Valid
  import org.springframework.http.ResponseEntity
  import org.springframework.security.access.prepost.PreAuthorize
  import org.springframework.security.core.Authentication
  import org.springframework.web.bind.annotation.*
  import java.util.UUID

  private fun Authentication.userId() = UUID.fromString(principal as String)

  @RestController
  @Tag(name = "Subscriptions")
  class SubscriptionController(
      private val subscriptionService: SubscriptionService,
      private val paymentService: PaymentService
  ) {

      // ── Public plan catalogue ─────────────────────────────────────────────────

      @Operation(summary = "List all active subscription plans")
      @GetMapping("/api/v1/subscription-plans")
      fun getActivePlans(): ResponseEntity<List<PlanResponse>> =
          ResponseEntity.ok(subscriptionService.getAllActivePlans())

      @Operation(summary = "Get a subscription plan by ID")
      @GetMapping("/api/v1/subscription-plans/{id}")
      fun getPlanById(@PathVariable id: UUID): ResponseEntity<PlanResponse> =
          ResponseEntity.ok(subscriptionService.getPlanById(id))

      // ── Student subscription management ───────────────────────────────────────

      @Operation(summary = "Get the authenticated student's active subscription")
      @GetMapping("/api/v1/subscriptions/me")
      @PreAuthorize("hasRole('STUDENT')")
      fun getMySubscription(auth: Authentication): ResponseEntity<SubscriptionResponse?> =
          ResponseEntity.ok(subscriptionService.getMySubscription(auth.userId()))

      @Operation(summary = "Get the authenticated student's subscription history")
      @GetMapping("/api/v1/subscriptions/me/history")
      @PreAuthorize("hasRole('STUDENT')")
      fun getMySubscriptionHistory(auth: Authentication): ResponseEntity<List<SubscriptionResponse>> =
          ResponseEntity.ok(subscriptionService.getMySubscriptionHistory(auth.userId()))

      @Operation(summary = "Initiate a subscription purchase (returns a checkout URL)")
      @PostMapping("/api/v1/subscriptions")
      @PreAuthorize("hasRole('STUDENT')")
      fun purchaseSubscription(
          auth: Authentication,
          @Valid @RequestBody request: PurchaseSubscriptionRequest
      ): ResponseEntity<PaymentCheckoutResponse> =
          ResponseEntity.ok(paymentService.initiateSubscriptionPayment(auth.userId(), request.planId))
  }
  ```

  Files: `src/main/kotlin/com/jana/subscription/SubscriptionController.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 14. **Create `PaymentController` and `MockPaymentController`**

  ### `src/main/kotlin/com/jana/payment/PaymentController.kt`

  ```kotlin
  package com.jana.payment

  import io.swagger.v3.oas.annotations.Operation
  import io.swagger.v3.oas.annotations.tags.Tag
  import org.springframework.http.ResponseEntity
  import org.springframework.security.core.Authentication
  import org.springframework.web.bind.annotation.*
  import java.util.UUID

  private fun Authentication.userId() = UUID.fromString(principal as String)

  @RestController
  @RequestMapping("/api/v1/payments")
  @Tag(name = "Payments")
  class PaymentController(
      private val paymentService: PaymentService,
      private val paymentProvider: PaymentProvider
  ) {

      @Operation(summary = "Get a payment by ID (owner only)")
      @GetMapping("/{id}")
      fun getPayment(
          @PathVariable id: UUID,
          auth: Authentication
      ): ResponseEntity<PaymentResponse> =
          ResponseEntity.ok(paymentService.getPayment(id, auth.userId()))

      @Operation(summary = "Receive a payment webhook from a provider")
      @PostMapping("/webhooks/{provider}")
      fun handleWebhook(
          @PathVariable provider: String,
          @RequestHeader headers: Map<String, String>,
          @RequestBody payload: String
      ): ResponseEntity<Void> {
          // Only route to the configured provider; ignore unknown provider paths
          if (!provider.equals(paymentProvider.providerName, ignoreCase = true)) {
              return ResponseEntity.ok().build()
          }
          paymentService.handleWebhook(provider, payload, headers)
          return ResponseEntity.ok().build()
      }
  }
  ```

  ### `src/main/kotlin/com/jana/payment/MockPaymentController.kt`

  Annotate the class with `@Profile("dev")` — this ensures the endpoint only exists when the `dev` profile is active. The GET mock-callback URL is reached by browser redirect, so it must be in SecurityConfig's `permitAll` list (see step 16).

  ```kotlin
  package com.jana.payment

  import com.fasterxml.jackson.databind.ObjectMapper
  import org.springframework.context.annotation.Profile
  import org.springframework.http.ResponseEntity
  import org.springframework.web.bind.annotation.GetMapping
  import org.springframework.web.bind.annotation.RequestMapping
  import org.springframework.web.bind.annotation.RequestParam
  import org.springframework.web.bind.annotation.RestController
  import java.util.UUID

  @RestController
  @RequestMapping("/api/v1/payments")
  @Profile("dev")
  class MockPaymentController(
      private val paymentService: PaymentService,
      private val paymentProvider: PaymentProvider
  ) {

      private val mapper = ObjectMapper()

      @GetMapping("/mock-callback")
      fun mockCallback(@RequestParam paymentId: UUID): ResponseEntity<Map<String, String>> {
          val txnId = "MOCK-TXN-$paymentId"
          // Build a synthetic payment.success webhook payload
          val payload = mapper.writeValueAsString(
              mapOf(
                  "eventId"               to "MOCK-EVT-$paymentId",
                  "eventType"             to "payment.success",
                  "providerTransactionId" to txnId,
                  "amountCents"           to 0L,
                  "currency"              to "EGP"
              )
          )
          paymentService.handleWebhook(paymentProvider.providerName, payload, emptyMap())
          return ResponseEntity.ok(mapOf("message" to "Mock payment confirmed for paymentId=$paymentId"))
      }
  }
  ```

  Files: `src/main/kotlin/com/jana/payment/PaymentController.kt`, `src/main/kotlin/com/jana/payment/MockPaymentController.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 15. **Create `AdminSubscriptionController`**

  File: `src/main/kotlin/com/jana/admin/AdminSubscriptionController.kt`

  ```kotlin
  package com.jana.admin

  import com.jana.subscription.*
  import io.swagger.v3.oas.annotations.Operation
  import io.swagger.v3.oas.annotations.tags.Tag
  import jakarta.validation.Valid
  import org.springframework.http.HttpStatus
  import org.springframework.http.ResponseEntity
  import org.springframework.security.access.prepost.PreAuthorize
  import org.springframework.web.bind.annotation.*
  import java.util.UUID

  @RestController
  @RequestMapping("/api/v1/admin/subscription-plans")
  @PreAuthorize("hasRole('ADMIN')")
  @Tag(name = "Admin")
  class AdminSubscriptionController(
      private val subscriptionService: SubscriptionService
  ) {

      @Operation(summary = "List all subscription plans (including inactive)")
      @GetMapping
      fun getAllPlans(): ResponseEntity<List<PlanResponse>> =
          ResponseEntity.ok(subscriptionService.getAllPlans())

      @Operation(summary = "Create a new subscription plan")
      @PostMapping
      fun createPlan(
          @Valid @RequestBody request: CreatePlanRequest
      ): ResponseEntity<PlanResponse> =
          ResponseEntity.status(HttpStatus.CREATED).body(subscriptionService.createPlan(request))

      @Operation(summary = "Update a subscription plan")
      @PutMapping("/{id}")
      fun updatePlan(
          @PathVariable id: UUID,
          @Valid @RequestBody request: UpdatePlanRequest
      ): ResponseEntity<PlanResponse> =
          ResponseEntity.ok(subscriptionService.updatePlan(id, request))

      @Operation(summary = "Deactivate a subscription plan (soft delete)")
      @DeleteMapping("/{id}")
      fun deactivatePlan(@PathVariable id: UUID): ResponseEntity<Void> {
          subscriptionService.deactivatePlan(id)
          return ResponseEntity.noContent().build()
      }
  }
  ```

  Files: `src/main/kotlin/com/jana/admin/AdminSubscriptionController.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 16. **Update `SecurityConfig` and `BookingService`**

  ### SecurityConfig changes

  In `src/main/kotlin/com/jana/config/SecurityConfig.kt`, inside `authorizeHttpRequests`, make two changes:

  1. Widen the subscription-plans rule from the bare list path to a wildcard path so that `GET /api/v1/subscription-plans/{id}` is also public:
     ```kotlin
     // BEFORE:
     .requestMatchers(HttpMethod.GET, "/api/v1/subscription-plans").permitAll()
     // AFTER:
     .requestMatchers(HttpMethod.GET, "/api/v1/subscription-plans/**").permitAll()
     ```

  2. Add the mock-callback endpoint to `permitAll` immediately below the existing payment-webhooks rule (the endpoint only exists in `dev` profile, but the security rule is harmless in prod since the controller won't be registered):
     ```kotlin
     // After the existing webhooks permitAll:
     .requestMatchers(HttpMethod.GET, "/api/v1/payments/mock-callback").permitAll()
     ```

  ### BookingService changes

  In `src/main/kotlin/com/jana/booking/BookingService.kt`:

  1. Add import: `import com.jana.subscription.StudentSubscriptionRepository`
  2. Add `studentSubscriptionRepository: StudentSubscriptionRepository` as the last constructor parameter.
  3. In `bookLesson`, after the capacity check and before creating the `Booking` object, add the entitlement check:

     ```kotlin
     // ── Subscription / credit entitlement ─────────────────────────────────
     val paymentStatus: PaymentStatus
     if (lesson.price > BigDecimal.ZERO) {
         val activeSubs = studentSubscriptionRepository.findActiveByStudentId(
             studentUserId, Instant.now()
         )
         val activeSub = activeSubs.firstOrNull()
             ?: throw BadRequestException(
                 "No active subscription with available credits. Please subscribe to a plan."
             )
         val lockedSub = studentSubscriptionRepository.findByIdForUpdate(activeSub.id!!)
             .orElseThrow { NotFoundException("Subscription not found") }
         if (lockedSub.remainingCredits <= 0)
             throw BadRequestException("Your subscription has no remaining lesson credits.")
         // Credit will be decremented after booking is saved (see below)
         paymentStatus = PaymentStatus.PAID
     } else {
         paymentStatus = PaymentStatus.WAIVED
     }
     ```

     Then change the booking creation to use `paymentStatus` variable (not hardcoded `PENDING`):
     ```kotlin
     val booking = Booking(
         lesson        = lesson,
         student       = user,
         status        = BookingStatus.CONFIRMED,
         paymentStatus = paymentStatus,
         bookedAt      = Instant.now()
     )
     val saved = bookingRepository.save(booking)

     // Decrement credit after booking is committed
     if (lesson.price > BigDecimal.ZERO) {
         // lockedSub was obtained above; decrement under pessimistic lock
         lockedSub.remainingCredits -= 1
         studentSubscriptionRepository.save(lockedSub)
     }
     return saved.toResponse()
     ```

     **Note**: `lockedSub` is a local variable only in scope when `lesson.price > 0`. The `paymentStatus` variable bridges the if/else. Restructure the method so that `lockedSub` is accessible in the post-save block, e.g. by declaring it as `var lockedSub: StudentSubscription? = null` before the if-block and assigning inside.

  4. In `cancelBooking`, after `bookingRepository.save(booking)`, add the credit refund:

     ```kotlin
     // ── Credit refund on cancellation ─────────────────────────────────────
     if (booking.paymentStatus == PaymentStatus.PAID) {
         val activeSubs = studentSubscriptionRepository.findActiveByStudentId(
             booking.student.id!!, Instant.now()
         )
         val currentSub = activeSubs.firstOrNull()
         if (currentSub != null) {
             val lockedSub = studentSubscriptionRepository.findByIdForUpdate(currentSub.id!!)
                 .orElse(null)
             if (lockedSub != null) {
                 lockedSub.remainingCredits = minOf(
                     lockedSub.remainingCredits + 1,
                     lockedSub.plan.lessonCredits
                 )
                 studentSubscriptionRepository.save(lockedSub)
             }
         }
         // If no active subscription exists at cancellation time, credit is not refunded
         // (subscription may have expired; this is by design).
     }
     ```

  5. Add required imports at the top:
     - `import java.math.BigDecimal`
     - `import com.jana.subscription.StudentSubscriptionRepository`
     - `import com.jana.subscription.StudentSubscription`

  Files: `src/main/kotlin/com/jana/config/SecurityConfig.kt`, `src/main/kotlin/com/jana/booking/BookingService.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 17. **Update `StudentController`**

  Inject `SubscriptionService` into `StudentController` and add the `GET /api/v1/students/me/subscriptions` endpoint.

  In `src/main/kotlin/com/jana/student/StudentController.kt`:

  1. Add import: `import com.jana.subscription.SubscriptionService`, `import com.jana.subscription.SubscriptionResponse`
  2. Add `private val subscriptionService: SubscriptionService` to constructor.
  3. Add method:

  ```kotlin
  @Operation(summary = "Get the authenticated student's active subscription")
  @GetMapping("/me/subscriptions")
  @PreAuthorize("hasRole('STUDENT')")
  fun getMySubscription(auth: Authentication): ResponseEntity<SubscriptionResponse?> =
      ResponseEntity.ok(subscriptionService.getMySubscription(auth.userId()))
  ```

  Files: `src/main/kotlin/com/jana/student/StudentController.kt`

  Verify: `.\gradlew.bat compileKotlin --no-daemon`

---

- [ ] 18. **Update existing `BookingServiceTest.setUp()` to compile after the new constructor parameter**

  In `src/test/kotlin/com/jana/booking/BookingServiceTest.kt`:

  1. Add import: `import com.jana.subscription.StudentSubscriptionRepository`
  2. Add field: `private lateinit var studentSubscriptionRepository: StudentSubscriptionRepository`
  3. In `setUp()`, add `studentSubscriptionRepository = mockk()` and pass it to the `BookingService` constructor:

  ```kotlin
  bookingService = BookingService(
      bookingRepository           = bookingRepository,
      lessonRepository            = lessonRepository,
      userRepository              = userRepository,
      teacherRepository           = teacherRepository,
      studentRepository           = studentRepository,
      studentSubscriptionRepository = studentSubscriptionRepository
  )
  ```

  Existing test cases use `lesson.price = BigDecimal.ZERO` via `buildLessonMock`, so the new subscription path is never reached; no other test logic needs to change.

  Files: `src/test/kotlin/com/jana/booking/BookingServiceTest.kt`

  Verify: `.\gradlew.bat test --tests "com.jana.booking.BookingServiceTest" --no-daemon` — all existing tests pass.

---

- [ ] 19. **Write `SubscriptionServiceTest`**

  File: `src/test/kotlin/com/jana/subscription/SubscriptionServiceTest.kt`

  Follow the pattern from `SubjectServiceTest`: plain MockK mocks, no Spring context, `@BeforeEach setUp()` creates everything manually.

  Test cases to implement:

  - `getAllActivePlans_returnsOnlyActivePlans`: stub `findAllByStatus(ACTIVE)` to return one plan, verify result size = 1 and status = ACTIVE.
  - `createPlan_success`: stub `existsByNameIgnoreCase` = false, `save` returns the plan, verify `PlanResponse` has correct name.
  - `createPlan_duplicateName_throwsConflict`: stub `existsByNameIgnoreCase` = true, assert `ConflictException` is thrown.
  - `activateSubscription_setsCorrectEndAt`: stub `userRepository.findById`, `subscriptionPlanRepository.findById` (plan with `durationDays = 30`), `studentSubscriptionRepository.save`. Assert that the saved `StudentSubscription`'s `endAt` is approximately `now + 30 days` (within 1 second tolerance using `ChronoUnit.DAYS.between(now, savedSub.endAt) == 30L`).
  - `deactivatePlan_setsInactive`: stub `findById` returns a plan with `status = ACTIVE`, `save` captures the argument, assert the saved plan has `status = INACTIVE`.

  Files: `src/test/kotlin/com/jana/subscription/SubscriptionServiceTest.kt`

  Verify: `.\gradlew.bat test --tests "com.jana.subscription.SubscriptionServiceTest" --no-daemon`

---

- [ ] 20. **Write `PaymentServiceTest`**

  File: `src/test/kotlin/com/jana/payment/PaymentServiceTest.kt`

  Follow the same MockK pattern. The service constructor has 8 params; mock all of them.

  Test cases to implement (each tests one specific behaviour):

  - `initiateSubscriptionPayment_success_returnCheckoutUrl`: stub user, active plan, no existing active sub with that planId, `paymentRepository.save` returns a payment with an id, `paymentProvider.initiatePayment` returns `PaymentInitiationResult("http://checkout", "TXN-123")`. Assert returned `PaymentCheckoutResponse.checkoutUrl == "http://checkout"`.

  - `initiateSubscriptionPayment_inactivePlan_throwsBadRequest`: stub plan with `status = INACTIVE`, assert `BadRequestException` thrown.

  - `handleWebhook_paymentSuccess_activatesSubscription`: stub `verifyAndParseWebhook` to return a `WebhookParseResult` with `eventType = "payment.success"`, `existsByProviderAndEventId` = false, `webhookEventRepository.save` captures the event, `paymentRepository.findByProviderTransactionId` returns a pending payment. Use `every { subscriptionService.activateSubscription(any(), any()) } returns mockk<com.jana.subscription.StudentSubscription>()`. Assert `payment.status = PAID` after the call and `webhookEventRepository.save` was called twice (once before, once after).

  - `handleWebhook_duplicateEventId_isIdempotent`: stub `verifyAndParseWebhook` returns valid result, `existsByProviderAndEventId` = **true**. Assert `paymentRepository.findByProviderTransactionId` is **never** called.

  - `handleWebhook_invalidSignature_returnsQuietly`: stub `verifyAndParseWebhook` returns **null**. Assert no repository methods are called.

  - `handleWebhook_unknownTransaction_logsAndContinues`: stub `verifyAndParseWebhook` returns valid result, `existsByProviderAndEventId` = false, `webhookEventRepository.save` ok, `paymentRepository.findByProviderTransactionId` returns `Optional.empty()`. Assert no exception is thrown, and `webhookEventRepository.save` is called twice (once to record event, once to mark it processed).

  - `getPayment_wrongUser_throwsForbidden`: stub `paymentRepository.findById` returns a payment whose `user.id` != the requesting userId. Assert `ForbiddenException` thrown.

  **Important**: `PaymentService` has a private `activateSubscriptionFromPayment` that calls `subscriptionService.activateSubscription`. In the success test, mock `subscriptionService.activateSubscription` with `every { subscriptionService.activateSubscription(any(), any()) } returns <mock>`. Also mock `paymentRepository.save(any())` with `every { paymentRepository.save(any()) } answers { firstArg() }`.

  Files: `src/test/kotlin/com/jana/payment/PaymentServiceTest.kt`

  Verify: `.\gradlew.bat test --tests "com.jana.payment.PaymentServiceTest" --no-daemon`

---

- [ ] 21. **Write `BookingServiceEntitlementTest`**

  File: `src/test/kotlin/com/jana/booking/BookingServiceEntitlementTest.kt`

  This is a focused test class for the subscription/credit logic added to `BookingService`. It reuses the `buildLessonMock` helper pattern from `BookingServiceTest` but defines it locally (or uses a shared test utility if one exists).

  Constructor mirrors the updated `BookingService` (6 params including `studentSubscriptionRepository`).

  Test cases:

  - `bookLesson_freeLesson_noSubscriptionRequired`: lesson `price = BigDecimal.ZERO`. Assert `bookLesson` completes without touching `studentSubscriptionRepository` (use `verify(exactly = 0) { studentSubscriptionRepository.findActiveByStudentId(any(), any()) }`). Also assert returned `BookingResponse.paymentStatus == PaymentStatus.WAIVED`.

  - `bookLesson_paidLesson_noActiveSubscription_throwsBadRequest`: lesson `price = BigDecimal("100")`. Stub `studentSubscriptionRepository.findActiveByStudentId` returns empty list. Assert `BadRequestException` with message containing "No active subscription".

  - `bookLesson_paidLesson_noCreditsLeft_throwsBadRequest`: lesson `price = BigDecimal("100")`. `findActiveByStudentId` returns a subscription mock, `findByIdForUpdate` returns a locked sub with `remainingCredits = 0`. Assert `BadRequestException` with message containing "no remaining lesson credits".

  - `bookLesson_paidLesson_deductsOneCredit`: lesson `price = BigDecimal("100")`. Fully stub the happy path. `findByIdForUpdate` returns a locked sub with `remainingCredits = 3`. After `bookLesson`, assert `lockedSub.remainingCredits == 2` and `studentSubscriptionRepository.save(lockedSub)` was called once. Also assert returned `BookingResponse.paymentStatus == PaymentStatus.PAID`.

  - `cancelBooking_paidLesson_refundsOneCredit`: Create a `Booking` with `paymentStatus = PaymentStatus.PAID`. Stub `findActiveByStudentId` returns a subscription, `findByIdForUpdate` returns locked sub with `remainingCredits = 2`, `plan.lessonCredits = 5`. After `cancelBooking`, assert `lockedSub.remainingCredits == 3`.

  - `cancelBooking_freeLesson_noRefund`: Create a `Booking` with `paymentStatus = PaymentStatus.WAIVED`. After `cancelBooking`, assert `studentSubscriptionRepository.findActiveByStudentId` is **never** called.

  **Gotcha for PAID mock in saveBookingMock**: The booking returned by `bookingRepository.save(any())` needs `paymentStatus = PaymentStatus.PAID` for the paid-lesson tests. Use a `slot<Booking>()` to capture the saved booking entity and verify what was set on it, or configure the mock to return a booking whose `paymentStatus` is what was actually set.

  Files: `src/test/kotlin/com/jana/booking/BookingServiceEntitlementTest.kt`

  Verify: `.\gradlew.bat test --tests "com.jana.booking.BookingServiceEntitlementTest" --no-daemon`

---

- [ ] 22. **Full compile + test run**

  ```
  .\gradlew.bat compileKotlin --no-daemon
  .\gradlew.bat test --no-daemon
  ```

  Docker-dependent tests (Testcontainers) require a running Docker daemon. If Docker is unavailable, run unit tests only:
  ```
  .\gradlew.bat test --tests "com.jana.subscription.*" --tests "com.jana.payment.*" --tests "com.jana.booking.BookingServiceTest" --tests "com.jana.booking.BookingServiceEntitlementTest" --no-daemon
  ```

  All unit tests must pass. Testcontainers-based tests (like `BookingConcurrencyTest`) may fail if Docker is unavailable — that is expected and not a blocker for this phase.

---

- [ ] 23. **Update `README.md` Phase Status table**

  Change Phase 6 row from `⏳ Pending` to `✅ Done`:

  ```markdown
  | Phase 6 | Subscriptions & payments | ✅ Done |
  ```

  Files: `README.md`

  Verify: visual inspection.

---

- [ ] 24. **Commit**

  Stage all new and modified files, then commit with the message:

  ```
  feat: implement Phase 6 — subscriptions, payment abstraction, credit ledger, booking entitlement
  ```

  Do NOT push (the task says commit locally on the branch, never push).

---

## Cross-cutting gotchas and decisions summary

| Gotcha | Decision |
|---|---|
| `booking.PaymentStatus` and `payment.PaymentStatus` have the same simple name | They live in separate packages; no file imports both simultaneously, so no alias needed in practice. If a future file imports both, use `import com.jana.payment.PaymentStatus as ProviderPaymentStatus`. |
| `JsonbMapType` uses `Types.VARCHAR` for `getSqlType()` but `Types.OTHER` on set | SQL column is `JSONB`; `@Column(columnDefinition = "jsonb")` on the Kotlin field is correct. The `@org.hibernate.annotations.Type(JsonbMapType::class)` annotation handles serialisation. |
| `findActiveByStudentId` could have multiple rows | Returns `List<StudentSubscription>`. All callers use `.firstOrNull()`. |
| `WebhookEvent` has no `updated_at` | Does NOT extend `BaseEntity`. Maps its own `@Id` and `@CreationTimestamp`. |
| `MockPaymentProvider` must not be a double bean | No `@Component` annotation on the class; registered only via `@Bean @ConditionalOnMissingBean` in `PaymentProviderConfig`. |
| `@Profile("dev")` only works at class level | `MockPaymentController` is a separate `@Profile("dev") @RestController` class. |
| `GET /api/v1/payments/mock-callback` needs `permitAll` for browser redirect | Added unconditionally to `SecurityConfig`; harmless in prod since the controller won't be registered. |
| `@ConfigurationPropertiesScan` already on `JanaApplication` | No `@EnableConfigurationProperties` needed for `PaymentProperties`; just add the class with `@ConfigurationProperties`. |
| `BookingService` constructor gains a 6th param | `BookingServiceTest.setUp()` must add `studentSubscriptionRepository = mockk()`. |
| `BigDecimal` comparison `lesson.price > BigDecimal.ZERO` | Works in Kotlin because `BigDecimal` implements `Comparable<BigDecimal>`. |
| Credit decrement needs PESSIMISTIC_WRITE lock | Use `findByIdForUpdate` (which uses `@Lock(PESSIMISTIC_WRITE)`) on `StudentSubscriptionRepository`, same pattern as `LessonRepository.findByIdForUpdate`. |
| Subscription activation is ONLY via webhook, never from client | `activateSubscription` is package-visible from `SubscriptionService`; it is called only by `PaymentService.activateSubscriptionFromPayment`. The `POST /api/v1/subscriptions` endpoint returns a checkout URL, not an activated subscription. |
| Plans are deactivated, never deleted | `AdminSubscriptionController.deactivatePlan` calls `subscriptionService.deactivatePlan` which sets `status = INACTIVE`. The `DELETE /{id}` HTTP verb is used but the underlying action is a soft-deactivation, not a row delete. |
