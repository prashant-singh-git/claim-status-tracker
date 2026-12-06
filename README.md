# Claim Status Tracker

InsureTech Digital's claims platform slice: an adjuster moves claims through their lifecycle, the customer is told about every change through a (slow, unreliable, rate-limited) messaging vendor, and the customer can watch their claim on a tracking page that updates live.

Four things run locally:

| App | URL | What it is |
|---|---|---|
| Adjuster | http://localhost:5173 | Find claims, add a claim, change status, see notifications and alerts |
| Customer tracker | http://localhost:5174/`<tracking code>` | Plain-language progress page; the claim screen shows the link to share |
| Vendor stub | http://localhost:9090 | The messaging vendor's own UI: messages received, failure and latency controls |
| Backend API | http://localhost:8080/api/claims | Spring Boot; contract in [`docs/api/openapi.yaml`](docs/api/openapi.yaml) |

## Run it

Prerequisites: **Java 17**, **Maven 3.6+**, **Node 22**. No Docker, no external database.

```powershell
.\run-all.ps1            # Windows PowerShell: builds if needed, starts all four, waits until they answer
.\run-all.ps1 -Reset     # same, from a fresh database (re-seeds CLM-1001..1003)
.\run-all.ps1 -Stop
```
```bash
./run-all.sh             # macOS / Linux / Git Bash; Ctrl+C stops everything
./run-all.sh --reset
```

Or run everything in Docker (builds the images from source; data persists in a volume):

```powershell
docker compose up -d --build
docker compose down        # stop (add -v to also delete the database)
```

The UIs are served by nginx, which forwards `/api` to the backend; the ports are the same as above.

Logs of the script run are in `logs/`. In the adjuster app, type any adjuster ID in the top bar first (authentication is out of scope, so the ID is trusted and recorded in the audit trail).

**Windows note.** On some Windows 11 builds JDK 17 cannot open a network selector and no Java server starts ("Unable to establish loopback connection"). The run scripts and the Maven test configuration pass `-Djdk.net.unixdomain.tmpdir=./.tmp` to avoid it; if you start a jar by hand, add the same flag. Install npm dependencies from inside each UI folder (`cd adjuster-ui; npm install`): `npm --prefix` did not honour the folder for `install` on the machine this was built on.

**Maven mirror note.** `.mvn/settings.xml` (applied by `.mvn/maven.config`) points Maven at Maven Central for this project only, because the author's machine-wide mirror was unreachable. Delete `.mvn/maven.config` to use your own settings.

### A walk-through (the seed data is Appendix B)
* **CLM-1001** (email and SMS): move it to *Under Assessment*. Within seconds the vendor UI shows an email and an SMS. Raise the vendor failure rate to 100% first and watch the same message retried with the same idempotency key, with backoff, then delivered once when you lower it.
* **CLM-1002**: open it in two browser tabs, change the status in both. The second gets "Someone else updated this claim" and the screen refreshes to the current state, keeping what was typed.
* **CLM-1003** (no usable contact): move it to *Under Assessment*. The customer cannot be told, so an alert appears on the claim and in the list until an adjuster acknowledges it.
* Open a claim's tracking link in another window and change the claim: the tracker updates without a refresh. Stop the backend and it keeps showing the last known state with a banner and polls until the backend returns.

## Tests

```bash
mvn -B test                                  # backend and vendor stub (JUnit 5, MockMvc, real H2)
cd adjuster-ui && npm test -- --run          # Vitest + React Testing Library
cd tracker-ui  && npm test -- --run          # Vitest + RTL + axe accessibility checks
```
What is covered, in the places where it is easy to be wrong: every transition and the note rule; optimistic-concurrency conflict with two real threads; **atomicity** (a failure writing the notification rolls back the status change and audit row); the dispatcher against scripted vendor outcomes (503 backoff, 429 `Retry-After`, permanent error, 15-attempt and 12-hour give-up, lease expiry, per-claim ordering, same idempotency key on every retry, rate limit); the HTTP adapter against a real HTTP server; no full email or phone in logs; correlation id from request to vendor call; customer view exposes an exact key set; SSE emits only after commit; UI loading, error, validation, conflict and failure states; tracker polling fallback; palette contrast.

## How it fits together

```
adjuster-ui ──► backend ──(one DB transaction)──► claim + audit row + notification rows (outbox)
                  │                                              │
tracker-ui ◄─SSE──┘                          dispatcher ◄─────────┘  (after commit, outside any transaction)
                                                  │  MessagingClient: Idempotency-Key = notification id
                                                  ▼
                                            vendor (stub)
```

