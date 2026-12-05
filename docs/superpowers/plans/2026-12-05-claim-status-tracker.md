# Claim Status Tracker Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A working vertical slice: adjuster moves claims through a configurable lifecycle, customers are notified reliably via a stubbed vendor (transactional outbox), and customers watch progress live in a separate tracker app.

**Architecture:** Spring Boot backend (claims, rules-as-data, audit, outbox, dispatcher, alerts, SSE) + separate Spring Boot `vendor-stub` app (own UI) + two React apps (adjuster, tracker). Status change, audit row and notification rows commit in one transaction; a background dispatcher talks to the vendor with a stable idempotency key.

**Tech Stack:** Java 17, Spring Boot 3.3.x, Maven 3.6.3, Spring Data JPA, H2 (file mode, PostgreSQL compatibility), JUnit 5/MockMvc, React + TypeScript + Vite, Vitest + React Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-05-claim-status-tracker-design.md` (read it first; section numbers below refer to it).

## Global Constraints

- Ports: backend 8080, vendor-stub 9090, adjuster-ui 5173, tracker-ui 5174. Adjuster identity: header `X-Adjuster-Id`; missing/blank → 400 `ACTOR_REQUIRED`.
- **Docker is the only host requirement; all building and testing runs in containers** (Docker Desktop must be running). Tooling services in `docker-compose.yml` (profile `tools`, repo mounted at `/workspace`): `maven` (`maven:3.9-eclipse-temurin-17`, named volume `m2` for the cache) → `docker compose run --rm maven mvn -B -pl <module> test`; `node-adjuster` / `node-tracker` (`node:22`, app dir mounted, named volume for `node_modules`) → `docker compose run --rm node-adjuster npm run test -- --run`. Runtime services: `backend` (multi-stage Dockerfile: Maven build → `eclipse-temurin:17-jre`; env `APP_VENDORBASEURL=http://vendor-stub:9090`, `APP_TRACKERBASEURL=http://localhost:5174`; named volume `claims-data` for the H2 file), `vendor-stub`, `adjuster-ui` and `tracker-ui` (Node build → nginx; API base `http://localhost:8080` baked in via build arg `VITE_API_BASE`). One start command: `docker compose up --build`. Backend tests need no Docker-in-Docker (H2 is in-process).
- `Idempotency-Key` = the notification's id, identical on every retry. Vendor stub: 202 + message id; ~20% 503; 200 ms–3 s latency; 5 req/s then 429 + `Retry-After`; keys remembered 24 h.
- Our limiter ≤ 4 req/s; vendor request timeout 5 s; backoff base 5 s ×2^n ±20% jitter, cap 1 h; give up at 15 attempts or 12 h after creation (always < 24 h); lease 30 s; poll 1 s.
- `note` is required (non-blank) for transitions to **Rejected** and to **Awaiting Documents**; it is customer-facing.
- Every transition notifies (Under Assessment too, deliberate deviation from Appendix A). One notification per valid opted-in channel; none → one `UNDELIVERABLE` row + `NO_CONTACT` alert.
- Statuses stored as names in audit rows. Claim id is the claim number (`CLM-1001`); new numbers come from a DB sequence starting at 1004.
- Tracking code: 12 chars, base32 (`A-Z2-7`), `SecureRandom`.
- Errors are `ApiError{code,message,current?}`; validation failures → 422 `VALIDATION_FAILED`; stale version → 409 `VERSION_CONFLICT` with the current claim in `current`; bad transition → 422 `INVALID_TRANSITION`; unknown status → 422 `UNKNOWN_STATUS`.
- No full email/phone in logs (use `PiiMasker`); every log line carries `correlationId`.
- Each commit also adds a `docs/AI_JOURNAL.md` entry for that task (asked / accepted / challenged / overrode, plus any AI mistake caught). Commit messages end with the attribution line the session specifies. Never commit `docs/*.docx` (the brief).

## Review Focus

Inputs the spec implies but doesn't spell out; each has a test in the owning task:
1. Whitespace-only `note` on Rejected/Awaiting Documents → 422 `NOTE_REQUIRED` (Task 4).
2. `toStatus` null/unknown/odd-cased → 422 `UNKNOWN_STATUS`, never 500 (Task 4).
3. Email opted in but malformed, or SMS opted in with no phone → treated as no contact (Task 5).
4. Vendor returns 202 with malformed/missing `messageId` → retry, not lose, not mark SENT (Task 6).
5. Unknown tracking code → 404 (REST and SSE); SSE client disconnect removes its emitter (Task 9).

## File Structure

