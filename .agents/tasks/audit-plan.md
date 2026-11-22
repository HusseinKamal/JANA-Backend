# Implementation Plan — Module 4: Audit Logs

## Codebase findings

### Authentication pattern
Every controller declares its own local private extension:
```kotlin
private fun Authentication.userId() = UUID.fromString(principal as String)
```
Found in `AiController.kt` and `AuthController.kt`. Must be reproduced in every controller file that needs it. The JWT filter stores `userId.toString()` as `principal` in `UsernamePasswordAuthenticationToken`.

### Existing service constructor signatures (exact, before changes)
```kotlin
// LessonService
LessonService(lessonRepository, teacherRepository, subjectRepository, availabilityRepository,
              exceptionRepository, teacherSubjectRepository, bookingRepository,
              zoomMeetingService, zoomMeetingRepository, eventPublisher)

// BookingService
BookingService(bookingRepository, lessonRepository, userRepository, teacherRepository,
               studentRepository, studentSubscriptionRepository, eventPublisher)

// PaymentService
PaymentService(paymentProvider, paymentRepository, webhookEventRepository, webhookEventRecorder,
               subscriptionPlanRepository, studentSubscriptionRepository, subscriptionService,
               userRepository, paymentProperties, eventPublisher)

// SubscriptionService
SubscriptionService(subscriptionPlanRepository, studentSubscriptionRepository, userRepository)

// PayoutService
PayoutService(payoutRepository, teacherRepository, lessonRepository, bookingRepository)

// ReviewService
ReviewService(reviewRepository, lessonRepository, bookingRepository, userRepository, teacherService)
```

### Method signatures that gain new parameters
```kotlin
// PayoutService — add default-null actorId to avoid breaking callers
fun createPayout(request: CreatePayoutRequest, actorId: UUID? = null): PayoutResponse
fun updatePayoutStatus(payoutId: UUID, request: UpdatePayoutStatusRequest, actorId: UUID? = null): PayoutResponse

// ReviewService — add default-null actorId
fun adminDeleteReview(reviewId: UUID, actorId: UUID? = null)
```
All other service methods that emit audit events (LessonService, BookingService, PaymentService, SubscriptionService) already carry the actor's userId in their existing parameters; no signature changes are needed.

### Test files whose @BeforeEach constructor call must be extended
| File | Current SUT constructor call | Change needed |
|------|------------------------------|---------------|
| `LessonServiceTest.kt` | `LessonService(lessonRepository, ..., eventPublisher)` | append `auditLogService` |
| `BookingServiceTest.kt` | `BookingService(bookingRepository, ..., eventPublisher)` | append `auditLogService` |
| `PaymentServiceTest.kt` | `PaymentService(paymentProvider, ..., eventPublisher)` | append `auditLogService` |
| `SubscriptionServiceTest.kt` | `SubscriptionService(subscriptionPlanRepository, studentSubscriptionRepository, userRepository)` | append `auditLogService` |
| `PayoutServiceTest.kt` | `PayoutService(payoutRepository, teacherRepository, lessonRepository, bookingRepository)` | append `auditLogService` |
| `ReviewServiceTest.kt` | `ReviewService(reviewRepository, lessonRepository, bookingRepository, userRepository, teacherService)` | append `auditLogService` |

### updateRevenueShare endpoint
**Does not exist.** `revenueSharePct` lives on `TeacherProfile` and is read in `PayoutService`, but there is no PUT endpoint to update it in `AdminPayoutController`, `AdminUserController`, or `TeacherService`. **Future work** — when the endpoint is added, it should call `auditLogService.record(actorId, AuditAction.ADMIN_REVENUE_SHARE_CHANGED, "TEACHER_PROFILE", teacherProfileId.toString(), oldValue, newValue)`.

---

## Implementation plan

