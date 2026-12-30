# Machine learning

_Role: the learning base that pools the history of every project an installation follows, its record and its
backups, the rules every learned figure obeys, and the catalogue of the uses of machine learning in steering, ML1 to
ML18: forecasts and their fine statistics, stuck items, scope growth, suggested
categorisation, the search of similar work, load by person, suggested
priority, drift of the forecasts. Files covered, for the record of a
refresh, the copies of the base and the corrected dates: `core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Record.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Copies.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Texts.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/PastReleases.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/CorrectedDates.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Origin.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Scenario.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Drift.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Moved.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Selection.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/ScopeGrowth.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/RemainingTime.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Suggestions.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Classifier.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/AdjustedVectors.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/TrainedTexts.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/SimilarWork.kt`,
`storage/src/jvmMain/kotlin/com/skohscripts/hermes/storage/LearningStore.kt`,
`storage/src/jvmMain/kotlin/com/skohscripts/hermes/storage/LearningCopies.kt`,
`storage/src/jvmMain/kotlin/com/skohscripts/hermes/storage/SavedBase.kt`, the migrations and queries of
`storage/src/commonMain/sqldelight-learning/`, `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Record.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LearningPage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/OriginPanel.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ReleaseQuestions.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Additions.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/RemainingTimes.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/SuggestionsPage.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Load.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LoadPage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/SimilarWorkPage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LearningSwitch.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/TrainingPage.kt`; § Design names the planned ones. Tests:
`RecordRulesTest.kt`, `CopyRulesTest.kt`, `TextRulesTest.kt`, `LearningBaseTest.kt`, `LearningCopiesTest.kt`,
`SavedBaseTest.kt`, `RecordTest.kt`, `SourcesTest.kt`,
`CatchUpTest.kt`, `BackupTest.kt`, `LearningPageTest.kt`, `ProfileTest.kt`, `PastReleasesTest.kt`,
`CorrectedDatesTest.kt`, `OriginTest.kt`, `ScenarioTest.kt`, `CorrectedDatesPageTest.kt`, `SelectionTest.kt`,
`SelectionPageTest.kt`, `ScopeGrowthTest.kt`, `AdditionsParityTest.kt`, `LearnedAdditionsTest.kt`,
`RemainingTimeTest.kt`, `RemainingParityTest.kt`, `RemainingTimesTest.kt`, `NotBeforeTest.kt`, `SuggestionsTest.kt`,
`SuggestionsParityTest.kt`, `SuggestionsPageTest.kt`, `AdjustedParityTest.kt`, `TrainedTextsTest.kt`, `LoadRulesTest.kt`, `LoadTest.kt`, `SimilarWorkTest.kt`,
`SimilarWorkPageTest.kt`; § Success criteria names the planned ones._

