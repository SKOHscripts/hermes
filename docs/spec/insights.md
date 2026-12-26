# Insights: what the steering person does not see

_Role: the insights, true and measurable things about the work that nobody asked HERMES about: which ones exist, when
one is worth a line, how much it weighs, what HERMES suggests, how its reliability is measured, and what becomes of the
answer. Files covered: none yet; § Design names the planned ones. Tests: none yet; § Success criteria names them._

Status: specified on 2026-12-26, not implemented; proposed to the owner. Ticket: #256.

Decisions: [0020](../decisions/0020-show-what-the-person-does-not-see.md) (proposed),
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
- **A reader** sees the insights drawn from the pages they may read (R14), and answers none.
- **The administrator** chooses the kinds that are shown (R17).
- **An autonomous agent** (decision 0010) reads them like a person, within its bounds.

### Requirements

#### What an insight is (lot 1)

- **R1.** When `GET /insights` is requested, HERMES answers the page "What HERMES sees · HERMES": the insights in force,
  the heaviest first (R5), 5 shown (key `insights.shown`), the others folded under "<n> more". The page ends with the
  kinds checked, the day of the check, and for each kind how often it was right (R8).
- **R2.** When HERMES shows an insight, it has five parts, in this order: the **fact**, one sentence with its figure;
  what it **changes** (R5); what HERMES **suggests**, one sentence that starts with a verb; how **reliable** this kind
  is (R8); and "Where this comes from" (`machine-learning.md` R66), with the work items concerned, 20 at most, then
  "and <n> more". The sentences are fixed, with figures and names in them; none is generated.
- **R3.** When a page of HERMES holds the subject of an insight, it shows it above its list, 2 at most by page (key
  `insights.perPage`), with a link to the others. "To do", "Milestones", the page of a release, "Themes" and "Product"
  do so. The weekly report proposes the 3 heaviest, which the person keeps or removes before sending.
- **R4.** When no insight is in force, the page says "Nothing to point out. <n> kinds checked on <day>." HERMES never
  lowers a threshold to fill the page.
- **R5.** When insights are ordered, their **weight** is what the suggestion would change. First, those that change the
  chance that a release keeps its due date by 5 points or more, the largest change first; then those that move a P85
  date by 2 working days or more; then the others, by the number of open work items they concern. The change is
  computed by the same trials, with the same seed, with and without the suggestion. Until the trials can hold a kind
  (lot 2), its weight is the number of work items.
- **R6.** When a refresh ends, the insights are computed again, in the background. One that no longer holds leaves by
  itself. One that stays says since when: "seen for 3 weeks". Two insights with the same work item and the same
  suggestion make one, with both facts.

#### Reliability (lot 2)

- **R7.** When a kind **predicts** (§ The kinds), HERMES shows it only if it passed its gate: replayed on the past, it
  was right more often than its **control**, the same statement made where the sign is absent, with the whole 95 %
  interval of the difference above 0, and right at least once in two. A kind that is a **fact** has no gate.
- **R8.** When the project has 20 past cases or more of a kind, its gate and its reliability come from them: "right 31
  times of 40 here, 14 of 40 without the sign". Below 20, they come from the measures on public projects, and HERMES
  says so: "right 71 times of 100 on public projects, not measured here yet". A fact says "read in the trackers on
  <day>".
- **R9.** When a kind fails its gate here, it is no longer shown for this project, and the page says "<kind>: not shown,
  right <x> of <y> here, no better than without the sign". It is measured again after each training, or each week when
  learning is off.

#### The answers (lot 1)

- **R10.** When the person presses the button of a suggestion, HERMES opens the form that makes the change, filled in:
  the release of some work items, a link to remove, a due date, a label. The person sends it. Nothing is written
  without them, and the guards, the access of the tracker and the dry run apply as everywhere.
- **R11.** When the person answers "Later", the insight comes back after 4 weeks if it still holds. When they answer
  "Not useful", it does not come back for the same work items, subject or release, unless its figure grows by half.
  They may give a reason, in free text, kept on this machine.
