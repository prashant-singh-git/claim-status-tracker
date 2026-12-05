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
**Overrode:** The AI defaulted to a polling tracker and a hardcoded notify-table from the brief. I decided every status change notifies (deviating from Appendix A), the tracker is a separate app and updates by push, and Docker is used for build and test.
**AI mistake caught:** It had silently filled in several requirements (tracking code, polling interval, CLM-1003 handling) as if they were decided. I called these out and they are now labelled as assumptions in the design doc.
