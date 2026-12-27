# HERMES and Kairos working together, each usable alone

Status: accepted on 2026-12-04. Issue: #29.

Target: an advanced version, after cutover (Phase 8 of the [plan](../plan/README.md)). Framed now so that earlier
decisions keep it possible.

## Goal

HERMES and [Kairos](https://github.com/SKOHscripts/Kairos) work together: from HERMES, a team member's steering work
can be used in Kairos directly. Each tool must keep working on its own.

- HERMES steers the product: backlog, dependencies, work queues, forecasts.
- Kairos plans the person's day (WSJF score, calendar gaps, time tracking, learned durations), and its Team space
  manages a team (backlog, load, Monte Carlo, exchanges).

## Non-negotiable principles

1. **Independence both ways.** HERMES runs without Kairos and Kairos runs without HERMES, with no loss of their own
   features. The integration is an optional connector on each side, off by default.
2. **A versioned contract, not shared internals.** The tools exchange documented, versioned formats. Neither reads the
   other's database. This is the lesson of the former read-only access to the HERMES database, which is gone.
   Shared library code lives in the [wip] common repository ([0009](0009-wip-suite.md)), which does not change this
   principle.
3. **Each tool stays the owner of its data.** The trackers, through HERMES, own the state of a work item. Kairos owns
   the person's day: schedule, sessions, notes, time spent. Nothing crosses without a preview and a confirmation, like
   the Kairos exchanges.
4. **Kairos privacy is kept.** Kairos has no account and no server, and only uses the network for opt-in features.
   The integration must not change that.

## What Kairos already offers

- **File exchanges**: a *pack* (manager → member) carries tasks with title, description, priority, points, category,
  due date, estimate, progress and dependencies; a *report* (member → manager) returns state, progress, start date,
  time spent and new subtasks. Receiving a pack again replaces the manager's fields and keeps the member's.
- **File-based sync between devices**, with no account or server.
- **Team space**: backlog, capacity and load, Monte Carlo forecasts, scenarios.
- Kotlin Multiplatform on Android, desktop and web, with SQLDelight and kotlinx.serialization.

## Integration paths, from loosest to tightest

| Path | What it gives | Coupling |
|---|---|---|
| A. HERMES produces Kairos packs | A member's queue (assigned items, in queue order, with priority, due date and dependencies) arrives in their Kairos, ready to schedule | Format only |
| B. HERMES reads Kairos reports | Done state, progress and real time spent come back as information: effort and throughput inputs, and signals such as "done in Kairos but still open in the tracker" | Format only |
| C. Shared contract module | The pack and report formats live in a small published KMP library that both tools depend on | One library |
| D. "Open in Kairos" from HERMES | A handoff that opens Kairos (desktop or web) on the pack, with no file to move by hand | Launch protocol |
| E. Kairos served inside HERMES | The Kairos web build served by the embedded HERMES server | Build and storage |

## Decision

1. **Kairos stays independent and receives work from HERMES.** HERMES produces the items, and the person works on
   them in their own Kairos. Kairos is not embedded in HERMES (path E rejected).
2. **Two kinds of users**: team members in their personal Kairos, and the steering person in the Kairos Team space.
   This may change during implementation.
3. **HERMES → Kairos comes first.** Order: path A, then B, then C once the formats stabilise. D may come later, from
   real use.
4. **HERMES stays the master of the ticket trackers' data.** In their to-do list, the person marks that an item
   progresses or is done. That progress can come back to HERMES (path B), where a mapping turns it into tracker
   updates. HERMES applies them itself, through its guards. Kairos never writes to a tracker.
5. **Forecasting code**: separate code with a shared method at first. What to share is analysed and decided when
   machine learning is implemented in HERMES ([0008](0008-ml-forecasting.md)). Candidates named by the owner: machine
   learning (estimators, calibration, Monte Carlo) and design. For design, the two UIs differ (server-rendered HTML in
   HERMES, [0002](0002-ui-architecture.md); Compose in Kairos), so the shareable part is the design tokens (colours,
   typography, spacing, icons), generated for both, rather than components.
6. **Pack format**: internal to Kairos today, it becomes a public, versioned contract that a producer other than
   Kairos can write. It is specified in Kairos when the step is handled.
7. **Mapping of Kairos progress** (progress percentage, done) to tracker states: configurable; the default is chosen in
   the spec.
8. **Time spent in Kairos**: configurable, **private by default**. Once shared, it can also feed the machine-learning
   effort estimate ([0008](0008-ml-forecasting.md)).

## Steps

1. **HERMES → personal Kairos.** One pack per assignee, from the work queues: the person's items in queue order, with
   priority, due date, estimate and dependencies. HERMES is the pack's origin. Receiving the pack again updates the
   HERMES-owned fields and keeps the person's own fields.
2. **HERMES → Kairos Team space.** The team backlog is loaded into the steering person's Team space. Kairos does not
   offer this today: it needs a Kairos spec.
3. **Kairos → HERMES.** HERMES reads the Kairos progress reports. A mapping (in progress, done → workflow state) is
   shown as a preview next to the tracker state, for example "done in Kairos, still in development in the tracker".
   The steering person confirms, then HERMES writes.

## Constraints for earlier phases

- [x] ~~Glossary ([0004](0004-domain-glossary.md)): map the work item to the Kairos task (priority scale, points or
  weight, due date, dependencies, assignee).~~ Replaced: the mapping waits for Phase 8 and the exchange contract
  ([0004](0004-domain-glossary.md), point 2); #200 holds it.
- [x] Stack ([0003](0003-technical-stack.md)): use the same Kotlin version and the same base libraries as Kairos, so
  that path C stays cheap. Checked again on 2026-12-27: the versions of Kotlin, coroutines, serialization, datetime
  and SQLDelight are equal.
- [ ] Work queues ([inventory](../inventory/work-queues.md)): per-assignee views of the queues are the natural content
  of a pack. Not done: the queues show the assignees, with no view per assignee; #200 holds the packs per assignee.

## Done when

- [ ] Contract specified on both sides, in each repository's spec format. Held by #200, SKOHscripts/wip#25 and
  SKOHscripts/Kairos#318.
- [ ] Each tool proven to work without the other: tests run with the connector off, and the other tool absent.
  Held by #200, SKOHscripts/wip#25 and SKOHscripts/Kairos#318.