```
pom.xml                              parent (modules: backend, vendor-stub)
backend/pom.xml
backend/src/main/java/com/insuretech/claims/
  ClaimsApplication.java
  config/    AppProperties.java (record, prefix "app"), CorsConfig.java, SchedulingConfig.java
  web/       CorrelationIdFilter, ApiError, ApiExceptionHandler, PiiMasker
  rules/     StatusDef, StatusTransition (entities+repos), TransitionRule, LifecycleRules, LifecycleSeeder, StartupValidator
  claims/    Customer, Claim, ClaimStatusHistory (+repos), ClaimService, ClaimController, ClaimView, TrackingCodes, DataSeeder
  notify/    Notification, NotificationStatus, Channel, ContactResolver, MessageTemplates, NotificationWriter, NotificationRepository, NotificationService, NotificationController
  dispatch/  MessagingClient, SendResult, OutboundMessage, HttpVendorClient, RetryPolicy, TokenBucketLimiter, NotificationDispatcher
  alerts/    Alert, AlertState, AlertService, AlertController
  track/     TrackView, TrackController, TrackEventHub, ClaimChangedEvent
backend/src/main/resources/  application.yml, lifecycle.yml, templates/<templateKey>.<channel>.txt
vendor-stub/                 separate Spring Boot app + static/index.html (vendor UI)
adjuster-ui/  tracker-ui/    Vite React TS apps
docker-compose.yml           tooling + runtime services
backend/Dockerfile  vendor-stub/Dockerfile  adjuster-ui/Dockerfile  tracker-ui/Dockerfile
docs/  README.md
```

---

### Task 1: Repo bootstrap, scoping note, AI journal

**Files:** Create `.gitignore`, `docs/SCOPING.md`, `docs/AI_JOURNAL.md`, `README.md` (stub).

- [ ] **Step 1:** `git init` in `D:\ceci`; `.gitignore` excludes `docs/*.docx`, `target/`, `node_modules/`, `*.mv.db`, `data/`.
- [ ] **Step 2:** Draft `docs/SCOPING.md` as headings only: *Will build / Will not build / Business assumptions* — pre-fill the bullet *topics* from spec §2, §6, §14b (who may change status, rejection reason customer-facing, Under Assessment notified deliberately, Awaiting Documents dead end, no-contact handling). **Stop and ask the user to write the prose in their own words** (half a page). Do not write it for them.
- [ ] **Step 3:** `docs/AI_JOURNAL.md` with the entry template (Asked / Accepted / Challenged / Overrode / AI-mistake-caught) and entry #1: brief analysis found Appendix C missing; entry #2: this brainstorming/design session.
- [ ] **Step 4: Commit** scoping note + journal as the **first commit**: `docs: scoping note and AI journal`. Verify `git status` shows the `.docx` untracked/ignored.

### Task 2: Backend scaffold + lifecycle rules as data (spec §6)

**Files:** Create `docker-compose.yml` (the `maven` tooling service and the `backend` service), `backend/Dockerfile`, parent `pom.xml`, `backend/pom.xml`, `ClaimsApplication`, `AppProperties`, `CorsConfig` (allow `http://localhost:5173`, `:5174`, header `X-Adjuster-Id`, `X-Correlation-Id`), `application.yml` (H2 `jdbc:h2:file:./data/claims;MODE=PostgreSQL`, `ddl-auto=update`), `lifecycle.yml`, rules package. Test: `rules/LifecycleRulesTest`, `rules/LifecycleSeederTest`.

**Interfaces — Produces:**
- `record TransitionRule(String from, String to, boolean requiresNote, boolean notify, String templateKey)`
- `LifecycleRules`: `Optional<TransitionRule> find(String from, String to)`, `List<TransitionRule> allowedFrom(String status)`, `boolean isKnownStatus(String)`, `StatusDef status(String code)`, `String initialStatus()` (= "Lodged"), `String initialTemplateKey()`.
- Entity `StatusDef(code, displayName, customerMessage, nextSteps, terminal)`; entity `StatusTransition(id, fromStatus, toStatus, requiresNote, notify, templateKey)`.
- `lifecycle.yml`: `initial: {status, templateKey}`, `statuses: [{code, displayName, customerMessage, nextSteps, terminal}]`, `transitions: [{from, to, requiresNote, notify, templateKey}]` containing exactly the §14a rules with `notify: true` everywhere; template keys `claim-lodged, under-assessment, awaiting-documents, approved, repair-in-progress, settled, rejected`. `customerMessage`/`nextSteps` are plain-language strings per status.

