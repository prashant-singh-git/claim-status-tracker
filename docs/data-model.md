# Data model

H2 in file mode (`./data/claims`) with PostgreSQL compatibility. The schema is created by Hibernate (`ddl-auto: update`) from the entities; that is fine for an assessment and **not** what I would ship (see "Production" below). Time is stored as UTC instants.

```
customer 1 ──── * claim 1 ──── * claim_status_history
                      │
                      ├──── * notification   (the outbox)
                      └──── * alert  ──── 0..1 notification

status_def 1 ──── * status_transition (from_status, to_status)      <- the lifecycle rules, as data
```

## Tables

### `claim`
| column | notes |
|---|---|
| `id` PK | The claim number itself (`CLM-1001`). New numbers come from a database sequence starting at 1004 (1001-1003 are seeded). |
| `customer_id` FK | |
| `description` | |
| `status` | The status **name** (`Under Assessment`), validated against `status_def`. |
| `version` | `@Version`: optimistic concurrency. Starts at 0 and increments on every change. |
| `tracking_code` UNIQUE | 12 characters, base32, secure random. The customer's only credential. |
| `created_at`, `updated_at` | |

### `customer`
`name`, `email`, `phone`, `email_opt_in`, `sms_opt_in`. A channel is used only if the customer opted in **and** the address is valid (email pattern; phone `+` and 8-15 digits). Nothing usable means one `UNDELIVERABLE` notification and an `NO_CONTACT` alert (CLM-1003 in the seed data).

### `claim_status_history` (audit trail, append-only)
`id`, `claim_id`, `from_status` (null for creation), `to_status`, `note` (customer-facing), `actor` (from `X-Adjuster-Id`), `occurred_at`, `correlation_id`. Statuses are stored as **names**, not foreign keys, so the trail stays readable and valid even if a rule or status is later renamed or retired. The `correlation_id` is how the dispatcher later logs and calls the vendor under the id of the request that caused the notification.

### `notification` (the transactional outbox)
| column | notes |
|---|---|
| `id` PK (UUID) | Also the vendor `Idempotency-Key`. |
| `claim_id`, `history_id` | Which claim, and which audit row caused it. |
| `seq` | Per (claim, channel) sequence. A later notification waits while an earlier one is `PENDING` or `IN_FLIGHT`, so customers get "Under Assessment" before "Approved". `FAILED` and `UNDELIVERABLE` do not block. |
| `channel` | `EMAIL`, `SMS`, `NONE` (no usable contact) |
| `recipient`, `template_key`, `payload_json` | What to send. Recipient is stored in full (the vendor needs it) and masked everywhere it is shown or logged. |
| `status` | `PENDING` -> `IN_FLIGHT` -> `SENT`, or -> `PENDING` again with a later `next_attempt_at`, or -> `FAILED`. `UNDELIVERABLE` is final. `DELIVERED` and `BOUNCED` are reserved for a delivery-receipt webhook (stretch goal, not built). |
| `attempts`, `next_attempt_at`, `locked_until`, `budget_started_at` | Retry state, the lease, and the start of the 12 h retry budget (creation, or the last manual retry). `IN_FLIGHT` rows hold `locked_until = now + 30 s`; an expired lease is returned to `PENDING`, so a dispatcher that dies mid-send does not lose the message (the stable idempotency key makes the resend safe). |
| `vendor_message_id`, `last_error`, `delivered_at`, `created_at`, `updated_at` | |

Index `(status, next_attempt_at)` serves the dispatcher's "what is due" query.

### `alert`
`id`, `claim_id`, `notification_id` (nullable), `type` (`NO_CONTACT`, `DELIVERY_FAILED`), `state` (`OPEN`, `ACKNOWLEDGED`, `RESOLVED`), `message` (claim number and masked recipient only), `created_at`, `acknowledged_by`. A `DELIVERY_FAILED` alert is resolved automatically when its notification is later sent (for example after a manual retry).

### `status_def` and `status_transition` (rules as data)
`status_def`: `code` PK, `display_name`, `customer_message`, `next_steps`, `terminal`.
`status_transition`: unique (`from_status`, `to_status`), `requires_note`, `notify_customer`, `template_key`.
Both are seeded from `backend/src/main/resources/lifecycle.yml` on **every** start and the file wins, so the YAML is the single source of truth and the database cannot drift from it. At startup the application refuses to run if any existing claim sits in a status the rules do not define.

## Seed data (Appendix B)
| claim | customer | status | contact |
|---|---|---|---|
| CLM-1001 | Priya N. | Lodged | email and SMS, both opted in |
| CLM-1002 | Marcus T. | Under Assessment | |
| CLM-1003 | Elena R. | Awaiting Documents | no usable contact |

## Production
* PostgreSQL with Flyway migrations instead of `ddl-auto`; the types used here (`timestamp`, `varchar`, `bigint`) carry over.
* `SELECT ... FOR UPDATE SKIP LOCKED` for dispatcher claims, so several backend instances can drain the outbox without double-sending. The lease column stays as the crash safety net.
* A broker (Kafka, SQS) fed by a relay of the outbox table, or CDC, once volume or fan-out needs it; the outbox table stays the source of truth. See ADR 0001.
* Retention for `claim_status_history` and sent `notification` rows; PII in `notification.recipient` encrypted at rest.
