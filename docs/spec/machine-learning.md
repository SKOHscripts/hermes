# Machine learning

_Role: the learning base that pools the history of every project an installation follows, the rules every learned
figure obeys, and the catalogue of the uses of machine learning in steering, ML1 to ML12: forecasts, reliable
progress, stuck items, effort, scope growth, anomalies, suggested categorisation, similar work items, suggested
links, load by person. Files covered: none yet; § Design names the planned ones. Tests: none yet; § Success criteria
names the planned ones._

Status: specified on 2026-12-24, not implemented; to approve by the owner before any code. Tickets: #215, #30.

Decisions: [0008](../decisions/0008-ml-forecasting.md) (the forecasts and the principles) and
[0012](../decisions/0012-machine-learning-across-steering.md) (the pooled base, the other uses, the text model).

## 1. Business need

### Problem and goal

HERMES holds large bases: work items, their processing history (workflow states, blocked periods, releases),
milestones and dates, for every project it follows. Today each figure is computed project by project, from the
latest columns of the cache: the weekly throughput, the median duration of each workflow state, a Monte Carlo on top
(`forecast.md`). Four things are lost:

- **what makes one work item different from another**: theme, type, priority, size, dependencies, age in its state;
- **the history of the other projects**: a young or small project has too little history of its own, and its figures
  rest on a handful of items;
- **how far a figure can be trusted**: a progress of "62 %" or an end date says nothing of its own reliability, so
  the steering person cannot tell a sound figure from a fragile one;
- **what the texts say**: categorising, spotting a duplicate or the work item a request speaks of is done by eye.

The goal: one learning base per installation, fed by every project, and a learned version of every steering figure
that can profit from it, each with its range and its **measured** reliability, shown next to the current figure and
only when it has proven better on the installation's own history. The first figures wanted are the progress of the
releases and their end dates, statistically sound.

### Users and roles

- **Whoever reads a delivery page** (the right "delivery") reads the learned figures that the page shows.
- **Whoever may write on a page** (the rights "work items", "links") applies a suggestion made on that page.
- **Whoever has the new right "load by person"** reads the load page (R33).
- **The administrator** (the right "settings and roles") turns learning on, chooses the projects, starts a training
  and forgets what was learned.
- **WALL-E**, the CI robot, takes no part: it gets no machine learning.

### Requirements

Each use keeps the number it has in decision 0008 (ML1 to ML6); the uses added by decision 0012 follow (ML7 to
ML12). "Learned" is said of a figure that comes from this spec, "current" of the figure HERMES gives without it.

#### Switch and limits

- **R1.** When the profile does not turn learning on, HERMES records nothing in the learning base, trains nothing,
  loads no text model, and every page, export and conformance output is what it is without this spec.
- **R2.** When learning is on, a learned figure is shown **next to** the current figure, marked "learned", and
  never in its place.
- **R3.** When learning is on, HERMES sends nothing more out of the machine: its only requests are the readings of
  its connectors (R7 included), and the text model is in the package, never downloaded.
- **R4.** When a learned figure suggests a change (a label, a link), HERMES changes nothing by itself: the change is
  made by a person, with the page's own action, through the guards, the role lock and the dry run (`guards.md`,
  `dry-run.md`). The weight of a work item is never written (GRD-08).

#### The learning base

- **R5.** When learning is on, HERMES keeps one learning base for the installation. For each work item of each
  project it follows, the base holds what identifies it (tracker, project, number), what is known of it (title,
  description, labels, weight, author, assignees, release, the days of its creation, closing and due date) and its
  **events**, each with its day: entered or left a workflow state, blocked or unblocked, entered or left a release,
  closed or reopened, label added or removed, weight changed, assignee changed.
- **R6.** When a refresh of a project ends, HERMES adds to the base the events that the refresh shows, dated the day
  of the refresh; when the history of the tracker is read (`storage.md` R24 and R25), the events it gives, with
  their real days, replace the events of the same kind that a refresh dated for the same work item.