Status: approved by the owner on 2026-12-24 (decision 0013); not implemented, except the corrected dates, the switch of
learning with its first figure, and the record of a refresh with the history of the tracker. The first, on 2026-12-29 (#220): the corrected dates and chance of a
release (R64, R65), beside its forecasts on the page of a release and in the list "Releases", recorded at each refresh
(R19), and "Where this comes from" for the figures of a release (R66);
§ The past of the releases says exactly what; on 2026-12-30, the share by week and the chance by a day (R48) and "What if"
(R49), on these dates, and the page "Training" with what these dates learn from (R67) and
what each project brings to them (R68), with the keys `unselected` and `datesReach` (R36): not the reach of the texts. The same day, learning turned on and off in one click (R1, the key
`enabled`) and what will still be added to a release (R27), with its gate (R11), its trainings (R18, R62), its
predictions (R19) and what they were worth (R13): § What will still be added says exactly what; and the time that
remains of a work item (R20), with the same gate, trainings and predictions: § The time that remains says exactly
what; and the value suggested for a criterion that a work item lacks (R29, with what R47, R63 and R66 say of it, #222), the
first figure read from the texts: § The suggested values says exactly what; and what the texts of the project teach these values (R60, R69, for 1.6.0, #222), without a download:
§ What the texts of the project teach says exactly what, the pack that would start it from published vectors not being built (R58, R59: § The packs); and the search of similar work that a person asks for,
with "Same title as #n", learning on or off (R30, R31, #222): § Similar work, and the same title says exactly what, the blocker read in a
mention and the work item that looks finished being withdrawn (R51, R53). The same day too, the corrected dates read the open work items of the release, its age and what it finished
lately (R64), in place of its forecast, and the learned end of a release is withdrawn (R21); in a product, they
learn from its other trackers first, the reach "the projects of the product" (R67) and the return of a tracker to its
own past being `product.md` R37 to R39 (#259); and, once measured, the work items that a release waits for, the chance
of being late and the suggested order are withdrawn (R22, R56, R70); and the page "Releases" says which releases are to
close, learning on or off (R54); and what moved, on the home page, in the weekly report and on the page of a release
(R50, #221); and the age of a work item judged beside the past stays in its state, learning on or off, the learned chance to leave it
being withdrawn (R26, #221); and, once measured or examined, the progress by effort, the record of the forecasts, the suggested effort, the list of
what is unusual and the detected topics are withdrawn, the pace that drops being K10 of `insights.md` (R23, R24, R25, R28, R55, #221); and the load by person, on a page of its own (R33, R34, #223, the keys `load`, `loadWeeks` and
`loadShares`), where R33 changed: a work item counts for one ordinary stay, not for the days it stays open (§ Decisions and pitfalls); and, for 1.5.0,
before when a work item will probably not be closed (R71, #461): § The word on the closing says exactly what. With these,
the first wave is complete (#220): the drift of a model (R46), the ranges adjusted on the replay (R13) and six keys are
withdrawn, and what R10, R14, R61, R62, R66 and R69 say of the texts, or of a use that would read the work items of another
project, was moved to #222. The second, on 2026-12-24 (#218): the base in its own
file (R41), the work items and the events that a refresh shows (R5, R6), the history of the tracker with its real days
and its first reading in the background, the closed work items first (R6, R57), the comments people wrote and what the
texts mention (R39, R40), the learning sources (R7), the forecast of each open release at each refresh (the second
sentence of R19), the automatic copies of the base and a damaged base set aside (R42, R43), the file on request and the
restore (R44), the switch of the record (R38), the exclusion of a project and "Forget what was learned" (R8), the
learning page for what exists (R35: the record, the base, its copies, a base set aside, "Save the base to a file" and
"Restore"; not the text model, the uses and "Train now") and the keys `record`, `excluded`, `sources`, `comments`,
`backupDays` and `backupWeeks` (R36); § What a refresh records, § What the history of the tracker gives, § The learning
sources, § The automatic copies and § The learning page say exactly what. Tickets: #215 and #30; one by wave: #218 (the
record), #220 (the forecasts), #221 (the flow and the order), #222 (the texts), #223 (the load).

Decisions: [0008](../decisions/0008-ml-forecasting.md) (the forecasts and the principles),
[0012](../decisions/0012-machine-learning-across-steering.md) (the pooled base, the other uses, the text model),
[0013](../decisions/0013-learning-record-and-proposals.md) (the record from now on, the backups, the comments, the
proposals, the drift) and [0017](../decisions/0017-resemblance-of-texts.md) (the resemblance of texts, the packs, the
training on the installation and its page), approved by the owner on 2026-12-26, which replaces
[0014](../decisions/0014-text-model.md). [0018](../decisions/0018-corrected-dates-and-origin-of-figures.md) (the
corrected dates, the end learned on releases, the origin of every figure, the projects a model learns from, the order
of the waves) was approved by the owner on 2026-12-26.
[0022](../decisions/0022-each-tracker-chooses-its-parts.md) (the parts of the steering each tracker takes part in) goes
with R71 and R72, written the same day; the owner left the choice open on 2026-12-26, and both were kept (#282). Once
measured, on 2026-12-30, both are withdrawn: nothing says when a work item that waits can start.

R71 is written again the same day (#461), as a word on the closing and not a day, once measured on long histories.

## 1. Business need

### Problem and goal

HERMES holds large bases: work items, their processing history (workflow states, blocked periods, releases),
milestones and dates, for every project it follows. Today each figure is computed project by project, from the
latest columns of the cache: the weekly throughput, the median duration of each workflow state, a Monte Carlo on top
(`forecast.md`). Five things are lost:

- **what makes one work item different from another**: theme, type, priority, size, dependencies, age in its state;
- **the history of the other projects**: a young or small project has too little history of its own, and its figures
  rest on a handful of items;
- **how far a figure can be trusted**: a progress of "62 %" or an end date says nothing of its own reliability, of
  its usual error or of the way it moves week after week, so the steering person cannot tell a sound figure from a
  fragile one;
- **what the texts say**: categorising, spotting a duplicate and finding the work item a request speaks of are done by eye;
- **the history itself**: what HERMES does not record while it happens (a weight that changed, a comment as it was,
  the forecast of a given day) cannot be read again later.

The goal: one learning base per installation, fed by every project, recorded from now on and backed up; and a
learned version of every steering figure that can profit from it, each with its range, its **measured** reliability
and its usual error, shown next to the current figure and only when it has proven better on the installation's own
history. From the texts and the history, HERMES also **proposes**: links, a priority, the labels
of the criteria, the closing of a milestone. A
person applies each proposal, or refuses it, and the models learn from both. The first figures wanted are the
progress of the releases and their end dates, statistically sound.

### Users and roles

- **Whoever reads a delivery page** (the right "delivery") reads the learned figures that the page shows.
- **Whoever may write on a page** (the rights to write the links or the work items, or to manage the project)
  applies a proposal made on that page, or refuses it.
- **Whoever has the new right "load by person"** reads the load page (R33).
- **The administrator** (the right "settings and roles") turns the record and learning on or off, chooses the
  projects, starts a training, saves the base to a file, restores it and forgets what was learned.
- **WALL-E**, the CI robot, takes no part: it gets no machine learning.

### Requirements

Each use keeps the number it has in decision 0008 (ML1 to ML6); the uses added by decision 0012 follow (ML7 to
ML12), those of decision 0013 (ML13 to ML17), then that of decision 0022 (ML18, a word since decision 0024). "Learned" is said of a figure
that comes from this spec, "current" of the figure HERMES gives without it. A "proposal" is a change that HERMES suggests
and a person applies.

#### Switches and limits

- **R1.** When the profile does not turn learning on, HERMES trains nothing, loads no text model, shows no learned
  figure and no proposal, and every page, export and conformance output is what it is without this spec. The record
  of the base has a switch of its own (R38). Four things show on the pages all the same: the corrected dates of a
  release (R64, R65), where a current figure comes from (R66), what these dates learn from (R67, R68), and the releases to
  close, which are a fact (R54). "Learning"
  and "Training" say what learning would change, in three lines: what it shows, what it computes and when, and that
  nothing leaves the machine. The administrator turns it on there with one click, and off the same way. It serves at
  once, as a saved selection does (R67), and stays in the profile (`learning.enabled`); turned on, the first training
  starts at once. The guide makes it known with a tip where it helps (`feature-guide.md` R16), never with a banner.
- **R2.** When learning is on, a learned figure is shown **next to** the current figure, marked "learned", and never
  in its place. A corrected date or chance (R64, R65) is marked "corrected" in the same way.
- **R3.** With the record or learning on, HERMES sends nothing more out of the machine: its only requests are the
  readings of its connectors (R7, R39 and R57 included).
- **R4.** When HERMES proposes a change (a label, a link, a priority, a move to another
  workflow state, the closing of a milestone), it changes nothing by itself: the change is made by a person, with
  the page's own action, through the guards, the role lock and the dry run (`guards.md`, `dry-run.md`). The weight
  of a work item is never written (GRD-08).
- **R38.** When the profile does not turn the record off, HERMES records the base (R5 to R7, R19, R39, R40) from the
  first version that ships the record, whether learning is on or off, so that the history is there the day learning
  is turned on. With the record off, HERMES adds nothing to the base, and learning cannot be on: a profile that
  turns learning on and the record off is refused when it is checked. The learning page says, even with learning
  off, that the record is on, what it holds and since when (R35). At each start, HERMES says on its output that it
  records the history of the work items, and in which file; with the record off it says nothing of it, and neither
  opens nor creates the base.

#### The learning base

- **R5.** When the record is on, HERMES keeps one learning base for the installation. For each work item of each
  project it follows, open or closed, whenever it was closed (R57), the base holds what identifies it (tracker,
  project, number), what is known of it (title, description, labels, weight, author, assignees, release, parent,
  the days of its creation, closing and due date),
  its **events**, each with its day (entered or left a workflow state, blocked or unblocked, entered or left a
  release, closed or reopened, label added or removed, weight changed, assignee changed, blocker declared or
  lifted), the **comments** people wrote on it (R39) and the **mentions** its texts make (R40). For each open
  release it holds the forecasts of each day (R19).
- **R6.** When a refresh of a project ends, HERMES adds to the base the events that the refresh shows, dated the day
  of the refresh, but a closing, which bears the day the tracker gives it (§ What a refresh records); when the
  history of the tracker is read (`storage.md` R24 and R25), the events it gives, with
  their real days, replace the events of the same kind that a refresh dated for the same work item.
- **R7.** When the profile lists learning sources, other projects of the delivery tracker, HERMES reads their work
  items, their history and their comments for the base only: read-only, at most once a day, in the background; they
  appear on no page but the learning page, and nothing is ever written to them. None by default, 50 at most; a source
  that cannot be read is skipped and named on the learning page (R35).
- **R8.** When an event enters the base, it stays: the base has no age limit. When a project is excluded in the
  settings, or a learning source taken out of their list, its work items leave the base at the next refresh. When the
  administrator confirms "Forget what was learned", HERMES deletes the base, the models, the recorded predictions and
  answers, the automatic copies (R42) and those kept before an upgrade (R41), and nothing else: a file saved on request (R44) is the administrator's. A
  reading of the history that runs meanwhile (`storage.md` R30) brings nothing of it back: it records a work item only
  while the base holds it.
- **R39.** When a refresh of a project ends and its tracker has comments, HERMES adds to the base the comments people
  wrote among the last 20 notes of each work item (the request of `providers.md` R32), each with its text and the time
  it was written; the author is not kept, and the notes the tracker wrote itself are left out. The older comments of a
  work item are read once, in the background, with its history (R57; the request of `providers.md` R28, within its
  bounds, or on GitHub the query of the whole history, `providers.md` R55). A comment that was edited replaces its text, and a comment the tracker no longer gives leaves the base, at
  the next read that reaches it (§ What a refresh records). With `comments` off in the profile, or on a tracker without
  comments, the base holds none and the learning page says so.
- **R40.** When a description or a comment of a work item names another work item of a followed project (its number
  after `#`, or its web address) or a request of the links (`links.md`), HERMES keeps the mention in the base: what
  is named, the day of the text, and the sentence around it, 200 characters at most.
- **R57.** When a project or a learning source enters the base, every work item it holds enters with it, the closed ones
  included, however long ago they were closed. HERMES then reads from the tracker, once for each work item and in the
  background, its history (its milestone events and its label events, `providers.md` R8) and its older comments (R39),
  and records the events with their real days (R6): the closed work items first, the last closed first, then the open
  ones. Those of the project come with the reading of its whole history (`storage.md` R25, R30); what still waits once
  that one has ended, and what the learning sources hold, is read after each refresh, 500 work items at most. A reading
  that the tracker refuses, or that comes to the fifth of the limit that `storage.md` R32 leaves, stops until the next
  refresh, and the learning page says how many work items still wait (R35). Of a project read page after page, the history of the open work
  items only is read, and nothing after a refresh (`storage.md` R38). A training reads every closed work item of
  the base, whatever its age: its stays in each workflow state for the durations, its weight for the effort, its labels,
  its release, its priority, its blockers and its links for the proposals, its texts for the resemblance.
  - A base that missed some of what was read, as a run cut before its refresh was recorded leaves it, takes the events of the work items that
    still wait from those that HERMES keeps of the last reading (`storage.md` R25), as long as they stand: the tracker is not asked for them
    again. It takes them before each replay of the past (R64), that of the start included, so that the dates move once. Where the older
    comments are read too, the first reading takes them, and asks the tracker for these comments alone.
- **R9.** When work items of several projects are compared, a workflow state counts by its rank among the workflow
  states of the profile, and a criterion (theme, type, priority) by its name in the profile (`categorisation.md`
  R1). A work item whose labels match no workflow state gives its creation and its closing only.
- **R10.** When the dates of a release are corrected (R64), a release of another project within reach (R67) weighs 1, as
  one of the project does, and those of all the other projects weigh 5 in all at
  most, however many they are, those of the other trackers of the product first (`product.md` R37). For the corrected
  dates (R64), the public releases that HERMES ships complete them up to 5: they weigh 5 for a base of one project, and nothing once the other projects have 5 releases. The additions
  (R27) read the releases of the project alone, beside public ones that weigh 5 in all.
  The time that remains of a work item (R20) reads the stays of its own project alone, beside public ones that weigh 10 at each
  age: other projects of the base were not measured for it.
  The figure says how many examples it rests on and how many come from
  other projects. **Moved to #222**: when a figure is learned for a work item on those of other projects, each of these weighs
  0.5 of one of its own, while its project has fewer than 300.

#### Keeping the base

- **R41.** The base lives in its own file of the data directory, `learning.db`, apart from the cache (`storage.md`
  R14): emptying or rebuilding the cache takes nothing from the base, and a damaged base stops no page (R43).
  - When HERMES is about to upgrade the base to the version of its format, it first keeps a checked copy of the whole
    file in `backups/`, `learning-v<version>-<day>.db`, by the rules of the cache (`storage.md` R36, R37): encrypted as
    the base is, with its key, the 3 newest kept, apart from the automatic copies (R42) and from those of the cache.
  - When that copy cannot be written, or when the upgrade fails, the base stays as it was, nothing is recorded during the
    run, and the error output says why, "The learning base <file> was not upgraded: <what failed>. Nothing was changed
    in it, and the copy <copy> holds the same.", or the sentence of `storage.md` R36: such a base is not damaged, and
    is never set aside. An upgrade that the machine stopped halfway starts again from the rows as they were.
  - When a newer HERMES upgraded the base, the error output names the newest copy that this one knows: "To go back to
    this HERMES, put the copy <copy> in the place of that file: what was recorded since that copy is lost."
- **R42.** When the first refresh of a day ends and the base has changed since its last copy, HERMES writes a
  compressed copy of the base, taken between two writes, into `backups/` of the data directory; it checks that the
  copy opens and counts the same work items, events, recorded forecasts, comments and predictions as the base, then
  deletes the copies beyond those of the 7 most recent days that have one and the first copy of each of the 4 most
  recent weeks that have one (by default; a week starts on Monday). A copy holds what cannot be computed again
  (work items, events, comments, mentions, recorded forecasts and predictions, answers), not the vectors of the
  texts nor the models. A copy that fails is deleted, leaves the others, and the learning page gives the error; the
  record goes on. On an encrypted installation the copy is the rows of the base, compressed then encrypted, and
  nothing of it is written in clear on the way (`encryption.md` R12). A day has one automatic copy; the bases that
  restores replaced on that day are kept beside it (R44), and the copies of a day are kept or deleted together.
- **R43.** When the base cannot be opened, or fails its check at start, HERMES moves it aside under a dated name,
  starts an empty base that records again, shows the current figures on every page, and says so on the learning
  page, where the administrator finds "Restore the copy of <day>" for each automatic copy. HERMES restores nothing
  by itself, and deletes no automatic copy while a base set aside waits. A base that a newer HERMES wrote, or that could
  not be copied or upgraded, is not damaged: it stays where it is, and nothing is recorded during the run (R41). On an encrypted installation the
  base set aside stays encrypted as it was, and one found in clear is encrypted as it is set aside
  (`encryption.md` R7).
- **R44.** When the administrator asks "Save the base to a file", HERMES answers the file
  `hermes-learning-<day>.db.gz`, a copy as R42 makes them, which carries the version of its format. When the
  administrator gives such a file, or chooses an automatic copy, to restore, HERMES refuses a file it cannot read
  ("This file is not a learning base of HERMES.") or of a newer format ("This base was saved by a newer HERMES."),
  shows what the file holds next to what the base holds (work items, events, comments, forecasts of releases, first
  and last day) and, once confirmed, replaces the base with it. The replaced base is first kept as one more automatic
  copy of the day, which takes the place of no other copy; a base that holds nothing is not kept, nor is any when
  the profile keeps no automatic copy, and the page says which before the confirmation. A restore replaces: it
  never merges two bases. The models are trained again at the next training. On an encrypted installation the file
  is encrypted with a passphrase of its own (`encryption.md` R13).

#### What every learned figure obeys

- **R11.** When a model is trained for a use and a project, HERMES replays it on the last resolved cases of the
  project, 300 at most, oldest first, each time with what was known before that case only, and
  compares it with the current method on the measure of the use (§ Measures). The learned figure is shown only when
  it is better by the margin, 5 %, and its ranges held 70 % of these cases or more. Otherwise the page shows the
  current figure alone, with "Learned figure not shown: over <n> past cases, it did not come clearly closer to what
  happened than the current method (average error: <learned> against <current>).", where "clearly" is the margin and the
  average error the measure of the use, or "Learned figure not shown: its ranges held <x> % of the <n> past cases, under
  the 70 % asked." **With fewer than 50 cases, or cases of fewer than 10 releases or work items**, a use whose method was measured on public
  projects that gave it none of its constants is shown, and says so: "Measured on 26 public projects, not here yet: <n>
  of 50 cases, <r> of 10 releases."; from both minimums on, the measure made here decides alone. Any other use says how many
  past cases it has of those it needs (R29: "60 of the 100 categorised work items needed.").
- **R12.** When a learned figure is shown, it is a range and never a single value: P50 · P85 for a duration or a
  date, P10–P90 for a quantity or a share. With it come the number of examples (R10), the day of the model, the
  seed, its measured reliability, "<x> of the last <y> fell inside the range", and, for a duration or a date, its
  usual relative error (R45). The day and the seed may be in its panel alone (R66).
- **R13.** When reality has settled 30 predictions of a use or more, the page says how many of the last 50 fell inside the
  range, in place of what the replay gave, and marks the figure "unreliable", by the word alone, when fewer than 70 % or
  more than 90 % did. For the additions (R27), reality settles one range a release, the middle one of those shown. For the
  time that remains (R20), what its second day held is said in place of the share inside a range, and "unreliable" comes under
  70 % or over 95 %, as that day is one that 85 % should not go past. No range is adjusted on the replay: the one is read on
  the gaps of the past, the other on its stays, as they were.
- **R14.** When a learned figure or a suggested value concerns a work item, the page gives past work items that it rests on,
  each with its own outcome. For R20, on the form of the work item, they are the last ones to leave the state over the
  last 730 days, among those that had stayed in it as long, 5 at most; for a suggested value (R29), the three that weighed the
  most. **Moved to #222**: for a proposal that compares texts, 5 comparable work items at most, and the 3 factors that weighed most.
- **R15.** When a case is replayed or an example built for a day, only the events of that day and before are read:
  no information from the future.
- **R16.** When the same base, the same settings and the same seed (1234) are given again, on the same
  version, every learned figure is the same, to the bit.
- **R17.** When durations are learned, the open work items count: an item still in a state after 40 days says that
  its stay lasts more than 40 days (a censored observation).
- **R18.** When a refresh ends with learning on, a training starts in the background, one at a time, so that every
  model follows the history and the answers (R47) as they arrive; a page never waits for it. A training is stopped
  when the application closes and starts again at the next refresh. The training of the additions (R27) follows the
  replay of the past (§ The past of the releases), and is short: "Training" says "not measured yet, the
  first training is running." until then, and the page of a release shows its current figures alone. That of the time that
  remains (R20) comes next, until the work items leave their state then until they are closed; one that fails does not stop
  the others. The training of the suggested values (R29) runs after them and apart: the button of R1 and the figures above never
  wait for it, and it does not run when nothing that it reads has changed since the last one, nor, with more than 1,000 work items, twice a day
  before there are a tenth more.
- **R19.** When a learned figure is shown for the first time on a day, HERMES records the prediction (use, work item
  or release, range, day) so that R13 measures real predictions and not replays alone. When a refresh ends with the
  record on, HERMES also records, for each open release, its current forecast (`forecast.md` R12), its scope, its
  done items and its due date on that day, and its corrected dates (R64) when there are any: the forecasts of
  a release, day after day (R50). What a page said of the additions (R27) is settled by the first training
  that finds the milestone of its release closed: what entered the release after that day, counted as the replay counts
  it. A day after the end of the release is not settled. What a page said of the time that remains (R20) is settled on the
  second day it gave, or 180 days later when it gave none, whether the work item has moved or not: settled as soon as one moves,
  the predictions would count the fast ones first and look better than they are. A value that a page suggested (R29) is recorded once
  for each work item, and settled as R47 says. A shared page and a demo record nothing.
- **R45.** When a learned duration or date is shown, it says its usual **relative error**: the median, over the
  replay of R11, which each release joins once it is delivered, of the gap between the
  P50 and what happened, divided by the real duration (1 working day at least), as a whole percentage, with its
  85th percentile: "usually within 18 % (P85: 41 %)". The current figure next to it gets the same two numbers,
  computed the same way. For the end of a release, corrected or current, the replay is that of § The past of the
  releases, in calendar days, one forecast a release; a cautious date (P85) has no error, as it is far on purpose. The time
  that remains of a work item (R20) gives how often its two days held, and no relative error: the real time of those that are
  still there is not known, and leaving them out would make the error look small.
- **R46.** (withdrawn on 2026-12-30: the drift of a model, told by its relative error growing since its training, and the
  examples that age. No use has both a training and a relative error, and R13 already tells, on real predictions, a range that
  holds no more. § Decisions and pitfalls.)
- **R47.** When a person applies a proposal, or refuses it with "Not this", HERMES records the answer and its day. An
  applied proposal is a resolved case from then on. A refused one is not made again for that work item and counts as
  a wrong proposal in the measure of its use. At each training, the share of comparable cases that a use asks for is
  set to the lowest value, from the one its requirement gives up by steps of 5 points, at which its replayed
  proposals, the answers included, reach the minimum of its measure (§ Measures). The learning page gives, for each
  use, the proposals made, applied, refused and left without answer. A label or a link applied from a
  proposal keeps that origin in the base: it is an example like another for the training, but it is counted apart in
  "right <x> times out of <y>", so that a model is not proven right by its own proposals: "<x> of <y> without help,
  <a> applied of <b> proposed". Built for the suggested values (R29), whose § says when an answer is known.

#### Forecasts (first wave; ML17, third wave)

- **R20.** (ML1) When an open work item is in a workflow state since a day that HERMES knows, HERMES gives the time that
  remains **until it leaves that state**, as two days: that of one chance in two, and that of 85 chances in 100. They are
  learned on the past stays in that state in the project (§ The time that remains), from its age in it: a stay already longer
  than usual lengthens what remains. When the day of one chance in two that it is closed is 60 days away or less, HERMES
  also gives the time that remains **until it is closed**, as that day and that of about 8 chances in 10. These are calendar
  days, 180 at most: beyond, HERMES says so and names no day.
  - **On the form of a work item** (`backlog.md` R8), under its title: "<state> for <n> days. One chance in two that it leaves
    this state by <day>, 85 in 100 by <day>." and "One chance in two that it is closed by <day>, about 8 in 10 by <day>.",
    each marked "learned", with what such days were worth and what they rest on, then the panel of R66. From 20 past stays in this
    state on, the count of `forecast.md` R23 stands first and gives the age, which the first sentence then leaves out; when the days are
    not shown (R11), this count stays, with the reason under it. **In the table of the
    stuck work items** (`forecast.md` R24), two columns, the two days to leave the state. **On the lines of "To do"** that are
    in progress (`work-queues.md` R27), the first sentence, under the title, that no copy takes.
  - HERMES never writes "at the latest", as one work item in six goes past the second day, nor "probably around", as the real
    time is between half and double the first one for one work item in three, nor "done" for "closed".
  - Neither the texts, the labels nor who works on it count (decision 0018). A work item without a workflow state has the
    time until it is closed alone.
  - A tracker whose key `dates` is `false` has none of these days (`product.md` R76).
- **R21.** (withdrawn on 2026-12-30: the end of a release learned by the installation, ML2. What it was to read, the
  open work items and the age of the release, is in the corrected dates (R64) since that day, for everyone, without a
  training and without 20 delivered releases. On the 43 public projects that gave the constants of R64, a model that the
  installation trains did no better than these: its loss was 9.1 % higher [-2.6; 20.8] alone, and 2.2 % higher [-1.1;
  5.7] beside 3 other projects. § Decisions and pitfalls gives both judgements. The trials by work item, which gave this
  date before 2026-12-26, are withdrawn too, R70.)
- **R48.** (ML2) When the corrected end of a release is shown (R64), the page gives, on request,
  what its range is made of, if this release missed as the past ones did, in the folded panel "By when, really?". The
  sentence on the correction (R64), above it, gives the number of past releases and how many come from other projects.
  - **Three dates**, in one sentence: those that 10 %, 50 % and 85 % of the outcomes do not exceed (P10, P50, P85). A date
    beyond the horizon (R64) is said "more than 10 years".
  - **The chance to be done by a day** that the person types: the corrected chance of R65 for that day, with what such
    chances were worth: "71 % chance to be done by 2026-05-20. Of 13 past releases given 67 % or more, 11 ended
    in time.", or "Too few past releases had such a chance to say what it is worth." under 5 of them. The day is in the
    address of the page, which opens on the panel, and is kept nowhere. A day that is not after the one the forecast starts from gives "No chance to
    be done by <day>: the forecast starts on <day>."; a text that is no day, "A date is written YYYY-MM-DD.".
  - **The share of the outcomes that end in each week**, a week being named by its Monday: bars with their value written,
    from the week the forecast starts in to that of the latest date of the page, among the P50 and the P85, current and
    corrected, and the due date. Over 26 weeks, each bar holds as many weeks as it takes to have 26 bars at most. A last
    bar, empty, holds what ends later. The due date, the current P50 and P85 and the corrected ones are marked with a
    line and their name; a due date that has passed is said under the bars. The same figures are in a folded table, with
    the share done by the end of each bar. A share is what the chance (R65) by the last day of its bar adds to that of the
    bar before: the bars add up to 100 % and contradict no chance.
  - A project without a delivered release has no corrected chance (R65), so neither shares nor question: the panel gives the
    three dates, and says "The share of each week and the chance by a day come with the first delivered release of this
    project: until then, its dates rest on other projects alone.".
- **R49.** (ML2) When the person asks "What if" on a release that has work items remaining and an end, HERMES computes its
  end again under one change, and gives it beside that of the release as it is, in the folded panel "What if": without the
  work items that the person ticks to take out; with another due date; or both. The scenario reads the corrected end
  (R64) when the page shows it, else that of the trials (`forecast.md` R12), else the projected end alone (`forecast.md`
  R11): it needs neither a training nor learning on, and whoever may read the page may ask it, a view shared by a link
  included, which reads that of the trials as it holds no corrected date (R64, R66).
  - **One sentence first**: what is changed, by how many days the median date comes earlier, and the chance to hold the
    due date beside what it was: "Without these 4 work items: 8 days earlier, 90 % chance to be on time instead of 87
    %.", "Due on 2026-07-15: 91 % chance to be on time instead of 82 %.". When the median date stays: "the date does not
    move: the change is too small to tell", or, for a date of the trials, "the date does not move, as the forecast
    counts whole weeks". When its kind of end has no chance (R65), the median date is compared with the due date asked:
    "the median date is 10 days after it" or "the median date holds it". Once every work item is taken out: "nothing
    remains to do.".
  - **Then the figures**, as it is and with the change: the work items remaining, the due date when it changes, the
    projected end, the median and the cautious dates and the chance, these three of one kind, which a line names.
  - **The form** holds the due date and the work items that remain (`forecast.md` R1), the least advanced first, each with a
    box to tick. The change is in the address of the page, which opens on the panel: it can be sent, and works without
    script. An empty due date is that of the release; a work item that is not one of those that remain is ignored; a text
    that is no day gives "A date is written YYYY-MM-DD."; a change that changes nothing, "Nothing changes: tick a work item,
    or type another due date.".
  - The pace, the trials, their seed and the correction are those of the page: a change that changes nothing gives the same
    figures (R16), and taking work out never ends later. On the corrected end, the open work items alone change: the age
    of the release and what it finished stay those of the day, even without the work item that entered it first. A
    scenario is computed for the page and written nowhere. (Two scenarios withdrawn on 2026-12-26, decision 0018: one
    place more or less, which the corrected dates do not read, and the usual additions, which they already hold.)
- **R70.** (withdrawn on 2026-12-30: the trials by work item, ML3 and ML16, which were to say which work items a release
  waits for. On 50 public projects, the one they named first was among the last ones closed as often as the oldest open
  one, and no more; both were right one time in three. § Decisions and pitfalls gives the figures.)
- **R22.** (withdrawn on 2026-12-30: the chance of being late, ML3. For a release, it was what the corrected chance leaves
  of 100 %: R65 says the same thing. The chance that a work item is closed by a day missed the rule written before its
  measure, and is not shown; the number of work items done by the due date and the share of the trials in which a release
  waits for one went with R70. § Decisions and pitfalls.)
- **R23.** (withdrawn on 2026-12-30: the progress by effort, ML7. Counting what remains of each open work item, the
  progress is 27.6 points away from the share of the time that went by, in the mean, for 29.0 with the plain count: nearer, but under the bar of
  5 % written before, and a same share of 0.6 for each of them does about as well, 27.8. `forecast.md` R10 gives the progress by state, and its R32 what remains in
  units of work. § Decisions and pitfalls.)
- **R24.** (withdrawn on 2026-12-30: the record of the forecasts, ML7. "Where this comes from" (R66) says how often the dates
  held and their usual error, for the corrected ones and the current ones, and "What moved" (R50) how a forecast slid: a panel
  on "Releases" would have added the gap in working days alone.)
- **R50.** (ML17) What HERMES recorded of its forecasts (R19) says **what moved**, with learning on or off: these are facts,
  and nothing is computed again.
  - **The drift of a release.** When an open release that has work left has forecasts recorded over 2 weeks or more, its page
    gives, under its answer, its median and its cautious date week after week over the last 4 weeks, next to its due date:
    the last forecast of each week, counted back from the last one. The due date is said once, above the table; it has a
    column in it only when it moved. They are the dates that the page reads first, the
    corrected ones when the first and the last week have them, else the current ones. One sentence above the table says by
    how many working days the cautious date moved. When it moved back by as many calendar days as went by, or more, the page
    says "Its end recedes as fast as time passes." and leads to "What if" (R49); over the whole 4 weeks, it also says how often such
    releases took longer than usual on public projects (§ Measures).
  - **What moved since a day.** The home page (`skeleton.md` R35) and the weekly report (`weekly-report.md` R7) say in one
    to five lines what changed between two recorded days, the one that matters most first: a release whose cautious
    date passed its due date; one that has no cautious date any more; a cautious date 5 working days later or more; the
    work items that are blocked since; a release that holds its due date again; a cautious date 5 working days
    earlier or more; the work items that are blocked no more; the work items that came into a release or left it. A
    release has one line, which ends with what came in and went out; beyond five lines, the rest is counted. Each line
    leads to its page: that of the release, or "To do". When nothing moved, one line says so.
  - **Like with like.** The cautious date is the corrected one when both days have it, else the current one. A forecast
    recorded before HERMES counted its dates as it does now is compared with none: an upgrade is no drift, nor is the first
    whole reading of the history, which gives the past that corrects the dates. As long as the day compared with is older
    than that, one line says since when HERMES can compare the dates.

#### Flow (third wave; ML5, first wave)

- **R25.** (withdrawn on 2026-12-30: the suggested effort, ML6. Nothing can tell whether it would be right: of the 7 public
  projects that give weights, 3 could be read, none with 50 cases. Decision 0018 had already found it about as far off as the
  median weight. A person writes the weight in the form of the work item, `backlog.md` R8.)
- **R26.** (ML4) When an open work item is in a workflow state, its age in it is judged beside the other stays in that state,
  one that goes on after 90 % of them are over being "unusually long": a count, with learning on or off, that `forecast.md` R23 describes, with what it was worth on
  public projects. (The learned chance that it leaves the state within 7 days is withdrawn on 2026-12-30, once measured: § Decisions and
  pitfalls. The two days of R20 were judged apart, and stay.)
- **R27.** (ML5) When a release is open, with 3 work items or more left to do, HERMES gives the work items that will still
  be added to it before its end, as a range, learned on what the delivered releases of its own project gained, beside
  public ones (§ What will still be added). The page of the release says it in one sentence, under its answer. When the
  release is at risk (`forecast.md` R13), the sentence adds that closing the release to new
  work is one way to hold its due date. The corrected dates (R64) already hold these additions: they
  are never added to them, and the panel "Where this comes from" says so.
- **R28.** (withdrawn on 2026-12-30: the list of what is unusual, ML10. Read on public projects, one of its reasons tells
  something that no page says: the pace that drops, which is K10 of `insights.md`. The others never happen, say what a page
  says already, or could not be read: § Decisions and pitfalls gives the figure or the reason of each.)
- **R55.** (withdrawn on 2026-12-30: the detected topics, ML16. A theme whose open work items hold 5 of other themes or more
  named nothing in the 6 public projects where it could have. K1 of `insights.md` names the work item that holds the others,
  and the panel of the dependencies between themes, `dependencies.md` R33, the themes that wait for each other. § Decisions and
  pitfalls.)
- **R56.** (withdrawn on 2026-12-30: the suggested order of "To do", ML16. All it added to the order of `work-queues.md` R7
  was the stake of a work item, made of the two figures withdrawn with R22 and R70. "To do" has one order, that one.)

#### Texts (second wave)

- **R29.** (ML8) When an open work item has no value for a criterion of the page "Categorise", HERMES suggests one, learned from
  the work items of its project that have one by a **classifier**: for each value, a logistic regression on the words and the
  sequences of characters of the title and of the description, whose share is the probability it gives (§ The suggested
  values). A criterion needs 100 categorised work items, that of the themes 200; a value that fewer than 3 of them bear is left out,
  and so is a criterion whose values are workflow states. A value is suggested when its share reaches the level of R47, and when
  the criterion passes the gate of R11 against its most frequent value. It comes with its share, the three work items that
  weighed the most, "Right <x> times out of <y> on your history" and where it comes from (R66). "Apply" sends the label as the page
  does (`categorisation.md` R8 and R11); several suggestions are applied or refused at once, each one ticked by the person, alone or with all those of its value.
- **R30.** (ML9) When a person asks for the **similar work** of a work item, or of a title that they type before they create one,
  HERMES lists the work items whose texts are the closest to it, the closest first: 5 for each tracker, and 10 of the other side when the requests
  of one tracker are read whole (`product.md` R77), from a work item to these requests or from a request to the work of the team. The person
  chooses the trackers, and the open ones, the closed ones or both. Each line has its state, its release, the day it was closed and how long it took, and says when the two are
  linked already. It asks for no level and claims nothing: the page says how often such
  lines hold a known duplicate, or the work item that people linked. These trackers are those that have the part `backlog` or `links` (`product.md` R48), and a request tracker that is read whole, whatever its parts (`product.md` R77). When an open work item has the **same title** as one created before it, by the rule of § Similar work, and the
  same title, HERMES says "Same title as #<n>" on its form and in "Categorise"; "Not the same" is remembered. Both
  compare texts and learn nothing: they are there with learning on or off. HERMES closes and merges nothing, and links two work items only
  on "Link", also between two trackers, as "related" (`product.md` R24, R72). Under a list with 3 closed ones or more, a sentence says how long most of them took: it is a count, no forecast. A line has "Put in “To do”" too, when its tracker is not in "To do" (`work-queues.md` R43). It compares 50,000 texts at most, fewer with less memory than 1 GB, and
  says what it leaves out (`product.md` R77). When HERMES stops while it reads them in the background, the reading ends at once. (The list shown by itself and the "probable duplicate" by closeness were measured and not built: § Decisions and pitfalls.)
- **R31.** (ML11) When a request has a subject and no work item, its row on the links page leads to the same search, "Look for
  similar work", asked with its subject, in the tracker that this page covers (`product.md` R49). A request that HERMES reads whole (`product.md` R77) is asked with all its
  text, in every tracker, as R30 does. "Link" beside a work item of the tracker of this page gives it to the
  request as the page does (`links.md` R5).
- **R51.** (withdrawn on 2026-12-30: the blocker read in a mention, ML13. Of 10,570 mentions between open work items of 24 public projects,
  5 were followed by a declared blocker: § Decisions and pitfalls.)
- **R52.** (ML14) When the profile names the labels of the priority as a criterion, HERMES suggests the one that a work item lacks as
  it does for any other criterion (R29), without a rule of its own. It suggests no release: measured on 2026-12-30, it was right half of
  the time (§ Decisions and pitfalls).
- **R32.** When texts are compared, the text of a work item is its title and its description. What HERMES wrote itself in a description is no part of it, in any use of
  the texts: what stands between its markers, those of the profile and those that it has by default, the blocked-by section, under any heading that the
  profile accepts (`guards.md` R3 and R4), and the line of a related work item, "Related to <address>", in each language of the interface
  (`product.md` R73). Nor are its reminders (`ci-robot.md` R8) among the comments that R60 reads. HERMES compares them **by words**, without
  any model: the single words, without accents, and the sequences of 3 to 5 characters inside the words, each weighed by its rarity in the project, the two scores counting the same. For the values that a work item lacks (R29),
  and for nothing else, the vectors of R60 add a third score that counts as much, for each criterion where the sum
  beats the words on the replay of R11: of 100 work items without a theme, 27.7 then get a good suggestion, against 21.0 by the words alone. The search
  of R30 never reads them: on French projects it found fewer known links with them (41.1 % against 42.5 %). The scores give an
  order, and no level from which two texts would be called similar or duplicates. HERMES writes no text of its own: what it
  shows of a text is a sentence quoted from a work item.
- **R58.** (not built, it waits for the owner: § The packs) When HERMES offers a pack, it comes with its **source record**, which is in the package of HERMES: its name
  and its publisher, the address it was fetched from, the exact revision, the day it was fetched, its licence with the
  licence text, its description as the publisher wrote it on that day (its card), the dimensions kept, its size and
  the SHA-256 of each file. The learning page shows the record, and the card in full, before the download and after
  it, without a request: they stay readable when the address changes or disappears. A pack that does not match its
  record is not loaded: the resemblance by words is used, and the learning page says so (R32). A HERMES that changes
  a pack changes its record with it.
- **R59.** (not built, it waits for the owner: § The packs) When learning is on, the learning page offers the administrator the **packs** (§ The packs), each with its
  use, its size, its licence and its record. "Download" makes one request, to the address written in the package,
  which names the pack and nothing of the installation, and follows the proxy of the installation as the other
  requests do; "Use a file" takes the same pack from a file. HERMES checks every SHA-256 before it puts the pack in
  place; a download that fails or does not match leaves nothing behind, and the page gives the reason. "Remove"
  deletes a pack, and what was adjusted from it, after a confirmation. HERMES downloads nothing by itself, at the
  start, at an update or at a training, and no page but the learning page speaks of a pack that is not in place.
- **R60.** When learning is on and a criterion has 50 past cases to be judged on (R11), HERMES **learns from the texts of the project** which
  words go together: a vector of 256 numbers for each word. A training starts **from nothing**, without any download,
  each word from the 256 signs that its own letters give; a start from published vectors is not built (§ The packs). It reads the 5,000 latest work items of the project, open or closed: their **titles**, their **descriptions**, their
  **comments** (R39), the **links** between them (a work item and one that it mentions, R40, the blockers that a description
  declares among them) and their **themes**. Two linked work items come closer than two others; a title and its own description
  too; a work item and what was said on it too; and two work items of one theme. A training starts again from the same place, never from the last
  one, so that the same base gives the same vectors to the bit (R16). The replay of R11 compares a case with vectors made of what was
  known before it (R15), in 4 parts. The vectors stay in the base: they hold traces of the texts, so they are in no copy (R42), no export and
  no file saved on request, and "Forget what was learned" deletes them (R8), as does a profile that no longer reads the comments. Without
  comments (`learning.comments` is `false`), links or themes, the training reads the rest. § What the texts of the project teach says when it is made.

#### What waits for another tracker

A tracker may be followed without being planned (`product.md` R48): others treat its items at their own pace, and the
work waits for them. No day that was measured says when such a wait ends, but a word does, for most of these items: before
when they will probably not be closed (R71). The links page gives the status of each linked request, as the last
synchronisation read it (`links.md` R10), and leads from a request without work item to the search of similar work (R31); the
form of a blocker that is a work item gives its own days (R20).

- **R71.** (ML18, a word in place of the day that was withdrawn) When an open work item will probably not be closed soon, HERMES says
  before which day, by the curve of the closings of R20 at its age: 180 days from today when the chance that it is closed by then is
  20 in 100 or less, else 90 days when the chance by then is. Otherwise it says nothing.
  - **The sentence**: "Probably not closed before <day>: <n> in 100 like it were still open six months later.", or "three
    months later", marked "learned", where <n> is what the curve gives. It never goes without its count, as it is said of nine open
    work items in ten on some trackers, and the count is what tells one from another.
  - **The gate**: a word is shown only where it was right on the past of **this tracker**, 80 times in 100 or more, over 100 cases of 30
    work items or more (§ The word on the closing). Each word has its own. No measure of the public projects stands in for it.
    When the word that applies is not shown, the form says why: "When it will probably be closed: not shown.", then how often it was right and
    what is asked, or how many cases there are of those it takes.
  - **On the form of a work item** (`backlog.md` R8), after the days of R20: the sentence, what the word was worth on this tracker, and
    its four lines in "Where this comes from" (R66), which say that a closing counts whatever its reason, a refusal included. For a
    tracker that is in "To do", the days of R20 say more: the word stands there only when they give none.
  - **In "To do"** (`work-queues.md` R27, R28): the sentence under the blocker of another tracker of the product, a request that is read whole included, in the waiting list and
    under the dependencies of a line, by the name of the blocker when the line waits for several. No copy takes it.
  - **What the pages said is judged on its day** (R19): right when the work item was still open then, wrong when it was closed before, and not
    counted sooner, even once closed. From 30 work items on, the form says how many were right in place of the past of the tracker, with "unreliable" under 70 in 100 (R13).
  - **In a list**, never the sentence on each line: a column, "Closed within 6 months", gives the chance of each, in %, where the word on six
    months is shown for its tracker, with one line under the table that says that it is learned and what it counts. It stands beside each blocker
    of "Waiting for another tracker" on the page "Product" (`product.md` R26), and on "Work items" for who asks for it: the link "See
    first those that have the best chance to be closed within 6 months" (`backlog.md` R2), and beside each linked request on "Links" (`links.md` R10). The list of a tracker that somebody
    picked on "Work items" (`product.md` R48) always has it, with under the chance the short word, "not before six months" or "not before three months", where that word is shown;
    neither is recorded (R19), as one page would write a line a day for each of a thousand work items. The gate judges the word, so the chances of 20 in 100 or
    less; how often those above come true was not measured on the tracker, and the column serves to compare, not to promise.
  - A request tracker that is followed (`product.md` R77) has both beside its requests that a work item waits for. HERMES only reads it, so
    its requests have no form.
  - A tracker whose key `dates` is `false` has neither (`product.md` R76), nor do the exports, the report and the shared pages.
- **R72.** (withdrawn on 2026-12-30: the requests to link to a work item that has none, ML11. It asked for the list of the
  open requests, which nothing else reads without R71, and nobody measured what it would find. From a request to its
  work items, there is R31.)

#### The training, in view (from the first wave)

- **R61.** When `GET /learning/training` is requested, HERMES answers the page "Training · HERMES": where each model
  is, what it learned from and what it is worth (§ The training page). It opens on the model of the texts, in one of
  the states of § The states of a model, then gives the other uses. The page reads what the trainings recorded (R62)
  and computes nothing; a figure that no training gave yet is written "not measured yet", never 0.
  The page "Training in progress" is withdrawn on 2026-12-30 (#222): nobody waits for a training, as the words serve until it ends
  (§ Decisions and pitfalls).
- **R62.** When a training ends or fails, HERMES records it: its day and hour, its duration, what started
  it, the seed, the cases and the releases of the replay, its scores with their 95 % interval, or why it failed, and no text
  of a work item. HERMES keeps the last training that ended on each day, for the 730 most recent days that have one,
  and the last failed one until another ends; the copies hold these records (R42), and "Forget what was
  learned" deletes them (R8). For the training of the texts (R60), the record also
  holds, by criterion, the good suggestions of the past cases with it and by the words alone, and what R69 says.
- **R63.** When a page shows proposals that come from the texts (R29), it says under them which method found them and what it
  is worth, with a link to "Training": "Found by the words of the titles and of the descriptions.", then one line for each criterion, how
  often it was right. The name of a criterion where the training of the texts serves (R60) goes on with ", read too with what HERMES
  learned from the texts of this project".

#### Corrected dates (first wave, learning on or off)

- **R64.** When the record is on and a page shows the P50 or the P85 date of a release (`forecast.md` R12), HERMES
  shows beside them the **corrected** dates, with learning on or off: the days that releases usually took from such a
  point (§ The past of the releases), multiplied by the miss that half of the past cases did not exceed, for the
  corrected P50, and by the miss that 85 % of them did not exceed, for the corrected P85. The point is read on three
  numbers: the open work items of the release, its age, and the work items that it finished over the last 28 days. The
  current dates stay in their place, unchanged.
  - **On the page of a release** (`forecast.md` R17), a second row under the figures, under the words "With what past
    releases really took", gives "median date, corrected", "cautious date, corrected", each with its slip, and the
    chance of R65; the first line under the figures says what the correction rests on. **In the list "Releases"**
    (`forecast.md` R16), "corrected: <day>" stands under the cautious date, and the same sentence under the card of the
    figures, or in the panel of the figures, with those of its tracker, when the page shows several (`product.md` R43). **In the weekly report**, it stands under the
    cautious date of each ongoing release with its slip, and the chance of R65 under the risk (`weekly-report.md` R10).
  - **The past of the project counts from its first delivered release**, beside the other projects of the base and the
    public releases that HERMES ships (R10). There is no number of releases from which one replaces the other: a release
    more weighs 1 more. The page says it: "Corrected by what the past releases of this project really took: <n>
    releases.", or "Corrected by what the past releases really took: <n> of this project, and <m> of <p> other projects
    in <t> trackers.", or, in a product of several trackers, "Corrected by what the past releases really took: <n> of this
    project, and <m> of the other projects of the product (<name>: <m>)." with "…, and <o> of <p> other projects in <t>
    trackers." after them when some count; followed, while the public releases count, by "Public projects count beside them, as much as <k>
    releases in all." The other projects are those within reach (R67). When the base holds no delivered
    release, they are alone: "Corrected by public projects: HERMES knows no delivered release of this project yet."
  - **A project without a delivered release** has the least sure dates: on 52 public projects, its cautious date held 74
    times out of 100 [65; 82], and as many with three other projects in the base [65; 84]. The page says so there, after
    the sentence above: "For a project without a delivered release, the cautious date held 74 times out of 100, not
    85.". For a product (`product.md` R35), it adds that this was not measured for a product.
  - The release that is corrected never counts for itself.
  - HERMES gives no corrected P95: too few releases ever go past it. A corrected date beyond the horizon
    (`forecast.md` R6) is said "more than 10 years away". Without a current date there is no corrected one. With the
    record off, or for a project that the profile excludes (R8), the current dates stand alone.
  - The exports, the shared pages, the picture of the burn-up and the message of the CI robot keep the current dates, and
    say nothing of the corrected ones.
  - No page waits for the replay: until the first one of a run has ended, the page gives the current dates and says
    "HERMES is reading the past releases again: the corrected dates come with the next display of this page."
- **R65.** When a release has corrected dates read in the base (R64) and a due date, HERMES gives the **corrected
  chance** that it is done by that date: the share of the past misses, weighed, that, multiplied by the days that
  releases usually took from such a point (R64), end on or before it, as a whole percentage, rounded down. Beside it
  stands what such chances were worth, by thirds (under 33 %, 33 to 66 %, 67 % or more): of the past releases that the
  project learns from, its own and those within its reach (R67), to which their own past gave a chance of the same third
  to end **in as many days**, how many did: "of <n> past releases given under 33 %, <k> ended in time",
  "none" for 0, or "too few past releases to say what it is worth" under 5 of them. A due date that has passed gives 0 %, and nothing beside it. A project
  without a delivered release has no corrected chance, whatever the other projects of its base. The risk of
  `forecast.md` R13 reads the corrected median date, which is after the due date exactly when this chance is under 50 %.

#### Where a figure comes from (every wave)

- **R66.** When a page shows a figure of this spec, a suggested value, or one of the current figures of `forecast.md` R11, R12
  and R34, the folded panel "Where this comes from" stands under the figures of the page of a release, and under the
  table of the list "Releases", without script and without a request (`application-theme.md` R11). It gives each figure
  of the page, and no other, with the four lines below. What a person asks of the page has no entry of its own: the
  shares and the chance of R48 and the scenario of R49 read dates and chances that the panel explains. The four lines, in
  this order:
  - **Method**: how it was computed, in one sentence, with the day of the model or the number of trials and the seed.
    For the corrected dates of one release, where it stands (R64): "It has 12 open work items, started 3 months ago, and
    finished 5 in the last 4 weeks: such a release usually takes 48 days.", in days under 2 weeks, in weeks under 2
    months, in months of 30 days beyond; "is at its start" on its first day or before, "has no known start" when nobody
    knows. The line ends with what a scenario says (R49): "A "What if" follows what past releases of that size took: it
    is not a promise of what the team would do." For the suggested values (R29), how a value gets its share, the day of the
    training, and that the work items named beside each suggestion are the three that weighed the most.
  - **Data**: what it rests on, in numbers (weeks and weeks with work done, releases, work items), and how many come
    from other projects, in how many trackers. For the suggested values, the categorised work items of each criterion and the share
    it asks for. **Moved to #222**: for another proposal that comes from the texts, the 5 most similar work items with what each
    one bears, those that contradict the proposal included and marked.
  - **How often it was right here**: "<x> of the last <y>", the usual relative error for a date (R45), or "not
    measured yet". A current figure is measured in the same way, by the replay. The current chance (`forecast.md` R34)
    is read on the trials of the current dates: it is judged by how often they held. Without a record, "Not measured:
    HERMES does not record the work items of this project."
  - **What it does not know**: the first of these that applies: the past of the project, when it has no delivered
    release: "The past of this project: the correction comes from other projects." (R64); fewer than 10 past releases; a history that HERMES has still to read in the
    tracker; otherwise "It knows the past of this project, not a change in the team or in the way of working." For the
    corrected dates and chance of a product release, it adds that they were measured on releases of projects, never on
    those of a product (`product.md` R35). **Moved to #222**: texts not read, or a work item without description or comment.

  A work item of another project is counted and never named; the other trackers of the product are named with what their past
  counts for (`product.md` R42). The panel ends with the link "Training" (R61) for a
  project that HERMES records. The exports and the shared pages hold no panel. In a product of several trackers, the
  list "Releases" has a panel by tracker, which bears its name. When none of the releases listed has a date, it says
  "No date is given for these releases yet: there is nothing to explain."

#### What the models learn from (every wave)

- **R67.** When `GET /learning/training` is requested, its section "What the models learn from" lists the projects of
  the base, followed ones and learning sources, by tracker, each with a box and the number of its delivered releases,
  which is what it can teach to the dates, and, for a tracker of two boxes or more, a box that selects or unselects all
  of its projects. An unselected project **teaches nothing to the others**: it stays in the base, is still recorded,
  and goes on learning from its own past. A choice, the **reach**, says where a project looks for the past of others
  for the dates: "this project only", "the projects of the product" (`product.md` R38), offered once it has several
  trackers, "the projects of the same tracker", offered once the base holds two, "every selected project". The texts and the labels get a reach of their own with the first use that reads it (#222).
  By default every project is selected, the dates reach every selected project, and the texts and the labels stay in
  this project. The administrator (the right "settings and roles") saves the selection with "Save"; other readers see
  it without boxes.
  - **It serves at once**, without a restart, whether it is saved there or in the form of "Settings" (`settings.md`
    R4): the corrected dates, their chance and what each was worth (R64 to R66) are read again on the releases already
    replayed. After a save, the page gives the corrected dates of the open releases as they are and as they were before
    it.
  - **The project of the profile** has no box when the profile follows no other: it always learns from its own past,
    and nobody else would learn from it. In a product of several trackers, each followed project has one.
  - **A tracker without the part `releases`** (`product.md` R37) has no box and no number, "its releases are not among its uses:
    it teaches nothing to the dates", also once it is taken out of the profile. In place of what its dates rest on, the page says "The box
    "Releases" of this tracker is not ticked: its past releases correct no date, neither its own nor those of the others.", none of its
    releases is listed, and the work items to be added have "none, as the box "Releases" of this tracker is not ticked." When it
    is the only other one, the section is short: "No other project teaches it.", and how to add projects.
  - **With one project in the base**, or no other that can teach and nothing chosen before, the section is short: what
    the dates rest on, in one sentence, and how to add projects, without a box.
  - **A project that enters the base later**, from a tracker already there or from a new one, is selected and marked
    "new" until the administrator saves the selection. Before the first save, nothing is new.
  - **With learning off**, the page "Training" shows this section all the same, since the corrected dates read it
    (R64).
- **R68.** When the administrator asks "Measure what each project brings", HERMES replays in the background, for each
  project that the profile follows, each use that is in place, with and without each other selected project within
  reach, 10 at most, those with the most resolved cases first. For each project and use the page gives the two scores,
  their gap with its interval (95 % for all the projects of a measure together), and a word: "helps" when the whole
  interval is in favour of the project, "harms" when it is against it, "no measurable effect" otherwise, "too few cases" under 50 cases, or 15 releases for the dates
  (§ What a project brings). It unticks nothing by itself (R4): when a project harms, one sentence above the boxes says
  it, with its figure and what to do. For a tracker that learns alone (`product.md` R39), the sentence of R39 takes its place,
  and what is measured is what the reach would give it. The result is kept, with its day, until the next one; when the selection has
  changed since, or another project can teach since, the page says so. The page has the button only when the measure
  can say something: a project within reach that has a delivered release, and 15 delivered releases of the project that
  learns; under these, it says how many are known and how many are needed.
- **R69.** When a training of the texts (R60) ends, its record (R62) also holds what it read: how many work items, of which how many
  with a description, with comments and with a theme, and how many links between them. "Training" says it, and that the project
  learns alone: no project reads the texts of another one (R10), so the key `textsReach` and a mark in "Over time" for a changed
  selection are withdrawn on 2026-12-30 (#222).

#### Proposed ends (first and second waves)

The end of a release and of a work item is first a date: R64 for a release, R20 for the day a work item enters a
near-final state and the day it is closed, each next to the due date. The requirement below adds the action.

- **R53.** (withdrawn on 2026-12-30: the work item that looks finished, ML15. After a last comment that announced it, 21 % were closed
  within 14 days, where 80 % was asked; after the last child or the last blocker, too few projects could tell, and nothing came near:
  § Decisions and pitfalls.)
- **R54.** When every work item of an open milestone is closed, and none entered it for 7 days or its due date has
  passed, HERMES says it on the page "Releases", in one line above the list: "Every work item of this release is closed,
  and the release is still open.", or "Every work item of <n> releases is closed, and these releases are still open.". A
  button follows for each, "Close <title>", 5 at most, in the order of the list; closing one leaves its place to the next.
  It opens the form of the release above the list (`backlog.md` R17), with "close" chosen and "HERMES filled this form
  in: nothing is written until you save.". In a product of several trackers, the buttons go tracker by tracker, each ends
  with the name of its own, and the page that it opens shows this one alone.
  - This is a fact, read in the cache: it needs neither the gate (R11), nor a training, nor learning on (R1).
  - The day a work item entered its release is that of the cache (`storage.md` R19); a day that is not known does not hold
    the line back. One closed without being done
    (`product.md` R12) does not count: a release that holds nothing else is empty, and has no line. Nor has a release whose
    last work items are open in a near-final state.
  - Whoever may not send the form has no line, nor has a tracker that HERMES does not write to.

#### Load by person (fourth wave)

- **R33.** (ML12) The page "Load" answers one question: can what is assigned fit in the next weeks, and if not, what can be
  taken out? When the load by person is on (R34) and the reader has the right "load by person" (`roles-permissions.md` R1),
  `GET /load` answers the page "Load · HERMES". Each person that an open work item is assigned to has one line, in the
  alphabetical order of their names, never by load:
  - the number of these work items, and how many of them have no figure;
  - the work that remains on them (§ The load by person), in working days: its middle (P50), and the range from P10 to P90;
  - the working days that the person has in the next 4 weeks (`loadWeeks`, 1 to 12), today included: without the week-ends and the
    holidays of the profile (`forecast.md` R15), times their share of full time (`loadShares`, 1 by default, from 0.1 to 1);
  - "above capacity", with an icon, in an outlined chip, when the middle goes past these days.

  The work without assignee has its own line, the last one, without days nor chip. Under the table, for each person above
  capacity, "What could wait" gives the fewest of their work items without which the middle of the rest fits in their days:
  those that no release holds first, then the others from the end of "To do" (`work-queues.md` R1), each with its release and a
  link to its form, or to the tracker when HERMES only reads it or the reader may not open the form, the 10 first and the number of the
  others. HERMES changes nothing there, and suggests nobody.
  - Above the table, one line for each tracker says what its figures are drawn from: marked "learned", "From 60 past stays in
    state::doing." and how often the cautious day of such a stay held here (R12, R13); the rest is in "Where this comes from" (R66).
  - **When a tracker has no learned time to leave a state** (R20: its gate refused it, or it waits for its first training), its
    stays are drawn by the plain count of `forecast.md` R23, which asks for 20 past ones in a state: "Counted from 261
    past stays in state::doing, 199 in state::review.", without the mark "learned". "Where this comes from" says why the learned time is not there.
  - **When a tracker has neither**, for want of past stays or of a state of development in the profile, its line says why, and its
    work items have no figure. When no tracker has any, the page keeps the open work items and the days, without the work
    that remains nor "above capacity".
  - In a product, a person has one line over every tracker (`product.md` R41). Of a tracker whose parts leave `load` out, the page counts what was
    taken in "To do" (`work-queues.md` R43), and nothing else.
- **R34.** The load by person is off by default, even when learning is on (`learning.load`): `GET /load` then says what the page
  would show, that it is off, and where to turn it on, in the settings. The navigation has the page only while learning and the load are both
  on (`application-theme.md` R33). It appears on no other page, in no export and on no shared page: with the load on, every other
  page and every export is what it is without it, but for that entry of the navigation, its tile on "Today", the line of "Features"
  and the settings themselves. HERMES ranks no one and gives no speed, throughput or delay by person, and the identity of an assignee, an author or a participant is
  never a factor of a learned figure or of a proposal: only the number of open work items of the assignee is. What is assigned
  to a person changes the sum of their line, never what a work item counts for.

#### Settings and the learning page

- **R35.** When `GET /learning` is requested, HERMES answers the page "Learning · HERMES": the state of the record
  (on or off, since when) and of the base (projects and sources, work items of which closed, events, comments, oldest
  day, size, and the work items whose first reading still waits, R57, without those that HERMES never reads, which it names, `storage.md` R38, and how far the
  reading that runs is, `storage.md` R26), its automatic copies with their day and size
  (R42), the method each project uses (R32), and, with learning on, for each use its state ("shown", "not shown" with the sentence of R11, "unreliable",
  "waiting for history"), with a link to "Training" (R61), which gives its measures, its reliability (R13),
  its relative error (R45), the answers it got (R47) and its trainings. The administrator has "Train now", "Save the
  base to a file", "Restore" and "Forget what was learned", the last two after a confirmation that names what is
  replaced or deleted. With learning off the page says so and how to turn it on.
- **R36.** When the profile has a `learning` object, HERMES reads its keys (§ Settings), each with its default and
  its bounds; a value out of bounds is refused when the profile is checked (`settings.md` R3), with the key named.
- **R37.** When a use is added to HERMES, it enters through the base (R5) and obeys R1 to R4 and R11 to R19, by an
  addition to this spec: no learned figure exists outside them.

### Business rules and data

#### Words

- **Example**: what was known of a work item on a day, with what happened next. A closed work item gives an example
  for each stay in a workflow state, whenever it was closed (R57); an open one gives a censored example (R17).
- **Comparable work items**: the 30 examples (at least 5) that resemble a work item most. The resemblance, from 0 to
  1, weighs the same type, the same theme, the same priority, the same project, the same rank of workflow state,
  close weights, and the resemblance of the texts (R32). The weights of these factors are fixed, in § Design. For a
  duration (R20), only the project and the rank of the workflow state count.
- **Miss**: what a release really took, over what such a release usually takes: the days from a day to its end, over
  those that § The past of the releases counts from that day. 2 means twice as long.
- **Corrected**: said of a date or a chance that HERMES reads on what past releases really took, and not on the pace of
  the team.
- **Reach**: the projects whose past a project may read (R67).
- **Pack**: a text model that HERMES would offer without containing it (R59, not built).
- **Subject label**: a label that says what a work item is about, most often the part of the software it touches: a
  theme of the profile or one of its sub-themes (`dependencies.themes`), or a label that `learning.subjectLabels`
  names. A label that the profile reads as a workflow state, a priority or a blocked state is never one, even when it
  is named: it says where the work item stands, not what it is about.
- **Resolved case**: an example whose outcome is known: a stay that ended, a release that was delivered, a
  categorised work item, a recorded link, a declared blocker, a proposal that a person applied or refused (R47).
- **Mention**: a text of a work item that names another work item or a request (R40).
- **Drift**: of a forecast, the way its end moves week after week (R50). The slip of `forecast.md` R12 is another figure: the days from the due date to the forecast.
- **Working days**: those of `forecast.md` R9 and R15, with the holidays of the profile.

#### The packs

HERMES offers no pack. One was planned (#222), and **is not built: it waits for the owner** (R58, R59, 2026-12-30).

| Pack | Model | Licence | Download | For |
|---|---|---|---|---|
| Adjusted on your history | `minishlab/blink-multilingual-64M`, 256 dimensions, one byte each | MIT by its card, see below | 66 MB | the search of R30, any language |

- **Why not now**: for 100 new work items, a person would see 0.3 more known duplicate and 0.9 more known link in the five lines of the search. For the suggested values, the training from nothing (R60) already
  gives most of what the pack would. It asks for a file to download, a tokenizer, and a gate that does not exist for the search; and its training pairs hold data whose terms say "non-commercial". The cost, the licences and
  the way to publish it are in [decision 0017](../decisions/0017-resemblance-of-texts.md).
- **What would reopen it**: the owner's answer on that licence, and a measure of what it brings from one tracker to another, which nobody has made. Both are needed.
- **The best design known** keeps no vector of a text: the search ranks again the 100 closest by their words, by the mean of the words, the characters and the vectors, and reads those 100 texts each time. On 27 public projects,
  known duplicates in the five lines go from 58.0 to 63.0 %, and known links from 42.9 to 45.7 %: 85 and 90 % of the gain with the vectors of every text. The vectors have to be adjusted on the history: as published, over every
  text, they add 2.1 and 0.3 points. Two texts compare only by the same vectors, so a product of several trackers would need one adjusting for all. No project of this measure has more than 4,900 work items.

The two transformers of decision 0017, for English and for French or mixed texts, are withdrawn on 2026-12-30 (§ Decisions and pitfalls).

#### The states of a model

What the page "Training" says of the training of the texts, for each criterion of the project; the first that applies.

| State | When |
|---|---|
| "needs categorisation criteria, and the settings of this project name none." | the profile has none |
| "nothing learned yet. HERMES reads the texts by itself after a refresh, in the background, once it can judge 50 past work items of a criterion. The words serve meanwhile." | no training has ended |
| "better here": "of 100 work items without a value, HERMES suggests <x> good ones with it, <y> by the words alone. With it, right <r> times out of <s>, on <n> past work items." | the training serves for this criterion |
| no mark: "the words alone serve: with it, HERMES was not right 80 times out of 100 on your last work items, however sure it was." | no level of R47 is right often enough |
| no mark: "the words alone serve. Of 100 work items without a value, HERMES would suggest <x> good ones with it, <y> without: that is not clearly more (<n> past work items)." | less than 5 % more good suggestions than the words |

"Not shown" would be wrong where the words alone serve, as the values are shown: such a criterion has no verdict, and the panel of its tracker does not count it.
The page writes <x> and <y> without decimals from 10 on, with one under it. A training that failed says why under it, as for any use; the vectors before it stay in use.

#### The training page

Under "Learning", with the right "delivery".

The page holds this: what learns, in one sentence ("Learning is off: only the
dates of the releases learn, from the time that past releases really took."); the switch of R1; with learning on, **"What
was measured here"**; then "What the models learn from" (R67), with what was decided for each tracker of a product
(`product.md` R39), the corrected dates of the open releases, 5 at most for each
project, none for one that is closed in its tracker with work items left open, "What each project brings" (R68), and their figures in a folded panel. "What was measured here" has one line for
each use, from its last training (R62), and, when several trackers learn, a folded panel for each tracker, whose line says how many
measures it holds and how many have each verdict, open when a training failed: the verdict in words ("better here", "not shown", or "shown" while the
measure is that of public projects), the releases and the cases, how much closer the learned figure was than the current
one, with its interval, and for how many releases its range held; for the time that remains (R20), the past work items, and how often
its second day held; for the suggested values (R29), one line for each criterion: how often they were right on the past work
items and how often the most frequent value was, what became of those the pages made, or why there are none; for **what the texts of the project taught** (R60), one line for each criterion (§ The states of a
model), then what the last training read (R69) and where it is kept, and, from two trainings on, the folded panel "Training after training": the criterion, the day, which goes under the criterion where the table lacks room, and the good
suggestions for 100 with it ("Learned") and by the words alone. Before a first measure, it says what it waits for: the first training, workflow states, the history of the
tracker, or, on a tracker without history, a first work item seen to leave a state. Under it, the day, what started the training and the
seed; and why the last one failed, when it did. The answer to the button waits 3 seconds for the measure, which has most often ended by
then; the page says of a longer one that it is running, with a link that shows it again. In a demo, with the record
off, with a base that is not open or for a project that the profile excludes, it says why nothing is learned, as
"Learning" does.

#### The past of the releases

What R27, R64 and R65 read in the base. Implemented for R64 and R65 (#220), in `PastReleases.kt` and
`CorrectedDates.kt` of `core/learning/`.

- **A delivered release** is a milestone, or a release that only work items name, with 8 work items or more of which
  90 % or more are done (`forecast.md` R1), whose end is 14 days or more after its start. A work item closed without being
  done (`product.md` R12), and one that the last refresh of its project no longer listed, are in no release. Its **start**
  is the start date of its milestone, else the first day one of its work items entered it, or the day 5 % of its done
  items were done when that comes first. Its **end** is the day 95 % of its done items were done: a few late items do not
  hold a release open for months. A release whose title changed is one release, under the title it has now.
- **The replay** computes the current forecast (`forecast.md` R12) of a delivered release every 14 days, from the
  10th day after its start to its end, on the days when 3 items or more were open, from what was known on that day
  (R15), with 1,200 trials, the windows of its profile, and each open work item counting as one: the days of the
  workflow states on a past day are not known. Each of these days is a **case**: the days to the P50 and to the P85, those
  to the end that the throughput alone projects, where the release stood on that day, and the days it really took; its
  **miss** is those last ones over the days that a release usually takes from there.
- **Where a release stands** on a day (R64) is three numbers, read on the work items it held that day (R15): those that
  are open; its **age**, the days since the start date of its milestone, else since the first of these work items
  entered it, 0 when it starts later or when nobody knows; and those **finished** over the last 28 days, done after the
  same day 4 weeks before. An open release is read the same way. Before the history of its tracker is read, a work item
  says only when it was created: without a start date, the age is then not known.
- **The days that a release usually takes** from there (R64) are
  `e^3.002 × open^0.322 × (1 + age)^0.201 × (1 + finished)^-0.468`, with `open` held from 3 to 81, `1 + age` from 1 to
  1,495 and `1 + finished` from 1 to 40, which are what the public releases showed; over 81 open work items, they grow
  in proportion. 8 open work items, one finished, on the first day: 28 days. 12 open, 3 months old, 5 finished: 48 days.
  At the same age and with as much finished, a longer list never gives an earlier corrected date.
- **The public releases** that HERMES ships are the misses of the delivered releases of 43 public projects, as 20
  numbers, the misses that 5, 10, … 100 % of them did not exceed: 0.126, 0.202, 0.261, 0.341, 0.433, 0.542, 0.637, 0.76,
  0.906, 1.04, 1.24, 1.44, 1.66, 1.91, 2.31, 2.83, 3.61, 4.73, 7.92 and 309. They share the weight of R10 equally.
  Alone, they multiply these days by 1.04 for the median date and by 3.61 for the cautious one.
- **When it runs**: in the background, at the start, after each refresh, after a reading of the history of the tracker or
  of the learning sources, and after a restore or "Forget what was learned" (R8, R44). A project is replayed again only
  when what the replay reads of it has changed: its work items, their events, the start dates of its milestones, the
  near-final states and the two windows of its profile. What it gives is kept in memory, not in the base. A replay that
  fails is said on the error output, and leaves what the last one gave (R41).
- **The product releases** (`product.md` R35) are replayed after the projects, and again once a person makes, changes, sets
  aside or takes back one. They correct the dates of a product release alone.
- **The weights**: a release weighs 1, shared between its cases, so that a long release counts no more than a short
  one. Those of the other projects of the base weigh as much, and 5 in all at most: those of the other trackers of the
  product first, then those of the others in what is left of these 5 (`product.md` R37); the public
  releases complete them up to 5 (R10). Only the
  releases that ended before the day of a figure count for it.
- **What a figure was worth** (R45, R65, R66) is read on one forecast a release, that of the middle of its life (the
  middle one of its cases), corrected by what was known on that day. It held when the release took no more days.
- **The days** are calendar days, 1 at least, counted from the start point of `forecast.md` R11. A corrected date that
  falls on a day off moves to the next working day.

#### What a project brings

What R68 measures for the dates. Implemented (#220), in `Selection.kt` of `core/learning/`.

- **The cases** are those of the past releases of the project that learns (§ The past of the releases), kept only from
  the day when the other project had a delivered release: before it, the two corrections are the same, and nothing is
  measured. A release that keeps no case does not count among the 15.
- **The score** of a case is the quantile loss of the corrected P50 and that of the corrected P85, added, on the
  logarithm of the time that remained: 0 for a perfect date, and lower is better. It is the loss that chose the factors
  of the corrected dates (§ Decisions and pitfalls). A release has one vote: the mean of its cases.
- **With and without**: the corrected dates as the selection gives them, then as they would be with the box of this
  project unticked. The public releases then take the place it leaves, up to 5 (R10).
- **The interval** of the gap draws the releases again 2,000 times, from the seed 1234 (R16), and keeps the means from
  the 2.5th to the 97.5th percentile, by nearest rank, when one project is compared. With several, the 5 % left out are
  shared between them, 10 projects leaving 0.25 % on each side. A gap under 0 is in favour of the project.
- **In words**, the gap is a share of the score without the project: "dates 8 % closer" or "dates 8 % further".
- **The return of a tracker to its own past** (`product.md` R39) reads the same score, with all that the reach gives and with
  the past of the tracker alone, on one case a release, the middle one, when another project had delivered a release
  before that day. The interval is shared in the same way between the trackers that have 15 such releases.

#### What will still be added

What R27 gives. Implemented (#220), in `ScopeGrowth.kt` of `core/learning/`. Measured on 2026-12-30 on the history of public
projects: 43 gave the constants, and 26 others, set aside, the figures below.

- **What is learned**: on each case of a delivered release (§ The past of the releases), the work items that were not in it
  on that day, entered it later and were in it at its end. A release usually gains `1.322 + 0.411 × ln(open)`, on
  `ln(1 + n)`, where `open` counts its work items left to do that day, held between 3 and 81. Each case gives its gap to
  that.
- **The range**: the weighed 10th, 50th and 90th percentiles of these gaps, added to what the open release usually gains,
  as whole numbers, 0 at least. A release of the project weighs 1, shared between its cases; public releases, as 20 gaps
  that HERMES ships, weigh 5 in all, however many the project has. The other projects of the base are not read. Only the
  releases that ended before the day count, and the release itself never does.
- **The current method**, which it must beat: what past releases gained as a share of the work items they held that day,
  weighed in the same way, with 20 public shares, times those that the release holds.
- **On the 26 projects set aside**, the range held 83 % of the cases (95 % interval: 82 to 86) and the loss of § Measures was
  20.6 % lower than that of the current method (14.0 to 24.0). By delivered releases of the project: none, no better and no
  worse; 1 to 4, 14 % lower; 5 to 19, 22 %; 20 or more, 25 %. Without any, the range is wide: with 10 work items left to
  do, 1 to 45, 9 in the middle.
- **On the project** (R11), the replay reads its last whole releases, 300 cases at most. A release has one vote, the mean of
  its cases, in the loss as in the share of the cases that its range held. "Such ranges held for <k> of the last <n>
  releases" is read on one case a release, the middle one. The interval of the gap is that of § What a project brings.
- **What the page says**, under the answer: "<p10> to <p90> more work items will probably be added before its end, <p50> in
  the middle.", marked "learned"; then what such ranges were worth and what they rest on. A range that says one number, or
  none at all, says it in its own words. "Where this comes from" adds a figure, "Work items still to be added", with its
  four lines (R66). The list "Releases", the product releases, the exports and
  the shared pages do not have it.

#### The time that remains

What R20 gives. Implemented (#220), in `RemainingTime.kt` of `core/learning/`. Measured on 2026-12-30 on the history of public
projects.

- **A stay** in a workflow state goes from the day a work item entered it to the day it left it, or was closed. The time until
  the closing goes from the creation, or from the day it was opened again, to the closing, whatever its reason, a refusal
  included: nobody knows the reason on the day. A stay that ended on its first day counts for nothing; one whose first day is not
  known is left out. A work item that is still there counts up to the day of the figure (R17). The state is compared without
  case, and by its name in the project.
- **The curve**: at each age from 1 day on, `ended` is how many stays ended at that age and `there` how many had lasted until
  then, among what was seen over the last 730 days: an older stay counts for the ages it had since. The chance to end at that
  age is `(ended + 10 × public) / (there + 10)`, where `public` is that of public projects at the same age.
- **The two days**: from the age of the work item on, the chances to stay one more day are multiplied. The first day is the one
  where 50 % or less are still there, the second the one where 15 % or less are. HERMES looks 180 days ahead: beyond, it says
  "less than one chance in two that it leaves this state within 180 days", or "less than 85 in 100 within 180 days" beside the
  first day. A day off moves to the next working day on the page; the measures and the predictions keep the day before that move.
- **The public chances to end in a day**, from the age of 1, 2, 3, 4, 8, 15, 31, 61, 91, 181, 366, 731 and 1,461 days: for a
  state, 0.288, 0.127, 0.0851, 0.059, 0.037, 0.0194, 0.00805, 0.00468, 0.00277, 0.00161, 0.000679, 0.000306 and 0.0000356 (30
  projects); until the closing, 0.116, 0.0571, 0.0439, 0.0286, 0.0153, 0.00852, 0.00495, 0.00325, 0.00221, 0.00125, 0.000776,
  0.000468 and 0.000295 (43 projects).
- **The current method**, which it must beat, is the best of three simple counts on the same cases: the median and the 85th
  percentile of the stays that ended; those of the time that the work items open 26 weeks before or more still took; and
  "always more than 180 days".
- **On public projects**, for a state (17 projects, each judged without its own stays): the loss of § Measures was 27 % lower
  than that of the best simple count (95 % interval: 18 to 35) and 65 % lower than that of the median of the state; the first
  day held 64 % of the time and the second 90 %. With fewer than 30 past stays, 28 % lower: no minimum is asked, but one. Until the
  closing, for a first day within 60 days (12 projects that gave no constant): the first day held 57 % of the time, the second
  83 %, and 74 to 77 % when the first day is 15 to 60 days away. Hence "about 8 in 10".
- **On the project** (R11), the replay reads a day a week over 104 weeks, up to 180 days ago, so that what became of each
  work item is known: each one that was open that day is a case, with what was known that day. 300 work items at most are
  judged, drawn with the seed: the latest ones would be the short stays. Every case has one vote, as a page shows the work items
  that are open, and the work items are drawn again for the interval. For the closing, only the cases that a page would show
  count. Its verdict asks for 50 cases of 10 work items; the days hold when the second one did for 70 % of the cases that
  had one, said from 10 work items on.
- **When it is trained**: after the additions, at each replay of the past (R18). The curves and the verdict stay in memory.
- **What the page says** beside the days: on the form, how often they held here or on the public projects, and the number of
  past stays they rest on, those that ended over the last 730 days. What the second day held here is said of the cases that
  had one, beside the number of all the cases; under the table of the stuck work items, the same for the state. The exports, the shared pages and the
  copies of "To do" do not have them.

#### The word on the closing

What R71 gives. Implemented (#461), in `RemainingTime.kt` of `core/learning/`. Measured on 2026-12-30 on 52 public projects of 2,000
closed work items or more, by a rule written before the first figure.

- **The chance** that a work item is closed within so many days is that of the curve of § The time that remains until the closing, from its
  age: what its tracker did over the last 730 days, with public stays that weigh 10 at each age.
- **The cases** that judge a word on a tracker: on a day every 28 days, over the four years before the last one whose outcome is
  known, each work item open that day of which the word would have been said, with what was known that day. It was right when the work item
  was still open 180 days later, or 90. The days are the same ones until the next, so a word is judged again every 28 days.
- **From the 500th closing of the tracker on**: a day before it is no case, as the measure began there. With fewer, the word is not said.
- **On the public projects**, judged again every 28 days as HERMES does it, a word was said of 74 % of the open work items; "not before
  six months" was right 88 % of the time (95 % interval: 83 to 92), "not before three months", where the first is not said, 88 %
  (84 to 91). Behind the gate, the work items without the word on six months were closed by then 2.7 times as often as those that had
  it, and 2.6 times for three months: that is what the word tells, as "not before six months" said of all of them would be right 88 % of the
  time there. The code of HERMES, run on the 55 that have 2,000 closings, from the middle of their life on, gives 71 %, 87 % and 87 %.
- **On younger histories**, between the 500th closing and the 2,000th of 70 public projects, the same code gives 81 % and 84 %; before
  the 500th, "not before six months" was right 70 % of the time only (10 projects). Hence the 500.
- **When it is trained**: with the closing, at each replay of the past (R18), under the name "ML18" in the base. What a page said is
  settled on its day (R19), and from 30 work items on their share is said in place of the replay, with "unreliable" under 70 % (R13): a word that is
  always right is not too cautious, so there is no upper bound. The chances of a column are no prediction, and are not recorded.

#### The suggested values

What R29 gives. Implemented (#222), in `Suggestions.kt` and `Classifier.kt` of `core/learning/`. Measured on 2026-12-30 on public
projects set aside (§ Decisions and pitfalls).

- **The text** of a work item is its title three times, without a start such as "[Bug]" or "feat:", then the lines of its
  description that at most 5 work items of the project bear: the others are those of a form. Its comments are not read.
- **How close** two texts are is the mean of two cosines, by words and by sequences of characters (R32), each term weighed by its
  rarity in the project: among 5,000 of its work items at most, the open ones, then the closed ones, the latest first. Beyond, an open
  work item older than these gets no suggestion.
  For a criterion where they serve, a third one counts as much, that of the vectors of R60 (§ What the texts of the project teach).
- **What is learned**: the latest 2,000 work items of the project, open or closed, that have a value, by the day they first got
  one. A value that fewer than 3 of them bear is left out; with fewer than two values left, or fewer than 10 work items that bear
  one of them, nothing is suggested. A theme counts
  without those above it, which come with it (`categorisation.md` R8).
- **The classifier**: for each value, a logistic regression, yes or no, on how close the text is to each of those learned. Its
  weights start from zero and take 150 rounds of accelerated gradient, with a penalty of half their square over 10, in one order of
  the sums and without any draw (R16). The value of the highest share is the one suggested. The three work items named are those
  that bear it and weighed the most: their weight times how close they are.
- **From how many on**: 100 categorised work items, and 200 for the criterion whose prefix is that of the themes
  (`dependencies.themes`).
- **The level** (R47), the share that a suggestion must reach: 80 % until 50 past cases, then the lowest of 60, 65… 95 % at which
  20 of the last 300 or more were suggested, and 80 % of these right. When no level is, the criterion suggests nothing.
- **On the project** (R11), a past case is a work item that stayed without a value until a later day than its creation, or that a
  refresh saw without one, and then got one from a person. The last 300 are judged, each with what was categorised before its
  day and with the level of that moment; HERMES learns again every 25 cases, or every twentieth of what was learned when that is
  more. The verdict compares how often the suggestions were wrong with how often the most frequent value was, on the same work items.
  With fewer than 50 cases, the values are shown at the fixed level of 80 %, and the row says "Not measured here yet."; under the
  table and in "Training", the page says how many cases each criterion has, then, once for the whole page, what the type and the theme
  were worth on the public projects, and that little was measured there for another criterion.
- **What is never suggested**: a workflow state, which says where the work stands and not what it is about; a theme that has
  sub-themes, unless `categorisation.preciseThemes` is `false`; a value refused for that work item; a label that no work item of
  the tracker bears any more.
- **What became of a suggestion** (R47): "Not this" is recorded at once. The rest is read by the first training that finds a
  value on the work item: "applied" when it is the one suggested, whoever gave it and wherever, "refused" when it is another one.
  Until then it is without answer. The answers count in the level, by their day. A work item that got a suggestion is never a
  past case, so "Right <x> times out of <y>" speaks of what people did without help; "Training" and the panel say apart
  "Suggested on the pages so far: <n>, of which <a> applied, <r> refused and <w> without answer.".
- **When it is trained**: after each replay of the past, when a text, a label, an answer or a setting that it reads has changed
  (R18). With more than 1,000 work items, once a day at most, or once there are a tenth more: until then, a new work item has no
  suggestion. What the words teach is in memory only, so each start of HERMES learns it again, once; what the texts teach is kept, whether it serves or not (R60). While the history of the tracker is half read, the day of most labels is not known: the last training serves on.
- **Who sees them**: with learning on, who may write the work items, for a tracker that HERMES writes to. Everything else of the
  pages is what it was. In a product, each tracker learns from its own work items and gets its own labels (`product.md` R40).
- **In the rows of "Categorise"**: under "missing", the chip "learned", the label in its chip, its share, "as" and the three work
  items, how often the suggestions of this criterion were right, and two buttons. "Apply" sends the label, with the values
  chosen in the other lists of the row; a criterion filled meanwhile is left as it is. "Not this" writes nothing in the tracker and
  comes back to the same page. Over the table, when there are some: "HERMES suggests <n> values for what the open work items
  lack." and the link "Go through them, value by value".
- **The page "Suggested values"** is for who has many to answer: one folded panel for each value of each tracker, "Type: bug", with "<n> work
  items, from <p> to <q>", the surest value first (the mean of its shares) and open. In it, the 50 surest work items, each with
  its box, empty, its title and why. Over them, "Tick these <n> work items" shows the page again with this panel open and all its boxes ticked. Then, in a
  bar that stays in sight, "Apply the ticked ones" and "Not this, for the ticked ones"; without a ticked box, both change nothing and say so. "The 50 surest of <n>: the others come once you have answered." when there are more. Nothing needs a mouse nor a
  script.
- **An answer** changes each work item as a bulk edit does (`backlog.md` R12): the guards, the dry run, one failure that stops no other,
  the same sentence at the end. An exclusive criterion keeps one value, and a theme comes with those above it
  (`categorisation.md` R8).
- **Under them**, on both pages and for each tracker, the line of R63 with the link "Training", and the folded panel of R66.

#### What the texts of the project teach

What R60 gives. Implemented for the start from nothing (#222), in `AdjustedVectors.kt` and `TrainedTexts.kt` of `core/learning/`.

- **A word** is a run of letters and digits as R32 reads it, or a sequence of 3 to 5 of its characters. It starts from 256 numbers of 1/16, plus or minus,
  which a 64-bit hash of its letters gives: the same on every machine, whatever words came before. A text is the sum of its words, brought to the length 1.
- **What comes closer**, 15 times over, in batches of 128 pairs drawn in one order (R16): two linked work items; a title and its description, of 3 words or
  more; a work item and its comments, their first 5,000 characters; and, for each work item with a theme, another one of that theme, which counts half. In a batch, each
  text must be closer to its own than to the 127 others, but for those it is linked to or shares a theme with. A word moves less each time that it moves.
- **What is kept**: the words that moved, a byte for each number. One that no text taught is read from its own signs.
- **How it is judged** (R11): the days of the last 300 past cases (§ The suggested values) are cut in 4 parts, and each case is given to the vectors made of what was known
  before the first day of its part. No text, comment, link or theme of that day or later taught them. The training serves for a criterion when it passes the rule of the words, right
  80 % of the time and more often than the most frequent value, and gives 5 % more good suggestions than the words on the same cases. Else the words serve alone.
- **Between two trainings**, the vectors stay and the rest is learned again when the words are: the work items that have a value since, and the answers, which move the level.
  The past is not judged again by the vectors that serve, as they have read it.
- **When it is made**: after a refresh, once the words have been learned again and serve, when a criterion has 50 past cases and nothing was made of the texts yet; then
  when something has changed and the project has a tenth more work items, or a week has passed. A training that failed is tried again the next day at the earliest. No setting and no button: whoever
  opens the pages has the words meanwhile, and nothing to wait for.
- **What it may take**: one thread of its own, never two trainings at once, of the lowest priority where Java applies it (Windows, not Linux). On a project of 3,000 work items, "Categorise" and "Training"
  came in 47 and 43 ms while it ran, as the median of 32 requests each, and in 0.8 s at worst. It asks at each batch whether HERMES is closing, and then stops; the next start
  makes it again. The base is asked for the comments of 500 work items at a time, so that a page or a refresh waits for one reading at most.
- **What bounds it**: the 5,000 latest work items by day of creation, however long the history. Beyond them, the project never has a tenth more, so its texts are read again
  once a week. The words have bounds of their own (§ The suggested values).

#### The load by person

What R33 gives. Implemented (#223), in `Load.kt` of `core/learning/`.

- **What a work item counts for**: one ordinary stay in a state where somebody works on it, drawn from the curve of that state in
  its project (§ The time that remains) at the age of 0, or, without a learned curve, from that of `forecast.md` R23, whatever its age. Its own state counts when it is in "to integrate",
  "control and monitoring" or "development" (`work-queues.md` R2), or in its acceptance. One that is not started counts for a
  stay in the first state of development of the profile that past work items left. One that is almost finished, integrated
  or whose acceptance is validated counts for nothing: nothing remains to do on it. A blocked work item counts as the others.
- **The sum**: 2,000 trials with the seed 1234 (R16), each drawing one stay for each work item, that the window cuts: no work item takes
  more than every day of the next weeks. The calendar days are turned into working days by the share of working days in the
  window. The work items are counted one after the other, and what waits inside a state counts too: the page says so, as the real
  work is less.
- **Several assignees**: a work item counts whole for each, as nobody knows how they share it. The account of a robot is nobody
  (`product.md` R32): a work item that only a robot has is without assignee.
- **A work item without a figure** (its state is not known, or no past stay ended there, fewer than 20 where they are counted) is counted in the number of open work items
  and said on the line; the days are those of the others.
- **What the page says of it**: that it is one ordinary stay each, how often the cautious day of these stays held (R13), and, in "Where
  this comes from" (R66), the method, the past stays it rests on, and what it does not know: what was already done on a work item,
  and an absence. These are not days given for a work item: nothing is recorded of them (R19).
- **On public projects**, on the 15 of § The time that remains that have a state where somebody works, people were drawn with 2, 3 and
  5 of the work items open on a day. Adding the days that each stays open (its time until the closing), 89, 93 and 99 in 100 of them
  were above 20 working days; the days until each one in progress leaves its state, and a new stay for the others, 69, 72 and 80
  in 100; one ordinary stay each, 46, 53 and 65 in 100. This says how much each reading tells apart, not which one is right: no public
  project gives the days that somebody worked.
- **Counted stays give what learned ones do**: on the 13 of these projects that have 20 past stays, people with 2, 3 and 5 work items
  were above 20 working days 45, 46 and 55 times in 100 by the count, and 45, 46 and 58 by the learned curve. The stays that go on make
  it so: without them, the count gives 16, 23 and 31, as the longest are missing.

#### Similar work, and the same title

What R30 and R31 give. Implemented (#222), in `SimilarWork.kt` of `core/product/`. It compares texts and learns nothing: it is there with learning on
or off, with or without a record, and in a demo.

- **The text** of a work item is its title, without a start such as "[Bug]" or "feat:", then the lines of its description that at most
  5 work items of its tracker bear: the others are those of a form. What HERMES wrote itself is left out (R32). The comments are not read.
- **How close** two texts are is the mean of two cosines, by words and by sequences of characters (R32), each term weighed by its
  rarity among the work items of the product. In each tracker, the 100 closest by their words are compared by their characters too, and the closest
  of these are shown, each of which shares a word that tells something.
- **A word that tells something** is no word of the grammar of English or French ("the", "with", "de", "pour": a list in `Resemblance.kt`), and
  at most 3 work items in 10 of the product bear it, or 5 of them. A line that shares only other words is not shown, and the words
  of a line are never such ones; they count in the closeness. When no line is left, the page says "No work item is close to it."
- **What is searched**: the work items of the trackers of R30, but the one asked about; open and closed, or one of the two when the filter "State" says so, which
  is applied before the closest are chosen.
- **The lists**: one for each tracker that is searched, with its name, so that a large one never hides another. In a product of one tracker, the only list has no name.
  - From a work item: the requests of a tracker that is read whole first, 10 of them, then 5 of its own tracker, then 5 of each other one.
  - From one of these requests: 10 of each tracker where the work is done first, then 5 of the requests.
  - From a title: 10 of the requests, then 5 of each other tracker.
  - A tracker that has nothing close says so in one line; when none has, the page says it once.
- **The page "Look for similar work"** has a field for a title, the filter "State" and, in a product of several trackers, the filter "Tracker", all of
  them by default (`product.md` R43). The name of a work item typed in the field, `desk#12`, asks for this one; what names none is a title. It is asked
  - with a title that a person types before they create a work item. HERMES creates none, so "Work items" leads there: "Before you create a
    work item, look for similar work";
  - with a work item, from its form (`backlog.md` R8), or from its row in the list of a tracker that is left out of "Work items", which has no form (`product.md` R48);
  - with a request that has a subject and no work item, from its row on the links page (R31): when HERMES does not read it whole, only the tracker of that page is searched, as the links
    name its work items alone.
- **A line** gives the work item, linked to its tracker, with its title, "open" or "closed", its release, the day it was closed and the whole days
  from its creation to that day, these two when a line of the list is closed, and the 3 words of
  both texts that weigh most. It gives no closeness: a figure would read as a chance, and no level of it was right often enough.
- **How long past ones took**: under a list with 3 closed work items or more, one sentence, "4 of these 5 closed ones were closed 3 to 9 weeks after
  their creation: a fact about them, no forecast." It gives the shortest time that holds four in five of them, in days up to 14, in weeks up to 26, else in months of 30 days; its bounds are
  whole, the first rounded down and the last up, and the ones that they hold are counted again. Those that a person says moved (`product.md` R71) are not counted.
- **What is learned, what is counted, and what neither says**: nothing is learned. The closeness, and the days of the closed ones, are counted. Neither says that
  two work items are linked, nor how long the one that is asked about will take.
- **What is linked already** is said in place of "Link", "linked already", to whoever reads the page: a link or a mention that the last refresh read, in either of the two, a pair of the page
  "Links", or an answer of a person. A work item of another tracker that a person said to be something else has no "Link".
- **What a person does with a line**, when they may write:
  - on the page of a request (R31), "Link" beside a work item of the tracker of the links adds it to those of the request, and "linked already" speaks of these alone;
  - beside a work item of the same tracker, "Link" writes the native "relates to" between the two, as `product.md` R24 writes one between two
    trackers: read again first, held back by the dry run, not sent twice. It is there when HERMES writes to the tracker and the
    tracker lets it write such a link, which GitHub does not (`providers.md` R9). Beside a request of a tracker that is read whole (`product.md` R77), a list
    stands before "Link": "related", chosen, or which of the two blocks the other, since a request has no form to say it;
  - beside a work item of another tracker of `product.md` R21, "Link" confirms that the two are related, as "Confirm" does on the page of `product.md` R72, with its guards, its dry run and its
    place: under the list, "“Link” writes a line in the description of the work item of app.", "“Link” writes the link in app, desk." or "HERMES alone keeps what “Link” says.". It comes back to the search, with its filters,
    and the notice says where the answer is taken back. "Say what the two are" leads to that page, for the same work, moved, or which
    one blocks the other;
  - beside a title, nothing: there is nothing to link yet.
- **Under the lists**, once, what they are worth, when both the open and the closed ones are asked for:
  - for a work item, with a list of requests that are read whole: "Of 100 work items linked to one of another tracker, 54 had it in the ten lines of that tracker on public
    projects, 33 with a search of the words of the title.";
  - for any other work item, and for a request, when its own tracker is searched: "Of 100 known duplicates, 59 were in the first five lines of their tracker on public projects, 46
    with a search of the words of the title.";
  - for a title, or a request known by its subject, which bring no description: "Of 100 known duplicates, 50 were in the first
    five lines of their tracker on public projects when a title was all there was, 59 with a description too.".

  In a product of several trackers it is followed by "A help to search: nothing says that they are linked.", whatever the state asked.
- **The same title**: an open work item has the same title as another of its tracker when, among those created before it,
  - the closest to it has the same different words in its title, 3 or more, whatever their order and without the start of either title;
  - their closeness is 0.50 or more;
  - at most one other of the 10 closest is within 85 % of that closeness: what comes back every week has more;
  - and that closest one is open, or was closed less than 90 days before the later one was created, or since.

  Only the closest is looked at: when it fails, nothing is said, even if another one has the title.
- **Where it is said**: on the form of the later one, with what such a line is worth, "On public projects, two work items like
  these were the same work 23 times out of 30, 9 out of 15 in French."; and under its title in "Categorise", with the same sentence
  once under the table. Beside it stand "Link", as above, and "Not the same". HERMES keeps either answer with those of `product.md` R23, in the same table: the
  line goes. On the form, "You said that it is not the same work as #<n>." then stands in its place, with "Take back". A link that the dry run
  holds back or that fails keeps the line. The pages of the
  product leave these answers alone: they are about two trackers. A work item of a tracker that HERMES only reads has no form: its row in "Categorise" keeps
  this sentence and "Take back". Who may not write sees the line without the answers.
- **When it is read**: in the background, soon after the cache has changed, as the texts of `product.md` R21. What was read serves until then,
  so a page waits for 1,000 work items at most, and does not read more than that by itself; before the first time, it says that HERMES is comparing the work items.
  When no title and no description has changed, as after another state, label or release, no text is read again: only what the pages show and the same titles,
  which depend on the states, are made again.

#### What a refresh records

Implemented (#218). The rules are pure, in `Record.kt` of `core/learning/`; the base applies them in one transaction
by refresh.

- **A work item**, open or closed: its number, title, description, state, labels, assignees, weight, author, release
  (its milestone, none for an empty one), parent, the dates of its creation, closing and due date as the tracker writes
  them, and three readings of the profile on that day: its **workflow state** and whether it is **blocked**, both as the
  cache follows them (`storage.md` R19), and the **blockers its description declares** (`dependencies.md` R2), each as
  `#<number>` for a work item and `request <number>` for a request that is not lifted; in a product of several trackers,
  as `<path>#<number>` for a work item of another project, such as `group/lib#7` (`product.md` R18). A profile without
  dependency settings gives no state, no blocked state and no blocker.
- **The parent** is the one of the hierarchy that the refresh read (`backlog.md` R19). When the tracker has no
  hierarchy, or refuses it, each work item keeps the parent the base knew.
- **The events** are what differs between the base's own copy of a work item and the work item as read, in this
  order: release left, release entered, state left, state entered, blocked or unblocked, label removed, label added,
  weight changed (with the new weight, or nothing), assignee removed, assignee added, blocker lifted, blocker
  declared, closed or reopened. Labels, assignees and blockers are compared as sets, and listed in alphabetical
  order. A title, a description, a due date or a parent that changes is no event: the work item keeps the new value.
- **The day** of an event is the day of the refresh on the machine. A closing bears the day of the tracker's closing
  date instead, marked as the tracker's, unless the tracker gives none, an unreadable one or a later day.
- **At first sight**, a work item enters with what is known of it and no event, but a closed one, which gets its
  closing (R57): what happened before is the history of the tracker's to say (R6, R57).
- **A work item that the refresh no longer lists** stays in the base, with its events (R8). So does one that moved to
  another tracker of the product (`product.md` R11): the base keeps its last copy and adds no closing of the move, and
  a closing that an earlier refresh recorded stays.
- **The day the record began** is kept in the base, and never moves.
- **An excluded project** (`learning.excluded`, a path as the profile writes it, on the tracker of the profile)
  leaves the base at each refresh, with its events, its comments, its mentions and its forecasts; when it is the
  project of the profile, the refresh records nothing of it (R8) and asks no comment for the base.
- **The comments** (R39) are recorded once the work items are, from the read that the refresh makes of the recent
  comments of the project (`providers.md` R32), the one that gives the backlog its last comments (`backlog.md` R19): one
  request serves both, and a tracker without hierarchy, which has no backlog reading, is asked for the base alone. For
  each work item the base holds, the comments people wrote among its 20 last notes are kept with their text and the
  instant the tracker gives, never their author. When the work item has fewer than 20 notes, these are all its comments
  and replace those the base held; otherwise they replace the comments from the earliest instant of these 20 notes on,
  and the older ones stay. So an edited comment gets its new text and a deleted one leaves while they are among the 20
  last notes; an older comment stays as it was read. A work item that the read does not answer, a task, keeps its
  comments. When the tracker refuses the read, the comments stay as they are and the learning page says what the tracker
  said; the refresh and the rest of the record go on.
- **With `comments` set to false** (R39), the comments of the project and of its learning sources leave the base at the
  next refresh, with what they mention, and the file is compacted as for an excluded project (R8); no older comment is
  read. The tracker is still asked for the recent comments when the backlog shows them: the base keeps none of them.
- **The mentions** (R40) are read in each description and each comment the base keeps. A text names a work item of the
  project by its number after `#`, or by its web address: the path of the project, then the address the tracker gives
  its work items (`/-/issues/<number>` or `/-/work_items/<number>`). It names a request by its link
  (`dependencies.md` R45), when the profile has `dependencies`, and never inside the address of a work item. A number
  after the path of another project, a number followed by a letter, a digit, `_` or `;` (`#12ab`, `&#12;`), and the work
  item itself are no mention. What a text names twice is kept once, where it is named first, and the mentions of a text
  are kept in its order.
- **The sentence** of a mention goes from the end of the sentence before (a full stop, an exclamation mark or a question
  mark followed by a space, or a line break) to the end of its own, on one line, its spaces reduced to one; beyond 200
  characters it is cut around the mention.
- **The day** of a mention: for a comment, the day of the comment. For a description, the day the work item was created
  when the work item enters the base, and the day of the refresh that first shows it for a mention that arrives in a
  description afterwards; a mention that stays keeps its day, and one that leaves the text leaves the base. The
  descriptions are read when a work item enters and when its description changes; the comments, when they change.
- **When the rule reads otherwise** than at the last refresh (another request pattern, another project followed, the
  first refresh of a base recorded before the mentions existed), every description and every comment of the project is
  read again: a mention already kept keeps its day, a new one bears the day the work item was created or the day of its
  comment.
- **The forecast of each open release** (R19) is recorded once the work items are: the P50, P85 and P95 ends that
  the pages give on that day (`forecast.md` R12), computed by the same function from the cache that the refresh
  just replaced, each empty when the release has none; its corrected P50 and P85 (R64), empty when there are none or
  when they are beyond the horizon, by the past as it was before that refresh, which waits for the first replay of the run;
  its work items and the done ones among them (`forecast.md` R10); its due date on that day. A release whose milestone is
  closed has none; one that only work items name counts as open, as on the pages. A release has one forecast a day: a later
  refresh of the day replaces it. A refresh that could not be recorded records no forecast either: what failed is already
  said (R41).
- **The forecasts of the day are recorded again** once the reading that follows a refresh has ended and the past was
  replayed with it, and once the whole history was read (`storage.md` R30), then for every tracker of the product: what the
  base holds of a day is what the pages give at the end of it. A project that no refresh read that day has no forecast of it.

#### What the history of the tracker gives

Implemented (#218). The rules are pure: `trackerHistory` in `Record.kt` and `afterHistory` in `Texts.kt`, both of
`core/learning/`.

- **The first reading**: every work item of the base waits for one reading of its history. The reading of the whole
  history of the project (`storage.md` R25, R30) gives those of the project; from its end on, and for the learning
  sources, after each refresh and in the background, HERMES reads from the tracker the milestone events and the label
  events of the work items that wait (`providers.md` R8: two requests a work item, one work item at a time), 500 work
  items at most: the closed ones first, the last closed first, a closed one without closing date after them, then the
  open ones, by number. No page waits for it; a refresh that ends while a reading runs starts no second one; stopping
  HERMES ends it, and what was read stays.
- **The events**: a release entered or left for each milestone event; for each label event, the label added or
  removed, then the workflow state entered or left when the label is a workflow state of the profile, and blocked or
  unblocked when it is its blocked label, both read without case. Each bears the day the tracker gives and is
  marked as the tracker's; they are kept oldest first, the releases of a day before its labels.
- **What is left out**: an event without a day to read, one whose label or milestone the tracker no longer names,
  and one that came after the last refresh that listed the work item: the next refresh shows that one, so no change
  is recorded twice.
- **A history asked before a refresh**: when a refresh lists the work item between the moment the tracker is asked
  for its history and the moment the base records it, the history may lack what that refresh saw: nothing is
  recorded, the events stay, and the work item waits for the next reading.
- **What they replace**: the milestone events, when one is kept, replace every release event that the base held for
  the work item; the label events, every label event, every workflow-state event and, for a profile with a blocked
  label, every blocked or unblocked event. A history that gives nothing replaces nothing: the events of the
  refreshes stay. The other events (weight, assignees, blockers, closing, reopening) are never replaced.
- **The older comments** (R39) are read with the history of each work item that waits, by the read that gives a work
  item with its comments (`providers.md` R28), when the profile keeps the comments and the tracker has comments and that
  read: one request more a work item. What it gives replaces every comment the base held up to the latest one it gives,
  with their mentions; the comments a refresh read after that one stay. A read that gives no comment changes nothing.
  The tracker is asked before anything is recorded: when it refuses, neither the history nor the comments are recorded,
  and the work item waits for both. A work item with more children than that read accepts gives no older comment, and
  its history is recorded without them. The reading of `storage.md` R25 reads them too, and goes on when the tracker
  refuses them: the work item then waits for both.
- **Once**: a work item whose history was read waits no more; what happens to it afterwards is what the refreshes show,
  dated their day. The reading of `storage.md` R25 gives the base the events of each work item that it asks for in the
  same way: the real days replace the days of the refreshes recorded since.
- **A work item that the tracker no longer has** waits no more and keeps its events.
- **A refusal**, whatever else the tracker or the network answers, stops the reading until the next refresh, and
  the error output says "learning base: the reading of the history stopped at work item #<number>: <message>".
- **A tracker without history** is not asked, and its work items wait; **an excluded project** is not read.
- **The cache stays as it is**: the entry days and the state durations of the pages come from the reading of
  `storage.md` R25; the first reading feeds the base only.

#### The learning sources

Implemented (#218). The record reads them after the first reading of the project, in the same background work.

- **Which projects**: the paths of `learning.sources`, on the tracker of the profile, in its order. The project of the
  profile, a path listed twice and an excluded project (`learning.excluded`) are no sources. When the project of the
  profile is itself excluded, nothing is read.
- **The connector** of a source is the one of the delivery tracker, with its address and its token, for the path of the
  source. Every write it could make is refused before anything is sent, whatever the dry run says: the base only reads,
  and a mistake of the code cannot write either.
- **When**: after each refresh, in the background, once the first reading of the project has ended (§ What the history
  of the tracker gives); no page waits, and a refresh that ends while a reading runs starts no second one. The work
  items of a source are read once a day, the day of the machine: a source already read that day is not asked for them
  again. Nothing is read after a refresh that the base could not record: what failed is already said.
- **What is read** of a source, by reads only: its work items, open and closed, as a refresh reads those of the project;
  their parents when the tracker has a hierarchy; the comments people wrote among their last notes when the profile
  keeps the comments (R39). They are recorded as § What a refresh records says, with the readings of the profile (its
  workflow states, its blocked label, the blockers of the descriptions): a source is read with the conventions of the
  project. The cache holds nothing of a source, no forecast is recorded for it (R19 reads the releases of the project),
  and its reading does not move "the last refresh recorded" of the learning page.
- **Its history** (R57): the work items of a source wait for the first reading as those of the project do, with their
  older comments. They are read after those of the project, the sources in the order of the profile, within the same 500
  work items after each refresh.
- **The mentions** (R40): a text of the project or of a source names a work item of another of them by the path of that
  project before `#`, or by its web address; the list of the sources is part of what the rule reads with, so that the
  texts are read again when it changes.
- **A source that cannot be read** (an unknown path, a right the token lacks, a tracker that does not answer, more work
  items than the connector reads): it is skipped, the error output says "learning base: the source <path> could not be
  read: <what the tracker said>", the learning page says it for the run, and the other sources are read. It is asked
  again at the next refresh: "once a day" counts the readings that succeeded. When the tracker gives the work items and
  refuses the hierarchy or the comments, the work items are recorded, the parents and the comments stay as they were,
  and the error output says which was refused. A history that the tracker refuses stops for that source until the next
  refresh, and the page says so too.
- **A source taken out of the list** leaves the base at the next refresh, with its events, its comments and what its
  texts mention, and the file is compacted (R8). The base keeps which profile listed which source, by the project of the
  profile: a project stays when another profile of the installation still lists it, or when a profile follows it as its
  own project.

#### The automatic copies

What R42 does today, at the end of each refresh, once the work items and the forecasts are recorded, in the
background: no page waits for it, and one copy is written at a time.

- **A copy of the day is written** when the day has none, the profile would keep it, and the base changed since its
  last copy. The base counts its own writes, and notes the count of the copy it last kept: a base that never held
  anything is not copied, nor one that no refresh changed. A refresh that could not be recorded writes no copy and
  deletes none: what failed is already said (R41).
- **The copy** is the base as it stood between two writes, in its own format and with its version, compressed:
  `backups/learning-<day>.db.gz`. Before it gets that name, HERMES opens it as a learning base, compares its work
  items, its events, its recorded forecasts, the day its record began and the day of its last refresh with those of
  the base, then reads the compressed file back and compares it with what it compressed. A copy that fails any of
  these leaves no file and deletes no other copy; "learning base: the copy of <day> failed: <message>" goes to the
  error output and is kept for the learning page, and the next refresh tries again.
- **The copies kept** are those of the `backupDays` most recent days that have a copy and the first copy of each of
  the `backupWeeks` most recent weeks that have one, a week starting on Monday: 11 files at most by default. Days
  and weeks without a copy do not count, so a month without a refresh deletes nothing. The others are deleted after
  each copy, and after a refresh that had no copy to write; only the files named as copies are touched. With
  `backupDays` at 0, the first copy of a week is the only one written: a copy that would be deleted at once is not
  written. With both at 0, none is written and those that exist are deleted at the next refresh.
- **A damaged base** (R43) is one that SQLite does not open, a file that is no learning base, or a base that fails
  the check SQLite runs at each start (`quick_check`). It is renamed `learning-damaged-<day>.db` in the data
  directory (`-2`, `-3` for another one of the day), unchanged, with the journal or the write-ahead log SQLite left
  beside it when there is one; an empty `learning.db` records in its place. Two lines say so on the error output:
  "learning base <file>: <message>", then "The base was set aside as <name>, and an empty one records again; the
  copies of backups/ are kept until it is dealt with." While a file so named is in the data directory, copies are
  written and none is deleted: they are what the base can be restored from. The administrator deals with it by
  deleting the file set aside, or, with R44, by restoring a copy.
- **A copy made before a project was excluded still holds it**, until it is deleted in its turn. "Forget what was
  learned" deletes every copy at once (R8, § The learning page).
- **A day can hold several copies**: the one R42 writes, `learning-<day>.db.gz`, and one more for each base that a
  restore replaced on that day (R44), `learning-<day>-2.db.gz`, then `-3`, up to 999. Neither takes the place of
  the other. The copies kept are counted in days, so those of a day stay or go together, and the learning page
  names each one by its day and its number, "2026-03-18-2".
- **A copy is on the disk before it bears its name**: HERMES asks the system to write it out, then renames it, so
  that a power cut leaves a whole copy or none. The same holds of a base that a restore puts in place.
- **The copies are encrypted when the installation is** (`encryption.md` R12): `learning-<day>.rows.gz.enc`, the
  rows of the base compressed then encrypted with the key of the installation, in place of `learning-<day>.db.gz`.
  On an installation in clear they are not, as the base is not: the directory is readable by its user only
  (`storage.md` R14).

#### The learning page

What R35 and R8 do today. The page reads the base and the data directory at each request, and keeps no figure of
its own. It is the third page of the heading "Set up" (`application-theme.md` R4), read with the right
"delivery"; what changes the base asks for "settings and roles" (`roles-permissions.md` R10).

- **The record**: "The record is on since <day>; the last refresh recorded is of <day>.", or, while no refresh was
  recorded, that the next one starts the base. With the record off: that nothing is recorded, the key to set and
  that HERMES must be restarted, then the size of the base recorded before, when there is one. With the record on
  and no base open (a newer base, R41): "The base is not open during this run, and nothing is recorded." In each
  case, the lines HERMES wrote about the base when it started follow, as they were written. A demo says "The demo
  records nothing: its project is synthetic.", and the page shows nothing else.
- **The base**, when the record holds one: the projects, the work items and the closed ones among them, the events, the
  comments, the mentions, the forecasts of releases, the work items whose history waits (R57), the oldest day and the
  size of the file, as figures (`application-theme.md` R11) on two rows, what the base holds, then what it waits for and
  its file; then a row per project: its path, the host of its tracker, its work items, the closed ones and those whose
  history waits. Under the count of the comments, a note says why none arrives, when it is so (R39): "not read:
  learning.comments is false in the settings", "the tracker has no comments", or "the last refresh could not read them:
  <what the tracker said>", the last two as the last refresh of this run found them. A profile with learning sources
  adds the table "The learning sources of the profile" (R7): each source with the day it was last read, "not read yet:
  it is read after the next refresh", or "could not be read: <what the tracker said>", followed by "(last read on
  <day>)" when it was read before; the sources read are among the projects of the first table. The page counts: no
  title, description, label or comment of a work item is on it.
- **The automatic copies**: where they are written and what the profile keeps of them, or that it keeps none; why
  the last copy failed, when it did; each base set aside (R43), by its name, with what it holds back; then the
  copies, the last one first, each with its day and its size. A size is in units of a thousand, with one decimal
  from the kilobyte: "512 B", "2.1 kB", "16.0 MB". When the record holds a base, who may change the settings also
  finds on each line "Restore the copy of <day>" (R43), which leads to the confirmation of a restore.
- **"Save the base to a file"** (R44), for who may change the settings, when the record holds a base: a button
  that answers `hermes-learning-<day>.db.gz` as a download, written from the base as it stood between two writes,
  checked as an automatic copy is, and deleted from the data directory once sent. The page says that the file
  holds the titles, the descriptions and the comments of the work items and that, on an installation in clear, it
  is in clear.
  On an encrypted installation the form asks twice for a passphrase of the file, 12 characters or more, and the
  file is `hermes-learning-<day>.rows.gz.enc` (`encryption.md` R13).
- **"Restore"** (R44), under the same conditions: a file to choose and "Read this file". HERMES reads a file of
  1 GiB at most, refuses what is no base, and keeps nothing of a file it refuses. A file it can read, or an
  automatic copy chosen in the table, leads to the page "Restore · HERMES": what the saved base holds next to what
  the base holds now (work items, events, comments, forecasts of releases, first day, last day), what will become
  of the base replaced, a box "Replace the base with this one", "Restore" and "Give up". Nothing is replaced before the
  box is ticked and the form sent: the base to restore is written beside the base, in the form the installation
  keeps its base, and waits there. One restore waits at a time: choosing another file or copy gives the first up,
  and the learning page says "A restore waits for its confirmation." with a link to it. Confirmed, HERMES stops
  the first reading and the copy that run, keeps the base replaced as R44 says, puts the saved base in its place
  and says "The base was restored from <the automatic copy of <day> | the file <name>>: it holds <n> work items
  and <m> events.", followed by what became of the base replaced. A form that another site sends is refused (403),
  and a HERMES without record answers 404.
- **What is learned**: the corrected dates alone, or with learning on what will still be added to a release, the time that
  remains of a work item and the suggested values too, and the page says so, with the link "Training" (R61). Under it, the switch of R1: its state, its three lines and its button.
- **"Forget what was learned"** (R8) is a form of the page. It names what it deletes, counted (the work items, the
  events, the comments, the forecasts, the learned figures shown, when there are any, the automatic copies), behind a box to tick; who may not change the settings does
  not see it. Sent without the box, it deletes nothing. Confirmed, HERMES stops the first reading and the copy that run,
  empties the base, writes its file again so that no deleted text stays in it, deletes every automatic copy, those that
  a base set aside holds back (R43) and what a copy that did not end left beside them included, and says "What was
  learned is forgotten: the base is empty, and <n> automatic copies were deleted." The record stays on: the next refresh
  starts the base again, from that day, and the page says which key stops it. When the record holds no base (the record
  off, or a base that did not open), the file of the base is deleted with its copies instead. The cache, the profile,
  the roles and a base set aside are not touched. A form that another site sends is refused (403), and a demo has
  nothing to forget (404).
- **A project that leaves the base** (R8) leaves its file too: the file is written again at the end of the refresh
  that took it out.

#### Measures

The replay of R11 compares the learned method with the current one on one measure by use.

| Use | Current method | Measure, lower is better unless said |
|---|---|---|
| ML1, remaining time (R20) | the best of three simple counts (§ The time that remains) | quantile loss of the P50 and the P85, on the logarithm of the days that remained, 180 at most; one vote for each work item open on a day |
| Corrected dates (R64) | the forecast by throughput (`forecast.md` R12) | shown without a gate; the panel "Where this comes from" gives how often the P50 and the P85 held, before and after correction |
| ML5, additions (R27) | the share that past releases gained, as a range (§ What will still be added) | quantile loss of the P50 and the P90, on the logarithm of 1 and the additions, by release |
| ML8, categorisation (R29) | the most frequent value of the criterion | share of right suggestions on the same work items, higher is better; 0.8 at least, over 20 suggestions or more of the last 300 cases |
| ML9, similar work (R30, R31) | a search of the words of the title | share of the known duplicates that are among the first 5 lines, higher is better; measured on public projects, not on the installation, as nothing is claimed |
| What the texts teach (R60) | the values suggested by the words (R29) | right suggestions for 100 past cases, over the last 300 of each criterion, higher is better; right 80 times out of 100 at least |
| ML14, priority (R52) | the most frequent value of the criterion | that of ML8, of which it is one more criterion |

ML12 (load) has no measure of its own: it is shown when the use it rests on is (ML1). ML3, ML6, ML7, ML10 and ML16 are
withdrawn (R22 to R25, R28, R55, R56), and ML4 is a count (R26). ML18 (the word on the closing, R71) is compared with nothing: it is shown
where it was right 80 times in 100 on the past of the tracker.

ML17 (what moved, R50) is a fact and passes no gate. What its mark is worth was measured once, on 2026-12-30, on the public
projects that gave no constant to the corrected dates, by a rule written before the first run: 521 releases of 51 projects,
each on the middle one of its days that have a forecast 28 days before. The cautious date had moved back by 28 days or more
in these 28 days for 260 of them, one in two. **55 in 100** of those (95 % interval, the projects drawn again: 50 to 59)
then took longer than half of the releases of their project, against **38 in 100** of the others (34 to 43): a gap of 16
points (9 to 25). What it does not say:

- **It is no "late".** The question is the one of `insights.md` R8, one number of days for all the releases of a project. On
  the due dates that GitHub gives today, moved since for many, the gap is -7 points (-22 to 10), so the page never says
  that such a release ends late.
- **It adds little to the chance of R65**: 26 points (2 to 51) among the releases given under 33 %, 12 (-1 to 26) from 33 to
  66 %, -4 (-19 to 11) from 67 %. So it ranks nothing on the home page.
- **It is not even everywhere**: 24 points (14 to 40) on the first 26 projects, 6 (-9 to 20) on the others.

#### Settings

The keys of the `learning` object of the profile. Read today: `record`, `enabled`, refused with `record` false
("learning.enabled: needs learning.record"), `excluded`, a list of texts of 1 character or
more, `sources`, such a list of 50 paths at most ("must hold from 0 to 50 items"), `comments`, `backupDays` and
`backupWeeks`, the last two refused out of their bounds with "expected a whole number from <min> to <max>",
`unselected`, refused beyond 200 items and for a text that is not a host, "/" and a path, `datesReach`, and the three of the load by
person: `load`, `loadWeeks`, a whole number, and `loadShares`, a list of 200 texts at most, each "<username>=<share>", refused otherwise with
"expected a username, = and a share of full time from 0.1 to 1". The page
"Training" writes these last two (R67), and the switch of R1 writes `enabled`; the one that says its default is left out,
as a WALL-E older than them does not know it. The cases replayed, the margin, the seed and the fewest cases of R11 are
fixed, without a key (§ Decisions and pitfalls). The others arrive with the wave that reads them, and are unknown keys until then: a key that changes
nothing is not accepted.

| Key | Meaning | Default | Bounds |
|---|---|---|---|
| `record` | the base is recorded (R38) | `true` | |
| `enabled` | learning is on (R1) | `false` | needs `record` |
| `excluded` | projects kept out of the base (R8) | none | |
| `sources` | learning sources (R7) | none | 50 at most |
| `comments` | the comments are read (R39) | `true` | |
| `backupDays` | days whose automatic copy is kept (R42) | 7 | 0 to 30 |
| `backupWeeks` | weeks whose first copy is kept (R42) | 4 | 0 to 52 |
| `unselected` | projects that teach nothing to the others (R67), each "<host of the tracker>/<path>", the host with its port when its address has one | none | 200 at most |
| `datesReach` | reach of the dates (R67) | `selected` | `project`, `product`, `tracker`, `selected` |
| `textModel` | use the packs in place (R59, not built, nor is this key) | `true` | |
| `subjectLabels` | labels that say a subject, besides the themes, each a label or a prefix that ends with a colon (§ Words) | none | 200 at most |
| `load` | the load by person is on (R34) | `false` | |
| `loadWeeks` | weeks of R33 | 4 | 1 to 12 |
| `loadShares` | share of full time of a person (R33), each "<username>=<share>", the username without case; the smallest one for a person of several accounts | 1 for everyone | 0.1 to 1, 200 at most |

### Errors and edge cases

- **Learning off, the record on**: the base grows and is copied; nothing learned shows. The learning
  page says what is recorded and how to turn learning on (R35).
- **A work item, a request or a tracker that the search does not know** (R30), a request that no synchronisation read, or one whose
  links the person may not read: the page says so.
- **A title of one word, or of words that no text has**: the lines that share a word that tells something, or "No work item is close to it."
- **An answer to a "Same title as" that is not said any more**: nothing is kept, and the page says so.
- **The record off**: the base stays as it is, the learning page says so, and learning cannot be turned on (R38).
- **An empty base, or too little history**: every use is "waiting for history"; the pages show the current figures.
- **A project read page after page** (`storage.md` R38), whose history is that of its open work items: ML1 gives the time until a work item is closed, and
  no time until it leaves its state; no value is suggested (R29), as HERMES only reads its work items. "Training" says it: "not measured, as HERMES does not ask this tracker
  for the past of its closed work items.", "none for this tracker, whose work items HERMES only reads.". No page says that its past is still to be read.
- **A project without workflow states in its profile**: ML1 gives the time from creation to closing only; "Training"
  says of the uses that need states "needs workflow states".
- **A state that no work item has left yet**, or none over the last 730 days, or a project without a closed one: no time that remains (R20), as the public
  stays alone were never judged.
- **A history that HERMES is still reading** (R57): the closed work items are read first, so that those still in their state
  would be missing and every stay would look short. Until it is read, the time to leave a state is not trained; "Training"
  says why, and what the last training of the run gave serves on. On a tracker without history, the stays are those whose
  first day a refresh saw.
- **A work item opened again** while it kept the label of its state: its day of entry comes before, so it has no time to
  leave the state; the time until it is closed counts from the day it was opened again.
- **A tracker without history**: the events are those of the refreshes, dated the day of each refresh; the learning
  page says "days read at refresh, not from the tracker".
- **A first reading that the tracker refuses, or a work item it no longer has**: § What the history of the tracker
  gives.
- **A tracker without comments, or `comments` off**: the texts are the titles and the descriptions; the signs and
  the mentions that come from comments are missing, and the learning page says so.
- **A training that fails or is stopped**: the previous models stay, with their day; the learning page gives the
  error; the next refresh starts another.
- **Learning turned off during a training**: it ends and is recorded, and no page shows its figure. **Learning turned on
  while the past is being replayed**: the training follows that replay.
- **A release that a training or a page still names when the base is forgotten** (R8): nothing of it is written in the
  emptied base.
- **A work item that changes project, or a project renamed**: its events follow the identity the tracker gives it;
  an item that can no longer be read keeps its events.
- **Reopened work items**: a reopening ends the "done"; the earlier closing stays an event, and the item counts as
  open again.
- **Duplicates in the base** (a learning source that is also a followed project): the project is read once.
- **A pack unreadable or not matching its source record** (not built): the resemblance by words is used, and the learning page
  says so (R32, R58).
- **A download refused by the network, cut short or altered** (not built): nothing is put in place, the learning page gives the
  reason and the address, and "Use a file" stays possible (R59).
- **A criterion with fewer than 50 past cases** (R11): the words alone suggest its values, and "Training" says what is needed.
- **No comment, no link or no theme**: the training of the texts reads the rest, and "Training" gives the counts (R69).
- **A label renamed, added or removed**: the next training reads the labels as they are; the replay reads those of the
  day of each case, from the events of the base (R6).
- **A training that ended while the page was read**: the page says the instant it was written; the next display shows
  the new one.
- **A base restored** (R44): it holds no vectors; the words serve until the next training (R60), after the next refresh or start.
- **A mention of a work item of a project that is not followed, or of an unknown number**: kept as text; it suggests
  nothing.
- **A suggested value whose ground changed** before the answer (filled in the tracker, refused by someone else, no longer the
  surest after a training): it is left as it is, the others are written, and when none is left the page says "These values are no
  longer suggested: nothing was changed." With no box ticked: "Nothing is ticked: nothing was changed."
- **A proposal whose ground changed** (the blocker was declared, the item got a release, the work item moved): it is
  withdrawn at the next refresh, without an answer recorded.
- **A base that this HERMES must not touch or cannot replace** (a base of a newer HERMES, a directory that cannot
  be written), or that fails during a refresh: HERMES says why on its error output ("learning base <file>:
  <message>", then "The history of the work items is not recorded during this run.", or "learning base:
  <message>" for one refresh), leaves the file as it is, refreshes the cache and answers every page (R41).
- **A demo**: its trackers are synthetic; no base is opened and nothing is recorded.
- **A base that cannot be read while HERMES runs** (its file replaced or damaged under it): the learning page says
  "The base could not be read: <message>" in place of its figures and offers nothing to forget; the next start sets
  the base aside (R43). **Forgetting that fails** (a file that cannot be written): "Nothing was forgotten:
  <message>", and nothing is deleted halfway: the base is emptied in one transaction, before any copy is deleted.
- **A damaged base** (a file that is no learning base, a base SQLite does not open or that fails its check): set aside,
  and an empty one records (R43, § The automatic copies). **A copy that cannot be written** (a full disk, a directory
  that cannot be created): "learning base: the copy of <day> failed: <message>" on the error output and on the
  learning page (R35); the record goes on, and the next refresh tries again.
- **No automatic copy asked** (`backupDays` and `backupWeeks` at 0): none is written, the existing ones are deleted
  at the next refresh, and the learning page says that the base has no copy.
- **A restored base that holds projects the installation does not follow**: they stay in the base as other projects
  (R10) until the administrator excludes them.
- **A file that is no base** (R44): bytes that are none of the forms HERMES saves, a compressed file that is no
  SQLite file, a SQLite file that holds other tables: "This file is not a learning base of HERMES." **Of a newer
  format**: "This base was saved by a newer HERMES." **Too large**: a file given of more than 1 GiB, or one that
  decompresses beyond 8 GiB, which a few kilobytes can do: "This file is too large to be restored here." **No
  file chosen**: "Choose a file to restore." **A copy that is no longer there**: "There is no automatic copy of
  <day>." In each case nothing waits, and nothing of the file is kept.
- **HERMES stops while a restore waits**: nothing was replaced, and the next start deletes what waited. **"Forget
  what was learned" while a restore waits** gives the restore up: the base that waited holds what is forgotten too.
- **The base replaced cannot be copied** (a full disk): "Nothing was restored: <message>", the base stays as it
  was, and the restore still waits. **The saved base cannot take its place**: the same sentence, and the record
  opens again the base that the file then is.
- **A restore while the history of the tracker is being read**: the reading stops, and the next refresh starts it
  again from what the restored base says is still to read.
- **Restoring the copy of a day does not delete it**: it stays among the copies, kept or deleted as the others.
- **A base set aside and a restore**: restoring a copy does not delete the file set aside, which keeps holding the
  copies back until the administrator deletes it (R43).
- **A person without the right "load by person"** asking `/load`: the refusal of `roles-permissions.md` R10.
- **A due date in the past, a release without open item**: no end date, no chance; the progress is 100 %.
- **A release without due date**: no chance; its end and the drift of its forecast are given.
- **A scenario that takes every work item out**: no date and no chance, "nothing remains to do." (R49).
- **No delivered release in the base**: the public releases correct the dates alone, and the page says so (R64). **None
  of the project, whatever the others**: no corrected chance, and the panel says that its past is not known (R65, R66).
- **The version that changes how the dates are counted**: the dates recorded before (R19) stay those of their day, and
  R50 compares them with none: the base keeps the day since when the dates of a project are counted as they are now. A
  base that no refresh of this version followed has no such day, and nothing is compared until then. The day starts again,
  once, with the first forecast recorded after the whole history of the project was read; a tracker without history keeps
  the first one.
- **No day to compare with** (R50): a base that holds one recorded day says that the comparison starts with the next day on
  which it reads the tracker; without any, a project left out of the base or one without an open release, nothing is said.
- **A day asked that HERMES did not record** (R50): the last recorded day before it, else the first one after it; the
  line names the day compared with, and that of each tracker which has another one.
- **A release closed, emptied or done since** (R50): the releases of the last recorded day alone have a line, and one whose
  work is all done has not lost its date.
- **A release whose corrected median date comes before the current one**: both stand; the corrected one no longer reads
  the pace of the team.
- **A current P50 beyond the horizon**: no corrected date, as there is no current one. **A corrected date beyond it**: "more
  than 10 years away"; its chance to hold a due date is 0 for the misses that lead there.
- **A release almost done**: 90 % of its items may be done while it is open, which makes it a delivered release for the
  others. It does not count for its own correction (R64).
- **A project of the base that no profile follows any more**: its releases still teach, without near-final state and with
  the default windows.
- **Every project unselected, or a reach of "this project only"**: each project learns from its own past, and a young
  one waits for its history, or is corrected by the public releases.
- **An unselected project that is no longer in the base**: the key is kept, and the page lists it as "not in the base",
  with its box, which takes it out of the key.
- **A project that entered the base while the page was open**: a save says nothing of a project that the page did not
  show; it stays as it was.
- **A selection saved while a replay runs**: the replay ends with the selection saved.
- **A project taken out of the base** (R8): the measures that name it are deleted with it, and it is new if it comes
  back.
- **A measure that fails**: the error output says why, the page says that it failed, and the last one stays.
- **The profile file changed by hand while HERMES runs**: its selection serves at the next start; a save of the page
  replaces it for the projects that the page shows.
- **A project both excluded and unselected**: excluded wins, it is not in the base (R8).
- **A new tracker whose workflow states have no counterpart in the profile**: its work items give their creation and
  their closing (R9); its releases count all the same.
- **The load on, learning off or nothing recorded, as in a demo**: the page "Load" says so in place of its table, and where to turn it
  on. A profile with `load` and without `enabled` is not refused: learning turned off in one click (R1) would give one.
- **A person above capacity whose work items without a figure are many**: the mark stays right, as those would only add to the sum.
- **No open work item**: "No open work item." in place of the table.
- **An absence**: HERMES knows of none. `loadShares` is the way to say it, and applies once HERMES restarts.
- **Every trial beyond the horizon** (520 weeks, as `forecast.md` R6): "beyond the horizon", with the number of
  trials that hit the bound.

### Non-functional requirements

- **Performance**, on the JVM with 4 cores and 8 GB of memory: a training on 100,000 closed work items in less than
  60 s; the learned figures of 10,000 open work items in less than 1 s once the model is trained; a scenario
  of R49 in less than 200 ms; the replay of 200 delivered releases
  (§ The past of the releases) in less than 60 s, in the background, after a refresh that changed their project; what the
  forecasts of 2,000 past releases were worth in less than 30 s and 50 MB of memory, with their 20 projects compared as
  the trackers of a product too (`product.md` R39)
  (`PastBudgetTest.kt::holdsThePastOfTwoThousandReleases`); the training of the additions of a project that delivered 2,000
  in less than 10 s (`PastBudgetTest.kt::trainsTheAdditionsOfTwoThousandReleases`); that of the time that remains of 100,000 work
  items that went through four states in less than 20 s, the word on the closing included (`PastBudgetTest.kt::trainsTheTimeThatRemains`); that of the suggested values of 10,000 work items, with 5 types and 30 themes, in less
  than 90 s and 10 MB held afterwards, 8 s for 1,000, 24 s for 2,000, 35 s for 10,000 and 47 s for 50,000 as measured
  (`PastBudgetTest.kt::trainsTheSuggestionsOfTenThousandWorkItems`); a search among 10,000 work items (R30) in less than 300 ms, 50 to
  130 ms as measured, on texts read in the background in less than 60 s and kept with their words in less than 100 MB, 19 to 28 s and 29 MB as measured with 2,000
  work items of one title, and in less than 5 s when no text has changed, 0.6 s as measured (`PastBudgetTest.kt::searchesAmongTenThousandWorkItems`); the
  training of the texts (R60) of 1,000 work items of 150 words with 4 comments each, its judgement included, in less than 90 s, 31 s as measured; public projects of
  2,000 to 2,700 work items took 8 to 27 s (`PastBudgetTest.kt::trainsTheSuggestionsOfTenThousandWorkItems`); a
  copy of a base of 100,000 work items in less than 60 s, in the background. No page waits for any of them (R18).
- **Requests**: the record adds no request to a refresh, the comments being read by the request the refresh already
  makes. The first reading of a work item of a learning source, or of one that still waits, costs three requests, two
  for its history and one for its older comments, for 500 work items at most after a refresh (R57). The reading of the
  whole history of the project (`storage.md` R25) has no such bound; on GitHub one query brings both, the history and
  the older comments, for 50 work items (`providers.md` R55).
- **Size**: the installer holds no text model; the base takes less than 1
  GB for 100,000 work items, comments included, and its automatic copies less than 3 GB together.
- **Privacy**: the base, its copies, the models, the adjusted vectors and the predictions stay in the data directory,
  readable by the application alone, as the cache is. Nothing of them is sent (R3). The comments are kept without their
  authors (R39). A file saved on request holds the texts of the work items: the confirmation says so. The load by
  person obeys R34.
- **Accessibility**: a range, a chance and "unreliable" are written in text, never said by colour
  alone; a chart has its description in text (`application-theme.md`).
- **Observability**: the learning page (R35) is the record of what was recorded and copied, the page "Training" (R61)
  of what was learned, when, from what, and how well. It answers in less than 1 s with 730 trainings recorded.

### Success criteria

The tests of the record of a refresh and of the history of the tracker exist (§ Traceability lists their files);
the others are planned.

- R1: with learning off, nothing is trained or shown, and once turned on then off, the pages of the releases and the profile
  are byte for byte what they were; one click from each of the two pages; refused to another role and to another site
  (`LearnedAdditionsTest.kt::turnsLearningOnInOneClick`).
- R2, R12, R27: the sentence, its worth and what it rests on, a due date at risk, the panel, and the releases that have none
  (`LearnedAdditionsTest.kt::saysWhatWillBeAdded`).
- R3: a training and a page make no request (`LearningSwitchTest.kt::makesNoRequest`).
- R4: a proposal writes nothing until applied, and is held by the dry run
  (`SuggestionsPageTest.kt::answersValueByValue`, `SuggestionsPageTest.kt::holdsWhatIsAppliedInADryRun`).
- R38: the base is recorded with learning off, nothing with the record off, and learning without the record is
  refused (`RecordTest.kt::recordsWithLearningOff`, `RecordTest.kt::recordsNothingWhenOff`,
  `ProfileTest.kt::checksTheLearningKeys`).
- R5: what is kept of a work item, its parent included (`RecordRulesTest.kt::keepsWhatTheProfileReadsOfAnItem`,
  `LearningBaseTest.kt::keepsTheParentARefreshDidNotRead`, `RecordTest.kt::recordsTheParentsOfTheHierarchy`).
- R6: the events a refresh shows, in their order, and the day of a closing; the events that the history of the
  tracker gives, and the reading on request feeding the base (`RecordRulesTest.kt::showsTheEventsOfARefresh`,
  `RecordRulesTest.kt::datesAClosingFromTheTracker`, `RecordRulesTest.kt::readsTheEventsOfTheTrackersHistory`,
  `CatchUpTest.kt::theHistoryReadOnRequestReachesTheBase`, `CatchUpTest.kt::aHistoryOlderThanTheRefreshWaits`).
- R5, R6: the events of a refresh, then those of the tracker's history replacing them
  (`LearningBaseTest.kt::recordsTheEventsOfARefresh`, `LearningBaseTest.kt::theTrackerHistoryReplacesRefreshDays`).
- R7: a source is read once a day and never written, with its history, its comments and its mentions; an unreadable one
  is skipped and named; one taken out of the list leaves; the base knows which profile listed which
  (`SourcesTest.kt::readsTheLearningSourcesWithoutWriting`, `SourcesTest.kt::aSourceThatCannotBeReadIsSkippedAndNamed`,
  `SourcesTest.kt::aSourceTakenOutOfTheListLeavesTheBase`, `LearningBaseTest.kt::keepsTheSourcesOfAProfile`,
  `LearningPageTest.kt::listsTheLearningSources`).
- R8: no age limit, an excluded project leaves, forgetting deletes the base and its copies, and neither leaves a
  text in the file (`LearningBaseTest.kt::takesAProjectOutOfTheBase`, `RecordTest.kt::anExcludedProjectLeavesTheBase`,
  `LearningBaseTest.kt::aProjectTakenOutLeavesNoTextInTheFile`, `LearningBaseTest.kt::forgetsEverything`,
  `LearningPageTest.kt::forgetsWhatWasLearned`, `SourcesTest.kt::aSourceTakenOutOfTheListLeavesTheBase`,
  `LearningBaseTest.kt::keepsTheSourcesOfAProfile`), nor does a reading of the history that runs meanwhile bring one
  back (`CatchUpTest.kt::bringsNothingBackOnceForgotten`). To come with the models: forgetting deletes them and the
  recorded predictions and answers too.
- R39: the comments people wrote among the last notes enter the base at a refresh without their author nor the notes of
  the tracker, an edited one gets its text and a deleted one leaves from the time these notes start at, the older ones
  come with the history, and a profile without comments keeps none, in the base nor in its file; the page says why none
  arrives (`TextRulesTest.kt::mergesTheCommentsRead`, `LearningBaseTest.kt::keepsTheCommentsPeopleWrote`,
  `RecordTest.kt::recordsTheCommentsAndTheMentions`, `CatchUpTest.kt::readsTheOlderCommentsWithTheHistory`,
  `LearningPageTest.kt::showsTheRecordAndTheBase`, `LearningPageTest.kt::saysWhyNoCommentIsRead`).
- R40: what a text names and what it does not, the sentence around a mention and its cut at 200 characters, the day of a
  mention of a description and of a comment, a mention that leaves its text, and every text read again when the rule
  reads otherwise (`TextRulesTest.kt::readsTheMentionsOfAText`, `TextRulesTest.kt::keepsTheSentenceAroundAMention`,
  `TextRulesTest.kt::theRulesSayWhatTheyReadWith`, `LearningBaseTest.kt::keepsTheMentionsOfTheTexts`,
  `RecordTest.kt::recordsTheCommentsAndTheMentions`, `CatchUpTest.kt::readsTheOlderCommentsWithTheHistory`).
- R57: the closed work items of a project enter the base, their history is read once, the closed ones first, and a
  training reads them whatever their age (`LearningBaseTest.kt::holdsTheClosedItemsOfAProject`,
  `LearningBaseTest.kt::theLastClosedWaitFirst`, `CatchUpTest.kt::readsClosedItemsFirstAndOnce`,
  `CatchUpTest.kt::stopsWhenTheTrackerRefuses`, `CatchUpTest.kt::leavesAFifthOfTheLimit`,
  `CatchUpTest.kt::readsTheOlderCommentsWithTheHistory`, `ExamplesTest.kt::trainsOnClosedItemsWhateverTheirAge`, the
  last one planned); what was read before the base had the work items, in the same run and after a start
  (`CatchUpTest.kt::recordsWhatCameBeforeItsWorkItem`, `PagedReadingTest.kt::takesThePastThatTheBaseMissed`,
  `CatchUpTest.kt::takesWhatTheBaseMissed`).
- R9, R10: states compared by rank, other projects weighing half (`ExamplesTest.kt::poolsProjectsBelowTheMinimum`, planned,
  #222). The weights of the releases are tested with R64.
- R41: the base is a file of its own, which the cache takes nothing from; a file it cannot read is refused
  unchanged, a base of an older version is upgraded with what it held, and a base that fails stops neither a start
  nor a refresh (`BackupTest.kt::theCacheTakesNothingFromTheBase`, `LearningBaseTest.kt::refusesAFileItCannotRead`,
  `LearningBaseTest.kt::upgradesABaseOfTheFirstVersion`, `LearningBaseTest.kt::upgradesABaseOfTheSecondVersion`,
  `RecordTest.kt::aBaseThatFailsStopsNothing`). Before its upgrade, one copy of a base of each older version, in clear and
  encrypted, with every row, and none for a snapshot (`UpgradeCopiesTest.kt::keepsACopyOfTheBaseBeforeItsUpgrade`); a
  folder that cannot be written, an upgrade that fails and one stopped halfway lose no row
  (`UpgradeCopiesTest.kt::losesNothingWhenAnUpgradeOfTheBaseStops`); the 3 newest, apart from those of the cache, deleted
  by "Forget what was learned" (`UpgradeCopiesTest.kt::keepsTheCopiesOfTheBaseApart`); a base that cannot be upgraded is
  left where it is, and the copy to go back to is named (`BackupTest.kt::leavesABaseThatItCannotUpgrade`).
- R42: one checked copy a day, the older ones pruned, a failure that stops nothing
  (`CopyRulesTest.kt::keepsTheLastDaysAndTheFirstCopyOfEachWeek`, `CopyRulesTest.kt::writesNoCopyThatItWouldNotKeep`,
  `LearningCopiesTest.kt::aCopyHoldsWhatTheBaseHolds`, `LearningCopiesTest.kt::knowsWhetherItChangedSinceItsLastCopy`,
  `LearningCopiesTest.kt::aCopyThatFailsIsDeletedAndLeavesTheOthers`,
  `LearningCopiesTest.kt::deletesTheCopiesThatAreNotKept`, `BackupTest.kt::copiesOnceADayAndPrunes`,
  `BackupTest.kt::aCopyThatFailsStopsNothing`).
- R43: a damaged base set aside, unchanged, the copies kept while it waits, a newer base left where it is
  (`BackupTest.kt::setsADamagedBaseAside`); each automatic copy has its "Restore the copy of <day>", which leads
  to the confirmation (`LearningPageTest.kt::restoresAnAutomaticCopy`).
- R44: the file on request restores the base it saved, and an automatic copy restores as a file does
  (`SavedBaseTest.kt::aFileOnRequestRestoresTheBase`, `SavedBaseTest.kt::anAutomaticCopyRestores`); what is no
  base, a newer format and what decompresses beyond its bound are refused, and nothing is written
  (`SavedBaseTest.kt::refusesWhatIsNoBase`, `SavedBaseTest.kt::refusesABaseOfANewerHermes`,
  `SavedBaseTest.kt::refusesWhatDecompressesBeyondItsBound`, `BackupTest.kt::refusesANewerFormat`,
  `LearningPageTest.kt::refusesAFileThatIsNoBase`); a restore replaces and never merges, and the base replaced is
  one more copy of its day, which replaces none (`BackupTest.kt::aRestoreReplacesAndNeverMerges`,
  `SavedBaseTest.kt::aDayKeepsSeveralCopies`); an empty base is not kept, nor any when the profile keeps no copy
  (`BackupTest.kt::keepsNoCopyOfAnEmptyBaseNorWithoutCopies`); the page saves a file, reads one, compares and
  replaces once confirmed (`LearningPageTest.kt::savesAndRestoresAFile`).
- Checked by hand on 2026-12-25, on a real instance in Chromium, in clear and encrypted: a file saved, a file that
  is no base refused, the comparison page, a restore confirmed with the keyboard alone, the restore of a copy, a
  restore given up; light and dark, at 1280 and 360 px without horizontal scrolling.
- R11: a figure worse than the current one is not shown, with its sentence; one proven here is, and one with fewer than 50
  cases says where it was measured (`ScopeGrowthTest.kt::goesThroughTheGate`,
  `LearnedAdditionsTest.kt::showsWhatWasProvenHere`).
- R13: "unreliable" outside 70 to 90 %, on one range a release and 30 releases at least
  (`ScopeGrowthTest.kt::judgesTheRangesOnceShown`, `LearnedAdditionsTest.kt::judgesTheRangesThatItShowed`).
- R14: the comparable items and the factors of a proposal that compares texts (`ResemblanceTest.kt::explainsAFigure`, planned,
  #222); the past work items behind a figure are tested with R20 and R29.
- R15: what happens after the day changes nothing, for the releases (`PastReleasesTest.kt::readsNothingFromTheFuture`), for the
  time that remains (`RemainingTimeTest.kt::countsWhatIsStillThere`) and for the suggested values
  (`SuggestionsTest.kt::judgesItselfOnThePast`).
- R16, R27: expected values written out in a common test, that every platform runs
  (`ScopeGrowthTest.kt::learnsWhatWillBeAdded`).
- R18: `PastBudgetTest.kt::trainsTheAdditionsOfTwoThousandReleases`.
- R18, R19, R62: a refresh trains again; what a page says is recorded once a day, settled once its release is over, and
  forgotten on request (`LearnedAdditionsTest.kt::recordsWhatItSaidAndWhatCame`).
- R19: the first thing said of a day stays, with its outcome; the forecasts of a release at each refresh
  (`LearningBaseTest.kt::keepsWhatThePagesSaid`, `RecordRulesTest.kt::keepsTheForecastOfEachOpenRelease`,
  `LearningBaseTest.kt::recordsTheForecastsOfARelease`, `RecordTest.kt::recordsTheForecastOfEachOpenRelease`).
- R47: a refused proposal is not made again, and refusals raise the share a use asks for
  (`AnswersTest.kt::aRefusalIsNotMadeAgain`, `AnswersTest.kt::refusalsRaiseTheShare`); an applied proposal is counted
  apart (`AnswersTest.kt::countsAppliedProposalsApart`).
- R20: the 200 cases of the measure on public projects, computed apart, give the same days
  (`RemainingParityTest.kt::givesWhatWasMeasured`); a known law gives its percentiles within a justified tolerance
  (`RemainingTimeTest.kt::convergesOnAKnownLaw`); a closing is said when it is near (`RemainingTimeTest.kt::saysAClosingThatIsNear`);
  the stuck work items and "To do" (`RemainingTimesTest.kt::saysWhatRemainsInTheLists`).
- R16, R20: a constant stay gives it exactly, written out for every platform (`RemainingTimeTest.kt::givesAConstantStay`).
- R17, R20: the stays read from the events, and what is still there counted up to today, which lengthens what remains
  (`RemainingTimeTest.kt::readsTheStays`, `RemainingTimeTest.kt::countsWhatIsStillThere`).
- R2, R12, R14, R20, R66: the form of a work item, its panel and the last stays that lasted longer
  (`RemainingTimesTest.kt::saysWhatRemainsOnTheForm`).
- R1, R20: nothing with learning off nor on a shared page (`RemainingTimesTest.kt::saysNothingWithLearningOff`).
- R20, R57: nothing for a state while the history is half read (`RemainingTimesTest.kt::waitsForTheWholeHistory`).
- R20, R64: the work items closed without being done are read for the stays alone (`LearningBaseTest.kt::givesWhatTheReplayReads`).
- R18, R20: its training (`PastBudgetTest.kt::trainsTheTimeThatRemains`).
- R18, R62: a training that fails does not stop the next one (`RemainingTimesTest.kt::aTrainingThatFailsStopsNoOther`).
- R11: the gate of the time that remains (`RemainingTimeTest.kt::goesThroughTheGate`).
- R11, R20: its cases (`RemainingTimeTest.kt::judgesWhatAPageWouldSay`).
- R11, R61, R62: its measure on the pages (`RemainingTimesTest.kt::showsWhatWasProvenHere`).
- R71: when each word is said (`RemainingTimeTest.kt::saysNotBefore`), and its gate on the past of a tracker
  (`RemainingTimeTest.kt::judgesAWordOnThePast`); on the form (`NotBeforeTest.kt::saysBeforeWhenOnTheForm`), in "To do"
  (`NotBeforeTest.kt::saysItBesideWhatWaits`), its chances in the lists (`NotBeforeTest.kt::givesTheChancesInTheLists`), in that of a
  tracker that somebody picked, which records nothing (`NotBeforeTest.kt::givesTheChancesOfTheListThatIsPicked`), on
  "Links" (`NotBeforeTest.kt::givesTheChancesOfTheLinkedRequests`), why it is not said
  (`NotBeforeTest.kt::saysWhyItIsNotSaid`), on "Training" (`NotBeforeTest.kt::saysWhatItWasWorth`); what was said is judged on its day
  (`NotBeforeTest.kt::judgesTheWordOnItsDay`); a tracker where the team works (`NotBeforeTest.kt::leavesTheFormToTheDaysOfTheStates`); learning
  off, and a shared page (`NotBeforeTest.kt::saysNothingWithoutLearning`); a Redmine that is only followed
  (`ProductLaunchTest.kt::saysBeforeWhenARequestWillNotBeClosed`).
- R19: what was said is settled on its second day (`RemainingTimeTest.kt::judgesWhatWasSaidOnItsDay`).
- R13, R19: "unreliable" outside 70 to 95 % for these days (`RemainingTimesTest.kt::judgesTheDaysThatItShowed`).
- R48: the bars add up to 100 % and agree with the chance, a range over 26 weeks, no share without a chance
  (`CorrectedDatesTest.kt::givesTheShareByWeek`); the panel with its three dates, its marks, its table, a day asked, one
  that has passed, a text that is no day, and a project without a delivered release
  (`CorrectedDatesPageTest.kt::saysByWhenReally`); absent on a shared page
  (`CorrectedDatesPageTest.kt::aSharedPageShowsNeither`).
- R49: a scenario that changes nothing gives the same end, and removing work never
  ends later (`ScenarioTest.kt::changesNothingWhenNothingChanges`,
  `ScenarioTest.kt::removingWorkNeverEndsLater`), nor does a longer list end earlier, whatever the age of the release
  and what it finished (`CorrectedDatesTest.kt::moreWorkNeverEndsEarlier`); the work item that entered first, taken out,
  makes the release no younger (`CorrectedDatesPageTest.kt::keepsTheAgeWithoutTheFirstWorkItem`); another due date moves
  the chance alone, one kind of end for the dates and the chance (`ScenarioTest.kt::anotherDueDateMovesTheChanceAlone`,
  `ScenarioTest.kt::readsTheBestEndThatThePageShows`); the panel, its sentences, an address that changes nothing or that
  cannot be read, a project without a delivered release, one without a record and a shared page
  (`CorrectedDatesPageTest.kt::comparesWhatIf`); 500 work items in less than 200 ms
  (`ForecastBudgetTest.kt::computesAScenarioInTime`).
- R64: the corrected dates of known misses; the public releases alone without a past, then beside the first one, with
  their sentences; no chance without a release of the project (R65); the days that a release usually takes, out of what
  the public ones showed too; where it stands on a day, with a start date and without; the 200 cases computed apart by
  the script of the measure; the current dates still there, unchanged; absent with the record off and on a shared page;
  each tracker by its own past; a date beyond the horizon; a release never corrects itself
  (`CorrectedDatesTest.kt::multipliesByThePastMisses`, `CorrectedDatesTest.kt::usesThePublicReleasesWithoutHistory`,
  `CorrectedDatesTest.kt::countsWhatReleasesUsuallyTake`, `CorrectedDatesTest.kt::saysWhereAReleaseStands`,
  `CorrectedDatesTest.kt::moreWorkNeverEndsEarlier`, `ReleaseEndParityTest.kt::givesWhatWasMeasured`,
  `CorrectedDatesPageTest.kt::showsTheCorrectedDates`,
  `CorrectedDatesPageTest.kt::saysThatPublicProjectsCorrectAYoungProject`,
  `CorrectedDatesPageTest.kt::keepsTheCurrentDates`, `CorrectedDatesPageTest.kt::aSharedPageShowsNeither`,
  `CorrectedDatesPageTest.kt::correctsEachTrackerByItsPast`); on drawn histories the corrected P85 holds 85 % of the
  time within a justified tolerance (`CorrectedDatesTest.kt::holdsTheShareItSays`).
- R65: the chance of known misses, that of the 200 cases computed apart
  (`ReleaseEndParityTest.kt::givesWhatWasMeasured`), by thirds what it was worth, 0 % once the date has passed, the past
  of 2,000 releases held in little memory (`PastBudgetTest.kt::holdsThePastOfTwoThousandReleases`,
  `CorrectedDatesTest.kt::givesTheCorrectedChance`, `CorrectedDatesTest.kt::saysWhatChancesWereWorth`,
  `CorrectedDatesPageTest.kt::saysWhatAChanceWasWorth`).
- R10, R15, R64: which releases are delivered (§ The past of the releases), their start and their end; the days of the
  replay and what it gives; a release counts once whatever its length, those of the others 5 in all at most, the public
  ones what they leave; nothing after the day is read; a release renamed is one release; a project is replayed again
  only when it changed (`PastReleasesTest.kt::knowsADeliveredRelease`, `PastReleasesTest.kt::replaysADeliveredRelease`,
  `PastReleasesTest.kt::aReleaseWeighsOne`, `PastReleasesTest.kt::theOthersWeighFiveAtMost`,
  `CorrectedDatesPageTest.kt::correctsEachTrackerByItsPast`, `PastReleasesTest.kt::readsNothingFromTheFuture`,
  `PastReleasesTest.kt::readsTheReleaseOfADay`, `CorrectedDatesPageTest.kt::replaysAProjectOnlyWhenItChanged`,
  `LearningBaseTest.kt::givesWhatTheReplayReads`).
- R45, R66: each figure of a release has its origin and no other has, what it was worth, judged on one forecast a
  release, and what it does not know; the panel is closed when the page opens, with four lines for each figure, and says when nothing measured it
  (`OriginTest.kt::everyFigureHasItsOrigin`, `OriginTest.kt::givesWhatAFigureWasWorth`,
  `CorrectedDatesTest.kt::judgesEachReleaseOnce`,
  `CorrectedDatesPageTest.kt::saysWhereEachFigureComesFrom`, `CorrectedDatesPageTest.kt::aSharedPageShowsNeither`).
- R66: a project that the profile does not follow is counted and never named, nor are its releases and work items
  (`CorrectedDatesPageTest.kt::neverNamesAnotherProject`). For a proposal that compares texts, the contrary items are listed
  (`OriginTest.kt::listsTheContraryItems`, planned, #222).
- R67: an unselected project teaches nothing and stays in the base; each reach reads the projects it says; only the
  administrator saves; a new project is selected and marked (`SelectionTest.kt::anUnselectedProjectTeachesNothing`,
  `SelectionTest.kt::readsWithinItsReach`, `SelectionPageTest.kt::onlyTheAdministratorSaves`,
  `SelectionPageTest.kt::marksANewProject`). A save serves at once, with the dates before and after, from "Settings"
  too; what the page did not show stays; a lone project has a short page (`SelectionPageTest.kt::servesAtOnce`,
  `SettingsPageTest.kt::usesTheSelectionAtOnce`, `SelectionPageTest.kt::keepsWhatThePageDidNotShow`,
  `SelectionPageTest.kt::savesTheSelectionOfAProduct`, `SelectionPageTest.kt::isShortForOneProject`,
  `SelectionPageTest.kt::datesTheOpenReleasesAlone`). The projects of the
  product, and the tracker that goes back to its own past: `product.md` § Success criteria (R37 to R39). The base keeps
  what a profile saw at its last save (`LearningBaseTest.kt::keepsWhatASelectionSawAndMeasured`).
- R68: a project that adds noise harms, one alike helps, and no box moves
  (`SelectionTest.kt::saysWhatAProjectBrings`, `SelectionTest.kt::countsTheReleasesThatAProjectCouldTeach`,
  `SelectionPageTest.kt::changesNoBox`, `SelectionPageTest.kt::saysWhatTheMeasureNeeds`,
  `LearningBaseTest.kt::keepsWhatASelectionSawAndMeasured`).
- R69: what a training of the texts read, in its record and on "Training" (`TrainedTextsTest.kt::sameHistorySameModel`,
  `SuggestionsPageTest.kt::learnsFromTheTextsOfTheProject`).
- R50: the drift of a forecast and the release whose end recedes (`DriftTest.kt::givesTheDriftOfAForecast`), on its page, with a due
  date that stayed and one that moved (`MovedTest.kt::thePageOfAReleaseGivesItsDrift`); each change and its rank, the bounds of 5 working days
  (`DriftTest.kt::ranksWhatMoved`), what came in and went out, a work item created in its release, one cancelled
  (`DriftTest.kt::countsWhatCameInAndWentOut`), the blocked work items (`DriftTest.kt::findsWhatIsBlockedSince`), the day
  compared with (`DriftTest.kt::choosesTheDayToCompareWith`), the corrected dates with the corrected ones
  (`DriftTest.kt::comparesLikeWithLike`), another way to count (`DriftTest.kt::comparesNoDateCountedOtherwise`); the day
  since when the dates are counted so, in a base of before, after the first whole reading and in a base that a project leaves
  (`LearningBaseTest.kt::notesSinceWhenTheDatesAreCountedSo`); a refresh while HERMES runs
  (`MovedTest.kt::followsEachRefresh`).
- R19, R50: once the whole history was read, the forecasts of the day are recorded again
  (`HistoryReadingTest.kt::recordsTheForecastsOfTheDayAgain`).
- R26: the levels, by the tests of `forecast.md` R23 (`TeamFlowTest.kt::judgesAnAgeByItsState`).
- R27: what each case gained, then the same figures as the measure on 200 cases of the projects set aside
  (`PastReleasesTest.kt::countsWhatIsAdded`, `AdditionsParityTest.kt::givesWhatWasMeasured`).
- R14, R29, R52: the value that the words tell, its share and the work items that weighed the most, for any criterion, a priority as well
  (`SuggestionsTest.kt::suggestsWhatTheWordsTell`).
- R29: nothing with too little to learn from (`SuggestionsTest.kt::asksForTwoValuesAndTenWorkItems`); the states and the themes to
  specify left out (`SuggestionsTest.kt::leavesOutTheStatesAndTheThemesToSpecify`); the page of the
  suggested values and its answers (`SuggestionsPageTest.kt::answersValueByValue`).
- R16, R29: the same values and the same shares as the measure, on 399 invented cases
  (`SuggestionsParityTest.kt::givesWhatWasMeasured`).
- R11, R15, R29: the replay, with what was known before each case, and its verdict (`SuggestionsTest.kt::judgesItselfOnThePast`).
- R47: what became of the suggestions, counted apart, and the level they move (`SuggestionsTest.kt::followsTheAnswers`,
  `SuggestionsParityTest.kt::setsTheLevelOfTheMeasure`).
- R14, R29, R47, R63, R66: a row, its two answers and what is said under the table (`SuggestionsPageTest.kt::suggestsInTheRows`).
- R4, R29: what is applied during a dry run is held (`SuggestionsPageTest.kt::holdsWhatIsAppliedInADryRun`).
- R1, R29: nothing with learning off, nor for who may not write (`SuggestionsPageTest.kt::suggestsNothingWithLearningOff`).
- R11, R29, R61: what each criterion is worth here, on the pages and in "Training" (`SuggestionsPageTest.kt::saysWhatItIsWorthHere`).
- R18, R29: the training in time (`PastBudgetTest.kt::trainsTheSuggestionsOfTenThousandWorkItems`).
- R29: the work items whose words are counted (`SuggestionsTest.kt::readsTheLatestWorkItems`).
- R18: when the suggested values that were learned still serve (`SuggestionsPageTest.kt::learnsAgainOnceItIsWorthIt`).
- R30: the closest of each tracker, open, closed or both, by a work item or by a title, as many as asked; a title that many bear still counts, a line of a
  form does not, nor a word that tells nothing; no text read again when none has changed; a reading that ends as soon as it is cut; each condition of the same title; the search and the lines with nothing recorded nor learned; "Link", held back by a dry run and
  not sent twice; "Not the same", remembered and taken back; what each right opens (`SimilarWorkTest.kt::findsTheClosestWork`, `SimilarWorkTest.kt::findsTheClosestOfOneTracker`,
  `SimilarWorkTest.kt::leavesOutWordsThatTellNothing`, `SimilarWorkTest.kt::readsTheTextsOnce`, `SimilarWorkTest.kt::endsWhenItIsCut`,
  `SimilarWorkTest.kt::keepsATitleThatManyBear`, `SimilarWorkTest.kt::saysTheSameTitle`, `SimilarWorkTest.kt::forgetsAnOldClosing`,
  `SimilarWorkTest.kt::saysNothingInACrowd`, `SimilarWorkPageTest.kt::findsFromATitle`, `SimilarWorkPageTest.kt::linksInTheTracker`,
  `SimilarWorkPageTest.kt::findsInTheProduct`, `RequestLinksTest.kt::findsFromEitherSide`, `RequestLinksTest.kt::linksFromTheSearch`, `SimilarWorkPageTest.kt::searchesATrackerOfTheLinksAlone`, `SimilarWorkPageTest.kt::saysTheSameTitle`, `SimilarWorkPageTest.kt::opensToWhoMayRead`); in time, a page leaving many work items to the background
  (`SimilarWorkPageTest.kt::leavesManyToTheBackground`) and
  (`PastBudgetTest.kt::searchesAmongTenThousandWorkItems`); how long most of the closed ones took, in days, weeks or months (`TimeTakenTest.kt::saysHowLongMostTook`).
- R31: a request without work item leads to the search in the tracker of the links, and "Link" keeps the work items that it has
  (`SimilarWorkPageTest.kt::linksARequest`); one that is read whole is asked with its text (`RequestLinksTest.kt::searchesByTheWholeRequest`).
- R32: a rare word weighs more (`ResemblanceTest.kt::weighsTheRareWords`); the training of the texts serves only where it beats the words, and the
  words serve without it (`TrainedTextsTest.kt::servesOnlyWhereItWins`); what HERMES wrote itself, by the default markers and by those of the profile
  (`ResemblanceTest.kt::leavesOutWhatHermesWrote`, `SimilarWorkTest.kt::leavesOutWhatHermesWrote`), in the requests too
  (`RequestLinksTest.kt::comparesNothingThatItWrote`), and not learned from (`SuggestionsTest.kt::suggestsWhatTheWordsTell`,
  `TrainedTextsTest.kt::learnsNothingThatHermesWrote`).
- R58 (not built): the learning page shows the source record of a pack from the package, before its download, and a pack that does
  not match it is not loaded (`TextModelTest.kt::showsTheSourceRecordOfAPack`,
  `TextModelTest.kt::refusesAFileThatDoesNotMatchItsRecord`).
- R59 (not built): nothing is downloaded without the click; the request names the pack alone; a file does as well; a failed or
  altered download leaves nothing (`PacksTest.kt::downloadsNothingByItself`,
  `PacksTest.kt::theRequestSaysNothingOfTheInstallation`, `PacksTest.kt::takesAPackFromAFile`,
  `PacksTest.kt::aFailedDownloadLeavesNothing`, `PacksTest.kt::removesAPack`).
- R16, R60: the same words, starts, batches and closeness as the measure that chose the method
  (`AdjustedParityTest.kt::startsFromTheSignsOfTheWords`, `AdjustedParityTest.kt::adjustsAsTheMeasureDid`); the same base gives the same vectors
  to the bit (`TrainedTextsTest.kt::sameHistorySameModel`).
- R15, R60: a replayed case reads neither a comment nor a link of its day or later, nor its own theme
  (`TrainedTextsTest.kt::knowsNothingOfTheDayItJudges`).
- R11, R60: the training serves only where it wins, and goes on without comments nor links (`TrainedTextsTest.kt::servesOnlyWhereItWins`).
- R39, R60: when the texts are read again, which work items and how much of their comments
  (`TrainedTextsTest.kt::readsTheTextsAgainWhenTheyGrew`, `TrainedTextsTest.kt::readsTheStartOfTheComments`).
- R32, R60: neither a block, a related line nor a reminder that HERMES wrote teaches anything (`TrainedTextsTest.kt::learnsNothingThatHermesWrote`).
- R8, R42, R60: no copy holds the vectors, and what is forgotten takes them
  (`LearningBaseTest.kt::keepsWhatWasLearnedFromTheTextsApart`, `EncryptedCopiesTest.kt::aCopyIsCompressedThenEncrypted`).
- R8, R11, R60, R61, R62, R63, R69: the pages, from the refresh to "Forget what was learned" (`SuggestionsPageTest.kt::learnsFromTheTextsOfTheProject`).
- R60, the labels that a key names (planned): a workflow state is never a subject (`SubjectLabelsTest.kt::aWorkflowStateIsNoSubject`,
  `SubjectLabelsTest.kt::readsTheThemesAndTheKey`).
- R61: what was measured, one line for each use (`RemainingTimesTest.kt::showsWhatWasProvenHere`,
  `SuggestionsPageTest.kt::saysWhatItIsWorthHere`, `SuggestionsPageTest.kt::learnsFromTheTextsOfTheProject`).
- R62: the last training of each day stays, and the last that failed until another ends, with its reason on the page
  (`LearningBaseTest.kt::keepsTheTrainings`, `LearnedAdditionsTest.kt::saysThatATrainingFailed`). The record of
  the texts holds figures alone (`TrainedTextsTest.kt::sameHistorySameModel`).
- R54: which releases are to close, then the line, its buttons and the form, with learning off
  (`ReadinessTest.kt::saysWhichReleasesToClose`, `MilestonesPageTest.kt::proposesToCloseADoneRelease`,
  `ProductPagesTest.kt::closesAReleaseInItsTracker`).
- R33: the lines in alphabetical order, the days with a holiday and a share, the work that remains, "above capacity" and what could
  wait (`LoadTest.kt::givesTheLoad`); the past stays counted in place of a curve that its gate refused, or that waits
  (`LoadTest.kt::countsThePastStays`); why there is no figure (`LoadTest.kt::saysWhatItKnowsWithoutTheFigure`).
- R16, R33: the sum on stays that are known, cut by the window, the same twice, and the fewest work items to take out
  (`LoadRulesTest.kt::addsOrdinaryStays`, `LoadRulesTest.kt::takesOutTheFewest`); what each step of the plan counts for
  (`LoadRulesTest.kt::countsTheStatesWhereSomebodyWorks`).
- R34: off by default, with learning on too, and in no navigation (`LoadTest.kt::isOffByDefault`); every other page and export the
  same with the load on (`LoadTest.kt::staysOnItsPage`); the assignees exchanged, each work item
  counting for the same (`LoadTest.kt::neverUsesAPersonAsAFactor`); the right that no role has by itself, and a
  shared view refused (`LoadTest.kt::asksForItsOwnRight`, `RolesTest.kt::givesTheRightsOfARole`, `LaunchTest.kt::everyAddressAsksForARight`).
- R33, R34, R36: the three keys and their bounds (`ProfileTest.kt::readsTheLoadByPerson`).
- R35: the record, the base in all and project by project, the learning sources, the copies, and why nothing is recorded
  (`LearningPageTest.kt::showsTheRecordAndTheBase`, `LearningPageTest.kt::saysWhichPastIsNotRead`, `LearningPageTest.kt::saysWhyNothingIsRecorded`,
  `LearningPageTest.kt::listsTheLearningSources`, `LearningBaseTest.kt::countsEachProject`,
  `SourcesTest.kt::keepsForThePageWhatTheStartSaidOnly`). To come with learning: the
  state of each use (`LearningPagesTest.kt::showsTheRecordAndTheStateOfEachUse`).
- R36, R37: `ProfileTest.kt::checksTheLearningKeys`, `GateTest.kt::everyUseGoesThroughTheGate`.
- Performance: budgets measured by tests kept out of the default run (`LearningBudgetTest.kt`).

### Out of scope / deferred

- **Exchanging or merging the bases of several installations**, and any external language service: decisions 0012
  and 0013. A file saved on request restores one base; it pools nothing.
- **A text that HERMES would write** (a summary, an answer, a reasoning in sentences): the text model compares
  texts and writes none (R32).
- **Machine learning in WALL-E**, and smarter suggested themes in its reminders (BOT-04): the robot is native and
  ships no model.
- **Learned figures in the exports and on the shared pages**: not before they have proven themselves on the pages;
  the exports stay those of the conformance fixtures.
- **Applying a proposal without a person**, closing or merging a duplicate, writing a weight.
- **Writing a due date from a forecast**: the forecast dates stand next to the due date (the owner's answer of
  2026-12-24).
- **Labels outside the criteria of the categorisation**: no page of HERMES writes them; a family of labels becomes
  suggestible once the profile names it as a criterion (`categorisation.md` R1).
- **A passphrase on the saved file**: the file is protected as the data directory is.
- **Time spent in Kairos as training data**: private by default (decision 0008); it comes with the exchange
  contract (#200).
- **The files that a work item touched** (its merge requests), as a sign of the part of the code: § Decisions and
  pitfalls, "HERMES reads no code".
- **Other candidates**, each to enter by R37 once the first waves have proven themselves: grouping of release notes
  by subject, suggested assignee.
- **Gradient boosting, forests and any deep model beyond the text model**: not while the comparable-items method
  passes the replay within the budgets (§ Decisions and pitfalls).

## 2. Technical solution

The record of a refresh, the reading of the tracker's history, the automatic copies and the first learning page
exist (#218), and the corrected dates with the origin of the figures of a release (#220); everything else below is
planned.

### The corrected dates, as built

- `core/learning/`, common code without clock nor storage. `PastReleases.kt`: `pastReleases(project, items, events,
  milestones, …)` gives the delivered releases of a project, one after the other, each a `PastRelease` with its
  `PastCase`s; a work item of a past day is read from its events (`REPLAYED_KINDS`). `CorrectedDates.kt`:
  `correction(past, project, day, release)` gives the `Correction` of a day (the misses that half of the past and 85 %
  of it did not exceed, what it rests on, the chance), `Standing` where a release stands and what it usually takes from
  there (`counts`), `standing(held, nearFinalStates, start, day)` the one of a day, for the replay and for a page alike,
  `correctedDates(row, standing, correction, holidays)` the dates of a release,
  whose `chanceBy(day)` gives the chance by any day (R65) and `byWeek(until)` the share of each week (R48), and `Past`
  what a figure was worth (`Worth`, `ChanceWorth`), and by `chancesHeld` which chances held on the past releases of a
  project, for the gate of an insight (`insights.md` R7). `Origin.kt`: `figuresOf` lists the figures that a page shows,
  `origins` what each one was worth and what it does not know. `Scenario.kt`: `releaseEnd(row, corrected, kind)` gives
  the end that a page reads first, and `scenario(row, items, change, readiness)` what a release becomes under a
  `Change`, by the function that gave its readiness.
- `storage`: `LearningStore.flow(tracker, project)` reads the work items as the forecasts do, without their texts, those
  not delivered and those that left the tracker, and `events(tracker, project, kinds)` their events.
- `Record.kt` of `app`: `Record.replay()` replays in the background, one replay at a time for the whole base, and answers
  its job; `Record.past` is what the last one gave (`Replayed`: the past, and the projects whose history waits), `null`
  until the first one ends. A hash of what the replay reads of a project says whether it changed. `openRecord` takes what
  reads the milestones in the cache.
- `OriginPanel.kt` of `app`: `learned(record, viewer)` is what a page knows of the past, nothing for a shared view;
  `correctedFigures` and `originPanel` write it. `ReleaseQuestions.kt`: `Asked` is what the address asks, `byWhen` and
  `whatIf` write the panels of R48 and R49. `versionDashboard` and the page "Releases" compute the corrected dates with the
  readiness, on `Dispatchers.Default`, as the scenario that the address asks (`Releases.scenario`).
- `Selection.kt` of `core/learning/` (R67, R68): `Selection` is what a person chose, a project being named by its
  `BaseProject.id`; `Reading` says who teaches whom with it (`teaches`, `read`), knowing the trackers of the product and
  those that learn alone (`product.md` R37 to R39). `Past` holds one, which it settles from the forecasts it judges
  (`Past.brought`), and `Reading.correction` is the only way that a correction of a tracker or the worth of a figure
  reads the past. `boundedWeights` of `CorrectedDates.kt` shares a bound between levels, that of the dates today; the
  time that remains (R20) reads its own project alone, so it needs none. `contributions(past, project)` gives what each
  project brings, one `Contribution` after the other, and `Measure` is what the base keeps of them.
- `Record.select(selection)` reads the past again by another selection, at once and under the lock of the replay, and
  `Record.former` is what was read before it. `Record.measure()` measures in the background, one measure at a time for each
  project, and `Record.measured()` gives the last one.
- `TrainingPage.kt` of `app` serves the page and its two forms. A save changes the keys of `learning` alone in the
  file, checks it as a start reads it, then writes it as "Settings" does (`settings.md` R3), and does so for a profile
  that lists its trackers too. `savedProduct` compares the file with what runs without the selection: it waits for no
  restart.

### The switch and the additions, as built

- `ScopeGrowth.kt` of `core/learning/`: `additions(releases, day, release, open)` gives the range, `additionsTrial(releases)`
  the replay beside the current method, a `Trial` whose `verdict` is `PROVEN`, `PUBLIC` or `REFUSED`, and `settled(shown)` what
  the ranges once shown were worth. `PastReleases.kt`: each `PastCase` bears `open`, `total` and `added`, and `gained` counts
  the additions of the releases that are over as the replay does. `Selection.kt`: `missed` and `scores`, the loss and its
  interval, serve both R68 and this gate.
- `Record.kt` of `app`: `Record.learn(on)` turns learning on or off for the installation and starts the first training;
  `Record.serve(settings)` does so with what "Settings" saved. After each replay, with learning on, each project that a profile
  follows is trained, one after the other: its trial, the predictions that its closed releases settle, and the record of the
  training. `Record.trained` is the last one of the run, kept in memory: a start trains again. `Record.showed(use, said)`
  records what a page said, by subject, in the background, and `Record.trainings(use)` gives what the base keeps.
- `LearningSwitch.kt` of `app`: `learningSwitch` is the address and the form of R1; `changeProfile` writes the profile file, for
  it and for the selection of R67. `Additions.kt`: the sentence (`toBeAdded`), the lines of the panel (`additionsOrigin`) and
  "What was measured here" (`measuredHere`). `Learned.added(row, today)` of `OriginPanel.kt` says whether a release has them.

### The time that remains, as built

- `RemainingTime.kt` of `core/learning/`: `stays(items, events)` gives the `Stays` of a project, by state and until the closing;
  `StayCurve(stays, day, public)` the curve, whose `remaining(age)` is a `Remaining(first, second, state)` in days;
  `leavingTrial` and `closingTrial` the replay beside the three simple counts, a `StayTrial` with its `verdict`; and
  `outcome(said, day, stays, today)` what became of what a page said. `workdayFrom` of `CorrectedDates.kt` moves a day off.
- `Record.kt` of `app`: `trainStays` reads the work items with those closed without being done
  (`LearningStore.flow(tracker, project, refused)`), and trains both uses, "ML1" and "ML1 closing" in the base, by the `train` of the
  additions. `Record.remaining` holds the last of each, a `LearnedStays`, in memory until the base is forgotten or restored.
- `RemainingTimes.kt` of `app`: `learnedStays(of, viewer)` is what was learned, `null` with learning off, in a demo and on a
  shared page, which "Load" reads; `times(of, viewer, today)` is what a page may show of the work items, `null` too when the tracker
  gives no `dates`; `Times.of(item)` gives the two sentences of the form, `Times.leaving(item)` that of a list, each an `ItemTime`;
  `Times.word(item)` gives the word of R71, an `ItemWord` whose `NotBeforeTrial` says whether a page shows it, and `Times.closesSoon(item)` the
  chance of a column. `notBeforeTrials(stays, today)` of `RemainingTime.kt` judges each `NotBefore`, and `Record.words` holds the last;
  `timeThatRemains` writes the form and its panel, `stuckDays` what stands under the stuck work items, and `Reached.showed` records
  what was said. In "To do", `OneList.remaining` holds those of the lines in progress, in an element that bears
  the marks of both copies, `data-full-only` and `data-brief-only`: each takes out what the other says alone.
  The card is a mail, light in both themes, and so are that line and its chip.
- `Load.kt` of `core/learning/`: `statesOfWork(item, rules)` says in which states a stay counts as the work of an item, `null` when nothing
  remains to do; `StayCurve.lasting(days)` gives the chance that a new stay goes past each day; `load(stays, days)` adds them up over
  `LoadDays`, the window with its working days; `takenOut` gives how many must leave, from the first one on, for the middle to fit.
- `LoadPage.kt` of `app` serves `GET /load`: `loadsOf` reads the open work items of the trackers, makes a line for each person from
  `People` (`product.md` R75) and one for the work without assignee, and puts those of a person above capacity in the order of "What could wait",
  from the places in "To do" (`OneList.places`, which the insights read too). `RoleGateSettings.load` tells the navigation whether the
  page is on.

### The suggested values, as built

- `Suggestions.kt` of `core/learning/`: `suggestions(items, added, profile, made, alive)` gives for each criterion a
  `LearnedCriterion`: its `CriterionTrial` (the counts of the replay, the level, the answers, the `verdict`), what it suggests by work
  item, each a `Suggestion(criterion, value, share, because)`, and what became of those `Made` by the pages. `LearnedTexts` writes the text of
  a work item, `levelOf` gives the level, `Lesson` holds what some work items teach. `alive` is called between two steps, so that
  a training stops when the application closes.
- `Classifier.kt`: `Closenesses` compares a text with all the others by reading its own terms once, `classifier` fits every value in the
  same rounds. `linesOf` and `HABIT` of `Resemblance.kt` say which lines are those of a form, here and for the same work in
  several trackers (`product.md` R21).
- `Record.kt` of `app`: `trainSuggestions` runs in a job of its own, `Record.suggesting`, which follows the one before; `Record.suggested`
  holds the last `LearnedValues` in memory until the base is forgotten or restored; `Record.refused` records "Not this".
- `SuggestionsPage.kt` of `app`: `Triage.offers` gives the `Offer`s of the rows of a tracker, for "Categorise" and for the page
  "Suggested values" alike; `suggested` writes the cell of a row, `suggestionsOrigin` the line of R63 and the panel of R66. The bulk
  edit and this page send their changes by the same function, `send` of `BacklogEdit.kt`.

### What the texts teach, as built

- `AdjustedVectors.kt` of `core/learning/`: `seedOf` gives the number of a word, `signs` what it starts from; `Vocabulary` counts the words of a text, its title apart;
  `Adjusting.learn` takes one batch and `adjusted` a whole training, from what is `Known`; `AdjustedVectors` holds the words that moved, by their numbers, and reads a text; `Nearness` compares one with many. The sums are written so
  that the JVM does eight at a time, in one order (R16).
- `TrainedTexts.kt`: `trainTexts` makes the 4 parts, judges them and trains once more on everything; `TextTrial` holds the figures of a criterion, with `wins`, `TextsRead` what was read, `TextTrials` both, whose `report` is the record
  without the cases; `latest` and `toRead` bound what is read, `textsDue` says when to read again.
- `Suggestions.kt`: `CategorisedProject` and `TaughtCriterion` hold what the words and the texts are judged on alike: the same past cases, the same `replay`, the same `levelOf`.
- `Record.kt` of `app`: `trainSuggestions` serves the words, or the vectors kept, then `trainTexts` when it is due, under the use "R60" of the record, and serves again.
- `LearningStore.kt`: `saveTexts` and `texts`; `snapshot` takes them out of each copy.

### The search of similar work, as built

- `SimilarWork.kt` of `core/product/`: `SimilarWork(items)` reads the texts of the work items of a product once, by the `LearnedTexts` of
  `Suggestions.kt` with the title once, and keeps the words of each; `closest` answers for a work item or for a title, `sameTitles` holds the older
  one by the later one. `closestIn` gives as many as asked of one tracker, for a list by tracker that no page shows yet. `nearest` of `SameWork.kt` finds the closest, here and for `product.md` R22: by the words, then by the characters too for the first 100.
- `SameWorkPages.kt` of `app`: `Drawn` keeps what is drawn from the cached work items until they or the day change, here and for `product.md` R21.
- `SimilarWorkPage.kt` of `app`: `SimilarWorks`, which `Insights` holds and `followInsights` reads again in the background, gives the search and the
  same titles that nobody answered; `similarWorkPage` is the page and the answers, `sameTitle` the line of "Categorise" and of the form.
- With 20,000 requests, that reading takes about 5 s after each start. `SimilarWork` asks before each text and each title whether somebody still waits for
  it, as the training of the suggested values does: without it, a stop waited 5 s, then went on without its end and printed a trace.
  `answersWithin` of `ProductLinks.kt` reads the answers about one tracker, `triageAddress` of `CategorisationPage.kt` the address to come back to.

### The record of a refresh, as built

- `Record.kt` of `core/learning/`, common code without clock nor storage: `RecordedItem`, `RecordedEvent` and
  `EventKind`; `recording(dependencies, workItemLink, requestLink, parents, notDelivered, elsewhere)` turns a work item of the neutral
  model into what the base keeps, with `holding` of `EntryDays.kt` for its state and its blocked state and
  `declaredBlockers` for its blockers; `eventsOf(previous, now, today)` gives the events of § What a refresh records,
  and `trackerHistory(number, milestoneEvents, labelEvents, workflowStates, blockedLabel, until)` those of § What the
  history of the tracker gives, as `TrackerHistory(events, replaced)`: the events, and the kinds they replace;
  `forecastsOf(rows, day)` turns the readiness of the releases into a `RecordedForecast` for each open one.
- `Texts.kt` of `core/learning`, common code too: `RecordedComment(at, body)`, `Mention(kind, project, number,
  sentence)` with `MentionKind` (a work item, a request) and `RecordedMention(number, origin, day, mention)`, whose
  origin is `DESCRIPTION` or the instant of the comment; `afterRefresh(held, recent)` and `afterHistory(held, read)`
  give the comments of a work item after a refresh and after its history (§ What a refresh records, § What the history
  of the tracker gives); `mentioning(project, followed, workItemLink, requestLink)` reads the mentions of a text,
  `sentenceAround(text, range)` their sentence, `dayOf(instant, otherwise)` their day; `mentionRules` pairs that reading
  with a signature of what it reads with, `MentionRules`, so that the base knows when to read the texts again.
- `Copies.kt` of `core/learning`: `copiesToKeep(days, keepDays, keepWeeks)` gives the days whose copy is kept, and
  `copyIsDue(days, day, keepDays, keepWeeks)` says whether the copy of a day is to be written (§ The automatic
  copies).
- `LearningStore.kt` of `storage`: the base, a second SQLDelight database, `LearningDatabase`, whose migrations and
  queries live in `storage/src/commonMain/sqldelight-learning/`, apart from those of the cache. `open(file)` follows the
  rules of the cache (`storage.md` R1 to R4): the schema version in `user_version`, a newer base
  (`NewerStoreException`) and a file without version refused unchanged, with `StoreOpenException`, as is a base that
  fails `PRAGMA quick_check` (R43). `recordRefresh(tracker, project, items, day, at, parentsRead)`
  reads the base's copies, inserts the events of each work item, then inserts or updates the work item and marks every
  work item listed with the instant of the refresh, in one transaction, and returns `RecordCounts`; `waiting(tracker,
  project, limit)` lists the work items whose history was not read, in the order of R57; `recordHistory(tracker,
  project, number, day, history)` hands `history` the instant of the last refresh that listed the work item, deletes the
  events of the kinds it replaces, inserts its events and marks the work item read, in one transaction, or does nothing
  for a work item the base does not hold and for a history that is not to be recorded, `null`; `skipHistory` only marks
  it read; `recordForecasts(tracker, project, forecasts)` keeps the forecasts of a day, each replacing the one of the
  same release and day, and `forecasts(tracker, project)` reads them; `items`, `events`, `removeProject` and `counts`
  (`BaseCounts`: projects, work items, closed ones, events, the day the record began, work items that wait, comments,
  mentions) read and prune it. `recordRefresh` takes the `MentionRules` and keeps the mentions of the descriptions;
  `recordComments(tracker, project, recent, day, mentions)` applies `afterRefresh` to each work item the base holds, in
  one transaction, and `recordOlderComments(tracker, project, number, read, day, mentions)` `afterHistory` to one that
  the base holds, each rewriting the comments of a work item with their mentions only when they changed, or when the
  signature kept in `learning_meta` for the project is another; `removeComments(tracker, project)` deletes those of a
  project with what they mention; `comments` and `mentions` read them. Each write that changes the base counts itself in
  `learning_meta`;
  `content()` gives what a copy must share with its base (`BaseContent`: work items, events, comments, forecasts, first
  and last day), `snapshot(into)` writes the
  base into a file with SQLite's `VACUUM INTO` and answers a `BaseSnapshot` (the file, its content, the count of
  writes it was taken at), `copied(revision)` notes the count of the copy kept and `changedSinceCopy()` compares.
- `LearningCopies.kt` of `storage`: `LearningCopies(directory)` lists the copies (`BaseCopy`: day, file, size),
  gives the file of a snapshot (`snapshotFile`), keeps a snapshot as the copy of a day once checked (`write`) and
  deletes the copies that are not kept (`prune`).
- `Record.kt` of `app`: `openRecord(profile, directory, err, clock, key, milestones)` opens `learning.db` (`LEARNING_FILE`) in the
  data directory, or gives no record: for a profile whose `learning.record` is false, without touching the file,
  and for a base of a newer HERMES (`NewerStoreException`) or one it cannot replace, after two lines on the error
  output. A base that does not open otherwise is set aside under `DAMAGED_PREFIX` and replaced by an empty one
  (R43); `basesSetAside(directory)` lists those that wait. `Record.refreshed(items, hierarchy)`
  removes the excluded projects, then records the work items of the profile's project, on `Dispatchers.IO`, one
  refresh at a time: two pages may refresh at once, and each record reads the base's copies before it writes. What
  the base throws is caught there and printed, so that no refresh fails for the base (R41).
  `Record.histories(read)` records the history of work items, each an `ItemEvents` that bears the instant noted
  before the tracker was asked (`Record.now`), and passes over one that a refresh listed since;
  `Record.readWaiting(tracker,
  limit)` is the first reading, 500 work items at most (`FIRST_READING_LIMIT`), and answers `FirstReading(read,
  refused)`; `Record.recordHistory(tracker, history)` records one with its older comments, for this reading and for
  `backfillHistory`; `Record.catchUp(tracker, store)`, which leaves the project out until `store` knows that its whole
  history was read, starts it in a scope of the record, on `Dispatchers.Default`, unless one
  runs, and answers its job; `Record.close` cancels it and waits for its end before the base closes.
  `Record.forecasts(store)` reads the cache, computes the releases with `releases` of `ReleasePages.kt`, the
  function of the pages, on `Dispatchers.Default`, and records their forecasts; what fails there is printed too.
  `Record.copyOfTheDay()` writes the copy of the day and prunes the others, in `backups` (`COPIES_DIRECTORY`) of
  the data directory: the snapshot is taken in the turn of the writes, and compressed and checked beside them;
  `Record.backUp()` starts it in the background, unless one is running, and answers its job; `Record.copyFailure`
  keeps why the last copy failed, for the learning page.
- `refreshCache` of `Store.kt` takes the record, or `null`, as its last parameter, and calls it once the cache is
  replaced and the hierarchy read, then records the forecasts, starts the copy of the day with `backUp` and the first
  reading with `catchUp` (`refreshProduct` of `ProductReader.kt` does so for several trackers, `product.md` R8);
  `backfillHistory` takes the record the same way and hands it the events of each work item it reads. `launch` of
  `Main.kt` opens the record after the store, `reach` gives each tracker its own, which the pages that refresh take
  (`refreshRoute`, `milestonesPage`, `syncPage`, `themesPages`), `serve` prints the line of R38, and
  `Launch.Running.stop` closes it first, so that a reading ends before what it reads from closes. A demo is served without record.
- `LearningPage.kt` of `app`: `learningPage(profile, record, dataFolder, start, notice)` serves `GET /learning` and
  `POST /learning/forget` (§ The learning page); `fileSize(bytes)` writes a size; `forgetFiles(directory)` deletes
  the file of a base that no record holds, with what SQLite left beside it, and its copies. The page reads
  `Record.state()`, a `BaseState` of three readings of the base: `counts()`, `projects()` (a `ProjectCounts` per
  project) and `content()`. `Record.forget()` cancels the first reading and the copy and waits for them, then, in
  the turn of the writes, calls `LearningStore.forget()` (the four tables emptied in one transaction, then
  `compact()`, a `VACUUM`) and `LearningCopies.clear()`, which deletes every copy and the files of an unfinished
  one. A copy that is stopped between its snapshot and its file deletes the snapshot. `refreshed` calls `compact()`
  when an excluded project left
  work items behind. `launch` keeps the lines `openRecord` wrote and hands them to `serve`, which hands them to
  the page; `permissionFor` gives `GET /learning` the right "delivery", and `HEADINGS` of `ToDoView.kt` lists the
  page under "Set up".
- `SavedBase.kt` of `storage`: a base saved outside its file, in its three forms (`SavedForm`, read from the first
  bytes: the compressed file of a base, its rows under a passphrase, its rows under the key of an installation).
  `compress` and `sealRows` write a copy and check it, for `LearningCopies.write` and for `save`, the file on
  request; `restore(source, target, key, passphrase, copies)` writes the saved base as the installation keeps its
  base and opens it, or throws `SavedBaseException` (`NOT_A_BASE`, `WRONG_PASSPHRASE`, `ANOTHER_INSTALLATION`,
  `TOO_LARGE`) or `NewerStoreException`, leaving no file; it reads what the base holds before it answers, since a
  SQLite file with other tables opens. `unzip` stops at 8 GiB. `replace` puts a restored base in place once it is
  on the disk. `LearningCopies` names the copies of a day (`BaseCopy.number`, `BaseCopy.id`), writes one `beside`
  the others, restores one, and `tidy` deletes at a start what a copy or a file on request left.
- `Record` of `app` holds the base it may replace: `save(passphrase)` (a snapshot taken in the turn of the writes,
  then `SavedBase.save`), `given(name, write)` and `copy(id)`, which write the base to restore into
  `learning.db.restoring` and count it (`WaitingRestore`), `open(passphrase)` for a file under a passphrase,
  `giveUp()`, and `restore()`, which cancels the first reading and the copy, then, in the turn of the writes, keeps
  the base replaced (`Replaced`: kept, empty, not kept), closes it, deletes what SQLite left beside it, calls
  `SavedBase.replace` and opens the base that the file then is. A file given is kept as `learning-restore.given`
  only while its passphrase is asked. `openRecord` and `close` delete what a restore left.
- The learning sources in `app`: `Record.sources` is the list the profile gives, without the project, the repeats and
  the excluded ones; `Record.connect`, set by `launch` with `sourceConnector`, gives the connector of a source, a
  `HeldTracker` that always holds; `catchUp` runs `readSources(limit)` after `readWaiting`, with what is left of the 500
  work items; `readSources` reads each source not read today (`readSource`: the work items, the hierarchy and the recent
  comments, recorded with `recordRefresh(…, followed = false)`, then `markSource`), then its waiting histories, and
  keeps the refusals in `Record.sourceFailures` for the run; `refreshed` takes out the sources no longer listed
  (`LearningStore.removeSource`); `sourcesRead()` gives the page the day of each. In `LearningStore`: `sources(tracker,
  owner)`, `markSource`, `removeSource`, over the keys of `learning_meta` that the query `metaKeys` lists by their
  beginning, and the mark of a followed project, written by `recordRefresh` and deleted by `removeProject`.
- `LearningPage.kt` serves `POST /learning/save`, `POST /learning/restore` (a copy), `POST /learning/restore/file`
  (a file, as `multipart/form-data`, counted while it is read), `GET /learning/restore` (the passphrase of a file,
  or the comparison), `POST /learning/restore/open`, `POST /learning/restore/confirm` and
  `POST /learning/restore/give-up`; `restoreProblem` gives the sentence of a refusal. `permissionFor` gives them
  the right "settings and roles", as any address it does not name.
- The profile: `LearningSettings(record, excluded, backupDays, backupWeeks, comments, sources)` in `Profile.kt`, its
  seven rules in
  `PROFILE_RULES`, mirrored in `profiles/profile.schema.json`, and the sentences of the settings page (`settings.md`
  R7) in both languages. A rule of the profile bounds a whole number by its `maximum` too (`skeleton.md`).

### Design

- **Pure rules** in `core`, common code, without clock, database or network (skill `monte-carlo`): a package
  `core/learning/` with the examples built from events as of a day (`Examples.kt`), the resemblance and the
  comparable items (`Resemblance.kt`), the replay and the gate (`ScopeGrowth.kt`, which the other uses take), the relative
  error (`CorrectedDates.kt`), the drift of a forecast (`Drift.kt`), the mentions read in a text (`Mentions.kt`), the answers and the share they set
  (`Answers.kt`), and one file by use (`RemainingTime.kt`, `Suggestions.kt`, `Load.kt`).
- **Remaining time** (R20): § The time that remains, as built. A stay has no resemblance (decision 0018).
- **Past of the releases** (R27, R64, R65), in common code: the cases and their weights (`PastReleases.kt`), the
  corrected dates and chance (`CorrectedDates.kt`). The misses are weighed percentiles, by nearest rank.
- **Classifier** (R29), in common code (`Classifier.kt`): a fixed number of passes in a fixed order, from zero, for
  the same bits everywhere (R16): § The suggested values, as built.
- **Origin** (R66): each figure carries an `Origin` (`Origin.kt`), filled where it is computed; the pages only write
  it, so that no page can show a figure without its origin.
- **Selection** (R67 to R69): the reach is applied where the examples are read (`Selection.kt` for the past of the
  releases, `Examples.kt`, planned, for the others), never by the uses.
- **Resemblance of texts** (R32): by words and sequences of characters, in common code (`Resemblance.kt`), as the plain mean of the two cosines;
  the vectors of R60 add their own, for the suggested values.
- **Packs** (R59, not built), on the JVM, in `app` (`Packs.kt`): the download, the check and the files, in `packs/` of the data
  directory. They hold public files only and are not encrypted.
- **Adjusted vectors** (R60), in common code (`AdjustedVectors.kt`), without a native runtime: § What the texts of the project
  teach.
- **Storage** in `storage`: the base in its own database file, with its copies, their check and the restore
  (§ Data model). **Application** in `app`: the learning page, the load page, the record at the end of a refresh,
  the background reading of the older comments, the background training on `Dispatchers.Default`, the columns and
  panels added to the existing pages.
- **Shared with Kairos**: four calculations come from the module `forecast` of SKOHscripts/wip, compiled into `core`
  (its decision 0007, #277), and no use writes one of them again: the survival curve with its censored stays (`forecast.md` R23), the weighed percentile of the misses (R27, R64, R65), the mix that seeds each trial (`forecast.md` R5) and the
  rank of a percentile. The time that remains (R20) reads the rank alone: the shared curve takes neither a stay seen from a certain age
  on nor public stays at each age (§ Decisions and pitfalls). The method (a gate on the person's own history, ranges checked against reality, a Monte Carlo by
  effort) is the one of Kairos's duration model; what reads the data of one tool stays in that tool.

### What moved, as built

- `Drift.kt` of `core/learning/`, common code without clock nor storage: `Timeline(forecasts, since, items, events, refused,
  blocked)` is what the base holds of a project over time; `Timeline.dayFor(asked)` gives the recorded day to compare with,
  `Timeline.moved(from, to, holidays)` the changes between two days, each a `Moved` of a `Move` whose order is the rank of R50,
  and `Timeline.drift(release, holidays)` the `Drift` of a release. What a release held on a day is what the replay of the past
  reads (`Life` of `PastReleases.kt`): a work item created in its release has no event, and came in all the same.
- `FORECAST_METHOD` is the number of the way the dates are counted: **a change that moves the dates of a release whose work did not
  change raises it.** `LearningStore.recordForecasts` keeps it in `learning_meta` by project, with the day of its first
  forecast, and whether the whole history was read by then; `LearningStore.timeline` reads all this, the events from the first recorded forecast on only.
- `Record.kt` of `app`: `Record.forecastsAgain` records the day again, after `catchUp` and after `HistoryReading`: on an
  invented product, the first day held a cautious date a week before the one of its own page, and the next day would have told
  of a release that moved, when only the reading had. `Record.timeline` is read after each forecast recorded and before each replay of the past, in the
  background, and kept: no page waits for the base. `Moved.kt` of `app` writes the lines of the home page and of the report, and
  the drift on the page of a release.

### The page of a release

Settled on 2026-12-30, before the code of R48 and R49, and written here with that code. It answers three questions, in
this order: by when, really; what are my chances by a given day; what if. Whoever reads its first line and stops there
has the right answer.

- **A product release** (`product.md` R67) has the same blocks in the same order, with the dates of its trackers under the
  card, its parts in place of the states, and no go / no-go.
- **Order of the blocks**, on every screen:
  1. The line under the title: risk, dates of the milestone, way to the tracker; then the description.
  2. The card (`forecast.md` R17). First, **the answer**, in one or two sentences larger than the rest: "Probably done
     around …, and by … to be cautious. 71 % chance to be done by its due date, ….". Then, when the last weeks had too little
     work done, the sentence that says not to trust the dates. With learning on, the work items that will still be added
     (R27), in one sentence marked "learned", and under it in small what it is worth. Then the rows of figures.
  3. "What HERMES sees" (`insights.md` R3): what threatens this answer; then, over 2 weeks of forecasts, "How its end moved"
     (R50).
  4. The folded panels, from the question asked most to the one asked least: "By when, really?" (R48), "What if" (R49),
     "Where this comes from" (R66).
  5. "Open work items by state", "Burn-up", "Go / no-go": what the release is made of.
- **Always visible**: the answer, every figure, the sentence on the correction, the dates at 50, 85 and 95 %, the start of
  the projection and its scope margin. **Folded**: what is asked for (the panels), and how the figures are computed (the
  throughput, the costs of the states, the growth, the trials, the days off of the example), under the figures in the same
  card. No figure of the page before leaves it.
- **Two kinds of dates**, told apart by the words over their row, never by a colour alone or by a name to learn:
  "Today, at the pace of the team" (current, `forecast.md` R11, R12), first and unchanged as R64 asks; and "With what
  past releases really took" (corrected, R64), whose figures all bear "corrected". The rows go from what is counted to
  what is learned from the past, and the answer reads the second when the page has it.
- **One kind of dates by sentence**: the answer and a scenario take their dates and their chance from one kind. Without a
  corrected chance, the answer says how the median date stands to the due date.
- **In the bars** (R48), the same two: dotted lines for the current dates, thick lines for the corrected ones, a dashed
  line for the due date as on the burn-up, each with its name and its day.
- **On a phone** (360 px): the same order, one column. The figures stand two by two and a day takes the width of two
  (`application-theme.md` R11). The names of the lines of the bars have a line each, so they never meet; over 10 bars, the
  values over the bars leave and the table has them. The tables of the panels scroll in their card or fold their columns, as
  every table does.
- **Without script**: a question is a form whose answer is the same page, opened on its panel. Its address can be sent.

### Data model and migrations

The base is a database of its own, `learning.db`, with its own migrations, numbered from 1. Version 1: `learning_item`
(tracker, project, number, and what is known of the item, its labels, assignees and blockers as JSON lists, with the
day it entered the base, the instant of the last refresh that listed it and the day its history was read, empty while
it waits), `learning_forecast` (release, day, the P50, P85 and P95 ends of the current forecast, scope, done items, due
date), `learning_event` (item, day, kind, value, whether the day comes from
the tracker; kept in the order of their recording) and `learning_meta` (the day the record began, the day of the last
refresh recorded, the count of the writes of the base and its value at the last copy kept, and from version 2 the
signature of the rule that read the mentions of the descriptions and of the comments of each project; without a new
version, the day of the last refresh of each project a profile follows, and the day each learning source was last read,
under the project of the profile that lists it; and, for each project a profile follows, the projects that the base
held when its selection was last saved, a row each, R67, its last measure as JSON, its day and selection included,
R68, and the day since when it learns alone, `product.md` R39). Version 2, which exists (`1.sqm`): `learning_comment` (item, the instant the tracker gives the comment, text; no
author, and no identifier of the tracker's) and `learning_mention` (item, where it was read, `description` or the
instant of the comment, day, kind, project and number of what is named, sentence). Version 3, which exists (`2.sqm`):
`not_delivered` in `learning_item`, whether the item was closed without being done (`product.md` R12), false until the
next refresh says it, and `corrected_p50` and `corrected_p85` in `learning_forecast` (R64), empty for the days before.
A base of an older version is upgraded when it is opened, in one transaction, and keeps every row; HERMES keeps a copy of
the file just before (R41). Version 4, which exists (`3.sqm`): `learning_prediction` (tracker, project, use, subject, day, what
was said and what happened, as JSON, and the day it was settled; R19; for a suggested value, R29, the use is "ML8", the subject
"<number> <label>" and what happened "applied" or "refused") and `learning_training` (tracker, project, use, instant,
duration, what started it, seed, its report as JSON, failure; R62), whose rows hold any use. An older HERMES does not open a base of a newer version: it leaves the file as it is and records nothing during
its run (R43). Version 5, which exists (`4.sqm`): `learning_texts`
(tracker, project, the day of the training, the numbers of the words that moved, their vectors, what a word starts from on that scale, and the figures with each past case, as JSON; R60), one row for each project,
which each training replaces, about 270 bytes a word: 3 to 5 MB for 2,000 work items, 12 MB at most as measured. A copy never holds these rows (R42), and writing them asks for no copy. A migration to come
must empty this table in the copy that it keeps of the file (R41). Planned, in the migration of its wave: `learning_answer` (use, item, what was proposed, applied or refused, day), for the answers that are not about a prediction. None is in an
export of `exports-and-sharing.md`. The state durations of `storage.md` R20, limited to 550 days, stay what the current
figures read. The copies are `backups/learning-<day>.db.gz`: the base itself, compressed with gzip, with the version of
its format.

### Interfaces

- `GET /learning` (the right "delivery") and `POST /learning/forget` ("settings and roles", the field `confirm`)
  exist, as do, for "settings and roles": `POST /learning/save` (on an encrypted installation, the fields
  `passphrase` and `again`), `POST /learning/restore` (the field `copy`, a day or a day and a number),
  `POST /learning/restore/file` (the file `file`), `GET /learning/restore`, `POST /learning/restore/open` (the
  field `passphrase`), `POST /learning/restore/confirm` (the field `confirm`) and
  `POST /learning/restore/give-up`, and `POST /learning/switch` (R1: `on`, `yes` or anything else, and `from`, the page to come
  back to). `POST /learning/train` is planned. With the packs, which are not built (R59), would come `POST /learning/packs/download`,
  `POST /learning/packs/file` (the file `file`) and `POST /learning/packs/remove` (the field `confirm`), each with the
  field `pack`.
- `GET /learning/training` (the right "delivery") exists, as do, for "settings and roles", `POST
  /learning/training/selection` (R67: `shown`, the identifier of each project with a box; `teaches`, those ticked;
  `tracker`, the hosts whose box is ticked, and `was`, those whose box was; `reach`) and `POST
  /learning/training/contributions` (R68, without a field).
- `GET /load` (the new right `load.read`, which no existing role gets by itself).
- `GET /categorisation/suggestions`, the page "Suggested values", which takes `tick`, a label, with the name of its tracker before it when
  there are several, whose work items it ticks; and `POST /categorisation/suggestions`, its answers (R29, R47), under
  the rights of `/categorisation`: `suggestion`, "<number> <label>", as many times as there are boxes ticked, with the name of the
  tracker before the number when there are several, and `answer`, `applied` or `refused`; or, from a row of "Categorise", `refuse`,
  one such name, with `back`. It redirects (303) to the page it was sent from, or to what a dry run holds. The "Apply" of a row is the field `suggested`
  of `POST /categorisation/<number>`.
- `GET /milestones/<title>` ("delivery", `forecast.md` R35) exists, and takes `by`, a day (R48), or `due`, a day, and
  `without`, the number of a work item, as many times as there are some to take out (R49): a read.
- `GET /work-items/similar` ("delivery"), the page "Look for similar work" (R30, R31), which takes `title`, else `item`, the name of a work item, else
  `request`, the number of a request, for who may read the links; `tracker`, as many times as the filter keeps some; and `state`, "open" or "closed". A shared view does not open it. `POST /work-items/similar` (the right to write the work
  items): `item`, twice, two work items of one tracker, the later one first; `answer`, "link", "refuse" (of a same title that HERMES says) or "back"; `from`, "item" or "categorisation", with the
  filters of that page in `back`: it redirects (303) there, else to the search that `back` asks for, of which it reads these keys alone, or to that of the first one. "Link" between two trackers is
  `POST /product/same-work` (`product.md` § Interfaces), with `from`, "similar", and the same `back`.
- The other proposals use the existing `POST /links` and `POST /to-do/initiatives`.
- The profile: the `learning` object (§ Settings).

### Traceability

The first twenty rows exist; the others are planned, but for the packs (R58, R59), which are not built.

| Req. | Code | Tests |
|------|------|-------|
| R1 (the switch), R2, R11 to R13, R16, R18, R19, R27, R62 (the additions), R36 and R38 (the key `enabled`) | `ScopeGrowth.kt`, `PastReleases.kt`, `Selection.kt`, `Learning.sq`, `3.sqm`, `LearningStore.kt`, `app/Record.kt`, `Additions.kt`, `LearningSwitch.kt`, `OriginPanel.kt`, `ReleasePages.kt`, `ReleasePage.kt`, `TrainingPage.kt`, `LearningPage.kt`, `SettingsPage.kt`, `Profile.kt`, `Tips.kt`, `Features.kt` | `ScopeGrowthTest.kt`, `AdditionsParityTest.kt`, `PastReleasesTest.kt`, `LearningBaseTest.kt`, `LearnedAdditionsTest.kt`, `ProfileTest.kt`, `SettingsPageTest.kt`, `TipsTest.kt` |
| R20, R14 and R17 to R19 (the time that remains), R11 to R13, R61, R62 (its measure) | `RemainingTime.kt`, `ScopeGrowth.kt`, `CorrectedDates.kt`, `Learning.sq`, `LearningStore.kt`, `app/Record.kt`, `RemainingTimes.kt`, `Additions.kt`, `BacklogEdit.kt`, `BacklogPage.kt`, `TeamFlowPanel.kt`, `ToDoPage.kt`, `ToDoView.kt`, `TrainingPage.kt` | `RemainingTimeTest.kt`, `RemainingParityTest.kt`, `PastBudgetTest.kt`, `LearningBaseTest.kt`, `RemainingTimesTest.kt` |
| R71, R13, R18, R19, R61, R62 and R66 (the word on the closing) | `RemainingTime.kt`, `app/Record.kt`, `RemainingTimes.kt`, `Additions.kt`, `BacklogEdit.kt`, `BacklogPage.kt`, `ProductPage.kt`, `LinksPage.kt`, `ToDoPage.kt`, `ToDoView.kt`, `Features.kt` | `RemainingTimeTest.kt`, `PastBudgetTest.kt`, `NotBeforeTest.kt` |
| R29, R52, R4, R11, R16, R18, R19, R47, R61 to R63 and R66 (the suggested values) | `Suggestions.kt`, `Classifier.kt`, `Resemblance.kt`, `ScopeGrowth.kt`, `app/Record.kt`, `SuggestionsPage.kt`, `CategorisationPage.kt`, `BacklogEdit.kt`, `Additions.kt`, `Features.kt` | `SuggestionsTest.kt`, `SuggestionsParityTest.kt`, `PastBudgetTest.kt`, `SuggestionsPageTest.kt`, `DryRunTest.kt` |
| R64, R65, R10 (the weights of the releases), R15 | `PastReleases.kt`, `CorrectedDates.kt`, `Learning.sq`, `2.sqm`, `LearningStore.kt`, `app/Record.kt`, `OriginPanel.kt`, `ReleasePages.kt`, `ReleasePage.kt`, `MilestonesPage.kt` | `PastReleasesTest.kt`, `CorrectedDatesTest.kt`, `CorrectedDatesPageTest.kt`, `LearningBaseTest.kt` |
| R48 | `CorrectedDates.kt`, `ReleaseQuestions.kt`, `ReleasePages.kt`, `ReleasePage.kt` | `CorrectedDatesTest.kt`, `CorrectedDatesPageTest.kt` |
| R49 | `Scenario.kt`, `ReleaseQuestions.kt`, `ReleasePages.kt`, `ReleasePage.kt` | `ScenarioTest.kt`, `ForecastBudgetTest.kt`, `CorrectedDatesPageTest.kt` |
| R54 | `Readiness.kt`, `MilestonesPage.kt` | `ReadinessTest.kt`, `MilestonesPageTest.kt`, `ProductPagesTest.kt` |
| R66 (the figures of a release), R45 (their error) | `Origin.kt`, `OriginPanel.kt`, `Features.kt` | `OriginTest.kt`, `CorrectedDatesPageTest.kt` |
| R67, R68 (the dates), R36 (the keys `unselected` and `datesReach`) | `Selection.kt`, `CorrectedDates.kt`, `Origin.kt`, `Profile.kt`, `LearningStore.kt`, `app/Record.kt`, `TrainingPage.kt`, `SettingsPage.kt`, `RoleGate.kt`, `Features.kt` | `SelectionTest.kt`, `SelectionPageTest.kt`, `LearningBaseTest.kt`, `ProfileTest.kt`, `SettingsPageTest.kt` |
| R35 (the record, the base and its copies on the page), R8 ("Forget what was learned") | `LearningPage.kt`, `app/Record.kt`, `LearningStore.kt`, `Learning.sq`, `RoleGate.kt`, `ToDoView.kt`, `Main.kt` | `LearningPageTest.kt`, `LearningBaseTest.kt` |
| R43 (a damaged base set aside) | `app/Record.kt`, `LearningStore.kt` | `BackupTest.kt` |
| R44 (the file on request, the restore), R43 ("Restore the copy of <day>") | `SavedBase.kt`, `LearningCopies.kt`, `app/Record.kt`, `LearningPage.kt` | `SavedBaseTest.kt`, `BackupTest.kt`, `LearningPageTest.kt` |
| R42 (the automatic copies), R36 (their two keys) | `core/learning/Copies.kt`, `LearningCopies.kt`, `LearningStore.kt`, `app/Record.kt`, `Store.kt`, `Profile.kt` | `CopyRulesTest.kt`, `LearningCopiesTest.kt`, `BackupTest.kt`, `ProfileTest.kt` |
| R19 (the forecasts of a refresh) | `core/learning/Record.kt`, `LearningStore.kt`, `app/Record.kt`, `Store.kt` | `RecordRulesTest.kt`, `LearningBaseTest.kt`, `RecordTest.kt` |
| R5, R6, R8, R57 (the record of a refresh, the history of the tracker) | `core/learning/Record.kt`, `LearningStore.kt`, `app/Record.kt`, `Store.kt` | `RecordRulesTest.kt`, `LearningBaseTest.kt`, `RecordTest.kt`, `CatchUpTest.kt` |
| R39, R40 (the comments, the mentions), R36 (the key `comments`) | `core/learning/Texts.kt`, `LearningStore.kt`, `Learning.sq`, `1.sqm`, `app/Record.kt`, `Store.kt`, `LearningPage.kt`, `GitLabTracker.kt`, `Profile.kt` | `TextRulesTest.kt`, `LearningBaseTest.kt`, `RecordTest.kt`, `CatchUpTest.kt`, `LearningPageTest.kt`, `ProfileTest.kt` |
| R7 (the learning sources), R8 (a source taken out), R36 (the key `sources`) | `app/Record.kt`, `ProductReader.kt`, `LearningStore.kt`, `Learning.sq`, `LearningPage.kt`, `HeldTracker.kt`, `Profile.kt` | `SourcesTest.kt`, `LearningBaseTest.kt`, `LearningPageTest.kt`, `ProfileTest.kt` |
| R38, R41 (the switch, the file, its copy before an upgrade) | `app/Record.kt`, `Main.kt`, `LearningStore.kt`, `UpgradeCopies.kt` | `RecordTest.kt`, `BackupTest.kt`, `LearningBaseTest.kt`, `UpgradeCopiesTest.kt` |
| R36 (the keys `record` and `excluded`) | `Profile.kt`, `profiles/profile.schema.json` | `ProfileTest.kt`, `ProfileFilesTest.kt` |
| R30, R31 (the similar work, the same title) | `SimilarWork.kt`, `TimeTaken.kt`, `SameWork.kt`, `Suggestions.kt`, `app/SimilarWorkPage.kt`, `SameWorkPages.kt`, `ProductLinks.kt`, `BacklogEdit.kt`, `BacklogPage.kt`, `CategorisationPage.kt`, `LinksPage.kt` | `SimilarWorkTest.kt`, `TimeTakenTest.kt`, `SimilarWorkPageTest.kt`, `RequestLinksTest.kt`, `PastBudgetTest.kt` |
| R3, R4 (the other proposals) | `core/learning/`, `app` (pages) | `LearningSwitchTest.kt` |
| R9, R10 (the work items of other projects) | `storage` (the base), `Examples.kt` | `LearningBaseTest.kt`, `ExamplesTest.kt` |
| R41 to R44 | `storage` (file, copies, restore), `app` (learning page) | `BackupTest.kt` |
| R14 (the texts), R47 (the other proposals) | `Resemblance.kt`, `Answers.kt` | `ResemblanceTest.kt`, `AnswersTest.kt` |
| R50 | `Drift.kt`, `LearningStore.kt` (`timeline`), `app/Moved.kt` | `DriftTest.kt`, `LearningBaseTest.kt`, `MovedTest.kt`, `HistoryReadingTest.kt` |
| R66 (the proposals that compare texts) | `Origin.kt`, `app` (every page with a figure or a proposal) | `OriginTest.kt` |
| R60, R69, R11, R15, R16 and R62 (the training of the texts), R8 and R42 (its vectors) | `AdjustedVectors.kt`, `TrainedTexts.kt`, `Suggestions.kt`, `Learning.sq`, `LearningStore.kt`, `app/Record.kt`, `Additions.kt`, `SuggestionsPage.kt` | `AdjustedParityTest.kt`, `TrainedTextsTest.kt`, `PastBudgetTest.kt`, `LearningBaseTest.kt`, `EncryptedCopiesTest.kt`, `SuggestionsPageTest.kt` |
| R67 and R68 (the other uses) | `Selection.kt`, `Examples.kt`, `TrainingPage.kt`, `Profile.kt` | `SelectionTest.kt`, `SelectionPageTest.kt` |
| R26 | `forecast/TeamFlow.kt`, `TeamFlowPanel.kt` | `TeamFlowTest.kt`, `RemainingTimesTest.kt` |
| R32, R58 | `Resemblance.kt`, `Texts.kt`, `app` (packs) | `ResemblanceTest.kt`, `TextModelTest.kt` |
| R59, R60 (from a pack) | `Packs.kt`, `AdjustedVectors.kt`, `SubjectLabels.kt`, `app` (learning page) | `PacksTest.kt`, `SubjectLabelsTest.kt` |
| R33, R34 | `core/learning/Load.kt`, `RemainingTime.kt`, `app/LoadPage.kt`, `RemainingTimes.kt`, `ToDoView.kt`, `RoleGate.kt`, `Roles.kt`, `Profile.kt` | `LoadRulesTest.kt`, `LoadTest.kt`, `RolesTest.kt`, `LaunchTest.kt`, `ProfileTest.kt` |
| R35 to R37 | `app` (learning page), the profile | `LearningPagesTest.kt`, `ProfileTest.kt`, `GateTest.kt` |

### Decisions and pitfalls

- **The texts of a project teach its words, without any download** (2026-12-30, #222, R60, R69). It amends points 2 and 3, and "Set aside", of decision 0017 and point 3 of 0012, where a dated note says it.
  A good suggestion is one that is right; the figures are for 100 past cases, with the 95 % interval of the gain, the projects drawn again.

  | Good suggestions of 100 | The words | With the training | Gain | Right |
  |---|---|---|---|---|
  | theme, 19 projects, 4,488 cases | 19.4 | 27.4 | +42 % [15; 103] | 84, then 85 % |
  | the same in French | 17.3 | 21.7 | +25 % [5; 117] | 77, then 80 % |
  | the same in English | 20.4 | 30.4 | +49 % [14; 159] | 88 % |
  | **theme, as HERMES serves it**: chosen for each project on its earlier cases, judged on the 2,246 later ones | 21.0 | 27.7 | +32 % [10; 77] | 87 % |
  | type, once more | 39.2 | 41.7 | +7 % [3; 13] | 84 % |
  | theme, by HERMES itself, 16 projects | 19.5 | 27.9 | +43 % [17; 100] | 84 % |
  | type, by HERMES itself, 18 projects | 35.6 | 39.3 | +11 % [2; 23] | 85, then 84 % |

  - *Tried after the opening, and said as such*: the packs were the question of that measure, and a start from nothing was added once its projects had been read. The rule of this table was then written on
    projects of development (5 % more good suggestions, interval above 0, right 80 % of the time), before these figures were read, and the method did not change after. The last two lines are the code of HERMES, run on the same
    projects: they check it, they prove nothing more. The first measure gave the theme from 20.5 to 30.9 by a vote of the 15 closest work items, which HERMES does not do: it keeps one method for every criterion, the classifier.
  - *What it does not say*: of the 6 projects that no earlier measure had read, 4 have cases, 611 in all: 2.5 good themes of 100 against 0.8, which proves nothing (from 0.7 less to 5 more), and right 62 % of the time. Wrong suggestions go from 3.6 to 4.7 of 100, as more are made. A project where it does no better keeps the words: the training served for the theme in 8 projects of 19.
  - *Not in the search* (R30): the links found in French go from 42.5 to 41.1 %.
  - *The 5,000 latest work items* are read, whatever the length of the history. On the 8 of these projects that have 3,000 to 4,900, for 100 cases:

    | Read | Good themes (2,093 cases) | Good types (1,594 cases) |
    |---|---|---|
    | none: the words alone | 21.0 | 29.3 |
    | the 1,000 latest | 23.1 | 32.4 |
    | the 1,000 latest, and those they are linked to | 23.5 | 34.1 |
    | the 2,000 latest | 25.9 | 33.7 |
    | all | 25.8 | 34.6 |

    Little is gained after 2,000, and the linked ones do not make up for the latest. No project of the measure has more than 4,891 work items: nothing is known beyond, so nothing more is read.
  - *What it costs*, on one thread, the judgement included: 8 to 27 s for the 8 projects of 2,000 to 2,700 work items, 88 s for the longest one, 4,891. Projects put together make longer histories: 2 min for 10,178 work items,
    1 min 11 s for 50,000, in 700 MB of memory, which Java gives itself on a machine of 3 GB. The words, which then read them all, took 52 and 72 s before it, and the suggestions 27 and 72 s after it: 3 min 20 s and 3 min 35 s in all.
    Invented texts of 150 words with 4 comments each took more: 61 to 88 s for 2,000 work items on a busy machine, over the 60 s that were hoped for.
  - *What it gives on such a length* is not known. Those put together gained nothing: at 10,178, 106 good types against 104 for 139 cases, and a theme that is not shown, 25 against 31 for 300; at 50,000, no theme either way. Each of these projects has labels
    and words of its own, so this says little of one real project.
  - *When*: the words take seconds and are learned again at each change, once a day above 1,000 work items (R18); the texts take minutes and change little with one work item. A tenth more, or a week, are choices, not measures.
  - *Left out of the page*: the error pass by pass, the scores by subject and the examples found and missed, planned in 2026-12-26 for whoever knows models. Who steers reads one figure with it and one without. "Training in progress"
    goes too, as nobody waits.
  - *What HERMES wrote is left out* (R32), and the gain stays: measured again on two of these projects, 600 cases, 12.7 good themes for 100 by the words and 30.5 with the training, the same vectors to the bit as before, as no work item there holds a text of HERMES.
    Of the comments, only the reminders are its own: a line "Related to <address>" there is a person's, and is read.
  - *Not read yet*: the labels that a key `subjectLabels` would name beside the themes. Every figure here is with the themes alone.
- **The two transformers are withdrawn, with their native runtime** (2026-12-30, #222, R59). The one for French or mixed texts does not beat the small model started from published vectors by the 5 % asked: type +2 % [-3; 9], theme -26 %. The English one
  does **for one use of three: the type, from 55.4 to 59.8 good suggestions of 100, +8 % [2; 20]**. The letter of point 6 of decision 0017 would then have it built. It is not: a native runtime for each system, 0.7 GB of memory, and last bits that may change with
  the processor (R16), for 4 more good types of 100 and in English alone. The owner may reopen it.
- **The missing type and theme are suggested, by the words** (2026-12-30, #222, R29). The rule was written first: right 80 % of the time,
  on 20 % of the work items or more, and better than the most frequent value on the same ones, its interval above 0. It was read once on 15
  public projects by criterion that no earlier measure names, on the last 300 work items of each that a person labelled after
  they were created. A label put earlier the same day counts as not known: this check was added after the projects were opened, and
  tunes nothing. Between brackets, 95 %.
  - *The type*: suggested for 51 % of them [33; 68], right 86 % of the time [81; 89], where the most frequent type was right 66 %: 20 points
    more [8; 34]. *The theme*: for 26 % [13; 40], right 85 % [80; 90], against 65 %: 21 points more [8; 42]. The served share of the
    theme goes under the 20 % asked at the low end of its interval.
  - *In French*, the type brings little: right 77 %, 5 points more than the most frequent one [1; 19], on 7 projects; the theme 79 %, 33
    points more [0; 58], on 6. And 2 projects of 15 were under 70 % for the type. Hence the gate on each project (R11).
  - *Not judged*: the work items that nobody ever labelled, as nobody knows their value.
- **Every criterion of the profile is suggested alike, the priority among them** (2026-12-30, #222, R29, R52): one value for each work item, and each
  criterion passes its own gate on the project. The priority was measured on 6 projects: suggested for 35 % of the work items [1; 67], right
  87 % of the time [48; 88], where the most frequent one was right 82 %. But 466 of the 480 suggestions came from 2 projects; in the 4 others
  it spoke for 2 % of the work items, right 8 times out of 14. So it has no code of its own: a profile that names its labels as a criterion
  gets them suggested, most often nothing. Its measure asked for 200 categorised work items, as the theme; HERMES asks for 100, as nothing
  tells it which criterion is the priority. No other criterion was measured, and before 50 past cases the pages say so.
- **The release is not suggested** (2026-12-30, #222, R52): it would have been for 7 % of the work items [1; 16], right 51 % of the time [7; 68], where
  the release of the work item put last was right 59 %.
- **The boxes start empty, and a value ticks its own by an address** (2026-12-30, #222, R29): a type that is right 86 times out of 100, 77 in
  French, is wrong too often to be ticked before anybody looked. Two presses answer a whole value all the same. The box of "Work items" that selects
  every row needs a script and serves one table; an address works without, as those of the insights that open that page with rows ticked.
- **One method for every criterion, the classifier** (2026-12-30, #222): the text had two, chosen by the replay. The share of a value among the 15
  closest work items does as well for the theme (27 % suggested, 85 % right, 23 points more) and less for the type (48 %, 81 %, 16
  points). One method costs a point of served share on the theme; two would ask the code to know a type from a theme, which a
  profile does not say, and a second replay. Pitfall: the similar items were the method written for the theme before the figures were
  read; the classifier's figures on it were read after.
- **100 categorised work items, 200 for the themes** (2026-12-30, #222): the text had 30. From 30 to 100, the suggestions were no better than
  the most frequent value. From 100 to 200, the type was right 80 % of the time [38; 96], the theme 44 % [0; 50]. Both numbers were read
  on the projects of the measure, not set before.
- **Neither the similar work items nor the probable duplicates are listed** (2026-12-30, #222, R30, R32). At the level "similar", a closeness of 0.40, 21 % of the lines
  were the same work or related [8; 45], where 50 % was asked. From 0.80 on, 64 % of the "probable duplicates"
  were the same work [20; 87], where 80 % was: most of the others were sisters ("export the list as PDF", "export the list as CSV").
  The order itself is good: a known duplicate is among the first 5 for 59 % of the cases, 46 % by a search of the title's words
  (12 points more [9; 17]). The search that a person asks for, without a claim, is built on it.
- **The similar work is a search that a person asks for** (2026-12-30, #222, R30, R31). Its 5 lines held a known duplicate 59 % of the time [51; 66], on 2,369
  duplicates of 21 public projects, against 46 % [38; 53] for a search of the title's words: 12 points more [9; 17]. Two work items that a person
  linked: 45 % against 29 %, 16 points more [13; 19], on 12,294 cases. The page gives these figures, not a chance for each line.
  - *With a title alone*, 50 % [44; 57]: 3 or 4 points more than the search of the words [0; 8], too close to claim that it does better. So the page
    gives another sentence, which does not compare the two. A request brings its subject only, and was not measured: it has that sentence too.
  - *HERMES has no form that creates a work item*: "before you create one" is a title to type. A form of creation would be a new write, to
    specify on its own.
- **"Same title as" is a rule of words, with its count** (2026-12-30, #222, R30): 30 of its pairs were read, 23 were the same work (77 % [61; 90]), 14 of 15 in
  English, 9 of 15 in French. It speaks about once for 200 new work items. That is too few pairs for a level, enough for a line that a person checks, which says these counts.
  Pitfall: only the closest work item is looked at. Taking another one of the same title is another rule, which nobody measured.
- **The texts of the same work in several trackers do not serve here** (2026-12-30, #222): they drop a title that more than 5 work items bear
  (`product.md` R21). A title that many bear is what a duplicate has: with them, the 5 lines held 55 % of the known duplicates instead of 61, both
  read on the whole of each project, and 48 of the 228 same titles were lost.
- **The words are kept, the characters are read when needed** (2026-12-30, #222): comparing the characters of the 100 closest by the words only
  loses nothing that can be measured (58.5 % against 58.8), and the characters of 10,000 work items would weigh ten times their words.
- **A line shares a word that tells something** (2026-12-30, #222, R30): "Export the report" gave five lines that shared "the".
  The share was chosen on 7 public projects, then read on the 21 of the measure, with the list of the words of the grammar: the 5 lines hold
  58.4 % of the known duplicates for a work item and 49.9 % for a title alone, with the rule as without it. Without it, 19 lines in 100 showed a word of
  the grammar, and 31 for a title.
  - *A share alone cannot decide*: under 50 work items, "of" is in too few texts to look common. Hence the list, which knows two languages; for
    another one, only the share serves.
  - *3 in 10 and not 1 in 10*: any share from 1 in 10 to 1 in 2 holds as many duplicates in these projects, of 380 work items or more. At 1 in 10, 8 work
    items of one title among 50 made their own words common, and a person who typed this title was told that nothing was close.
  - *"Same title as" does not have this condition*: its count was measured without it.
- **A word keeps its weight over the whole product** (2026-12-30, #461, R30). The question: from a work item of a small tracker, is the one of a much
  bigger tracker that goes with it among the five closest of that tracker? The rule was written first, and asked for 5 % more. A small tracker was
  drawn from a public repository, 50 times smaller than the other one or of 50 issues at least. On 2,452 cases of 9 organisations, where an issue and one of the
  other repository name each other under different titles, the answer is yes 50.2 % of the time [41.7; 58.2]. With a word weighed by its rarity in its own
  tracker, 1.4 points less [2.1; 0.8]; with the lower of its two weights, 1.4 points less [2.4; 0.1]. Where the other was 40 times bigger or more, 1,808
  cases, 2.1 points less [3.0; 1.1] and 1.0 less [2.0 less; 0.2 more]. No other project was read, as the rule said.
  - *A template that one tracker alone uses* ("as a", "I want") was suspected, on 20 invented pairs. There too, the other weights found no more: 12 and 13 in
    the five of the other tracker, 13 with the weight kept.
  - *By tracker or in all*: between two whole trackers, one 3 times bigger or more (394 cases, 5 organisations), the five closest of the bigger one held it
    44.5 % of the time [37.0; 49.7], the five closest of all 40.9 %, 3.6 points less [4.7; 2.5]. Ten lines in one list held it 46.0 % of the time, more than five
    for each of two trackers, by 1.5 points [0.1; 3.2]. **The ten closest of the bigger one held it 49.7 %** [42.8; 55.4], 5.1 points more than its five [2.6; 7.6].
    So the lines are best spent on the tracker where the other one is looked for: `closestIn` gives as many as asked of one tracker. The number of
    lines was read beside the question, not judged by the rule.
  - *What the lines of another tracker are worth*: all titles together, on 423 cases, the five closest held it 48.8 % of the time [42.2; 54.0], against 29.5 %
    [23.8; 36.9] for a search of the title's words, and the ten closest 53.7 % [47.2; 58.4]. These are pairs that somebody linked, not known duplicates:
    this is not the 59 of the page. **Ten lines are compared with ten**: a search of the title's words held it in its ten first lines 33.0 % of the time [26.3; 41.4], 20.6 points
    less [11.5; 29.2]. The 29.5 is that of five lines, and would flatter the page.
  - *What the page says, and where*: these cases go from the smaller tracker to one 3 times bigger or more, open and closed work items together. So the sentence stands under the search of a
    work item whose requests are listed, without a filter of the state. The other way, from an issue of the bigger tracker, the ten closest of the smaller one held it 65.2 % of the time
    [56.8; 73.0], on 448 cases; the search of the words was not measured there, so the page gives no figure of it. Nor was a title alone, between two trackers.
  - *Its cost*: 50,000 invented texts of some 150 words were read in 31 s and held in 71 MB. The five closest of one tracker took 124 ms, 201 at most; ten for
    each tracker, 142 ms for two (244 at most), 237 for five (398 at most), 395 for ten (459 at most). The search reads 50,000 of them where the memory allows it (`product.md` R77).
- **How long past ones took is a count, never a forecast** (2026-12-30, #461, R30). Five lines or ten say what happened to them; nobody measured that the one asked about
  takes as long, so the sentence says "no forecast", and what is learned of the time that remains stays where it was measured (R18, R71).
  - *Four in five*, the shortest time that holds them: one that took years, or that was closed on the day, says nothing of the others. Pitfall: the rounded bounds may hold one more, so
    they are counted again; else "4 of these 5" would be false.
  - *Three at least*: of two, "most" means nothing.
- **"Link" says "related" and nothing else** (2026-12-30, #461, R30): of a pair of two trackers it is what is true the most often, and it asks for no choice. The same work, a move and a block change what HERMES counts;
  they keep the page where each is read before it is chosen.
- **What is linked already keeps its line** (2026-12-30, #461, R30): taken out, it would leave its place to a worse one, and a person would wonder why the work item they know is not there.
- **What HERMES wrote is never compared** (2026-12-30, #461, R32). On invented work items, the request that goes with one was hidden by
  others that shared "blocking" and "Request": the words of the table that HERMES writes in both. This needs no measure of its worth: a
  text that the tool writes says nothing of the work. It costs 1 s for 50,000 descriptions that all hold a table and a steering block, beside
  the 6 s that preparing these texts takes.
  - *Left out before the hidden comments*, which are the markers: without them the table would look like a text of the team.
  - *The default markers always count*, beside those of the profile: a tracker may hold what another profile, or an older one, wrote. Markers of
    one's own that a profile no longer names are not known any more.
- **An answer about two work items of one tracker stands with those of the product** (2026-12-30, #222): the table `proposal_answer` had the place, so no
  migration. `answersOf` leaves them out: "Product" and the insight K3 are about two trackers.
- **The blocker read in a mention is withdrawn** (2026-12-30, #222, R51, ML13): of 10,570 mentions between two open work items, in 24 public projects, 21 of
  GitHub and 3 of GitLab, 5 were followed by a declared blocker, where one project alone needed 20 to be judged. No rule can be told right or
  wrong on that. The mentions stay in the base (R40), and the form of a work item declares its blockers by hand (`backlog.md` R13).
- **The work item that looks finished is withdrawn** (2026-12-30, #222, R53, ML15): after a last comment that announced the end, 21 % were closed
  within 14 days [17; 25], on 5,654 cases of 19 projects, where 80 % was asked. After the last child was closed: 21 % [15; 28], on 52 cases; after
  the last blocker: 24 % [19; 38], on 62; only 3 and 2 projects could judge, where 5 were asked. Waiting for longer without news, as R53 said it, gave
  1 right out of 18.
- **A work item that got a suggestion proves nothing** (2026-12-30, #222, R47): it is no past case, applied, refused or without answer. Leaving out the
  applied ones alone would keep those that HERMES got wrong, and it would look worse as it is used; keeping them all, it would be
  proven right by what it said itself. They move the level, which has to follow the answers.
- **An answer is read on the work item, not on the button** (2026-12-30, #222, R47): a suggestion followed in the tracker, or by the list of the
  row, was followed all the same, and an "Apply" that the dry run holds or that fails was not. Only "Not this" leaves no trace on the work item, so
  it is recorded at once.
- **A large project trains its suggested values once a day** (2026-12-30, #461, R18, R29): each refresh that changed one work item had HERMES learn them
  all again, 52 s of background at 10,000 work items and 72 s at 50,000, while what more work items bring levels off at 2,000. The words are now
  counted over 5,000, and the training waits for the next day or a tenth more. Set aside: the same pace below 1,000 work items, where a
  person who fills the first criterion waits for its suggestions and the training takes 8 s at most.
- **The training of the suggested values is a job of its own** (2026-12-30, #222, R18): it takes tens of seconds on a large project, most of it for the
  themes. In the same job, the button that turns learning on would have waited for it.
- **Known limits of the replay** (2026-12-30, #222): the rarity of a term and the lines of a form are read once over all the work items, those that
  came after a past case included, and a work item whose label was changed is read with the label it has now. The public figures
  were measured without the first; what it changes was not measured.
- **The learned weights are not shared by the trackers of a product** (2026-12-30, #222, `product.md` R40): the text asked for common weights beside
  those of the tracker. It was not measured, and each tracker has its own labels.
- **One sign of the unusual list is kept, and four uses are withdrawn** (2026-12-30, #221; R23 to R25, R28 and R55). The rules
  were written before the measures: a reason had to be right more often than the same words without it, by projects drawn again,
  and to say what no page says. 180 public projects were read, 43 to choose and 137 to judge.
  - *A week outside the usual number* (R28): the pace that drops is K10 of `insights.md`, where its figures are. A pace that
    rises passed too, right 71 times of 100 for 40 without the sign, over 1,035 signs. Nobody has anything to do about it.
  - *Additions above the P95 of R27* (R28): 17 days of 9,952. Against the usual weeks of the release itself, the end came after
    its median date 21 times of 100 with the sign and 44 without: the sign says the contrary of what it was to say.
  - *Closed without the states that 95 % go through* (R28): 7 projects of 40 have such a state. Of what was closed without it, 3 of
    129 were reopened, for 8 of 853.
  - *A due date before the P10* (R28): on 20 releases of 20, K4 of `insights.md` says it already. That of a work item rested on a chance
    that is withdrawn (R22).
  - *A stay unusually long, an end that recedes* (R28): both are said where they are (`forecast.md` R23, R50). Together in one list, they
    would be 6.6 stays on a day in the median project, for 0.2 new ones a week.
  - *A weight, a criterion, a blocker, a work item that looks finished* (R28): the first goes with R25, the last two with R51 and R53. The
    criterion is a proposal, and stays beside the field that it fills (R29).
  - *The progress by effort* (R23): on 802 releases of 52 projects, the progress by count is 29.0 points away from the share of the time
    that went by. Weighed by what remains, it is 27.6 points away, 4.8 % nearer [0.8; 7.5] for a bar of 5 %; no better for certain than an open work item that
    always counts 0.6, 27.8.
  - *The detected topics* (R55): 14 public projects declare links and themes. In the 6 where 5 work items ever wait, no theme holds 5 of
    others. With one work item in place of 5, 7 projects would name a theme: these are chains that K1 says.
- **No work item is said to hold a release back** (2026-12-30, #220; R70 withdrawn, and with it the stake, the suggested
  order, R56, and a reason of R55). The rule was written first: the trials had to beat the best simple rule by 5
  points, and to be right half of the time; the simple rule, to beat chance by 10 points and to be right as often.
  - *What was measured*: 50 public projects that gave no constant, out of the 52 of the entry "The corrected dates read where
    the release stands", 686 releases, every 14 days, when 6 work items or more were open. Each trial drew the time that
    remains of each one from a closing curve (R20), here learned on the work items of the releases. Between brackets, 95 %.
  - *The first one named was among the last quarter closed* 32.5 times out of 100 [29.1; 36.9]. The oldest open one: 32.6; the
    first that entered the release: 32.3; one drawn at random: 26.0. Trials against the oldest: 0.0 points [-3.5; 3.2]. For
    the first three: 36.6, 35.9, 35.6 and 31.8.
  - *Why*: a work item is less and less likely to be closed as it ages, so the trials name the oldest one, 74 times out of
    100. And the share misled: said to be the last in 40 to 50 % of the trials, a work item was the last 15 times out of 100 [5; 23].
  - *The oldest one is not named either*: 6.6 points above chance [2.0; 12.2], and wrong two times out of three.
  - *Not judged*: the blockers, as no public project of the set gives its links, hence neither the trials that follow them nor
    the work item that blocks the most. The places of R70 showed no gain on 16 other projects, 6.4 points behind the
    oldest [-15.5; 4.2]: the curve starts at the creation, so it counts the wait for a place already.
- **The chance that a work item is closed by a day is not shown** (2026-12-30, #220, R22). The rule, written first, asked
  every band of 10 points to be within 10 points of what happened, one vote a release, for 14, 30, 60 and 90 days ahead.
  - The best curve, learned on the work items of the releases, said 70 % where 80 % were closed [76; 83]; that of R20, 86 % [82; 91].
    Six bands out of ten were off by more than 10 points, always too low.
  - Its squared gap was lower than that of the corrected chance of the release, by 12.8 % [1.3; 22.7], and than that of the past
    share of the project, by 20.3 % [13.8; 26.9]: better than both, and still wrong in what it says.
  - With one vote for each work item open on a day, as for R20, it said 70 % where 70 % were closed [64; 75], and every band
    was within 7 points. That vote had been written as information: a rule is not changed once its figures are known. It
    can be judged again, by a rule written first, on projects that this question has not read.
  - The number of work items done by the due date, as a range, was not judged, and nothing gives it any more.
- **The chance of being late said R65 again** (2026-12-30, R22): 100 % less the corrected chance. The insight on a
  release that holds too much reads R65 (`insights.md` K4).
- **The releases to close are said in one place** (2026-12-30, #220, R54): the page "Releases", where the form is. Nothing said it
  before: a release bore the chip "done" there, its own page says "Nothing remains to do in this release.", and neither the
  insights nor the tips speak of it. Set aside: "To do", which the text asked for and which holds work items, not releases; an
  insight, whose answers and weight a fact with one button does not need; and "done" as `forecast.md` R1 says it, which counts
  near-final states and would close a release over open work items.
- **The time that remains is in calendar days, and stops at two events** (2026-12-30, #220, R20): the text had it in working days, until
  a near-final state, a chosen one and the closing. Calendar days are what was measured. "Until a near-final state" was not measured:
  only leaving the current state, 27 % better than the best simple count, and the closing were, and a figure that was not
  measured is not shown (R11). For most work items, the state before a near-final one says it already.
- **The closing has one curve for all the states, said only when it is near** (2026-12-30, R20): a curve by state brought no proven gain
  (2.6 % further, 95 % interval from 4.2 % closer to 7.3 % further). For a first day within 60 days, the second day held 83 % of
  the time on public projects, hence "about 8 in 10"; no sentence was judged beyond.
- **The best of three simple counts is the method to beat** (2026-12-30, R11, R20): the median of the state, which the page of
  work items showed, is easy to beat: the loss of the curve is 65 % lower than its own, and 27 % lower than that of the best
  count. "What the open ones still took" is the strongest from 30 stays on, and "always more than
  180 days" under it. Beating the median alone would have passed a curve that a count equals.
- **One vote for each work item open on a day** (2026-12-30, R20): a page lists the work items that are open, so the long stays, which are
  open on many days, count as often as they are read. The interval draws the work items again, not the cases.
- **What was said is judged on its second day, moved or not** (2026-12-30, R19): settled as soon as a work item moves, the first
  predictions known would all be fast ones, and the days would look better than they are.
- **A work item closed without being done counts** (2026-12-30, R20): nobody knows on the day that it will be refused, and leaving it out
  would make every stay look longer. The other figures of the base go on without them.
- **Not the shared survival curve** (2026-12-30, R20): that of SKOHscripts/wip takes stays with a duration, an end and a weight. The
  measured one starts to see a stay from the age it had 730 days ago, and adds public stays at each age. HERMES counts by age
  itself, in 30 lines. To move to wip the day Kairos needs it.
- **The stays of the project alone** (2026-12-30, R10, R20): the states of two projects are not named alike, and pooling them by rank was
  not measured. Hence no reach in "What the models learn from".
- **No chance to leave a state within 7 days** (2026-12-30, #221, R26). On 28 public projects, 142,110 cases, the curve of R20 read at 7 days came
  7 % closer to what happened than the share of the work items that left the state within 7 days in the past [0.5; 14], and in 24 of them.
  But its figure does not hold: where it said 49 %, 63 % left. On 7 new projects it did worse than that share, because of one of 66 cases.
  Set aside too: that share as a sentence, which says the same of a work item that came today and of one that has waited for a month, and
  said 69 % where 95 % left in that small project. With it goes the key `stuckDays`, never read.
- **No sentence for the state of a work item opened again with its label** (2026-12-30, R20): its day of entry is that before the
  closing, and its age would count the days it was closed.

- **A learned figure shows before it is measured here** (2026-12-30, #220), when its method was measured on public projects
  that gave it none of its constants, and it says where it was measured (R11). A project with few releases would otherwise
  wait months for the figure it needs most, while the measure of 26 projects says more than its own few cases; it is what
  `insights.md` R8 does already (decision 0020). From 50 cases and 10 releases on, the project's own measure decides alone, and can refuse.
- **The additions read the open work items alone** (2026-12-30, #220): neither the age of the release, nor what is done, nor
  what entered lately made the range better on the public projects. The other projects of the base were not measured, so
  they are not read, whatever the selection of R67 says. The work items that were already closed when they entered count
  (9 % of them), as nobody can tell them from the others on the day.
- **The current method of R27 is the share that past releases gained** (2026-12-30, #220), and not the growth of `forecast.md`
  R30: without a start date, that growth missed by 182 work items a release, where "nothing will be added" missed by 18.
  To beat it would have proven nothing.
- **50 cases do not judge a figure of a release, without 10 releases** (2026-12-30, #220): a long release is replayed every
  14 days, so that one alone may give 50 cases. Of 49 public projects that reach 50 cases, 10 do so with 4 releases at most,
  and their verdict would change with the next release. Until the tenth, the measure of the public projects stands.
- **A prediction is settled when the milestone is closed** (2026-12-30, #220), and not when 90 % of the release is done: until
  then, work can still be added to it. A release without a milestone settles none.
- **The verdict and the range serve from memory** (2026-12-30, #220): the training follows the replay, which each start does
  again. "Training" reads the base, so that it can say when, and what started it. "Train now" has no button: it would
  change nothing that a refresh does not.
- **One row for any use** (2026-12-30, #220): what a page said, what happened and what a training measured are JSON texts, as
  the uses to come say other things; a column for each would ask for a migration by use.
- **The switch writes the key only when learning is on** (2026-12-30, #220): a WALL-E older than the key refuses it, so a profile
  that was turned off is the one it was.
- **A saved selection serves at once** (2026-12-30, #220): the replay of the base does not depend on it, so that the
  page can show what a change does to the dates of the open releases, which a restart would hide. It is the one part of
  the profile that waits for no restart, from "Settings" too, with the switch of learning since the same day (R1). A page of the releases never reads a past without its
  selection: `Past` holds both.
- **The score of a project** (2026-12-30, #220) is the loss that chose the factors of the corrected dates (#255), on
  every case of a release and not on the middle of its life alone: one case a release would leave most installations
  without an answer. A release has one vote, as its cases say nearly the same. The cases before the first release of
  the other project are left out, since they would bring every gap closer to 0; so the 15 releases are counted on what
  is left.
- **The interval is shared between the projects compared** (2026-12-30, #220): each with its own 95 %, ten projects that
  change nothing would have "helps" or "harms" said of one of them by chance in about four measures out of ten, and a
  person would clear a box for nothing. Shared, it is one measure in twenty at most, for an interval about half as
  wide again.
- **A correction keeps 100 misses, not all** (2026-12-30, #220): the past holds one correction for each delivered release, and
  each held the misses of every release before it. The memory grew with the square of the releases: 333 MB for 1,100, and
  HERMES would have stopped near 2,200. A chance is a whole percentage, so the miss that each percentage of the past did not exceed says
  the same (`PastBudgetTest.kt::holdsThePastOfTwoThousandReleases`).
- **The result of a measure is in `learning_meta`** (2026-12-30, #220), one JSON text for each project that learns,
  replaced by the next: a table would ask for a migration, for one row that nothing else reads. A project taken out of
  the base deletes them all, as they name it.
- **A lone project has no box** (2026-12-30, #220): the box would say that it can stop learning from itself, and nobody
  else learns from it.
- **The box of a tracker works without script** (2026-12-30, #220): the form says whether it was ticked, and only a
  change of it moves the boxes of its projects.
- **No "Changed on <day>: from the next training."** (2026-12-30, #220, R67; the text had it from the first model on): no use that
  is trained reads another project, so that a change of the selection has nothing to wait for. To write again with the first
  that does.
- **What a trained use does without** (2026-12-30, #220), read against what was built:
  - *The drift of a model* (R46) compared the relative error since the training with that of the replay. No use has both: the
    additions (R27) are no date, the time that remains (R20) gives no relative error, as those that are still there have
    no real time yet (R45), and the corrected dates (R64) have no training, so nothing to compare with and nothing to train
    again. R13 tells on the last 50 real predictions that a range no longer holds, and each refresh trains again. With it go
    the examples that age: R20 reads 730 days, and no more.
  - *The ranges adjusted on the replay* (R13): those of R27 and R20 are read on past gaps and past stays, and held 83 %
    of the cases for the first on projects that had no part in its constants.
  - *"from <day>" and "Learning… (<n> of <m>)"* (R18): a training follows each refresh and takes some seconds, but for that of
    the suggested values, and "Training" says that the first one is running.
  - *The keys* `replay`, `margin`, `seed` and `minimumExamples` (R11, R16): nobody could say what to put there, and the figures
    below are what one would need to. `driftFactor` and `ageingDays` go with R46.
  - *The predictions settled, in the usual error* (R45): the replay takes in each release once it is delivered, so that they
    would count twice.
  - *The record of a training that was stopped* (R62): it starts again at the next refresh, and gives nothing to read.
  - *The scope growth in the panel* (R66): it is no figure of a release, and the page says how it is counted beside it.
- **What waits for the texts is #222's** (2026-12-30, #220): the work items of other projects (R10, R69), "Training in progress" (R61),
  "Over time", and what R14, R62 and R66 say of a proposal that compares texts. Only the suggested values train for more than
  some seconds (44 to 69 s on a busy machine), no page waits for them, and a list of the projects learned from would always say "this project".
- **The gate keeps its 5 %, its 50 cases and its 70 %** (2026-12-30, #220, R11). It was replayed as HERMES uses it, on public
  projects that gave the method no constant (to leave a state, each project with the public curve that the others give): it decides on what had ended before, and what it shows is judged on what comes
  next, the following releases for R27 (49 projects, 723 releases), the next 26 weeks for R20 (15 projects to leave a state,
  47 until the closing). The loss is that of § Measures; under 0 is better; between brackets, 95 %, the projects drawn again.

  | In % of the loss | R27 | R20, to leave a state | R20, until the closing |
  |---|---|---|---|
  | the learned figure everywhere, against the current one | -14.4 [-19.0; -9.7] | -41.2 [-55.4; -19.3] | -17.0 [-22.1; -12.0] |
  | the gate, against the current one everywhere | -13.9 [-18.6; -8.9] | -38.7 [-54.8; -13.4] | -15.7 [-20.8; -10.8] |
  | the gate, against the learned figure everywhere | +0.6 [0.1; 1.3] | +4.2 [0.2; 10.5] | +1.6 [0.1; 3.8] |
  | refusals after which the current figure was the better one | 19 % of 32 | 26 % of 88 | 39 % of 175 |
  | a margin of 0 %, against the gate as it is | -0.14 [-0.32; 0.00] | -0.41 [-0.91; -0.001] | -0.23 [-0.59; 0.12] |
  | a margin of 2 % | -0.11 [-0.25; 0.00] | -0.03 [-0.19; 0.10] | -0.24 [-0.54; -0.002] |
  | a margin of 20 % | +1.7 [0.4; 3.1] | +0.3 [-1.6; 2.5] | +4.1 [2.2; 6.2] |
  | a range that held 80 % | +1.0 [0.1; 2.0] | -0.6 [-2.0; 0.1] | +0.9 [0.1; 2.0] |

  - **The gate costs a little there**: after a refusal, the current figure did better next in 19 to
    39 % of the cases only. These are the projects on which both methods were proven; it is kept for a project that is not like them, which such projects cannot measure.
  - **The margin stays at 5 %, against the letter of the rule** written before the run: a value changes when another has its
    whole interval under 0 on one use and is surely worse on none. 0 % and 2 % pass, each on one use, by two thousandths of a
    percent at most, among 27 comparisons that the rule did not allow for, and it does not say which of the two to take. What
    they would bring is under half a percent.
  - A margin of 10 %, 20 or 100 cases, a range that held 0 or 60 %: no sure difference on any use.
- **Three thresholds are choices, not measures** (2026-12-30, #220):
  - *30 settled predictions of the last 50, and the band of 70 to 90 %* (R13). Three projects only have the 40 releases that a judgement
    asks for: marked 5 times and not marked 16 times, the word cannot be judged yet. By count alone, a range that truly holds
    80 % would be marked by mistake 11 times in 100 with 30 predictions, 5 with 50.
  - *15 delivered releases to measure what a project brings* (R68).
  - *7 days without a new work item before a release is said to be ready to close* (R54), a due date that has passed doing as well.
- **The owner's three answers** (2026-12-24, decision 0012): one base per installation with every project; every
  steering figure that can profit; a small text model shipped, offline.
- **Approved by the owner on 2026-12-24**, with the recommended answers of the questions that were open: a learning
  source is a project, 50 at most, not a whole group; the record and the backups ship in the next minor version,
  before the cutover (#218); the right decides alone who sees a line of the load; the waves come in the order of the
  status line, the record first; closing a work item becomes an action of HERMES, specified on its own (#224), and
  R53 links to the tracker until then; the record is on by default for every installation; one copy a day, kept 7
  days and 4 weeks. The text model, the one question left then, was chosen the same day (below). The action exists
  since 2026-12-27 (`backlog.md` R22); R53, which was to propose it, is withdrawn since 2026-12-30.
- **By words first, one model adjusted on the installation, others on request** (owner, 2026-12-26, decision 0017).
  The static model of decision 0014 (2026-12-24, `static-similarity-mrl-multilingual-v1`, in the package) was
  measured on seven public trackers, four in French and three in English: alone it finds a linked issue in its first
  3 answers for 36 % of the issues, against 48 % by words and characters, and adds nothing measurable to them. A
  small static model adjusted on the links of the tracker reaches 50 % with them, as a transformer does (51 %),
  without its native runtime. The figures, their intervals and what was set aside are in the decision.
- **The subject labels are read, the other labels are not** (owner, 2026-12-26: titles, descriptions, comments and
  labels, above all those that say a subject, which point at the part of the code that is touched). Measured the same
  day on the same trackers: the subject labels, as a score of their own, bring 3 points on the links without any
  model, and in the training they help the model find the subject of a work item that has none (69 % against 64 % by
  the words). All the labels together do worse than the subjects alone: "bug" or "to review" say nothing of what an
  item is about. The profile therefore names the subjects, HERMES does not guess them.
- **The model is judged use by use** (2026-12-26): with the subject labels already read, the trained model passes the
  margin of R11 on the links for three trackers out of seven, and on the subject for the five that have subject
  labels. A single verdict would have hidden one or the other.
- **The running training has a page of its own, as a synchronisation has** (2026-12-26, `dependencies.md` R42): a short
  page that loads itself again every two seconds. The page "Training" never does: it is long, and a page that moves
  under its reader loses their place, and a screen reader starts it again.
- **The record of the trainings holds no text** (2026-12-26): it is in the copies, unlike the model, since past
  scores cannot be computed again, and it stays readable by whoever reads the page.
- **HERMES reads no code** (2026-12-26): a subject label is its only sign of the part of the code touched. Reading the
  files that the merge requests change would say it better, and would be a new reading of the tracker: left out of
  this spec.
- **No weight is learned for the mix** (2026-12-26): weights learned on the links of a tracker help on five of the
  seven, but drop one from 36 % to 19 %, and those learned on the other trackers do worse on average than equal ones.
- **A refused proposal does not push texts apart yet** (2026-12-26): no refusal exists to measure it on. It counts in
  the measure of its use (R47); R60 learns from links alone.
- **The source record of a model ships with HERMES** (owner, 2026-12-24, R58): the page of a publisher may change or
  disappear, and what HERMES uses must stay named, dated and readable from the package. Decision 0017 keeps it for each
  pack, so that it is read before the download. The SHA-256 of the record
  is also what refuses a file that was swapped.
- **The data stays on the machine** (owner, 2026-12-24, confirming R3): no request but the readings of the
  connectors. "The model never downloaded by an installation", said the same day, is reopened by decision 0017 for a
  download that a person asks for, and that carries nothing of the installation (R59). The base is a file in a
  directory that only its user reads (`storage.md` R14); whoever copies the data directory copies it, readable unless
  the installation is encrypted (`encryption.md`, asked by the owner the same day).
- **The closed work items of a project are training material, all of them** (owner, 2026-12-24): the base holds them
  from the first record, however old, and reads their history from the tracker before that of the open ones, since
  they are the resolved cases every model learns from (R57). The cache already holds them: a refresh reads the
  whole project (`storage.md`, § Decisions and pitfalls). Rejected: recording only what happens from the first
  record on, which would leave a model nothing to learn from for months.
- **The owner's refinements** (2026-12-24, decision 0013): the comments are read; HERMES proposes links, blockers, a
  release, a priority and the labels of the criteria; the end of a release and of a work item is given as dates
  and as actions to carry out, not as due dates to write; the drift is followed for the forecasts and for the
  models; the base is recorded from now on, copied every day and saved to a file on request; the order of work
  follows the topics the person chose and those HERMES detects (these withdrawn on 2026-12-30, R55).
- **One spec for the base, the rules and the uses** (2026-12-24): decision 0008 named `forecast-ml.md`; the
  forecasts are here with the other uses, so that the base and the rules are written once. Rejected: one spec by
  use, which would repeat R1 to R19 or leave them without an owner.
- **The record is on by default, learning is not** (2026-12-24): the owner asked that nothing be lost, and a record
  that waits for someone to turn it on loses the history of exactly those who discover learning later. It shows
  nothing, sends nothing and changes no output (R1); the settings and the learning page say what it holds. R1 lost
  "records nothing" on that day. Rejected: recording only once learning is on.
- **The base in its own file** (2026-12-24): the cache can be rebuilt by a refresh, the base cannot. Apart, a
  rebuilt cache loses nothing, a damaged base stops no page, and a copy holds the base alone. Rejected: tables in
  `hermes.db`, as the first draft said.
- **A copy holds what cannot be computed again** (2026-12-24): the vectors and the models are rebuilt by a training;
  leaving them out keeps eleven copies within three times the base.
- **A restore replaces and never merges** (2026-12-24): merging two bases would be the pooling between
  installations that decision 0012 rejected. The file exists for a damaged disk and a new machine.
- **Comments without their authors; a deleted comment leaves the base** (2026-12-24): what a figure needs of a
  comment is its text and its day. Keeping the author would open the door to a figure by person (R34), and keeping
  what its author deleted would make the base say more than the tracker does.
- **HERMES writes no text** (2026-12-24): the text model compares; every reason shown is a count over the history
  or a sentence quoted from a work item, which a reader can check. A model that writes would be far larger than a
  pack, could not be proven by replay, and decision 0012 rejected the external ones.
- **The topics the person chose are the initiatives of "To do"** (2026-12-24): they exist, ranked and weighted
  (`work-queues.md` R12 to R16). A second list of priority themes would say the same thing twice.
- **The suggested order has no gate and is never the default** (2026-12-24, withdrawn on 2026-12-30 with R56): no reality
  says what the right order was. It was to add one key, the stake, to the readable order of `work-queues.md`.
- **Two drifts, and the slip** (2026-12-24): the drift of a forecast is a steering signal, the drift of a model (withdrawn on
  2026-12-30 with R46) a warning on a figure; `forecast.md` already calls "slip" the days from the due date to the forecast.
- **Proposals reuse the actions of the pages** (2026-12-24): a criterion, a link, a priority, a release, a workflow
  state, the closing of a milestone and an initiative already have their form and their guards, as the closing of a
  work item does since 2026-12-27 (`backlog.md` R22, #224). "Add as blocker", the one new action, is withdrawn since 2026-12-30 with R51.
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
- **R33 changed: one ordinary stay for each open work item, cut by the window, not the days it stays open** (2026-12-30, #223): the text
  had "the learned work that remains", which, read word for word, adds up the days that each work item stays open. Read so, 87 to 89
  people in 100 are above capacity as soon as they have two work items (two draws on the 15 public projects), and 99 in 100 with five;
  one ordinary stay each gives 46 and 65. Most of the work items wait, and the older one is, the longer R20 says it stays. A mark that everybody bears helps nobody to choose. The age is left out for that reason. Set aside too: to divide
  by the work items that somebody usually has at once, which compares people and says that 50 work items of one person fit; and the
  work items that the project closes for each person, which is a throughput. The work of a started one is
  counted whole, as nobody knows what is done of it. To judge on the first real use; what is missing to measure it is the
  history of the assignees of public projects.
- **A refused curve gives way to the count, not to an empty page** (2026-12-30, #223, R33): the gate of R20 refuses a curve that is not
  clearly better than a simple count, and a simple count is enough to say whether the work fits. Set aside: the table of the median and
  the 85 % day by state, which left the sum to the reader; and the stays that are over alone, which say "it fits" too often (§ The load by
  person gives the figures). Under 20 past stays nothing is drawn.
- **What could wait, with its number** (2026-12-30, #223, R33): the page would otherwise name a problem and leave the person to
  look for the way out. The work items that no release holds come first, as nobody is promised them.
- **The right is in the administrator's preset, in no role that exists** (2026-12-30, #223, R34): `roles-permissions.md` says why.
- **Other projects weigh half, below the minimum only** (2026-12-24): a project with enough history of its own is
  not diluted by the others. The 0.5 and the minimum of 300 (decision 0008) are starting values, to measure on the
  reference base by replay, with the first use that reads the work items of another project (#222).
- **Learning sources are read, never shown** (2026-12-24): pooling "every project" is worth little when the
  installation follows one project; sources let it learn from the neighbouring ones without steering them.
- **The base keeps everything** (2026-12-24): the 550 days of `storage.md` R20 suit the current medians; learning
  needs the long history, and "Forget what was learned" is the way out (R8).
- **The load has no gate of its own** (2026-12-24): it is computed from a gated use, and a second gate would need an outcome
  that reality never gives.
- **Exports and shared pages unchanged** (2026-12-24): their content is frozen by the conformance fixtures, and a
  figure that has not proven itself should not leave the application.
- **Thresholds are starting values** (2026-12-24): 60 % of 5 comparable items, 0.8 of
  right suggestions, 70 to 90 % of reliability and the 5 % margin (replayed on 2026-12-30, above), the 5
  working days a week of a receding end, the 85 % of the wait of a finished item: each is measured on the reference
  base before its wave ships, and the measured value is recorded here. The 0.6 and 0.9 of resemblance written the same
  day are withdrawn (2026-12-26): by words, almost no linked pair reaches 0.6; with one of the models measured, every
  pair drawn at random passes it. The levels then set for each method, "similar" and "probable duplicate", are withdrawn
  too (2026-12-30): neither was right often enough (#222), R30 and R31 ask for none, and nothing else reads them since
  R51, R53 and R72 are withdrawn.

- **The record of a refresh, built first** (#218, 2026-12-24). What must not be decided again:
  - *The state and the blocked state are recorded as the profile reads them on the day*, beside the raw label
    events: a profile whose workflow states change later does not rewrite what the base saw. The cache follows the
    same two readings (`storage.md` R19), and the base calls the same function, `holding`.
  - *A closing bears the tracker's day*, the one event whose real day a refresh knows; every other event bears the
    day of the refresh until the history of the tracker replaces it (R6). A closed work item gets its closing at
    first sight too, so that every closed work item of the base has one, whenever it entered.
  - *No event at first sight otherwise*: inventing "entered" events dated the day of the first refresh would give
    every old work item a false stay. The first reading of R57 brings the real days.
  - *The record is a parameter of the refresh*, never a listener nor a global: `refreshCache` cannot be called
    without saying which record it feeds, `null` included, so a new page that refreshes cannot forget it silently.
  - *The base opens once, at start*, and a base that does not open is not retried during the run: the error output
    says so once, and R43 sets a damaged base aside.
  - *`learning.enabled` waits for the first learned wave* (#220): a key that changes nothing is not accepted, so
    the refusal of "learning on, record off" (R38) is tested with it.
  - *An excluded path is compared as written*, on the tracker of the profile: the base names a project as the
    profile that recorded it did.
  - *The record of the base fails alone*: `Record.refreshed` catches what the base throws; a refresh never fails,
    and never rolls the cache back, for the base (R41).
  - *The start says that HERMES records* (R38): a tool that begins to keep a history says so, and where, before any
    page exists to show it. A demo, whose trackers are synthetic, records nothing.
  - *SQLDelight's SQLite dialect has no upsert*: the base inserts a new work item and updates a known one whose
    content changed, so the day it entered the base stays.

- **The history of the tracker, read second** (#218, 2026-12-24). What must not be decided again:
  - *The history stops at the last refresh that listed the work item*, to the second: what came after is left to
    the next refresh, which shows it by comparison. Without that line, a label added between a refresh and the
    reading would be recorded twice, once by the history and once by the next refresh. The price: such a change
    bears the day of a refresh, as every change after the first reading does.
  - *Two clocks meet on that line*: the instant of a refresh is the machine's, the time of an event the
    tracker's. A machine whose clock is off by some seconds may record twice, or miss, a change made within those
    seconds of a refresh. Reading the tracker's own clock on each answer would close it; it waits for a need.
  - *A history asked before a refresh is not recorded*: both instants are the machine's there, so the rule is
    exact. The work item waits, and the next reading, asked after that refresh, records it whole.
  - *A history that gives nothing replaces nothing*, family by family (milestone events for the releases, label
    events for the labels, the workflow states and the blocked state): a tracker that kept no history of an old
    work item does not erase what the refreshes saw.
  - *A workflow state of the history is a label event*, one event for each label, where a refresh records the one
    state the profile reads of the work item (`holding`): a work item that bore two workflow labels at once has both
    in its history, and the examples will have to choose (the first wave, #220).
  - *The blocked state comes from the history only for a profile with a blocked label*; a work item blocked by what
    its description declares has no history of it, and keeps the events of the refreshes.
  - *The first reading feeds the base only* (reopened on 2026-12-27, #238): the entry days of the cache come from the
    reading of `storage.md` R25, which feeds both. That one was on request, as figures that move after a refresh without
    anyone asking would not be explained; HERMES now starts it by itself (`storage.md` R30), and the page that shows the
    figures says that it runs, then when it ended.
  - *One work item at a time, two requests each, and a third for the older comments* (R39), as the reading of
    `storage.md` R25 does, for the reason given there ("One work item at a time").
  - *It leaves a fifth of the limit without a word* (2026-12-27, #238): it is no failure, nobody waits for it, and the
    learning page counts what waits. It does not rest until the tracker counts again, as the reading of `storage.md` R32
    does: the next refresh starts it again, and a base that waits a day longer changes nothing on the pages. A learning
    source is known by its own answers only, so each one costs one work item before it stops.
  - *A work item that the tracker no longer has is passed over*, not retried: it would stop every reading at the
    same place. Any other refusal stops the reading: a token refused or a tracker out of reach will refuse the
    next work item too.
  - *The reading belongs to the record*, in a scope it cancels when it closes, and the application closes the record
    before the store and the trackers: a reading never outlives what it reads from, and never writes to a base
    that is closing.
  - *The base's first format changed before any release*: the two columns of the reading joined version 1, which no
    released HERMES ever wrote. From the first release that records, a change of format is a migration.

- **The forecasts of a refresh** (#218, 2026-12-24). What must not be decided again:
  - *The forecast recorded is the one of the pages*: the record calls `releases`, the function of the pages, on the
    cache that the refresh just replaced, and never computes a forecast of its own. A refresh pays the simulation
    of the releases page once more, off the thread of the request.
  - *One forecast a release a day*, the last refresh of the day winning: the drift of R50 counts days, and a day
    with five refreshes must not weigh five times.
  - *The due date of the day is recorded with it* (R19, amended by one clause): a due date that moved is half of a
    drift, and no tracker history gives it back.
  - *A closed release has no forecast*; a release that only work items name counts as open, as the pages read it.

- **The automatic copies** (#218, 2026-12-24). What must not be decided again:
  - *The copies kept are counted in days and weeks that have a copy, not on the calendar* (R42, reworded): with
    calendar days, the first refresh after five weeks away would write one copy and delete every other; and a base
    restarted empty after a failure would lose its good copies within a month. Eleven files at most either way.
  - *A copy that would be deleted at once is not written*: with `backupDays` at 0, only the first copy of a week.
  - *"Changed" is a count of writes kept in the base*, compared with the count at the last copy kept. Rejected: the
    dates of the files, which a restore or a move of the directory rewrites; a fingerprint of the base, which costs
    a full read at each refresh. A copy taken while a write waits bears the count it was taken at, so that the
    write is not forgotten.
  - *The snapshot is SQLite's `VACUUM INTO`*, taken in the turn of the writes: a consistent file without stopping a
    reader, which keeps the version of the format. Rejected: copying the file, which a write may cut in two.
  - *A copy gets its name last*: it is checked as a base, compressed, read back and compared (SHA-256) under
    another name, then renamed in one step. A file named as a copy is always a checked one.
  - *The copy is the whole base today*: the vectors and the models that R42 leaves out do not exist yet, and leave
    the copy when their tables arrive.
  - *The forecasts are counted in the check* (R42, one word added): they are among what cannot be computed again.
  - *One copy at a time, in the background, and none after a refresh that could not be recorded*: a base that just
    failed would only fail again, and say so twice.
  - *No forecast either after a refresh that could not be recorded* (decision 0015, 2026-12-25): the driver that
    encrypts reads the file as soon as a connection opens, so the forecasts of a base that just failed failed too,
    and said so a second time; `RecordTest.kt::aBaseThatFailsStopsNothing` counts one line.
  - *A whole number of the profile can have a maximum*: `backupDays` and `backupWeeks` are the first keys bounded
    above, so `ProfileRule` gained `maximum`, and the schema its keyword.

- **The file on request and the restore** (#227 and #218, 2026-12-25). What must not be decided again:
  - *The base replaced is one more copy of its day, never the copy of the day* (R44, reworded from "kept as the
    automatic copy of the day"): written over the copy of the day, a second restore on the same day, or a restore
    after a base was set aside, would have destroyed the one good copy. Hence the numbers, `-2`, `-3`.
  - *An empty base is not kept*: nothing to lose, and after a damaged base an empty one records; its copy would
    only stand between the administrator and the good ones.
  - *No copy is kept where the profile keeps none*: the next refresh would delete it. The page says so before the
    confirmation, which leaves the time to save the base to a file first.
  - *The base to restore waits beside the base, already in the form of the installation*: the confirmation then
    only renames a file, and the comparison shows what was really read. Rejected: reading the file a second time
    at the confirmation, which would ask again for the passphrase of a file.
  - *One address answers the file*, a form sent with `POST`: a `GET` would be followed by a link from another
    site, and on an encrypted installation the passphrase of the file travels in the form.
  - *The bounds*: a file given of 1 GiB, far above the copy of a base of 100,000 work items (2.2 MB); 8 GiB once
    decompressed, as a compressed file of a few kilobytes can hold far more; 512 MiB for a base in clear given to
    an encrypted installation, which reads it in memory so that nothing of it is written in clear
    (`encryption.md` R13). Known limit: the form that gives a file has one bound for all its fields, so a text
    field sent in place of the file is read in memory up to 1 GiB; the address is the administrator's and
    refuses another site.
  - *A restore is offered only while the record holds a base*: it replaces the base under the record, which a
    HERMES that records nothing does not have. A base that a newer HERMES wrote is therefore not replaced from the
    page.
  - *Restoring is not undone by a button*: the base replaced is a copy, restored as any other.
- **The comments and the mentions** (#218, 2026-12-25). What must not be decided again:
- *One read of the tracker for the backlog and for the base*: the refresh already asked for the 20 last notes of each
    issue to show the last comment (`backlog.md` R19). The connector now answers every comment a person wrote among them
    and the time they start at (`providers.md` R32), and the last comment of the backlog is the last of them. Rejected:
    a second request for the base, which would double the cost of the comments at each refresh.
- *A comment is known by its instant*, as the tracker writes it: the read of the issues gives no identifier of a note,
    and R39 asks for no author. Two comments of one work item written in the same second are kept both, in the tracker's
    order. The planned column "the tracker's identifier of the note" is dropped.
- *The window of a refresh is told by its earliest note*: with 20 notes read, a comment the base holds from that instant
    on and that the read no longer gives was deleted, and leaves; before that instant nothing is known, and the comment
    stays. With fewer than 20 notes, the read is the whole work item. Instants are compared as texts, which orders them
    as long as the tracker writes them in one form, as it does.
- *Known limit, an old comment edited or deleted*: once a comment is older than the 20 last notes of its work item and
    the history was read, no read reaches it again, and the base keeps it as it was. A read of every note of every work
    item at each refresh was rejected for its cost; "Forget what was learned" starts the base again.
- *Known limit, the first 100 discussions*: the read that gives a work item with its comments (`providers.md` R28) gives
    those of its first 100 discussions, and its children with them, which the base does not use. A work item with more
    discussions keeps the first 100 and what the refreshes read since. A read of the notes alone, paged, belongs to the
    connector and comes if a base shows the gap.
- *The tracker is asked for the older comments before the history is recorded*: a refusal then leaves the work item
    waiting for both, where recording the history first would mark it read and lose its older comments for good.
- *The comments are kept in clear in the base*, as the descriptions are: the file is the installation's, in clear or
    encrypted with it (`encryption.md`), and the page that offers to save it says what it holds. The learning page shows
    counts only.
- *Turning the comments off deletes those of the project*, and compacts the file: a setting that says "not read" and
    leaves the texts in the file would mislead whoever turns it off for a reason of confidentiality (R8 does the same
    for an excluded project).
- *A mention of a description bears the day the work item was created when the description is read for the first time*:
    the tracker gives no history of a description, and the day of the refresh would date every old mention of a base on
    the day the record began. A mention that arrives later bears the day of the refresh that shows it.
- *A bare `#<number>` is read as a work item of the project*: the tracker writes merge requests `!<number>` and
    milestones `%<number>`. A number that names no work item is kept all the same: the base cannot know the work items
    of tomorrow, and a use that reads the mentions drops those it cannot resolve.
- *The rule signs itself*: what a text mentions depends on the profile (the request pattern, the projects followed). The
    base keeps the signature of the rule that read each project and reads every text again when it changes, rather than
    leave mentions that the settings no longer explain.
- *The comments of a project are loaded whole at each refresh*, to compare them with what was read, and written only for
    the work items that changed: 10,000 work items with 20 comments of 500 characters are 100 MB of text for the time of
    the transaction. Loading by groups of work items comes if a base shows the need.
- **The learning sources** (#218, 2026-12-25). What must not be decided again:
- *The connector of the tracker, with its token, behind a wrapper that refuses every write*: R7 says that nothing is
    ever written to a source. The record calls reads only, and `HeldTracker`, which the dry run already relies on, holds
    every write of the interface, those added later included: a write to a source cannot be sent by mistake. Rejected: a
    token of its own for the sources, one more secret to give for projects the token already reads.
- *A source is read with the conventions of the project*: its workflow states, its blocked label and the blockers of its
    descriptions are read with the settings of the profile, the only ones there are. A source that works otherwise gives
    its labels, its releases and its texts, and fewer states.
- *"At most once a day" counts the readings that succeeded*: a source the tracker refused is asked again at the next
    refresh, by one request, so that a network cut in the morning does not cost the day.
- *The sources share the 500 work items of the first reading*, after the project: the project is what the pages show,
    and a source of 10,000 work items would otherwise hold the tracker for hours after each refresh.
- *No forecast and no milestone for a source*: the forecasts recorded are those the pages give (R19), and no page shows
    a source. The release of each work item is kept, which is what the learned uses read.
- *The learning page names the sources*, which R7 said appear on no page: its last sentence asks that an unreadable
    source be named there, and a list that shows only the failures would not say that the others are read. R7 now says
    "no page but the learning page".
- *A source is remembered by the profile that lists it*, under the project of that profile, and a project that a profile
    refreshes is marked as followed: taking a source out of one profile deletes nothing that another profile of the
    installation still lists or follows. Known limit: a base recorded before this version has no mark for the project of
    another profile until that profile refreshes once; listing such a project as a source and taking it out before then
    would take it out of the base.
- *A source over the bound of the connector* (10,000 work items) is refused whole, and named: reading a part of a
    project would give examples chosen by their number.
- **A damaged base** (#218, 2026-12-24). What must not be decided again:
  - *Set aside means renamed, never deleted*, and HERMES restores nothing by itself: which copy is the right one is
    the administrator's call.
  - *A base of a newer HERMES is not damaged*: setting it aside would start an empty base beside a sound one, after
    a downgrade. It stays, and the run records nothing.
  - *No copy is deleted while a base set aside waits* (R43, one clause added): the base that replaces it starts
    empty, and its daily copies would push the good ones out within a month.
  - *The check at start is SQLite's `quick_check`*: 0.27 s on a base of 100,000 work items and a million events
    (308 MB), measured with SQLite on 2026-12-24; `integrity_check`, 1.0 s on the same base, was left out of the
    start. On that base a snapshot took 0.5 s and its compression 1.9 s, for a copy of 16 MB.
- **Forgetting empties the base, it does not delete its file** (2026-12-25, #218): the record holds the base open
  and goes on recording, so the four tables are emptied in one transaction, what the base says of itself included:
  the day its record began starts again with the next refresh. Only a base that no record holds is deleted as a
  file. Rejected: closing and reopening the record around a deletion, which leaves a moment where a refresh finds no
  base, for the same result.
- **What is deleted leaves the file** (2026-12-25, #218): SQLite keeps deleted rows in its free pages until they are
  reused, and the texts of the work items are what must not stay. The file is written again (`VACUUM`) after
  "Forget what was learned" and after a refresh that took an excluded project out; the tests read the bytes of the
  file. The cost is a full rewrite, in the turn of the writes: seconds on a large base, on two rare actions.
  Rejected: `secure_delete`, which overwrites at every deletion and slows every refresh for those two cases.
- **Forgetting does not stop the reading of the history** (2026-12-27, #238, R8), as it stops the first reading: it also
  corrects the figures of the pages, which are not forgotten. The base passes over the work items it no longer holds.
  Before, only their events were passed over: their comments, texts that people wrote, came back.
- **What the base passes over is given to it again** (2026-12-30, #461, R57). A reading of the history starts as soon as the cache has the
  work items, a moment before the base has them, and its first batch could come back in between: on a tracker read page after page (`storage.md`
  R38), whose waiting work items nothing reads again, that past was lost for good. Set aside: no reading before the refresh is recorded, which
  leaves out a run that was cut between the two and the bases that lack some past already.
- **A base set aside is not forgotten**: HERMES cannot read it, so it cannot say what it would delete, and it may
  be the only trace of a history the administrator wants back. The form says that it stays, and the page names
  the file to delete.
- **The confirmation is a box to tick on the page**, as for a role (`roles-permissions.md`): it names what is
  deleted, counted, where the button is. Rejected: a second page, for a single sentence.
- **Forgetting does not turn the record off**: R38 records unless the profile says otherwise, and one switch is
  enough. The form says so and names the key, so that nobody believes the history stopped.
- **The page reads the delivery right, the form the administrator's**: the figures say no more than the pages of
  the delivery do, and a role that reads them is often the one that asks why a forecast is not learned yet.
- **The start lines are kept for the page**: why a base was set aside or did not open is said once, at the start, on
  an output nobody reads on a desktop. The page shows those lines as they were written, for the run only. What
  the record says later (a refresh that could not be recorded, a learning source that could not be read) goes to
  the error output alone: said again at each refresh, it would pile up on the page, whose table of the sources
  says why one was not read (#218, 2026-12-25: `openStores` kept every line of the run until then).
- **No project line under the title of the page**: the base pools every project of the installation, and the
  line would name one (`application-theme.md` R5).
- **Sizes in units of a thousand**, "kB" and "MB", as file managers show them, written by the page: the theme has
  no component for it.
- **The corrected dates read where the release stands, not its forecast** (2026-12-30, #220, R64). The days that a
  release usually takes came from the P50 of the trials (`28 × (d / 28)^0.2`, the entry of 2026-12-29 below). Read from
  its open work items, its age and what it finished lately, they are closer to what happened, and the P50 adds nothing
  beside these three (0.0 % [-0.9; 0.8]). It has no row of its own and no training: it is the corrected date, for
  everyone.
  - *The constants* come from the 43 projects of the entry below, 609 releases and 9,109 cases, by a linear regression
    with a penalty, frozen before the others were opened. The loss, the cases and the intervals are those of that entry;
    between brackets, 95 %.
  - *Two judgements, on projects that gave no constant.* The first missed one clause of the rule written before, which
    asked that the interval of "the cautious date held" contain 85. That clause gets harder with more releases, so it
    was restated, and other projects were read to judge the same constants: the second one decides, and there was to be
    no third.

  | | First set, 26 projects, 467 releases | **Second set, 26 projects, 335 releases** | Together |
  |---|---|---|---|
  | Loss, against the days read from the forecast | -10.7 % [-16.3; -7.2] | **-11.5 % [-14.9; -8.3]** | -11.1 % [-14.1; -8.6] |
  | Cautious date held, of 100 | 88.6 [85.5; 90.9] | **85.1 [81.1; 87.9]** | 87.1 [84.7; 89.0] |
  | Median date held, of 100 | 55.4 [48.7; 60.0] | **54.6 [47.8; 59.6]** | 55.1 |
  | Loss, no delivered release before | -19.5 % [-35.6; 1.2] | -3.4 % [-17.9; 13.0] | -9.5 % [-21.1; 1.9] |
  | Loss, 1 to 4 | -6.2 % [-13.3; 0.8] | -12.3 % [-16.6; -7.8] | -9.5 % |
  | Loss, 5 to 19 | -12.3 % [-17.6; -6.3] | -16.7 % [-21.5; -12.5] | -14.5 % |
  | Loss, 20 or more | -10.0 % [-25.3; -6.1] | -0.4 % [-2.9; 4.7] | -8.1 % [-15.1; -4.3] |

  - *What it costs.* On the second set, half of the releases are missed by 59 % of the time that remained or less, for
    65 % before, but 85 % of them by 166 % or less, for 133 % before: the usual error is smaller, and the large ones are
    larger. The cautious date is at 157 days in the median, for 166.
  - *A project without a delivered release* is where it is weak: on the two sets, its median date held 37 % of the time
    [28; 47] and its cautious one 74 % [65; 82], for 53 and 78 before. It comes too early there, and the page says so
    (R64). It is the first case of every new user, so that a later measure should start with it.
  - *Nothing is learned on the spot* (R21, withdrawn): a model trained on the releases of the project added nothing to
    these constants, on the 43 projects, each judged by what the others teach. It was not judged on the two sets.
  - *Not measured*: a start date, as a milestone of GitHub has none, so that every age above is that of the first entry;
    the due date, as GitHub gives the one of today and not that of the day (R19 records it from now on); a product
    release.
  - *A longer forecast may now have an earlier corrected date*, and a corrected median may come before the current P50:
    the pace of the team is no longer read, and what the release finished lately says it better. What stays proven is
    that one work item more never ends a release earlier (R49).
  - *"What if" follows the open work items*: without half of its work, a release of up to 81 of them comes about a fifth
    earlier, as the past ones of that size did, and in proportion above 81. Read from the forecast, it came an eighth
    earlier under 8 weeks, and in proportion above. It is what happened to smaller releases, not what a team would do
    once relieved of half of its work, and "Where this comes from" says so.
  - *Without a date of the trials there is still no corrected date*: such days were left out of the measure.
  - *The projects of the first set*: asciidoctor/asciidoctor, astral-sh/ruff, bagisto/bagisto, binarywang/WxJava,
    cachethq/cachet, chartjs/Chart.js, chatwoot/chatwoot, coder/code-server, dragonflydb/dragonfly, gofiber/fiber,
    gohugoio/hugo, google/guava, h5bp/html5-boilerplate, icsharpcode/ILSpy, mamoe/mirai, meilisearch/meilisearch,
    meta/astryx, nicolargo/glances, OpenRA/OpenRA, protocolbuffers/protobuf, radareorg/radare2, raysan5/raylib,
    scrapy/scrapy, signalapp/Signal-iOS, vapor/vapor, YiiGuxing/TranslationPlugin. *Of the second*: aseprite/aseprite,
    bevyengine/bevy, davatorium/rofi, detekt/detekt, DioxusLabs/dioxus, dompdf/dompdf, firefly-iii/firefly-iii,
    HandBrake/HandBrake, harness/harness, hashicorp/vagrant, ktorio/ktor,
    MaterialDesignInXAML/MaterialDesignInXamlToolkit, mitmproxy/mitmproxy, mybatis/mybatis-3, netdata/netdata,
    opal/opal, openai/openai-agents-python, ossrs/srs, prettier/prettier, Radarr/Radarr, Ranchero-Software/NetNewsWire,
    ReactiveCocoa/ReactiveCocoa, ReactiveX/RxJava, refinedev/refine, socketio/socket.io, standard/standard. They are the
    second and the third repository that the rule of the entry below finds in each language and each size.
- **Corrected dates, and learning on releases** (decision 0018, 2026-12-26). Traps met while measuring:
  - *A release judged once, at the middle of its life*, tells the model where the end is: the age and the time that
    remains are then the same number. The cases are taken every 14 days, and a release weighs one.
  - *The past of the other projects has a date too*: reading all of it, as if it were known, makes a young project
    look better served than it will be. Only the releases that ended before the day count.
  - *The P85 is corrected from the P50*, not from the current P85: one distribution of misses gives the P50, the P85
    and the chance, so that they never contradict each other. A factor of its own for the P85 scores the same (85
    against 86 out of 100).
  - *One place more, usual additions*: the model does not read the places, and its past ends already hold the
    additions; both scenarios of R49 are withdrawn.
- **The public releases, and what a forecast counts for, are measured** (2026-12-29, #220). _Changed on 2026-12-30:
  where the release stands is read in place of its forecast, with public misses of its own (the entry "The corrected
  dates read where the release stands", above). The weights and the rest hold._ The owner asked that the measure choose
  the factors, in place of 1.8 and 5.0 (decision 0018), then of 2.3 and 10 (the same morning). What was compared, in
  that order: 2.3 and 10; two constants measured on all the projects; the same after `(d / 28)^e`; a second variable
  (open items, share done, releases already delivered, weeks of history); the past of the project from its first
  release, beside public ones that weigh 1 to 20 in all; and both. One replaces a simpler one only when the sum of its
  two losses is lower with a 95 % interval that excludes 0, and when it holds what it says.
  - *The cases* are those of § The past of the releases, one vote a release, each project judged by what the others
    teach, alone in its base. *The loss* is the quantile loss of the P50 and of the P85 on the logarithm of the time that
    remains; the intervals draw the projects again, 2,000 times.
  - *The projects.* 17 read on 2026-12-27: eclipse-vertx/vert.x, element-hq/element-android, ipython/ipython,
    JabRef/jabref, jupyterlab/jupyterlab, jupyter/notebook, micrometer-metrics/micrometer, minetest/minetest,
    nextcloud/android, nocodb/nocodb, OpenRefine/OpenRefine, openzfs/zfs, pallets/flask, pallets/werkzeug, square/okhttp,
    thunderbird/thunderbird-android, YunoHost/issues. 26 read on 2026-12-29, by a rule written before: on GitHub, by
    language (JavaScript, TypeScript, Python, Java, Kotlin, Go, Rust, C, C++, C#, PHP, Ruby, Swift), the repository with
    the most stars, neither archived nor a fork, in each of two sizes, 1,000 to 2,999 and 3,000 to 10,000 issues, that has
    5 closed milestones of 8 issues or more, 90 % of them closed; never two of one owner. 17 of them join the first ones:
    alacritty/alacritty, ankidroid/Anki-Android, apple/container, bitcoin/bitcoin, briannesbitt/Carbon,
    commaai/openpilot, composer/composer, modelcontextprotocol/servers, NationalSecurityAgency/ghidra, open-ani/animeko,
    pbatard/rufus, react/create-react-app, sharkdp/bat, syncthing/syncthing, toeverything/AFFiNE, unclecode/crawl4ai,
    utmapp/UTM. The third whose name has the lowest SHA-256 was **set aside**, and opened once, after the choice:
    alibaba/arthas, AvaloniaUI/Avalonia, jekyll/jekyll, jquery/jquery, juanfont/headscale,
    NickeManarin/ScreenToGif, nlohmann/json, obsproject/obs-studio, railsadminteam/rails_admin.

  | | P50 held, % | P85 held, % | Loss, P50 + P85 | Median of the cautious date |
  |---|---|---|---|---|
  | **Fewer than 5 releases before, 34 projects, 185 releases** | | | | |
  | 2.3 and 10 | 48 [39; 58] | 79 [73; 85] | 0.621 + 0.355 | 140 days |
  | Measured constants, 3.6 and 16.5 | 56 [47; 66] | 88 [83; 92] | 0.633 + 0.351 | 234 days |
  | By the length of the forecast | 54 [44; 64] | 87 [81; 91] | 0.567 + 0.327 | 194 days |
  | Constants, own past from the first release | 54 [46; 62] | 87 [83; 91] | 0.578 + 0.350 | 233 days |
  | **Both, what HERMES does** | 53 [45; 61] | 86 [81; 90] | **0.519 + 0.329** | 173 days |
  | **5 releases or more, 27 projects, 382 releases** | | | | |
  | Their own past alone, as before | 43 [37; 48] | 76 [71; 81] | 0.556 + 0.353 | 120 days |
  | **What HERMES does** | 46 [41; 51] | 83 [79; 87] | **0.508 + 0.303** | 140 days |
  | **Set aside, fewer than 5, 9 projects, 45 releases** | | | | |
  | 2.3 and 10 | 32 [22; 42] | 74 [64; 83] | 0.612 + 0.366 | 140 days |
  | Measured constants | 46 [35; 56] | 85 [77; 93] | 0.560 + 0.344 | 231 days |
  | **What HERMES does** | 41 [31; 50] | 81 [73; 89] | 0.570 + 0.346 | 203 days |
  | **Set aside, 5 or more, 7 projects, 27 releases** | | | | |
  | Their own past alone, as before | 38 [11; 55] | 71 [47; 87] | 0.662 + 0.424 | 180 days |
  | **What HERMES does** | 37 [13; 57] | 73 [53; 87] | **0.606 + 0.342** | 187 days |

  - *What it proves.* On the 34 projects, the length of the forecast lowers the loss of the constants by 0.090 [0.030;
    0.152], and the past of the project from its first release by 0.046 [0.018; 0.074] more. With 5 releases or more,
    both together lower the loss of the project's own past by 0.095 [0.039; 0.175]; the public releases without the
    length, by 0.054 [0.014; 0.114], and with 10 releases or more by 0.029 [-0.001; 0.070], which is not certain. These
    figures were taken before the guard above 8 weeks, which changes the loss by 0.003 at most.
  - *What the projects set aside say.* They confirm it with 5 releases or more, -0.138 [-0.327; -0.024], and over all
    their cases against what HERMES did before, -0.092 [-0.173; -0.023]. **Under 5 releases they do not tell** it from the
    measured constants, +0.012 [-0.057; 0.073], nor from 2.3 and 10, -0.063 [-0.177; 0.030]. The rule written before
    opening them kept the choice unless they said it was worse; nothing was tuned after.
  - *Two constants were set aside*: they repair the promise, not the precision, and land a long forecast far away (a P50
    over 8 weeks held 92 % of the time, its cautious date at 1,755 days).
  - *Weeks of history as a second variable*: -0.032 [-0.072; 0.010], not certain. The age of a release looked better
    with 5 releases or more (0.772 in place of 0.814) and not under 5 (0.869 in place of 0.848), and the page does not
    have it as the replay reads it. To measure again with more projects.
  - *Weight of the public releases*: 5, the bound of decision 0019. 3 does not do better for certain, -0.007 [-0.022;
    0.009], and 20 does worse, +0.028 [0.005; 0.051].
  - *Above 8 weeks a forecast counts in proportion*: this guard costs nothing (0.001 [-0.011; 0.015] under 5 releases),
    and without it a project without a past would see a corrected median before its P50 from 9 weeks on.
  - *The other projects of the base first, the public ones up to 5*: with 3 projects drawn at random as the others, this
    lowers the loss of the rule of before by 0.105 [0.020; 0.186] under 5 releases. Public releases alone would do as well
    there, +0.044 [-0.008; 0.110] for the others: strangers bring nothing more, and only an installation can say what
    neighbours bring (decision 0019 measured it on products).
  - *What it changes for a project*: a short forecast is moved much further. Without a past, one of 1 week has its
    cautious date at 163 days in place of 70: on public projects, under 5 releases, these 70 days held 66 % of the time,
    and what HERMES gives now, 159 days in the median, 86 %. A project whose five releases all took the same share of
    their forecast sees a later cautious date than with its past alone, until it has more.
- **What the past of the base brought before that** (17 public trackers, 315 releases and 5,147 cases, the first 20
  releases set aside, the correction being the past of the base alone from 20 releases on): the P50 holds 43 % [39; 48]
  in place of 21 %, the P85 76 % [73; 80] in place of 28 %, and the median gap between the P50 and the real end goes from
  81 % to 74 % of the time that remained. Decision 0018 had 86 % for the P85, on 11 trackers. **This gap is not
  explained**: its scripts were not kept, and the trackers are not the same ones.
- **What the corrected chance is worth** (same trackers, before the public releases counted; the mean squared gap
  between the chance and what happened, lower is better). On dates nobody moved, the creation of a milestone plus 60 to
  365 days, 1,196 chances: 0.186 for the current chance, 0.171 for the plain share of the past releases that held,
  **0.120 for the corrected one**; said 16, 51 and 89 %, held 15, 57 and 90 %. On fixed horizons of 14 to 365 days from
  the forecast, 2,093 chances: 0.338, 0.161 and 0.171. There it halves the error of the current chance, but the plain
  share stays slightly better, by 0.010 [0.003; 0.018].
- **A project has a corrected chance from its first release** (2026-12-29, the 34 projects, horizons of 14 to 365 days,
  one forecast a release). With 1 to 4 releases before, 910 chances: 0.156 in place of 0.171 for the plain share of the
  public releases, -0.014 [-0.027; -0.002]; said 21, 52 and 83 %, held 7, 42 and 83 %. Without any, 273 chances: no
  better than that share, +0.008 [-0.008; 0.025]; said 19, 52 and 80 %, held 30, 75 and 93 %. So none is given then,
  even when the base holds 20 releases of other projects, where one was given before.
- **What a chance was worth is read on as many days, not on the due date** (2026-12-29): R65 said "held their date", but
  the due date that a past release bears today is not the one it had on the day of the forecast (R15), and teams move
  them. A release that ended within as many days answers the same question with days that the base knows.
- **A release never corrects itself** (2026-12-29): once 90 % of its items are done it is a delivered release, while it
  is still open. Its own misses would then judge the forecast they come from.
- **The current dates stay the first row, and the answer reads the corrected ones** (2026-12-30, R48, R64): the corrected
  dates are the better answer, and R64 keeps the current ones in their place, unchanged. A sentence over both rows gives the
  answer without moving a figure. Set aside: the corrected row first, which changes what people read every day; and the
  three kinds in one table of dates by kind, seven columns that a phone cannot hold.
- **How the figures are computed is folded in their card** (2026-12-30): five sentences on the throughput, the costs and the
  trials stood between the figures and the rest of the page, and "Where this comes from" says most of it for each figure.
  The dates at 50, 85 and 95 % stay visible, as they are figures.
- **The corrected figures have a row of their own** (2026-12-29): R64 put the current ones "under Before correction",
  which would have moved figures that people read every day. Each corrected figure is named "corrected" instead. In the
  list, a column more would not hold on a screen: the corrected date is under the cautious one.
- **The others weigh 5 in all, the product included** (decision 0019, 2026-12-26): `minimumReleases` and the weight of 0.5
  are withdrawn. The level of the product, between the tracker and the others, comes with `product.md` R37.
- **The replay is not stored** (2026-12-29): it is computed from the base in the background, and a table of cases would
  have to say from what it was computed. Measured the same day on invented projects: 0.8 s for 60 releases among 5,800
  work items, 2.7 s among 21,800. To revisit if a base takes minutes.
- **The past of the project, when it has none, comes before "fewer than 10 past cases"** in what a figure
  does not know (R66, 2026-12-29): such a project always has fewer than 10, and the first thing to know is that nothing
  of it was read.
- **A duration has no resemblance** (2026-12-27, #277): the design gave each stay of the curve of R20 the weight of its
  resemblance, against R20 and decision 0018. The decision wins: on public trackers the closest texts made the error
  worse (0.045 to 0.052, against 0.045 by age alone). A stay counts by its project and its workflow state.
- **A scenario reads the end that the page reads first** (2026-12-30, R49): the text had it read the learned end (R21,
  since withdrawn), which asked for a training and 20 past releases, and many installations would have had neither. The
  corrected dates exist for everyone whose project is recorded, and the trials for the others. One kind at a time:
  corrected dates beside the chance of the trials would say "after the due date" and "95 %" of one release.
- **A box ticked takes a work item out** (2026-12-30, R49): the text had the person untick what leaves. The change is in the
  address, so that a scenario works without script and can be sent, and a form sends the boxes that are ticked: with all of
  them ticked, a release of 700 work items would go past the 8,192 characters that the server reads of an address. Set
  aside: a form that posts, which a reader and a shared view may not send.
- **"Last time" is the last recorded day before the last one** (2026-12-30, R50). HERMES reads the tracker when it runs, so
  that day is about the last visit, without a store of visits, which would say who came and when. The address can ask for
  last Friday or a week ago. Set aside: "yesterday", which is the last time of whoever comes every day.
- **An upgrade is no drift, by a number in `learning_meta`** (2026-12-30, R50), which reopens the edge case written with
  R64 ("the drift will hold a jump on the day of the upgrade"): 1.3.0 dated a release otherwise, and the first morning after
  the upgrade would have said that every release moved. 1.4.0 counts as 1.5.0 does but notes no day, so what it recorded is
  compared with none either: a few days lost, rather than a day guessed. The line says since when HERMES can compare, which
  holds for both. No migration: a column would say of each old forecast what one day says
  of all. What a person changes, the holidays or the projects to learn from, does move the dates, and is told.
- **5 working days** (2026-12-30, R50): under a week, a cautious date moves with each work item that is closed. A slow slip
  does not show from one day to the next: "a week ago" and the drift of the release are there for it. A due date passed
  or held again is told whatever the days, as it changes the answer.
- **Recedes in calendar days, moved in working days** (2026-12-30, R50): the measure took 28 calendar days in 28 days. In
  working days, one day off between the two dates made a release that stands still lose its sentence. How far a date moved is
  said in working days, as every slip.
- **4 weeks, without a key** (2026-12-30, R50): what the mark is worth was measured over 4 weeks, and would be said of
  another length without having been. The key `driftWeeks`, never read, is withdrawn.
- **One pair of dates and no drawing** (2026-12-30, R50): the text asked for the corrected and the current dates, and for a
  drawing on "Releases". The page of the release reads one of them first, five weeks are a table of five lines, and a
  second pair would give two answers to one question.
- **The due date is above the table** (2026-12-30, #221, R50): on a phone, the table had to be scrolled sideways to see it, and it was the
  same on most lines. A column that only repeats is a sentence.
- **The mark is not called a sign** (2026-12-30, R50): it is what happened, with what became of others. The rule set before the
  measure has the figure given; what weakens it is in § Measures.
- **The questions are asked of the page of the release** (2026-12-30, R48, R49), and not of an address of their own as
  planned: `/milestones/<title>/what-if` is, in a product of several trackers, the page of the release "what-if" of the
  tracker "<title>". The rights are then those of the page, without a line more.
- **A share by week is a difference of chances** (2026-12-30, R48), each rounded down as R65 says. Shares rounded one by one
  would not add up to 100 %, and their sum would contradict the chance above them by a point or two.
- **26 bars at most** (2026-12-30, R48): half a year, week by week, on a screen of 1280 px with the value over each bar. The
  cautious date of a release without much past is often further, and a bar then holds 2 weeks or 3. On a phone, over 10
  bars, their values are in the table alone.
- **No share without a delivered release of the project** (2026-12-30, R48): the shares add up to a chance, and that of
  public projects alone was measured no better than a plain share (R65, below). The three dates stay, as those of R64 do.
- **Neither R48 nor R49 adds a figure to "Where this comes from"** (2026-12-30, R66): they read the corrected dates and
  chance, whose method, data and record the panel gives already.
- **Unselected is not excluded** (2026-12-26). `excluded` takes a project out of the base and deletes its
  history (R8); `unselected` only stops it from teaching the others. One key for both would make a trial of the
  selection destroy a history that cannot be read again.
- **The selection is a list of what is left out** (2026-12-26): a project that arrives with a new tracker
  takes part without a visit to the page, and is marked "new" so that the administrator sees it.
- **No day is given to what waits for a work item or for a request** (2026-12-30, #282; R71 withdrawn, and R72 with it;
  replaces "The workable day passes the same gate as the other uses", of 2026-12-26). Each rule was written before its
  measure. Between brackets, 95 %, the projects drawn again.
  - *For a work item, what was measured*: 357 links "blocked by", "depends on" and their like, whose day is known, on 25
    public projects; 177 work items of 22 of them, each seen once a week while it waited, 3,216 cases. The range was that
    of the last blocker, from the curve of R20 at the age of each, multiplied without trials.
  - *It has nearly nothing to say*: a first day within 60 days, the rule of R20, in 12 % of the cases [0; 34], where 20 %
    was asked, each project weighing the same. That is 35 cases, 22 of them in one project: too few to tell how often the
    days hold, or whether they beat a count. All 35 had a single blocker, for which the range repeats what its own form
    says; several blockers together, which it was written for, never had one. After 180 days, 40 % of the cases still
    waited [20; 60].
  - *The count of the past waits is not written either*, those that go on counted as `forecast.md` R23 counts a stay: the
    middle of the past waits was long enough for 33 % of the new ones [12; 53] in 4 groups of projects (those with fewer
    than 5 such work items make one group), and for 34 % [20; 47] in 9 with the links whose day is less sure, where 40 to 60 %
    was asked. The waits last longer than those before them say.
  - *For a request, what was measured*: "of those that were still open at that age, half are closed within n more days, 9
    in 10 within m", from the creation, those that go on counted. The issues of public projects stood for the requests of
    another team. The method was chosen on 25 projects and judged once on 52 others. The day of 9 in 10 held 67 % of the
    time [54; 78], on the 16 that had one; 85 to 95 % was asked. That of half held 41 % [38; 44], on 49; 40 to 60 % was
    asked.
  - *No number of past requests is enough*: with 100 or more still open at that age, 9 in 10 held 55 % on the 25
    projects. The latest 200 or 500 requests alone, which a connector would read, gave 73 and 70 % on the 52.
  - *Nor is it the weight of old habits*: on the 25 projects, 65 % with what was seen over the last 365 days and 58 %
    over 730, then 70 and 59 % without the days on which a project closed more than 5 % of its open issues, 5 at least.
    Only 2 to 4 of the 25 had a day of 9 in 10.
  - *The day of half alone is not shown*: it held, but a person who plans on it is wrong one time in two, and is not told
    by how much.
  - *What would reopen it*: an installation whose requests close at a regular pace. The creation and closing days of its
    requests are read once, outside HERMES, and replayed on 50 past ones or more: the day of 9 in 10 must hold 85 to 95 %
    of the time, that of half 40 to 60 %. Public projects need not be measured again.
  - *What it does not say*: a blocker may be lifted by a near-final state, and a request resolved before it is closed;
    GitHub has neither. Real waits may be shorter than those measured.
  - *Not built, as nothing that stays reads them*: the list of the requests of a project, their days and their states,
    and with them the links from a work item to the open requests (R72), which would need this list for itself alone.
- **A proposal does not prove itself right** (2026-12-26): a label applied from a suggestion agrees with it
  by construction. Counted with the others, the reliability would rise with the clicks.

- **The words of a list are not recorded** (2026-12-30, #461, R19, R71): the list of a followed tracker says one beside each of its requests, and opening it would write a line a day for each,
  1,300 of them. So nobody judges them there: what the word is worth comes from the replay on the past of the tracker, and from the pages that say it for one work item.
- **A word, not a day, on what waits for another team** (2026-12-30, #461, R71; completes "No day is given to what waits", above, whose
  figures stand). The owner asked again for an idea of the end, for a tracker with a long history. The rule was written before any figure,
  the constants chosen on 32 development projects, and 52 others opened once.
  - *Still no day*: five methods, the curve of R20 alone, corrected by its past misses, a model of what the work item says, its closest
    precedents, and a draw of the pile. The three that served enough projects held their day of 9 in 10 for 79 to 83 % of
    the cases, where 85 was asked, and were of use for 10 to 15 % of the open work items, where a third was asked. What the work item says
    hardly ranks those of one day better than its age does: which of two is closed within 180 days, 73 times in 100 against 70, on 12
    development projects.
  - *Three other words do not stand*: "hardly ever", within two years, was right 69 % of the time, "within three months" is said of 3 % of the work
    items, and "not within a year" passes on 15 projects of 52 only.
  - *The gate is that of the tracker alone*: behind it, a word was said at one time or another on 49 of those 55 projects; without it, "not before six
    months" is right under 70 % of the time on 6 projects of 46.
  - *From 500 closings on*, a condition added to the gate as decided: § The word on the closing gives the figures.
  - *The chance beside the count*: what the form gives, "98 in 100 like it", is the chance of this work item, and "right 88 times out of 100" is what
    the word was worth. The two are never one figure.
  - *A due date of a release before that day* gets no sentence: how often it would be right was not measured.
  - *A work item of its own tracker that blocks another* has no word in "To do": it is on the same page, with its own days.

### Open questions

- **A learning source on another tracker** than the one of the profile, with its own address and token: today a source
  is on the tracker of the profile (R7). To specify with the second provider (#46); the selection of R67 already names a
  project by its tracker and its path.

### Impacts on existing specs

To report when a wave is implemented:

- `forecast.md`: done on 2026-12-29 for the corrected dates and chance next to R12 and R34 (R64, R65) and for where the
  figures of a release come from (R66); the learned figures next to R12, R13, R30 and R34; the estimator behind an
  interface and the Monte Carlo accepting durations by item (the constraints of decision 0008). Done on 2026-12-30 for R24 there, and
  in `backlog.md` R8 and `work-queues.md` R27 and R33: the time that remains of a work item (R20). Done the same day in `backlog.md` R2 and
  R8, `product.md` R26 and `work-queues.md` R27 and R28: before when it will probably not be closed (R71).
- `storage.md`: the second database file, its copies and its restore; the events recorded at a refresh and at a
  backfill.
- `providers.md`: R32 answers every comment a person wrote among the notes it reads, where it answers the latest
  one today; the older comments are read in the background (R28).
- `roles-permissions.md`: done for `/learning`, `/learning/training`, `/learning/training/selection`,
  `/learning/training/contributions` and `/learning/switch`; the right `load.read`, the addresses `/load` and
  the new ones of § Interfaces, the inventory tests.
- `settings.md`: the `learning` object and the sentences of its keys, `subjectLabels` included; done on 2026-12-30 for
  the selection and the switch of learning, which serve at once, and for the page "Training" as a second place that saves keys of the profile
  (R67).
- `categorisation.md`, `links.md`, `backlog.md`: the proposals. Done on 2026-12-30 in `backlog.md` R15 and R17 for the releases to close (R54), and
  in `categorisation.md` R10 and R11 and `product.md` R40 for the suggested values (R29); and in `backlog.md` R1 and R8, `categorisation.md` R10,
  `links.md` R3, `product.md` R23 and `dry-run.md` R11 for the similar work and the same title (R30, R31).
- `application-theme.md`: the navigation entries "Learning" and "Load", the page "Training" under "Learning", and its
  drawings.
- `conformance.md`: the outputs frozen with learning off, the record on (R1, R38). The corrected dates change no
  frozen output: they are a figure of their own (R64).
- `build.md`, if the pack is built: its source record in the package, and the release that publishes it (R58, R59, decision 0017).
- `encryption.md`: `packs/`, if it is built, holds public files, left in clear; the adjusted vectors are in the base, encrypted with it.
- `docs/about/`: the user pages of each wave, the first saying what the record holds and how to turn it off.
