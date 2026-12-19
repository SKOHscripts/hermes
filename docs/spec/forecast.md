# Forecasting

_Role: the pure core of the forecast: what "done" means for a projection, the team throughput, the weekly samples,
the Monte Carlo forecast in weeks, the order of versions and the remaining effort of a work item. No page, no date
and no calendar yet: they are the next parts of the slice. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/forecast/Forecast.kt`. Tests: `ForecastTest.kt`,
`ForecastBudgetTest.kt`, `WorkingDaysTest.kt`, `ConformanceReplayTest.kt`._

Status: the core of the forecast implemented on 2026-12-19 (#103), the working days taken from the shared module
on 2026-12-19 (#38); the dates, the release readiness, the roadmap and the pages are not specified yet. Tickets:
#18, #38, #103.

## 1. Business need

### Problem and goal

The owner of a product commits to release dates in front of the people who wait for them. A single date computed
from an average hides how uneven a team's weeks are, and a date nobody can explain is not believed. The reference
answers with a forecast drawn from the team's own past weeks: a cautious date, P85, next to the likely one.

This part gives the rewrite the computations under that forecast, as pure functions that a page, a report and the
robot will call with the same inputs and get the same numbers: how much the team finishes in a week, what remains of
a release once the work in progress is weighed, and in how many weeks that remainder is covered, with the honesty a
random computation owes its reader: the number of trials, the seed, the history it rests on.

### Users and roles

- **The product owner**, who will read the forecasts on the pages of the next parts. Nothing is shown yet.
- **The later parts of the slice** (release readiness, version dashboard, roadmap, weekly report), the only callers
  of these functions.

### Requirements

#### What is done

- **R1.** When HERMES decides whether a work item is done for a projection, it counts it done when it is closed, or
  when its workflow state is one of the profile's near-final states, compared without case. The day it became done
  is the day written in its closing date; for an open item in a near-final state, the day it entered that state. A
  closed item without a readable closing date, and an open near-final item whose entry day is unknown, are done and
  have no done day. What remains of a set of items is every item that is not done, so it differs from what is open
  (FCS-12).

#### The throughput

- **R2.** When HERMES measures the team throughput on a day, over a window of weeks (12 by default, at least 1), it
  counts the items whose done day is on or after the day that precedes it by 7 days for each week of the window,
  whatever their release, and divides the count by the weeks: the basis is "recent". When the window holds none, it
  divides the number of items that have a done day by the weeks from the earliest done day to that day, a day being
  a seventh of a week: the basis is "extended". When no item has a done day, the
  throughput is 0 and the basis "none": the throughput is undetermined (FCS-01).
- **R3.** When HERMES samples the throughput on a day, over a number of weeks (26 by default, at least 1), it gives
  one count per week, the most recent first: the first week is the 7 days that end on that day, the second the 7
  days before, and so on, and each count is the number of items whose done day is in that week. A week without a
  done item is kept, as 0. A done day after that day or before the first of these weeks is ignored, as is an item
  without a done day (FCS-11).

#### The Monte Carlo forecast

- **R4.** When HERMES forecasts the weeks needed to cover a remaining effort from weekly samples, it runs trials
  (10,000 by default): each trial draws weeks at random among the samples, with replacement, the weeks at 0
  included, and adds them until their sum reaches the remaining effort; its result is the number of weeks drawn.
  The forecast gives P50, P85 and P95 in whole weeks, by nearest rank: of the n results sorted, the percentile p is
  the one of rank p × n / 100, rounded up. A remaining effort of 0 or less gives 0 week at each percentile, without
  a trial. No sample, no sample above 0, or a number of trials of 0 or less gives no forecast, without a trial and
  without an error (FCS-06, FCS-14).
- **R5.** When the same samples, remaining effort, number of trials and seed (1234 by default) are given again, the
  forecast is the same, on every target HERMES is built for. Each trial draws from its own generator, derived from
  the seed and the number of the trial, so that with the same seed a larger remaining effort never gives fewer
  weeks at a percentile, and neither do samples of which none is higher (FCS-14).
- **R6.** When a trial has drawn 520 weeks without covering the remaining effort, it stops there and counts as
  "beyond the horizon"; the forecast says how many trials did, and a percentile whose rank falls on one of them is
  absent, not a number. The forecast carries what it rests on: the trials run, the seed, the number of weekly
  samples and the number of them above 0, the active weeks; with fewer than 4 active weeks it says that it is
  unreliable, and is given all the same (FCS-14).

#### The order of versions

- **R7.** When HERMES orders releases by version, it compares the numbers found in each title, as numbers and in
  their order, so that "v1.10" comes after "v1.2", a title whose numbers start another's coming before it; a title
  without a number goes last; titles with the same numbers keep the order they were given in (FCS-19).

#### The remaining effort

- **R8.** When HERMES weighs what remains of a work item by its place in the workflow, from a cost given for each
  workflow state of the profile, the remaining effort is the share of the total cost that lies from the item's
  state to the last state, both included, between 0 and 1. It is 1, everything remains, for an item without a
  workflow state or in a state the profile does not list, and when the costs total 0 or less. A state without a
  given cost costs 0, and a cost given for a state the profile does not list is not counted (FCS-02).
- **R9.** When HERMES counts in working days, it asks the shared holidays module of the suite, compiled into
  `core` (`build.md`, decision 0011): a Saturday, a Sunday and a holiday are not working days; adding working days
  to a day gives the day itself for none or fewer; the working days between two days count those after the first
  up to the second, included (FCS-33). The holidays are the national ones of a country for the years asked, 8 fixed
  days and 3 that follow Easter for France, with the extra dates given, an unreadable one being skipped; without
  country and without extra date there is none (FCS-34).

### Business rules and data

- **Item of the flow.** What these functions read of a work item: its number, whether it is open, its closing
  date, its workflow state as the profile names it, and the day it entered that state. Dates are the tracker's ISO
  8601 texts; the day of a date is the day written in it, its first ten characters, with no time-zone conversion.
  A text that is not a real day is no day.
- **Near-final states and workflow states**: `dependencies.nearFinalStates` and `dependencies.workflowStates` of
  the profile, in the order of the workflow (`dependencies.md`).
- **Defaults**: throughput window 12 weeks; sample window 26 weeks; 10,000 trials; seed 1234; horizon 520 weeks
  (10 years); reliability floor 4 active weeks. The windows and the number of trials become settings with the
  settings slice (§ Out of scope); the horizon and the floor are constants.
- **Rank of a percentile**: `ceil(p × n / 100)`, at least 1 and at most n, computed on whole numbers. With 10,000
  trials: the 5,000th, the 8,500th and the 9,500th results.
- **Generator of a trial**: `kotlin.random.Random`, seeded with the SplitMix64 mix of the seed plus the trial
  number (from 1) times the 64-bit golden-ratio constant. The same algorithm on every Kotlin target.
- **Parity.** The fixtures `weeklyThroughputSamples`, `teamThroughput`, `monteCarloForecast`, `versionOrder` and
  `remainingEffort` of `conformance/fixtures/forecast/` are replayed (`ConformanceReplayTest.kt`): the drawn cases
  of the forecast within the week of tolerance each case gives, every other case exactly, numbers compared as
  numbers to 9 decimals (`conformance.md` R6).

### Errors and edge cases

- A window of 0 week or less or a day that is not one (R2, R3), or a negative sample (R4): a programming error, refused with an
  `IllegalArgumentException`; no user can type one before the settings slice, which will bound them.
- Samples that are all 0 with work remaining: no forecast (R4), never an endless loop.
- Sparse samples and a large remainder, further than 520 weeks: beyond the horizon (R6), in bounded time.
- A done day after the day of the measure, from a clock ahead or a tracker in another time zone: counted by the
  window of R2, ignored by the samples of R3, as in the reference.
- A workflow state written in another case than the profile's: read as that state (R1, R8).

### Non-functional requirements

- **Performance**: the forecast of R4 with 10,000 trials and 500 remaining items answers in under 1 s on the JVM
  (the budget of `CLAUDE.md`). A caller on a server runs it off the request thread, on `Dispatchers.Default`.
- **Purity**: no function reads the clock, the store, the network or the settings; the day, the seed and the
  windows are arguments. Common code: the JVM and linuxX64 give the same results (R5).

### Success criteria

- R1: closed, near-final without case, open, the done day of each, and the two done items without a day
  (`ForecastTest.kt::tellsWhatIsDone`).
- R2: the recent window with its first day included, the extended basis, the undetermined throughput, a window
  refused (`ForecastTest.kt::measuresTheTeamThroughput`).
- R3: one count per week, most recent first, the weeks at 0, what is ignored
  (`ForecastTest.kt::countsTheWeeklySamples`).
- R4: constant samples of 5 a week and 20 items give 4 weeks at every percentile, an exact cover, a fractional
  remainder, nothing remaining, no usable sample, no trial (`ForecastTest.kt::forecastsTheWeeks`); the rank of each
  percentile (`ForecastTest.kt::ranksPercentilesByNearestRank`); P50, P85 and P95 of a known law
  (`ForecastTest.kt::convergesToAKnownLaw`); the budget (`ForecastBudgetTest.kt::forecastsFiveHundredItemsInTime`).
- R5: the same forecast twice, with its values written out, and another one for another seed
  (`ForecastTest.kt::givesTheSameForecastForTheSameSeed`); more work or lower samples never give fewer weeks
  (`ForecastTest.kt::neverEndsEarlierWithMoreWorkOrLessThroughput`).
- R6: every trial beyond the horizon, some of them, what the forecast carries, the reliability floor
  (`ForecastTest.kt::stopsAtTheHorizon`).
- R7: numbers as numbers, a prefix first, no number last, ties in their order (`ForecastTest.kt::ordersVersions`).
- R9: a working day, a weekend day and a holiday, days added over a weekend, days counted between two days, the
  holidays of France for a year with an extra date (`WorkingDaysTest.kt::takesTheWorkingDaysFromTheSharedModule`);
  the five calendar fixtures, `isWorkingDay`, `addWorkingDays`, `workingDaysBetween`, `easterSunday` and
  `holidayCalendar`, replayed on the shared module (the replay of `conformance.md`).
- R8: no state, an unknown state, the first, a middle and the last state, costs at 0, a missing cost, a cost
  outside the workflow (`ForecastTest.kt::weighsTheRemainingEffort`).

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part or the slice named here.

- **The choice of the holidays** (FCS-04): the country, on by default in the reference, and the extra days of the
  team are settings; they come with the first figure that counts working days, the "release readiness" part.
- **The dates**: the projected end and its slip (FCS-13), the weeks of R4 turned into dates and the P85 slip (the
  rest of FCS-14), which need the working days; with them the readiness of each release (FCS-03), its risk
  (FCS-15), the releases listed (FCS-16), the overlap of a version on the next (FCS-05), the scope growth, with the
  correction the inventory decided (FCS-10), the costs of the workflow states from recorded durations (the rest of
  FCS-02), and the rule that these figures ignore the filters (FCS-18): the "release readiness" part, after #38.
- **The version dashboard**: the dashboard of a filtered release (FCS-07), its figures (FCS-20), the releases
  table (FCS-17), the burn-up series and chart (FCS-21, FCS-22), the go/no-go checklist (FCS-23), the split of the
  open items by state (FCS-24), the first access without release metadata (FCS-37), and the measurement period of
  the throughput in words (the display of FCS-01): the part that follows the readiness.
- **The team flow**: its panel (FCS-08), the delivery time (FCS-25), the bottlenecks (FCS-26) and the stuck items,
  with the correction the inventory decided (FCS-27): a part of their own.
- **The roadmap** (FCS-09, FCS-28, FCS-29, FCS-30, FCS-31, FCS-32): a part of its own.
- **The forecast settings** (FCS-35): the slice "Settings, secrets, roles, sharing, history"; until then the
  defaults of "Business rules and data" are the arguments' defaults.
- **The shared view** (FCS-36): the same slice, with the share link.
- **The items of the flow built from the cache**: no caller needs them yet; the first page writes that reading,
  and the day an item entered its state needs the transitions the cache does not record yet (PRV-04).
- **Sharing forecasting code with Kairos**: SKOHscripts/wip#26, decided at Phase 8 ("Decisions and pitfalls").

## 2. Technical solution

### Design

- **`core`** (commonMain, `forecast/Forecast.kt`), pure functions over `FlowItem`:
  - `isDone` and `doneDay` (R1), on the day arithmetic of the planner (`epochDay` of `queues/WorkQueues.kt`);
  - `teamThroughput` (R2) and `weeklyThroughputSamples` (R3);
  - `monteCarloForecast` (R4 to R6): the trials fill an `IntArray`, sorted once; `percentileRank` gives the rank;
  - `versionOrder` (R7), a stable sort on the numbers of each title;
  - `remainingEffort` (R8).
- Nothing in `app`, `storage` or `providers`: no page, no setting, no migration.

### Data model and migrations

None.

### Interfaces

| Function | Arguments | Result |
|---|---|---|
| `isDone(item, nearFinalStates)` | a `FlowItem`, the near-final states | whether it is done (R1) |
| `doneDay(item, nearFinalStates)` | the same | the day it became done, counted from 1970-01-01, or `null` (R1) |
| `teamThroughput(items, nearFinalStates, today, weeks = 12)` | `today` as `YYYY-MM-DD` | `Throughput(perWeek, basis)`, `basis` one of `RECENT`, `EXTENDED`, `NONE` (R2) |
| `weeklyThroughputSamples(items, nearFinalStates, today, weeks = 26)` | the same | the counts, most recent week first (R3) |
| `monteCarloForecast(samples, remaining, trials = 10_000, seed = 1234)` | the samples of R3, an effort | `Forecast(p50, p85, p95, trials, seed, sampleWeeks, activeWeeks, beyondHorizon)`, the percentiles in weeks or `null`, and `reliable` (R4 to R6) |
| `percentileRank(n, percent)` | a count of results, a whole percentage | the rank, from 1 to n; 0 for no result (R4) |
| `versionOrder(titles)` | release titles | the titles in the order of their versions (R7) |
| `remainingEffort(workflowState, costs, workflowStates)` | the item's state, a cost by state, the profile's states | the share that remains, from 0 to 1 (R8) |

`FlowItem(id, open, closedAt, workflowState, stateSince)`: "Business rules and data". Constants:
`THROUGHPUT_WEEKS`, `SAMPLE_WEEKS`, `FORECAST_TRIALS`, `FORECAST_SEED`, `HORIZON_WEEKS`, `MIN_ACTIVE_WEEKS`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `Forecast.kt` | `ForecastTest.kt` |
| R2, R3 | `Forecast.kt` | `ForecastTest.kt`, `ConformanceReplayTest.kt` |
| R4 | `Forecast.kt` | `ForecastTest.kt`, `ForecastBudgetTest.kt`, `ConformanceReplayTest.kt` |
| R5, R6 | `Forecast.kt` | `ForecastTest.kt` |
| R7, R8 | `Forecast.kt` | `ForecastTest.kt`, `ConformanceReplayTest.kt` |
| R9 | `core/build.gradle.kts` | `WorkingDaysTest.kt`, `ConformanceReplayTest.kt` |

### Decisions and pitfalls

- **Percentiles by nearest rank** (2026-12-19, #103, settles the divergence recorded by the inventory and #25): the
  reference reads the sorted results at the index `int(n × p)`, capped at the last, that is the 5,001st, 8,501st and
  9,501st of 10,000; nearest rank reads the 5,000th, 8,500th and 9,500th. The rewrite takes nearest rank: it is the
  rule of the suite (`monte-carlo` skill) and of Kairos, P85 then means that 85 % of the trials end by that week,
  and the rank is computed on whole numbers, where `0.85 × n` is not exact. The two differ by one result in 10,000:
  the percentile, a whole number of weeks, moves only when a step of the distribution falls between these two
  ranks. The parity fixtures do not pin the rank: their drawn cases allow one week, as the generators differ, and
  their constant cases, exact, give the same week under both rules; all pass. Rejected: the reference's index,
  which would keep nothing more, since the draws of another generator already differ.
- **What is taken from Kairos, and what is not** (2026-12-19, #103, for #29): read
  `kmp/core/.../team/forecast/` and `docs/spec/equipe-simulation.md` of Kairos. Taken, as rules: the nearest rank
  on whole numbers (`Percentiles.rank`), the horizon of 520 weeks, the floor of 4 active weeks under which a
  throughput forecast is not trusted, the weeks at 0 kept, and generators derived from a stable identity with the
  SplitMix64 mix (`ForecastRandom.mix`). Not taken: Kairos's throughput model prorates the current week and dates
  each week by its last working day, where the reference counts whole weeks from a start point (FCS-14), which the
  oracle pins; its engine in batches, its ends per task, its scenarios and its effort model answer needs HERMES
  does not have. No code is shared: which forecasting code moves to wip is SKOHscripts/wip#26, decided at Phase 8;
  the rank and the mix, a few lines each, are written here a second time and are the first candidates.
- **One generator per trial** (2026-12-19, #103): the reference draws every trial from one stream, so the draws of
  a trial depend on how many the trials before it took, and so on the remaining effort. With a generator per trial,
  a trial draws the same weeks whatever the remainder: two releases forecast from the same samples keep their
  order (R5), and a later what-if scenario compares like with like (common random numbers, `monte-carlo` skill).
- **A horizon of 520 weeks instead of the reference's bound** (2026-12-19, #103): the reference stops a trial at
  `remaining × samples + 1000` weeks and reports nothing. A forecast further than ten years informs nobody; the
  horizon bounds the time of a run, and the count of trials beyond it is given, with no percentile invented.
- **Unreliable under 4 active weeks, and still given** (2026-12-19, #103): the reference gives its forecast from a
  single non-empty week without a word. The rewrite says so; it does not mix in a default law, as the skill
  suggests for a thin history: HERMES has no law to state for a team it has not seen, and the reference's pages
  already show "undetermined" when nothing is known.
- **No trial is not an error** (2026-12-19, #103): the reference fails on 0 trial as soon as work remains (FCS-06,
  a defect the inventory decided not to reproduce); here it turns the forecast off.
- **The day written, without time zone** (2026-12-19, #103): the reference reads the day of `closed_at` as written,
  and the fixtures pin it. A done day after the day of the measure counts in the window of R2 and not in the
  samples of R3: the reference's behaviour, pinned for the samples (`future-and-undated-ignored`), kept for the
  window.
- **No floor on the extended span** (2026-12-19, #103): the reference divides by at least one week. The extended
  basis is reached only when the window, of one week or more, holds nothing, so the earliest done day is always
  further than a week: the floor could not act and is not written.
- **Costs outside the workflow are not counted** (2026-12-19, #103): the reference adds them to the total, and to
  what remains only for an item in the first state, an accident of its default rank. The fixtures give costs for
  the profile's states only.
- **The working days are not written here** (2026-12-19, #103, #38): they are the shared module's
  (SKOHscripts/wip#24), whose sources `core` compiles (decision 0011). Including the shared build was tried first:
  it stops at the dependency verification (`build.md` R4) on the Android Gradle plugin, which the shared module
  applies for Kairos. HERMES calls `Workdays` and `PublicHolidays` as they are, without a layer of its own.
- **Its own item type** (2026-12-19, #103): `PlanItem` of the planner holds the same fields but is built with the
  work-queue settings, which a profile may lack; `FlowItem` holds what the forecast reads and nothing else.
- **The tolerance of the convergence test is 0** (2026-12-19, #103): the law is discrete (weeks needed to draw one
  item when one week in three delivers one: geometric, P50 = 2, P85 = 5, P95 = 8). An empirical percentile equals
  the analytic one unless the empirical distribution function is off by the gap between the target and the nearest
  step: 0.056, 0.018 and 0.0085, against standard errors √(p(1−p)/n) of 0.0035, 0.0025 and 0.0015 at 20,000 trials,
  that is 16, 7 and 5 of them. The seed is fixed: the test cannot fail by luck.
- **Pitfall: `0.0` and `0` in a fixture**: the oracle writes the weeks of "nothing remaining" as `0.0` and the
  others as whole numbers; the replay compares numbers, not their spelling.

### Open questions

None.

### Impacts on existing specs

None: `docs/spec/README.md` gains its index row and `docs/plan/README.md` a sentence on the slice.
