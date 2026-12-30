# Insights: what the steering person does not see

_Role: the insights, true and measurable things about the work that nobody asked HERMES about: which ones exist, when
one is worth a line, how much it weighs, what HERMES suggests, how its reliability is measured, and what becomes of the
answer. Files covered: `core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Insight.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Facts.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/InsightAnswers.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Signs.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/InsightGate.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/InsightWeight.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Insights.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/InsightSigns.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/InsightsPage.kt`; § Design names the planned ones. Tests:
`InsightKindsTest.kt`, `InsightsTest.kt`, `InsightWeightTest.kt`, `InsightAnswerTest.kt`, `InsightsBudgetTest.kt`,
`InsightsPageTest.kt`, `InsightGateTest.kt`, `SignsTest.kt`, `LateReleasesPageTest.kt`; § Success criteria names the
planned ones._

Status: approved by the owner on 2026-12-26; not implemented, except:

- lot 1, on 2026-12-27 (#273): the facts K1 to K3, their page, their weight by the number of work items, and their
  answers (R1 to R6, R10 to R12, R14 to R18);
- of lot 2, on 2026-12-30 (#256): K4 for the releases of a tracker, the gate and the reliability (R7 to R9), and the
  weight by the chance of a release (R5).

Of lot 1, two things wait for another change:

- K3 and the figures by tracker (R15) are on the page, and nobody can see them until HERMES starts with several delivery
  trackers (`product.md` R43, #257). Since 2026-12-29, K3 follows the same work of `product.md` R21 and its answers (#258).
- On a GitHub repository that HERMES only reads, alone in its product, K1 and K2 are not checked: a refresh reads the
  links of the trackers in a product of several only (`product.md` R18). The page says so (R17).

Of lot 2, there remain K5 to K10, K4 for a release of the product (`product.md` R67), the weight by the days that a P85
date moves (R5), and R13. Tickets: #256, #273 (lot 1).

Decisions: [0020](../decisions/0020-show-what-the-person-does-not-see.md),
[0018](../decisions/0018-corrected-dates-and-origin-of-figures.md) (origin of the figures),
[0019](../decisions/0019-one-product-several-trackers.md) (one product over several trackers).

## 1. Business need

### Problem and goal

The steering person looks at what they think of looking at. They ask for the end of a release, and miss that its first
blocker is marked "deferred" in another tracker. They read a list of 400 open work items, and cannot see that a subject
has doubled in a month. The data is there; the time and the angle are not.

The goal: HERMES points out, by itself, the few things that would change a decision, each with its figure, what it
changes, what to do, and how often it was right. The person reads five lines, and decides.

### Users and roles

- **The steering person** reads the insights and answers them: applies, postpones or dismisses.
- **A reader** sees the insights drawn from the pages they may read (R14), and answers none: an answer hides the insight
  for everybody.
- **The administrator** chooses the kinds that are shown (R17).
- **An autonomous agent** (decision 0010) reads them like a person, within its bounds.

### Requirements

#### What an insight is (lot 1)

- **R1.** When `GET /insights` is requested, HERMES answers the page "What HERMES sees · HERMES": the insights in force,
  the heaviest first (R5), 5 shown (key `insights.shown`), the others folded under "<n> more". The page ends with the
  kinds checked, the day of the check, and for each kind how often it was right (R8).
  - The day of the check is the one the trackers were read on: a fact is what they said that day. With several trackers,
    it is the oldest of their days.
  - Under "What HERMES checks", each kind has a line: its name, what it looks for, how reliable it is, the day of the
    check, and how many insights it gives. A kind of the key `insights.hidden` has none; one that could not be checked
    says why (R17).
  - The facts come from the page "Work items": the page covers the same trackers, names those that the profile leaves out
    (`product.md` R48), and has their last refresh under its title and "Refresh" beside it (`work-queues.md` R25).
  - While the cache holds no work item, the page says "The cache holds no work item: refresh the backlog." and nothing
    else.
- **R2.** When HERMES shows an insight, it has five parts, in this order: the **fact**, one sentence with its figure;
  what it **changes** (R5); what HERMES **suggests**, one sentence that starts with a verb; how **reliable** this kind
  is (R8); and "Where this comes from" (`machine-learning.md` R66), with the work items concerned, 20 at most, then
  "and <n> more". The sentences are fixed, with figures and names in them; none is generated.
  - In lot 1 they are those of § The sentences of the facts. Under the fact stands the title of the work item it is
    about, and each reference in a sentence leads to that work item in its tracker.
  - "Where this comes from" is a folded panel. Each work item has its title, its release, and what it waits for among
    those of the insight.
- **R3.** When a page of HERMES holds the subject of an insight, it shows it above its list, 2 at most by page (key
  `insights.perPage`), with a link to the others; the page of a release, which has no list, shows it under the card of
  its figures, which starts with the answer that the insight qualifies (`forecast.md` R17). "To do", "Releases", the
  page of a release, "Themes" and "Product" do so. The weekly report proposes the 3 heaviest, which the person keeps or
  removes before sending.
  - § Where an insight is shown says which facts each page holds. The block, under the title "What HERMES sees", has
    the heaviest of them, then "<n> more" with the link to that page, <n> being those that the page holds beyond its
    bound. It stands outside what a button of the page copies. A page that holds none, and every page when
    `insights.perPage` is 0, has no block.
  - Of an insight, the block has its fact, what HERMES suggests and its first button (R10), no other part, on one line
    where the window is wide enough, so that the page keeps what it is for on its first screen
    (`application-theme.md` R28). Where the
    buttons of an insight are those that remove a link, the first of them says which: "Remove the link: #3 waits for
    #4".
  - An insight put aside (R11) or of a kind rarely followed (R12) is on no other page. A person who may not read the
    work items (R14) has no block.
  - In a product of several trackers, "To do" holds the insights about a work item of a tracker that its filter keeps,
    "Releases", the page of a release and the weekly report likewise, a release of the same name in two trackers
    having on its page the insights of each one shown; the report of a theme is that of one tracker,
    and the page of a subject (`product.md` R64) that of the trackers that its filter keeps.
  - The weekly report proposes the 3 heaviest of the insights that it holds, whatever `insights.perPage` says, under
    the title "What HERMES sees", above its figures and, in a product of several trackers, once, above the report of the
    trackers. Each has its fact, what HERMES suggests and the link "Remove", and no button. The choice is in the address
    of the report (`remove`, repeated), beside its period, and nothing is written; a removed one brings in no fourth.
    The choice of the period and the filter "Tracker" keep it. What is removed is not on the page, which is what a person
    passes on.
  - A view opened by a share link (`exports-and-sharing.md` R11) shows no insight.
  - The home page has no block: it says how many insights "What HERMES sees" shows, with the link to it, and the fact of
    the first (`skeleton.md` R36).
- **R4.** When no insight is in force, the page says "Nothing to point out. <n> kinds checked on <day>." HERMES never
  lowers a threshold to fill the page. When no kind could be checked (R17), it says "HERMES could not check anything."
  instead; when all those in force are put aside (R11) or rarely followed (R12), "Nothing else to point out." and the
  same count.
- **R5.** When insights are ordered, their **weight** is what the suggestion would change. First, those that change the
  chance that a release keeps its due date by 5 points or more, the largest change first; then those that move a P85
  date by 2 working days or more; then the others, by the number of open work items they concern. The change is computed
  by the same trials, with the same seed, with and without the suggestion. A kind whose effect the trials do not compute
  weighs its number of work items. At equal weight, the order is that of § The kinds, then of the trackers in the
  profile and of the numbers.
  - Today K4 is the only kind that the trials weigh: the chance that its suggestion gives, less the present one. The
    cautious date that it suggests counts as a chance of 85 %. The second rank, the days of a P85 date, comes with the
    effect of K2 and K3 on the dates (lot 2).
- **R6.** When a refresh ends, the insights are computed again, in the background. One that no longer holds leaves by
  itself. One that stays says since when: "seen for 3 weeks". Two insights with the same work item and the same
  suggestion make one, with both facts.
  - They are computed again too when the page needs them after the cache changed, so that a change made in HERMES counts
    at once.
  - In the background, HERMES looks every 10 seconds whether the cache or the day has changed, or the past of the
    releases that K4 rests on, from its start: what it reads by itself (`storage.md` R28) and an edit count as a refresh
    does. A failure is written once on the standard error, after "insights: ", and the next look tries again.
  - The age is counted from the first day HERMES saw the insight, in days up to 6, then in whole weeks. An insight that
    left and comes back starts again.
  - The kinds that predict are computed in the background only, and no page waits for them: until they are, their line
    says so (R17). While they are computed again, a release stays pointed out as long as the work left in it and its due
    date are the same, and the day it was first seen is kept.
  - In lot 1, a K1 and a K2 about the same work item marked as postponed make one, with the suggestion of K1: '#30 holds
    4 open work items, and is marked "deferred".'

#### Reliability (lot 2, done with K4)

- **R7.** When a kind **predicts** (§ The kinds), HERMES shows it only if it passed its gate: replayed on the past, it
  was right more often than its **control**, the same statement made where the sign is absent, with the whole 95 %
  interval of the difference above 0, and right at least once in two. A kind that is a **fact** has no gate.
  - The interval is Newcombe's, made of the two Wilson intervals, which holds for few cases.
  - K4 is replayed on the past releases of the project, once each, at the middle of their life (`machine-learning.md`
    R65), for one due date: the median of the days that they still took. The sign is there when the chance that HERMES
    would have given is under 50 %; the statement, "it will be late", came true when the release ended after that day.
- **R8.** When the project has 20 past cases or more of a kind, its gate and its reliability come from them: "right 31
  times of 40 here; without this sign, the same came true 14 times of 40". Below 20, they come from the measures on
  public projects, and HERMES says so: "right 69 times of 100 on public projects; without this sign, the same came true
  34 times of 100: not measured here yet". A fact says "read in the trackers on <day>".
  - With 20 cases with the sign and fewer than 20 without, the control stays the public one, and HERMES says so.
- **R9.** When a kind fails its gate here, it is no longer shown for this project, and its line under "What HERMES
  checks" says "Not shown: right <x> times of <y> here, no better than without the sign, <z> of <n>.", or "less than
  once in two." It is measured again each time that HERMES reads the past again (`machine-learning.md` R64), learning on
  or off.

#### The answers (lot 1)

- **R10.** When the person presses the button of a suggestion, HERMES opens the form that makes the change, filled in:
  the release of some work items, a link to remove, a due date, a label. The person sends it. Nothing is written
  without them, and the guards, the access of the tracker and the dry run apply as everywhere.
  - The form is the one whose sending ends the insight (§ What each button opens). Its page says "HERMES filled this
    form in: nothing is written until you save.", and leads back to the insights, sent or not.
  - Only what an insight changes is filled in, and only with what the form offers for that work item: an address that
    asks for anything else fills nothing.
  - The button asks for the right `workItems.write` and for a tracker that HERMES may write to (`product.md` R7).
    Without one of them, the link to the work item in its tracker takes its place. The button that changes the due date
    of a release asks for the right `project.manage` too; without any button, K4 has the link to the page of its
    release.
  - Pressing the button is the answer "applied" (R12). It does not hide the insight, which leaves when it no longer
    holds.
- **R11.** When the person answers "Later", the insight comes back after 4 weeks if it still holds. When they answer
  "Not useful", it does not come back for the same work items, subject or release, unless its figure grows by half.
  They may give a reason, in free text, 500 characters at most, kept on this machine.
  - The growth is counted from the figure of the day of the answer.
  - The insights put aside are at the end of the list, in the folded panel "Put aside": the fact, the answer, its day
    and its reason, and the button "Show again", which cancels the answer.
- **R12.** When fewer than 1 in 5 of the last 20 answers to a kind were a suggestion applied, the kind is folded under
  "Rarely followed here", with its counts, and leaves the other pages. "Show again" brings it back.
  - A kind is folded from its 20th answer, not before, and "Show again" starts the count again. A cancelled answer (R11)
    does not count, and pressing the button of one insight twice counts once.
- **R13.** (lot 2) When a suggestion was applied, HERMES keeps the forecast of that day. The section "What came of it"
  gives, for the last 10, the forecast of the day, and what happened since: "4 items moved on 3 March: P85 was 12
  April, the release ended on 9 April". It says what came after, never that the suggestion caused it.
- **R14.** When a person may not read the page an insight comes from, they do not see it, and the count says "<n> not
  shown to your role".
  - `GET /insights` asks for no right of its own, as the home page: each insight asks for the right that reads the page
    it comes from. The facts of lot 1 all come from "Work items". A view opened by a share link does not hold the page
    (`exports-and-sharing.md` R11).
  - An answer asks for `workItems.write` as well.

#### One tracker or several (lots 1 and 2)

- **R15.** When the product has several trackers, each kind is computed by tracker and over the product. The same sign
  in two trackers makes one insight, with the figure of each. The kinds that need two trackers are neither shown nor
  counted with one.
  - The links are read over the whole product at once, so that a chain goes from one tracker to another: "wip#81 holds 5
    open work items: 2 in hermes, 3 in kairos." What waits for what is what `product.md` R18 reads: the descriptions, and
    the links that the trackers hold.
  - A blocker that the page does not read, outside the product or in a tracker that it leaves out, makes wait as a
    request does, as long as it is open.
  - In lot 1, K3 is the kind that needs two trackers.

#### Bounds (lots 1 and 2)

- **R16.** When an insight is written, it names no person, neither as a cause nor in a comparison, and suggests no
  assignee (`machine-learning.md` R34). The list of its work items shows what the lists of HERMES show.
- **R17.** When the profile has an `insights` object, HERMES reads its keys (§ Interfaces). Learning may be off: the
  kinds that need it say so and wait; the others work.
  - K1 and K2 need the blockers. Without the key `dependencies.headings`, which says how they are written, their line
    says "Not checked: the profile does not say how the blockers are written (key dependencies.headings).", with the link
    to that setting (`settings.md` R10).
  - On GitHub, the blockers are links that a refresh reads in a product of several trackers only, and that the
    synchronisation writes in the descriptions (`dependencies.md` R17): K1 and K2 are checked where HERMES may write,
    once it has synchronised, and in a product of several where the last refresh read the links. Elsewhere, their line
    says "Not checked: HERMES has not read the links between the work items of this GitHub repository."
  - K4 needs the past. Its line says, instead of a figure, that HERMES does not record the work items of this project
    (key `learning.record`, with the link to that setting), that it is reading the past releases again, that it needs 60
    work items at least, or that the project has no delivered release yet, without which it has no chance to give
    (`machine-learning.md` R65).
  - With several trackers, the line names those that were not checked. A kind that none of them allows is not counted
    among those that were checked (R4).
  - Without a label in `insights.postponed`, the line of K2 says that HERMES does not know which work items are put off,
    with the link to that setting.
  - The object belongs to the product: the `context` of a tracker may not hold it (`product.md` § Interfaces).
- **R18.** When a kind is added to HERMES, it comes with its condition, its suggestion, its weight, and, if it predicts,
  its control and its replay on public projects, with the figures in § The kinds.

### Business rules and data

#### The kinds

Bounds in brackets are the lowest values accepted; the figures are those of decision 0020.

| Kind | Nature | Lot | When it holds | What HERMES suggests | Right, against the control |
|---|---|---|---|---|---|
| K1. Holds the others | fact | 1 | An open work item that is not in progress, and that nothing holds itself, holds 3 (≥ 2) open work items or more, directly or by a chain of blockers | "Take <item> first, or remove the link if it no longer holds." | |
| K2. The plan contradicts itself | fact | 1 | A work item is planned in a release that ends before the one of its open blocker; or its blocker is marked as postponed and it is not; or its blocker was closed without being done (`product.md` R12); or open work items wait for each other | "Move <item> after <blocker>, or remove the link." for the first; § The sentences of the facts gives the others | |
| K3. Already done elsewhere | fact | 1 | Two work items of two trackers are the same work (`product.md` R21), one is done for a day or more, the other is open | "Take what was done in <item>, or close this one." | open 90 days later: 34 of 100 |
| K4. The release holds too much | predicts | 2 | The corrected chance of the due date (`machine-learning.md` R65) is under 50 % | "Move <n> work items to the next release, or the date to <P85>": the smallest number that brings the chance to 85 %, taken from the end of the order of "To do", among those that hold nothing in this release | late 69 of 100 under 33 %, 52 from 33 to 49 %, 34 from 50 % on |
| K5. The open work grows | predicts | 2 | Over 12 weeks, the mean of what is opened minus what is closed, by week, is 2 standard errors or more above 0 | "Sort what comes in, or close what will not be done." | 89 of 100, 67 |
| K6. Will not be done | predicts | 2 | 10 open work items or more have an age at which 15 % or fewer were closed within 180 days here; one insight for all | "Go through these <n> work items: close, or give them a release." | 94 of 100, 72 |
| K7. A subject rises | predicts | 2 | A theme or a type has 4 new work items or more in 4 weeks, twice its mean of the 26 weeks before or more, with a probability under 1 % for that mean | "Look for one cause behind these <n> work items." | 71 of 100, 35 |
| K8. A subject takes longer | predicts | 2 | Over 2 years, a theme or a type with 20 work items or more has a share done within 90 days lower than the others, by 3 standard errors or more | "Cut the work items of <subject> smaller, or plan them earlier." | 92 of 100, 68 |
| K9. A work comes back | predicts | 2 | 3 work items or more, opened in 3 different fortnights within a year, have close texts (0.55 on the scale of decision 0019, to be measured again on that of `product.md` § Business rules) | "Automate <title>, or treat its cause." | 58 of 100, 0.3 |
| K10. Unusual | predicts | 2 | A reason of `machine-learning.md` R28 holds, except the criterion that is missing, the blocker suggested and the item that looks finished, which are proposals and stay on their pages | that of the reason | its own gate |

- "In progress" is a workflow state of the queues "development" to "almost finished" (`work-queues.md` R2).
- "Postponed" is a label of the key `insights.postponed`, none by default, compared without case.
- **Holding** is what `dependencies.md` R6 and R7 say: an open blocker holds until its development is finished. A work
  item whose development is finished is held by nothing either, whatever its links say.
- **The work item of a K1 waits for nothing**: no blocker, a blocker that was not read included, no request
  (`dependencies.md` R2), and not the blocked label of the profile. One that waits cannot be taken first: it counts
  among those held by the one it waits for.
- **A release ends before another** by its due day. When one of the two has none, HERMES says nothing: the names of the
  releases are compared by the panel of `dependencies.md` R36 only.
- **One K2 by blocker and by fact**, with all the work items that wait for it directly: their number is its figure. A
  circle is one insight, whose figure is the number of its work items.
- **The same work** is what `product.md` R21 finds and what a person confirmed (R23 there), linked or mentioned or not. A pair
  that a person refused, or said to be something else, is not. Two work items with the same title and the same
  description, created in the same second, are one that was moved (`product.md` R11), unless a person confirmed them the same
  work. The one that is done was closed the day before or earlier, and not without being done. The open work items of one
  work make one insight, with all those that are done.
- The texts are compared in the background: K3 follows a change of the cache a few seconds after the others. After a start,
  until they are compared for the first time, only what a person confirmed is said, and the day each other K3 was first
  seen is kept.
- **The releases that K4 reads** are the open ones of each tracker whose parts hold the releases, with work left and a
  due date that has not passed. The chance, the cautious date and what each becomes are those of the page of the release
  and of its "What if" (`machine-learning.md` R49, R65).
- **What K4 moves**: the work items at the end of the whole list of "To do" (`work-queues.md` R20, `plan-order.md`),
  those that wait being after those that can start, and those that a label leaves out of the list being the last. One
  that another work item of the release waits for stays. Half of the work left stays too: a release without most of its
  work is another release. When the other half is not enough for 85 %, HERMES says what chance it would give and
  suggests the date alone.
- **The next release** is the open one of the tracker due next after it; else the open one without a date whose version
  comes next. Without any, HERMES suggests to take the work items out of the release.
- **The figure of a K4**, which "Not useful" watches (R11), is the number of days between the due date and the corrected
  cautious date: 3,650 when that date is beyond the 10 years of the forecasts.
- The three measures of K4 are those of 737 releases of 49 public projects, none of which gave a constant of the
  corrected dates, asked the question of R7: late 69 times of 100 [63; 76] under 33 % (183 releases), 52 [46; 59] from
  33 to 49 % (209), and 34 [30; 38] from 50 % on (345), which is the measure without the sign. HERMES gives the measure
  of the band that the chance falls in. The band from 33 to 49 % is the least sure. On the due dates that GitHub gives
  today, which some projects moved since, the same three are 53, 42 and 33 times of 100 (335 releases of 38 projects).
- K5 and K6 are not computed for a project whose oldest work items were not read.
- K8 warns, in its origin, that the labels are those of today: a label put on because the work dragged on makes its
  subject look slower than it is.
- What each kind changes, before R5 can use the trials: K1, the number of work items held; K2 and K3, the work items
  concerned; K5, the open work in 12 weeks at this pace; K6, the share of the open work; K7, the new work items
  expected in the next 4 weeks, beside the usual number; K8, the share done within 90 days, beside that of the others;
  K9, how many a year.

#### The sentences of the facts

| Fact | What it says | What it changes | What HERMES suggests |
|---|---|---|---|
| K1 | #8 holds 4 open work items, and is marked "deferred". | 2 of them can start as soon as it is done. | Take #8 first, or remove the link if it no longer holds. |
| K2, a release that ends before | #9 is planned in 0.1, due 2026-10-01, and waits for #8, planned in 0.2, due 2026-11-15. | As planned, it cannot be done in its release. | Move #9 after #8, or remove the link. |
| K2, postponed | #9 waits for #8, marked "deferred". | It cannot be done while #8 is put off. | Put #9 off too, take #8 up again, or remove the link. |
| K2, not done | #9 waits for #8, which was closed without being done. | What it waits for will not come. | Check #9 without #8, then remove the link. |
| K2, a circle | These 3 work items wait for each other: #4, #5, #6. | None of them can start. | Remove one of the links. |
| K3 | app#12 is open, and the same work is done in lib#7. | It may already be done. | Take what was done in lib#7, or close this one. |

About several work items, a sentence gives their number in place of their references; a list names 5 of them, then the
number of the others.

| Fact | What it says | What it changes | What HERMES suggests |
|---|---|---|---|
| K1, over several trackers | #81 holds 5 open work items: 2 in hermes, 3 in kairos. With its label: #81 is marked "deferred", and holds 5 open work items: 2 in hermes, 3 in kairos. | as for one tracker | as for one tracker |
| K2, a release that ends before | 2 work items are planned in a release that ends before the one of #8, which they wait for: 0.2, due 2026-11-15. | As planned, they cannot be done in their release. | Move #8 before them, move them after it, or remove the links. |
| K2, postponed | 2 work items wait for #8, marked "deferred". | They cannot be done while #8 is put off. | Take #8 up again, put these work items off too, or remove the links. |
| K2, not done | 2 work items wait for #8, which was closed without being done. | What they wait for will not come. | Check these work items without #8, then remove the links. |
| K3 | 2 work items are open, and the same work is done in lib#7. | They may already be done. | Take what was done in lib#7, or close these. |

#### The sentences of the signs

| Sign | What it says | What it changes | What HERMES suggests |
|---|---|---|---|
| K4 | 1.4.0 has a chance of 41 % to be done by its due date, 2027-02-15. With several trackers, "1.4.0 · hermes has…". | As planned, its cautious date is 2027-04-11, 55 days late. | Move #12, #15 to 1.5.0: its chance becomes 85 %. Or move its due date to 2027-04-11. |
| K4, no release follows | the same | the same | Take #12, #15 out of it: its chance becomes 85 %. Or move its due date to 2027-04-11. |
| K4, half of the work is not enough | the same | … Taking work out is not enough: without the 4 work items that could move, its chance would be 46 %. | Move its due date to 2027-04-11. |
| K4, no date within 10 years | the same | As planned, its cautious date is more than 10 years away. | Take work out of it, or give it another due date. |

The release is a link to its page, and bears the name of its tracker when the product has several, on the buttons too: the
releases of one version often have the same name in each tracker.

"Where this comes from" says that the chance is the one of the page of the release, with the link to it, which compares
the release as it is with what HERMES suggests ("What if"), then the work items to move. Where the links were not read
(R17), it says that HERMES does not know what waits for what, and to check before moving.

#### What each button opens

A button opens the form of one work item (`backlog.md` R8). When several wait, the change is that of the work item they
wait for: one change then ends the insight for all of them.

| Fact | Button | What is filled in |
|---|---|---|
| K1 | "Start #8" | the first state of `workQueues.stateQueues.development` that the form offers, and its postponed label to remove; "Edit #8", with nothing changed, when there is none |
| K2, a release that ends before | "Move #9 to 0.2"; "Move #8 to 0.1" for several, the release that ends first among theirs | the milestone |
| K2, postponed | 'Mark #9 "deferred"'; "Take #8 up again" for several | the label to add; the label to remove |
| K2, not done, and a circle | "Remove the link", for each work item that waits | the box of its blocker, not ticked (`backlog.md` R13) |
| K3 | "Close app#12" | its state, closed (`backlog.md` R22); its links and the rest stay |

| K4 | "Move 4 work items to 1.5.0", or "Move #12 to 1.5.0"; "Take 4 work items out of 1.4.0" | on "Work items", the list of the release, those work items ticked, and the release of the form of the selection (`backlog.md` R11) |
| K4 | "Move the due date of 1.4.0 to 2027-04-11" | on "Releases", the form of the release, above the list, with this due date (`backlog.md` R17) |

"Remove the link" stands in "Where this comes from", beside each work item that waits directly for another one of the
insight, whatever the fact, when the form can remove the link: HERMES may write descriptions there, and that of the work
item names the blocker, of the same tracker. The panel is open when it holds the only buttons. Where no form can be sent
(R10), the link "Open #8 in the tracker" takes the place of the button; for K2, not done, and a circle, it stands above
the panel and leads to the first work item that waits.

#### Where an insight is shown

| Page | The facts it holds |
|---|---|
| "To do" | K1, K2 except a release that ends before, K3 |
| "Releases" | K2, a release that ends before; K4 |
| the page of a release (`forecast.md` R17) | its own K4, and the facts that are about a work item of this release, or concern one |
| the page of a product release (`product.md` R67) | those that are about a work item that it counts, or concern one |
| the report of a theme (`themes.md` R8) | those that are about a work item of this theme, or concern one |
| the page of a subject (`product.md` R64) | those that are about a work item of this subject, or concern one |
| "Themes" | none in lot 1: it holds the themes, which K7 and K8 are about |
| "Product" (`product.md` R44) | those about work items of two trackers or more |
| the weekly report (`weekly-report.md` R1) | all |

#### Example

On the suite, on the morning of 2026-12-26, K1 gives:

> **hermes#30 holds 4 open issues, and is marked "deferred".** It holds hermes#220 directly, then #221, #222 and #223:
> the four waves of Phase 8. Take hermes#30 first, or remove the link if it no longer holds. _Read in the trackers on
> 26 December._

### Errors and edge cases

- *First start, or a project of under 60 work items*: only the facts are computed. The line of a kind that predicts says
  "Not checked: a prediction needs 60 work items at least."
- *A tracker could not be read*: its insights keep the day of its last reading. One that was never read is named after
  the day: "Read in the trackers on 2026-03-18, without web".
- *A burst of imported work items* (lot 2): a day with 30 new work items or more by the same account within an hour is
  left out of K5 and K7, and said in the origin.
- *A cycle of blockers*: K1 counts each work item once. The cycle itself is a K2: "These <n> work items wait for each
  other."
- *A hundred insights in force*: the page shows 5 and folds the rest; no page shows more than its bound.
- *The insights cannot be computed*: another page is shown without their block (R3), and HERMES says why in the
  background (R6).
- *The suggestion cannot be written* (a read-only tracker, a missing capability, no right): the button gives way to the
  link to the work item in its tracker.
- *The insight no longer holds when its answer arrives*, or its button names a form that it does not open: nothing is
  kept, and the notice says "This insight no longer holds."
- *The tracker of the work item to move has no open release of that name*: no button proposes the move, and the link to
  the work item in its tracker takes its place.
- *The trials fail or take too long* (10 s, lot 2, with the effect of K2 and K3): the weight is the number of work
  items, and the insight says "effect not computed".
- *Two suggestions that exclude each other* on one release: both are shown side by side under one fact, each with its
  button.

### Non-functional requirements

- **Performance**, on the JVM with 4 cores and 8 GB of memory, for 10 trackers and 50,000 work items of which 5,000
  open: the facts in under 2 s and all the kinds in under 60 s, in the background; the page in under 1 s from what is
  kept.
- **Reproducible**: the same data, the same day and the same seed give the same insights in the same order.
- **Privacy**: everything is computed on the machine; the answers and their reasons are in no export.
- **Accessibility**: the parts of an insight are text; no colour alone tells its weight or its kind.

### Success criteria

- R1, R2, R4: the page, its five parts, its empty state, its bound (`InsightsPageTest.kt::showsTheHeaviestFirst`,
  `InsightsPageTest.kt::showsTheFiveParts`, `InsightsPageTest.kt::saysThatThereIsNothing`).
- R3: two at most by page, three in the report (`InsightsPageTest.kt::showsTwoOnAPage`,
  `InsightsPageTest.kt::showsOnAPageWhatItHolds`, `InsightsPageTest.kt::showsNoBlockToWhoMayNotSee`,
  `InsightsPageTest.kt::showsTheTrackersOfThePage`, `InsightsPageTest.kt::keepsThePageWithoutTheBlock`; in the report, `InsightsPageTest.kt::proposesThreeInsights`).
- R5: the heaviest first on the page (`InsightsPageTest.kt::showsTheHeaviestFirst`); the order by the number of work
  items, the same twice (`InsightWeightTest.kt::ordersByWhatItChanges`, `InsightWeightTest.kt::isReproducible`); what
  changes the chance of a release first (`InsightWeightTest.kt::putsTheChancesFirst`); later in lot 2, the second rank.
- R6: an insight leaves and joins another (`InsightsTest.kt::leavesWhenItNoLongerHolds`,
  `InsightsTest.kt::joinsTwoFacts`); the first day that it was seen is kept, and the changes of the cache are counted
  (`StorageTest.kt::keepsTheFirstDayOfAnInsight`, `StorageTest.kt::countsTheChangesOfTheCache`); a change computes them
  again, and the page says since when (`InsightsPageTest.kt::followsTheCache`, `InsightsPageTest.kt::saysSinceWhen`); a
  release pointed out stays until its work or its date changes
  (`LateReleasesPageTest.kt::keepsAReleaseWhileItIsReadAgain`), and the signs follow the past of the releases by
  themselves (`LateReleasesPageTest.kt::followsThePastOfTheReleases`).
- R7, R8, R9: a sign with the control's score is not shown; under 20 cases, the public measure is said
  (`InsightGateTest.kt::hidesASignNoBetterThanItsControl`, `InsightGateTest.kt::saysThePublicMeasure`); the past
  releases on which K4 is replayed (`CorrectedDatesTest.kt::saysWhichChancesHeld`); the page says what each figure rests
  on, and why a kind is hidden (`LateReleasesPageTest.kt::saysWhatToMove`,
  `LateReleasesPageTest.kt::saysWhyAKindIsHidden`).
- R10: the form is filled, nothing is written before it is sent, the link takes the place of the button
  (`InsightsPageTest.kt::opensTheFormFilled`, `InsightsPageTest.kt::writesNothingByItself`,
  `InsightsPageTest.kt::leadsToTheTrackerThatItCannotWrite`,
  `InsightsPageTest.kt::showsNoBlockToWhoMayNotSee`); the two forms of K4, and the right that each asks for
  (`LateReleasesPageTest.kt::fillsTheFormsOfARelease`, `LateReleasesPageTest.kt::givesTheButtonsOfTheRole`).
- R11, R12: the three answers, the kind that folds (`InsightAnswerTest.kt::comesBackAfterFourWeeks`,
  `InsightAnswerTest.kt::neverRepeatsADismissal`, `InsightAnswerTest.kt::foldsAKindRarelyFollowed`); the last answer to
  each insight is kept (`StorageTest.kt::keepsTheLastAnswerToEachInsight`); what the page makes of them
  (`InsightsPageTest.kt::putsAsideAndShowsAgain`, `InsightsPageTest.kt::foldsAKindRarelyFollowed`,
  `InsightsPageTest.kt::showsOnAPageWhatItHolds`,
  `InsightsPageTest.kt::keepsNoAnswerToWhatLeft`).
- R13: `InsightAnswerTest.kt::saysWhatCameOfIt`.
- R14, R16: `InsightsPageTest.kt::hidesWhatTheRoleCannotRead`, `InsightsPageTest.kt::showsNoBlockToWhoMayNotSee`,
  `InsightsPageTest.kt::namesNoPerson`.
- R15: `InsightsTest.kt::readsTheLinksOfTheProduct`, `InsightsPageTest.kt::followsTheLinksBetweenTrackers`,
  `InsightsTest.kt::groupsTheTrackers`, `InsightsTest.kt::hidesTheKindsOfSeveralTrackers`; the page over several
  trackers (`InsightsPageTest.kt::coversTheTrackers`), and a release named with its own
  (`LateReleasesPageTest.kt::namesTheTrackerOfARelease`).
- R17: the page is the same without learning (`InsightsPageTest.kt::worksWithoutLearning`); what was not checked
  (`InsightsPageTest.kt::saysWhatWasNotChecked`, `InsightsPageTest.kt::followsTheLinksBetweenTrackers`,
  `InsightsTest.kt::saysWhyTheLinksAreNotKnown`, `LateReleasesPageTest.kt::saysWhyNothingIsPredicted`); the kinds that
  the profile hides (`InsightsTest.kt::hidesTheKindsOfSeveralTrackers`); the keys and their bounds
  (`ProfileTest.kt::readsWhatTheInsightsWatch`).
- R18: each kind has one test where it holds and one just under its threshold: K1
  (`InsightKindsTest.kt::holdsTheOthers`, `InsightKindsTest.kt::leavesOutWhatWaits`), K2
  (`InsightKindsTest.kt::saysThatAReleaseEndsBefore`, `InsightKindsTest.kt::saysThatABlockerIsPostponed`,
  `InsightKindsTest.kt::saysThatABlockerWasNotDone`, `InsightKindsTest.kt::saysThatWorkItemsWaitForEachOther`), K3
  (`InsightKindsTest.kt::saysWhatIsDoneElsewhere`); what a fact reads of a work item comes from the profile of its
  tracker (`InsightKindsTest.kt::readsTheProfileOfTheTracker`); the budget of the facts
  (`InsightsBudgetTest.kt::readsTenTrackersInTime`). K4: the fewest work items, those that nothing waits for, and none
  when half of them is not enough (`SignsTest.kt::movesTheFewestWorkItems`,
  `SignsTest.kt::movesNothingWhenItIsNotEnough`); what it promises is what "What if" answers
  (`LateReleasesPageTest.kt::saysWhatToMove`); its other sentences
  (`LateReleasesPageTest.kt::saysWhenMovingIsNotEnough`), with the tracker of the release
  (`LateReleasesPageTest.kt::namesTheTrackerOfARelease`). `InsightsTest.kt::everyPredictingKindHasAControl`.

Acceptance, by the owner:

- **A1.** On the suite, the facts of the day are read one by one: each is true, and at least half of them were not
  known.
- **A2.** After 4 weeks of use on the reference project, the owner says of each kind whether it stays.

### Out of scope / deferred

- **A notification** outside HERMES (mail, message): the weekly report is the way out of the application.
- **A text written by a language model** (decision 0020).
- **A score of the health of a project or a team** (decision 0020).
- **The step where the work waits**, and **what a missing piece of data costs**: to be measured first (decision 0020).
- **The insights for one person's day**: Kairos.

## 2. Technical solution

### Design

- `core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/`, pure, the day being a parameter:
  - `Insight.kt`: the kinds and their facts; `Insight`, a fact with the work items it is about, the others it concerns
    and its figure; `InsightItem`, what a fact reads of a work item, made by `insightItems` from what the planner reads
    (`work-queues.md` R20);
  - `Facts.kt`: `facts`, K1 to K3 over all the work items of the product, in the order of R5;
  - `InsightAnswers.kt`: later, not useful, rarely followed (R11, R12), and in lot 2 what came of it (R13);
  - `Signs.kt`: `holdsTooMuch`, K4 for a release whose chance is given, which looks for the fewest work items by halves,
    as less work never ends later (`machine-learning.md` R49), and `publicLate`, what it was worth on public projects;
    K5 to K10 later in lot 2;
  - `InsightGate.kt`: `Reliability`, how often a kind was right with its sign and without it, whose `passes` is the
    gate, and `reliability`, which chooses between the past of the project and the public measure (R7 to R9);
  - `InsightWeight.kt`: `byWeight`, the order of R5.
- `app/InsightSigns.kt` draws the signs in the background, tracker by tracker: `Signs.compute` reads the releases and
  their corrected dates as the page "Releases" does, and asks `Releases.scenario`, which "What if" reads, for each
  number of work items tried. What it gave is kept in memory until the cache, the day or the past changes. The replay
  reads the chances that `Past.chancesHeld` gives (`machine-learning.md` § The corrected dates, as built).
- A kind reads the state of a day and never the clock, so the replay calls the same code as the page.
- The core gives data, without a sentence: `app/InsightsPage.kt` writes them in the language of the pages. It holds the
  page and the block that the other pages show.
- `app/Insights.kt` keeps the insights in memory, and computes them again when the cache or the day changed.
  `LocalStore.changes` counts the changes of the cache, and `followInsights` looks at it in the background, so that no
  route has to say that it refreshed (R6).
- `app/BacklogEdit.kt` fills in the form that a button opens (R10); for K4, `app/BacklogPage.kt` that of the selection
  and `app/MilestonesPage.kt` that of a release.

### Data model and migrations

The local database has two tables for the insights (`storage.md` § Data model and migrations):

- `insight_seen` (kind, subject, first day): the insights in force, replaced as a whole by each computation;
- `insight_answer` (kind, subject, answer, reason, day, figure): the last answer to each insight, in the order they were
  given; a row without a subject is the "Show again" of a kind (R12). In lot 2, the forecast of the day joins it (R13).

The subject is made of the fact and of what the insight is about: the address of the tracker, the project and the number
of each work item, a theme or a release. Nothing is added to the learning base: the replay reads what it holds, or the
cache when the record is off.

### Interfaces

| Key of `insights` | Meaning | Default | Bounds |
|---|---|---|---|
| `shown` | insights shown on their page (R1) | 5 | 1 to 20 |
| `perPage` | insights at most on another page than the report (R3), 0 for none | 2 | 0 to 5 |
| `holdsAtLeast` | open work items held (K1) | 3 | 2 to 50 |
| `postponed` | labels that mean "postponed" (K2) | none | |
| `hidden` | kinds never shown, `K1` to `K4` today | none | |

| Route | What it reads | What it answers |
|---|---|---|
| `GET /insights` | | the page (R1) |
| `GET /report` | `remove`, repeated: what names a proposal in its "Remove" link | the report without it (R3) |
| `POST /insights/answer` | `insight`, the kind and the subject, the kind alone for the "Show again" of a kind; `answer`: `applied`, `later`, `useless` or `again`; `reason`; `open`, the form that the button opens | 303 to that form when it is one of those that the insight opens, to `/insights` otherwise; 403 from another origin (`work-queues.md` R34) |

The form of a work item (`backlog.md` R8) takes from an insight `from=insights`, which brings back to `/insights`, and
what it fills in, `fill-` before the name of the field: `fill-state`, `fill-milestone`, `fill-closing`, `fill-addLabels`
(a label of `insights.postponed`), `fill-removeLabels` (a label that the work item has), and `fill-unblock` (a blocker).
The two pages that K4 opens take `from=insights` too. `GET /work-items` reads with it `select`, repeated, the work items
ticked, and `fill-milestone`, the release of the form of the selection, or "-" for none; `GET /milestones` reads `edit`,
the ID of the release whose form it shows above the list, and `fill-dueDate`, a day. What the page does not offer is
left out, and the form sent brings back to `/insights`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R4, R10, R14 | `app/InsightsPage.kt`, `app/ReleasePage.kt`, `app/BacklogEdit.kt`, `app/ToDoView.kt`, `app/MilestonesPage.kt`, `app/BacklogPage.kt`, `app/ThemesPage.kt`, `app/SubjectPage.kt`, `app/ProductPage.kt`, `app/ReportPage.kt` | `InsightsPageTest.kt`, `LateReleasesPageTest.kt`, `ReportPageTest.kt` |
| R5 | `core/insights/InsightWeight.kt` | `InsightWeightTest.kt`, `InsightsBudgetTest.kt` |
| R6 | `app/Insights.kt`, `app/InsightSigns.kt`, `storage/LocalStore.kt` | `InsightsTest.kt`, `InsightsPageTest.kt`, `LateReleasesPageTest.kt`, `StorageTest.kt` |
| R7 to R9 | `core/insights/InsightGate.kt`, `core/learning/CorrectedDates.kt`, `app/InsightSigns.kt` | `InsightGateTest.kt`, `CorrectedDatesTest.kt`, `LateReleasesPageTest.kt` |
| R11 to R13 | `core/insights/InsightAnswers.kt`, `storage/LocalStore.kt`, `app/InsightsPage.kt` | `InsightAnswerTest.kt`, `StorageTest.kt`, `InsightsPageTest.kt` |
| R15 to R18 | `core/insights/Insight.kt`, `core/insights/Facts.kt`, `core/insights/Signs.kt`, `app/InsightSigns.kt` | `InsightsTest.kt`, `InsightKindsTest.kt`, `SignsTest.kt`, `InsightsPageTest.kt`, `LateReleasesPageTest.kt` |

### Decisions and pitfalls

- **A control for each sign** (2026-12-26). "Right 89 times of 100" says little when the same words are right 67 times
  without the sign: most backlogs grow. The control is part of the kind, and the page gives both figures.
- **One insight for the old items** (2026-12-26): they are 81 % of the open work of the median tracker. One line by work
  item would bury everything else.
- **Two thresholds in the gate, the control and one in two** (2026-12-26). The two in three first considered would have
  dropped the work that comes back (58 of 100), which is almost 200 times its control.
- **The dismissal has a memory, with a way back** (2026-12-26): a figure that grows by half is a new fact.
- **Counts rather than models** (2026-12-26): K5 to K9 pass with means, proportions and close texts. A model would have
  to beat them.
- **An insight is not a proposal.** A proposal fills a field of one work item (`machine-learning.md` R29 to R31, R51 to
  R53) and stays where the field is. An insight is about the steering.
- **A K1 is about the head of a chain** (2026-12-27, #273). Read literally, "holds 3 or more" gave three lines for one
  chain of the suite, hermes#257 (10), hermes#258 (6) and hermes#220 (5), and said "take it first" of two that cannot
  start. The one that waits for nothing speaks for them all.
- **The due days, not the names of the releases** (2026-12-27, #273). `dependencies.md` R36 ranks a name without a
  version lowest, so "Backlog" would come before every release: right for its panel, a false fact here.
- **One insight by blocker, not by pair** (2026-12-27, #273): ten work items that wait for one that is put off are one
  thing to decide, and one form settles it.
- **The titles first** (2026-12-27, #273). Among the public issues of the suite, 9 groups are the same work in two
  repositories. One of them has an open work item, and its titles are the same: the closeness of the texts would add
  nothing there, and costs a stemmer and 10 s. It comes with `product.md` R21.
- **One rule for the same work** (2026-12-29, #258): the insight and the proposal of `product.md` R21 read the same pairs, so
  HERMES never says in one place what it denies in another, and a refusal silences both. The subject of the insight stays
  the open work items, so the answers given before stay.
- **"Nothing to point out" is said of what was checked** (2026-12-27, #273). Without the links, silence would read as
  "nothing holds anything".
- **The answers are the team's** (2026-12-27, #273): one installation has one list, as it has one profile. An answer by
  person would need accounts.
- **Two sentences and a button on the other pages** (2026-12-28, #273): the five parts of two insights would push the
  list that the person came for out of sight. The fact and the suggestion are read at once; the rest, the answers
  "Later" and "Not useful" among them, is on the page of the insights.
- **No button in the report** (2026-12-28, #273): the report is what one passes on; a button writes, and is on the
  other pages.
- **Removed by the address** (2026-12-28, #273): nothing to keep, and the browser's "Back" brings a proposal back. A
  proposal is named there by a hash of its kind and subject, which hold the address of the tracker.
- **Held by where it is, not by a name** (2026-12-28, #273): a release holds an insight when one of its work items,
  concerned or about, is in it; so does a theme. A blocker outside the release is what its page does not show.
- **A work item put off counts among those that are held** (2026-12-27, #273), as "holds 4 open work items" must stay
  true to the letter. It does not count among those that "can start as soon as it is done".
- **On GitHub, the section that HERMES writes** (2026-12-27, #273). With one tracker, a refresh reads no link of GitHub,
  but the synchronisation writes them in the descriptions, which it keeps. Where HERMES only reads there is no such
  section, and "nothing to point out" would be false.
- **A look every 10 seconds rather than a word from each route** (2026-12-27, #273). Refreshes, edits, bulk edits,
  synchronisations and what HERMES reads by itself all change the cache: one that forgot to say so would leave a stale
  insight. The look reads a counter, and the page computes at once when it is opened first.
- **The page opens for every role** (R14), so the heading "Steer" of a role that may not read the work items is a
  link to it, no longer greyed (`application-theme.md` R4).
- **Moving a few work items is rarely enough** (2026-12-30, #256; measured again the same day, #220). The days that a
  release usually takes grow slowly with its open work items (`machine-learning.md` R64): without half of its work, a
  release of up to 81 open work items comes about a fifth earlier. Of 392 public releases with a chance under 50 %,
  moving half of the work brought none to 85 %; the chance gained 6 points in the median. The dates read from the
  forecast, which R64 used before, did no better: none of 251. It is enough only where the past releases of a project
  are very regular. The first idea, "move these 4 work items: 31 % becomes 86 %", is an exception. So HERMES suggests a
  move only when half of the work left is enough; otherwise it says what half would give, and the date.
- **The measures of K4 changed with the corrected dates** (2026-12-30, #220). Those of decision 0018, 25, 45 and 70 of
  100 held over 129 releases, were made with the first correction. With the dates of R64 as they are now, on the
  question that R7 asks, the sign tells more: late 60 times of 100 with it and 34 without, 26 points apart [19; 34], for
  4 [-1; 10] with the dates of the day before, and a squared gap of 0.230 for 0.263, -0.033 [-0.047; -0.022]. On the due
  dates of today, neither is better for certain: +0.022 [-0.007; 0.048]. The middle third gave way to two bands cut at
  50 %, where the sign starts, so that "without the sign" is what was measured without it.
- **One due date to replay K4** (2026-12-30, #256): the real due dates of past releases were often moved as they
  slipped, and few projects keep the first one. The median of the days that they took asks the same question of all of
  them, about half of which held it, so that the sign and its control both have cases.
- **The sign and its control, not their bands, on the project** (2026-12-30, #256): by bands, 20 cases each would ask
  for 60 past releases. On public projects the bands were measured, and are kept.
- **The page does not wait for a prediction** (2026-12-30, #256): each number of work items that K4 tries is a forecast.
  A release already pointed out is dropped at once when its work or its date changes, since the figure would no longer
  be true. On a tracker of 5,000 work items, with 500 left in one release and 90 past releases, the signs took 0.2 s.
- **Whole releases only, and those of a tracker** (2026-12-30, #256): the work items of a product release are in several
  trackers, whose forms cannot move them at once. Its K4 comes later in lot 2.
- **The demo holds an insight** (2026-12-27, #273): its work item 8 holds three others. A page that says "Nothing to
  point out" shows nobody what it is for.

### Open questions

None. The owner answered on 2026-12-26: lot 1 in Phase 7 right after the foundations of the product, lot 2 in Phase 8
with the corrected dates; five insights on their page and two on another.

### Impacts on existing specs

Those of lot 1 and of K4 are reported (`backlog.md` R11, R12, R15, R17; `machine-learning.md` § The corrected dates, as
built). Still to come:

- [`machine-learning.md`](machine-learning.md): R28 (its reasons feed K10, and its list leaves the report and "To do"),
  R50 (the drift is a reason), R66 (the panel of an insight).
- [`forecast.md`](forecast.md): R22 to R24 (the panel "Team flow" links to the insights), R20 (the go/no-go says the K4
  of its release).
- [`product.md`](product.md): R21 (K3 by the closeness of the
  texts).