- **R7.** When the profile lists learning sources, other projects of the delivery tracker, HERMES reads their work
  items and their history for the base only: read-only, at most once a day, in the background; they appear on no
  page and nothing is ever written to them. None by default, 50 at most; a source that cannot be read is skipped
  and named on the learning page (R35).
- **R8.** When an event enters the base, it stays: the base has no age limit. When a project is excluded in the
  settings, or removed, its work items leave the base at the next training. When the administrator confirms "Forget
  what was learned", HERMES deletes the base, the models and the recorded predictions, and nothing else.
- **R9.** When work items of several projects are compared, a workflow state counts by its rank among the workflow
  states of the profile, and a criterion (theme, type, priority) by its name in the profile (`categorisation.md`
  R1). A work item whose labels match no workflow state gives its creation and its closing only.
- **R10.** When a figure is learned for a work item, the examples of its own project come first; examples of the
  other projects are added, each weighing 0.5 of an example of its own, while its project has fewer than the
  minimum of examples (300 by default, at least 30). The figure says how many examples it rests on and how many
  come from other projects.

#### What every learned figure obeys

- **R11.** When a model is trained for a use and a project, HERMES replays it on the last resolved cases of the
  project (300 by default, at least 50), oldest first, each time with what was known before that case only, and
  compares it with the current method on the measure of the use (§ Measures). The learned figure is shown only when
  it is better by the margin (5 % by default, at least 0) and its ranges hold (R13). Otherwise the page shows the
  current figure alone, with "Learned figure not shown: it does not beat the current method on your history
  (<measure>: <learned> against <current>, over <n> cases)." or "Learned figure not shown: not enough history
  (<n> of <minimum> examples)."
- **R12.** When a learned figure is shown, it is a range and never a single value: P50 · P85 for a duration or a
  date, P10–P90 for a quantity or a share. With it come the number of examples (R10), the day of the model, the
  seed, and its measured reliability, "<x> of the last <y> fell inside the range".
- **R13.** When a model is trained, its ranges are adjusted on the replay of R11 so that the P10–P90 range holds
  80 % of the past cases. When, over the last 50 predictions that reality has settled, fewer than 70 % or more than
  90 % fell inside, the figure is marked "unreliable", with an icon and the two numbers.
- **R14.** When a learned figure concerns a work item, the page gives, on request, the comparable work items it
  rests on, 5 at most, each with its own outcome, and the 3 factors that weighed most.
- **R15.** When a case is replayed or an example built for a day, only the events of that day and before are read:
  no information from the future.
- **R16.** When the same base, the same settings and the same seed (1234 by default) are given again, on the same
  version, every learned figure is the same, to the bit.
- **R17.** When durations are learned, the open work items count: an item still in a state after 40 days says that
  its stay lasts more than 40 days (a censored observation).
- **R18.** When a refresh ends, a training starts in the background, one at a time; a page never waits for it. A
  figure whose model is older than the base says "from <day>"; a first training shows "Learning… (<n> of <m>)"; a
  training is stopped when the application closes and starts again at the next refresh.
- **R19.** When a learned figure is shown for the first time on a day, HERMES records the prediction (use, work
  item or release, range, day) so that R13 measures real predictions and not replays alone.

#### Forecasts and progress (first wave)

- **R20.** (ML1) When an open work item has a workflow state, HERMES gives the working days that remain until it
  leaves that state and until it is done, as a range, from the stays of comparable work items and from its age in
  the state: a stay already longer than usual lengthens what remains.
- **R21.** (ML2) When a release has open work items, HERMES gives its end date as a range: each trial draws the
  remaining time of every open item (R20), starts an item when its blockers are done (`dependencies.md`) and a
  place is free, the places being the median number of items in progress at once over the last 12 weeks (at least
  1), and ends the release with its last item; 10,000 trials by default. This is the model "by effort", next to the
  model "by throughput" of `forecast.md` R12.
- **R22.** (ML3) When a release or a work item has a due date, HERMES gives the chance that it is late: the share of
  the trials of R21 that end after it. For a work item it also gives the share of the trials in which the item is
  the last of its release to end.
