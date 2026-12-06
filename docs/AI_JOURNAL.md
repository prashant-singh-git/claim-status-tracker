# AI Working Journal

A running log, committed alongside the code. One entry per significant AI interaction.

## Entry template

```
### NN: <topic>  (<time>, <tool/model>)
**Asked:** what I asked for
**Accepted:** what I took as-is
**Challenged:** what I questioned, and what came back
**Overrode:** what I changed, and why
**AI mistake caught:** yes/no, and what
```

## Entries

### 01: Reading the brief  (2026-12-05, Claude Code)
**Asked:** Analyse the assessment document and tell me how to approach it.
**Accepted:** The suggested deliverable structure (scoping note first, journal as a running log, outbox for notifications).
**Challenged:** n/a
**Overrode:** n/a
**AI mistake caught:** The AI initially saw no problem with the brief. On a closer read it flagged that **Appendix C (the design proposal for task 7) is missing** from the document; I confirmed it and will request it from CECI.

### 02: Requirements brainstorming and design  (2026-12-05, Claude Code)
**Asked:** Brainstorm the requirements actor by actor, then write the design.
**Accepted:** Transactional outbox, rules-as-data, per-claim notification ordering, SSE for the tracker.
**Challenged:** I questioned why audit row and notification must share a transaction (kept the two-step flow, outbox write atomic). I asked for the lifecycle to be configurable rather than hardcoded.
**Overrode:** The AI defaulted to a polling tracker and a hardcoded notify-table from the brief. I decided every status change notifies (deviating from Appendix A), the tracker is a separate app and updates by push, and builds and tests initially planned for Docker (later switched to the host JVM when the daemon was unavailable).
**AI mistake caught:** It had silently filled in several requirements (tracking code, polling interval, CLM-1003 handling) as if they were decided. I called these out and they are now labelled as assumptions in the design doc.

### 03: Task 2, backend scaffold and lifecycle rules as data  (2026-12-05, Claude Code)
**Asked:** Implement Task 2 of the plan test-first: Spring Boot scaffold, rules tables seeded from `lifecycle.yml`, `LifecycleRules` API.
**Accepted:** Upsert-by-key seeding where the file wins; rules read from the database on every call (tiny tables, no cache).
**Challenged:** I asked to run everything on the host JVM when the Docker daemon would not start. Maven then failed because `~/.m2/settings.xml` mirrors all downloads to an unreachable internal server; I chose a project-only settings file pointing at Maven Central rather than touching global settings.
**Overrode:** Plan said Docker for builds; changed to host Maven/Node.
**AI mistake caught:** (1) The plan's `record TransitionRule(..., boolean notify, ...)` is not valid Java (a record component cannot be called `notify`); renamed to `notifyCustomer`. (2) The AI's own test asserted 10 transitions while Appendix A has 9; the RED/GREEN run exposed the miscount and the test, not the data, was fixed.

### 04: Task 3, claims, seed data and read API  (2026-12-05, Claude Code)
**Asked:** Claims/customers/audit entities, Appendix B seed data, list/search/get/create endpoints, test-first.
**Accepted:** Claim id = claim number; `@Version` column that Task 4 will also check against the client's version; DB sequence for new numbers.
**Challenged:** The plan put the startup validator test in Task 2, before a `Claim` entity existed; validation logic stayed pure in Task 2 and the runner that feeds it claim statuses was added here.
**Overrode:** `POST /api/claims` also requires `X-Adjuster-Id` (the plan only said so for status changes) because the history row needs an actor.
**AI mistake caught:** none this task; the first draft of the test layout put the runner in the `rules` package, which would have made `rules` depend on `claims`, so it moved.

### 05: Task 4, status change, audit and concurrency  (2026-12-05, Claude Code)
**Asked:** Server-enforced transitions, mandatory customer note, audit rows, 409 on stale or racing updates.
**Accepted:** A pre-check of the client's `version` plus JPA `@Version` as the backstop for true races.
**Challenged:** Where to catch the lost-race exception. A plain `@Transactional` method cannot catch a commit-time failure, so the service uses a `TransactionTemplate` and builds the 409 body from a fresh read.
**Overrode:** none.
**AI mistake caught:** none; the two-thread test (exactly one 200 and one 409, one audit row) is what proves the backstop works.

