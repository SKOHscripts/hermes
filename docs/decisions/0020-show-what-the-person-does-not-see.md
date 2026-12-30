# HERMES shows what the steering person does not see

Status: accepted on 2026-12-26. Issue: #256.

Builds on [0008](0008-ml-forecasting.md) and [0012](0012-machine-learning-across-steering.md) (learned figures behind a
gate), [0018](0018-corrected-dates-and-origin-of-figures.md) (corrected dates, the origin of every figure) and
[0019](0019-one-product-several-trackers.md) (one product over several trackers). Spec:
[`insights.md`](../spec/insights.md).

## Context

The owner said on 2026-12-26 what HERMES is for: it must give suggestions that make the steering done with it finer, and
"see" what the steering person does not see, with the figures that prove it. Machine learning and Monte Carlo are used
wherever they help, on one tracker or on several. This goal is settled; this decision says how it is reached.

Today HERMES answers the questions that a person asks: the state of a release, the order of the work, what is blocked.
The signs that nobody asked about are scattered: inconsistencies in "To do", bottlenecks in "Team flow", stuck items,
and, planned, the list of what is unusual (ML10). None says how much it weighs, what to do, or how often such a sign
was right.

A tool that warns of everything is soon ignored. The question is not what HERMES could say, but what deserves to be
said.

## What was measured

Six signs were replayed on 16 public trackers of three products, each date judged with what was known that day. The
**control** is the same statement made where the sign is absent: a sign is worth its line only when it beats it.
Intervals are at 95 %, by trackers drawn again.

| Sign | What happened next | With the sign | Control |
|---|---|---|---|
| **The backlog grows**: over 12 weeks, more is opened than closed, beyond chance (12 trackers) | it still grows over the next 12 weeks | 89 of 100 [73; 95] | 67 [57; 77] |
| **Old items are not done**: open items of an age that was rarely finished here (8 trackers) | not closed 180 days later | 94 of 100 [91; 97] | 72 [56; 80] |
| **A subject rises**: twice its usual number of new items in 4 weeks, beyond chance (16 trackers) | above its usual number in the next 4 weeks | 71 of 100 [67; 74] | 35 [31; 38] |
| **A subject takes longer** than the others, beyond chance (10 trackers) | still slower the next year | 92 of 100 [85; 97] | 68 |
| **A work comes back**: 3 items or more of close texts within a year (12 trackers) | another one within 90 days | 58 of 100 [47; 68] | 0.3 |
| **The same work is done in one tracker, open in the other** (149 pairs of two products) | still open 90 days later | 34 of 100; 25 after a year | |

- The sizes matter as much as the chances: a rising subject brings 2.2 times its usual number of items; 28 % of the
  items of a slow subject are done within 90 days, against 64 % of the others; items open for more than two years are
  45 % of the open work, and 4 % of them are closed within 180 days.
- *Old items* are 81 % of the open work of the median tracker. Said item by item, this sign would flood the person. Said
  once, for the whole group, it is one line.
- *Limits*: the labels are those of today, so a label put on because an item dragged on makes its subject look slower;
  trackers whose oldest items were not read are left out of the first two lines; the last line comes from two products.

In the suite itself, read on the same day, four signs were found by hand, none of them shown by a page of GitHub:

- one issue marked "deferred" holds four planned issues of HERMES, by a chain of three links;
- the cutover of HERMES holds three issues in the three repositories;
- the same correction, done in HERMES, is still to do in wip and in Kairos;
- the order of two issues contradicts the decision that had just been accepted.

The first two and the last need no model at all: only to read the links across the trackers and to compare them with the
plan.

## Decision

1. **HERMES has insights.** An insight is something true and measurable about the work, that no one asked for, and that
   the person can act on. It has five parts, always: the fact with its figure, what it changes, what HERMES suggests,
   how often this kind was right, and where it comes from.
2. **Few, and by weight.** A page "What HERMES sees" shows the 5 heaviest, and a page of the application at most 2 of
   its own. With nothing to say, HERMES says so.
3. **The weight is the effect on the steering**, computed by the trials of Monte Carlo: the same draws, with and without
   what is suggested. It is given in days on a date and in chance of keeping it, and without a date, in work items.
4. **A sign that predicts must beat its control**, by replay, on the history of the installation, or on the public
   measures until there are 20 cases here, and the page says which. A sign that only reads the links and the plan is a
   fact, and needs no gate.
5. **The simplest method that passes is used.** The five signs above that predict are counts and proportions, without
   learning. Models come where they were measured better: dates, labels, close texts.
6. **One tracker or several.** Each sign is computed by tracker and over the product. Those that only exist between
   trackers appear with the second one.
7. **HERMES suggests, the person decides.** A button opens the form filled in; nothing is written without a person, and
   the answer is kept. A kind that the person never follows folds itself, and says so.
8. **What came of it is shown**: the forecast on the day of the choice, and what happened after, without claiming the
   credit.
9. **Never about a person.** No insight names someone as a cause, compares people, or suggests an assignee (0013).
10. **This list grows.** Whoever works on HERMES, person or model, proposes a new kind with its condition, its control
    and its replay. The rules of the suite ask it of the three repositories (SKOHscripts/wip, `.claude/suite.md`).
11. **Two lots.** The facts read in the links and the plan come in Phase 7, right after the foundations of the product
    (lot 1 of 0019). The signs that predict, their gate and their effects come in Phase 8, with the corrected dates.

## Rejected

- **A sentence written by a language model.** It would be fluent, and nobody could check it. The sentences are fixed,
  with figures in them.
- **An alert by sign, on every page**: the person learns to look away. The bounds of point 2 are part of the feature.
- **A score of the health of the project**: one number hides what to do.
- **Learning which insights please from the clicks, with a model**: a dozen answers a month is far too little. A count
  is enough (point 7).
- **Keeping the list of what is unusual (ML10) beside this one**: two lists of signs for the same person. Its reasons
  become kinds of insights.

## Consequences

- `machine-learning.md` R28 and the inconsistencies of `work-queues.md` R10 feed the insights, when they are built. _R28 was measured on
  2026-12-30: one of its signs is an insight, the pace that drops, and the list is withdrawn (#221)._
- The home page discussed in #246 has its content: the heaviest insights of the morning.
- The learning record (#218) already keeps what the replays need: nothing more has to be recorded from today.

## Deferred

- **The step where the work waits**, and what halving its wait would bring: the public trackers do not give the history
  of the states. It is measured on the base of the installation, and stays hidden until it passes.
- **What a missing piece of data costs** (items without a release, without a type): the replay with and without it is to
  be measured.
- **The insights of Kairos**, for the day of one person: they are its own matter, in its own repository.