- [ ] 1. Create V15 migration file.
      Add `src/main/resources/db/migration/V15__audit_logs.sql` with the schema below (copy exactly to avoid Flyway checksum issues):
      ```sql
      CREATE TABLE audit_logs (
          id          UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
          actor_id    UUID,
          actor_email VARCHAR(255),
          actor_role  VARCHAR(20),
          action      VARCHAR(100)  NOT NULL,
          entity_type VARCHAR(50),
          entity_id   VARCHAR(255),
          old_value   JSONB,
          new_value   JSONB,
          ip_address  VARCHAR(50),
          created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
      );
      CREATE INDEX idx_audit_logs_actor_id              ON audit_logs (actor_id);
      CREATE INDEX idx_audit_logs_action                ON audit_logs (action);
      CREATE INDEX idx_audit_logs_entity                ON audit_logs (entity_type, entity_id);
      CREATE INDEX idx_audit_logs_created_at_desc       ON audit_logs (created_at DESC);
      ```
      Files: `src/main/resources/db/migration/V15__audit_logs.sql`
      Verify: `./gradlew test` — Flyway runs in-memory on test startup, migration applies cleanly.

- [ ] 2. Create AuditAction constants.
      Create `src/main/kotlin/com/jana/audit/AuditAction.kt` as a Kotlin `object` with `const val` entries. Must cover every action wired in this plan:
      ```
      ADMIN_ROLE_CHANGED, ADMIN_STATUS_CHANGED, ADMIN_TEACHER_APPROVED,
      LESSON_CREATED, LESSON_STARTED, LESSON_COMPLETED, LESSON_CANCELLED,
      BOOKING_CONFIRMED, BOOKING_CANCELLED,
      PAYMENT_PAID, PAYMENT_FAILED, PAYMENT_REFUNDED,
      SUBSCRIPTION_ACTIVATED,
      PAYOUT_CREATED, PAYOUT_STATUS_CHANGED,
      REVIEW_DELETED
      ```
      Files: `src/main/kotlin/com/jana/audit/AuditAction.kt`
      Verify: `./gradlew compileKotlin` — compiles with no errors.