- **R23.** (ML7) When a release or a theme has work items, HERMES gives its **progress by effort** as a range: the
  effort done over the effort done and remaining, the effort of an item being its weight, else its learned effort
  (R25), and what remains of an open item its share of R20. It stands next to the current progress, closed items
  over all. On the burn-up, the range draws a cone up to the end date of R21.
- **R24.** (ML7) When releases were delivered while learning was on, the page "Milestones" gives the record of the
  forecasts: over the last 12 delivered releases, the median gap, in working days, between the end forecast at the
  middle of the release and its real end, for the learned figure and for the current one.

#### Flow (second and third waves)

- **R25.** (ML6) When a work item has no weight, HERMES suggests its effort as a range, from the weights of
  comparable work items. It is shown as a suggestion and never written (R4).
- **R26.** (ML4) When an open work item is in a workflow state, HERMES gives the chance that it leaves the state
  within 7 days (by default, at least 1), given its age in it; an age beyond the 90th percentile of the comparable
  stays is "unusually long". Both stand next to the levels of `forecast.md` R23.
- **R27.** (ML5) When a release is open, HERMES gives the work items that usually arrive in a release of its kind
  before its end, as a range, learned from the days items entered past releases; the end date of R21 is also given
  "with the usual additions".
- **R28.** (ML10) When learning is on, the weekly report and "To do" list what is **unusual**, each line with its
  reason and its figures: a stay unusually long (R26); a week whose number of closed items is outside the P5–P95 of
  the resampled history; additions to a release in a week above the P95 of R27; a weight outside the P5–P95 of
  R25; a due date before the P10 of the end of R20 or R21; a work item closed without the workflow states that
  95 % of the comparable items go through; a criterion missing that R29 suggests. "Not unusual" removes a line for
  that work item and that reason, and is remembered.

#### Texts (fourth wave)

- **R29.** (ML8) When a work item misses a criterion on the categorisation page, HERMES suggests a value when 60 %
  or more of at least 5 comparable categorised work items bear it, with the examples and "right <x> times out of
  <y> on your history". "Apply" plans the label as the page does (`categorisation.md` R8 and R11); several
  suggestions can be ticked and applied at once, each one ticked by the person.
- **R30.** (ML9) When a work item is shown, HERMES lists the work items most similar to it, open or closed, 5 at
  most, with a resemblance of 0.6 or more (from 0 to 1); one of 0.9 or more with an item that is open, or closed for
  less than 90 days, is a "probable duplicate". HERMES closes, merges and links nothing.
- **R31.** (ML11) When a request has no link on the links page, HERMES suggests the work items most similar to it, 3
  at most, with a resemblance of 0.6 or more. "Link" records the link as the page does (`links.md` R4).
- **R32.** When texts are compared, HERMES uses the text model shipped with it, which reads at least French and
  English, where it beats the resemblance by words on the replay of R11, and the resemblance by words elsewhere,
  and when the model cannot be loaded; the learning page says which. A text is read by the model once, in the
  background, and again when it changes.

#### Load by person (fifth wave)

- **R33.** (ML12) When the load by person is on and the reader has the right "load by person", `GET /load` answers
  the page "Load · HERMES": for each assignee of open work items, in alphabetical order, the number of these items
  and the learned work that remains in the next 4 weeks (by default, 1 to 12), in working days, as a range (R20),
  next to the working days the person has in that time (full time by default; a share from 0.1 to 1 by person in
  the settings). A P50 above the days available is outlined with an icon and "above capacity". Work without
  assignee has its own line.
- **R34.** The load by person is off by default, even when learning is on. It appears on no other page, in no
  export and on no shared page. HERMES ranks no one and gives no speed, throughput or delay by person, and the
  identity of an assignee, an author or a participant is never a factor of a learned figure: only the number of
  open work items of the assignee is.

#### Settings and the learning page