- **R12.** When fewer than 1 in 5 of the last 20 answers to a kind were a suggestion applied, the kind is folded under
  "Rarely followed here", with its counts, and leaves the other pages. "Show again" brings it back.
- **R13.** (lot 2) When a suggestion was applied, HERMES keeps the forecast of that day. The section "What came of it"
  gives, for the last 10, the forecast of the day, and what happened since: "4 items moved on 3 March: P85 was 12
  April, the release ended on 9 April". It says what came after, never that the suggestion caused it.
- **R14.** When a person may not read the page an insight comes from, they do not see it, and the count says "<n> not
  shown to your role".

#### One tracker or several (lots 1 and 2)

- **R15.** When the product has several trackers, each kind is computed by tracker and over the product. The same sign
  in two trackers makes one insight, with the figure of each. The kinds that need two trackers are neither shown nor
  counted with one.

#### Bounds (lots 1 and 2)

- **R16.** When an insight is written, it names no person, neither as a cause nor in a comparison, and suggests no
  assignee (`machine-learning.md` R34). The list of its work items shows what the lists of HERMES show.
- **R17.** When the profile has an `insights` object, HERMES reads its keys (§ Interfaces). Learning may be off: the
  kinds that need it say so and wait; the others work.
- **R18.** When a kind is added to HERMES, it comes with its condition, its suggestion, its weight, and, if it predicts,
  its control and its replay on public projects, with the figures in § The kinds.

### Business rules and data

#### The kinds

Bounds in brackets are the lowest values accepted; the figures are those of decision 0020.

| Kind | Nature | Lot | When it holds | What HERMES suggests | Right, against the control |
|---|---|---|---|---|---|
| K1. Holds the others | fact | 1 | An open work item that is not in progress holds 3 (≥ 2) open work items or more, directly or by a chain of blockers | "Take <item> first, or remove the link if it no longer holds." | |
| K2. The plan contradicts itself | fact | 1 | A work item is planned in a release that ends before the one of its open blocker; or its blocker is marked as postponed and it is not; or its blocker was closed without being done (`product.md` R12) | "Move <item> after <blocker>, or remove the link." | |
| K3. Already done elsewhere | fact | 1 | Two work items are the same work (`product.md` R21), one is done for a day or more, the other is open | "Take what was done in <item>, or close this one." | open 90 days later: 34 of 100 |
| K4. The release holds too much | predicts | 2 | The corrected chance of the due date (`machine-learning.md` R65) is under 50 % | "Move <n> work items to the next release, or the date to <P85>": the smallest number that brings the chance to 85 %, taken from the end of the order of "To do", among those that hold nothing in this release | the corrected P85 held 86 of 100 (0018) |
| K5. The open work grows | predicts | 2 | Over 12 weeks, the mean of what is opened minus what is closed, by week, is 2 standard errors or more above 0 | "Sort what comes in, or close what will not be done." | 89 of 100, 67 |
| K6. Will not be done | predicts | 2 | 10 open work items or more have an age at which 15 % or fewer were closed within 180 days here; one insight for all | "Go through these <n> work items: close, or give them a release." | 94 of 100, 72 |
| K7. A subject rises | predicts | 2 | A theme or a type has 4 new work items or more in 4 weeks, twice its mean of the 26 weeks before or more, with a probability under 1 % for that mean | "Look for one cause behind these <n> work items." | 71 of 100, 35 |
| K8. A subject takes longer | predicts | 2 | Over 2 years, a theme or a type with 20 work items or more has a share done within 90 days lower than the others, by 3 standard errors or more | "Cut the work items of <subject> smaller, or plan them earlier." | 92 of 100, 68 |
| K9. A work comes back | predicts | 2 | 3 work items or more, opened in 3 different fortnights within a year, have close texts (0.55, `product.md` § Business rules) | "Automate <title>, or treat its cause." | 58 of 100, 0.3 |
| K10. Unusual | predicts | 2 | A reason of `machine-learning.md` R28 holds, except the criterion that is missing, the blocker suggested and the item that looks finished, which are proposals and stay on their pages | that of the reason | its own gate |