* **Transactional outbox**: the status change and its notifications commit together; a background dispatcher sends afterwards. The adjuster's save never waits for, or fails because of, the vendor, and nothing is lost if the process dies. [ADR 0001](docs/adr/0001-transactional-outbox.md).
* **Rules as data**: statuses and transitions live in `lifecycle.yml`, loaded into tables on every start. [ADR 0002](docs/adr/0002-lifecycle-rules-as-data.md).
* **Resilience at the vendor**: stable idempotency key, jittered exponential backoff, `Retry-After`, a retry budget kept inside the vendor's 24 h idempotency memory, lease-based crash recovery, a limiter that keeps us at 4/s against the vendor's 5/s, per-claim ordering, and an alert on the claim when a customer could not be told.
* **PII**: recipients are masked in the API and logs (`p***@example.com`, `***0001`); every request and every dispatcher line carries a correlation id.
* Data model: [`docs/data-model.md`](docs/data-model.md).

### Technology choices
* **Spring Boot 3 / Java 17 / Maven**: allowed by the brief and already on the machine; mature transaction, scheduling and test support, which is exactly what the outbox needs.
* **H2 (file mode, PostgreSQL mode)**: zero setup and persistent between runs; the SQL is portable to PostgreSQL. SQLite would also work but has weaker concurrency semantics, which matter here.
* **React + TypeScript + Vite** for both UIs: small, fast to test with Vitest and Testing Library. Two separate apps because the adjuster and the customer are different actors with different needs and risk (the customer app is public-facing and tiny). No router and no global store: two screens and small server state do not need them.
* **SSE for the tracker's live refresh** rather than WebSockets (one-way, auto-reconnecting, plain HTTP) or polling only (up to 30 s stale). The event carries no data; the page re-fetches, so it cannot show uncommitted or stale state, and polling is the fallback.
* **Vendor stub as its own app** with its own UI, so the integration is exercised over real HTTP with real failures.

### Production
PostgreSQL with Flyway; `FOR UPDATE SKIP LOCKED` so several instances can drain the outbox; broker relay or CDC when volume or fan-out grows; circuit breaker around the vendor; encrypted PII and retention; real authentication and authorisation (adjuster identity from the identity provider, tracking codes with expiry and rate limiting); OpenTelemetry traces and an alert on outbox depth.

## What is not done, and what is next

**Needs input from CECI**
* **Task 7, design review of Appendix C.** The brief I was given ends at Appendix B; the contractor's proposal was never included. [`docs/design-review.md`](docs/design-review.md) says so and gives a one-page peer review against the standard inline-vendor-call design plus a checklist to apply to the real text. It must be re-checked against the real proposal once CECI supplies it.
* **Scoping note** ([`docs/SCOPING.md`](docs/SCOPING.md)): written and reviewed by the author.

**Deliberate deviation from Appendix A**: *every* status change notifies the customer, including Under Assessment.

**Known gaps**
* Awaiting Documents exits only to Under Assessment, so a claim whose customer never replies has no automatic way out.
* Adding claims is by form; bulk (CSV) import is not built.
* No authentication (out of scope); the adjuster ID and the tracking code are trusted as given. No rate limiting on the tracker endpoints.
* A manual retry more than 24 h after the original attempt can duplicate a message the vendor already accepted (its idempotency memory is 24 h).
* No circuit breaker around the vendor; a long outage keeps retrying within the 12 h budget.
* No delivery-receipt webhook, so `DELIVERED` and `BOUNCED` exist as statuses but are never set.
* The tracker's list of steps is presentation config in `tracker-ui`, not driven by the rules file.
* No in-app notification channel (it would not help a customer with no contact details, who cannot receive the tracking link anyway).
* No admin screen for editing rules; they change through `lifecycle.yml`.

**Next, in priority order**: (1) the Appendix C design review once supplied; (2) circuit breaker and outbox-depth alerting; (3) delivery-receipt webhook; (4) timeout transition out of Awaiting Documents; (5) CSV import; (6) PostgreSQL and Flyway; (7) rules admin screen.

## Documents
* [`docs/SCOPING.md`](docs/SCOPING.md): scoping note: what is built, what is not, business assumptions
* [`docs/api/openapi.yaml`](docs/api/openapi.yaml): API contract, ownership and evolution rules
* [`docs/data-model.md`](docs/data-model.md), [`docs/adr/`](docs/adr/): data model and decisions
* [`docs/design-review.md`](docs/design-review.md): task 7 (written without the missing Appendix C; see the note at its top)
* [`docs/AI_JOURNAL.md`](docs/AI_JOURNAL.md): how AI was used on every task: what I asked, accepted, challenged, overrode, and the AI mistakes caught
* [`docs/superpowers/`](docs/superpowers): the design spec and the implementation plan this was built from

Submission contact: *placeholder in the brief, to be filled in by the author.*