- **R35.** When `GET /learning` is requested with learning on, HERMES answers the page "Learning · HERMES": the
  state of the base (projects and sources, work items, events, oldest day), the state of the text model, and for
  each use its state ("shown", "not shown" with the sentence of R11, "unreliable", "waiting for history"), its
  measures, its reliability (R13) and the day and duration of its last training. The administrator has "Train now"
  and "Forget what was learned", the latter after a confirmation that names what is deleted. With learning off the
  page says so and how to turn it on.
- **R36.** When the profile has a `learning` object, HERMES reads its keys (§ Settings), each with its default and
  its bounds; a value out of bounds is refused when the profile is checked (`settings.md` R3), with the key named.
- **R37.** When a use is added to HERMES, it enters through the base (R5) and obeys R1 to R4 and R11 to R19, by an
  addition to this spec: no learned figure exists outside them.

### Business rules and data

#### Words

- **Example**: what was known of a work item on a day, with what happened next. A closed work item gives an example
  for each stay in a workflow state; an open one gives a censored example (R17).
- **Comparable work items**: the 30 examples (at least 5) that resemble a work item most. The resemblance, from 0 to
  1, weighs the same type, the same theme, the same priority, the same project, the same rank of workflow state,
  close weights, and the resemblance of the texts (R32). The weights of these factors are fixed, in § Design.
- **Resolved case**: an example whose outcome is known: a stay that ended, a release that was delivered, a
  categorised work item, a recorded link.
- **Working days**: those of `forecast.md` R9 and R15, with the holidays of the profile.

#### Measures

The replay of R11 compares the learned method with the current one on one measure by use.

| Use | Current method | Measure, lower is better unless said |
|---|---|---|
| ML1, remaining time (R20) | the costs of the states (`forecast.md` R29) | mean gap between the P50 and the real stay, in working days |
| ML2, release end (R21) | the forecast by throughput (`forecast.md` R12) | median gap between the P50 at the middle of the release and its real end |
| ML3, chance of being late (R22) | the chance of `forecast.md` R34 | mean squared gap between the chance and what happened (0 or 1) |
| ML4, leaving a state (R26) | the levels of `forecast.md` R23, read as a chance of 0, 0.5 or 1 | the same, for "left within 7 days" |
| ML5, additions (R27) | the growth of `forecast.md` R30 | gap between the P50 and the real additions, by release |
| ML6, effort (R25) | the median weight of the project | gap between the P50 and the real weight |
| ML8, categorisation (R29) | the most frequent value of the criterion | share of right suggestions, higher is better; 0.8 at least, on 20 % of the cases or more |
| ML9, ML11, resemblance (R30 to R32) | the resemblance by words | share of the recorded links found in the first 3 suggestions, and of the 5 nearest items that share the theme; higher is better |

ML7 (progress), ML10 (unusual) and ML12 (load) have no measure of their own: each is shown when the uses it rests
on are (ML1 and ML6; the use of each reason; ML1).

#### Settings

The keys of the `learning` object of the profile.

| Key | Meaning | Default | Bounds |
|---|---|---|---|
| `enabled` | learning is on (R1) | `false` | |
| `excluded` | projects kept out of the base (R8) | none | |
| `sources` | learning sources (R7) | none | 50 at most |
| `minimumExamples` | examples below which other projects help (R10) and a use waits | 300 | 30 or more |
| `replay` | resolved cases replayed (R11) | 300 | 50 or more |
| `margin` | how much better the learned method must be (R11) | 0.05 | 0 to 0.5 |
| `seed` | seed of every draw (R16) | 1234 | |
| `trials` | trials of R21 | 10,000 | 1,000 to 100,000 |
| `stuckDays` | days of R26 | 7 | 1 or more |
| `textModel` | use the text model (R32) | `true` | |
| `load` | the load by person is on (R34) | `false` | |
| `loadWeeks` | weeks of R33 | 4 | 1 to 12 |
| `loadShares` | share of full time by person (R33) | 1 for everyone | 0.1 to 1 |

### Errors and edge cases

- **Learning off**: nothing of this spec shows, except the learning page, which says how to turn it on (R35).
- **An empty base, or too little history**: every use is "waiting for history"; the pages show the current figures.
- **A project without workflow states in its profile**: ML1 and ML4 give the time from creation to closing only; the
  uses that need states say "needs workflow states".
