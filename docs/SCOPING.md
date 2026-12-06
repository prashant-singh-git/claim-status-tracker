# Scoping note

## What I will build

A vertical slice of the claims flow, running locally with automated tests:

- **Adjuster app**: find and add claims, move a claim through its lifecycle (only legal next statuses are offered), see its history, the notifications sent to the customer and any alerts.
- **Notifications through a vendor**: every status change queues a message to the customer (email and/or SMS) that is sent reliably, even though the vendor is slow, fails about one call in five and is rate limited.
- **Vendor stub with its own UI**: a separate app that behaves like the vendor in the brief, so the integration is tested over real HTTP.
- **Customer tracker**: a simple, separate page that shows the claim's status in plain language and updates live.
- **Documents**: API contract, data model, ADRs, README, and an AI journal.

The lifecycle (statuses, allowed moves, notes required) is configuration, not code.

## What I will deliberately not build

- Authentication and authorisation (out of scope in the brief; the adjuster ID is trusted as sent).
- The real vendor integration, bulk (CSV) import of claims, delivery-receipt webhooks, a circuit breaker, an admin screen for editing the rules, an in-app notification channel.
- Reopening a rejected claim, or any automatic timeout of a claim.
- The design review of Appendix C: the brief I received ends at Appendix B, so the review is written against the standard design for this flow, labelled as such, and must be re-checked against the real proposal.

## Business assumptions

- Any adjuster may change any claim's status; who they are comes from a header and is recorded in the audit trail.
- The note on Rejected and Awaiting Documents is shown to the customer, so it is mandatory and written for them.
- **Every** status change notifies the customer, including Under Assessment. This is a deliberate deviation from Appendix A: a customer who hears nothing while their claim is being assessed will phone.
- Awaiting Documents can only go back to Under Assessment. A claim whose customer never replies cannot be closed automatically: a known gap.
- A channel is used only if the customer opted in **and** the address is valid. A customer with no usable contact (CLM-1003) cannot be told, so an alert stays open on the claim until an adjuster acknowledges it and phones them.
- Without authentication, a customer reaches their claim through an unguessable 12-character tracking link; anyone holding the link can see that claim's status (first name only, no contact details).
- A failed notification is retried for up to 12 hours, always inside the vendor's 24-hour idempotency window, then an alert asks an adjuster to retry or contact the customer.
