# ADR 0001: Notify the vendor through a transactional outbox

Status: accepted (2026-12-05)

## Context
Every status change must tell the customer, through a third-party messaging vendor that is slow (0.2-3 s), unreliable (about 1 in 5 requests fail with 503), rate limited (5 requests/s, then 429), and remembers idempotency keys for 24 hours. Two things must hold:

1. The adjuster's save must never fail or hang because the vendor is down.
2. A committed status change must never silently lose its notification, and a customer must never be told about a change that did not commit.

## Decision
Write the claim update, the audit row and the notification rows (the **outbox**) in **one database transaction**. A separate dispatcher inside the backend reads due rows and calls the vendor **outside** any transaction, after commit.

* Dispatcher: leases a row (`PENDING` -> `IN_FLIGHT` with an expiry) using a conditional update, sends it, and applies the outcome in a short transaction. A lease that expires (dispatcher crashed) returns the row to `PENDING`.
* Idempotency: the notification id is the `Idempotency-Key`, identical on every retry, so a resend after a lost response or a crash cannot produce a second SMS.
* Retries: exponential backoff from 5 s, doubling, capped at 1 h, with +/-20% jitter; honour `Retry-After`; give up after 15 attempts or 12 h from creation, whichever first. The budget stays well inside the vendor's 24 h idempotency memory, so a late retry can never be treated as a new message.
* Give-up: the notification becomes `FAILED` and an `OPEN` alert appears on the claim; an adjuster can retry (fresh budget) or phone the customer. No usable contact at all is `UNDELIVERABLE` plus a `NO_CONTACT` alert straight away.
* Ordering: per claim and channel by `seq`; a later message waits for an earlier one that is still `PENDING` or `IN_FLIGHT`.
* Rate: a sliding-window limiter allows at most 4 sends in any rolling second. A token bucket would allow up to twice that across a window boundary and trip the vendor's 5/s limit.
* The vendor sits behind a `MessagingClient` interface that never throws and returns `Accepted`, `Retry` or `Permanent`, so replacing the stub with the real vendor is one new class.

## Alternatives rejected
* **Call the vendor inside the request.** The adjuster's click would take up to 3 s and fail one time in five; a failure after the database commit (or a commit after a vendor success) leaves the two systems disagreeing.
* **In-memory queue or `@Async` after commit.** Simple and fast, but a restart or crash between commit and send loses the notification with no trace. That is exactly the failure we are told must not happen.
* **Message broker as the only record** (publish to Kafka/SQS from the request). Needs a dual write (database + broker) with the same atomicity problem, and a broker to operate for a take-home. Right direction at scale, see below.

## Consequences
* A manual retry starts a fresh 12 h budget (`budget_started_at`), but the vendor only remembers idempotency keys for 24 h. Retrying a notification more than 24 h after an attempt the vendor may have accepted can therefore send a duplicate; the adjuster screen should warn about this (next step).
* A send outcome is applied only if the dispatcher still holds the lease it took; a late outcome from a dispatcher whose lease expired is discarded, and any delay the vendor asks for (`Retry-After`) is clamped to the end of the budget.
* Delivery is **at least once** toward the vendor and **effectively once** for the customer thanks to the idempotency key.
* Notifications arrive seconds after the change, not synchronously. The adjuster screen shows each notification's state, so this is visible rather than hidden.
* The outbox table needs retention and monitoring (a growing `PENDING` count is the alarm).

## Production direction
Keep the outbox table as the source of truth. Run several dispatchers with `FOR UPDATE SKIP LOCKED`. When volume or fan-out requires it, add a relay (or Debezium CDC) that publishes outbox rows to a broker; consumers dedupe on the notification id. Add a circuit breaker around the vendor client so a long outage stops burning attempts. Add a delivery-receipt webhook to move `SENT` to `DELIVERED` or `BOUNCED`.
