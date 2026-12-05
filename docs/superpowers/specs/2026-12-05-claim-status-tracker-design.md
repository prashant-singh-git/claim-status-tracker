# Claim Status Tracker — Design

Status: APPROVED by the user on 2026-12-05. Date: 2026-12-05.
Legend: **[You]** = decided by you in the conversation. **[Call]** = my call, please overrule if wrong. **[Open]** = not yet decided.

## 1. Intent and why

InsureTech Digital adjusters change claim status in a legacy screen that tells nobody; customers phone the call centre. We build a thin vertical slice: an adjuster moves a claim through its lifecycle, the customer is notified reliably through a messaging vendor (stubbed, vendor account not yet available), and the customer can see where their claim stands.

This is a take-home assessment. The panel grades decomposition, explicit cuts, failure handling and AI collaboration, not feature count. Every assumption must be stated and defensible in a walkthrough.

## 2. Goals, non-goals, anti-goals

**Goals**
- Server-enforced lifecycle (Appendix A), mandatory rejection reason, full audit trail.
- Two adjusters cannot silently overwrite each other (CLM-1002).
- A notification is never lost and never sent twice, and never blocks the adjuster's request.
- CLM-1003 (no contact details) is visible to the adjuster, not silent.
- Three separate screens: adjuster, customer tracker, vendor.
- Everything runs locally from the README; automated tests on core paths in backend and frontend.

**Non-goals (cut, listed as known gaps)**
- Authentication (adjuster identity arrives in header `X-Adjuster-Id`).
- Reopening rejected claims. Bulk CSV import **[Call]**. Admin screen for editing rules. Circuit breaker. Real vendor. Webhook delivery outcomes (stretch goal, only if time remains).

**Anti-goals** (would be a failure even if it technically works)
- Business rules enforced only in the UI.
- Vendor call made inside the adjuster's request.
- A status change that can commit without its audit row or notification intent.
- PII (email, phone) in logs.

## 3. Constraints
Spring Boot 3 / Java 17 **[Call: Java 17 + Maven installed, no .NET SDK]**. React + TypeScript + Vite **[Call]**. Embedded DB **[Call: H2 file mode, PostgreSQL-compatible mode; SQLite rejected because Hibernate needs a community dialect]**. No external broker. Must run locally from README. Time: 3–4 h target, 5 h cap.

## 4. Approaches considered

**Notification delivery**
| Option | Trade-off |
|---|---|
| A. Transactional outbox + background dispatcher | Slightly more code; survives crash and vendor outage. **Chosen [You: audit row → unprocessed notification → mark processed on vendor ack]** |
| B. In-memory queue / `@Async` after commit | Simple; loses notifications on crash |
| C. Real broker (Kafka/RabbitMQ/SQS) | Too heavy now. **Production direction:** keep the outbox, relay to a broker or managed queue, with a dedicated notification service |

**Lifecycle rules**
| Option | Trade-off |
|---|---|
| A. Hardcoded enum + switch | Fast; every rule change is a code change |
| B. Rules as data (tables seeded from a config file) | **Chosen [You: must be configurable].** Config says which transitions exist and what they trigger; engine behaviour stays in code |
| C. Workflow/BPMN engine (Spring Statemachine, Camunda) | Overkill for the slice |

**Integration placement**: outbox table and dispatcher live **inside the backend** because the outbox needs the same database transaction as the status change. The vendor client sits behind a `MessagingClient` interface (swap = one class + config). The vendor stub is a **separate runnable app** with its own UI **[You: separate vendor UI]**.

## 5. Architecture

```
backend/       Spring Boot :8080  claims, rules, audit, outbox, dispatcher, alerts, MessagingClient + HttpVendorClient
vendor-stub/   Spring Boot :9090  POST /messages, static vendor UI (received messages, failure controls)
adjuster-ui/   React/Vite :5173   adjuster screen
tracker-ui/    React/Vite :5174   simple customer tracker, separate app [You]
docs/          scoping note, ADRs, API contract (OpenAPI), data model, AI journal, design review (task 7)
```
One root README with a single start path for all three.

## 6. Lifecycle rules (data) **[You: configurable]**

Seeded from `backend/src/main/resources/lifecycle.yml` into tables at startup; startup fails if any existing claim has a status not defined in the rules.

Transitions (Appendix A, followed as written **[Call]**): Lodged → Under Assessment | Rejected; Under Assessment → Awaiting Documents | Approved | Rejected; Awaiting Documents → Under Assessment; Approved → Repair in Progress | Settled; Repair in Progress → Settled. Rejected and Settled are terminal. New claims always start as Lodged **[Call]**.

Known gap: Awaiting Documents has no exit to Rejected, so an abandoned claim cannot be closed. **[You: confirmed, follow the brief]** Stated as an assumption; fixing it is one data row.

**Deviation from Appendix A [You]:** every transition notifies the customer, including "Under Assessment" (the brief marks it No). Held as a per-transition `notify` flag so it is a one-line change; the scoping note must call it out as deliberate.

Per transition: `requires_reason`, `notify`, `template_key`. Per status: display name, plain-language customer message, "what happens next" text, `terminal`.