- [ ] 3. Create AuditLog entity.
      Create `src/main/kotlin/com/jana/audit/AuditLog.kt`. Must NOT extend BaseEntity (spec requirement: immutable creation-only record, no updatedAt). Fields map to V15 columns:
      ```kotlin
      @Entity
      @Table(name = "audit_logs")
      class AuditLog(
          @Id @GeneratedValue(strategy = GenerationType.UUID)
          var id: UUID? = null,

          @Column(name = "actor_id") var actorId: UUID? = null,
          @Column(name = "actor_email") var actorEmail: String? = null,
          @Column(name = "actor_role") var actorRole: String? = null,

          @Column(name = "action", nullable = false) var action: String,

          @Column(name = "entity_type") var entityType: String? = null,
          @Column(name = "entity_id") var entityId: String? = null,

          @Type(JsonbMapType::class)
          @Column(name = "old_value", columnDefinition = "jsonb")
          var oldValue: Map<String, Any?>? = null,

          @Type(JsonbMapType::class)
          @Column(name = "new_value", columnDefinition = "jsonb")
          var newValue: Map<String, Any?>? = null,

          @Column(name = "ip_address") var ipAddress: String? = null,

          @CreationTimestamp
          @Column(name = "created_at", updatable = false, nullable = false)
          var createdAt: Instant? = null
      )
      ```
      Import `com.jana.common.JsonbMapType` and `org.hibernate.annotations.Type` for the JSONB mapping (same pattern used in existing entities). The `@Type` annotation takes the class reference — check existing code for exact Hibernate 6 syntax used in the project.
      Files: `src/main/kotlin/com/jana/audit/AuditLog.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 4. Create AuditLogRepository with findFiltered JPQL.
      Create `src/main/kotlin/com/jana/audit/AuditLogRepository.kt`:
      ```kotlin
      interface AuditLogRepository : JpaRepository<AuditLog, UUID> {

          @Query("""
              SELECT a FROM AuditLog a
              WHERE (:actorId IS NULL OR a.actorId = :actorId)
                AND (:action IS NULL OR a.action = :action)
                AND (:entityType IS NULL OR a.entityType = :entityType)
                AND (:entityId IS NULL OR a.entityId = :entityId)
                AND (:from IS NULL OR a.createdAt >= :from)
                AND (:to IS NULL OR a.createdAt <= :to)
              ORDER BY a.createdAt DESC
          """)
          fun findFiltered(
              @Param("actorId")    actorId:    UUID?,
              @Param("action")     action:     String?,
              @Param("entityType") entityType: String?,
              @Param("entityId")   entityId:   String?,
              @Param("from")       from:       Instant?,
              @Param("to")         to:         Instant?,
              pageable: Pageable
          ): Page<AuditLog>
      }
      ```
      Files: `src/main/kotlin/com/jana/audit/AuditLogRepository.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 5. Create AuditLogDtos.
      Create `src/main/kotlin/com/jana/audit/AuditLogDtos.kt` with `AuditLogResponse` data class and `fun AuditLog.toResponse()` extension:
      ```kotlin
      data class AuditLogResponse(
          val id: UUID,
          val actorId: UUID?,
          val actorEmail: String?,
          val actorRole: String?,
          val action: String,
          val entityType: String?,
          val entityId: String?,
          val oldValue: Map<String, Any?>?,
          val newValue: Map<String, Any?>?,
          val ipAddress: String?,
          val createdAt: Instant
      )

      fun AuditLog.toResponse() = AuditLogResponse(
          id = id!!, actorId = actorId, actorEmail = actorEmail,
          actorRole = actorRole, action = action, entityType = entityType,
          entityId = entityId, oldValue = oldValue, newValue = newValue,
          ipAddress = ipAddress, createdAt = createdAt!!
      )
      ```
      Files: `src/main/kotlin/com/jana/audit/AuditLogDtos.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 6. Create AuditLogService.
      Create `src/main/kotlin/com/jana/audit/AuditLogService.kt`. Critical constraints from spec:
      - `record()` runs in `Propagation.REQUIRES_NEW` (independent transaction; never rolls back caller's transaction)
      - Never throws — wrap entire body in `try/catch(Exception)` and `log.warn(...)`
      - Denormalizes actor: if `actorId != null`, load `User` from `UserRepository` to populate `actorEmail` and `actorRole`; if user not found, log warning and use `null` for both
      ```kotlin
      @Service
      class AuditLogService(
          private val auditLogRepository: AuditLogRepository,
          private val userRepository: UserRepository
      ) {
          private val log = LoggerFactory.getLogger(AuditLogService::class.java)

          @Transactional(propagation = Propagation.REQUIRES_NEW)
          fun record(
              actorId: UUID?,
              action: String,
              entityType: String? = null,
              entityId: String? = null,
              oldValue: Map<String, Any?>? = null,
              newValue: Map<String, Any?>? = null,
              ipAddress: String? = null
          ) {
              try {
                  var actorEmail: String? = null
                  var actorRole: String? = null
                  if (actorId != null) {
                      val user = userRepository.findById(actorId).orElse(null)
                      if (user == null) {
                          log.warn("AuditLogService.record: actor $actorId not found — recording without email/role")
                      } else {
                          actorEmail = user.email
                          actorRole  = user.role.name
                      }
                  }
                  auditLogRepository.save(AuditLog(
                      actorId    = actorId,
                      actorEmail = actorEmail,
                      actorRole  = actorRole,
                      action     = action,
                      entityType = entityType,
                      entityId   = entityId,
                      oldValue   = oldValue,
                      newValue   = newValue,
                      ipAddress  = ipAddress
                  ))
              } catch (e: Exception) {
                  log.warn("AuditLogService.record failed for action=$action: ${e.message}")
              }
          }

          @Transactional(readOnly = true)
          fun findFiltered(
              actorId:    UUID?,
              action:     String?,
              entityType: String?,
              entityId:   String?,
              from:       Instant?,
              to:         Instant?,
              pageable:   Pageable
          ): Page<AuditLogResponse> =
              auditLogRepository.findFiltered(actorId, action, entityType, entityId, from, to, pageable)
                  .map { it.toResponse() }
      }
      ```
      Files: `src/main/kotlin/com/jana/audit/AuditLogService.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 7. Create AuditLogController.
      Create `src/main/kotlin/com/jana/audit/AuditLogController.kt`. Standalone read-only admin endpoint. Add `private fun Authentication.userId()` extension locally (same pattern as AiController). All filter params are `@RequestParam` optionals:
      ```kotlin
      @RestController
      @RequestMapping("/api/v1/admin/audit-logs")
      @PreAuthorize("hasRole('ADMIN')")
      @Tag(name = "Admin")
      class AuditLogController(private val auditLogService: AuditLogService) {

          @GetMapping
          fun listAuditLogs(
              @RequestParam actorId:    UUID?   = null,
              @RequestParam action:     String? = null,
              @RequestParam entityType: String? = null,
              @RequestParam entityId:   String? = null,
              @RequestParam from:       Instant? = null,
              @RequestParam to:         Instant? = null,
              @RequestParam(defaultValue = "0")  page: Int,
              @RequestParam(defaultValue = "20") size: Int
          ): ResponseEntity<Page<AuditLogResponse>> =
              ResponseEntity.ok(
                  auditLogService.findFiltered(
                      actorId, action, entityType, entityId, from, to,
                      PageRequest.of(page, size)
                  )
              )
      }
      ```
      Files: `src/main/kotlin/com/jana/audit/AuditLogController.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 8. Wire AuditLogService into LessonService, BookingService, PaymentService, SubscriptionService.
      These four services have no signature changes — only new constructor parameter and new audit calls.

      **LessonService** — add `private val auditLogService: AuditLogService` to constructor; add calls:
      - `createLesson`: after `lessonRepository.save(lesson)`, call `auditLogService.record(userId, AuditAction.LESSON_CREATED, "LESSON", lesson.id!!.toString(), newValue = mapOf("title" to lesson.title, "status" to lesson.status.name))`
      - `startLesson`: after `lessonRepository.save(saved)`, call `auditLogService.record(userId, AuditAction.LESSON_STARTED, "LESSON", lessonId.toString())`
      - `completeLesson`: after `lessonRepository.save(saved)`, call `auditLogService.record(userId, AuditAction.LESSON_COMPLETED, "LESSON", lessonId.toString())`
      - `cancelLesson`: after `lessonRepository.save(lesson)`, call `auditLogService.record(userId, AuditAction.LESSON_CANCELLED, "LESSON", lessonId.toString())`

      **BookingService** — add `private val auditLogService: AuditLogService` to constructor; add calls:
      - `bookLesson`: after `bookingRepository.save(booking)`, call `auditLogService.record(studentUserId, AuditAction.BOOKING_CONFIRMED, "BOOKING", saved.id!!.toString(), newValue = mapOf("lessonId" to req.lessonId.toString()))`
      - `cancelBooking`: after `bookingRepository.save(booking)`, call `auditLogService.record(studentUserId, AuditAction.BOOKING_CANCELLED, "BOOKING", bookingId.toString())`

      **PaymentService** — add `private val auditLogService: AuditLogService` to constructor; add calls inside `handleWebhook`:
      - `"payment.success"` branch (after `paymentRepository.save`): `auditLogService.record(null, AuditAction.PAYMENT_PAID, "PAYMENT", payment.id!!.toString(), newValue = mapOf("providerTxnId" to parsed.providerTransactionId))`
      - `"payment.failed"` branch: `auditLogService.record(null, AuditAction.PAYMENT_FAILED, "PAYMENT", payment.id!!.toString())`
      - `"payment.refunded"` branch: `auditLogService.record(null, AuditAction.PAYMENT_REFUNDED, "PAYMENT", payment.id!!.toString())`

      **SubscriptionService** — add `private val auditLogService: AuditLogService` to constructor; in `activateSubscription`, after `studentSubscriptionRepository.save(sub)`, call `auditLogService.record(null, AuditAction.SUBSCRIPTION_ACTIVATED, "SUBSCRIPTION", sub.id!!.toString(), newValue = mapOf("studentId" to studentId.toString(), "planId" to planId.toString()))`

      Files: `LessonService.kt`, `BookingService.kt`, `PaymentService.kt`, `SubscriptionService.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 9. Wire AuditLogService into PayoutService and ReviewService; update AdminPayoutController and AdminReviewController.
      These require both signature additions and controller-side auth plumbing.

      **PayoutService** — add `private val auditLogService: AuditLogService` to constructor:
      - `createPayout(request: CreatePayoutRequest, actorId: UUID? = null): PayoutResponse` — after `payoutRepository.save(payout)`, call `auditLogService.record(actorId, AuditAction.PAYOUT_CREATED, "PAYOUT", payout.id!!.toString(), newValue = mapOf("teacherId" to request.teacherProfileId.toString(), "amount" to request.amount.toString(), "channel" to (request.channel?.name ?: "BANK_TRANSFER")))`
      - `updatePayoutStatus(payoutId: UUID, request: UpdatePayoutStatusRequest, actorId: UUID? = null): PayoutResponse` — after `payoutRepository.save(payout)`, call `auditLogService.record(actorId, AuditAction.PAYOUT_STATUS_CHANGED, "PAYOUT", payoutId.toString(), newValue = mapOf("status" to request.status.name))`

      **ReviewService** — add `private val auditLogService: AuditLogService` to constructor:
      - `adminDeleteReview(reviewId: UUID, actorId: UUID? = null)` — before deletion, capture `teacherProfileId` as before; after `reviewRepository.delete(review)`, call `auditLogService.record(actorId, AuditAction.REVIEW_DELETED, "REVIEW", reviewId.toString())`

      **AdminPayoutController** — add `private fun Authentication.userId()` extension; add `auth: Authentication` parameter to `createPayout` and `updatePayoutStatus`, and pass `auth.userId()` as `actorId`:
      ```kotlin
      fun createPayout(auth: Authentication, @Valid @RequestBody request: CreatePayoutRequest) =
          ResponseEntity.status(HttpStatus.CREATED).body(payoutService.createPayout(request, auth.userId()))

      fun updatePayoutStatus(auth: Authentication, @PathVariable id: UUID, @Valid @RequestBody request: UpdatePayoutStatusRequest) =
          ResponseEntity.ok(payoutService.updatePayoutStatus(id, request, auth.userId()))
      ```

      **AdminReviewController** — add `private fun Authentication.userId()` extension; add `auth: Authentication` parameter to `deleteReview`, pass `auth.userId()`:
      ```kotlin
      fun deleteReview(auth: Authentication, @PathVariable reviewId: UUID): ResponseEntity<Void> {
          reviewService.adminDeleteReview(reviewId, auth.userId())
          return ResponseEntity.noContent().build()
      }
      ```

      Files: `PayoutService.kt`, `ReviewService.kt`, `AdminPayoutController.kt`, `AdminReviewController.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 10. Update AdminUserController to audit admin user operations.
      Add `private fun Authentication.userId()` extension; inject `AuditLogService`; add `auth: Authentication` to `changeRole`, `changeStatus`, and `approveTeacher`:
      - `changeRole`: after `userRepository.save(user)`, call `auditLogService.record(auth.userId(), AuditAction.ADMIN_ROLE_CHANGED, "USER", id.toString(), newValue = mapOf("role" to request.role.name))`
      - `changeStatus`: after `userRepository.save(user)`, call `auditLogService.record(auth.userId(), AuditAction.ADMIN_STATUS_CHANGED, "USER", id.toString(), newValue = mapOf("status" to request.status.name))`
      - `approveTeacher`: after `teacherRepository.save(profile)`, call `auditLogService.record(auth.userId(), AuditAction.ADMIN_TEACHER_APPROVED, "TEACHER_PROFILE", profile.id!!.toString())`

      Files: `src/main/kotlin/com/jana/admin/AdminUserController.kt`
      Verify: `./gradlew compileKotlin`

- [ ] 11. Update the six existing service test files to inject a relaxed AuditLogService mock.
      In each test's `@BeforeEach setUp()` block:
      1. Add `private lateinit var auditLogService: com.jana.audit.AuditLogService` to the test class fields.
      2. In `setUp()`, assign `auditLogService = mockk(relaxed = true)` (relaxed = true means all calls return defaults; no need to stub every audit call).
      3. Add `auditLogService = auditLogService` as the last named argument to the SUT constructor.

      Files:
      - `src/test/kotlin/com/jana/lesson/LessonServiceTest.kt`
      - `src/test/kotlin/com/jana/booking/BookingServiceTest.kt`
      - `src/test/kotlin/com/jana/payment/PaymentServiceTest.kt`
      - `src/test/kotlin/com/jana/subscription/SubscriptionServiceTest.kt`
      - `src/test/kotlin/com/jana/payout/PayoutServiceTest.kt`
      - `src/test/kotlin/com/jana/review/ReviewServiceTest.kt`

      Note: `PayoutServiceTest` also needs the two tests that call `createPayout(request)` or `updatePayoutStatus(id, request)` to remain valid — the new default-null `actorId` parameter means the existing calls compile unchanged. The only change is the constructor call in `setUp()`.
      Verify: `./gradlew test` — all previously-passing tests continue to pass.

- [ ] 12. Create AuditLogServiceTest with 5 tests.
      Create `src/test/kotlin/com/jana/audit/AuditLogServiceTest.kt`. Use `mockk()` for `AuditLogRepository` and `UserRepository`. Build service manually in `@BeforeEach`. Tests:

      1. **`record_withValidActor_savesAuditLogWithEmailAndRole`** — stub `userRepository.findById(actorId)` to return a `User` mock with `email = "admin@test.com"` and `role = UserRole.ADMIN`; stub `auditLogRepository.save(any())` to return first arg; call `record(actorId, AuditAction.ADMIN_ROLE_CHANGED, "USER", targetId.toString())`; verify `auditLogRepository.save` called with `actorEmail = "admin@test.com"` and `actorRole = "ADMIN"`.

      2. **`record_withNullActor_savesWithNullEmailAndRole`** — call `record(null, AuditAction.PAYMENT_PAID, "PAYMENT", paymentId.toString())`; verify `auditLogRepository.save` called with `actorId = null`, `actorEmail = null`, `actorRole = null`.

      3. **`record_actorNotFound_savesWithNullEmailAndRole`** — stub `userRepository.findById(unknownId)` to return `Optional.empty()`; call `record(unknownId, ...)`; verify save is called (no exception thrown), `actorEmail` is null.

      4. **`record_exceptionDuringSave_doesNotThrow`** — stub `userRepository.findById` to return a user mock; stub `auditLogRepository.save(any())` to throw `RuntimeException("DB error")`; assert that calling `record(...)` does not throw (the method swallows it).

      5. **`findFiltered_delegatesToRepositoryAndMapsToResponse`** — stub `auditLogRepository.findFiltered(...)` to return a `PageImpl` with one `AuditLog`; call `findFiltered(null, null, null, null, null, null, PageRequest.of(0, 10))`; assert returned page has 1 element.

      Files: `src/test/kotlin/com/jana/audit/AuditLogServiceTest.kt`
      Verify: `./gradlew test --tests "com.jana.audit.AuditLogServiceTest"`

- [ ] 13. Create AuditLogControllerTest with 3 tests.
      Create `src/test/kotlin/com/jana/audit/AuditLogControllerTest.kt`. Use standalone MockMvc (`MockMvcBuilders.standaloneSetup(controller).build()`), no Spring context. Tests:

      1. **`listAuditLogs_noFilters_returns200WithEmptyPage`** — stub `auditLogService.findFiltered(null, null, null, null, null, null, any())` to return `PageImpl(emptyList())`; GET `/api/v1/admin/audit-logs`; expect status 200, body `$.content` is empty array.

      2. **`listAuditLogs_withFilters_passesAllFiltersToService`** — stub service to return a page with one `AuditLogResponse`; GET with query params `?action=LESSON_CREATED&entityType=LESSON&page=0&size=5`; verify `auditLogService.findFiltered` was called with `action = "LESSON_CREATED"`, `entityType = "LESSON"`.

      3. **`listAuditLogs_serviceReturnsOneRecord_returnsMappedResponse`** — stub service to return a `PageImpl` with one `AuditLogResponse`; GET `/api/v1/admin/audit-logs`; expect `$.content[0].action` equals the action value in the stub.

      Files: `src/test/kotlin/com/jana/audit/AuditLogControllerTest.kt`
      Verify: `./gradlew test --tests "com.jana.audit.AuditLogControllerTest"`

- [ ] 14. Update README.md.
      Two changes:
      1. Add V15 row to the Database Migrations table:
         `| V15 | Audit logs — immutable audit_logs table with actor/entity/action indexes |`
      2. Add Phase 13 to the Implementation Status table:
         `| Phase 13 | Audit Logs (admin query API, all critical operations audited) | ✅ Done |`
      3. Add a brief "Audit Logs" subsection after the "Login Rate Limiting Note" section documenting the endpoint:
         `GET /api/v1/admin/audit-logs` with available query filters.

      Files: `README.md`
      Verify: `./gradlew test` — all tests pass; README renders correctly in a markdown viewer.

---

## Dependency order
Steps 1–7 are strictly sequential (each step's output is consumed by the next).
Steps 8–10 all depend on step 7 and can be done in any order relative to each other.
Step 11 depends on steps 8–10 (all existing tests pass with new constructors).
Step 12 depends on step 6 (AuditLogService complete).
Step 13 depends on step 7 (AuditLogController complete).
Step 14 (README) is independent and can be done last.