### 06: Task 5, transactional outbox write  (2026-12-05, Claude Code)
**Asked:** Write the audit row and the notification intent in the same transaction as the status change; resolve which channels a customer can actually be reached on; record an alert when none.
**Accepted:** One outbox row per valid opted-in channel, a per-(claim, channel) sequence number, and a single UNDELIVERABLE row plus an OPEN alert when a customer has no usable contact (CLM-1003's case).
**Challenged:** The AI first proposed a catch-all exception handler so the rollback test could assert HTTP 500. I rejected it: it would also swallow Spring's own 404/405/400 handling. The test now asserts the exception propagates and then checks the database state through the API.
**Overrode:** `PiiMasker` was pulled forward from Task 10 because the adjuster view must show masked recipients from day one.
**AI mistake caught:** The plan's test list assumed `@MockitoSpyBean`, which only exists from Spring Boot 3.4; this project is on 3.3.5, so the test uses `@SpyBean`. The rollback test (spy makes the outbox write fail, status/version/audit/notification counts stay unchanged) is the evidence that the three writes are atomic.

### 07: Task 6, vendor stub  (2026-12-06, Claude Code)
**Asked:** A separate vendor app: `POST /messages` with idempotency keys (24 h), about 1 in 5 503s, 200 ms to 3 s latency, 5 requests/s then 429 with `Retry-After`, plus a small UI and runtime knobs for demos.
**Accepted:** Behaviour order: rate limit, latency, idempotency replay, random failure, store. A 503 stores nothing, so a retry with the same key is treated as new.
**Challenged:** The unit tests passed, but I asked for a real run of the packaged app. It would not start on this machine at all.
**Overrode:** none.
**AI mistake caught:** (1) The AI first blamed my temp folder path and tried `java.io.tmpdir`; that did not help. A standalone `Selector.open()` probe disproved it and showed the right property is `jdk.net.unixdomain.tmpdir` (a JDK 17 on Windows build 26300 quirk). The run scripts and README must carry that flag. (2) A "smoke test" that printed `000` for every call was almost read as a pass: it was a connection failure, not a result.

### 08: Task 7, vendor client port and HTTP adapter  (2026-12-06, Claude Code)
**Asked:** A `MessagingClient` interface the dispatcher depends on, plus an HTTP adapter that never throws and classifies every outcome (accepted, retry, permanent).
**Accepted:** Sealed `SendResult` (Accepted / Retry / Permanent) so the dispatcher never touches HTTP details; the swap to the real vendor is one new class.
**Challenged:** What to do with a `202` whose body is empty, malformed or has no usable `messageId`. Marking it sent would lose the notification if the vendor did not really take it; so it is a Retry, and the stable idempotency key makes the retry safe.
**Overrode:** none.
**AI mistake caught:** The tests use the JDK's built-in HTTP server, which hit the same Windows `Selector.open()` problem as the stub. Caught on the first run, fixed once in the parent pom (surefire `argLine`) instead of per test. Also, `Retry-After` can be an HTTP date; the adapter only trusts the seconds form and otherwise returns no hint, so the dispatcher uses its own backoff.

### 09: Task 8, dispatcher, retries, alerts, manual retry  (2026-12-06, Claude Code)
**Asked:** A background dispatcher that sends outbox rows to the vendor outside any transaction, with exponential backoff, a 12 h / 15 attempt budget, per-claim ordering, crash-safe leases, a rate limiter, alerts when a notification gives up, and a manual retry.
**Accepted:** A sliding-window limiter at 4/s instead of a token bucket (a bucket allows a 2x burst across a window boundary, which would trip the vendor's 5/s limit); a conditional `UPDATE ... WHERE status = PENDING` as the lease so two dispatchers cannot take the same row; the notification id as idempotency key on every retry.
**Challenged:** The first full run had 5 failures that depended on test order. I did not retry or loosen the tests: the shared dispatcher kept limiter grants from earlier tests while the test clock was reset to the same instant.
**Overrode:** none.
**AI mistake caught:** The limiter was built inside the dispatcher, so tests could not reset it. It is now an injected bean with `reset()`. The same debugging showed a real gap: if the system clock steps backwards the limiter would have blocked sending until the old time came round again, so it now clears its window in that case (covered by a new test).

### 10: Task 9, customer tracker API and live updates  (2026-12-06, Claude Code)
**Asked:** A customer view of a claim by tracking code, plus a live "something changed" signal so the tracker page updates without a manual refresh.
**Accepted:** The SSE event carries no data: the page re-fetches the view, so it can never show uncommitted or stale state, and polling repairs a missed event. The event is published inside the status-change transaction but delivered `AFTER_COMMIT`, so a rollback emits nothing (tested with the same writer spy as the outbox atomicity test).
**Challenged:** What "customer-safe" means. The test asserts the exact JSON key set, so adding a field (actor, version, recipient, alerts) later fails the build instead of leaking silently.
**Overrode:** none.
**AI mistake caught:** (1) A 404 on the SSE endpoint would have become a 406: the client asks for `text/event-stream` and the error body is JSON, so the handler sets the content type explicitly (covered by `sse_unknownCode_returns404`). (2) My first "emitter removed on completion" test failed because MockMvc does not run the servlet container's completion callbacks until the async dispatch is performed; the test now does that rather than weakening the assertion. A closed browser tab is also covered through the failed-send path.

### 11: Task 10, correlation ids and PII-safe logging  (2026-12-06, Claude Code)
**Asked:** Follow one status change across the adjuster request, the outbox row and the vendor call, without ever writing a customer's full email or phone number to a log.
**Accepted:** A filter owns the id (the caller's `X-Correlation-Id` if it is safe, otherwise a UUID) and puts it in the logging context, the response header and the audit row. The dispatcher restores the id from the audit row of the change that caused the notification, so the vendor call and its log lines carry the id of the original request, even though they run seconds or hours later on another thread.
**Challenged:** Whether to trust the incoming header. A newline or a huge value would let a caller forge log lines or bloat every row, so anything that is not 1 to 64 characters of letters, digits, `.`, `_`, `-` is replaced (tested).
**Overrode:** The controllers used to read the raw header (null when absent); they now read the filter's id, so a request without a header still gets a stored id.
**AI mistake caught:** I wrote a nested helper class just to name an `@Order` constant and referenced it before it existed; compile error on the first run, replaced by the constant. The privacy test checks that the captured log does contain the notification ids and correlation id, so it cannot pass just because nothing was logged.

### 12: Task 11, adjuster UI: list, search, new claim  (2026-12-06, Claude Code)
**Asked:** The adjuster's own app: find a claim, spot the ones with open alerts, add a new claim, with the loading, error and validation states the brief asks for.
**Accepted:** No router and no global store for two screens and small server data: the URL hash picks the screen, and one small `useAsync` hook discards a slow earlier response so a stale search can never overwrite a newer one. The dev server proxies `/api` to the backend, so the browser sees one origin.
**Challenged:** The adjuster id. Auth is out of scope, but every change is audited with who made it, so mutations are blocked in the client until an id is entered (and the server rejects a missing header anyway).
**Overrode:** none.
**AI mistake caught:** Before running anything I reread my own tests and fixed two that were wrong: a selector for "this row has no badge" that tested nothing, and `getByLabelText(/email/i)` that would have matched two labels. Also `npm --prefix <dir> install` ignored the directory under Git Bash on this machine and looked for `package.json` in the repo root; installs are run from inside the folder (the README says so).

### 13: Task 12, adjuster UI: claim detail and status change  (2026-12-06, Claude Code)
**Asked:** The claim screen: current status and history, only the legal next statuses, a required customer note where the rules demand one, and honest handling of the failure cases (someone else changed the claim, a notification failed, a customer could not be reached).
**Accepted:** The server's list of allowed next statuses is the only thing the dropdown offers, so the screen never needs its own copy of the rules. On a version conflict the screen adopts the claim the server returns (no extra fetch), shows "Someone else updated this claim", and keeps the half-typed note instead of losing the adjuster's work.
**Challenged:** Client-side validation versus the server. The note check in the browser is only a convenience (whitespace does not count); a server `NOTE_REQUIRED` is shown next to the note field too, because the server is the authority.
**Overrode:** none.
**AI mistake caught:** The first green run still printed React `act(...)` warnings from the pending-state test, which resolved a promise and then ended without waiting for the UI to settle. I fixed the test to await the update and assert the button is enabled again, rather than ignore the noise: a warning like that usually hides a race.

### 14: Task 13, customer tracker app  (2026-12-06, Claude Code)
**Asked:** A simple, separate page for the customer: where the claim is in plain words, what happens next, live updates, and basic accessibility (keyboard, screen reader, contrast).
**Accepted:** The stream tells the page "changed" and the page re-fetches, so it can never show something the server did not return. If the stream drops the page polls every 30 s until it reconnects, keeps showing the last known data with an error banner and a "last updated" time, and a status change while the page is open is announced in a polite live region (not on first load). Awaiting Documents and Rejected are shown as a callout with the adjuster's note instead of a step on the happy path.
**Challenged:** jsdom cannot compute colours, so axe's contrast rule cannot run in the unit tests, and "no axe violations" would otherwise quietly say nothing about contrast. I turned that rule off explicitly and added a test that reads the CSS palette and checks every text/background pair is at least 4.5:1. A control test also proves axe really flags a violation (a missing `alt`), so the other accessibility tests cannot pass vacuously.
**Overrode:** none.
**AI mistake caught:** Two bugs in my first `useTracker`: (1) it would have opened a live stream for an unknown tracking code; (2) it re-fetched on every stream `open`, so each page load fetched twice. My polling test also double-counted the catch-up fetch. All three fixed before the first run was trusted. Known limit, stated in the README: the stepper's list of steps is presentation config in this app, so a change to the lifecycle rules needs a matching edit here.

### 15: Task 14, documentation, run scripts and end-to-end verification  (2026-12-06, Claude Code)
**Asked:** Make the system start with one command, write down the contract, data model and decisions, and prove the whole thing works as a user would meet it, not only through unit tests.
**Accepted:** Run scripts that check the ports are free, wait until every service actually answers, and stop only what they started. The API contract includes the vendor's side (`Idempotency-Key`, 429 `Retry-After`, what a 202 without a message id means) so both halves are reviewed against the same text, plus ownership and the additive-change rule.
**Challenged:** Whether green tests were enough. I ran the real system and walked the scenarios from the brief: CLM-1001 delivered by email and SMS; the vendor forced to fail, then the same notification retried with the same key and delivered once; CLM-1002 edited by two adjusters at once (one 200, one 409, one history row); CLM-1003 raising an alert that the adjuster acknowledged in the browser; the tracker updating live over a real event stream and announcing the change.
**Overrode:** The README claims nothing about Appendix C: it says plainly that task 7 is blocked on an empty appendix.
**AI mistake caught:** The walk-through found wording the tests could not: the rules said the customer's reason was "shown below" but the tracker shows it above, and the SMS has no such layout at all. Reworded to be channel-neutral, then rebuilt and re-checked live (the first restart still served the old text because the jar had not been rebuilt; the script's `-Build` switch exists for that). Also added a `.gitattributes` so `run-all.sh` keeps LF endings on a Windows checkout.

### 16: Final whole-branch review and fix pass  (2026-12-06, Claude Code)
**Asked:** A fresh-context reviewer (a separate agent on the most capable model, not the one that wrote the code) read the whole branch against the spec, the ADRs and the docs, and hunted for the failure modes the tests did not cover.
**Accepted:** Five Important findings, each fixed test-first: (1) a note typed for Rejected was still sent, and shown to the customer, after the adjuster switched to Approved; (2) a vendor `Retry-After` of a day, or a hostile huge value, could schedule a retry outside the 12 h budget or throw while applying the outcome and loop silently; (3) a manual retry did not really get a fresh budget; (4) over-long input became a database error and a 500; (5) a dispatcher whose lease had expired could overwrite a row another dispatcher had finished.
**Challenged:** The reviewer's severity labels: I re-graded by what a customer or adjuster would actually get. The review's twelve minor findings (heartbeat and cap for the live streams, binding the servers to localhost, sanitising the actor header, a few UI races, wording in two docs) are not fixed and are listed as deferred in the final summary rather than quietly dropped.
**Overrode:** The earlier decision to add no catch-all error handler stands (it would swallow Spring's own 404/405); the size limits remove the cause of the 500 instead, and the README no longer needs to claim otherwise.
**AI mistake caught:** I had written "retries always stay inside the vendor's 24 h idempotency window" in three documents and one code comment; the review showed two ways it was false. The claim is now enforced by a clamp with a test, and the one remaining hole (manual retry after 24 h) is written down rather than hidden.

### 17: Stale messages found in manual testing  (2026-12-06, Claude Code)
**Asked:** After I walked the happy flow myself, I reported that old messages stayed on screen: CLM-1003 showed three stacked "no contact" alerts, and an error from a failed attempt stuck around while I started something else. Only the message relevant to the current action should show. I also asked for a real two-adjuster test.
**Accepted:** Two root causes, each fixed test-first. Backend: every status change for a customer with no contact details raised a new open alert and never closed the earlier ones; a new one now resolves the older open ones for that claim and keeps them as history. UI: the error banner survived choosing a different status, and the note error survived typing the note; both now clear on the new action.
**Challenged:** Deleting the old alerts. I kept them (resolved) because the audit trail should show that the customer was not told at each step.
**Overrode:** none.
**AI mistake caught:** My own tests had asserted the buggy behaviour: the existing no-contact test only counted one alert, so the stacking never failed a test. I wrote the two-step case that fails first, then fixed it. Verified in two real browser tabs on the Docker stack: one save, one "Someone else updated this claim" banner that clears when the adjuster picks another status; and CLM-1003 ends with exactly one open alert after two changes. Side finding: the adjuster ID is stored per browser, so two tabs share one ID and the second ID typed wins in the audit trail.


**Pace.** The AI wrote most of the code and tests quickly, which let me spend the time on decisions: what the integration boundary is, what must commit atomically, how long to retry, what a customer is allowed to see. Those came from conversation before any code (design spec first, then a plan of 14 small tasks, tests before code in each). The slow parts were not typing: they were environment problems that no amount of generated code removes (an unreachable Maven mirror, Docker not running, a JDK that cannot open a network selector on this Windows build).

**Quality.** The tests found real problems, not just confirmed the happy path: a rate limiter that never recovered when the clock moved backwards, a 404 that would have turned into a 406 on the live-update stream, a tracker that would have opened a live stream for an unknown code and fetched twice on every page load, and next-steps wording that referred to a layout ("shown below") that differs by channel. Running the real system end to end (four processes, real HTTP, a browser) after the unit tests were green is what found the wording problem; no test could have.

**AI errors caught (details in each entry).** A catch-all error handler proposed only to make one test pass; a framework annotation that does not exist in the version in use; a wrong first diagnosis of the Windows startup failure (disproved with a standalone probe, not argued); a "smoke test" that printed `000` for every call and nearly passed as success; two of my own UI tests that asserted nothing; a limiter built where tests could not reset it. In each case the evidence, not the AI's confidence, settled it.

**What I did not delegate.** The scoping note is mine to write in my own words (the repository holds only headings and prompts). I did not let the AI invent Appendix C: the brief I received has the heading and no content, so the design review is a stated placeholder rather than a plausible-looking guess.

**What I would do differently.** Run the whole system end to end earlier than the last task; the wording defect would have shown up a week sooner on a real team.
