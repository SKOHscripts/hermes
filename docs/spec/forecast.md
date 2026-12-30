# Forecasting

_Role: the forecast: what "done" means for a projection, the team throughput, the weekly samples, the Monte Carlo
forecast in weeks, the order of versions, the remaining effort of a work item, the working days, and the readiness
of each release, with its projected end, its slip, its risk and its overlaps, shown on the page "Releases", and
the page of one release, with its figures, its burn-up and its go/no-go, the team flow, with the delivery time, the
bottlenecks and the stuck work items, shown on the page of work items, and the roadmap, with its overlaps,
its gaps and its overloads, shown on the page "Releases". Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/forecast/Forecast.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/forecast/Readiness.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/forecast/VersionDashboard.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/forecast/TeamFlow.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/forecast/Roadmap.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ReleasePages.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/TeamFlowPanel.kt`, and the readiness shown by
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/MilestonesPage.kt` and
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/BacklogPage.kt`. Tests: `ForecastTest.kt`,
`ForecastBudgetTest.kt`, `WorkingDaysTest.kt`, `ReadinessTest.kt`, `VersionDashboardTest.kt`, `TeamFlowTest.kt`, `RoadmapTest.kt`,
`MilestonesPageTest.kt`, `ReleasePageTest.kt`, `BacklogPageTest.kt`, `ProfileTest.kt`, `ConformanceReplayTest.kt`._

Status: the core of the forecast implemented on 2026-12-19 (#103), the working days taken from the shared module
on 2026-12-19 (#38), the readiness of the releases implemented on 2026-12-19 (#123), the dashboard of a version
on 2026-12-19 (#126), the team flow on 2026-12-19 (#129), the roadmap on 2026-12-19 (#131), the chance to be done
by the due date on 2026-12-24 (#204). The cells of a release in the order of the table of the milestones (a part
of R16, #245) implemented on 2026-12-25. The rank of a percentile and the mix of the generators taken from the shared
module `forecast` on 2026-12-27 (#277). One definition of an overlap for the table and the roadmap (R14, R26) on
2026-12-27 (#343). The days off of the example (a part of R16 and R17, #345) implemented on 2026-12-27, as are the
dashboard and the team flow of a profile that does not describe its workflow (parts of R17 and R24, #349) and the words
of the description of a milestone (a part of R17, #353), as are the releases that nothing compares (parts of R26 and
R28, #353, then #246), and the page of a release (R17, R35, R36, #246). The corrected dates beside these forecasts, and
where their figures come from (parts of R16 and R17), on 2026-12-29 (#220). The answer that the page of a release starts
with (a part of R17), on 2026-12-30 (#220), as are the risk read on the corrected dates (a part of R13) and what is done
and still open (a part of R17). A stuck work item judged by its state (R23, R24), on 2026-12-30 (#221).
Tickets: #18, #38, #103, #123, #126, #129, #131, #204, #220, #221, #245, #246, #277, #343, #345, #349, #353.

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

- **The product owner**, who reads the readiness of the releases on the page "Releases" (R16) and the
  what one release holds on its own page (R17, R35), and will read the rest on the pages of the next parts.
- **The weekly report** (`weekly-report.md`), which calls the same functions.

### Requirements

#### What is done

- **R1.** When HERMES decides whether a work item is done for a projection, it counts it done when it is closed, or
  when its workflow state is one of the profile's near-final states, compared without case. The day it became done
  is the day written in its closing date; for an open item in a near-final state, the day it entered that state. A
  closed item without a readable closing date, and an open near-final item whose entry day is unknown, are done and
  have no done day; the entry day is the one the cache recorded (`storage.md` R19). What remains of a set of items is every item that is not done, so it differs from what is open
  (FCS-12). A work item closed without being done (`product.md` R12) is in no set that this document measures.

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
- **R33.** When the forecast of R4 is asked the chance to end within a number of weeks, it counts the trials whose
  result is at most that number; a trial beyond the horizon (R6) is never one of them. The chance is that count over
  the trials run, as a whole percentage, rounded down: it says 100 % only when every trial ends in time, and it is
  85 % or more exactly when the P85 is at most that number of weeks, and so for each percentile. A forecast without
  a trial (R4) has no chance. With the same seed, a larger remaining effort never gives a higher chance, and a
  larger number of weeks never a lower one (R5).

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
- **R29.** When HERMES costs the workflow states of the profile on a day, the cost of a state, in days, is the
  median of the durations recorded for it (`storage.md` R20) when there are 3 or more; else the median age of
  the open work items in that state, the days since each entered it (`storage.md` R19), an entry after the day
  counting 0 and an item without entry day not counting; else the mean of the costs known in one of these two
  ways, 1 when no state has one. A state is matched without case. The median of an even number of values is the
  middle of the two central ones. The costs come with their source: "recorded", "ages" or "uniform" when every
  state got its cost the same way, "mixed" otherwise; a profile without workflow state has no cost (FCS-02).
- **R30.** When HERMES measures the scope growth, it takes the work items that bear a release and have the day
  they entered it (`storage.md` R19). A release starts on the start date of its milestone; one without a start date is
  left out, as on GitHub. An item that entered after the start was added; the others were there. The
  growth is the items added over the items that were there, all releases together: 0.5 when one was added for
  two that were there, and 0 when none was there (FCS-10).
- **R9.** When HERMES counts in working days, it asks the shared holidays module of the suite, compiled into
  `core` (`build.md`, decision 0011): a Saturday, a Sunday and a holiday are not working days; adding working days
  to a day gives the day itself for none or fewer; the working days between two days count those after the first
  up to the second, included (FCS-33). The holidays are the national ones of a country for the years asked, 8 fixed
  days and 3 that follow Easter for France, with the extra dates given, an unreadable one being skipped; without
  country and without extra date there is none (FCS-34).

#### The readiness of a release

- **R10.** When HERMES gives the readiness of the releases on a day, it lists every milestone it is given, even
  without a work item, and every release that only work items name, by due date, those without one last, then by
  title (FCS-16). For each release, from the work items that name it: how many are open and closed, and the closed
  share in whole percent; how many are done (R1) and how many remain; the open ones counted by workflow state, in
  the order of the workflow, each state said near-final or not, an item without a state left out; and the weighted
  progress in whole percent, the mean of 1 for a closed item, of the rank of its state, from 1, over the number of
  states plus 1 for an open one, and of 0 for an open item without a state. A release without item has 0
  everywhere. The due date is the milestone's, else the first one its items carry; the days remaining are the
  calendar days from the day to the due date, below 0 once it passed (FCS-03). A cached work item is read with the
  most advanced workflow state among its labels, its milestone and the due date it carries for it.
- **R11.** When a release has items remaining and the throughput is above 0, HERMES projects its end: the start
  point plus the remaining effort divided by the throughput, in weeks of 5 working days (R9), rounded to whole
  days. The start point is the later of the day and the start date of the milestone; the remaining effort is the
  number of items remaining, or, when costs are given for the workflow states, the sum of what remains of each
  (R8) (FCS-13). The slip is the calendar days from the due date to the projected end, below 0 when it is early,
  and exists only with a due date. Without item remaining or without throughput there is no projected end and no
  slip. A second projection, "with scope margin", is the same with the remaining effort multiplied by 1 plus a
  scope growth, 0.25 for 25 % (FCS-10). The throughput is the team's (R2), measured on every work item whatever
  the release and whatever a page filters (FCS-18).
- **R12.** When weekly samples are given and a release has items remaining, HERMES forecasts the weeks of its
  remaining effort (R4) and gives P50, P85 and P95 as dates: the start point of R11 plus 5 working days for each
  week, and the slip of the P85 date against the due date. A percentile without weeks, for want of a usable sample
  or of a trial (R4) or beyond the horizon (R6), has no date (FCS-14). A release of a product of several trackers has the
  counts of `product.md` R67 and the dates of its R33 to R36: the same trials, tracker by tracker, and the last one ends it.
- **R34.** When a release has a forecast (R12) and a due date, HERMES gives the chance that it is done by the due
  date: the chance of R33 within the largest number of weeks whose date, counted as in R12, is on or before the due
  date. A due date before the start point of R11 leaves no such number: the chance is 0 %. Without a due date, or
  without a trial (R4), there is no chance. The risk of R13 does not read it.
- **R13.** When HERMES rates the risk of a release, it takes the first rule that matches: "empty" without work
  item; "done" without open item; "overdue" when the due date is before the day; "at risk" when the due date is
  in under 7 days and items remain; with a slip (R11), "at risk" when it is above 0 and "ok" otherwise; "at risk"
  when items remain, the throughput is 0 and a due date exists; "ok" in every other case (FCS-15). When the page shows
  corrected dates of the release (`machine-learning.md` R64), the corrected median date takes the place of the projected
  end in the rule of the slip, as it is the one that the page of the release reads first (R17): "at risk" when it is
  after the due date or beyond the horizon (R6), "ok" otherwise.
- **R14.** When HERMES looks for versions that overlap, it takes the releases in the order of their versions (R7), two
  of the same version by due date, the one without last, and compares each with the next: when the projected end of
  one is after the start date declared for the next, both are flagged, the first as overlapping the next and the next
  as overlapped, with the calendar days between the two dates. A release without projected end, or followed by a
  release without start date, is not flagged; nor is one declared to start after the last day of the next, which is
  its due date or a later projected end, as a maintenance release that follows a later version. No date is ever moved
  (FCS-05).
- **R15.** When the profile has a `forecast` object, the working days of the projections skip its holidays: the
  national ones of `holidayCountry`, two capital letters that the shared module knows, and the days of
  `extraHolidays`, each `YYYY-MM-DD`, from the year before the day to two years after it. Without the object, or
  with an empty one, only the weekends are skipped. A country the shared module does not know makes the profile
  invalid: "forecast.holidayCountry: no holiday calendar for <code>" (FCS-04).
- **R16.** When `GET /milestones` is requested, the table of the page (`backlog.md` R15) holds one row per release of
  R10 on the current day, a release that only work items name included, without state, description or form, its cells in
  the order of `backlog.md` R15: the due date is followed by "(today)", "(in N days)" or "(N days ago)"; the progress is
  a bar named "Progress" with "N %" beside it and, under them, "N of M done"; then "Remaining"; "Projected end", the
  date of R11 followed by "(+N d)" for a slip above 0 and "(on time)" for another, and by ", from <date>" when the start
  point is after the day, or "undetermined" when items remain without a projected end; "Cautious date (P85)", the date
  of R12 with its slip written the same way; and "Risk", one of "empty", "done", "overdue", "at risk", "ok", followed by
  "overlaps <release> by N days" and "overlapped by <release> by N days" (R14), separated by " · " (FCS-17). Above the
  table, the first figure of the page (`backlog.md` R15) gives the team throughput and its measurement period (FCS-01):
  N named "work items a week, over the last 12 weeks", or the window of the profile (`settings.md` R8); or N named "work
  items a week, since the first one done", with "none in the last 12 weeks" in an amber chip; or "–" named "work items a
  week", with "no work item done yet: no end is projected" in an amber chip. N has one decimal, two under 1. Where the
  throughput is a sentence (R17, R24, `work-queues.md` R38), it says "Team throughput: N work items a week, over the
  last 12 weeks.", or "…, since the first work item done: none was done in the last 12 weeks.", or "Team throughput:
  undetermined, no work item has a done day yet. No end is projected.". When a cautious date is shown, a sentence under
  the figures says what it rests on: "Cautious dates: 10000 trials with the seed 1234, drawn from the last 26 weeks, N
  of them with work done.", followed under 4 such weeks by "Under 4 such weeks, they are not to be trusted." (R6). When the first work item
  of the tracker is younger than these weeks, by a whole week or more, a sentence gives its day: "The first work item dates from 2026-12-02: of the weeks counted
  here, those before it count as weeks without work done." It names no window, as the pace and the trials have each their own (R2, R3). When
  an end is projected and days off of the profile come from the example (`skeleton.md` R25), a last sentence names them:
  "The projected ends skip days off that come from the example profile: the public holidays of FR, 2026-05-15. Write
  yours on the page "Settings".". Under the cautious date stands
  "corrected: <day>", between the figures and the table what the correction rests on and, under the table, the folded
  panel "Where this comes from", as `machine-learning.md` R64 and R66 say. The title of a release leads to its page (R36). A date of
  the table starts with its day in the monospace (`application-theme.md` R12). The
  remaining count, the projected end and the sentences are completed as R32 says.
- **R32.** When the pages of R16 and R17 are shown, the readiness is computed with the costs of R29, from the
  durations the store recorded, and with the scope growth of R30, both over the whole cache. The scope growth is 0
  until the history of the tracker has been read once (`storage.md` R25), so neither the margin nor its sentence is
  shown before, nor ever for a tracker that gives no history. In the table of R16, after the remaining count comes
  "(≈ N units)", the remaining effort of R11 to one decimal, when it is not the count, and after the projected end
  comes "; with scope margin: <date>", the second projection of R11, when it is another day and the release has a start
  date: without one, nothing takes its place. The dashboard of R17
  writes the first beside the remaining count, "≈ N units", and the second as a sentence under its figures,
  "Projected end with scope margin: <date>.". After the throughput sentence, or under the figures of the page of the
  milestones (`backlog.md` R15), when the profile has workflow states, a sentence says what the effort rests on:
  "Remaining effort: an open work item weighs the share of the workflow still ahead of it, " followed, by the source
  of R29, by "each state costing the median of the durations recorded for it.", "each state costing the median age
  of its open work items, for want of 3 recorded durations a state.", "every state costing the same, for want of
  recorded durations." or "each state costing the median of its recorded durations from 3 of them, else the median
  age of its open work items, else the mean of the other states."; and, when the growth is above 0, "Scope growth: N
  %, the work items that entered a release after its start over those that were there. The ends "with scope margin"
  count it.", N a whole number. The weekly report (`weekly-report.md`) projects with the same costs and writes
  neither the units nor the margin.

#### The page of a release

- **R35.** When `GET /milestones/<title>` is requested, with the title of a release of R10, HERMES answers 200 with the
  page "<title> · HERMES", under "Releases" in the navigation (`application-theme.md` R4): the heading
  "Release <title>" with the project line and the last refresh and, beside them, "Refresh", which returns to this page
  (`work-queues.md` R25), "All releases", which leads to the page "Releases", and "Its work items", which leads to
  the page of work items filtered on the release, with every state (`backlog.md` R2); the notice; then its dashboard (R17).
  - The title is one part of the address, whatever its characters: that of "r&d/2.0" is `/milestones/r&d%2F2.0`.
  - In a product of several trackers, the address is `/milestones/<name>/<title>`, and the heading "Release <title> ·
    <name>": two trackers with a release of one title have a page each (`product.md` R4, R43). A tracker whose `parts`
    do not hold `releases` has no such page, and one whose `parts` do not hold `backlog` has no "Its work items"
    (`product.md` R48).
  - A title that names no release answers 404 with the heading, "Refresh", "All releases" and the sentence "HERMES
    knows no release of this name: it may have been renamed in the tracker, or a refresh may bring it.", in whose place
    stands that of `storage.md` R29 while HERMES reads the project for the first time. In a product of several trackers,
    an address without the name of a tracker answers the same.
  - The page asks for the right of the page "Releases" (`roles-permissions.md` R10), and a view shared by a link has
    it (`exports-and-sharing.md` R11).
- **R36.** When a page names a release of the cache, its name leads to the page of that release (R35), that of its
  tracker: its title in the table of "Releases" (`backlog.md` R15), in the table of the roadmap and in "Rebalancing"
  (R28); in the capacity panel and in the view by release of "To do" (`work-queues.md` R38, R39); in the two tables of
  the weekly report that name one (`weekly-report.md` R8, R10); on a line of an open work item, in the report of a
  theme (`themes.md` R9); in the tip that proposes a release note (`feature-guide.md` R16); and the target version of
  a request in the table of "Links" (`links.md` R3), when a release has that title or the one that the convention of
  the dependencies gives it (`dependencies.md` R11). The name is a plain text for whoever may not read the page; for
  a tracker whose `parts` do not hold `releases`, the name stays what it was without this page. A copy to
  paste in a mail keeps the name without its link (`work-queues.md` R33): an address of HERMES opens for nobody else.
- **R17.** When the page of a release is shown (R35), it holds, on the current day and over the whole release whatever
  another page filters (FCS-07): under the title, a line in the secondary colour: the risk in its chip, with the
  overlaps of R16, "starts on <start date>" when the milestone has one, "due on <due date>" with the days as in R16, or
  "no due date", and "Open in the tracker" linked to the address of the milestone; the words of its description, without
  the marks of their Markdown; and a card of its figures on the current day (`application-theme.md` R11, FCS-20). Under
  it come the insights, the folded panels, the open work items by state (FCS-24), the burn-up and the go/no-go. The
  milestone comes from the cache, which a refresh fills with the work items: nothing is read from the tracker to show
  the dashboard (FCS-37).
  - The card starts with the answer of the page, larger than the rest. It reads one kind of dates, the first that the
    release has: the corrected ones (`machine-learning.md` R64), those of the trials (R12), the projected end (R11).
    "Probably done around <P50>, and by <P85> to be cautious.", "Probably done around <P50>; the cautious date is more
    than 10 years away." or "No date within 10 years at this pace."; and with the projected end alone, "Around <day> at
    the average pace of the team, but nothing was done in the last 26 weeks: there is no cautious date.", or "…, but the
    last 26 weeks say more than 10 years.".
  - With a due date, it goes on: "Its due date, <day>, passed N days ago.", else the chance of the same kind, "N %
    chance to be done by its due date, <day>.", else, without one, "That is N days after its due date, <day>." or "That
    holds its due date, <day>.".
  - "This release has no work item yet: there is no date to give.", "Nothing remains to do in this release." and "No
    date yet: HERMES needs a work item done to measure the pace of the team." take its place when there is no end.
  - When the trials give a P50 and fewer than 4 of their weeks had work done, "Fewer than 4 of the last 26 weeks had
    work done: do not trust these dates yet." stands under it.
  - Then the figures, under the words "Today, at the pace of the team": "progress", the percentage of R10, with "<done>
    of <total> done", followed by ", N of them still open" for those that are done without being closed (R1), which the
    burn-up (R19) and the go/no-go (R20) of the same page count as open; "work items remaining" ("work item
    remaining" for one), with "≈ N units" when the effort is not the count (R32); "projected end", the day of R11, or a
    dash, with "undetermined" when items remain; "cautious date (P85)", the day of R12, or a dash; and, when the release has one, "chance to be done by <due date>", the percentage
    of R34. A day that has a slip is followed by "+N d" in an amber chip when it is late, by "on time" otherwise. A
    second row gives the corrected dates and chance (`machine-learning.md` R64, R65).
  - Under the figures, after a separator and in the secondary colour: what the correction rests on
    (`machine-learning.md` R64); "Chance to be done by a date:" followed by "50 %", "85 %" and "95 %" each with its date
    of R12, those that have one; "The projection starts on <date>, the start date of the milestone." when the start
    point of R11 is after the day; and the sentence of R32 on the scope margin. Then, folded under "How these figures
    are computed", the sentence of the team throughput (R16) and those of R32; when a cautious date is shown, the
    sentence of R16 on the trials, which starts here with "Chances and cautious date:"; the sentence of R16 on a first work item that is young; and the sentence of R16 on the
    days off of the example.
  - Under the card stand the block of the insights that the release holds (`insights.md` R3), then the folded panels "By
    when, really?", "What if" and "Where this comes from" (`machine-learning.md` R48, R49, R66).
  - Then "Open work items by state", one row per workflow state that has open items (R10), a near-final one marked
    "(near-final)", with its count and its share of the open items as a bar and a whole percentage, or "No open work
    item has a workflow state."; "Burn-up", the chart of R19 drawn from the series of R31, or "No work item of this
    release has a creation date: no burn-up." when the series is empty; and, when the profile names the workflow states
    and the headings of the blocked-by section, "Go / no-go" (R20).
- **R18.** When HERMES rebuilds the burn-up of a release on a day, it gives one point a day from the earliest
  creation day of its work items to that day: the items created by that day, counted as delivered from the day
  they were closed and as open before, the scope being their sum. A work item without creation date is in no
  point, and without any there is no series. Over more than a given number of points, 120 by default, it keeps
  one day in every span ÷ points, rounded down, and always ends on the day (FCS-21).
- **R19.** When HERMES draws the burn-up of a series, the chart ends on the latest of the day, the due date,
  the projected end and the P50 and P85 dates, and starts 365 days before that date, or 90 days before the day when
  that is earlier: it always holds the day and the pace of the last weeks. A point of the series before the window is
  cut, and
  the lines start at the left edge from the last of them. The chart holds the scope line and the delivered line,
  scaled to the largest scope, at least 1; the first day of each month of the window, and of one month in n, from the
  first, when the window is longer than
  365 days, n being its days divided by 365, rounded up; the place of the due date;
  and, while open items remain at the last point, a projection line from the last delivered point to the scope
  at the projected end, and one such line to the P50 date and one to the P85 date. Every place is given to one
  decimal, from the left and from the top, on a width of 100 and a height of 36 by default. An empty series has
  no chart (FCS-22). On the page the lines differ by their stroke, thin for the scope, thick for what is
  delivered, dashed for the projection, dotted for the forecast, and a sentence under the chart says the window,
  the last scope and delivered counts, and each date drawn.
- **R31.** When HERMES gives the burn-up series of a release, it takes the snapshots the refreshes recorded for it
  (`storage.md` R23), the closed items of a snapshot being what is delivered: the series is the rebuilt points of
  R18 before the day of the first snapshot, then the snapshots, which also see the items that entered or left the
  release. Without snapshot it is the rebuilt points (FCS-21).
- **R20.** When HERMES gives the go/no-go of a release, it runs six checks, in this order, and says "GO" when all
  pass and "NO GO" otherwise (FCS-23): every work item of the release is closed, else the number still open;
  every open must-have item is closed, else their numbers; no open item is blocked, by a work item of its
  blocked-by section that is open in the project or by any request the section lists, a lifted one included,
  else their numbers; the open items are all in a near-final state, else the number upstream; the release has a
  due date; the projected end does not slip (R11), else the days of the slip. A list of numbers holds the first
  six. A must-have item bears the label `workQueues.importance.mustHave` of the profile, without case; without
  that key no item is one. A work item of another project blocks until it is closed, and one that nobody knows does
  (`product.md` R18).
  - Under the checks, the page says what HERMES sees beside them: when an insight says that this release holds too much, or
    else that a release of the product made of it does, "Beside these checks, HERMES sees:", this fact and the link "What
    HERMES sees" (`insights.md` R3). It is no check: the answer stays the same. The line is absent where the block of the
    insights would not show this one: in a shared view, without the right to read the work items, once it is put aside, and
    when `insights.perPage` is 0.

#### The team flow

- **R21.** When HERMES measures the delivery time of a team, it takes the closed work items that have a creation
  and a closing instant, the second not before the first, and counts for each the days between the two, hours
  included. The delivery time is the value under which a target share of them falls, 85 % by default: the value
  at the rank (n − 1) × share of the sorted days, between two of them in proportion. It comes to one decimal with
  the median, the size of the sample, and, for a horizon in days, the whole percentage delivered within it.
  Without such an item there is no time, no median and no percentage (FCS-25).
- **R22.** When HERMES looks for the bottlenecks of a list of work items on a day, it gives, for each workflow
  state of the profile, in their order, that holds open items with the day they entered it: their count, the
  median and the largest of their ages in days, the number of the oldest, the first of them on a tie, and whether
  the state is near-final. The states whose median is the highest, above 0, are tagged as the bottleneck. A
  closed item, an item without state or without that day is in no row (FCS-26).
- **R23.** When HERMES lists the stuck work items on a day, it takes the open items in a workflow state that is not
  near-final, with their age in days since they entered it, or since their creation when that day is not known; an item
  with neither is left out. It gives the count of each level over them all, their total, and the list: the furthest level first,
  then the oldest, 20 by default (`settings.md` R8). It corrects FCS-27: the reference compares with statistics that carry no 85th
  percentile, so that level never shows there.
  - **An age is judged by the state**, beside the other stays in it. After the day by which 90 % of them are over it is "unusually long",
    else after that by which 85 % are over "beyond the 85th percentile", else after that by which half are over "beyond the median",
    else "within bounds". An age equal to a threshold is not above it.
  - **The past stays in a state** are those of 1 day or more that ended over the last 550 days, the state being read without
    case: those of the work items that left it for another state or for none (`storage.md` R20), and those of the closed work items that
    still bear it, from the day they entered it to their closing. A work item closed without being done has none
    (`product.md` R12).
  - **The stays that go on count too**, those of the open work items whose day of entry is known, at their age of the day: such a stay lasts at
    least that long. The day by which a share of the stays are over is the first one at which the survival curve of the shared module
    (`Survival`, SKOHscripts/wip) leaves no more than the rest. When more than one stay in 10 is not over yet and the curve does not come
    down to 10 %, there is no such day: nothing is "unusually long" in this state, and the pages say why.
  - **With fewer than 20 past stays**, or without the day the item entered its state, the age is compared with the delivery time
    (R21): above its 85th percentile it is "beyond the 85th percentile", else above its median "beyond the median", else "within
    bounds"; without a delivery time every item is within bounds.
  - **The form of an open work item** (`backlog.md` R8) says the same of its state, near-final or not, from 20 past stays on, under its title:
    "<state> for <n> days: <level>. 9 stays in 10 in this state are over by day <d>, half of them by day <m>
    (<k> past stays, <o> still going on).", or, without a day for 9 in 10, "More than one stay in 10 in this state is not over yet: no usual end
    here (<k> past stays, <o> still going on)." after the level.
  - This is a count: it is the same with learning on or off.
- **R24.** When the page of work items is shown with a cache that is not empty, a folded panel "Team flow" stands
  among the panels above the filters (`backlog.md` R1), a folded panel of the theme (`application-theme.md` R11)
  whose line says "throughput, delivery time, where the work waits" (FCS-08). It holds the sentence on the team
  throughput of R16; "Delivery time: 85 % of the closed work items were delivered within <n> days (median <m> days,
  over <k> work items).", absent without a sample; and, when the profile names workflow states, the bottlenecks of
  the listed work items (R22) as a table of state, a near-final one marked and the bottleneck tagged, count, median
  age, oldest age and oldest work item, linked, or "Bottlenecks: no open work item listed below has the day it
  entered its state, tracking has not started yet."; and the stuck work items of the whole cache (R23): their counts
  by level and what they are compared with, "The first <n> of <total> are listed, the least usual ones first." when some are not, and a table of work
  item, linked, state, milestone, age and level, or "Stuck work items: no open work item is in an upstream state.". Beside a
  level stands what it was compared with: "9 stays in 10 are over by day <d> (<k> past stays)", "more than one stay in 10 is not over yet: no usual end
  here (<k> past stays)", or "of the delivery time". On a phone the
  item, its age and its level keep their columns, as do the state and its median age in the bottlenecks, and the rest folds (`application-theme.md` R16). With learning
  on, the table gains the two days when each will probably have left its state, and says under it what they were worth, or why
  they are not there (`machine-learning.md` R20).
  The day an item entered its state is the one the cache recorded (`storage.md` R19).

#### The roadmap

- **R25.** When HERMES places the releases on the roadmap on a day, it keeps those that have a start date or a
  due date and are not empty (R13). A release starts on its start date; without one, on that day, or on its due
  date when it is past. It ends on its due date; without one, on its start. The releases are sorted by start,
  then by end, and each names the next. The axis they share goes from the earliest to the latest of that day,
  the starts, the ends and the projected ends, with a tick on each first day of a month in it, its two ends
  included, and a day is placed on it as a share of its length, from 0 to 100, to two decimals; an axis of one
  day places everything at 0. Without a release to place there is no roadmap (FCS-28).
- **R26.** When the roadmap names the releases that overlap, they are those of R14, with the same days: the table and
  the roadmap have one definition of an overlap. When two consecutive releases of the roadmap are compared, the next
  one declared to start after the last day of the first, which is its due date or a later projected end (R11), is a
  gap, of the days between the two, with its two dates; starting on that day is not one. A release without due date
  and without projected end, or followed by a release without start date, leaves no gap: the dates that the roadmap
  assumes (R25) are compared with nothing. So two releases never both overlap and leave a gap (FCS-30). When several
  releases follow one another, in the order of R14 for the overlaps and of the roadmap for the gaps, and none after the
  first declares its start, as those of GitHub, nothing is compared, and HERMES says neither that there is an overlap or
  a gap nor that there is none. Nor does it say that no release overlaps when work remains and no end could be
  compared with a start: without a team throughput, while start dates are declared and work remains, no end is
  projected and no overlap is found, and HERMES says that it cannot tell. A release spills over when its projected end (R11) is after its due date.
- **R27.** When a release of the roadmap has a due date after its start, the capacity of its window is the
  throughput × the working days from the start, excluded, to the due date, included (R9) ÷ 5, the past part of
  the window included, given as a whole number. The release is overloaded when what remains of it (R10) exceeds
  that capacity, by an excess of their difference, rounded, at least 0; without such a window it has no
  capacity, is not overloaded and has no excess (FCS-31).
- **R28.** When the page "Releases" lists releases, a folded panel "Roadmap" follows their table (FCS-09,
  `application-theme.md` R11). Its line says "no release has a start date or a due date" without a roadmap, and
  otherwise "N releases, from <start> to <end>" ("1 release"), the two ends of the axis, followed by " · N overloaded"
  when releases are, then " · N overdue" and " · N at risk", the risks that the table "Releases" gives them (R13): "overdue" is said of a release whose
  due date has passed with work left, everywhere in HERMES, and never of one that a later projected end threatens. Unfolded, without a roadmap it says "No release that has work items has a start
  date or a due date: give one a date to place it on the roadmap." (FCS-32, whose throughput is the sentence of R16).
  Otherwise it holds a sentence with the two ends of the axis, the reading of a bar and the current day; a table of
  the placed releases: the title, which leads to the page of the release (R36), the start
  and the end, followed by "(assumed)" when the release does not declare it, the bar, the progress and the load;
  "Overlaps" and "Gaps" (R26), the first a list of "The projected end of <release> is N days after the start of <next
  release>." in the order of the versions, or "By the projected ends, no release is still running at the start of the
  next version.", the second a list of "Between <release> and <next release>: N days, from <day> to <day>.", or "No
  gap.", and under either, when nothing was compared (R26), "HERMES cannot tell: no release has a start date to compare
  with the end of the one before it.", or, under "Overlaps" when start dates are declared but no team throughput
  projects an end, "HERMES cannot tell: without a team throughput, no end is projected to compare with the next start
  date."; and "Rebalancing".
  A bar is a box from the start to the end, filled as far as the progress, with the month
  ticks, a line on the current day and, for a release that spills over, a dashed line from the due date to the projected end; its
  label says the release, its dates, its progress and that projected end (FCS-29). The load reads "remaining <n>",
  then "window capacity <c>" when there is one, after "overloaded +<excess>" for an excess above 0, else "spills to
  <projected end>" for a release that spills over; that first part is a chip, and the bar takes its colour (`application-theme.md`
  R8). "Rebalancing" gives the rule of R27 and a table of the releases whose excess is above 0: title, remaining,
  window capacity, excess, and "Carry about <excess> work items over to <next release>", linked to the inventory of
  that release, or "Move the due date or add capacity: no later release is placed." for the last one; or "No release
  is overloaded." (FCS-31).

### Business rules and data

- **Item of the flow.** What these functions read of a work item: its number, whether it is open, its closing
  date, its workflow state as the profile names it, and the day it entered that state. Dates are the tracker's ISO
  8601 texts; the day of a date is the day written in it, its first ten characters, with no time-zone conversion.
  A text that is not a real day is no day.
- **Near-final states and workflow states**: `dependencies.nearFinalStates` and `dependencies.workflowStates` of
  the profile, in the order of the workflow (`dependencies.md`).
- **Defaults**: throughput window 12 weeks; sample window 26 weeks; 10,000 trials; seed 1234; horizon 520 weeks
  (10 years); reliability floor 4 active weeks. The two windows are keys of the profile, 12 and 26 without them
  (`settings.md` R8); the number of trials, the horizon and the floor are constants.
- **Rank of a percentile**: `ceil(p × n / 100)`, at least 1 and at most n, computed on whole numbers. With 10,000
  trials: the 5,000th, the 8,500th and the 9,500th results.
- **Generator of a trial**: `kotlin.random.Random`, seeded with the SplitMix64 mix of the seed plus the trial
  number (from 1) times the 64-bit golden-ratio constant. The same algorithm on every Kotlin target.
- **Shared calculations**: the rank, the mix and its constant are those of the module `forecast` of the suite, compiled
  into `core` (`build.md`, #277).
- **Parity.** The fixtures `weeklyThroughputSamples`, `teamThroughput`, `monteCarloForecast`, `versionOrder`,
  `remainingEffort`, `releaseReadiness`, `versionOverlaps`, `burnReconstruction`, `burnupChart`, `goNoGo`,
  `serviceLevelExpectation`, `stateBottlenecks`, `agingWork` and `releaseRoadmap` of
  `conformance/fixtures/forecast/` are replayed
  (`ConformanceReplayTest.kt`), with the five calendar fixtures of R9: the drawn cases of the forecast within the
  week of tolerance each case gives, every other case exactly, numbers compared as numbers to 9 decimals
  (`conformance.md` R6). The replay of `releaseReadiness` writes the throughput and the remaining effort to one
  decimal, as the fixture does, and reads the description, the address and the state of a release back from its
  input.
- **Rounding**: a percentage and a number of working days are rounded to the nearest whole number, a half going to
  the even one, as the reference does.
- **Profile keys** (R2, R3, R15):

  | Key | Type | Required | Meaning |
  |---|---|---|---|
  | `forecast` | object | no | the settings of the projections |
  | `forecast.holidayCountry` | string, two capital letters | no | the country whose national holidays are skipped; none without it |
  | `forecast.extraHolidays` | list of strings `YYYY-MM-DD` | no | the days the team does not work, added to them |
  | `forecast.throughputWeeks`, `forecast.sampleWeeks` | whole number, 2 to 520 | no | the windows of the throughput and of the samples (`settings.md` R8) |


### Errors and edge cases

- A window of 0 week or less or a day that is not one (R2, R3), or a negative sample (R4): a programming error, refused with an
  `IllegalArgumentException`; no user can type one before the settings slice, which will bound them.
- Samples that are all 0 with work remaining: no forecast (R4), never an endless loop.
- Sparse samples and a large remainder, further than 520 weeks: beyond the horizon (R6), in bounded time.
- A due date further than 520 weeks after the start point: the chance counts every trial that is not beyond the
  horizon (R33, R34), and no date is looked for after the horizon.
- A done day after the day of the measure, from a clock ahead or a tracker in another time zone: counted by the
  window of R2, ignored by the samples of R3, as in the reference.
- A workflow state written in another case than the profile's: read as that state (R1, R8, R10).
- A start date or a due date that is not a real day: no date (R10, R11). An extra holiday that is written as a
  day and is not one, such as a 31 April: skipped (R9).
- A profile without workflow states, the `dependencies` object being optional: no item has a state, so nothing is
  near-final, the progress counts the closed items only and the table of states is empty (R10).
- A work item whose milestone the cache does not hold, such as the milestone of a parent group: its release is
  listed from the item alone (R10, R16).
- A release without due date: no slip, and its risk is "ok" unless it is empty or done (R13).
- A milestone that is closed while items remain: rated like the others; the page lists it after the open ones.
- A work item closed without a closing date: open in every point of the burn-up (R18). A creation date after the
  day, from a clock ahead: one point, on the earliest creation day.
- A blocker that the project does not hold, or that is closed: it blocks nothing (R20).
- A profile without `dependencies.workflowStates` or without `dependencies.headings`: the dashboard has no go/no-go, as
  nothing says what a state or a blocked-by section is (R17).

### Non-functional requirements

- **Performance**: the forecast of R4 with 10,000 trials and 500 remaining items answers in under 1 s on the JVM
  (the budget of `CLAUDE.md`). A caller on a server runs it off the request thread, on `Dispatchers.Default`: the
  page of R16 does, once per release with items remaining.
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
- R33: the chance of constant samples, 0 % a week short and 100 % in time; of a known law; the same twice; never
  higher with more work, never lower with more weeks; 85 % or more exactly when the P85 is in time; a trial beyond
  the horizon never in time; no chance without a trial or when none is asked
  (`ForecastTest.kt::givesTheChanceToEndInTime`).
- R7: numbers as numbers, a prefix first, no number last, ties in their order (`ForecastTest.kt::ordersVersions`).
- R9: a working day, a weekend day and a holiday, days added over a weekend, days counted between two days, the
  holidays of France for a year with an extra date (`WorkingDaysTest.kt::takesTheWorkingDaysFromTheSharedModule`);
  the five calendar fixtures, `isWorkingDay`, `addWorkingDays`, `workingDaysBetween`, `easterSunday` and
  `holidayCalendar`, replayed on the shared module (the replay of `conformance.md`).
- R10: the releases listed and their order, the counts, the two percentages, the open items by state, the due
  date from the milestone and from the items, the days remaining, a date that is not one
  (`ReadinessTest.kt::listsTheReleases`); a cached work item read with its state, its milestone and its due date
  (`ReadinessTest.kt::readsTheCacheAsFlowItems`).
- R11: the projected end and its slip, the half rounded to the even number, a start in the future and in the past,
  a holiday, the state costs, the scope margin, no throughput, nothing remaining
  (`ReadinessTest.kt::projectsTheEnd`).
- R12: the three dates from constant samples, the P85 slip, a start in the future, and no date without samples,
  without a usable one, without trial or without item remaining (`ReadinessTest.kt::datesTheForecast`).
- R34: the chance by the due date against the trials counted by hand, 85 % or more exactly when the cautious date is
  not after the due date, 0 % for a due date before the start point, a due date beyond the horizon, and no chance
  without a due date, without samples or without item remaining
  (`ReadinessTest.kt::givesTheChanceToBeDoneByTheDueDate`).
- R13: each rule, in order, with the 7th day and the open items that are all near-final
  (`ReadinessTest.kt::ratesTheRisk`); with corrected dates, a median after the due date, on it, before it and beyond the
  horizon, a chance under 50 % exactly when at risk, and the rules that it leaves alone
  (`ScenarioTest.kt::ratesTheRiskByTheCorrectedMedian`); the same word on every page and in the line of the roadmap, and that of the pace on a shared
  view and without a record (`CorrectedDatesPageTest.kt::everyPageRatesTheRiskAsThePageOfTheReleaseReads`).
- R14: an overlap flagged on both releases, the order of the versions, two releases of the same version, an end on
  the start day, the missing dates, and a maintenance release that starts before and after the last day of the later
  version (`ReadinessTest.kt::flagsOverlaps`).
- R15: the two keys, an empty object, an unknown country, a country and a day badly written, an unknown key
  (`ProfileTest.kt::readsTheForecastSettings`).
- R16: the two sentences, what is done under the bar, the row of a release at risk that overlaps the next, of one
  projected from its start with a holiday of the profile skipped, of an empty one, of one that only an item names, of
  a done one; the undetermined throughput and the one measured since the first work item done
  (`MilestonesPageTest.kt::showsTheReadiness`); the days off of the example named with the projected ends, not without
  one nor once they are replaced (`MilestonesPageTest.kt::saysThatTheDaysOffComeFromTheExample`); the first work item of a young
  tracker, and no word of it for an older one (`MilestonesPageTest.kt::saysSinceWhenThePaceIsCounted`).
- R10 to R14: the fixtures `releaseReadiness` and `versionOverlaps`, replayed (the replay of `conformance.md`).
- R35: the page of a release, its heading, its three ways out, a title with "&" and "/", the 404 of an unknown title
  and of a first reading, the refresh that returns to it (`ReleasePageTest.kt::answersOnePageForARelease`); one page
  for each tracker (`ProductPagesTest.kt::hasOnePageForEachTracker`); the shared view and the role without the right
  (`SharePagesTest.kt::opensToTheViewThatReadsTheMilestones`).
- R36: the name of a release leads to its page from each place, without link in a copy and for who may not read
  it (`ReleasePageTest.kt::leadsToTheReleaseFromEveryPage`), nor for a role without the right
  (`SharePagesTest.kt::opensToTheViewThatReadsTheMilestones`).
- R17: the dashboard of a release with the line under its title, its figures, their slips and its chance, the dates
  of the trials and the sentences under them, its states, its chart and its failed checks; the same figures under
  a filter of another page; a release without work item, with its dashes (`ReleasePageTest.kt::showsTheDashboardOfAVersion`); a profile without `dependencies`, with empty
  ones, without workflow states or without heading, and the projected end that nothing gives
  (`ReleasePageTest.kt::showsTheDashboardWithoutWorkflow`); the answer, in each of its cases
  (`ReleasePageTest.kt::startsWithTheAnswer`, `CorrectedDatesPageTest.kt::answersFromTheCorrectedDates`); the days off of the example
  (`MilestonesPageTest.kt::saysThatTheDaysOffComeFromTheExample`). The corrected figures of R16 and R17 have their
  tests in `machine-learning.md` (R64 to R66).
- R18: a point a day, an item without creation date, a long history sampled, a release born on the day, no
  series (`VersionDashboardTest.kt::rebuildsTheBurnUp`).
- R19: a forecast years away, with today, the last weeks and fewer months
  (`VersionDashboardTest.kt::keepsTodayInTheWindowOfAFarForecast`); the window and its right edge, the two lines, the
  projection, the forecast lines, the months and the due
  date, the history cut, nothing remaining, no series, a release without scope
  (`VersionDashboardTest.kt::drawsTheBurnUp`).
- R20: every check passing, an early end, each failed check with its count or its six numbers, the blockers that
  block nothing (`VersionDashboardTest.kt::checksTheGoNoGo`); a cached work item read with its state, its must-have
  label and every listed blocker (`VersionDashboardTest.kt::readsTheCacheForTheGoNoGo`); what HERMES sees beside the
  checks, by the test of `insights.md` R3.
- R18 to R20: the fixtures `burnReconstruction`, `burnupChart` and `goNoGo`, replayed.
- R21: the days with their hours, an instant with an offset, the items left out, the percentile between two
  values, the horizon, another target, one item, the half to the even digit, no sample
  (`TeamFlowTest.kt::measuresTheDeliveryTime`).
- R22: the rows in the order of the workflow, a state named in another case, the items left out, the bottleneck,
  two equal medians, ages of 0, no row (`TeamFlowTest.kt::findsTheBottlenecks`).
- R23: the ages from the entry day and from the creation, the items left out, the levels beside the delivery time, an age equal to
  a threshold, the number listed, one threshold, none (`TeamFlowTest.kt::ratesTheStuckItems`); the past stays that count, 19
  and 20 of them, the four levels, an entry day that is not known, a young one listed before an older one within bounds
  (`TeamFlowTest.kt::judgesAnAgeByItsState`); the stays that go on, those of today and of an unknown day, too many of them for one day or for
  all (`TeamFlowTest.kt::countsTheStaysThatGoOn`); the form, with learning on and off, and the list, with a usual end and without
  (`RemainingTimesTest.kt::comparesTheAgeWithThePastStays`).
- R24: with learning on, the two days of the stuck items, by the tests of `machine-learning.md` R20.
- R24: the panel with its sentences and the table of stuck items, the same under a filter, no delivery time, no
  upstream item (`BacklogPageTest.kt::showsTheTeamFlow`); a profile without `dependencies`, and one that names no state
  (`BacklogPageTest.kt::showsTheTeamFlowWithoutWorkflow`).
- R21 to R23: the fixtures `serviceLevelExpectation`, `stateBottlenecks` and `agingWork`, replayed.
- R25: the releases left out, the three ways a start is set, the order, the next release, the axis, its months,
  the place of a day, a projected end on the axis, an axis of one day, nothing placed
  (`RoadmapTest.kt::placesTheReleases`).
- R26: a gap after the due date and one after a later projected end, two releases that touch, a start and an end that
  the roadmap assumes, a late projection (`RoadmapTest.kt::findsTheGaps`); no gap between two releases that overlap,
  whatever their dates (`RoadmapTest.kt::neverLeavesAGapInAnOverlap`); the table and the roadmap naming the same
  overlaps with the same days, where the pace of the team joins two releases that the plan keeps apart, where it keeps
  apart two that the plan joins, without a start date or with that of the first release alone, and with a maintenance
  release after a later version (`MilestonesPageTest.kt::agreesOnWhatOverlaps`); start dates that no throughput compares, and finished releases
  (`MilestonesPageTest.kt::saysWhenNoPaceComparesTheStarts`); releases that nothing compares, in the
  order of the versions, and one alone (`ReadinessTest.kt::saysWhenNothingCompares`).
- R27: the capacity with a holiday, an overload and its excess, a window of one day, no throughput, nothing
  remaining (`RoadmapTest.kt::measuresTheOverload`).
- R28: the section with its sentence, its table, its bars, its overlaps and gaps; an overload with its
  suggestions; an excess under half a work item; no dated release; no release
  (`MilestonesPageTest.kt::showsTheRoadmap`).
- R25 to R27: the fixture `releaseRoadmap`, replayed.
- R29: the three ways a state gets its cost, the median between two values, the items left out of the ages, an
  entry after the day, two durations only, every source, a profile without state
  (`ReadinessTest.kt::costsTheStates`).
- R30: a release with a start date and its start day, releases without one and a release without milestone, which
  count for nothing, the items left out, nothing there at a start, no entry day, no item (`ReadinessTest.kt::measuresTheScopeGrowth`).
- R31: the rebuilt points cut at the first snapshot, no snapshot, no rebuilt point
  (`VersionDashboardTest.kt::joinsTheSnapshots`); the dashboard after two refreshes counts an item that has no
  creation date (`ReleasePageTest.kt::showsWhatTheRefreshesRecorded`).
- R32: the dashboard with recorded durations, ages and means, its units, its sentence, and the scope growth and the
  end with its margin, absent before a first reading of the history and shown after it
  (`ReleasePageTest.kt::showsWhatTheRefreshesRecorded`), and gone, the growth and the end, without a start date (the same
  test, and `ReadinessTest.kt::projectsTheEnd` for the end); the units and the sentence of equal
  costs on the page "Releases", by the test of R16.
- R8: no state, an unknown state, the first, a middle and the last state, costs at 0, a missing cost, a cost
  outside the workflow (`ForecastTest.kt::weighsTheRemainingEffort`).

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part or the slice named here.

- **Reading the history of the tracker**, which corrects the days the items entered their release and their
  state and rebuilds the durations: `storage.md` R24 to R26. Until it is read, the entry days are those the
  refreshes saw, the creation day at first sight (`storage.md` R19), so the scope growth of R30 counts an item
  created after the start of its release as added; the line of `storage.md` R26 says so on the page.
- **The shared view** (FCS-36), the roadmap included (a part of FCS-32): `exports-and-sharing.md` R11.

## 2. Technical solution

### Design

- **`core`** (commonMain, `forecast/Forecast.kt`), pure functions over `FlowItem`:
  - `isDone` and `doneDay` (R1), on the day arithmetic of the planner (`epochDay` of `queues/WorkQueues.kt`);
  - `teamThroughput` (R2) and `weeklyThroughputSamples` (R3);
  - `monteCarloForecast` (R4 to R6): the trials fill an `IntArray`, sorted once; `ForecastRandom` of the shared module
    gives the mix and its constant, `Percentiles.rank` the rank;
  - `versionOrder` (R7), a stable sort on the numbers of each title;
  - `remainingEffort` (R8).
- **`core`** (commonMain, `forecast/Readiness.kt`), on the dates of kotlinx-datetime and the `Workdays` of the
  shared module (R9):
  - `flowItems` reads the cached work items (R10), with `workflowState` of `queues/PlanItems.kt`, shared with the
    planner;
  - `releaseReadiness` (R10 to R13) groups the items by release and gives one `Readiness` each;
  - `stateCosts` (R29), with the `percentile` of `TeamFlow.kt` for its medians, and `scopeGrowth` (R30);
  - `versionOverlaps` (R14), on `VERSION_ORDER`, the comparator of R7, and `nothingToCompare` (R26).
- **`core`** (`profile/Profile.kt`): `ForecastSettings` and its rules; `parseProfile` asks `PublicHolidays` whether
  the country is known (R15).
- **`app`** (`MilestonesPage.kt`): the page reads the work items and the milestones of the cache, measures the
  throughput and the samples on all of them, takes the holidays of the profile around the day
  (`Workdays.holidaysFor`) and renders the table (R16). `milestonesPage` takes the day as a function, the system's
  by default, so that a test fixes it.
- **`core`** (commonMain, `forecast/VersionDashboard.kt`): `reconstructBurn` (R18), `burnSeries` (R31),
  `burnupChart` (R19), `gateItems` and `goNoGo` (R20), pure functions.
- **`app`** (`ReleasePages.kt`): what the two pages share, `releases`, which computes the readiness of every
  release with the costs and the scope growth, from the durations the page read in the store (R32), the
  sentences on the throughput, the effort and the growth, and the texts of a row, `remainingText` and
  `projectedWithMargin` among them (R16, R32); and the dashboard, `versionDashboard`,
  which computes it and renders its section, the chart as an inline SVG without script (R17). `ReleasePage.kt` calls it.
  `Releases.corrected` gives the corrected dates of a row from the same samples and holidays, and `OriginPanel.kt` writes
  them (`machine-learning.md` § The corrected dates, as built).
- **`core`** (commonMain, `forecast/TeamFlow.kt`): `deliveryTime` (R21), `stateBottlenecks` (R22), `usualStays` and
  `stuckItems` (R23), pure functions.
- **`app`** (`TeamFlowPanel.kt`): `teamFlow`, which computes the panel, the bottlenecks over the listed items and
  the rest over the cache, and renders it (R24); `BacklogPage.kt` calls it at each display. `stayText` is the sentence of the form
  (R23), which `BacklogEdit.kt` calls.
- **`core`** (commonMain, `forecast/Roadmap.kt`): `releaseRoadmap` (R25 to R27), a pure function, and
  `Roadmap.place`, the place of a day on the axis. The last day of a release, for its gap and for R14, is
  `ReleaseSpan.lastDay`.
- **`app`** (`ReleasePages.kt`): `releases` computes the roadmap with the readiness, from the same throughput and
  holidays, and `roadmap` renders the section, each bar an inline SVG without script (R28), with the overlaps that the
  table shows (R26). `MilestonesPage.kt` calls it under the table of the releases.
- Nothing in `storage` or `providers`: no migration.

### Data model and migrations

None.

### Interfaces

| Function | Arguments | Result |
|---|---|---|
| `isDone(item, nearFinalStates)` | a `FlowItem`, the near-final states | whether it is done (R1) |
| `doneDay(item, nearFinalStates)` | the same | the day it became done, counted from 1970-01-01, or `null` (R1) |
| `teamThroughput(items, nearFinalStates, today, weeks = 12)` | `today` as `YYYY-MM-DD` | `Throughput(perWeek, basis)`, `basis` one of `RECENT`, `EXTENDED`, `NONE` (R2) |
| `weeklyThroughputSamples(items, nearFinalStates, today, weeks = 26)` | the same | the counts, most recent week first (R3) |
| `monteCarloForecast(samples, remaining, trials = 10_000, seed = 1234, within = null)` | the samples of R3, an effort, the weeks of which the chance is asked | `Forecast(p50, p85, p95, trials, seed, sampleWeeks, activeWeeks, beyondHorizon, endedWithin)`, the percentiles in weeks or `null`, `reliable` (R4 to R6), and `chance`, the whole percentage of the trials that ended within the weeks asked, or `null` (R33) |
| `versionOrder(titles)` | release titles | the titles in the order of their versions (R7) |
| `remainingEffort(workflowState, costs, workflowStates)` | the item's state, a cost by state, the profile's states | the share that remains, from 0 to 1 (R8) |
| `flowItems(items, workflowStates)` | cached work items, the profile's states | the `FlowItem` of each (R10) |
| `releaseReadiness(items, milestones, workflowStates, nearFinalStates, today, throughput, holidays, samples, trials, costs, scopeGrowth)` | `today` and the holidays as `LocalDate`, the throughput in items a week; the last five optional | one `Readiness` per release, in the order of R10 (R10 to R13) |
| `versionOverlaps(releases)` | a `ReleaseSpan(release, startDate, projectedEnd, dueDate)` each, `Readiness.span` | an `Overlap(next, nextDays, previous, previousDays)` by title, for the flagged releases only (R14) |
| `inVersionOrder(releases)` | the same | the releases in the order of R14 |
| `nothingToCompare(starts)` | the start dates of releases, or `null`, in the order that compares them | whether there are several and none after the first is known (R26) |
| `stateCosts(durations, items, workflowStates, today)` | the recorded `StateDuration`, the `FlowItem` with `stateSince`, the profile's states | `StateCosts(costs, source)`, the source one of `CostSource` (R29) |
| `scopeGrowth(items, milestones)` | the `FlowItem` with `release` and `releaseSince`, the milestones | the growth, 0 or more (R30) |
| `burnSeries(rebuilt, snapshots)` | two lists of `BurnPoint` in date order | the series (R31) |
| `reconstructBurn(items, today, maxPoints = 120)` | the `FlowItem` of a release, with `createdAt` | a `BurnPoint(date, open, delivered)` each, with `scope` (R18) |
| `burnupChart(series, today, dueDate, projectedEnd, p50, p85, width = 100.0, height = 36.0)` | the series in date order; the dates optional | a `BurnupChart`, or `null` (R19) |
| `gateItems(items, dependencies, mustHaveLabel, workItemLink, requestLink)` | cached work items, the settings that read a blocked-by section | a `GateItem(id, open, workflowState, mustHave, blockedBy, requestBlockers)` each (R20) |
| `goNoGo(release, all, nearFinalStates, dueDate, slipDays)` | the items of the release, those of the project | a `GoNoGo`: six `GateResult(check, ok, count, items)` and `go` (R20) |
| `releaseRoadmap(releases, today, throughput, holidays)` | a `ReleaseSpan` each, with `remaining` and `empty` | a `Roadmap` of `RoadmapRow(release, start, end, declaredStart, dueDate, projectedEnd, remaining, windowCapacity, overloaded, excess, late, nextRelease)`, or `null` (R25 to R27) |
| `deliveryTime(items, target = 0.85, horizonDays = null)` | `FlowItem` with `createdAt` and `closedAt` | a `DeliveryTime(sampleSize, targetPercent, days, medianDays, horizonDays, hitRatePercent)` (R21) |
| `stateBottlenecks(items, workflowStates, nearFinalStates, today)` | `FlowItem` with `workflowState` and `stateSince` | a `Bottleneck(state, count, medianDays, maxDays, oldest, nearFinal, bottleneck)` each (R22) |
| `staysByState(durations, items, today)` | the recorded `StateDuration`, the `FlowItem` with `workflowState`, `stateSince` and `closedAt` | the stays of each state in lower case that has 20 past ones, those that go on included (R23), which the load by person draws from too (`machine-learning.md` R33) |
| `usualStays(durations, items, today)` | the recorded `StateDuration`, the `FlowItem` with `workflowState`, `stateSince` and `closedAt` | a `UsualStay(count, open, median, p85, p90)` by state in lower case, from 20 past stays on, a day being `null` when too many go on, whose `level(ageDays)` judges an age (R23) |
| `stuckItems(items, nearFinalStates, today, p50, p85, listed = 20, usual = none)` | the same, with `createdAt` and `release`; the thresholds of the delivery time in days or `null`; the `usualStays` | a `StuckItems`: `rows` of `StuckItem(item, state, release, ageDays, level, usual)`, `usual` being `null` for one compared with the delivery time, `counts` by `AgeLevel`, `total` (R23) |

`FlowItem(id, open, closedAt, workflowState, stateSince, release, releaseDue)`: "Business rules and data".
`Readiness` holds the release, its milestone or `null`, the counts, the remaining effort, the two percentages, the
`StateCount(state, count, nearFinal)` of the open items, the due date and the days remaining, the start point, the
two projected ends, the three forecast dates, the `Risk` (`EMPTY`, `DONE`, `OVERDUE`, `AT_RISK`, `OK`), and
`slip(end)`, the days from the due date to a date. `BurnupChart` holds the scope, delivered and projection lines
as `ChartPoint(x, y)`, the projection date, the `ForecastLine(percentile, date, line)` of P50 and P85, the place
of the due date, the largest scope, the two ends of the window and the months with their place. `GateCheck` is
one of `ALL_CLOSED`, `MUST_HAVE_CLOSED`, `NO_BLOCKED_ITEM`, `REMAINING_NEAR_FINAL`, `DUE_DATE_SET`,
`NO_PROJECTED_SLIP`. `AgeLevel` is one of `BEYOND_P85`, `BEYOND_MEDIAN`, `WITHIN_BOUNDS`. Constants:
`Roadmap` holds its `rows`, `gaps` (`RoadmapGap(release, nextRelease, days, from, to)`), `axisStart`, `axisEnd`,
`months` and `place(day)`.
`DELIVERY_TARGET`, `STUCK_LISTED`, `FEWEST_STAYS`, `BURN_POINTS`, `BURNUP_WINDOW_DAYS`, `GATE_LISTED`, `THROUGHPUT_WEEKS`, `SAMPLE_WEEKS`,
`FORECAST_TRIALS`, `FORECAST_SEED`, `HORIZON_WEEKS`, `MIN_ACTIVE_WEEKS`, `WORKING_DAYS_PER_WEEK`, `NEAR_DUE_DAYS`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `Forecast.kt` | `ForecastTest.kt` |
| R2, R3 | `Forecast.kt` | `ForecastTest.kt`, `ConformanceReplayTest.kt` |
| R4 | `Forecast.kt` | `ForecastTest.kt`, `ForecastBudgetTest.kt`, `ConformanceReplayTest.kt` |
| R5, R6, R33 | `Forecast.kt` | `ForecastTest.kt` |
| R7, R8 | `Forecast.kt` | `ForecastTest.kt`, `ConformanceReplayTest.kt` |
| R9 | `core/build.gradle.kts` | `WorkingDaysTest.kt`, `ConformanceReplayTest.kt` |
| R10 to R14 | `Readiness.kt`; R13 with corrected dates, `Scenario.kt` (`riskOf`) | `ReadinessTest.kt`, `ConformanceReplayTest.kt`, `ScenarioTest.kt`, `CorrectedDatesPageTest.kt` |
| R15 | `Profile.kt` | `ProfileTest.kt` |
| R16 | `MilestonesPage.kt`, `ReleasePages.kt`, `UnknownWords.kt` | `MilestonesPageTest.kt` |
| R17 | `ReleasePages.kt`, `ReleasePage.kt`, `UnknownWords.kt`, `ReleaseNotePdf.kt` (`plainText`) | `ReleasePageTest.kt`, `MilestonesPageTest.kt` |
| R35, R36 | `ReleasePage.kt`, `ReleasePages.kt` | `ReleasePageTest.kt` |
| R18 to R20 | `VersionDashboard.kt`; under the checks of R20, `InsightsPage.kt` (`tooMuch`), `ReleasePage.kt`, `ReleasePages.kt` | `VersionDashboardTest.kt`, `ConformanceReplayTest.kt`, `LateReleasesPageTest.kt` |
| R21 to R23 | `TeamFlow.kt` | `TeamFlowTest.kt`, `ConformanceReplayTest.kt` |
| R23 (the form), R24 | `TeamFlowPanel.kt`, `BacklogPage.kt`, `BacklogEdit.kt` | `BacklogPageTest.kt`, `RemainingTimesTest.kt` |
| R25 to R27 | `Roadmap.kt`, `Readiness.kt` | `RoadmapTest.kt`, `ReadinessTest.kt`, `ConformanceReplayTest.kt` |
| R28 | `ReleasePages.kt`, `MilestonesPage.kt` | `MilestonesPageTest.kt` |
| R29, R30, R34 | `Readiness.kt` | `ReadinessTest.kt` |
| R31 | `VersionDashboard.kt`, `ReleasePages.kt`, `ReleasePage.kt` | `VersionDashboardTest.kt`, `ReleasePageTest.kt` |
| R32 | `ReleasePages.kt`, `MilestonesPage.kt`, `ReleasePage.kt`, `ReportPage.kt` | `ReleasePageTest.kt`, `MilestonesPageTest.kt` |

### Decisions and pitfalls

- **The weeks before the first work item stay in the pace** (2026-12-30, #220, R2, R3): a tracker of 4 weeks that closed 179 work items reads
  "14.6 a week", as its 12 weeks hold 8 without any. Starting both windows at the first work item was measured on the releases of 43 public projects,
  replayed by the code of HERMES on the days when their tracker was younger than 26 weeks: 34 releases of 14 projects, 136 cases, one vote a release. The
  rule was written before: change it if the error of the two dates of the trials falls by 5 % or more and the cautious one holds at least 80 times
  in 100, or as often as now. The error rose by 23 % [7; 40], and the cautious date held 33 times in 100 in place of 56: a young project
  starts fast, and its releases go on growing. The corrected dates (`machine-learning.md` R64) read neither window, and do not move. So the weeks stay,
  and the pages say from which day the tracker has work items.
- **One word for one state** (2026-12-30, #220, R28): the line of the roadmap said "1 late" of a release that was at risk and not due yet, by its projected
  end, beside a table and a home page that said "at risk", and in French the word was that of a due date that has passed. The line now counts the risks of
  the table, and the home page says "overdue" as the table does. The dashed line, "spills to" and the red bar stay on the projected end (FCS-29): they
  show a date, and do not name a state.
- **The risk reads the corrected median when there is one** (2026-12-30, #220, R13): this reopens the rule of 2026-12-24
  below, by which nothing but the projected end fed the risk. With an invented product, the report said "ok" and "on time"
  of a release that its own top gave a chance of 24 %, and the home page did the same (#439). The corrected dates are the
  better ones: on 26 public projects that gave no constant, the cautious one held 85 times out of 100 (#434). The median
  is after the due date when the corrected chance is under 50 %, where the insight on a release that holds too much starts
  too (`insights.md` K4): of 737 public releases, 69 in 100 ended late under 33 %, 52 from 33 to 49 %, 34 from 50 % on.
  The rule goes both ways: a release that the pace calls late, and the past does not, is "ok".
  Set aside: the chance itself, which a project without a delivered release does not have; the cautious date, which would
  call at risk every release under 85 %; and the median of the trials where there is no corrected date, as no measure says
  that it rates better than the projected end, whose rules the parity fixtures pin.
- **What is done and still open is said, not counted otherwise** (2026-12-30, #220, R17): "7 of 15 done" stood beside a
  burn-up that says 5 delivered and a go/no-go that says 10 open. A projection needs the first (R1), the closing of a
  release the others. Set aside: one count for all.
- **The burn-up always holds the day** (2026-12-28, #264, R19): its window was 365 days before the latest date, so a
  forecast years away showed neither the past nor the due date. It now grows instead, with fewer marks of the months;
  a window that needs no growth is drawn as before. Set aside: a second chart, or cutting the far forecast.
- **Percentiles by nearest rank** (2026-12-19, #103, settles the divergence recorded by the inventory and #25): the
  reference reads the sorted results at the index `int(n × p)`, capped at the last, that is the 5,001st, 8,501st and
  9,501st of 10,000; nearest rank reads the 5,000th, 8,500th and 9,500th. The rewrite takes nearest rank: it is the
  rule of the suite (`monte-carlo` skill) and of Kairos, P85 then means that 85 % of the trials end by that week,
  and the rank is computed on whole numbers, where `0.85 × n` is not exact. The two differ by one result in 10,000:
  the percentile, a whole number of weeks, moves only when a step of the distribution falls between these two
  ranks. The parity fixtures do not pin the rank: their drawn cases allow one week, as the generators differ, and
  their constant cases, exact, give the same week under both rules; all pass. Rejected: the reference's index,
  which would keep nothing more, since the draws of another generator already differ.
- **The chance to be done by the due date is counted on the trials, and rounded down** (2026-12-24, #204): the
  screen approved for the look of HERMES gives a release its chance to be on time, which the reference never
  computed. It is the share of the trials of R4 that end by the due date, each trial dated as a percentile is (R12),
  so the chance and the cautious date never disagree: 85 % or more means that the P85 date is not after the due
  date. Rounding down keeps that true for every percentile, where rounding to the nearest would say 85 % for 84.6 %
  of the trials, and it never says 100 % while one trial is late. The count is asked of the simulation with the
  number of weeks (`within`), not read from a list of results kept in the forecast: a forecast stays a few numbers,
  equal when its inputs are. Kairos counts the late draws of a task against its deadline the same way
  (`DeadlineOutlook`), on its effort model; the count, one line in each tool, is not shared. Rejected: a normal
  approximation from the P50 and the P85, which the weeks at 0 make wrong; and a chance that feeds the risk of R13,
  whose rules are the reference's and are pinned by the parity fixtures (reopened on 2026-12-30 for the corrected dates,
  above).
- **The dashboard of a version is a line and a card of figures, not a table of eight rows** (2026-12-24, #204): the
  approved screen opens a release on its key numbers. The risk, the start date and the due date say where the
  release stands before any number: they go on the line under the title, with the way to the tracker. Five figures
  are left: progress, remaining, projected end, cautious date, chance. The bar of the progress is not drawn there:
  the percentage is the figure, and the table of the milestones keeps the bar, where it compares releases. The slip
  is a chip beside its date only when it is late, as a chip tells what needs attention (`application-theme.md` R8).
  Rejected: the risk as a figure, a word among numbers; and the chance in the table of the milestones, a twelfth
  column on a page that is too wide on a phone.
- **The page starts with its answer in words** (2026-12-30, #220): with two rows of figures and up to eight dates, nothing
  said which one to read. The answer reads the best kind of dates that the page has, and only one; the figures stay under it
  as they were. The order of the page is in `machine-learning.md` § The page of a release.
- **The dates of the three percentiles are a line under the figures** (2026-12-24, #204): the P85 is the figure, as
  the date to commit to; the P50 and the P95 say how wide the forecast is and stand under it with the same P85,
  written as chances ("50 %", "85 %", "95 %"), which is what a percentile means to who reads the page. The sentence
  on the trials names the chances there, as the chance to be done by the due date rests on the same trials.
- **What is taken from Kairos, and what is not** (2026-12-19, #103, for #29): read
  `kmp/core/.../team/forecast/` and `docs/spec/equipe-simulation.md` of Kairos. Taken, as rules: the nearest rank
  on whole numbers (`Percentiles.rank`), the horizon of 520 weeks, the floor of 4 active weeks under which a
  throughput forecast is not trusted, the weeks at 0 kept, and generators derived from a stable identity with the
  SplitMix64 mix (`ForecastRandom.mix`). Not taken: Kairos's throughput model prorates the current week and dates
  each week by its last working day, where the reference counts whole weeks from a start point (FCS-14), which the
  oracle pins; its engine in batches, its ends per task, its scenarios and its effort model answer needs HERMES
  does not have. The rank and the mix, first written in both tools, are since 2026-12-27 those of the module `forecast`
  of wip (decision 0007 of SKOHscripts/wip, #277): no forecast moved, and no fixture nor expected value changed.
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
- **The readiness is shown on the page "Releases"** (2026-12-19, #123): the reference shows its releases table
  on the backlog page, above the inventory; the rewrite already has a page that lists the milestones with their
  forms, so the readiness is its table, one row per release, and no second list of the same releases exists.
- **The holidays are in the profile, and off without it** (2026-12-19, #123): the reference keeps them in its
  settings, the French ones on by default. A country is a fact of the team, like its workflow, so it is a key of
  the profile (decision 0006), and a profile that says nothing skips weekends only: a tool for any team does not
  assume France. The reference profile names its country. The settings slice may still offer the keys in a form.
- **The caller measures the throughput** (2026-12-19, #123): `releaseReadiness` takes it as an argument instead
  of computing it when absent, as the reference does: the page needs the figure and its basis for its own
  sentence, and the function stays without a clock or a default window of its own.
- **A percentile has a date or none, each on its own** (2026-12-19, #123): the reference gives the three dates or
  none; here a P95 beyond the horizon (R6) leaves the P50 and the P85 their dates.
- **The scope margin is shown after the projected end** (2026-12-20, #127): the inventory keeps FCS-10, which the
  reference computes and shows nowhere, and asks where it is shown. It follows the projected end of a release, on
  the page "Releases" and on the dashboard, only when it is another day, and one sentence gives the growth it
  counts (R32). The growth is one figure for the project, as in the reference: a release that has just started
  has no history of its own.
- **Without a start date, no growth and no margin** (2026-12-30, #220): the growth took the first day an item entered the
  release for its start, as the reference does, so all that came after that day counted as added. A milestone of GitHub
  never has a start date: on 43 public projects, the open items were multiplied by 4.7 in the median, and that end missed the
  real additions by 182 items a release, where "nothing will be added" misses them by 18. `releaseReadiness` still
  computes the second projection for every release, which the parity fixtures compare; the pages show it for those that
  have a start date (`Readiness.shownMargin`). What is still to come is learned (`machine-learning.md` R27).
- **The scope margin waits for a first reading of the history** (owner, 2026-12-22, #199): until then, an item
  created after the start of its release counts as added to it, and the growth can be several times the scope. Set
  aside: showing it as soon as the growth is above 0, as before; keeping a plain count of the items until a
  duration is recorded.
- **Every page projects with the costs** (2026-12-20, #127): as the reference, which always weighs what remains
  once it has a workflow, with equal costs for want of anything recorded. An item far in the workflow counts for
  less than 1, so the ends come earlier than a count would give; the units are written next to the count where
  they differ, and the sentence says what they rest on. The roadmap keeps the count for its load (R27).
- **An entry day after the day is an age of 0** (2026-12-20, #127): the reference takes the negative age, which a
  median would carry into a cost.
- **The source "ages"**, not the reference's "proxy" (2026-12-20, #127): it says what is measured.
- **A release has a page of its own** (2026-12-28, #246): the dashboard stood above the filtered inventory
  (2026-12-19, #126, as in the reference), where every place that names a release led to a list first. The filtered
  list stays, with a line that leads to the page (`backlog.md` R23); a redirect of its address was set aside, as the
  list is what that address asks for. The target version on "Links" is linked in its table only: the group captions
  and the counts there are filters of that page.
- **A release born on the day has one point** (2026-12-19, #126): the reference counts a span of one day at least
  and so adds a point for the next day; the series here ends on the day, as its rule says.
- **The roadmap is a section of the page "Releases"** (2026-12-19, #131): the reference gives it a page of its
  own; here it follows the table of the releases, which already holds their dates, their progress and their
  risk, and is computed with it, once. A page of its own is a move of `roadmap`, when the page grows too long.
- **An overload under half a work item is not shown** (2026-12-19, #131): the reference flags a release as
  overloaded as soon as what remains exceeds the capacity, and so shows "overloaded +0" and suggests carrying 0
  work items over. `RoadmapRow.overloaded` keeps that rule, which the fixture pins; the page acts on the excess.
- **One overlap for the page, the projected one** (2026-12-27, #343). This reopens "Two overlaps, two questions"
  (2026-12-19, #131), which kept, as the reference does, the overlap of the projected ends in the table and the one of
  the planned dates on the roadmap: of the same two releases, the table said "overlaps 2.0 by 85 days" and the roadmap
  "No overlap.". The roadmap now takes the overlaps of the table. They are the warning that the page is for, what the
  pace of the team does to the plan, where the planned dates are the ones the person typed, and the boxes of the
  roadmap already draw them. They also compare declared starts only: the roadmap compared the start it assumes, the
  current day, so it told of an overlap between any two milestones still due without a start date, as all those of
  GitHub are. The sentences of the roadmap say what is compared, since two boxes may meet where no projected end
  passes a start. Rejected: the planned dates in both, which loses the warning; both definitions, each named, which
  leaves two answers to one question; the due date in place of a missing projected end, which makes a release that is
  done overlap.
- **A gap reads the dates of an overlap** (2026-12-27, #343): from the due date alone, as in the reference, a gap
  stood beside the overlap of the same two releases as soon as the first was late. It now starts on a projected end
  after the due date, where the dashes of the bar stop, and ends on a declared start. A projected end before the due
  date does not lengthen it: the box runs to the due date, and so does what was promised.
- **Nothing compared is not "none"** (2026-12-27, #353): a milestone of GitHub has no start date, so the roadmap of such
  a repository said that no release still ran at the start of the next one, and "No gap.", whatever its releases were.
  The sentence names no remedy, since GitHub has no such date to give. One start date after the first release is enough
  for the two former sentences, which speak of the releases that were compared.
- **A maintenance release after a later version** (2026-12-27, #343): R14 takes the releases one after the other in
  the order of their versions (FCS-19), so a 1.9.1 planned once 2.0 is out was said to overlap it, by all the days
  from the start of 2.0 to the end of 1.9.1. The roadmap, which follows the starts, told of a gap there, and was
  right.
- **What the parity replay of the roadmap compares** (2026-12-27, #343): the fixture `releaseRoadmap` says what the
  reference did, and stays as it is (`conformance.md` § Business rules). R26 changes the overlaps and the gaps of
  three of its cases, which the replay names: `placement` loses its first gap, which ended on an assumed start;
  `overlap-and-gap` has its overlap of 16 days, to the projected end, for 11 to the due date; `overload` has an
  overlap of 25 days for its first gap. The replay compares the answer of the reference with these changes applied,
  and every other value and case as it is.
- **A release that is done stays on the roadmap** (2026-12-19, #131): only an empty one is left out, as in the
  reference; its bar is full and tells what the team delivered in which window.
- **The stuck items are rated against the delivery time** (2026-12-19, #129; reopened by the next one): the 85th percentile is the delivery
  time of R21 and the median its median, which is the correction the inventory decided for FCS-27.
- **An age is judged by its state** (2026-12-30, #221, R23), which reopens the decision above. In a run on an invented product, a work item
  that had not moved for 23 days in "doing" was "within bounds", as a whole delivery took 82 days at the 85th percentile: the days in one state
  were compared with those of all of them. The delivery time stays where it is the only thing to compare with. Set aside: the fourth
  level "unusually long" beside the delivery time too, as nothing asked for it.
- **What "unusually long" is worth** (2026-12-30, #221, R23). Replayed on the public projects that gave the time that remains (`machine-learning.md`
  R20), a day a week over 104 weeks, up to 180 days ago, one vote for each project: 13 of the 30 had 20 past stays in a state by then, and 11
  could judge. 30 days later, 62 % of the work items that were unusually long were still in the state, against 55 % of the others: 8 points
  more [1; 17], in 8 projects of 11; 44 % of those within bounds were. So it says that a work item waits longer than usual, not that it will not
  move, and the pages promise nothing.
- **20 past stays, and more would not say better** (2026-12-30, #221, R23): under that, "9 in 10" rests on one or two stays. On the same
  projects the median held, as 52 to 54 % of the new stays went past it, but more than 10 % went past the day by which 9 in 10 were over: 28 %
  [22; 36] with 20 to 29 past stays, 25 % [17; 36] with 30 to 49, 24 % [15; 33] from 50 on. The number of past stays is beside each level.
  Without a key, as `MIN_COST_SAMPLES`.
- **The stays that go on count too** (2026-12-30, #221, R23). At first those that were over counted alone, which leaves the long ones out: the day
  by which 9 in 10 were over came too soon, and 42 % [26; 57] of the open work items of the projects above were "unusually long", which the
  words themselves contradict. The two entries above give the figures of that first count. The survival curve of the shared module takes a stay
  that goes on at its age of the day. It was chosen on the projects above, where it gave 14 %, 12 % and 11 points for the first three lines of
  this table, then judged once on 45 public projects not read for this question, 19 of which had a state with 20 past stays on one of the days, by
  a rule written before that reading:

  | | The rule | Those that are over alone | Those that go on too |
  |---|---|---|---|
  | New stays past the day of "9 in 10" | 5 to 15 % | 23 % [14; 34], 10 projects | 9 % [8; 11], 7 projects |
  | Open work items unusually long | under 25 % | 57 % [45; 68], 17 projects | 8 % [3; 13], 17 projects |
  | Still there 30 days later, more than the others | above 0 for sure | 9 points [2; 16], 16 projects | 10 points [3; 19], 10 projects |
  | Projects behind each figure | 8 | reached | **7 for the first figure** |

  The three figures meet the rule. **Its last line is not met**: it said that under 8 projects nothing could be told and that the count would not
  change, and the first figure has 7. The count was changed all the same, once the figures were known, by the conductor of this work, under the
  mandate that the owner gave on 2026-12-30: one project is missing for one figure of three, the count of before was wrong in a known direction, and
  its words were false. What would reopen it: a judgement on projects not read yet, 8 or more for each figure, where one of the first three lines
  is not met.
- **A state may have no usual end** (2026-12-30, #221, R23): in 55 % [36; 73] of the states and days of these projects, too many stays go on for
  the curve to come down to 1 in 10. The rule did not look at it, and it lowers the 8 %. The line says so in plain words, "more than one stay in 10
  is not over yet: no usual end here", which is always true then: the curve never leaves more than the share of the stays that go on. Set
  aside: a line without a word, and the delivery time in its place, which says nothing of a state.
- **The stays come from the cache, not from the learning base** (2026-12-30, #221, R23): the count is the same with learning off and without a
  record, and a view shared by a link has it. Hence two gaps to the days learned (`machine-learning.md` R20), which look 730 days back and count
  a work item closed without being done: the numbers of past stays of the two sentences may differ. As there, a stay of 0 days, a label
  put and taken off, counts for nothing.
- **A closing ends a stay** (2026-12-30, #221, R23): `storage.md` R20 records a stay when the state changes, and a work item closed with its label
  still on changes none. Without its closing, a project whose work items are closed in "doing" would have no past stay there. Counted when
  the page is shown, so that nothing recorded changes.
- **The furthest level first** (2026-12-30, #221, R23), which replaces "the oldest first": 90 days may be usual in one state and 10 too many
  in another, and the list is cut at 20. Beside the delivery time alone, the order is the same as before.
- **Known limit: a work item opened again** (2026-12-30, #221, R23) that kept its label is as old in its state as before its closing, as
  the cache does not hold the day it was opened again (`storage.md` R19).
- **The team flow is a closed panel of the page of work items** (2026-12-19, #129): as in the reference, where it
  sits on the page of the backlog; closed, as the hygiene panel, so that the inventory stays near the top. The
  bottlenecks follow the filters, the delivery time and the stuck items do not, as in the reference.
- **The delivery time is a fact about the closed items, not a promise** (2026-12-19, #129): the sentence says
  "were delivered within", and gives its sample, where the reference's "SLE" reads as a commitment.
- **Pitfall: one decimal by `round(x × 10) / 10`** (2026-12-19, #129): a half goes to the even digit as in the
  reference, except where the tenfold is not exact in binary, a difference of 0.1 day that no fixture pins.
- **A lifted request still blocks the go** (2026-12-19, #126): the reference counts every request of the
  blocked-by section, a lifted one included, and the inventory records it (FCS-23). Kept as it is: the work
  queues already ignore a lifted request, and the go/no-go is the stricter reading before a release.
- **The chart is told by its strokes and a sentence** (2026-12-19, #126): no colour carries a meaning, so the
  chart reads the same in both themes and in print, and the sentence under it gives every date drawn to a reader
  who cannot see it.
- **The dashboard computes the readiness of every release** (2026-12-19, #126): the overlaps of a version need
  its neighbours, so `releases` runs whole at each display of a filtered inventory, the forecast included.
  shortcut: nothing is kept between two displays, to revisit if a project with many releases shows a slow page.
- **Pitfall: `kotlin.math.round`, not `roundToInt`**: the first rounds a half to the even number, as the
  reference's `round` does; the second rounds it up, and 2.5 working days would become 3.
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

- `backlog.md` R15: the table of the page "Releases" gains the columns of R16 and lists the releases of R10;
  the title of a release leads to its page (R36).
- `backlog.md` R23: the inventory filtered on a release leads to the page of the release (R35).
- `backlog.md` R2: the page shows the panel "Team flow" of R24.
- `backlog.md` R15: the page "Releases" shows the roadmap of R28 under its table.
- `skeleton.md`: the profile gains the `forecast` keys (R15).
- `docs/spec/README.md` gains its index row and `docs/plan/README.md` a sentence on the slice.
