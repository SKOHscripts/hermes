# Weekly report

_Role: the report of a period: what was created, closed, blocked and entered in a release over a sliding window or
a free range, the statistics of the period against the previous one, the work items to raise at another meeting,
and the ongoing releases, on the page "Report". Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/report/WeeklyReport.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ReportPage.kt`. Tests: `WeeklyReportTest.kt`,
`ReportPageTest.kt`, `ProductPagesTest.kt`, `ProfileTest.kt`, `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-19 (#135); the days off of the example (the end of R10) on 2026-12-27 (#345); a block for each
tracker of a product (R11) on 2026-12-28 (#257), replaced on 2026-12-29 by one report of the product (#258, `product.md`
R46); no figure for the days that HERMES does not know (R12) on 2026-12-29 (#258); the corrected dates of the releases (a
part of R10) on 2026-12-30 (#220). Tickets: #19, #135, #220, #257, #258, #345.

## 1. Business need

### Problem and goal

Once a week the owner of a product tells the people who wait for it what moved: what came in, what went out, what
got stuck, what joined a release, and whether the releases still hold. Gathering that by hand from a tracker takes
an hour and is never the same twice. HERMES computes it from its cache each time the page is opened, over the last
week by default or over any past range, so that the same page serves the weekly meeting, a monthly review and a
look back at an old period. The reference is the report of the Python HERMES, inventoried in
`docs/inventory/weekly-report.md`.

### Users and roles

- **The product owner**, who opens the page before a steering meeting, picks the period and reads it aloud. The
  page has no control that writes: there is one role, and it reads.

### Requirements

#### The period

- **R1.** When `GET /report` is requested, HERMES answers the page "Weekly report · HERMES", computed from the cache
  of the project at each display, which reads no tracker and writes nothing (RPT-06): the navigation
  (`application-theme.md` R4), the line under the title, which names the project and ends with the refresh line
  (`work-queues.md` R25, `application-theme.md` R10), the choice of the period, and the period, "From <day> to
  <day>, <n> days.", both days included, written under the essentials (R7). The period is a sliding window of `days`
  days before today and today, so `days` + 1 days: 7 by default and when `days` is not a whole number, bounded to 1
  and 3,650. When `since` reads as a day, the period is a free range instead: from `since` to `until`, today without
  a readable `until`, neither after today, the two swapped when reversed; a `since` that does not read gives the
  sliding window (RPT-04, RPT-05). The choice of the period stands on one line under the title
  (`application-theme.md` R12): the windows of 7, 14 and 30 days as a segmented row named "Sliding window", the one
  shown pressed and none for a free range, then a form "From" (required) and "To", two dates not after today, filled
  with the free range shown; each requests the page (RPT-04). The page reports what happened in the period and the
  releases ahead; it does not repeat the current state of the backlog, which the page of work items gives (RPT-03).
  When the guided tour is quit there, the page says so once, under its title (`feature-guide.md` R14).
  Above the essentials stand the insights that the report proposes (`insights.md` R3).
- **R2.** When HERMES gathers what happened in a period, it keeps: the work items created in it, newest first; the
  work items closed in it, latest closing first; the new blockages, the open work items whose blocked day
  (`storage.md` R19) falls in it; and the release entries, the open work items of a release whose release day
  falls in it. A day that does not read is in no period (RPT-01).

#### The statistics

- **R3.** When the page shows a period, HERMES compares it with the previous period, of the same length, that ends
  the day before, in a table "Period statistics" captioned "Against the previous period, from <day> to <day>", of
  six indicators: "Created", "Closed", "Net balance (created − closed)", "New blockages", "Release entries" and
  "Median delivery time (days)", to one decimal. Each row gives the figure of the period, the one of the previous
  period and the change: "=" when equal, else "↑ +<n>" or "↓ -<n>", followed by ", better" or ", worse" when the
  indicator has a good direction, up for the closed items, down for the net balance, the new blockages and the
  delivery time, none for the created items and the release entries; "n/a" for a figure that is missing and for the
  change when either is (RPT-07).
- **R4.** When work items closed in the period have a readable creation and a closing not before it, HERMES writes
  under the table "Delivery time of the <n> work items closed in the period: median <m> days, 85th percentile <p>
  days.", the delivery time being the time from the creation to the closing, hours included, and the percentile taken
  between two values in proportion; and, when the period has new blockages, "The new blockages are <a> days old on
  average.", the age being the days from the blocked day to the end of the period (RPT-08). A work item closed without
  being done (`product.md` R12) is among the closed of the period, but has no delivery time here nor in R3.
- **R5.** When the page shows a period, HERMES cuts it in slices of 7 days from its first day, the last one possibly
  shorter, and shows for each, in a table "Created and closed, by slice of 7 days", its days and the work items
  created and closed in it, each count with a bar scaled to the highest count of the period (RPT-09), the bar alone
  leaving a narrow card (`application-theme.md` R15); the days are in the monospace (R12 there). This table, that of R3
  and that of R10 fold their columns on a phone (R16 there).
- **R6.** When work items were created or closed in the period, the active ones, each counted once, HERMES shows
  under "Active work items (<n>): created or closed in the period" three tables of groups with their count and
  their share of the active items in percent: by state, "closed" for a closed item, else its workflow state
  (`work-queues.md` R20) or "no state"; by release, or "no release"; by assignee, an item counting for each of its
  assignees, or "unassigned". Each table keeps the 8 largest groups, largest first. Without any active item it
  says "No work item was created or closed in the period." (RPT-10).

#### What happened

- **R7.** When the page shows a period, HERMES writes the essentials in a card of figures above the statistics
  (`application-theme.md` R11): "created", "closed", "new blockages" and "release entries", each over its count of
  the period; then "delivery time (days)", the days within which 85 % of the closed work items were delivered, with
  "85 %, over all time" beside the number: the delivery time of the team flow (`forecast.md` R21) over the whole cache,
  when closed items give one; then "to raise", whose name links the panel of R9, when the profile has a flag label (RPT-11). The
  period of R1 is the line under the figures, in the same card. Under the statistics it lists "Created (<n>)" and
  "Closed (<n>)": each work item with its number, in the monospace and linked to the tracker, its title, the day it
  was created or closed, in the monospace, and its release; 12 at most, then "and <n> others"; "None." when empty
  (RPT-12).
  Above the essentials stands what moved in the period (`machine-learning.md` R50), under the heading and with the lines
  that the home page gives (`skeleton.md` R35), without a choice of day: the period is that choice. It compares the last
  day recorded in the period with the last one before it, so that what moved on its first day counts, as in the figures;
  without a day recorded in the period, nothing is said. A shared view, which has nothing of the record, does not have it.
- **R8.** When the page shows a period, HERMES lists "New blockages (<n>)", each work item with "blocked since
  <day>", and "Release entries (<n>)", each with "entered <release> on <day>", as the lists of R7: 12 at most,
  then the rest counted, "None." when empty (RPT-13).

#### The work items to raise

- **R9.** When the profile has `weeklyReport.flagLabel`, HERMES shows, between the essentials and the statistics,
  the panel "To raise (<n>): the work items labelled <label>": every cached work item that bears the label, compared
  without case, whatever the period, the open ones first, then the closed ones, each group by its latest update
  first, in a table of work item, state, workflow state, release and day of the last update; "None." when no work
  item bears it. The state is a chip, green when closed, the workflow state a plain chip of its value alone (`application-theme.md` R21), and the number, the
  release and the day are in the monospace (`application-theme.md` R8, R12), the release leading to its page
  (`forecast.md` R36). Without the key, the page has neither
  the panel nor the figure of R7 (RPT-02, RPT-15).

#### The ongoing releases

- **R10.** When the page shows a period, HERMES ends with "Ongoing releases": the releases of the readiness
  (`forecast.md` R16) that are neither done nor empty, each with its title, which leads to the page of the release (`forecast.md` R36; its tracker's, `product.md` R43), its due date with the days left, its projected end with its slip, its
  cautious date, what remains and its risk, written as on the page "Releases"; "No ongoing release." when there is
  none (RPT-14). When the release has corrected dates (`machine-learning.md` R64), which are those of its page,
  "corrected: <day>" stands under the cautious date with its slip, and "N % chance to hold its due date", the corrected
  chance (R65 there), under the risk, unless there is none or the due date has passed. A shared view has neither. When one has a projected end, the sentence of `forecast.md` R16 on the days off of the example follows.

#### A product of several trackers

- **R11.** When the product has several delivery trackers, HERMES shows, for each tracker whose parts hold `report`
  (`product.md` R48), a block under its name, in the order of the profile: what R3 to R10 say, from the work items,
  the words, the releases and the keys of that tracker alone, when one is shown; with two or more, one report of the
  product instead (`product.md` R46). Above the blocks stand, for each
  tracker shown, its name, its project and its last refresh, then the line that names the trackers left out
  (`product.md` R48), one choice of the period for the page, and the filter "Tracker" (`product.md` R43). The two forms
  of the period keep the trackers shown, and the filter keeps the period. The work items are written "lib#12". The block
  of a tracker that was never read holds "This tracker was never read: refresh to get its report." and no figure; that
  of a tracker whose profile names no workflow states says "The profile names no workflow states: the open work items
  are counted without one." above its figures, with a link to the setting. Neither takes anything from the other
  blocks. A shared view (`exports-and-sharing.md` R11) has the same page, but that it joins no accounts (`product.md` R75). With one delivery tracker, the page is that
  of R1 to R10 (`product.md` R2).

#### What HERMES does not know yet

- **R12.** When the period, or the one before it, starts before the day from which HERMES knows the entry days of a
  project, the new blockages and the release entries of that period are "–", not a number: the days of the work items
  that a first reading finds are bounds (`storage.md` R19), and would count old blockages and entries as new. That day
  is the one after the first refresh of the project. It is none for the release entries once HERMES has read the history
  of the tracker (`storage.md` R25), nor then for the new blockages when the profile has a blocked label, the only
  blocked days that the history gives (`storage.md` R24).
  - "–" takes the place of the figure in the essentials (R7), in the statistics (R3), in the headings of the two lists
    (R8), which then say "Not known for this period.", and of a change that lacks one of its two figures. The average
    age of the new blockages (R4) is not said.
  - Under the period, in the card of the essentials, one sentence says why and from which day: "HERMES first read this
    project on <day> and does not know the days of the <figures> before that: they are right for a period that starts
    on <next day> or later", followed by ", or once it has read the past of the work items in the tracker" when the
    tracker gives it (`providers.md` R8) and it settles them. When it settles the release entries alone, a second sentence says so:
    "The release entries are right for any period once it has read the past of the work items in the tracker."
  - The other figures of the page come from days that the tracker gives, the creation and the closing, and stay.

### Business rules and data

- **Days.** A period is two days, both included; its length is the days it covers. A sliding window of N days
  covers N + 1 days. The day of an instant is the one written in it, its first ten characters, as everywhere in
  the forecast.
- **Previous period.** It ends the day before the period starts and covers as many days.
- **Rounding.** The median and the 85th percentile of the delivery time, the average age of the new blockages and the
  differences are rounded to one decimal, a half going to the even digit; a share is a whole percent of the active
  items, rounded the same way, so the shares by assignee may add up to more than 100.
- **Groups of equal size** come in the order the items give them, newest created first, then latest closed.
- **Profile.** `weeklyReport` is an optional object with one optional key, `flagLabel`, a text of at least one
  character. No default: the label is the instance's own.
- **Defaults and bounds.** Window: 7 days, 1 to 3,650. Slice: 7 days. Groups kept: 8. Items listed: 12.

### Errors and edge cases

- **Empty cache or empty period**: every count is 0, the lists say "None.", the delivery time is "n/a", the
  distribution says that nothing was created or closed, and the slices show empty bars.
- **A parameter that does not read** (`days`, `since`, `until`) is ignored, as R1 says; the page never answers an
  error for its address.
- **A work item closed before it was created**, or without one of the two instants, counts as closed in its
  period and gives no delivery time.
- **A profile without `dependencies`**: no workflow state, so every open active item is in "no state", and the
  cache records no blocked day, so the new blockages stay empty.
- **First refresh**: the figures that rest on the entry days are "–" until HERMES knows them (R12).
- **A project first read by an earlier version**: the day of its oldest snapshot (`storage.md` R23) stands for the day of
  its first refresh. Without any snapshot, no release entered the cache, and its days count as known.

### Non-functional requirements

- **Read-only.** The page is a `GET`, its forms are `GET`s, and nothing it shows can change the store or a
  tracker.
- **Performance.** The readiness of the releases runs the Monte Carlo forecast: the page computes off the request
  thread, on `Dispatchers.Default` (`forecast.md` § Non-functional requirements).
- **Accessibility.** A change is told by its arrow, its sign and its word, never by colour; each bar is a
  `progress` element labelled "Created" or "Closed", followed by its count.
- **Purity.** The functions of the core read neither the clock nor the store: today is an argument.
- **Parity.** The fixtures `reportWindow`, `reportPeriodStats` and `flaggedItems` of
  `conformance/fixtures/weekly-report/` are replayed (the replay of `conformance.md`).

### Success criteria

- R1: the title, the navigation, the project and refresh lines, the default window with its segments and its form,
  `days` bounded and unreadable, a free range with and without end, reversed, capped at today, an unreadable start,
  the form filled, no form that writes, and a store never refreshed (`ReportPageTest.kt::showsThePeriodOfTheAddress`);
  the bounds of a window and of a range (`WeeklyReportTest.kt::boundsThePeriod`).
- R2: the four lists and their order, a closed item in neither of the last two, an item without release, an
  unreadable day, an empty period (`WeeklyReportTest.kt::listsWhatHappenedInThePeriod`).
- R3: the six indicators, their previous figures and differences, a missing figure
  (`WeeklyReportTest.kt::comparesWithThePreviousPeriod`); the table with each kind of change and "n/a"
  (`ReportPageTest.kt::showsTheStatisticsOfThePeriod`).
- R4: the count, the percentile and the average age, and none for an empty period
  (`WeeklyReportTest.kt::measuresTheLeadTimeAndTheBlockages`); the line, and no line
  (`ReportPageTest.kt::showsTheStatisticsOfThePeriod`).
- R5: the slices, a shorter last one, the highest count and its floor of 1
  (`WeeklyReportTest.kt::slicesTheThroughput`); the table and its bars
  (`ReportPageTest.kt::showsTheStatisticsOfThePeriod`).
- R6: the three distributions, an item counted once, for each assignee, the 8 largest groups, an empty period
  (`WeeklyReportTest.kt::distributesTheActiveItems`); the three tables and the sentence without active item
  (`ReportPageTest.kt::showsTheStatisticsOfThePeriod`).
- R7, R8: the figures of the essentials with and without delivery time, the name of "to raise" as a link, each list
  with its details and its day in the monospace, "None.", 12 items then "and 2 others", "and 1 other"
  (`ReportPageTest.kt::listsWhatHappenedInThePeriod`).
- R7: what moved in the period, a past one too, and never on a shared view
  (`MovedTest.kt::theReportSaysWhatMovedInItsPeriod`).
- R9: the order, the label in another case, a longer label, no label (`WeeklyReportTest.kt::ordersTheFlaggedItems`);
  the panel with its chips, its figure in the essentials, neither without the key, "None."
  (`ReportPageTest.kt::showsTheFlaggedItems`); the key of the profile, optional, refused empty or misnamed
  (`ProfileTest.kt::readsTheWeeklyReportSettings`).
- R10: one ongoing release among a closed and an empty one, its link, and none; the days off of the example, said with a
  projected end alone (`ReportPageTest.kt::showsTheOngoingReleases`); the corrected date, chance and risk of the page of
  the release, with the history of the tracker read or not, for one tracker and for a product, no chance for a project
  without a delivered release, and none of them on a shared view
  (`CorrectedDatesPageTest.kt::theReportGivesTheDatesOfThePageOfTheRelease`).
- R11: the block of the one tracker that the filter keeps, with its headings and numbers, one never read and one
  without workflow states, the filter and the period kept by each form (`ProductPagesTest.kt::reportsEachTracker`);
  several trackers are `product.md` R46; the page of one tracker is unchanged, byte for byte
  (`ReportPageTest.kt::keepsThePageOfOneTracker`); the trackers left out and the releases are tested with the other
  pages (`product.md` R2, R43 and R48).
- R12: the lists without the work items of the days not known, the figures missing, the change that lacks one, over one
  tracker and over two that do not know from the same day (`WeeklyReportTest.kt::countsNoEntryOfTheDaysNotKnown`); the page
  just after a first reading, on the next days, when the period before starts too early, once the history is read, with
  and without a blocked label, and for a tracker that gives no history (`ReportPageTest.kt::saysWhatItDoesNotKnowYet`);
  the page of a project that it knows is unchanged (the criterion of R11).
- R2 to R6, R9: the fixtures `reportWindow`, `reportPeriodStats` and `flaggedItems`, replayed (the replay of
  `conformance.md`).

### Out of scope / deferred

- **The shared copy of the report** (RPT-16), read-only: `exports-and-sharing.md` R11.
- **The tooltip of a slice** (a part of RPT-09): the days of a slice are written in its row instead.
- **The flag label edited in the application**: it is a key of the profile, which the settings page edits
  (`settings.md` R2).

## 2. Technical solution

### Design

- `WeeklyReport.kt` (core, common): `reportWindow` bounds the period and gathers the four lists (R1, R2);
  `reportPeriodStats` builds the window of the previous period with the same function, then the indicators, the
  delivery times (`leadDays`, `percentile` and `oneDecimal` of `TeamFlow.kt`), the slices and the distributions (R3 to
  R6), by the state and the release that the caller reads of each work item, which the report of several trackers sets
  (`product.md` R46); `flaggedItems` filters and orders the items to raise (R9).
- `ReportPage.kt` (app): `reportPage` takes the trackers of the product and shows the report of the one covered, or
  of the product (`product.md` R46) over several, whose work items each take a `planKey` so that two of the same
  number stay two;
  `report` reads the period of the address and assembles a `Report`, with the delivery time
  (`deliveryTime` over `flowItems`) and the `releases` of `ReleasePages.kt`, given the recorded durations of the
  states (`forecast.md` R32); `reportPage` serves `GET /report`;
  the rendering reuses `dueText`, `projectedText`, `cautiousText` and `riskText` of the readiness for R10.
- `Profile.kt`: `WeeklyReportSettings(flagLabel)` and its two rules; `profiles/profile.schema.json` and
  `profiles/example.json` carry the key. `ToDoView.kt`: `pagesNav` gains "Report". `Main.kt` installs the page.
  `DemoData.kt`: one work item of the demo bears the flag label of the example profile.

### Data model and migrations

None: the report reads the cache of `storage.md`, with the entry days and the day of the first refresh of its R19.

### Interfaces

| Interface | Input | Output |
|-----------|-------|--------|
| `GET /report` | `days`: whole number, 7 by default, 1 to 3,650; `since`, `until`: `YYYY-MM-DD`; `tracker`: a name, repeated (R11); `remove`, repeated (`insights.md` R3) | the page (R1) |
| `reportWindow` | `items`, `today`, `days = 7`, `since`, `until`: `LocalDate?`, `known`: one `KnownFrom(blocked, release)` for each tracker, by default one that knows every day | `ReportWindow(since, until, created, closed, newBlockages, releaseEntries, known)`, `days` the days covered, `blockagesKnown` and `entriesKnown` whether each tracker knows them (R12) |
| `reportPeriodStats` | `items`, `window`, `workflowStates` | `PeriodStats`: `previousSince`, `previousUntil`, `indicators` (`Indicator(key, value, previous, better, comparable)`, `delta`), `leadTimeCount`, `leadTimeP85`, `newBlockageAverageAge`, `slices` (`Slice(start, end, created, closed)`), `slicePeak`, `activeCount`, `byState`, `byRelease`, `byAssignee` (`Share(value, count, percent)`) |
| `flaggedItems` | `items`, `label: String?` | the work items to raise, ordered (R9) |
| profile `weeklyReport.flagLabel` | text, optional, at least 1 character | the label of R9 |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `ReportPage.kt` (`report`, `reportPage`), `WeeklyReport.kt` (`reportWindow`) | `ReportPageTest.kt`, `WeeklyReportTest.kt` |
| R2 | `WeeklyReport.kt` (`reportWindow`) | `WeeklyReportTest.kt`, `ConformanceReplayTest.kt` |
| R3 to R6 | `WeeklyReport.kt` (`reportPeriodStats`), `ReportPage.kt` | `WeeklyReportTest.kt`, `ReportPageTest.kt`, `ConformanceReplayTest.kt` |
| R7, R8 | `ReportPage.kt`, `Moved.kt` | `ReportPageTest.kt`, `MovedTest.kt` |
| R9 | `WeeklyReport.kt` (`flaggedItems`), `ReportPage.kt`, `Profile.kt` | `WeeklyReportTest.kt`, `ReportPageTest.kt`, `ProfileTest.kt`, `ConformanceReplayTest.kt` |
| R10 | `ReportPage.kt`, `ReleasePages.kt` (`releases`), `OriginPanel.kt` (`learned`), `UnknownWords.kt` (`exampleDaysOff`) | `ReportPageTest.kt`, `CorrectedDatesPageTest.kt` |
| R12 | `WeeklyReport.kt` (`KnownFrom`, `reportWindow`, `reportPeriodStats`), `ReportPage.kt` (`knownFrom`, `notKnown`), `LocalStore.kt` (`firstReadOn`) | `WeeklyReportTest.kt`, `ReportPageTest.kt`, `ProductPagesTest.kt` |
| R11 | `ReportPage.kt`, `Theme.kt` (`trackerForm`, `projectLines`, `notInThisPage`) | `ProductPagesTest.kt`, `ReportPageTest.kt` |

### Decisions and pitfalls

- **The length shown is the days covered** (2026-12-19, #135): the reference's function gives the difference of
  the two bounds, one less, and its page adds one. `ReportWindow.days` is the days covered, the only figure a
  reader sees; the replay subtracts one where the fixture holds the difference.
- **The flag label is compared without case** (2026-12-19, #135): the reference compares it exactly. Every other
  label that HERMES reads from a profile is compared without case (`work-queues.md` R20); one rule is kept.
- **The flag label is a key of the profile, without default** (2026-12-19, #135): the reference's default names an
  instance, which a public repository does not carry (`docs/inventory/weekly-report.md`).
- **The current day is the machine's, not the UTC day** (2026-12-19, #135): the reference bounds the period on the
  UTC day; the other pages of HERMES read the day of the machine, and a report read at 00:30 must end on the day
  its reader lives.
- **A change is told in words** (2026-12-19, #135): "better" and "worse" replace the green and red of the
  reference until the application has a theme, and stay under it for the readers who do not see colours.
- **`days` that does not read gives 7** (2026-12-19, #135): the reference answers a validation error; a page whose
  address was mistyped is more useful shown than refused.
- **The essentials are figures** (2026-12-24, #204): the sentence of 2026-12-19, whose parts were separated by
  middle dots, dated from the pages without a stylesheet. With the theme, the essentials are the card of figures the
  other pages open on, and the period they are those of is the line under them. The delivery time shows its days as
  the number and "85 %" as its note: the percentile is the method, the days are what a reader looks for.
- **The sliding windows are the buttons of a form, not links** (2026-12-24, #204): the segmented row of the theme is
  made of buttons. Each one sends `days`, so the address stays `/report?days=<n>`, and the free range keeps a form
  of its own, as its first day is required.
- **Pitfall: the delivery time of the essentials is the whole cache's**, as in the reference, not the period's:
  the line of R4 is the period's. The two differ on purpose.
- **One word for one thing: "delivery time"** (2026-12-30, #220, R3, R4, R7): the statistics said "lead time", counted
  from the creation to the closing like the delivery time of the essentials and of the team flow. As one word now names a
  figure of the period and one of the whole cache, the second says "over all time".
- **The releases ahead say what their page says** (2026-12-30, #220, R10): the table said "ok" and "on time" of a release
  that the insight above it gave a chance of 24 %. The corrected date and the chance stand under values that were there:
  a column more would take room from the others.
- **Pitfall: a sliding window of 7 days has two slices**, since it covers 8 days: the second holds the last day.

- **A report of several trackers had no total** (2026-12-28, #257, R11); replaced on 2026-12-29 by the report of the
  product, `product.md` R46.
- **A tracker never read has no figure** (2026-12-28, #257, R11): every count would be 0, which reads as a quiet week.
- **No button to copy** (2026-12-28, #257, R11): the report never had one. What is passed on is the shared view, which
  is the same page, without the insights (`insights.md` R3).

- **No figure in place of a false one** (2026-12-29, #258, R12): just after a first reading, the report of a real product
  said 26 release entries against 0 the week before. The day of its creation stood for the day a work item entered its
  release. Set aside: a note beside the number, as a number is read first and told aloud; and leaving out the work items
  whose day is a bound, which gives 0, as false as 26.
- **The first good day is the one after the first refresh** (2026-12-29, #258, R12): a work item changed earlier on the day
  of the first refresh has a bound on that same day.

### Open questions

None.