- [ ] **Step 1: Write failing tests** — `LifecycleRulesTest`: `allowedFrom_lodged_returnsUnderAssessmentAndRejected`; `awaitingDocuments_onlyExitIsUnderAssessment`; `terminalStatuses_haveNoExits` (Rejected, Settled); `noteRequired_forRejectedAndAwaitingDocumentsOnly` (assert the set of `to` values with `requiresNote`); `everyTransition_notifies`. `LifecycleSeederTest`: `seeding_isIdempotent` (run twice, counts unchanged); `fileWinsOverEditedRow` (set a row's `notify=false`, reseed, assert true); `startupValidator_failsWhenClaimHasUnknownStatus` (assert `IllegalStateException`).
- [ ] **Step 2:** `docker compose run --rm maven mvn -B -pl backend test` → FAIL (classes missing).
- [ ] **Step 3: Implement** the Produces above. `LifecycleSeeder` is an `ApplicationRunner` (`@Order(1)`) upserting by key; `StartupValidator` (`@Order(3)`) throws if any claim status is not in `statuses`. Parse YAML with Jackson YAML.
- [ ] **Step 4:** same command → PASS, and `docker compose build backend` succeeds. **Step 5: Commit** `feat(backend): scaffold and lifecycle rules as data`.

### Task 3: Claims, customers, seed data, read API (spec §7, §10)

**Files:** Create `claims/{Customer,Claim,ClaimStatusHistory,CustomerRepository,ClaimRepository,ClaimStatusHistoryRepository,TrackingCodes,ClaimView,ClaimController,DataSeeder}`, `web/{ApiError,ApiExceptionHandler}`. Test: `claims/ClaimQueryTest` (MockMvc, `@SpringBootTest`).

**Interfaces — Produces:**
- `Claim(id: String /*claim number*/, customer, description, status, @Version long version, trackingCode, createdAt, updatedAt)`; `Customer(id, name, email, phone, emailOptIn, smsOptIn)`; `ClaimStatusHistory(id, claimId, fromStatus /*nullable*/, toStatus, note, actor, at, correlationId)`.
- `TrackingCodes.generate(): String`.
- `record ClaimView(String claimNumber, String customerName, String description, String status, String statusDisplay, long version, String trackingCode, List<AllowedNext> allowedNext, List<HistoryEntry> history, List<NotificationView> notifications, List<AlertView> alerts)`; `AllowedNext(String status, boolean requiresNote)`. `notifications`/`alerts` are empty lists until Tasks 5/8 fill them.
- Endpoints: `GET /api/claims?q=` (summary list: claimNumber, customerName, status, openAlertCount), `GET /api/claims/{claimNumber}` → `ClaimView`, `POST /api/claims` `{customerName, email?, phone?, emailOptIn, smsOptIn, description}` → 201 `ClaimView` (status Lodged).
- `DataSeeder` (`@Order(2)`, only if no claims): CLM-1001 Priya N. (priya.n@example.com, +15550000001, both opt-in, Lodged), CLM-1002 Marcus T. (marcus.t@example.com, email only, Under Assessment), CLM-1003 Elena R. (null email/phone, no opt-in, Awaiting Documents). Each also gets one history row (null → status, actor `system`).

- [ ] **Step 1: Write failing tests** — `getClaim_returnsAllowedNextFromRules` (CLM-1001 → statuses `["Under Assessment","Rejected"]`, Rejected `requiresNote=true`); `search_matchesClaimNumberAndCustomerName_caseInsensitive` (`q=priya` → only CLM-1001); `createClaim_startsLodged_withTrackingCode` (201, status Lodged, code matches `^[A-Z2-7]{12}$`, number `CLM-1004`); `createClaim_blankName_returns422_VALIDATION_FAILED`; `getClaim_unknown_returns404`.
- [ ] **Step 2:** run → FAIL. **Step 3:** implement; `ApiExceptionHandler` maps not-found→404, validation→422. **Step 4:** run → PASS. **Step 5: Commit** `feat(backend): claims, seed data and read API`.

### Task 4: Status change with audit and concurrency (spec §8)

**Files:** Create `claims/ClaimService`, exceptions (`ClaimNotFoundException`, `InvalidTransitionException`, `NoteRequiredException`, `UnknownStatusException`, `VersionConflictException`); Modify `ClaimController`, `ApiExceptionHandler`. Test: `claims/ClaimStatusChangeTest`.

**Interfaces — Produces:** `record ChangeStatusRequest(String toStatus, String note, Long version)`; `ClaimService.changeStatus(String claimNumber, ChangeStatusRequest req, String actor, String correlationId): ClaimView` (`@Transactional`); `POST /api/claims/{claimNumber}/status` (header `X-Adjuster-Id`) → 200 `ClaimView`.
Order of checks: actor → claim exists → `version` equals current else `VersionConflictException(currentView)` → `toStatus` known → transition exists → note rule. Catch `ObjectOptimisticLockingFailureException` at flush and map to the same 409.

- [ ] **Step 1: Write failing tests** — `validTransition_updatesStatus_bumpsVersion_writesAudit` (history has actor, from, to, note, timestamp); `invalidTransition_returns422_andChangesNothing` (Lodged→Approved, code `INVALID_TRANSITION`, version unchanged); `terminalStatus_cannotMove`; `rejectWithoutNote_returns422_NOTE_REQUIRED`; `whitespaceOnlyNote_returns422_NOTE_REQUIRED` (Rejected and Awaiting Documents); `unknownOrNullToStatus_returns422_UNKNOWN_STATUS` (null, `"approved"` wrong case, `"Foo"`); `missingOrBlankActorHeader_returns400_ACTOR_REQUIRED`; `staleVersion_returns409_withCurrentState` (CLM-1002: two requests with version 0; first 200, second 409 with `current.status` = first's target); `concurrentRequests_exactlyOneWins` (two threads + `CountDownLatch`, same version, different targets: exactly one 200 and one 409).
- [ ] **Step 2:** run → FAIL. **Step 3:** implement. **Step 4:** run → PASS. **Step 5: Commit** `feat(backend): status change, audit trail, optimistic concurrency`.

### Task 5: Transactional outbox write + contacts + templates (spec §7, §8, §14b)

**Files:** Create `notify/{Notification,NotificationStatus,Channel,ContactResolver,MessageTemplates,NotificationWriter,NotificationRepository}`, `alerts/{Alert,AlertState}` (+repo), `templates/*.txt`; Modify `ClaimService` (call writer inside the same transaction; also on claim creation using `initialTemplateKey`), `ClaimView` (fill `notifications`, `alerts`). Test: `notify/ContactResolverTest`, `notify/OutboxWriteTest`.

**Interfaces — Produces:**
- `enum NotificationStatus {PENDING, IN_FLIGHT, SENT, FAILED, UNDELIVERABLE, DELIVERED, BOUNCED}`; `enum Channel {EMAIL, SMS, NONE}`.
- `Notification(id: UUID string, claimId, historyId, seq: long, channel, recipient, templateKey, payloadJson, status, attempts, nextAttemptAt, lockedUntil, vendorMessageId, lastError, deliveredAt, createdAt, updatedAt)`. `seq` increases per (claimId, channel).
- `Alert(id, claimId, notificationId, type /*NO_CONTACT|DELIVERY_FAILED*/, state OPEN|ACKNOWLEDGED|RESOLVED, message, createdAt, acknowledgedBy)`.
- `ContactResolver.channelsFor(Customer): List<ChannelTarget(Channel channel, String recipient)>` — EMAIL needs opt-in + valid email; SMS needs opt-in + `^\+\d{8,15}$`.
- `MessageTemplates.render(String templateKey, Channel ch, Map<String,String> vars): String` from `templates/<key>.<channel>.txt`; vars `claimNumber, firstName, statusMessage, nextSteps, trackingLink, note`.
- `NotificationWriter.enqueue(Claim, ClaimStatusHistory, String templateKey)`: per target a PENDING row (`payloadJson` = `{claimNumber, trackingLink, status, note, body}`, `nextAttemptAt=now`); no targets → one `UNDELIVERABLE` row (channel NONE) + OPEN `NO_CONTACT` alert. `trackingLink = app.trackerBaseUrl + "/" + trackingCode`.

- [ ] **Step 1: Write failing tests** — `ContactResolverTest`: Priya → `[EMAIL,SMS]`; Marcus → `[EMAIL]`; Elena → `[]`; `emailOptInButMalformedEmail_isNoContact`; `smsOptInWithoutPhone_isSkipped`. `OutboxWriteTest`: `statusChange_createsOnePendingNotificationPerChannel` (CLM-1001 → 2 PENDING rows, `seq` 2 for each channel after the creation-ack row is accounted for); `claimWithoutContact_createsUndeliverableAndOpenAlert` (CLM-1003 → Under Assessment: 1 UNDELIVERABLE, alert NO_CONTACT OPEN); `failureWritingNotification_rollsBackStatusAndAudit` (spy `NotificationWriter` throws: status, version and history unchanged); `rejectedPayload_includesNoteInBody`; `awaitingDocumentsPayload_includesNeededNote`; `createClaim_enqueuesAcknowledgement`; `payloadBody_containsTrackingLink`.
- [ ] **Step 2:** run → FAIL. **Step 3:** implement. **Step 4:** run → PASS (Tasks 2–4 tests still pass). **Step 5: Commit** `feat(backend): transactional outbox write with contact resolution`.

### Task 6: Vendor stub app (spec §10, Appendix B)

**Files:** Create `vendor-stub/Dockerfile` (+ `vendor-stub` compose service), `vendor-stub/pom.xml`, `VendorStubApplication`, `StubProperties` (`failureRate=0.2, minLatencyMs=200, maxLatencyMs=3000, rateLimitPerSec=5, idempotencyTtlHours=24`), `MessageController`, `AdminController`, `static/index.html`. Test: `MessageControllerTest`.

**Interfaces — Produces:** `POST /messages` `{recipient, channel, template, payload}` + optional header `Idempotency-Key` → `202 {"messageId":"..."}`. Check order: rate limit (429 + `Retry-After: 1`) → idempotency lookup (hit → original id, no new record) → failure roll (503) → latency sleep → store + 202. `GET /admin/messages` (newest first: id, receivedAt, idempotencyKey, recipient, channel, template, payload), `PUT /admin/config` (failureRate, latency range), `POST /admin/reset`. Runs on 9090. `index.html`: vanilla JS polling `/admin/messages` every 2 s, controls for failure rate and latency.

- [ ] **Step 1: Write failing tests** (properties set `failureRate=0`, latency 0 unless stated): `accepts_returns202_withMessageId`; `sameIdempotencyKey_returnsOriginalId_andStoresOnce`; `differentKeys_storeSeparately`; `failureRate1_returns503_andDoesNotStore`; `retryWithSameKeyAfter503_succeeds_whenFailureRateDropped`; `sixthCallWithinOneSecond_returns429_withRetryAfter`; `idempotencyKeyExpiresAfter24h` (inject `Clock`); `adminMessages_listsStoredMessages`.
- [ ] **Step 2:** `docker compose run --rm maven mvn -B -pl vendor-stub test` → FAIL. **Step 3:** implement. **Step 4:** PASS; smoke: `docker compose up --build vendor-stub`, open `http://localhost:9090/` and confirm the page loads. **Step 5: Commit** `feat(vendor-stub): vendor stub with idempotency, failures, rate limit and UI`.

### Task 7: Vendor client port and HTTP adapter (spec §4, §9)

**Files:** Create `dispatch/{MessagingClient,SendResult,OutboundMessage,HttpVendorClient}`. Test: `dispatch/HttpVendorClientTest` (JDK `com.sun.net.httpserver.HttpServer` as fake vendor).

**Interfaces — Produces:**
- `record OutboundMessage(String recipient, String channel, String template, Map<String,Object> payload)`.
- `sealed interface SendResult { record Accepted(String messageId); record Retry(Duration retryAfter /*nullable*/, String reason); record Permanent(String reason); }`
- `interface MessagingClient { SendResult send(OutboundMessage msg, String idempotencyKey, String correlationId); }`
- `HttpVendorClient(AppProperties props)` using `java.net.http.HttpClient`, 5 s timeout, base URL `app.vendorBaseUrl` (default `http://localhost:9090`). Never throws; maps: 202 + valid `messageId` → Accepted; 429 → Retry(`Retry-After` seconds); 503/5xx/timeout/connection error → Retry; 202 with missing/malformed `messageId` → Retry; other 4xx → Permanent. Sends `Idempotency-Key` and `X-Correlation-Id`.

- [ ] **Step 1: Write failing tests:** `accepted_returnsMessageId_andSendsIdempotencyKeyHeader`; `requestBody_hasRecipientChannelTemplatePayload`; `status503_isRetry`; `status429_isRetryWithRetryAfter` (`Retry-After: 3` → 3 s); `status400_isPermanent`; `accepted202WithMalformedBody_isRetry`; `accepted202WithoutMessageId_isRetry`; `connectionRefused_isRetry`; `slowResponseBeyondTimeout_isRetry` (timeout configurable for the test).
- [ ] **Step 2:** FAIL. **Step 3:** implement. **Step 4:** PASS. **Step 5: Commit** `feat(backend): vendor client port and HTTP adapter`.

### Task 8: Dispatcher, retries, alerts, manual retry (spec §9)

**Files:** Create `dispatch/{RetryPolicy,TokenBucketLimiter,NotificationDispatcher}`, `notify/{NotificationService,NotificationController}`, `alerts/{AlertService,AlertController}`, `config/SchedulingConfig`; Modify `NotificationRepository` (conditional-update claim queries), `ClaimView` (alerts). Test: `dispatch/RetryPolicyTest`, `dispatch/TokenBucketLimiterTest`, `dispatch/DispatcherTest` (scripted fake `MessagingClient`, injected `Clock`).

**Interfaces — Produces:**
- `RetryPolicy`: `Optional<Instant> nextAttemptAt(int attemptsMade, Instant now, Instant createdAt, Duration retryAfter, double jitterRandom)` — empty means give up (attempts ≥ 15 or `now` > `createdAt`+12 h). Honours `retryAfter` if longer than the computed backoff.
- `TokenBucketLimiter(int perSecond, Clock)`: `boolean tryAcquire()`.
- `NotificationDispatcher.dispatchDue(): int` (returns sent-attempt count); `@Scheduled(fixedDelay=1000)` wrapper. Per pass: re-queue rows `IN_FLIGHT` with `lockedUntil < now`; pick `PENDING` with `nextAttemptAt <= now` that have **no earlier `seq` for same claim+channel still PENDING/IN_FLIGHT**; claim each by conditional `UPDATE ... WHERE status='PENDING'` (set IN_FLIGHT, `lockedUntil=now+30s`); stop when the limiter refuses; call client **outside any transaction**; apply result in a short transaction (Accepted → SENT + `vendorMessageId` + resolve this notification's alert; Retry → PENDING with `nextAttemptAt`, `attempts++`, `lastError`; Permanent or policy exhausted → FAILED + OPEN `DELIVERY_FAILED` alert). Idempotency key = `notification.id`.
- `NotificationService.retry(String id)`: conditional `FAILED → PENDING` (attempts reset, `nextAttemptAt=now`), else 409 `NOT_RETRYABLE`. `POST /api/notifications/{id}/retry` → 200.
- `GET /api/alerts?state=OPEN` → list; `POST /api/alerts/{id}/acknowledge` (header actor required) → 200.

- [ ] **Step 1: Write failing tests** — `RetryPolicyTest`: `backoffDoubles_andCapsAtOneHour`; `retryAfterLongerThanBackoff_wins`; `givesUpAfter15Attempts`; `givesUpAfter12HoursFromCreation`; `jitterStaysWithinTwentyPercent`. `TokenBucketLimiterTest`: `neverExceedsFourPerSecond` (fake clock, 10 attempts in one second → 4 true). `DispatcherTest`: `accepted_marksSent_storesVendorMessageId`; `retryable_returnsToPending_withBackoff_incrementsAttempts`; `rateLimited_honoursRetryAfter`; `permanentError_marksFailed_andRaisesAlert`; `exhaustedAttempts_marksFailed_andRaisesAlert`; `idempotencyKey_isNotificationId_identicalAcrossRetries` (script Retry, Retry, Accepted; assert the same key three times); `expiredLease_isReclaimed_andSentOnce` (IN_FLIGHT row with past `lockedUntil`); `laterNotification_waitsForEarlierPendingOnSameClaimAndChannel`; `failedEarlier_doesNotBlockLater`; `undeliverable_isNeverSent`; `changeStatusRequest_neverCallsVendor` (client call count 0 right after `changeStatus`); `manualRetry_fromFailed_resolvesAlertOnSuccess`; `manualRetry_onNonFailed_returns409`; `acknowledgeAlert_setsStateAndActor`.
- [ ] **Step 2:** FAIL. **Step 3:** implement. **Step 4:** PASS. **Step 5: Commit** `feat(backend): dispatcher with retries, ordering, alerts and manual retry`.

### Task 9: Customer tracker API and SSE (spec §11)

**Files:** Create `track/{TrackView,TrackController,TrackEventHub,ClaimChangedEvent}`; Modify `ClaimService` (publish `ClaimChangedEvent(trackingCode)` inside the transaction). Test: `track/TrackApiTest`.

**Interfaces — Produces:** `GET /api/track/{code}` → `TrackView(claimNumber, firstName, status, statusDisplay, message, nextSteps, note /*latest history note, nullable*/, terminal, timeline: List<{status, display, at}>, updatedAt)` — no actor, version, recipient or alerts. `GET /api/track/{code}/events` (`text/event-stream`) emits `event: changed` after commit. `TrackEventHub`: `SseEmitter subscribe(String code)`, `void publish(String code)` (called from `@TransactionalEventListener(phase = AFTER_COMMIT)`); emitters removed on completion/timeout/error.

- [ ] **Step 1: Write failing tests:** `track_returnsCustomerSafeFieldsOnly` (assert the exact JSON key set); `track_unknownCode_returns404`; `track_rejected_includesNote`; `sse_unknownCode_returns404`; `sse_emitsChangedAfterCommit`; `sse_noEventWhenStatusChangeRollsBack` (writer spy throws); `sse_disconnectedClient_isRemovedFromHub`.
- [ ] **Step 2:** FAIL. **Step 3:** implement. **Step 4:** PASS. **Step 5: Commit** `feat(backend): customer tracker API with live updates`.

### Task 10: Correlation IDs and PII-safe logging

**Files:** Create `web/{CorrelationIdFilter,PiiMasker}`; Modify `application.yml` (log pattern includes `%X{correlationId}`), dispatcher/writer log statements. Test: `web/CorrelationIdFilterTest`, `web/PiiMaskerTest`, `dispatch/LogPrivacyTest` (`OutputCaptureExtension`).

**Interfaces — Produces:** `CorrelationIdFilter` reads or generates `X-Correlation-Id`, sets MDC `correlationId`, echoes the response header; history rows and vendor calls carry it (the dispatcher restores it from the history row's `correlationId`). `PiiMasker.mask(String)`: `priya.n@example.com` → `p***@example.com`; `+15550000001` → `***0001`.

- [ ] **Step 1: Write failing tests:** `generatesIdWhenMissing_andEchoesIt`; `reusesIncomingId`; `statusChange_storesCorrelationIdInHistory`; `masksEmailAndPhone`; `dispatcherLogs_neverContainFullEmailOrPhone` (run a dispatch pass for CLM-1001, assert captured output has neither `priya.n@example.com` nor `+15550000001` but does contain the notification id).
- [ ] **Step 2:** FAIL. **Step 3:** implement. **Step 4:** PASS (full `docker compose run --rm maven mvn -B test`). **Step 5: Commit** `feat(backend): correlation ids and PII-safe logging`.

### Task 11: adjuster-ui scaffold, list, search, new claim (spec §11)

**Files:** Create `adjuster-ui/` (scaffold inside the container: `docker compose run --rm node-adjuster npm create vite@latest . -- --template react-ts`; add `adjuster-ui/Dockerfile`, the `node-adjuster` and `adjuster-ui` compose services; add Vitest, `@testing-library/react`, `@testing-library/user-event`, `jsdom`), `src/api.ts`, `src/components/{ClaimList,NewClaimForm,ErrorBanner,ActorBar}.tsx`, `src/App.tsx`. Test: `src/components/ClaimList.test.tsx`, `NewClaimForm.test.tsx`.

**Interfaces — Produces (`src/api.ts`):** typed functions `listClaims(q)`, `getClaim(id)`, `createClaim(body)`, `changeStatus(id, {toStatus, note, version})`, `retryNotification(id)`, `listAlerts()`, `ackAlert(id)`; all send `X-Adjuster-Id` from `ActorBar` (stored in `localStorage`, default empty and blocks mutations until set) and surface `ApiError` (`code`, `message`, `current`). State management: component state + a small `useAsync` hook, no global store (server state is small; reasoned in README).

- [ ] **Step 1: Write failing tests:** `ClaimList_showsLoadingThenRows`; `ClaimList_showsErrorBannerWithRetry_whenApiFails`; `ClaimList_filtersBySearchTerm` (debounced call with `q`); `ClaimList_showsAlertBadge_forClaimsWithOpenAlerts`; `NewClaimForm_requiresName_andShowsValidationError`; `NewClaimForm_submitsAndNavigatesToNewClaim`.
- [ ] **Step 2:** `docker compose run --rm node-adjuster npm run test -- --run` → FAIL. **Step 3:** implement. **Step 4:** PASS. **Step 5: Commit** `feat(adjuster-ui): scaffold, claim list, search and new claim`.

### Task 12: adjuster-ui claim detail and status change

**Files:** Create `src/components/{ClaimDetail,StatusChangeForm,HistoryList,NotificationList,AlertsPanel}.tsx`. Test: `ClaimDetail.test.tsx`, `StatusChangeForm.test.tsx`.

**Behaviour:** buttons/select offer **only** `allowedNext` from the API; selecting a status with `requiresNote` reveals a required "Sent to the customer" textarea (client-side check is a convenience; server is the authority). Submit disables the form and shows a pending state. On 409 `VERSION_CONFLICT`: banner "Someone else updated this claim", replace view with `error.current`, keep the typed note. On 422: show the server message beside the field. Notification list shows PENDING/SENT/FAILED/UNDELIVERABLE with a "Retry" button on FAILED; open alerts render a banner with "Acknowledge". The page shows the tracking link for sharing.

- [ ] **Step 1: Write failing tests:** `offersOnlyAllowedNextStatuses`; `terminalClaim_showsNoStatusControls`; `rejectedSelection_requiresNote_beforeSubmit`; `submit_showsPendingState_andDisablesForm`; `conflict_showsBanner_andRefreshesToCurrentState_keepingNote`; `serverValidationError_isShownNextToNote`; `failedNotification_showsRetry_andCallsApi`; `openAlert_showsBanner_andAcknowledges`; `showsHistoryNewestFirst_withActorFromAndTo`.
- [ ] **Step 2:** FAIL. **Step 3:** implement. **Step 4:** PASS. **Step 5: Commit** `feat(adjuster-ui): claim detail, status change and failure states`.

### Task 13: tracker-ui (spec §11)

**Files:** Create `tracker-ui/` (scaffold and test via the `node-tracker` service as in Task 11; add `tracker-ui/Dockerfile` and the `tracker-ui` compose service; Vite React TS + Vitest + RTL + `vitest-axe`), `src/useTracker.ts`, `src/components/{Stepper,StatusCard,ErrorBanner}.tsx`, `src/App.tsx`. Test: `useTracker.test.tsx`, `Stepper.test.tsx`, `App.a11y.test.tsx`.

**Behaviour:** code read from `location.pathname` (`/ABCD234EFG56`). `useTracker(code)`: fetch `GET /api/track/{code}`; open `EventSource(.../events)`; on `changed` refetch; on `EventSource` error fall back to polling every 30 s and retry the stream; expose `{data, error, lastUpdated, loading}`. Stepper = ordered list: Lodged → Under Assessment → Approved → Repair in Progress → Settled, current step `aria-current="step"`; Awaiting Documents and Rejected shown as a callout instead of a step. Status text, next steps and the customer note are plain language. `aria-live="polite"` region announces updates. Colours ≥ 4.5:1, visible focus. Unknown code → friendly "We can't find that claim" page.

- [ ] **Step 1: Write failing tests:** `showsLoadingThenStatusMessageAndNextSteps`; `refetchesWhenChangedEventArrives` (fake `EventSource`); `fallsBackToPolling_whenStreamErrors` (fake timers, 30 s); `showsErrorBanner_andKeepsLastKnownData_whenFetchFails`; `unknownCode_showsFriendlyNotFound`; `stepper_marksCurrentStepWithAriaCurrent`; `awaitingDocuments_showsCalloutNotStep`; `rejected_showsNoteInCallout`; `updatesAreAnnouncedInPoliteLiveRegion`; `hasNoAxeViolations`.
- [ ] **Step 2:** FAIL. **Step 3:** implement. **Step 4:** PASS. **Step 5: Commit** `feat(tracker-ui): live customer tracker`.

### Task 14: Docs, run scripts, end-to-end verification

**Files:** Create `docs/api/openapi.yaml`, `docs/data-model.md`, `docs/adr/0001-transactional-outbox.md`, `docs/adr/0002-lifecycle-rules-as-data.md`, `docs/design-review.md` (placeholder: "Blocked — Appendix C not provided by CECI"); Modify `README.md`, `docs/AI_JOURNAL.md` (add reflection section on pace/quality and AI errors caught).

- [ ] **Step 1:** Write `openapi.yaml` for every endpoint in spec §10 including error shapes and `Idempotency-Key`/`X-Adjuster-Id`; state ownership (backend squad) and the additive-evolution/versioned-path rule.
- [ ] **Step 2:** `data-model.md` (tables, keys, `version`, statuses as names in audit). ADRs: **0001** outbox, rejected alternatives in-memory/`@Async` queue (loses on crash) and broker (production direction); **0002** rules as data, rejected hardcoded enum and workflow engine.
- [ ] **Step 3:** README: how to run (prerequisite: Docker Desktop running; one command `docker compose up --build`; URLs for the four apps), how to run tests (the `maven`, `node-adjuster`, `node-tracker` commands from Global Constraints), key decisions and tech justifications (Spring Boot because Java 17/Maven were available; H2 vs SQLite; React; SSE vs polling), production notes (broker relay, Postgres, `FOR UPDATE SKIP LOCKED`, per-claim ordering), known gaps (Awaiting Documents dead end, bulk import, no auth, no circuit breaker, no rate limiting on tracker, webhook stretch, `IN_APP` channel, admin rules screen), next steps in priority order.
- [ ] **Step 4: Verify end to end** (record the output): all Maven tests green and both UI suites green (via the compose tooling services); `docker compose up --build` from a clean state, then walk through: CLM-1001 → Under Assessment (vendor UI shows email + SMS messages, retries visible after a 503 and the same idempotency key reused); CLM-1002 in two browser tabs (second gets the conflict banner); CLM-1003 → Under Assessment shows an open `NO_CONTACT` alert; tracker for CLM-1001 updates live without refresh, then falls back to polling when the backend is stopped.
- [ ] **Step 5: Commit** `docs: API contract, data model, ADRs, README and run scripts`.