- "In progress" is a workflow state of the queues "development" to "acceptance validated" (`work-queues.md` R2).
- "Postponed" is a label of the key `insights.postponed`, none by default.
- K5 and K6 are not computed for a project whose oldest work items were not read.
- K8 warns, in its origin, that the labels are those of today: a label put on because the work dragged on makes its
  subject look slower than it is.
- What each kind changes, before R5 can use the trials: K1, the number of work items held; K2 and K3, the work items
  concerned; K5, the open work in 12 weeks at this pace; K6, the share of the open work; K7, the new work items
  expected in the next 4 weeks, beside the usual number; K8, the share done within 90 days, beside that of the others;
  K9, how many a year.

#### Example

On the suite, on 2026-12-26, K1 gives:

> **hermes#30 holds 4 open issues, and is marked "deferred".** It holds hermes#220 directly, then #221, #222 and #223:
> the four waves of Phase 8. Take hermes#30 first, or remove the link if it no longer holds. _Read in the trackers on
> 26 December._

### Errors and edge cases

- *First start, or a project of under 60 work items*: only the facts are computed. The page says "The signs that predict
  need more history: <n> of 60 work items."
- *A tracker could not be read*: its insights keep the day of its last reading, and those over the product say "without
  <name>".
- *A burst of imported work items*: a day with 30 new work items or more by the same account within an hour is left out
  of K5 and K7, and said in the origin.
- *A cycle of blockers*: K1 counts each work item once. The cycle itself is a K2: "These <n> work items wait for each
  other."
- *A hundred insights in force*: the page shows 5 and folds the rest; no page shows more than its bound.
- *The suggestion cannot be written* (a read-only tracker, a missing capability, no right): the button gives way to the
  link to the work item in its tracker.
- *The trials fail or take too long* (10 s): the weight is the number of work items, and the insight says "effect not
  computed".
- *Two suggestions that exclude each other* on one release: both are shown side by side under one fact.

### Non-functional requirements

- **Performance**, on the JVM with 4 cores and 8 GB of memory, for 10 trackers and 50,000 work items of which 5,000
  open: the facts in under 2 s and all the kinds in under 60 s, in the background; the page in under 1 s from what is
  kept.
- **Reproducible**: the same data, the same day and the same seed give the same insights in the same order.
- **Privacy**: everything is computed on the machine; the answers and their reasons are in no export.
- **Accessibility**: the parts of an insight are text; no colour alone tells its weight or its kind.

### Success criteria

- R1, R2, R4: the page, its five parts, its empty state, its bound (`InsightsPageTest.kt::showsTheHeaviestFirst`,
  `::showsTheFiveParts`, `::saysThatThereIsNothing`).
- R3: two at most by page, three in the report (`InsightsPageTest.kt::showsTwoOnAPage`,
  `ReportTest.kt::proposesThreeInsights`).
- R5: the three ranks, the same seed (`InsightWeightTest.kt::ordersByWhatItChanges`, `::isReproducible`).
- R6: an insight leaves, stays with its age, joins another (`InsightsTest.kt::leavesWhenItNoLongerHolds`,
  `::saysSinceWhen`, `::joinsTwoFacts`).
- R7, R8, R9: a sign with the control's score is not shown; under 20 cases, the public measure is said
  (`InsightGateTest.kt::hidesASignNoBetterThanItsControl`, `::saysThePublicMeasure`, `::saysWhyAKindIsHidden`).
- R10: the form is filled, nothing is written before it is sent (`InsightsPageTest.kt::opensTheFormFilled`,
  `::writesNothingByItself`).
- R11, R12: the three answers, the kind that folds (`InsightAnswerTest.kt::comesBackAfterFourWeeks`,
  `::neverRepeatsADismissal`, `::foldsAKindRarelyFollowed`).