- **A tracker without history**: the events are those of the refreshes, dated the day of each refresh; the learning
  page says "days read at refresh, not from the tracker".
- **A training that fails or is stopped**: the previous models stay, with their day; the learning page gives the
  error; the next refresh starts another.
- **A work item that changes project, or a project renamed**: its events follow the identity the tracker gives it;
  an item that can no longer be read keeps its events.
- **Reopened work items**: a reopening ends the "done"; the earlier closing stays an event, and the item counts as
  open again.
- **Duplicates in the base** (a learning source that is also a followed project): the project is read once.
- **The text model missing or unreadable**: the resemblance by words is used, and the learning page says so (R32).
- **A person without the right "load by person"** asking `/load`: the refusal of `roles-permissions.md` R10.
- **A due date in the past, a release without open item**: no end date, no chance; the progress is 100 %.
- **Every trial beyond the horizon** (520 weeks, as `forecast.md` R6): "beyond the horizon", with the number of
  trials that hit the bound.

### Non-functional requirements

- **Performance**, on the JVM with 4 cores and 8 GB of memory: a training on 100,000 closed work items in less than
  60 s; the learned figures of 10,000 open work items in less than 1 s once the model is trained; 10,000 trials of
  R21 on 500 work items in less than 2 s; the text model reads 20 work items or more a second, in the background,
  on half of the cores at most. No page waits for any of them (R18).
- **Size**: the text model adds 150 MB at most to the installer; the base takes less than 1 GB for 100,000 work
  items.
- **Privacy**: the base, the models and the predictions stay in the local database, readable by the application
  alone, as the cache is. Nothing is sent (R3). The load by person obeys R34.
- **Accessibility**: a range, a chance and "unreliable" are written in text, never said by colour alone; a chart
  has its description in text (`application-theme.md`).
- **Observability**: the learning page (R35) is the record of what was learned, when, and how well.

### Success criteria

The tests below are planned: none exists while the status says "not implemented".

- R1: with learning off, the base stays empty and the conformance outputs are identical
  (`LearningSwitchTest.kt::recordsAndChangesNothingWhenOff`).
- R2: a learned figure stands next to the current one
  (`LearningPagesTest.kt::showsTheLearnedFigureNextToTheCurrentOne`).
- R3: a training and a page make no request (`LearningSwitchTest.kt::makesNoRequest`).
- R4: a suggestion writes nothing until applied, and is held by the dry run
  (`SuggestionsTest.kt::appliesNothingByItself`, `SuggestionsTest.kt::isHeldByTheDryRun`).
- R5, R6: the events of a refresh, then those of the tracker's history replacing them
  (`LearningBaseTest.kt::recordsTheEventsOfARefresh`, `LearningBaseTest.kt::theTrackerHistoryReplacesRefreshDays`).
- R7: a source is read and never written, an unreadable one skipped
  (`LearningBaseTest.kt::readsASourceWithoutWriting`).
- R8: no age limit, an excluded project leaves, forgetting deletes the three
  (`LearningBaseTest.kt::forgetsWhatWasLearned`).
- R9, R10: states compared by rank, other projects weighing half (`ExamplesTest.kt::poolsProjectsBelowTheMinimum`).
- R11: a model worse than the current method is not shown, with its sentence
  (`GateTest.kt::keepsTheCurrentMethodWhenNotBeaten`).
- R12, R13: the range, its examples and its reliability; "unreliable" outside 70 to 90 %
  (`CalibrationTest.kt::holdsEightyPercentOfPastCases`, `CalibrationTest.kt::marksAnUnreliableFigure`).
- R14: the comparable items and the factors (`ResemblanceTest.kt::explainsAFigure`).
- R15: an event after the day changes nothing (`ExamplesTest.kt::readsNothingFromTheFuture`).
- R16: twice the same figures; expected values written out in a common test
  (`ReproducibilityTest.kt::givesTheSameFigures`).