## 7. Data model

- `customer` (id, name, email, phone, email_opt_in, sms_opt_in)
- `claim` (id, claim_number, customer_id, description, status, version, tracking_code, created_at, updated_at)
- `status_def` (code, display_name, customer_message, next_steps_text, terminal)
- `status_transition` (from_status, to_status, requires_reason, notify, template_key)
- `claim_status_history` — audit (id, claim_id, from_status, to_status, reason, actor, at, correlation_id). Stores status **names**, not FKs, so rule changes never rewrite history.
- `notification` (id, claim_id, history_id, seq, channel, recipient, template_key, payload_json, status, attempts, next_attempt_at, locked_until, vendor_message_id, last_error, created_at, updated_at). Status: PENDING, IN_FLIGHT, SENT, FAILED, UNDELIVERABLE (stretch: DELIVERED, BOUNCED).
- `alert` (id, claim_id, notification_id, type, state OPEN|ACKNOWLEDGED|RESOLVED, message, created_at, acknowledged_by)

One notification row per **channel** per status change **[Call]**: Priya (email + SMS opt-in) gets two; Marcus one; Elena none deliverable. Opt-in is respected; a customer with no valid, opted-in channel gets one UNDELIVERABLE row so the problem is recorded.

## 8. Status change flow

`POST /api/claims/{id}/status` `{toStatus, reason?, version}` + header `X-Adjuster-Id`.
1. Load claim; if `version` ≠ current → **409** with the current state (UI shows "someone else updated this").
2. Check transition exists → else **422**; reason required but missing → **422**.
3. **One transaction [You: audit first, then unprocessed notification]**: update claim (version+1, optimistic lock as backstop), insert audit row, insert notification row(s) PENDING (or UNDELIVERABLE + alert).
4. Return 200 with the updated claim. The vendor is never called here.

## 9. Dispatcher and resilience

Background poller (~1 s) picks due PENDING rows, claims each with a lease (`locked_until`; crash → lease expires → picked again), calls `MessagingClient`, outside any transaction.

| Situation | Behaviour |
|---|---|
| 202 | Store `vendor_message_id`, mark SENT (the "processed" step **[You]**) |
| 503 / timeout / network error | Back to PENDING; exponential backoff + jitter |
| 429 | Honour `Retry-After` |
| Other 4xx | FAILED immediately (permanent) |
| Exhausted | FAILED + **alert** on the claims app **[You]** |
| No valid contact | UNDELIVERABLE + alert immediately, no vendor call (CLM-1003) |

