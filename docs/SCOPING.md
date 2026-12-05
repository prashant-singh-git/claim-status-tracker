# Scoping note

> **SKELETON: the author must write the prose in their own words (about half a page) before submission.**
> Headings and topic prompts only, taken from the design doc. This note is a graded artefact, so it should be yours.

## What I will build

- _(your words: the slice you commit to: adjuster screen, claim lifecycle, notifications via the vendor stub, customer tracker, vendor stub UI)_

## What I will deliberately not build

- _(your words: authentication, real vendor, bulk import, reopening rejected claims, delivery webhooks, circuit breaker, admin screen for rules)_

## Business assumptions

- _(who may change a status: any adjuster, identity from `X-Adjuster-Id`)_
- _(the rejection reason / documents-needed note is sent to the customer, so it is mandatory and customer-facing)_
- _(every status change notifies the customer, including Under Assessment: a deliberate deviation from Appendix A)_
- _(Awaiting Documents can only go back to Under Assessment; an abandoned claim cannot be closed: known gap)_
- _(a customer with no valid contact details: what happens, who is responsible: CLM-1003)_
- _(how a customer reaches the tracker without auth: an unguessable tracking link)_