- R17: ignoring open items shortens the durations, counting them does not (`SurvivalTest.kt::countsOpenItems`).
- R18, R19: a page answers during a training; a prediction is recorded once a day
  (`LearningJobsTest.kt::aPageNeverWaits`, `LearningBaseTest.kt::recordsAPredictionOnceADay`).
- R20: a constant stay gives it exactly; a known law gives its percentiles within a justified tolerance
  (`RemainingTimeTest.kt::givesAConstantStay`, `RemainingTimeTest.kt::convergesOnAKnownLaw`).
- R21, R22: without randomness the end is the deterministic plan; more work never ends earlier
  (`EffortForecastTest.kt::equalsThePlanWithoutRandomness`, `EffortForecastTest.kt::moreWorkNeverEndsEarlier`,
  `EffortForecastTest.kt::givesTheChanceOfBeingLate`).
- R23, R24: the progress by effort and its record (`ProgressTest.kt::givesTheProgressByEffort`,
  `ProgressTest.kt::givesTheRecordOfTheForecasts`).
- R25 to R27: `EffortEstimateTest.kt::suggestsWithoutWriting`, `StuckTest.kt::givesTheChanceOfLeaving`,
  `ScopeGrowthTest.kt::givesTheUsualAdditions`.
- R28: each reason and its dismissal (`UnusualTest.kt::listsEachReason`, `UnusualTest.kt::remembersNotUnusual`).
- R29 to R32: `SuggestionsTest.kt::suggestsACriterion`, `ResemblanceTest.kt::flagsAProbableDuplicate`,
  `SuggestionsTest.kt::suggestsALink`, `TextModelTest.kt::fallsBackToWords`.
- R33, R34: the page, its right, and the absence of any figure by person elsewhere (`LoadTest.kt::givesTheLoad`,
  `LoadTest.kt::neverUsesAPersonAsAFactor`, `RolesTest.kt`, the inventory tests of the rights).
- R35 to R37: `LearningPagesTest.kt::showsTheStateOfEachUse`, `ProfileTest.kt::checksTheLearningKeys`,
  `GateTest.kt::everyUseGoesThroughTheGate`.
- Performance: budgets measured by tests kept out of the default run (`LearningBudgetTest.kt`).

### Out of scope / deferred

- **Exchanging the base or the models between installations**, and any external language service: decision 0012.
- **Machine learning in WALL-E**, and smarter suggested themes in its reminders (BOT-04): the robot is native and
  ships no model.
- **Learned figures in the exports and on the shared pages**: not before they have proven themselves on the pages;
  the exports stay those of the conformance fixtures.
