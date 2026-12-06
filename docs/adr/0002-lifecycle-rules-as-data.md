# ADR 0002: The claim lifecycle is data, not code

Status: accepted (2026-12-05)

## Context
Appendix A defines statuses, which moves are allowed, which need a reason, and what each status means to a customer. The product owner asked for this to be **configurable**, not hardcoded: the rules will change (a new status, a new required note) far more often than the surrounding code.

## Decision
* Statuses (`status_def`) and transitions (`status_transition`: from, to, `requires_note`, `notify_customer`, `template_key`) are database tables.
* They are loaded from one file, `backend/src/main/resources/lifecycle.yml`, on **every start**, and the file wins. The repository therefore holds the single reviewable source of truth, a rules change is a normal pull request, and a database can never drift from it.
* One component (`LifecycleRules`) answers every rules question (is this status known, is this move allowed, does it need a note, what may come next). Controllers and screens never contain a status name.
* The UI offers only `allowedNext` returned by the API, so the screens need no copy of the rules. Audit rows store status **names**, so history survives a later rename.
* At startup the application refuses to run if a stored claim is in a status the rules do not define.
* Message content follows the same idea: one template file per status and channel (`templates/<key>.<channel>.txt`) with `{{placeholders}}`, plus a customer message and next-steps text in the status definition.

## Alternatives rejected
* **A Java `enum` with a transition `switch`.** Fastest to write and compile-checked, but every rules change is a code change, a build and a release, which is the opposite of configurable.
* **A workflow or BPMN engine** (Camunda, Temporal, a state-machine library). Far more power than a 7-status, 9-transition graph needs, and a large dependency to learn and operate. Revisit if approvals, timers or parallel steps appear.
* **Rules editable in a database through an admin screen.** Gives live editing, but no review, no history and no tests on a rules change. Listed as a next step once someone owns that responsibility.

## Consequences
* Rules are checked at runtime, so a typo in `lifecycle.yml` is a startup failure or a failing test, not a compile error. `LifecycleRulesTest` and `LifecycleSeederTest` pin the shipped graph.
* **Known gap:** Awaiting Documents exits only to Under Assessment (this is the confirmed rule). A claim whose customer never replies has no automatic way out; an adjuster must move it manually. Adding a timeout transition is a one-line rules change plus a scheduler.
* **Known gap:** the customer tracker's list of steps is presentation config in `tracker-ui`; a new happy-path status needs a matching edit there.
* Deliberate deviation from Appendix A: every transition notifies the customer, including Under Assessment (decision recorded in the design doc and, to be stated by its author, in the scoping note).
