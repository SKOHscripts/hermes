# Machine-learning forecasts for large ticket bases

Status: accepted on 2026-12-04. Issue: #30.

Target: an advanced version, after cutover (Phase 8 of the [plan](../plan/README.md)), next to the
[Kairos integration](0007-kairos-integration.md). Framed now so that storage and the forecasting design keep it
possible.

## Goal

Forecast with machine learning when the ticket base is large enough for statistics by segment to leave information
unused. Today, forecasts ([inventory](../inventory/forecast.md)) rely on weekly throughput resampled at random, effort
weights from median phase durations, and a Monte Carlo on top. None of them looks at what makes one item different
from another: theme, type, priority, importance, size of the description, dependencies, age in phase, assignee load.

## Principles

1. **Optional and additive.** The current methods stay the reference and the fallback. Machine learning is off by
   default and never changes a parity output unless it is switched on.
2. **Used only when it beats the baseline on the user's own history.** A time-ordered backtest decides, and its result
   is shown. Kairos uses the same rule for its duration model ("model gate").
3. **Explainable.** Every prediction states where it comes from: comparable closed items, main factors, number of
   examples. No unexplained date.
4. **Always a range, never a single date.** Intervals are calibrated on past items, and their real coverage is
   measured and shown, for example "41 of the last 50 items fell inside the P10–P90 range".
5. **No information from the future.** Training and backtests only use what was known at the prediction date. Tests
   check it.
6. **Reproducible and local.** A fixed seed gives the same output. Training and prediction run on the user's machine,
   and no ticket data leaves it.
7. **Open items count.** An item still open after 40 days says that its duration is more than 40 days. Ignoring open
   items biases every duration downwards, so the models treat them as *censored* observations (survival analysis).

## Proposal

| # | Prediction | Use in HERMES | Proposed method |
|---|---|---|---|
| ML1 | **Remaining time of an open item**, from its current state and age in state | Per-item end range; replaces the median-based effort weights in milestone forecasts | Survival model by state, conditioned on item features. Start with a similarity model (comparable closed items, with a prior, as in Kairos); move to quantile gradient boosting or a survival forest on large bases. |
| ML2 | **Milestone end date** | P50/P85 per milestone, with dependencies respected | Monte Carlo that draws each item's duration from ML1 and replays the dependency order and the team's capacity: the "by effort" model, next to today's "by throughput" model. |
| ML3 | **Risk of slipping** past the milestone or due date | Flag at-risk items early in "To do", the weekly report and go/no-go | Probability taken from ML2's draws, plus a criticality index: the share of draws where the item finishes late. |
| ML4 | **Stuck items** | Replaces the fixed thresholds of "stuck in-progress items" (FCS-08) | Probability of finishing within N days given the item's age in its state, from the ML1 survival curve. |
| ML5 | **Scope growth** | Milestone forecasts account for the work that usually arrives during the milestone | Model of additions per week while a milestone is open, from milestone entry dates (FCS-10). |
| ML6 | **Effort estimate** of an item without weight or points | Shown as a suggestion with its range; **never written** to the tracker, since weight belongs to the team (GRD-08) | Similarity on title, description, labels and theme, like the Kairos estimator. |

_ML3 changed on 2026-12-30 (#220): the chance of a release is the corrected one, and the criticality index is withdrawn. On
50 public projects, the work item it named was among the last ones closed no more often than the oldest open one
([`machine-learning.md`](../spec/machine-learning.md) R22, R70)._

_ML4 changed on 2026-12-30 (#221): it is the age in the state beside the past stays in that state, a count
([`forecast.md`](../spec/forecast.md) R23), and the probability of finishing within N days is withdrawn: on 28 public
projects, the curve read at 7 days said 49 % where 63 % left._

_ML6 is withdrawn on 2026-12-30 (#221): of 7 public projects that give weights, 3 could be read, none with the 50 cases that
would tell whether an estimate is right ([`machine-learning.md`](../spec/machine-learning.md) R25)._

Later candidates, not forecasts strictly speaking: theme or label suggestions on the categorisation page, and smarter
suggested themes in WALL-E reminders (BOT-04).

## Decision

- **Order**: ML1, ML2 and ML3 together, then ML4 and ML6, then ML5.
- **Where results appear**: **next to the current figures**, baseline and machine learning side by side, never in
  their place.
- **Time spent in Kairos** is not training data by default: it stays **private**, and sharing it is a setting the
  person turns on.
- **Minimum history** before machine learning is offered: measured on the reference base by backtest; 300 closed
  items with their transitions is the starting assumption.
- **Shared code with Kairos** (estimators, calibration, Monte Carlo, design tokens): analysed and decided before
  implementation ([0007](0007-kairos-integration.md), point 5). What is shared goes to the [wip] common repository
  ([0009](0009-wip-suite.md)).

## Link with Kairos

- **HERMES → Kairos**: packs can carry the ML6 estimate and its range, so Kairos plans the person's day with it.
- **Kairos → HERMES**: if the profile allows it, real time spent in Kairos becomes training data for ML6. With a
  tracker, only workflow durations are visible, not the real effort.

## Large ticket bases

- Performance budgets to set in the spec, for example training on 100,000 closed items in under a minute and
  prediction for 10,000 open items in under a second. Retraining runs in the background after a refresh, never while a
  page is open.
- Incremental update after each refresh, with the model and its backtest result cached.
- Library choice: pure Kotlin for the similarity model, which can then also run in `commonMain`. For gradient boosting
  or survival forests on the JVM, candidates include Tribuo (Apache 2.0) and Smile (licence to check against AGPL).
  The choice is made in the spec.

## Constraints for earlier phases

- [x] **Storage** (Phases 4 and 5): keep the **full transition history** of each item (state, milestone, labels,
  blocked periods, with dates), not only the latest columns of the cache. Backfill (PRV-06) fills it.
  Done: the learning base records these events ([`machine-learning.md`](../spec/machine-learning.md) R5, R6, #218),
  unless the profile turns the record off. The history of a tracker gives past blocked periods only when the profile
  has a blocked label.
- [ ] **Forecasting**: put the estimator behind an interface (baseline, then machine learning) and the Monte Carlo
  behind an engine that accepts per-item duration draws, as Kairos does.
  Not done: held by #220.
- [x] **Conformance**: freeze the baseline outputs in the parity fixtures (#25), so that machine learning can never
  change them by accident.
  Done: the fixtures of `conformance/fixtures/forecast/` are replayed by the tests.

## Done when

- [x] Shared-code analysis with Kairos done:
  [decision 0007 of SKOHscripts/wip](https://github.com/SKOHscripts/wip/blob/main/docs/decisions/0007-shared-forecasting-code.md).
- [x] ~~Spec written in `docs/spec/forecast-ml.md`, with backtest and calibration criteria and performance budgets.~~
  Replaced: written as [`machine-learning.md`](../spec/machine-learning.md), approved on 2026-12-24.
- [ ] Earlier-phase constraints reported into the relevant specs. Not done: the constraint on
  forecasting is still listed as to report (`machine-learning.md`, § Impacts on existing specs); #220 holds it.