- **Applying a suggestion without a person**, closing or merging a duplicate, writing a weight.
- **Time spent in Kairos as training data**: private by default (decision 0008); it comes with the exchange
  contract (#200).
- **Other candidates**, each to enter by R37 once the first waves have proven themselves: suggested priorities,
  suggested blockers, grouping of release notes by subject.
- **Gradient boosting, forests and any deep model beyond the text model**: not while the comparable-items method
  passes the replay within the budgets (§ Decisions and pitfalls).

## 2. Technical solution

Planned: nothing below exists yet.

### Design

- **Pure rules** in `core`, common code, without clock, database or network (skill `monte-carlo`): a package
  `core/learning/` with the examples built from events as of a day (`Examples.kt`), the resemblance and the
  comparable items (`Resemblance.kt`), the stays with censored observations (`Survival.kt`), the replay, the gate
  and the adjustment of the ranges (`Gate.kt`, `Calibration.kt`), and one file by use (`RemainingTime.kt`,
  `EffortForecast.kt`, `Progress.kt`, `Stuck.kt`, `ScopeGrowth.kt`, `EffortEstimate.kt`, `Unusual.kt`,
  `Suggestions.kt`, `Load.kt`).
- **Remaining time** (R20): a Kaplan–Meier curve of the stays of the comparable examples, each weighing its
  resemblance, censored stays included; what remains at age `a` is read on the curve cut at `a`. Percentiles by
  nearest rank.
- **Forecast by effort** (R21): the existing plan of `work-queues.md` replayed with drawn durations, one scheduling
  engine; each trial and each item draws from a generator derived from the seed, the trial and the identity of the
  item, so that two scenarios see the same draws.
- **Ranges** (R13): the gaps between the replayed ranges and reality, on the latest fifth of the replay, widen or
  narrow both ends by their 80 % quantile.
- **Resemblance of texts** (R32): by words, in common code (words and groups of two words, weighed by rarity); by
  the text model, on the JVM, in `app`, which turns a text into a vector kept in the base.
- **Storage** in `storage`: the base in the local database (§ Data model). **Application** in `app`: the learning
  page, the load page, the background training on `Dispatchers.Default`, the columns and panels added to the
  existing pages.
- **Shared with Kairos**: the method (a gate on the person's own history, ranges checked against reality, a
  Monte Carlo by effort) is the one of Kairos's duration model. Whether code moves to SKOHscripts/wip is the
  analysis of #30, made before the first wave is coded.

### Data model and migrations

One migration, the next of `storage.md`, adds: `learning_item` (tracker, project, number, and what is known of the
item), `learning_event` (item, day, kind, value, whether the day comes from the tracker), `learning_vector` (item,
fingerprint of its text, vector), `learning_model` (use, project, day, measures, state), `learning_prediction` (use,
item or release, day, range) and `learning_dismissal` (item, reason). None is in an export. The state durations of
`storage.md` R20, limited to 550 days, stay what the current figures read.

### Interfaces

- `GET /learning` (the right "delivery"); `POST /learning/train`, `POST /learning/forget` ("settings and roles").
- `GET /load` (the new right `load.read`, which no existing role gets by itself).
- `POST /learning/dismiss` ("work items"), for "Not unusual" (R28).
- The suggestions use the existing `POST /categorisation/<number>` and `POST /links`.
- The profile: the `learning` object (§ Settings).

### Traceability

| Req. | Code (planned) | Tests (planned) |
|------|------|-------|
| R1 to R4 | `core/learning/`, `app` (switch, pages) | `LearningSwitchTest.kt`, `LearningPagesTest.kt`, `SuggestionsTest.kt` |
| R5 to R10 | `storage` (the base), `Examples.kt` | `LearningBaseTest.kt`, `ExamplesTest.kt` |
| R11 to R19 | `Gate.kt`, `Calibration.kt`, `Resemblance.kt`, `Survival.kt`, `app` (training) | `GateTest.kt`, `CalibrationTest.kt`, `ResemblanceTest.kt`, `ReproducibilityTest.kt`, `SurvivalTest.kt`, `LearningJobsTest.kt` |
| R20 to R24 | `RemainingTime.kt`, `EffortForecast.kt`, `Progress.kt` | `RemainingTimeTest.kt`, `EffortForecastTest.kt`, `ProgressTest.kt` |
| R25 to R28 | `EffortEstimate.kt`, `Stuck.kt`, `ScopeGrowth.kt`, `Unusual.kt` | `EffortEstimateTest.kt`, `StuckTest.kt`, `ScopeGrowthTest.kt`, `UnusualTest.kt` |
| R29 to R32 | `Suggestions.kt`, `Resemblance.kt`, `app` (text model) | `SuggestionsTest.kt`, `ResemblanceTest.kt`, `TextModelTest.kt` |
| R33, R34 | `Load.kt`, `app` (load page), the roles | `LoadTest.kt`, `RolesTest.kt` |
| R35 to R37 | `app` (learning page), the profile | `LearningPagesTest.kt`, `ProfileTest.kt`, `GateTest.kt` |

### Decisions and pitfalls

- **The owner's three answers** (2026-12-24, decision 0012): one base per installation with every project; every
  steering figure that can profit; a small text model shipped, offline.
- **One spec for the base, the rules and the uses** (2026-12-24): decision 0008 named `forecast-ml.md`; the
  forecasts are here with the other uses, so that the base and the rules are written once. Rejected: one spec by
  use, which would repeat R1 to R19 or leave them without an owner.
- **Comparable items first, heavier models only if needed** (2026-12-24): decision 0008 starts with a similarity
  model and names gradient boosting and survival forests for large bases. The comparable-items method is
  explainable by construction (R14) and runs in common code. A heavier model enters only if this one fails the
  replay or the budgets on the reference base, and must then beat it on the same replay.
- **The text model must beat the words** (2026-12-24): the same rule as every use (R11), so the model is no act of
  faith and its absence breaks nothing (R32).
- **No person as a factor** (2026-12-24): the identity of an assignee would improve some figures and would make
  each of them a judgement on a person. Only the number of their open items is read (R34). Rejected: a factor by
  person hidden from the pages.
- **The load compares with days available, not with a learned capacity** (2026-12-24): a capacity learned from a
  person's past would be a speed by person. The share of full time is entered in the settings.
- **Other projects weigh half, below the minimum only** (2026-12-24): a project with enough history of its own is
  not diluted by the others. The 0.5 and the minimum of 300 (decision 0008) are starting values, to measure on the
  reference base by replay.
- **Learning sources are read, never shown** (2026-12-24): pooling "every project" is worth little when the
  installation follows one project; sources let it learn from the neighbouring ones without steering them.
- **The base keeps everything** (2026-12-24): the 550 days of `storage.md` R20 suit the current medians; learning
  needs the long history, and "Forget what was learned" is the way out (R8).
- **Progress, unusual items and load have no gate of their own** (2026-12-24): they are computed from gated uses,
  and a second gate would need an outcome that reality never gives ("the true progress").
- **Exports and shared pages unchanged** (2026-12-24): their content is frozen by the conformance fixtures, and a
  figure that has not proven itself should not leave the application.
- **Thresholds are starting values** (2026-12-24): 0.6 and 0.9 of resemblance, 60 % of 5 comparable items, 0.8 of
  right suggestions, 70 to 90 % of reliability, the 5 % margin: each is measured on the reference base before its
  wave ships, and the measured value is recorded here.

### Open questions

To answer before the status changes; each has a recommended answer.

1. **Which text model and which runtime?** To choose by measure on the reference base, among small multilingual
   sentence models run on the JVM, with a licence that the AGPL accepts and the bound of 150 MB. Recommended: decide
   at the fourth wave, when the resemblance by words has given its baseline.
2. **Is 150 MB more in the installer acceptable?** Recommended: yes, with a build without the model kept possible.
3. **May a learning source be a whole group of projects?** Recommended: a list of projects at first, 50 at most.
4. **Should HERMES record the events of R5 before learning ships**, from 1.0.x, with learning off? The tracker's
   history rebuilds states, releases and labels; it does not rebuild the days of weights and of texts. Recommended:
   no, R1 stays whole until the first wave.
5. **Does a person see their own line of the load without the right?** Recommended: no; the right decides alone.
6. **Order of the waves after the first** (ML1, ML2, ML3 and ML7): the flow (ML4, ML6, then ML5 and ML10), the texts
   (ML8, ML9, ML11), the load (ML12). Recommended: this order, which is that of decision 0008 with the new uses
   after.

### Impacts on existing specs

To report when a wave is implemented:

- `forecast.md`: the learned figures next to R12, R13, R23, R30 and R34; the estimator behind an interface and the
  Monte Carlo accepting durations by item (the constraints of decision 0008).
- `storage.md`: the tables of the base and their migration; the events recorded at a refresh and at a backfill.
- `roles-permissions.md`: the right `load.read`, the addresses `/learning` and `/load`, the inventory tests.
- `settings.md`: the `learning` object and the sentences of its keys.
- `categorisation.md`, `links.md`, `work-queues.md`, `weekly-report.md`, `backlog.md`: the suggestions and the
  panel "Unusual".
- `application-theme.md`: the navigation entries "Learning" and "Load".
- `conformance.md`: the outputs frozen with learning off (R1).
- `build.md`: the text model in the package, and the build without it.
- `docs/about/`: the user pages of each wave.
