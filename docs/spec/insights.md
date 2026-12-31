# Insights: what the steering person does not see

_Role: the insights, true and measurable things about the work that nobody asked HERMES about: which ones exist, when
one is worth a line, how much it weighs, what HERMES suggests, how its reliability is measured, and what becomes of the
answer. Files covered: `core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Insight.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Facts.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/InsightAnswers.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Signs.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Trends.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Pace.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/InsightGate.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/InsightWeight.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/insights/Outcomes.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Insights.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/InsightSigns.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/InsightEffects.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/InsightOutcomes.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/InsightsPage.kt`; § Design names the planned ones. Tests:
`InsightKindsTest.kt`, `InsightsTest.kt`, `InsightWeightTest.kt`, `InsightAnswerTest.kt`, `InsightsBudgetTest.kt`,
`InsightsPageTest.kt`, `InsightGateTest.kt`, `SignsTest.kt`, `LateReleasesPageTest.kt`,
`LateProductReleasesPageTest.kt`, `TrendsTest.kt`, `PaceTest.kt`, `TrendsPageTest.kt`._

Status: approved by the owner on 2026-12-26; not implemented, except:

- lot 1, on 2026-12-27 (#273): the facts K1 to K3, their page, their weight by the number of work items, and their
  answers (R1 to R6, R10 to R12, R14 to R18);
- of lot 2, on 2026-12-30 (#256): K4 for the releases of a tracker, then for those of the product, the gate and the
  reliability (R7 to R9), and the weight by the chance of a release (R5); then K5 to K8; then the weight by the days
  that a P85 date moves (R5); then what came of the suggestions (R13). K9 was measured the same day and is not shown: it was right less than once in two (§ The
  kinds). K10, the pace that drops, came the same day too (#221).

Of lot 1, two things wait for another change:

- K3 and the figures by tracker (R15) are on the page, and nobody can see them until HERMES starts with several delivery
  trackers (`product.md` R43, #257). Since 2026-12-29, K3 follows the same work of `product.md` R21 and its answers (#258).
- On a GitHub repository that HERMES only reads, alone in its product, K1 and K2 are not checked: a refresh reads the
  links of the trackers in a product of several only (`product.md` R18). The page says so (R17).

What HERMES says of a tracker that is followed (a part of R15) came on 2026-12-30 too (#461).

Tickets: #256, #221 (K10), #273 (lot 1), #461.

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
    those of the insight. For a kind that predicts, it starts with what was counted (§ The sentences of the signs).
- **R3.** When a page of HERMES holds the subject of an insight, it shows it above its list, 2 at most by page (key
  `insights.perPage`), with a link to the others; the page of a release, which has no list, shows it under the card of
  its figures, which starts with the answer that the insight qualifies (`forecast.md` R17). "To do", "Releases", the
  page of a release, "Themes" and "Product" do so. The weekly report proposes the 3 heaviest, which the person keeps or
  removes before sending.
  - "Today" and the weekly report, which have room for one and for three, put K5 to K8 and K10 after the others, each group in the
    order of R5: a fact that asks for a decision today comes before what has grown for months.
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
  - The weekly report proposes the first 3 of the insights that it holds, whatever `insights.perPage` says, under
    the title "What HERMES sees", above its figures and, in a product of several trackers, once, above the report of the
    trackers. Each has its fact, what HERMES suggests and the link "Remove", and no button. The choice is in the address
    of the report (`remove`, repeated), beside its period, and nothing is written; a removed one brings in no fourth.
    The choice of the period and the filter "Tracker" keep it. What is removed is not on the page, which is what a person
    passes on.
  - A view opened by a share link (`exports-and-sharing.md` R11) shows no insight.
  - The home page, "Today", has no block: it says how many insights "What HERMES sees" shows, with the link to it, and the
    fact of the first, which is a K5 to K8 or a K10 only when there is neither a K1 to K3 nor a K4 (`skeleton.md` R36).
- **R4.** When no insight is in force, the page says "Nothing to point out. <n> kinds checked on <day>." HERMES never
  lowers a threshold to fill the page. When no kind could be checked (R17), it says "HERMES could not check anything."
  instead; when all those in force are put aside (R11) or rarely followed (R12), "Nothing else to point out." and the
  same count.
- **R5.** When insights are ordered, their **weight** is what the suggestion would change. First, those that change the
  chance that a release keeps its due date by 5 points or more, the largest change first; then those that move a P85
  date by 2 working days or more, the largest move first; then the others, by the number of open work items they
  concern. The change is computed by the same trials, with the same seed, with and without the suggestion. A kind whose
  effect the trials do not compute weighs its number of work items. At equal weight, the order is that of § The kinds,
  then of the trackers in the profile and of the numbers.
  - The trials weigh K4: the chance that its suggestion gives, less the present one. The cautious date that it suggests
    counts as a chance of 85 %.
  - They weigh the facts whose suggestion takes work out of a release, § What a suggestion changes to a release says which.
    From 5 points or 2 working days on, what the insight changes says it too: "Without #9, the cautious date of 0.1 comes
    8 days earlier, on 2026-10-12, and its chance to hold its due date goes from 52 % to 64 %."
  - They are computed in the background only, after the signs, and no page waits for them: until they are, the insight
    weighs its number of work items. An effect is dropped at once when the work left in the release or its due date
    changes.
  - Of the K7, the heaviest alone has the place of its weight, and the next ones come after all the other insights; likewise
    for the K8. A project where several subjects rise says so once, then what else is worth a line.
- **R6.** When a refresh ends, the insights are computed again, in the background. One that no longer holds leaves by
  itself. One that stays says since when: "seen for 3 weeks". Two insights with the same work item and the same
  suggestion make one, with both facts.
  - They are computed again too when the page needs them after the cache changed, so that a change made in HERMES counts
    at once.
  - In the background, HERMES looks every 10 seconds whether the cache, with the hierarchy, the moves and the links read
    beside it, or the day has changed, or the past of the releases that K4 rests on, from its start: what it reads by
    itself (`storage.md` R28) and an edit count as a refresh does. A failure is written once on the standard error, after
    "insights: ", and the next look tries again.
  - Likewise, a K5 to K8 stays while it is computed again, as long as its work items keep their state, their release and
    their labels: giving a release to those of a K6 takes it away at once. A K5 and a K10 are about no work item, and stay.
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
  - K5 to K8 are replayed on past days, with the work items opened by then, on the days that § The kinds gives: they are
    far enough apart for two outcomes never to share a day, since cases that overlap would make the interval too narrow.
    A day on which the project had fewer than 60 work items is no case. K10 is replayed so in each tracker.
- **R8.** When the project has 20 past cases or more of a kind, its gate and its reliability come from them: "right 31
  times of 40 here; without this sign, the same came true 14 times of 40". Below 20, they come from the measures on
  public projects, and HERMES says so: "right 69 times of 100 on public projects; without this sign, the same came true
  34 times of 100: not measured here yet". A fact says "read in the trackers on <day>".
  - With 20 cases with the sign and fewer than 20 without, the control stays the public one, and HERMES says so.
  - K5 to K8 and K10 have one gate for the whole product, whose trackers bring their cases together.
  - The public measure is said for 100 cases, whatever their number; the gate reads the numbers.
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
  - The due dates of a release of the product have one form, for all the milestones that must move (`product.md` R68). A
    milestone whose date HERMES cannot change, because it only reads its tracker or because the tracker does not list it, is
    named by the insight and by the form, with the day to ask for: "HERMES cannot change the due date of 2.0 · lib: ask its
    team to move it to 2027-04-11."
  - Where no form makes the change, for K5, K7, K8 and K10, the button opens the list of the work items to look at. It asks
    for the right to answer only; who may not answer has the link to that list in its place.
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
- **R13.** When a person answers an insight, by its button or by putting it aside, HERMES keeps what it said that day: the
  fact and what it changes, with the chance and the cautious date of a release. The panel "What came of it" of the page
  gives, for the last 10, what HERMES said, what was done, and what happened since. It says what came after, never that the
  suggestion caused it.
  - **Applied is a button, followed is a change.** The answer "applied" (R10) says that the button was pressed; the form may
    not have been sent. A suggestion is **followed** when the tracker shows the change that it asks for, within 4 weeks of
    the answer, whoever made it, and even after "Later" or "Not useful". § What came of a suggestion gives the change of
    each kind, what was hoped for, and the day on which HERMES says whether it came: the same for what was followed and for
    what was put aside.
  - "1.0 has a chance of 24 % to be done by its due date, 2026-06-12. As planned, its cautious date is 2026-07-01, 19 days
    late." Then: "2 work items had left it on 2026-05-12. Its chance was then 58 %." Then: "It was done on 2026-06-10, by its
    due date, 2026-06-12. As hoped."
  - The button of a K5, a K7, a K8 or a K10 opens a list, and no change of the tracker is that of its suggestion: HERMES says that
    the list was opened, never that the suggestion was followed.
  - A button pressed whose change the tracker does not show within 4 weeks is said so, and counts on neither side.
  - Above these 10, each kind that has an outcome says how often what was hoped for came, for the suggestions followed (or the
    lists opened) and for those put aside: "Followed: 4 of 5, 3 of them with a later due date. Put aside: 1 of 3." These are
    counts, without a percentage. Under them stands "This says what came after, not why: what was followed and what was put
    aside are not the same work. With few cases, a difference may be chance."
  - The panel is after "Rarely followed here"; it is open once an outcome is known, and absent while nothing was answered. Who
    may not read the work items does not have it (R14).
  - An insight has one case at a time. Until the change is seen, another answer than the first one starts it again, with the
    forecast of its own day; the same answer keeps that of the first day. "Show again" of an insight put aside removes it. A
    new answer after the outcome is a new case.
  - What happens is read in the background, after the signs, when the cache or the day has changed, only while a case has
    no outcome. No page and no refresh waits for it.
  - What is counted over the days after the answer, for K5 to K8 and K10, is read once each of its trackers was read after the
    last of these days: until then, what was opened or done in them is not all known.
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
  - Of a tracker that the page leaves out, the work items taken in "To do" (`work-queues.md` R43) are read by K1 to K3, and by these alone. What one
    of them waits for in its tracker, and that nobody took, makes it wait as a request does. Once it is closed it is read no more, and
    what came of an insight about it is still told (R13).
  - In lot 1, K3 is the kind that needs two trackers.
  - K5 to K8 are computed over the work items of the whole product first. A sign that the whole does not show is looked
    for in each tracker, and those that show it make one insight, over them alone, or one each where they do not show it together; the others
    are not in it. Each insight gives the figure of each tracker that it covers. K10 is computed in each tracker alone, and
    makes one insight for each where the pace drops: a pace is that of the people who work there. A theme or a type of two trackers is the same one as `product.md`
    R27, its answers included, and R16 say.
  - **A tracker that is followed** is one whose `parts` leave `queues` out while another tracker of the product has it: the team does not
    work there. HERMES says of it what concerns the work items of the others, those taken in "To do" from it among them, and suggests
    nothing that only the team of that tracker could do. Where no tracker of the product is in "To do", nothing says who works where, and
    every kind is looked for in each.
    - *K1* is about one of its work items when it holds 3 work items of the others or more, which alone are counted and named. One of the
      others holds its work items as it holds any.
    - *K2* is about what a work item of the others waits for; a circle has one of the others at least. *K3* is about the open work items of
      the others that are done there, and not the other way round.
    - *K7* covers it as any other tracker: it counts what comes in, and asks to look for a cause.
    - *K10* is looked for there when an open work item of the others waits for one of its own that is open. What it says and what it was worth
      are the same, and what it suggests is not (§ The sentences of the signs).
    - *K4, K5, K6 and K8* are not looked for there, and what they count in the others leaves it out. A release of the product that is made
      there in part has its K4, which moves the work items of the others alone.
    - "What HERMES checks" says it under each of these kinds, under K4 for a tracker that is in "Releases" only: "lib: Not looked for: this tracker is not in “To do”, and only the team that works
      in it could act.", and under K10 "lib: Not looked for: this tracker is not in “To do”, and none of your open work items waits for one of
      its own."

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
    work items at least, or that the project has no past release to learn from yet, with the size that makes one: a
    project that closed twenty small ones has none, and so no chance to give (`machine-learning.md` R65).
  - A release of the product whose due date has not passed and that HERMES cannot count whole (`product.md` R67) has no
    chance. The line of K4 names those and says why, tracker by tracker: "The product releases that HERMES cannot count
    whole are not checked: Spring. lib: the last refresh did not read the parents of its work items."
  - With several trackers, the line names those that were not checked. A kind that none of them allows is not counted
    among those that were checked (R4).
  - K5 to K8 and K10 need the work items of the cache alone: they are there with the learning and its record off. That of K5 to K8 says
    that a prediction needs 60 work items at least, in the whole product, or, until they are computed for the first time,
    that HERMES is computing it.
  - Where the past of the product is too short for one of K5 to K8 (§ The kinds), its line says what is missing, then the first day
    on which it may be checked, when the work items known today give one: "Not checked: this sign needs 30 weeks of past. It
    can be checked from 2027-07-14 at the earliest." Such a kind is not counted among those that were checked (R4).
    - K5: 12 weeks since the first work item. K7: 30 weeks since it.
    - K6: 20 work items that were still open after 180 days, opened 360 days ago or more. A project of 360 days or more where
      fewer than 10 open ones are 180 days old is checked without them: it has nothing of that age to point out.
    - K8: a subject with 20 work items opened 90 days ago or more, in the 2 years that are read, and 20 without it.
  - A tracker that is followed has its own lines (R15).
  - K10 needs, in each tracker, what says its usual pace. The line names each tracker that lacks it: "Not checked: the usual pace
    needs 60 work items, and 29 weeks of past with work done in 4 of them at least." From 22 November to 23 January, it says "Not
    checked from 22 November to 23 January: this sign was not measured at the end of a year.", for a tracker alone when its
    3 weeks end in that time.
  - K7 and K8 need the themes or the types. Where the profile names neither, their line says "Not checked: the profile
    names no theme nor criterion (key dependencies.themes).", with the link to that setting.
  - Without a label in `insights.postponed`, the line of K2 says that HERMES does not know which work items are put off,
    with the link to that setting.
  - The object belongs to the product: the `context` of a tracker may not hold it (`product.md` § Interfaces).
- **R18.** When a kind is added to HERMES, it comes with its condition, its suggestion, its weight, and, if it predicts,
  its control and its replay on public projects, with the figures in § The kinds.

### Business rules and data

#### The kinds

Bounds in brackets are the lowest values accepted. The figures of K3 are those of decision 0020; those of K4 to K10 were
measured with the conditions written here.

| Kind | Nature | Lot | When it holds | What HERMES suggests | Right, against the control |
|---|---|---|---|---|---|
| K1. Holds the others | fact | 1 | An open work item that is not in progress, and that nothing holds itself, holds 3 (≥ 2) open work items or more, directly or by a chain of blockers | "Take <item> first, or remove the link if it no longer holds." | |
| K2. The plan contradicts itself | fact | 1 | A work item is planned in a release that ends before the one of its open blocker; or its blocker is marked as postponed and it is not; or its blocker was closed without being done (`product.md` R12); or open work items wait for each other | "Move <item> after <blocker>, or remove the link." for the first; § The sentences of the facts gives the others | |
| K3. Already done elsewhere | fact | 1 | Two work items of two trackers are the same work (`product.md` R21), one is done for a day or more, the other is open | "Take what was done in <item>, or close this one." | open 90 days later: 34 of 100 |
| K4. The release holds too much | predicts | 2 | The corrected chance of the due date (`machine-learning.md` R65) is under 50 % | "Move <n> work items to the next release, or the date to <P85>": the smallest number that brings the chance to 85 %, taken from the end of the order of "To do", among those that hold nothing in this release | late 69 of 100 under 33 %, 52 from 33 to 49 %, 34 from 50 % on |
| K5. The open work grows | predicts | 2 | Over 12 weeks, the mean of what is opened minus what is closed, by week, is 2 standard errors or more above 0 | "Sort what comes in, or close what will not be done." | 78 of 100, 68 |
| K6. Will not be done | predicts | 2 | 10 open work items or more, that nobody planned nor waits for, have an age at which 15 % or fewer were done within 180 days here; one insight for all | "Go through them: close them, or give them a release." | 93 of 100, 75 |
| K7. A subject rises | predicts | 2 | A theme or a type has 4 new work items or more in 4 weeks, twice its mean of the 26 weeks before or more, with a probability under 1 % for that mean | "Look for one cause behind these <n> work items." | 66 of 100, 43 |
| K8. A subject takes longer | predicts | 2 | Over 2 years, a theme or a type with 20 work items or more has a share done within 90 days lower than the others, by 3 standard errors or more | "Cut the work items of <subject> smaller, or plan them earlier." | 87 of 100, 72 |
| K9. A work comes back | predicts | 2 | Not shown: right less than once in two. 3 work items or more, opened in 3 different fortnights within a year, have close texts | | 39 of 100, 1 |
| K10. The pace drops | predicts | 2 | In a tracker, fewer work items were done in 3 weeks than 95 of 100 draws of 3 weeks among the 26 before give; never from 22 November to 23 January | "Look at what holds the work, its bottlenecks and its stuck work items, and plan less for the next 4 weeks." | 80 of 100, 51 |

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
- **K4 reads the releases of the product too** (`product.md` R29), in a product of several trackers: those that are not
  set aside, whose count is complete (R67 there), made in trackers that the page covers, with work left and a due date
  that has not passed. The chance, the cautious date and what each becomes are those of their page and of its "What if"
  (R35 and R67 there). They are the chances of the whole: a release of the product is late as soon as one of its
  trackers is.
  - What moves comes from the end of the "To do" of the whole product, whatever the tracker; then the work items of a
    tracker without which the chance is 85 % all the same stay, one tracker after the other. Each one goes to the next
    release **of its own tracker**, which HERMES names; that release is never one of those that the product release is
    made of. What a parent brings stays: no release that one would move it to takes it out of its parent.
  - The past is that of the product: its gate and its reliability come from the delivered releases of the product from 20 on,
    and from the public projects below, whose figures are those of releases of one tracker: HERMES says so. The 60 work
    items are those of the whole product.
  - **The same trouble is said once.** A release of a tracker that a release of the product is made of, due on the same
    day, is not pointed out beside it, and the pages of the first one show the insight of the second. Due on another
    day, it asks another question, and both are said.
  - **The date moves everywhere at once.** A milestone of the release moves with it when it is open in its tracker, has work
    left and is due on the same day: to the cautious date of the whole. One due on another day moves too while its own K4
    stands: to its own cautious date, that of the whole at the latest. Without them, the same trouble would come back
    as one insight for each tracker left behind.
  - **What waits for another tracker is named.** The chance counts the work left, not what waits for what. When a work item
    of the release waits for one of another tracker planned after the cautious date (`product.md` R36), the suggestion ends with it:
    no date of this release holds while it stays there.
- **The figure of a K4**, which "Not useful" watches (R11), is the number of days between the due date and the corrected
  cautious date: 3,650 when that date is beyond the 10 years of the forecasts.
- The three measures of K4 are those of 737 releases of 49 public projects, none of which gave a constant of the
  corrected dates, asked the question of R7: late 69 times of 100 [63; 76] under 33 % (183 releases), 52 [46; 59] from
  33 to 49 % (209), and 34 [30; 38] from 50 % on (345), which is the measure without the sign. HERMES gives the measure
  of the band that the chance falls in. The band from 33 to 49 % is the least sure. On the due dates that GitHub gives
  today, which some projects moved since, the same three are 53, 42 and 33 times of 100 (335 releases of 38 projects).
- **K5 to K8 read the cache**: when each work item was opened and closed, its labels of today, its release. A refresh reads
  every work item of a project, closed ones included, so that nothing of the past is missing. One without a day of
  opening is not counted; one closed on an unknown day counts as closed since it was opened.
- **K5**: a week is 7 days, the last one ending on the day of the check, and the project has its first work item 12 weeks
  ago at least. Closed counts whatever the reason. The statement, "it still grows", came true when more was opened than
  closed over the next 12 weeks. It is replayed every 12 weeks.
- **K6**: of the work items that reached an age here, 180 days ago or more, the share done within the next 180 days, one
  closed without being done (`product.md` R12) counting as not done. The age is the lowest one, by steps of 30 days from
  180, from which on this share is 15 % or less at every age that 20 work items or more reached. **That nobody planned**:
  without a release, not in progress, not marked as postponed: these were decided. **That nobody waits for**: no work item
  still to do, in any tracker of the product, waits for it directly, as far as HERMES knows the links (R17); K1 may say to
  take that one first. The statement, "it will not be done", is replayed once, 180 days ago, on every work item open that
  day, planned or not, the release of that day not being known: the sign is an age from that one on, when 10 or more have
  it. One that a work item opened by then and still to do today waits for is without the sign: what a closed one waited
  for is not read. It came true when the work item is not done since.
- **A subject** of K7 and K8 is a theme (`dependencies.themes`), or a value of a criterion of the profile
  (`categorisation.md` R1), such as its type, that says neither a state, a priority, an importance, an acceptance nor that
  the work is put off or left out of "To do". Of two subjects whose work items are all in one, the one with more of them
  is said; with the same ones, the more precise, whose name is longer.
- **K7**: the 4 weeks end on the day of the check. The usual number is the mean of the 26 weeks before, for 4 weeks; the
  probability is that of a Poisson law of that mean to give as many or more. A subject without any work item in these 26
  weeks is new, and has no usual number: HERMES says nothing of it. The first work item of the project is 30 weeks old at
  least. The statement, "it stays above its usual number", came true when more than that number came in the next 4 weeks.
  It is replayed every 4 weeks. The control is made of the subjects with 4 new work items or more in 4 weeks that do not
  show the sign: with quiet subjects in it, any sign would beat it.
- **K8**: the work items are those opened in the 2 years that end 90 days before the check, so that each had its 90 days;
  those closed without being done are left out, and the others, those without this subject, are 20 at least too. One at
  least of the subject is open. The statement, "it is still slower", came true when the share done within 90 days of the
  subject was lower than that of the others among the work items opened in the next year, 5 at least on each side. It is
  replayed every year. The control is made of the subjects that were slower by less than 3 standard errors.
- **A burst**: the work items opened on a day when one account opened 30 or more within an hour are left out of K5 and K7,
  and the panel of the insight says which day.
- K8 warns, in its origin, that the labels are those of today: a label put on because the work dragged on makes its
  subject look slower than it is.
- **What K5 to K8 change, and weigh** (R5): K5, the open work in 12 weeks at this pace; it weighs what the 12 weeks added.
  K6, its share of the open work; it weighs its work items. K7, the new work items expected in the next 4 weeks, 2.5 times
  the usual number, which is what followed the sign on public projects; it weighs those of the last 4 weeks. K8, how many
  more would have been done within 90 days at the pace of the others; it weighs its open work items. The figure that "Not
  useful" watches (R11) is the weight, and for K8 the points between the two shares.
- The measures of K5 to K8 are those of 32 public projects and 87,016 work items, read on 2026-12-30 by the code that
  HERMES runs; an interval is at 95 %, by projects drawn again. A public project has no profile: its subjects are its labels,
  less those whose name says a state, a priority, a wait, a review, a size, a call for help or a planned release. These
  files name no author either: a burst was read over all accounts together. Nor do they hold the links of the trackers: K6
  read those that a description gives ("blocked by #12", "depends on #12"), which 177 work items have, and 3 old ones lost
  the sign, all 3 still open 180 days later. So the figures of K6 hardly say what this condition is worth.

  | Kind | With the sign | Without it | Decision 0020, on 8 to 16 projects |
  |---|---|---|---|
  | K5 | 186 of 237, 78 of 100 [70; 85] | 637 of 937, 68 [63; 73] | 89 [73; 95], 67 |
  | K6 | 10,286 of 11,040, 93 [86; 97] | 2,459 of 3,262, 75 [64; 84] | 94 [91; 97], 72 |
  | K7 | 885 of 1,332, 66 [60; 72] | 1,607 of 3,703, 43 [42; 45] | 71 [67; 74], 35 |
  | K8 | 202 of 232, 87 [82; 92] | 240 of 334, 72 [69; 76] | 92 [85; 97], 68 |

- **K10**: done is closed, but not without being done (`product.md` R12); what is almost finished and still open is not done yet,
  as closings are what was measured. The 3 weeks are the 21 days that end the day before the tracker was last read, which is the last whole
  day that HERMES knows. The 26 weeks before them are counted from day to day too. They say what is usual: three
  of them are drawn, the same one several times if it comes so, and added. Every draw is counted, 17,576 of them, so that nothing
  is random. The pace drops when the 3 last weeks bring less than the smallest number that 5 draws of 100 reach or stay under;
  where that number is 0, nothing can drop. **The usual number** that HERMES says is the middle of these draws: half of them give
  as much or less.
  - It takes 60 work items and 29 weeks of past in the tracker, and work done in 4 of the 26 weeks at least.
  - The statement, "less than usual will be done", came true when the next 4 weeks brought less than the middle of what 4 weeks
    drawn among the same 26 give. As much is not less. It is replayed every 4 weeks, in each tracker. The control is made of the days on
    which the pace could drop and did not.
  - **Nothing from 22 November to 23 January.** Work stops at the end of a year: a day whose 3 weeks or whose next 4 hold one from
    20 December to 3 January was no case of the measure. HERMES says nothing there, and says that it does not.
  - **As last year.** When the pace dropped at the same time a year before too, 364 days earlier, by what was known then, the
    fact says so: "as last year at the same time". Where HERMES does not know that time, or where the pace held, it adds nothing.
    It never says that a holiday explains a drop.
  - **The days off of the profile** (`forecast.md` R15) that would have been worked on in these 3 weeks are counted and said. They
    change neither the sign nor the usual number, as the weeks that the forecasts draw are not corrected for them either.
    Where some come from the example profile, "Where this comes from" names them, as under the projected ends (R16 there).
  - It weighs how many fewer were done than usual, which is also the figure that "Not useful" watches (R11).
  - **It does not say that a release will be late**, and HERMES writes it. On 52 public projects, 243 releases had the sign at the
    middle of their life: 45 of 100 ended after their median date, and 44 of the others, 1 point more [-6; 11].
- The measure of K10 is that of 137 public projects, none of which chose anything, read on 2026-12-30 by the code that HERMES runs.
  43 others had chosen 3 weeks: with 1 week, the sign and its control were 14 points apart, with 2, 26, and with 3, 27.
  115 of the 137 have a day to judge and 103 show the sign. It was right 579 times of 726, 80 of 100 [77; 83], and the same came true 3,547
  times of 7,009 without it, 51 [49; 52]. Of 73 projects with 5 signs or more, 67 were right more often than their control, and 4 less than once in two.
  - A project has about 1.5 new signs a year, and shows one 6 % of the weeks. The 4 weeks after it bring 0.59 of the usual
    number, in the median, for 0.89 without it.
  - *In summer*: the sign was there on 13 and 12 % of the days of July and August, for 7 to 11 % of those of the other months. It was right
    86 times of 100 then, 54 without it. Without these two months, 78 [74; 81] and 50.
  - *Under 2 work items a week*, it was right 67 times of 100, 42 without it, over 33 signs only.
- **K9 did not pass.** Decision 0020 gave 58 of 100, on a closeness that HERMES does not have. With the one of
  `product.md` § Business rules, the bar was chosen on 8 projects, 0.65, where the sign was right 15 times of 25, then read
  once on 24 others: another work item as close came within 90 days 66 times of 168, 39 of 100 [32; 45], for 1 of 100
  without the sign. What it finds is real, such as the checklist of each release or the same crash, but it comes back
  later than that as often as not.

#### What a suggestion changes to a release

The trials read how much work remains in a release, neither its order nor what waits for what (`forecast.md` R4, R8).
So they weigh a suggestion when it takes work out of a release (R5):

| Fact | What leaves its release | Weighed |
|---|---|---|
| K1 | nothing: taking a work item first changes the order alone | by its number of work items |
| K2, a release that ends before, for one work item that waits | the one that waits, which moves after its blocker | by the trials |
| K2, a release that ends before, for several | nothing: their blocker joins the release that ends first, and "What if" takes work out only | by its number of work items |
| K2, postponed, not done, a circle | nothing: a label or a link changes | by its number of work items |
| K3 | the open work items, which are closed | by the trials |

- The dates and the chance are those that the page of the release gives first, and what they become is what its "What
  if" answers without these work items (`machine-learning.md` R49), at the same seed. A release that HERMES does not
  show, or that has no date to come, has no effect.
- When the work items of a K3 are in several releases, the effect said is the heaviest one.
- A release where nothing would remain ends today, with a chance of 100 %. A cautious date beyond the 10 years of the
  forecasts moves by no day.
- The rank counts working days (`forecast.md` R9); the sentence gives calendar days, as "What if" does.

#### What came of a suggestion

| Kind | Followed: what the tracker shows within 4 weeks | What was hoped for | Read |
|---|---|---|---|
| K1 | the one that holds the others is started or done, or none of them waits for it any more | one at least of the work items that waited is done | after 90 days |
| K2 | the plan no longer contradicts itself, while the work on both sides is still to do | the same as K1 | after 90 days |
| K3 | the open ones are closed | the same thing: they are closed | after 90 days |
| K4 | open work left the release, or its due date is later | nothing is left in it on its due date | after its due date |
| K5 | nothing: the list was opened | no more work items opened than closed over the next 12 weeks | after 12 weeks |
| K6 | one of these work items at least is closed or has a release | half of them at least are | after 180 days |
| K7 | nothing: the list was opened | no more new ones than the usual number of that day over the next 4 weeks | after 4 weeks |
| K8 | nothing: the list was opened | of what is opened in the next year, a share done within 90 days no lower than that of the others | after a year and 90 days |
| K10 | nothing: the list was opened | as many work items done as usual over the next 4 weeks, or more | after 4 weeks |

- For K4, K5, K7, K8 and K10, what was hoped for is that the statement of their replay (§ The kinds) does not come true.
- **The due date of a K4** is that of the day of the answer when it was not followed. When it was, it is the one that the
  release had at the end of the day on which the change was seen. One that is put off again later is judged on this one: a
  release that slips each time would always be on time. After the first due date, no change counts as following.
- **What was left on the due date** is the work items of the release still to do, and those done after that day. It is read
  at the first look after it, and kept: what moves out afterwards changes nothing. A release whose milestone is closed, with
  nothing left in it, is read before its due date. A work item closed without being done counts nowhere.
- **The chance after the change** is the corrected one that the signs gave the release on the day the change was seen. Without
  one, HERMES says the change alone. Both days are said: other things may have changed between them.
- **A K2 whose waiting work is put off too** has nothing more to hope for: HERMES says so, and counts it on neither side.
- **A K3 that is followed** has no count: closing the copy is both the change and what was hoped for. Only what was put aside
  tells something: "Put aside: 1 of 3".
- **Outcomes that cannot be said**: the work items or the release are no longer there, nothing was done in the release, or a
  subject has fewer than 5 work items on a side (K8). HERMES says it, and counts them nowhere.
- What HERMES said is kept as its page wrote it, in the language of that day. The work items are kept by the address of their
  tracker, which outlives the name that the profile gives it.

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

When the work item that the others wait for is of a tracker that is followed (R15), what HERMES suggests is something else; the rest of
the sentences is the same:

| Fact | One work item waits | Several wait |
|---|---|---|
| K1 | | Ask the team of lib#8 when it will be done, put it in “To do” if you do it yourselves, or remove the link if it no longer holds. |
| K2, a release that ends before | as above | Move them after lib#8, or remove the links. |
| K2, postponed | Put app#9 off too, ask the team of lib#8 when it will be taken up again, or remove the link. | Put these work items off too, ask the team of lib#8 when it will be taken up again, or remove the links. |

When the trials weigh the suggestion (R5), "What it changes" goes on with one of these:

| Effect | What it says |
|---|---|
| on the cautious date and the chance | Without #9, the cautious date of 0.1 comes 8 days earlier, on 2026-10-12, and its chance to hold its due date goes from 52 % to 64 %. |
| on the cautious date alone, without a chance that changes | Without #9, the cautious date of 0.1 comes 8 days earlier, on 2026-10-12. |
| on the chance alone | Without #9, the chance of 0.1 to hold its due date goes from 52 % to 64 %. |
| nothing remains | Without #9, nothing remains to do in 0.1. |
| not computed (§ Errors and edge cases) | Effect on the dates of its release not computed. |

The release is a link to its page, with the name of its tracker when the product has several. "Where this comes from" then
says "These figures come from the same trials, with and without this work, as on the page of the release.", with the link
"Compare 0.1 with this change" to its "What if"; for a K2, it adds "The release that takes it ends later, by days that
HERMES does not compute."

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
| K4, a release of the product | The product release Spring has a chance of 41 % to be done by its due date, 2027-02-15. | the same | Move app#12, app#15 to 1.5.0 · app. Move lib#3 to 2.1 · lib. Its chance becomes 85 %. Or move its due date to 2027-04-11. "Take lib#3 out of Spring." where no release follows. With one tracker to move from, the sentence is that of a tracker: "Move app#12, app#15 to 1.5.0 · app: its chance becomes 85 %." |
| K4, a release of the product with work that waits for another tracker beyond its cautious date | the same | the same | … On that day, app#4 would still wait for another tracker: move it to a later release too. |
| K4, no date within 10 years | the same | As planned, its cautious date is more than 10 years away. | Take work out of it, or give it another due date. |
| K5 | The open work grows: 38 work items opened in 12 weeks, 21 closed. | At this pace, 142 work items will be open in 12 weeks, for 125 today. | Sort what comes in, or close what will not be done. |
| K6 | 34 open work items that nobody planned are 14 months old or more: at that age, 6 of 100 were done within the next 6 months here. | They are 41 % of the open work. | Go through them: close them, or give them a release. |
| K7 | "login" rises: 8 new work items in 4 weeks, for 1.5 usually. | Expect about 4 more in the next 4 weeks. | Look for one cause behind these 8 work items. |
| K8 | "reports" takes longer: 28 % of its work items are done within 90 days, for 64 % of the others. | At the pace of the others, 15 more of its 42 work items of the last 2 years would have been done within 90 days. | Cut the work items of "reports" smaller, or plan them earlier. |
| K10 | The pace drops: 4 work items done in 3 weeks, for 12 usually. With several trackers, "The pace drops in hermes: 4…"; when it did so a year before too, "The pace drops, as last year at the same time: 4…". | The next 4 weeks usually stay under the usual pace too. It does not say that a release will be late: on public projects, releases were not late more often after such a drop. With days off: "3 of the 15 working days of these weeks were off in the profile." | Look at what holds the work, its bottlenecks and its stuck work items, and plan less for the next 4 weeks. |
| K10, no workflow state in the profile | the same | the same | Look at what holds the work, and plan less for the next 4 weeks. |
| K10, a tracker that is followed (R15) | the same | the same | Expect less from it for the next 4 weeks: 3 of your open work items wait for one of its own. |

The release is a link to its page, and bears the name of its tracker when the product has several, on the buttons too: the
releases of one version often have the same name in each tracker.

Over several trackers (R15), the fact of a K5 to K8 ends with the figure of each: "By tracker: +12 in hermes, +5 in
kairos." for K5, what was opened less what was closed; the number of work items for K6 and K7; the share for K8.

In the sentence of a K10, "its bottlenecks and its stuck work items" leads to the panel "Team flow" of the page "Work items" (`forecast.md` R24), for
its tracker alone. The panel lists the open work items by their state: where the profile names no workflow state, it has neither, and the sentence does without.

"Where this comes from" of K5 to K8 and K10 starts with what was counted:

- K5: "Counted by week: over these 12 weeks, more was opened than closed, beyond chance."
- K6: "Of the 63 work items that reached 14 months here, 4 were done within the 180 days that followed. Those in a
  release, in progress, put off, or that another open work item waits for are not counted." An age is in months of 30 days.
- K7: "Usually: the mean of the 26 weeks before. By chance, so many would come less than once in 100. The labels are those
  of today."
- K8: "Over the work items opened in the 2 years that end 90 days ago: 12 of 42 of this subject, 88 of 137 of the others.
  The labels are those of today: one put on because the work dragged on makes its subject look slower than it is."
- K10: "Counted over the 3 weeks up to 2027-03-16, the last whole day that HERMES knows. Usually: the middle of what 3 weeks drawn
  among the 26 before give. Done is closed: what was closed without being done, or is almost finished and still open, is not
  counted." Then, with such days off: "Some of the days off of the profile come from the example profile: the public holidays of
  FR, 2026-05-15. Write yours on the page "Settings"."
- K5 and K7, after a burst: "Not counted: what one account opened in a burst on 2026-12-01."

Then come the work items: the oldest first for K6, those that rise for K7, the open ones of the subject for K8, none for
K5 and K10.

"Where this comes from" of K4 says that the chance is the one of the page of the release, with the link to it, which compares
the release as it is with what HERMES suggests ("What if"), then the work items to move. Where the links were not read
(R17), it says that HERMES does not know what waits for what, and to check before moving. Under the public measure of a
release of the product, the insight adds "measured on releases of one tracker, not of a product".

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
| K4, a release of the product | the first one for each tracker and release that work items leave: "Move 3 work items to 1.5.0 · app", "Take lib#3 out of 2.0 · lib" | the same, on the list of that release |
| K4, a release of the product | "Move the due dates of Spring to 2027-04-11" | on its page, the form of the due dates: a box ticked and a day for each milestone that must move, and for the due date given by hand (`product.md` R68) |
| K4, a release of the product of which one date alone moves | "Move the due date of 2.0 · app to 2027-04-11", the release of the tracker that gives its date (`product.md` R30); "Move the due date of Spring to 2027-04-11" when it was given by hand, and for who may not change the releases of the trackers | the form of the release, as above; the form "Change this release" of its page, with this due date (`product.md` R68) |
| K5 | "Open the open work items" | nothing: on "Work items", the open ones |
| K6 | "Tick these 34 work items", or "Tick the 50 oldest" from 51 on | on "Work items", the open ones, with these ticked, for the release of the form of the selection (`backlog.md` R11), left to choose |
| K7, K8 | 'Open the work items "login"', for each tracker that has some | nothing: on "Work items", the open ones with this label |
| K10 | "Open what is in progress" | nothing: "To do", for its tracker alone, which starts with what is in progress (`work-queues.md` R3) |
| K10, when nothing is in progress in its tracker, or when its parts leave "To do" out | "Open the open work items" | nothing: on "Work items", the open ones of its tracker |

"Remove the link" stands in "Where this comes from", beside each work item that waits directly for another one of the
insight, whatever the fact, when the form can remove the link: HERMES may write descriptions there, and that of the work
item names the blocker, of the same tracker. The panel is open when it holds the only buttons. Where no form can be sent
(R10), the link "Open #8 in the tracker" takes the place of the button, as it does for a K1, and for a K2 of several work items, whose blocker is
of a tracker that is followed (R15), even one that HERMES writes to; for K2, not done, and a circle, it stands above
the panel and leads to the first work item that waits.

K6 ticks the work items of the trackers that HERMES may write to; without one, or without the right, the link to the list
takes the place of its button. No form closes several work items at once: each line of the list leads to the form that
closes one.

#### Where an insight is shown

| Page | The facts it holds |
|---|---|
| "To do" | K1, K2 except a release that ends before, K3 |
| "Releases" | K2, a release that ends before; K4 |
| the page of a release (`forecast.md` R17) | its own K4, that of a release of the product that it is a part of, and the facts that are about a work item of this release, or concern one; its go/no-go (R20 there) says the fact of the first of these K4 under its checks |
| the page of a product release (`product.md` R67) | its own K4; K1 to K3 that are about a work item that it counts, or concern one |
| the report of a theme (`themes.md` R8) | K1 to K3 that are about a work item of this theme, or concern one; its own K7 and K8 |
| the page of a subject (`product.md` R64) | K1 to K3 that are about a work item of this subject, or concern one; its own K7 and K8 |
| "Themes" | K7 and K8 about a theme |
| "Product" (`product.md` R44) | those about work items of two trackers or more, a K5 to K8 that covers two or more included; the K4 of a release of the product |
| the weekly report (`weekly-report.md` R1) | all |

K5, K6 and K10 are about the work as a whole: "To do", which is a list to follow, does not hold them, nor a K7 or a K8. A K10,
which is that of one tracker, is on the page of the insights, "Today" and the weekly report.

#### Example

On the suite, on the morning of 2026-12-26, K1 gives:

> **hermes#30 holds 4 open issues, and is marked "deferred".** It holds hermes#220 directly, then #221, #222 and #223:
> the four waves of Phase 8. Take hermes#30 first, or remove the link if it no longer holds. _Read in the trackers on
> 26 December._

#### Read on the suite

On 2026-12-30 (#256), HERMES read the 379 issues of the three repositories and pointed out nothing: no open issue held three others
that day. Replayed on five days of December, with the links of 30 December, it had something to say on four of them. Six insights
stood, all true once read in the trackers:

- K1 on wip#23, hermes#114, wip#26, hermes#257 and hermes#220, which each held three open issues or more;
- K3 on wip#73 and Kairos#388, still open while the same work was done in hermes#232.

What this says of each kind:

- **K1 and K3 are useful, judged by reading**, one by one, and not by a measure: nobody counted what would have been done without them.
- **No kind that predicts has proved useful here yet.** The past of the suite is too short for K5 to K8 (R17), and K4 needs a due date, which no
  open milestone has.

### Errors and edge cases

- *First start, or a project of under 60 work items*: only the facts are computed. For K5 to K8, the 60 work items are
  those of the whole product; for K10, those of each tracker. The line of a kind that predicts says
  "Not checked: a prediction needs 60 work items at least."
- *A tracker could not be read*: its insights keep the day of its last reading. One that was never read is named after
  the day: "Read in the trackers on 2026-03-18, without web".
- *A tracker was not read for days*: its K10 is that of the last whole day before it was read. Counted up to today, the days that HERMES
  does not know would look like a drop.
- *A burst of imported work items*: a day with 30 new work items or more by the same account of a tracker within an hour
  is left out of K5 and K7, and said in the origin.
- *A cycle of blockers*: K1 counts each work item once. The cycle itself is a K2: "These <n> work items wait for each
  other."
- *A hundred insights in force*: the page shows 5 and folds the rest; no page shows more than its bound.
- *The insights cannot be computed*: another page is shown without their block (R3), and HERMES says why in the
  background (R6).
- *The suggestion cannot be written* (a read-only tracker, a missing capability, no right): the button gives way to the
  link to the work item in its tracker.
- *The insight no longer holds when its answer arrives*, or its button names a form that it does not open: nothing is
  kept, and the notice says "This insight no longer holds."
- *No release of the product is delivered yet*: K4 has no chance to give for them (`product.md` R35). Its line says "The
  product releases are not checked: there is no past one to learn from yet, of 8 work items at least done over 14 days
  at least. The chance to hold a date comes with the first one.", once one could be checked; the releases of the trackers are checked all the same.
- *The tracker of the work item to move has no open release of that name*: no button proposes the move, and the link to
  the work item in its tracker takes its place.
- *The links of a tracker are no longer read* (R17): no K1 nor K2 counts as followed meanwhile.
- *HERMES was not started for weeks*: what is read of a due date, and of what was opened, closed or done by a day, comes from
  the days that the tracker gives; a change made meanwhile bears the day on which HERMES saw it.
- *The trials fail or take too long* (10 s for all the effects of K2 and K3): the weight is the number of work items, and
  the insight says "Effect on the dates of its release not computed." They are tried again when the cache, the day or the
  past changes. A failure is written on the standard error (R6).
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
  `InsightsPageTest.kt::showsTheFiveParts`, `InsightsPageTest.kt::saysThatThereIsNothing`); what K5 to K8 counted
  (`TrendsPageTest.kt::saysWhatItCounted`, `TrendsPageTest.kt::saysItInFrench`), and K10
  (`TrendsPageTest.kt::saysThatThePaceDrops`, `TrendsPageTest.kt::saysThatThePaceDropsInFrench`).
- R3: two at most by page, three in the report (`InsightsPageTest.kt::showsTwoOnAPage`,
  `InsightsPageTest.kt::showsOnAPageWhatItHolds`, `InsightsPageTest.kt::showsNoBlockToWhoMayNotSee`,
  `InsightsPageTest.kt::showsTheTrackersOfThePage`, `InsightsPageTest.kt::keepsThePageWithoutTheBlock`), under the
  go/no-go (`LateReleasesPageTest.kt::saysItUnderTheGoNoGo`), the pages of a subject that rises or takes longer
  (`TrendsPageTest.kt::showsASubjectWhereItIs`; in the report, `InsightsPageTest.kt::proposesThreeInsights`); what is
  counted comes after the facts on "Today" and in the report (`TrendsPageTest.kt::saysAFactBeforeATrend`).
- R5: the heaviest first on the page (`InsightsPageTest.kt::showsTheHeaviestFirst`); the order by the number of work
  items, the same twice (`InsightWeightTest.kt::ordersByWhatItChanges`, `InsightWeightTest.kt::isReproducible`); what
  changes the chance of a release first (`InsightWeightTest.kt::putsTheChancesFirst`), then its cautious date, in working
  days (`InsightWeightTest.kt::putsTheDatesSecond`, `InsightWeightTest.kt::weighsAReleaseThatEnds`); one subject that
  rises and one that takes longer before the rest (`InsightWeightTest.kt::saysOneSubjectBeforeTheRest`); which facts take
  work out of a release (`InsightWeightTest.kt::saysWhatLeavesItsRelease`), and what the page says of it, which is what
  "What if" answers (`LateReleasesPageTest.kt::saysWhatAFactChangesToItsRelease`), without a record too
  (`InsightsPageTest.kt::saysWhatClosingChanges`).
- R6: an insight leaves and joins another (`InsightsTest.kt::leavesWhenItNoLongerHolds`,
  `InsightsTest.kt::joinsTwoFacts`); the first day that it was seen is kept, and the changes of the cache are counted
  (`StorageTest.kt::keepsTheFirstDayOfAnInsight`, `StorageTest.kt::countsTheChangesOfTheCache`); a change computes them
  again, and the page says since when (`InsightsPageTest.kt::followsTheCache`, `InsightsPageTest.kt::saysSinceWhen`); a
  release pointed out stays until its work or its date changes
  (`LateReleasesPageTest.kt::keepsAReleaseWhileItIsReadAgain`, `LateProductReleasesPageTest.kt::leavesWhenItChanges`), and
  follows the hierarchy once it is read (`LateProductReleasesPageTest.kt::leavesWhatAParentBrings`), a
  K5 to K8 until its work items do (`TrendsPageTest.kt::leavesWhatHasChanged`), what predicts is computed in its budget
  (`InsightsBudgetTest.kt::replaysTenTrackersInTime`), and the signs follow the past of the releases by themselves
  (`LateReleasesPageTest.kt::followsThePastOfTheReleases`).
- R7, R8, R9: a sign with the control's score is not shown; under 20 cases, the public measure is said
  (`InsightGateTest.kt::hidesASignNoBetterThanItsControl`, `InsightGateTest.kt::saysThePublicMeasure`); the past
  releases on which K4 is replayed (`CorrectedDatesTest.kt::saysWhichChancesHeld`); the page says what each figure rests
  on, and why a kind is hidden (`LateReleasesPageTest.kt::saysWhatToMove`,
  `LateReleasesPageTest.kt::saysWhyAKindIsHidden`, `LateProductReleasesPageTest.kt::saysWhyTheyAreNotChecked`).
- R7, R8, R9: K5 to K8, each replayed as its condition is written, on the days it says, with its control
  (`TrendsTest.kt::replaysWhatGrows`, `TrendsTest.kt::replaysWhatIsNotDone`, `TrendsTest.kt::replaysWhatRises`,
  `TrendsTest.kt::replaysWhatTakesLonger`), and K10 (`PaceTest.kt::replaysAPaceThatDrops`); the past of the product replaces the public measure from 20 cases, and hides a
  kind alone (`TrendsPageTest.kt::hidesTheKindThatIsNotRight`); each is said for 100 cases of the public projects
  (`TrendsPageTest.kt::saysWhatItCounted`, `TrendsPageTest.kt::saysThatThePaceDrops`).
- R10: the form is filled, nothing is written before it is sent, the link takes the place of the button
  (`InsightsPageTest.kt::opensTheFormFilled`, `InsightsPageTest.kt::writesNothingByItself`,
  `InsightsPageTest.kt::leadsToTheTrackerThatItCannotWrite`, `InsightsPageTest.kt::showsNoBlockToWhoMayNotSee`); the two
  forms of K4, and the right that each asks for (`LateReleasesPageTest.kt::fillsTheFormsOfARelease`,
  `LateReleasesPageTest.kt::givesTheButtonsOfTheRole`), and those of a release of the product
  (`LateProductReleasesPageTest.kt::fillsTheFormsOfEachTracker`,
  `LateProductReleasesPageTest.kt::givesTheButtonsOfTheRole`), whose dates move at once and leave nothing to point out
  (`LateProductReleasesPageTest.kt::movesEveryDateAtOnce`, `LateProductReleasesPageTest.kt::asksForTheDatesItCannotChange`); the lists and the ticks of K5 to K8
  (`TrendsPageTest.kt::opensTheWorkItemsToLookAt`), and the list of K10 (`TrendsPageTest.kt::saysThatThePaceDrops`).
- R11, R12: the three answers, the kind that folds (`InsightAnswerTest.kt::comesBackAfterFourWeeks`,
  `InsightAnswerTest.kt::neverRepeatsADismissal`, `InsightAnswerTest.kt::foldsAKindRarelyFollowed`); the last answer to
  each insight is kept (`StorageTest.kt::keepsTheLastAnswerToEachInsight`); what the page makes of them
  (`InsightsPageTest.kt::putsAsideAndShowsAgain`, `InsightsPageTest.kt::foldsAKindRarelyFollowed`,
  `InsightsPageTest.kt::showsOnAPageWhatItHolds`,
  `InsightsPageTest.kt::keepsNoAnswerToWhatLeft`).
- R13: for each kind, the change that is seen, what was hoped for, and the day it is read
  (`InsightAnswerTest.kt::saysWhatCameOfIt`, `InsightAnswerTest.kt::seesThatAReleaseIsFollowed`,
  `InsightAnswerTest.kt::keepsTheDueDateOfTheChange`, `InsightAnswerTest.kt::saysWhatCameOfATrend`); an answer without a
  change, and one that says nothing (`InsightAnswerTest.kt::countsOnNeitherSide`); one case at a time
  (`StorageTest.kt::keepsOneCaseByInsight`); the page, from the answer to the counts, for a release
  (`LateReleasesPageTest.kt::saysWhatCameOfARelease`), a release of the product
  (`LateProductReleasesPageTest.kt::saysWhatCameOfAProductRelease`), a fact, in French too and to whom
  (`InsightsPageTest.kt::saysWhatCameOfAFact`), and a sign, once its trackers were read (`TrendsPageTest.kt::saysWhatCameOfASign`,
  `TrendsPageTest.kt::saysWhetherThePaceCameBack`).
- R14, R16: `InsightsPageTest.kt::hidesWhatTheRoleCannotRead`, `InsightsPageTest.kt::showsNoBlockToWhoMayNotSee`,
  `InsightsPageTest.kt::namesNoPerson`.
- R15: `InsightsTest.kt::readsTheLinksOfTheProduct`, `InsightsPageTest.kt::followsTheLinksBetweenTrackers`,
  `InsightsTest.kt::groupsTheTrackers`, `InsightsTest.kt::hidesTheKindsOfSeveralTrackers`; the page over several
  trackers (`InsightsPageTest.kt::coversTheTrackers`), and a release named with its own
  (`LateReleasesPageTest.kt::namesTheTrackerOfARelease`); a sign of the whole product, and one that a tracker shows
  alone (`TrendsTest.kt::readsTheProductThenItsTrackers`, `TrendsPageTest.kt::givesTheFigureOfEachTracker`); the pace of each
  tracker, up to the last whole day before it was read (`TrendsPageTest.kt::readsThePaceOfEachTracker`); what leaves
  a release of the product, by tracker (`SignsTest.kt::movesOutOfTheTrackersThatDecide`). A tracker that is followed: its work items
  (`InsightsTest.kt::marksWhatIsFollowed`), the facts (`InsightKindsTest.kt::saysOfAFollowedTrackerWhatConcernsTheOthers`), what K5 to K8
  read (`TrendsTest.kt::readsOnlyWhatComesInWhereItFollows`), what is suggested for a K2 and where its button leads
  (`InsightsPageTest.kt::movesOnlyYourOwnWork`), a release of the product
  (`LateProductReleasesPageTest.kt::movesNothingOfAFollowedTracker`), and the page, K10 included, with what is not looked for and why, a product
  without any tracker in "To do", in French too (`TrendsPageTest.kt::asksNothingOfAFollowedTeam`).
- R17: the page is the same without learning (`InsightsPageTest.kt::worksWithoutLearning`); what was not checked
  (`InsightsPageTest.kt::saysWhatWasNotChecked`, `InsightsPageTest.kt::followsTheLinksBetweenTrackers`,
  `InsightsTest.kt::saysWhyTheLinksAreNotKnown`, `LateReleasesPageTest.kt::saysWhyNothingIsPredicted`,
  `LateProductReleasesPageTest.kt::saysWhyTheyAreNotChecked`,
  `LateProductReleasesPageTest.kt::namesThoseThatAreNotCountedWhole`, `TrendsPageTest.kt::saysWhyNothingIsPredicted`); the kinds
  whose past is too short, with the first day it may be checked (`TrendsTest.kt::saysFromWhichDayItCanBeChecked`,
  `TrendsPageTest.kt::saysThatThePastIsTooShort`), and those that the profile hides (`InsightsTest.kt::hidesTheKindsOfSeveralTrackers`); the keys and their bounds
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
  (`LateReleasesPageTest.kt::namesTheTrackerOfARelease`); a release of the product
  (`LateProductReleasesPageTest.kt::saysWhatToMoveInEachTracker`, `LateProductReleasesPageTest.kt::saysItInFrench`),
  the work item that waits for another tracker (`LateProductReleasesPageTest.kt::namesTheWorkThatWaits`), what stays in it (`LateProductReleasesPageTest.kt::leavesWhatAParentBrings`,
  `SignsTest.kt::movesOutOfTheTrackersThatDecide`), said once and on the pages of its parts
  (`LateProductReleasesPageTest.kt::saysTheSameTroubleOnce`). `InsightsTest.kt::everyPredictingKindHasAControl`. K5
  (`TrendsTest.kt::saysThatTheOpenWorkGrows`), K6 (`TrendsTest.kt::saysWhatWillNotBeDone`,
  `TrendsTest.kt::leavesOutWhatIsPlanned`, `TrendsTest.kt::leavesOutWhatOthersWaitFor`), K7
  (`TrendsTest.kt::saysThatASubjectRises`, `TrendsTest.kt::saysTheMostPreciseSubject`), K8
  (`TrendsTest.kt::saysThatASubjectTakesLonger`); a burst (`TrendsTest.kt::leavesOutABurst`,
  `TrendsPageTest.kt::saysWhichDayIsLeftOut`); what a subject is (`TrendsTest.kt::readsTheSubjectsOfAWorkItem`); their
  sentences, their weight and their pages (`TrendsPageTest.kt::saysWhatItCounted`,
  `TrendsPageTest.kt::showsASubjectWhereItIs`); K10 (`PaceTest.kt::saysThatThePaceDrops`), without a usual pace
  (`PaceTest.kt::saysNothingWithoutAUsualPace`), at the end of a year (`PaceTest.kt::saysNothingAtTheEndOfAYear`), as last
  year (`PaceTest.kt::saysThatItDroppedLastYearToo`), with days off (`PaceTest.kt::countsTheDaysOff`); their budget (`InsightsBudgetTest.kt::replaysTenTrackersInTime`).

Acceptance, by the owner:

- **A1.** On the suite, the facts of the day are read one by one: each is true, and at least half of them were not
  known. Read on 2026-12-30 (§ Read on the suite): nothing that day; on five days of December replayed, six insights, each true. Whether
  they were known is for the owner to say.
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
  - `InsightAnswers.kt`: later, not useful, rarely followed (R11, R12);
  - `Outcomes.kt`: `InsightOutcome`, what is kept of an insight answered, whose `read` gives the change and what came of it on a
    day, and `tally`, the counts of a kind (R13); `after` in `Trends.kt` asks the replays of K5, K7, K8 and K10 about one
    past day;
  - `Signs.kt`: `holdsTooMuch`, K4 for a release whose chance is given, which looks for the fewest work items by halves,
    as less work never ends later (`machine-learning.md` R49), then gives back those of a tracker that it does without,
    and `publicLate`, what it was worth on public projects;
  - `Trends.kt`: `trends`, K5 to K8 over the work items of the product, then of each tracker (R15), and
    `trendReplays`, which asks the same functions about past days; `subjectReader`, what a label says that a work item
    is about;
  - `Pace.kt`: `Pace`, the work done day by day in one tracker, which gives its K10 on a day (`drop`), its past cases (`replays`) and whether
    its usual pace is known (`isKnown`); `isEndOfYear`, the weeks when it says nothing. The draws of 3 weeks among 26 are counted in
    whole numbers, week after week, never listed: a week of 5,000 work items costs 26 times the length of the sum;
  - `InsightGate.kt`: `Reliability`, how often a kind was right with its sign and without it, whose `passes` is the
    gate, and `reliability`, which chooses between the past of the project and the public measure (R7 to R9);
    `publicWorth` in `Trends.kt` holds that of K5 to K8 and K10;
  - `InsightWeight.kt`: `Effect`, what a suggestion changes to a release, and `byWeight`, the order of R5.
- `app/InsightSigns.kt` draws the signs in the background, tracker by tracker: `Signs.compute` reads the releases and
  their corrected dates as the page "Releases" does, and asks `Releases.scenario`, which "What if" reads, for each
  number of work items tried. What it gave is kept in memory until the cache, the day or the past changes. The replay
  reads the chances that `Past.chancesHeld` gives (`machine-learning.md` § The corrected dates, as built). K5 to K8 are
  replayed and computed there too, in one pass over the work items of the product; then K10 in each tracker, on the day before its
  last refresh.
- `app/InsightEffects.kt` computes what the facts change to the releases (R5), in the background too, after the signs, and
  again after the texts are compared for K3: `Effects.compute` asks `Releases.scenario` once by release and set of work
  items, and keeps the answers until the cache, the day, the past or the facts change.
- `app/InsightOutcomes.kt` keeps an outcome when an answer arrives, reads those without an end in the background, after the
  signs, whose chances it takes: it runs no trial. It holds the panel of the page.
- A kind reads the state of a day and never the clock, so the replay calls the same code as the page.
- The core gives data, without a sentence: `app/InsightsPage.kt` writes them in the language of the pages. It holds the
  page and the block that the other pages show.
- `app/Insights.kt` keeps the insights in memory, and computes them again when the cache or the day changed.
  `LocalStore.changes` counts the changes of the cache, and `followInsights` looks at it in the background, so that no
  route has to say that it refreshed (R6).
- `app/BacklogEdit.kt` fills in the form that a button opens (R10); for K4, `app/BacklogPage.kt` that of the selection,
  `app/MilestonesPage.kt` that of a release, and `app/ProductReleasesPage.kt` that of a release of the product.

### Data model and migrations

The local database has three tables for the insights (`storage.md` § Data model and migrations):

- `insight_seen` (kind, subject, first day): the insights in force, replaced as a whole by each computation;
- `insight_answer` (kind, subject, answer, reason, day, figure): the last answer to each insight, in the order they were
  given; a row without a subject is the "Show again" of a kind (R12);
- `insight_outcome` (number, kind, subject, document): what each answer became (R13), in the order they were given, the
  document being an `InsightOutcome` in JSON. An answer that takes the place of another removes no outcome that is known.

The subject is made of the fact and of what the insight is about: the address of the tracker, the project and the number
of each work item, a theme or a release. Nothing is added to the learning base: K4 is replayed on the past
releases that it holds, K5 to K8 and K10 on the cache. The subject of a K5, a K6 or a K10 is its trackers, and that of a K7 or a K8 has the
name of the theme or of the type too: which work items they list changes from day to day, and an answer must hold.

### Interfaces

| Key of `insights` | Meaning | Default | Bounds |
|---|---|---|---|
| `shown` | insights shown on their page (R1) | 5 | 1 to 20 |
| `perPage` | insights at most on another page than the report (R3), 0 for none | 2 | 0 to 5 |
| `holdsAtLeast` | open work items held (K1) | 3 | 2 to 50 |
| `postponed` | labels that mean "postponed" (K2) | none | |
| `hidden` | kinds never shown, `K1` to `K8` and `K10` | none | |

| Route | What it reads | What it answers |
|---|---|---|
| `GET /insights` | | the page (R1) |
| `GET /report` | `remove`, repeated: what names a proposal in its "Remove" link | the report without it (R3) |
| `POST /insights/answer` | `insight`, the kind and the subject, the kind alone for the "Show again" of a kind; `answer`: `applied`, `later`, `useless` or `again`; `reason`; `open`, the form that the button opens | 303 to that form when it is one of those that the insight opens, to `/insights` otherwise; 403 from another origin (`work-queues.md` R34) |

The form of a work item (`backlog.md` R8) takes from an insight `from=insights`, which brings back to `/insights`, and
what it fills in, `fill-` before the name of the field: `fill-state`, `fill-milestone`, `fill-closing`, `fill-addLabels`
(a label of `insights.postponed`), `fill-removeLabels` (a label that the work item has), and `fill-unblock` (a blocker).
The pages that K4 opens take `from=insights` too. `GET /work-items` reads with it `select`, repeated, the work items
ticked, and `fill-milestone`, the release of the form of the selection, or "-" for none, which the button of K6 leaves
to choose; `GET /milestones` reads `edit`, the ID of the release whose form it shows above the list, and `fill-dueDate`,
a day, as `GET /product/releases/<id>` does. What the page does not offer is left out, and the form sent brings back to
`/insights`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R4, R10, R14 | `app/InsightsPage.kt`, `app/ReleasePage.kt`, `app/BacklogEdit.kt`, `app/ToDoView.kt`, `app/MilestonesPage.kt`, `app/BacklogPage.kt`, `app/ThemesPage.kt`, `app/SubjectPage.kt`, `app/ProductPage.kt`, `app/ProductReleasesPage.kt`, `app/ReportPage.kt` | `InsightsPageTest.kt`, `LateReleasesPageTest.kt`, `LateProductReleasesPageTest.kt`, `ReportPageTest.kt`, `TrendsPageTest.kt` |
| R5 | `core/insights/InsightWeight.kt`, `app/InsightEffects.kt` | `InsightWeightTest.kt`, `InsightsBudgetTest.kt`, `LateReleasesPageTest.kt`, `InsightsPageTest.kt` |
| R6 | `app/Insights.kt`, `app/InsightSigns.kt`, `storage/LocalStore.kt` | `InsightsTest.kt`, `InsightsPageTest.kt`, `LateReleasesPageTest.kt`, `LateProductReleasesPageTest.kt`, `TrendsPageTest.kt`, `StorageTest.kt` |
| R7 to R9 | `core/insights/InsightGate.kt`, `core/insights/Trends.kt`, `core/insights/Pace.kt`, `core/learning/CorrectedDates.kt`, `app/InsightSigns.kt` | `InsightGateTest.kt`, `TrendsTest.kt`, `PaceTest.kt`, `CorrectedDatesTest.kt`, `LateReleasesPageTest.kt`, `LateProductReleasesPageTest.kt`, `TrendsPageTest.kt` |
| R11, R12 | `core/insights/InsightAnswers.kt`, `storage/LocalStore.kt`, `app/InsightsPage.kt` | `InsightAnswerTest.kt`, `StorageTest.kt`, `InsightsPageTest.kt` |
| R13 | `core/insights/Outcomes.kt`, `core/insights/Trends.kt`, `storage/LocalStore.kt`, `app/InsightOutcomes.kt` | `InsightAnswerTest.kt`, `StorageTest.kt`, `InsightsPageTest.kt`, `LateReleasesPageTest.kt`, `LateProductReleasesPageTest.kt`, `TrendsPageTest.kt` |
| R15 to R18 | `core/insights/Insight.kt`, `core/insights/Facts.kt`, `core/insights/Signs.kt`, `core/insights/Trends.kt`, `core/insights/Pace.kt`, `app/Insights.kt`, `app/InsightSigns.kt`, `app/InsightsPage.kt`, `app/Taken.kt` (`onlyFollowed`), `app/ProductDates.kt` | `InsightsTest.kt`, `InsightKindsTest.kt`, `SignsTest.kt`, `TrendsTest.kt`, `PaceTest.kt`, `InsightsPageTest.kt`, `LateReleasesPageTest.kt`, `LateProductReleasesPageTest.kt`, `TrendsPageTest.kt` |

### Decisions and pitfalls

- **A control for each sign** (2026-12-26). "Right 89 times of 100" says little when the same words are right 67 times
  without the sign: most backlogs grow. The control is part of the kind, and the page gives both figures.
- **One insight for the old items** (2026-12-26): they are 81 % of the open work of the median tracker. One line by work
  item would bury everything else.
- **Two thresholds in the gate, the control and one in two** (2026-12-26). The two in three first considered would have
  dropped the work that comes back (58 of 100), which is almost 200 times its control.
- **The dismissal has a memory, with a way back** (2026-12-26): a figure that grows by half is a new fact.
- **Counts rather than models** (2026-12-26): K5 to K8 pass with means and proportions. A model would have
  to beat them.
- **An insight is not a proposal.** A proposal fills a field of one work item (`machine-learning.md` R29) and stays where the field is. An insight is about the steering.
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
- **One button by tracker for a release of the product** (2026-12-30, #256): its work items are in several trackers, whose
  forms cannot move them at once, so its K4 first waited. Each form does its part of the change, and comes back to the
  insights: what is left to move is computed again, on the new count.
- **The end of one "To do" for all the trackers** (2026-12-30, #256): the order of "To do" is what the team decided, and
  "the fewest" is counted along it. But only the work of the tracker that ends last may change the date, so that the end
  of the list may hold work items that bring nothing: those of a tracker that the 85 % does without are given back.
- **The K4 of a tracker gives way to that of the product on the same day** (2026-12-30, #256): one late version in three
  trackers made four insights, all with the same way out. The one put aside hides the other too: it is the same question.
- **K5 to K8 were measured again with their written conditions** (2026-12-30, #256). The scripts of decision 0020 are
  lost, and its table left choices open: the days of the replay, the control, the smallest numbers. Read on 32 projects
  instead of 8 to 16, K6 to K8 give the same order of figures; K5 gives 78 of 100 and not 89, still above its control for
  certain. HERMES shows what the shipped code does, not the better figure. With every label as a subject, "stale" and
  "waiting for" included, K7 gave 68 of 100, 43 without the sign, and K8 89 and 71: a label put on what drags on proves
  little, and these are not the figures shown.
- **K9 is not built** (2026-12-30, #256): a kind right 39 times of 100 fails the second threshold of the gate. Set aside:
  counting a return within a longer time chosen after reading the figures, which only new projects could confirm.
- **From 6 months on, and nothing that was decided** (2026-12-30, #256, K6): on 7 of the 32 projects, the rule held from an
  age of 30 to 90 days, and the insight was the whole open work. "Will not be done" is not said of a month-old work item.
  A release, a start or a "postponed" label is the answer that the insight asks for: it ends it.
- **Closed without being done is not done** (2026-12-30, #256, K6): counted as done, a clean-up that follows the suggestion
  would make the sign wrong, and hide it.
- **The control has the size of the sign** (2026-12-30, #256, K7, K8): a quiet subject almost never rises. With all of them
  as a control, K7 had 21 of 100 in place of 43, and nothing could fail.
- **One kind of subject for K7 and K8** (2026-12-30, #256): a type is one criterion among those of the profile, under the
  name that the team gives it. Asking for a criterion named "Type" would be a rule of one team.
- **One subject of each kind before the rest** (2026-12-30, #256): on an invented project of 300 work items with every
  trouble at once, two subjects that rise took the places left by the other signs, and a fact was folded away. On the 32
  public projects, one shows nine subjects that take longer.
- **A fact before a trend where the place is short** (2026-12-30, #256): K5 and K6 weigh tens of work items, a K1 or a K2
  a few, so that "Today" and the three lines of the report said what has grown for months, and not what waits for a decision
  this morning. "What HERMES sees" keeps the order of R5: it shows five and folds the others.
- **K6 leaves out what others wait for** (2026-12-30, #256): K1 said "take it first" of a work item that K6 listed among
  those to close. A link that somebody wrote is a sign that the work is waited for, as a release is a sign that it is planned.
  The links are looked for over the whole product even when one tracker alone shows the sign, as K1 does. Set aside:
  reading what the closed work items waited for, for the replay alone, as most of a tracker is closed and its descriptions are
  long: on the public projects, 6 old work items lose the sign then instead of 3, and the two shares stay the same.
- **K1 has no effect on a date** (2026-12-30, #256): the trials draw how much work the team finishes in a week, whatever
  its order, so that taking first the work item that holds five others changes none of their dates. Saying "no effect"
  would be false, since the plan does wait for it: the insight says how many can start, and weighs its number of work
  items. A date that follows the links would need trials that schedule the work, which nothing here has measured.
- **No figure for half of a change** (2026-12-30, #256): the button of a K2 with several work items that wait brings their
  blocker into their release. "What if" takes work out only, and would show what the later release gains and not what the
  first one loses. For one that waits, the release that takes it ends later too: the panel says so, without a figure.
- **An effect is said from the bounds of the rank on** (2026-12-30, #256): under 5 points and 2 working days, one more
  sentence would tell nothing that changes a decision. As the days that a release usually takes grow slowly with its open
  work items (`machine-learning.md` R64), one work item less moves a large release by less than that.
- **The page of insights, not "To do"** (2026-12-30, #256): K5 and K6 weigh tens of work items, and would take the two lines
  that "To do" has from the work item to take first.
- **The go/no-go says the K4, and does not count it** (2026-12-30, #256): a check is a state that anyone can read in the
  tracker, and what HERMES predicts is right 52 to 69 times of 100. A seventh check would say "NO GO" of releases that
  were on time. The page says the fact twice, in its block and there: the block may fold it behind two heavier insights.
- **Followed is read in the tracker, not in the button** (2026-12-30, #256, R13): a button opens a form that may never be sent,
  and a colleague may make the change in the tracker. R12 still counts the buttons: it asks whether a kind is of use to
  those who read it, not what came of it. Set aside: asking the person whether they did it.
- **Those put aside are read too** (2026-12-30, #256, R13): "4 of 5 on time" says nothing until one knows how many were on time
  without the change. It remains no proof: nobody drew lots, and people follow what they believe in. The page says it, and
  gives counts, as 3 cases of 4 are no "75 %". Set aside: the insights that nobody answered, whose reader is unknown.
- **4 weeks to follow** (2026-12-30, #256, R13), as long as "Later": work taken out of a late release three months later is
  what the insight wanted to avoid, not a suggestion followed, and it would make every put-aside release a success of the
  other side.
- **What is hoped for is not the change** (2026-12-30, #256, R13): "the plan no longer contradicts itself" would be true of
  every K2 followed. The work that waited has to be done. For K3 the two are one, so that no count is given.
- **Nothing left on the due date** (2026-12-30, #256, R13): the replay of K4 ends a release when 95 % of its work is done, as
  its last work items may stay open for years. Here a person reads the figure of a release that they know: "3 work items were
  left in it" is what they see in their tracker, and they judge.
- **The words of that day** (2026-12-30, #256, R13): HERMES quotes itself. Made again from kept figures, the sentence would follow
  the changes of the catalogue, and would not be what the person read when they chose.
- **K10 is one sign, not a list** (2026-12-30, #221). It was to gather the reasons of `machine-learning.md` R28. One of them, the pace
  that drops, tells what no page says; that spec gives the figure of the others, or why they could not be read. A pace that
  rises passed its gate too, and nobody has anything to do about it.
- **A drop is said for the work, not for a date** (2026-12-30, #221, K10): the first idea was "expect your releases to end later". They did
  not (§ The kinds), as the corrected dates read the pace already (`machine-learning.md` R64). The insight says so, since a person would
  think it.
- **"As last year", not "a holiday may explain it"** (2026-12-30, #221, K10): HERMES knows no holiday of the team but the days off of
  the profile. The summer is not left out: the sign is right there as often as elsewhere. Two facts are said in place of
  a guess, last year at the same time and the days off.
- **The days off are said, not corrected** (2026-12-30, #221, K10): no public project says its days off, so a sign corrected for them would be
  another one than the one measured.
- **The end of the year is left out, not corrected** (2026-12-30, #221, K10): the measure left out the weeks around it before any figure was
  read, as a drop there says that people are away. What the sign would be worth there is not known.
- **The usual number is the middle of the draws, not the mean** (2026-12-30, #221, K10): it is what the statement is judged by, so that "12 done,
  for 12 usually" is always "as hoped". The mean, which one large week pulls up, could say "for 13 usually" of the same 12.
- **Up to the last whole day that HERMES knows** (2026-12-30, #221, K10): K5 compares what comes in with what goes out, and loses both when
  a tracker is not read. K10 counts what is missing. The day of the reading is left out too: a team that closes its work items every
  Tuesday would seem to drop on a Tuesday morning, with two of its three Tuesdays. The measure read whole days.
- **A trend is judged once its trackers were read again** (2026-12-30, #221, R13): HERMES opened after a month away would have judged the
  4 weeks on what it knew before them.
- **A date of the product moves in every tracker** (2026-12-30, #220, K4): the button moved the milestone that gave the due
  date, one of three. The insight of the whole left, and those of the two other trackers, which it had said for them, came back. Set
  aside: a button for each tracker, three presses for one decision, and moving every milestone to the day of the whole, those that hold
  their own date too.
- **The work that waits is named, not counted** (2026-12-30, #220, K4): a date that waits for the later release of another tracker would
  put a whole release off for one work item. Moving that one is the other way, and it is a K2 already.
- **"To do" for what is in progress** (2026-12-30, #221, K10): "Work items" has no filter for it, and "To do" starts with it.
- **What the person can do from here, or nothing** (2026-12-30, #461, R15): a team follows the tracker of another one. "Sort what comes in", "close
  them", "cut them smaller" and "move the due date" are for those who work there: K4, K5, K6 and K8 say nothing of it. Set aside: the same facts
  without a suggestion, as an insight has its four parts (R2). K5 to K8 also leave its work items out of what they count: a tracker of 50,000
  requests would hide the growth of a tracker of 300.
- **K7 and K10 stay** (2026-12-30, #461, R15): K7 reads what comes in, which tells the team what it may be asked next, and looking for a
  cause takes no right there. K10 says that less will be done there for 4 weeks, which matters to who waits for it, and to nobody else
  here. Its measure is about the pace, not about what waits: HERMES does not say that this work will be late.
- **No kind for a request that waits for nobody, nor for a wait that grows** (2026-12-30, #461, R18): in the tracker of another team most
  requests have no link with this one, and nothing tells one that was forgotten from one that is not its work. How long a wait will last is said
  beside each work item, where it was measured (`machine-learning.md` R71); that a wait which grows says more than that was not.
- **"To do" says where the team works** (2026-12-30, #461, R15), and neither the provider, the role nor the access of a tracker: a team may work in a
  Redmine, and follow a GitLab that it could write to. Before 1.5.0, every kind was looked for in a tracker that is not in "To do".
- **The demo holds insights** (2026-12-27, #273): a page that says "Nothing to
  point out" shows nobody what it is for. It held one, a work item that holds three others, and holds nine since 2026-12-31, of seven kinds
  (`demo.md` R6).

### Open questions

None. The owner answered on 2026-12-26: lot 1 in Phase 7 right after the foundations of the product, lot 2 in Phase 8
with the corrected dates; five insights on their page and two on another.

### Impacts on existing specs

Those of lot 1 and of K4 to K10 are reported (`backlog.md` R11, R12, R15, R17; `themes.md` R4, R8; `machine-learning.md` R28 and § The corrected dates, as
built). Still to come:

- [`machine-learning.md`](machine-learning.md): R66 (the panel of an insight).
- [`forecast.md`](forecast.md): R22 to R24 (the panel "Team flow" links to the insights).
- [`product.md`](product.md): R21 (K3 by the closeness of the
  texts).
