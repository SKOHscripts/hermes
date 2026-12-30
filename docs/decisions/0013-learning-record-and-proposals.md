# The learning base recorded from now on and backed up, and proposals from the texts

Status: accepted on 2026-12-24. Issue: #215.

## Context

Decision [0012](0012-machine-learning-across-steering.md) pools the history of every project of an installation in
one learning base and opens machine learning to every steering figure. The owner kept its specification,
[`machine-learning.md`](../spec/machine-learning.md), open to refine it, and listed the same day what to study:

- the model reads the descriptions and the comments of the work items, and proposes links between work items, the
  blockers that go with them, milestones, priorities and labels;
- on milestones, a finer chance of completion of each work item, with the relative error, the drift, and a Monte
  Carlo for fine statistics; projections studied more finely;
- a proposed end of a milestone and of a work item (its move to a near-final state, its closing);
- the detection of anomalies;
- a model that trains as it goes, to refine its reasoning;
- a base that is saved, so that no information is lost;
- proposals on the order in which to work, from what was learned and from the topics to prioritise.

Four questions were put to the owner, each with its options; the answers are points 3, 4, 5 and 6 below.

## Decision

1. **The comments are part of the learning base.** HERMES keeps the comments people wrote, read through the
   connectors as they already read them, and the mentions the texts make of other work items and of requests.
2. **HERMES proposes, a person applies.** From the texts and the history it proposes links, blockers, a release, a
   priority level and the labels of the criteria. Each proposal is applied by a person with the page's own action,
   through the guards and the dry run, or refused; the models learn from both answers, at each training. HERMES
   applies nothing by itself, as the spec already said of its suggestions.
3. **A proposed end is a forecast date and an action to carry out, not a due date to write.** HERMES gives the date
   a work item enters a near-final state, the date it is closed and the date a release ends, each as a range, next
   to the due date; and it proposes the action when the time has come: move a work item that looks finished to a
   near-final state, close it, close a milestone whose work items are all done. Rejected by the owner: proposing a
   due date for HERMES to write on a work item or a milestone.
4. **Two drifts are followed.** The drift of a forecast: how the forecast end of a release moves week after week.
   The drift of a model: its error growing with time, which marks the figure and makes the next training try a
   model that weighs recent history more.
5. **The base is recorded from now on, and backed up three ways.** HERMES records the base with learning off, from
   the first version that can, so that the history is there the day learning is turned on. It keeps automatic local
   copies, and the administrator saves the base to a file on request and restores it.
6. **The order of work is suggested from two sources of topics**: those the person chose come first, then those
   HERMES detects, marked as detected. The suggested order stands next to the current one and never replaces it.
   _The suggested order is withdrawn on 2026-12-30 (#220): it rested on which work item a release waits for, which no
   trial told better than the age of the work items ([`machine-learning.md`](../spec/machine-learning.md) R56, R70)._
7. **Finer statistics on the forecasts**: the chance that each work item of a release is done by its due date, the
   relative error of every learned duration and date, the trials of the Monte Carlo shown as a distribution, and
   what-if scenarios on the same draws. _The chance of each work item is not shown since 2026-12-30 (#220): it missed the
   rule written before its measure ([`machine-learning.md`](../spec/machine-learning.md) R22)._

How each point is done is in the spec, where the choices that are not the owner's own are dated and flagged, to be
approved with it: the record on by default with a switch of its own, the base in its own file, one copy a day kept
7 days and 4 weeks, comments kept without their authors, the topics the person chose being the initiatives of
"To do", the stake that orders the suggested list, the rule that says a work item looks finished.

## Changes to earlier decisions

- [0012](0012-machine-learning-across-steering.md), point 1, rejected "exchanging the base between installations by
  file". That stays rejected. The file of point 5 is a backup of one installation's base: a restore **replaces** the
  base and never merges two, so nothing is pooled between installations. The same person may restore it on a new
  machine.
- [0008](0008-ml-forecasting.md), principle 1, says machine learning is off by default and changes no parity
  output. That holds: the record trains nothing, shows nothing and changes no output. What changes is that the base
  is recorded before learning is turned on, which answers the fourth open question of the spec and meets the
  storage constraint 0008 set for the earlier phases (the full history of each work item, not its latest columns).
- 0012 and the first draft of the spec kept the base in the local database of the cache. It gets a file of its own,
  so that the cache can be rebuilt and the base copied without touching each other.

## Consequences

- The spec gains the uses ML13 to ML17 and the requirements R38 to R56; the requirements R1 to R37 keep their
  numbers.
- The record and the backups are a first wave, before any learned figure, with its own issue (#218). It needs the
  approval of its part of the spec, like any code.
- One write is new: adding a blocker from a proposal, which plans the link that the mirror of the dependencies
  already plans. Closing a work item from HERMES is an open question of the spec; until it is answered the proposal
  links to the tracker.
- The connectors read more comments, within their bounds; the spec gives the cost in requests.

## Deferred

- Writing a due date from a forecast (point 3).
- A text that HERMES would write itself: a summary, an answer, a reasoning in sentences. The text model of decision
  0012 compares texts and writes none; a generative or external model stays rejected by 0012, point 3.
- Merging the bases of several installations: only by reopening point 1 of decision 0012.
