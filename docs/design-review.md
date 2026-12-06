# Design review: status change and notification flow (task 7)

**Read this first.** The brief tells me to review "the design proposal … written by a senior contractor" (Appendix C), but the copy I received ends at Appendix B: the proposal itself was never included. I have not seen the contractor's text, so I have not invented a critique of it. Below is the review I would give against the design this problem most often attracts, and which the brief's own edge cases are written to catch: *the status endpoint updates the claim, then calls the vendor inline, and returns when the vendor answers.* If the real proposal differs, the checklist at the end shows where to look; I will apply it to the real text as soon as it is supplied.

---

**To the author,**

Thanks for writing this down. Having the flow on paper made it easy to test against the failure cases. Here is what I would keep, change and propose.

## Keep
* **One place that owns "what happens when a status changes".** A single service, not logic scattered across controllers and UI, is the right shape.
* **Customer messages come from templates keyed by status.** It keeps wording reviewable and lets us change copy without a deploy.
* **An audit record of every change.** Claims are a regulated record; keep it append-only.

## Change
1. **Do not call the vendor inside the request.** The vendor fails about 1 call in 5 (503), takes up to 3 s, and rate-limits at 5/s. Called inline, the adjuster's save is as slow and as unreliable as the vendor: a 503 either fails a change that was valid, or succeeds in the database while the customer is never told. *Failure:* claim saved as Approved, vendor returns 503, no retry, customer never hears.
2. **The claim update and the "to notify" intent must commit together.** Two separate writes (update, then send) cannot both be atomic. A crash between them silently loses the message.
3. **Retries need a stable idempotency key.** A retry that generates a new key can send the customer two copies when the first call timed out but succeeded. The vendor remembers keys for 24 h, so the key must be fixed at write time and retries must finish inside that window.
4. **Concurrency is unaddressed.** Two adjusters changing CLM-1002 at once means last-write-wins: one decision and its notification vanish. Use a version check and return a conflict that shows the current state.
5. **"Log and move on" on failure hides a customer who was not told.** Failures need to be visible to the adjuster (CLM-1003 has no usable contact at all).
6. **Order and PII.** Two quick changes can reach the customer out of order; and full email/phone numbers in logs are a privacy incident.

## Propose instead: a transactional outbox
In **one database transaction** write the claim update, the audit row and one *notification row per channel* (status PENDING, idempotency key = its id). Return to the adjuster. A background dispatcher then sends after commit, outside any transaction:
* exponential backoff with jitter, honouring `Retry-After`, a 15-attempt / 12 h budget kept inside the vendor's 24 h memory;
* a limiter at 4/s against the vendor's 5/s, and per-claim, per-channel sequence so messages leave in order;
* crash recovery by lease (a row in flight whose lease expired is picked up again, with the same key);
* when it gives up, or there is no contact, an **alert on the claim** that an adjuster must acknowledge.

**Why this, and what it costs:** the customer may be told seconds after the save instead of during it, and there is a dispatcher to run and monitor. The alternative of a message broker is sound at higher volume or fan-out, but adds infrastructure that this single-vendor flow does not yet need; the outbox table is the step that makes moving to one later safe. I would also like us to agree whether *every* status change notifies the customer (I chose yes, which deviates from Appendix A for Under Assessment); it is a business decision we should make explicitly, not by accident in code.

Happy to walk through [ADR 0001](adr/0001-transactional-outbox.md) together; if there is a reason inline sending was preferred (for example a delivery guarantee I am missing), I would like to hear it.

---

## Checklist to apply to the real Appendix C
| Question | Where it bites |
|---|---|
| Is the vendor called inside the request or transaction? | Latency, 503s, lost or duplicated messages |
| Are the status change and the intent to notify written atomically? | Crash between the two |
| Is the idempotency key fixed before the first attempt and reused? | Duplicate sends on timeout |
| Do retries stay inside the vendor's 24 h key memory, with backoff and `Retry-After`? | Duplicates, thundering herd |
| What stops two adjusters overwriting each other? | Lost decisions |
| What does an adjuster see when a customer cannot be reached? | Silent failure |
| Is send order per claim preserved? | "Approved" arrives before "Under Assessment" |
| Are recipients masked in logs? | PII exposure |