- **Idempotency-Key = notification id**, identical on every retry, so a retry after a lost response cannot duplicate.
- Client-side limiter ≤ 4 req/s (under the vendor's 5/s); request timeout 5 s (stub can take 3 s).
- **Retry budget total < 24 h [Call: ~12 h]** because the vendor only remembers keys 24 h.
- **Per-claim ordering**: a notification is not dispatched while an earlier one (lower `seq`) for the same claim and channel is still PENDING/IN_FLIGHT. FAILED/UNDELIVERABLE do not block later ones.
- Manual "retry" on a FAILED notification → PENDING; its alert resolves automatically when it sends.
- Guarantee is at-least-once + vendor-side dedupe, not exactly-once; stated in ADR.
- Cut: circuit breaker (per-row backoff already avoids hammering a down vendor).

## 10. API surface (OpenAPI in `docs/`)

Backend: `GET /api/claims?q=` · `GET /api/claims/{id}` (claim, `allowedNext[{status, requiresReason}]`, history, notifications, alerts) · `POST /api/claims` (add claim, starts Lodged **[You: add claims]**) · `POST /api/claims/{id}/status` · `POST /api/notifications/{id}/retry` · `GET /api/alerts` · `POST /api/alerts/{id}/acknowledge` · `GET /api/track/{trackingCode}` (customer view, no PII beyond first name).
Vendor stub: `POST /messages` (202 + messageId; `Idempotency-Key`, 24 h; ~20% 503; 200 ms–3 s latency; 5 req/s → 429 + `Retry-After`), plus message list and failure-rate/latency controls for the demo UI. Rates are configurable so tests are deterministic.

Contract owner: the backend team owns the contract. It evolves additively (new optional fields, new endpoints); breaking changes get a new versioned path. The UI reads `allowedNext` instead of hardcoding rules.

## 11. Screens

- **Adjuster [You: own screen]**: claim list with search, alert badge, "New claim" form; claim detail with status, history, notifications (pending/sent/failed), alerts, and only valid next statuses. States: loading, validation error (reason required), 409 conflict with reload, notification-failure banner, "Retry" on failed notification. Bulk import not in this slice **[Call]**.
- **Customer tracker [You: a simple, separate UI app; "notification gets pushed to it"]**: opaque tracking code per claim **[Call]**; progress stepper in plain language with "what happens next"; keyboard, screen-reader and contrast basics. **[You: Option 1, live refresh]** The tracker holds a Server-Sent Events connection to `GET /api/track/{code}/events`; after a status change commits, the backend emits a "changed" signal and the page refetches. This is a screen refresh, not a notification: it sits beside the outbox, not inside it. On disconnect or error the page falls back to polling (30 s), shows a "last updated" time and an error banner. An `IN_APP` notification channel is deferred to next steps (it would not solve CLM-1003, since Elena cannot receive the tracking link).
- **Vendor UI [You: separate UI]**: tiny static page served by `vendor-stub`: received messages and failure/latency controls.

## 12. Observability and privacy
Structured logs with a correlation ID (header-propagated through backend → dispatcher → vendor call). Recipients are masked in logs; never logged in full.

## 13. Testing
- Backend: transition table (valid/invalid, reason required), concurrency 409, atomic write (audit + notification committed together; rollback on failure), dispatcher against the stub: 503 retry, 429 `Retry-After`, duplicate delivery (idempotent), crash mid-send (lease expiry), per-claim ordering, CLM-1003 alert.
- Frontend: component tests for allowed-status selection, validation, conflict and failure states; tracker polling/failure.
- Seed: CLM-1001, 1002, 1003 per Appendix B.

## 14. Left to the builder
Package layout, exact backoff constants, UI styling, Flyway vs `schema.sql`, test libraries.

## 14a. Reference data (from the brief, so this doc is self-contained)

Lifecycle (Appendix A). `notify` here follows **[You]**: every row is Yes.

| Status | Allowed next | Brief says notify | Note |
|---|---|---|---|
| Lodged | Under Assessment, Rejected | Yes (acknowledgement) | |
| Under Assessment | Awaiting Documents, Approved, Rejected | **No** | We notify anyway [You] |
| Awaiting Documents | Under Assessment | Yes (state what is needed) | |
| Approved | Repair in Progress, Settled | Yes | |
| Repair in Progress | Settled | Yes | |
| Settled | none (terminal) | Yes | |
| Rejected | none (terminal; reopening out of scope) | Yes (include reason) | reason mandatory |

Seed claims (Appendix B). Contact details are invented placeholders (`@example.com`); the brief gives none.

| Claim | Customer | Contact | Starts as | Edge case |
|---|---|---|---|---|
| CLM-1001 | Priya N. | email + SMS, both opted in | Lodged | happy path, end-to-end demo |
| CLM-1002 | Marcus T. | email only | Under Assessment | two adjusters change it at once → 409 |
| CLM-1003 | Elena R. | none valid (null email/phone, no opt-in) | Awaiting Documents | UNDELIVERABLE + alert |

## 14b. Reviewer questions resolved (all **[Call]** unless noted)

- **Notification content.** One template per (`template_key`, channel), kept as resource files in the backend. Variables: `claimNumber`, `firstName`, status message, next-steps text, `trackingLink`, and `note`. Vendor request body: `{recipient, channel, template, payload}`.
- **Customer-facing note.** The brief says the rejection reason is included in the customer message, and "Awaiting Documents" must state what is needed. So the audit `reason` field becomes a customer-facing `note`, **required** for transitions to Rejected and to Awaiting Documents. The adjuster form labels it "Sent to the customer". Internal remarks are out of scope.
- **Recipient is frozen at write time** (stored on the notification row). Later contact changes do not affect already-queued messages.
- **Ordering edge case.** A FAILED notification does not block later ones, so a customer can miss one message. Accepted: every message states the claim number and the *current* status, so each is self-contained. The adjuster is alerted about the failure.
- **Race: manual retry vs lease expiry.** Both use a conditional update (`WHERE status = ...`), so only one wins. Manual retry is allowed only from FAILED.
- **Actor identity.** `X-Adjuster-Id` required, else **400**. No adjuster table, and no claim assignment: any adjuster may change any claim. `acknowledged_by` comes from the same header.
- **Rule seeding.** Rules and status definitions are upserted by key from `lifecycle.yml` on every start (the file wins; no versioning). Seed claims are inserted only when the claim table is empty. Startup fails if a claim has a status missing from the rules.
- **Webhook stretch.** Reserve DELIVERED/BOUNCED enum values and a nullable `delivered_at` now; build no handler unless time remains.
- **Customer tracker details (still pending your customer discussion):** tracking code = 12-character random base32 (~60 bits); it appears as a link in the notifications and on the adjuster's claim page so it can be shared. The tracker returns customer-safe fields only (display status, message, next steps, status timeline, the customer-facing note); never the actor or internal data. Stepper = linear happy path (Lodged → Under Assessment → Approved → Repair in Progress → Settled) with callouts for the Awaiting Documents and Rejected side states. Enumeration is blocked by code entropy; rate limiting is cut.
- **Running it [You: use Docker for implementation and testing].** Docker is the only host requirement. Build, tests and runtime all go through `docker-compose.yml`; the README's one start command is `docker compose up --build`. Task 7 is a placeholder file marked blocked until Appendix C arrives.

## 15. Open items
- **Appendix C** (design proposal to review, task 7) is missing from the brief; request from CECI recruiting. Task 7 is blocked until then.
- Submission contact is a placeholder in the brief.
- Scoping note (task 1) and the AI journal are to be written in the user's own words; this document is the design, not that note.