- R13: `InsightAnswerTest.kt::saysWhatCameOfIt`.
- R14, R16: `InsightsPageTest.kt::hidesWhatTheRoleCannotRead`, `InsightsTest.kt::namesNoPerson`.
- R15: `InsightsTest.kt::groupsTheTrackers`, `::hidesTheKindsOfSeveralTrackers`.
- R17, R18: `InsightsTest.kt::worksWithoutLearning`, `::everyPredictingKindHasAControl`.
- Each kind: one test where it holds and one just under its threshold (`InsightKindsTest.kt::holdsTheOthers` and the
  same for each).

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
  - `Insight.kt`: `Insight(kind, fact, items, change, suggestion, reliability, origin, since)`, and the interface of a
    kind: its nature, its condition on a day, its suggestion, its control;
  - `Facts.kt`: K1 to K3, over the links of `product.md` R18 to R21;
  - `Signs.kt`: K4 to K10;
  - `InsightWeight.kt`: the trials with and without the suggestion (R5);
  - `InsightGate.kt`: the replay, the control, the interval (R7 to R9);
  - `InsightAnswers.kt`: later, not useful, rarely followed, what came of it (R11 to R13).
- A kind reads the state of a day and never the clock, so the replay calls the same code as the page.
- `app/InsightsPage.kt` holds the page and the block that the other pages show.

### Data model and migrations

One migration of the cache database adds `insight_seen` (kind, key of its subject, first day, last day, figure) and
`insight_answer` (kind, key, answer, reason, day, forecast of that day). The key is made of the tracker and of what the
insight is about: work items, theme or release. Nothing is added to the learning base: the replay reads what it holds,
or the cache when the record is off.

### Interfaces

| Key of `insights` | Meaning | Default | Bounds |
|---|---|---|---|
| `shown` | insights shown on their page (R1) | 5 | 1 to 20 |
| `perPage` | insights at most on another page (R3) | 2 | 0 to 5 |
| `holdsAtLeast` | open work items held (K1) | 3 | 2 to 50 |
| `postponed` | labels that mean "postponed" (K2) | none | |
| `hidden` | kinds never shown, `K1` to `K10` | none | |

Routes: `GET /insights`, `POST /insights/answer` (the right of the page the insight comes from, `issues.write` to
apply).

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R4, R10, R14 | `app/InsightsPage.kt` | `InsightsPageTest.kt` |
| R5 | `core/insights/InsightWeight.kt` | `InsightWeightTest.kt` |
| R6, R15 to R18 | `core/insights/Insight.kt`, `core/insights/Facts.kt`, `core/insights/Signs.kt` | `InsightsTest.kt`, `InsightKindsTest.kt` |
| R7 to R9 | `core/insights/InsightGate.kt` | `InsightGateTest.kt` |
| R11 to R13 | `core/insights/InsightAnswers.kt` | `InsightAnswerTest.kt` |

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

### Open questions

- The place of the lots: lot 1 in Phase 7 right after the foundations of the product, lot 2 in Phase 8 with the
  corrected dates (recommended); or both in Phase 8.
- Five insights on the page and two elsewhere (recommended), or another number.

### Impacts on existing specs

- [`machine-learning.md`](machine-learning.md): R28 (its reasons feed K10, and its list leaves the report and "To do"),
  R50 (the drift is a reason), R66 (the panel of an insight).
- [`work-queues.md`](work-queues.md): R10 and R29 (the inconsistencies stay on their page; a cycle and an open blocker
  without the blocked state are also K2).
- [`forecast.md`](forecast.md): R22 to R24 (the panel "Team flow" links to the insights), R20 (the go/no-go says the K4
  of its release).
- [`weekly-report.md`](weekly-report.md): the three insights proposed.
- [`product.md`](product.md): R26 and R44 (the page "Product" shows its insights), R21 (K3).
- [`skeleton.md`](skeleton.md): R11 (the navigation), with the home page of #246.
- [`roles-permissions.md`](roles-permissions.md): the right that reads the page, by insight.
- [`storage.md`](storage.md): the two tables.
- [`user-pages.md`](user-pages.md): the pages "What HERMES does" and "Use".
