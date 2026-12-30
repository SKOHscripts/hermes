# Forecasts corrected by their own past, the origin of every figure, and the projects a model learns from

Status: accepted on 2026-12-26. Issue: #220.

## Context

Phase 8 brings machine learning to the figures and the proposals of HERMES
([0012](0012-machine-learning-across-steering.md), [`machine-learning.md`](../spec/machine-learning.md)). Decision
[0017](0017-resemblance-of-texts.md) measured the texts. On 2026-12-26 the owner asked for the same study of every
other use and of the Monte Carlo forecast HERMES already shows, on one condition: whoever reads a figure or a
suggestion must know where it comes from. The owner then asked for this decision, for corrected dates that show with
learning off, and, since Phase 7 adds trackers, for a way to select those the models learn from.

### What was measured

Public trackers of free software, sixteen for the throughput and eleven for the releases. A **replay**, as R11 asks:
each day is judged with what was known on that day only, the past of the other projects included. A release counts
once, whatever the number of days replayed; between brackets, the 95 % interval.

**The end of a release**, 149 releases, a forecast every 14 days. The cautious date (P85) should hold 85 times out of
100. The gap is the median distance between the P50 and the real end, over the time that remained.

| Method | P50 holds | P85 holds | Gap |
|---|---|---|---|
| The current forecast (`forecast.md` R12) | 23 [18; 29] | **42 [35; 49]** | 56 % [50; 61] |
| The same, corrected by the past releases | 46 [39; 53] | **86 [81; 91]** | 50 % [46; 57] |
| Learned on the releases, without the due date | 49 [42; 56] | 87 [82; 91] | 43 % [34; 48] |
| Learned on the releases, with the due date | 55 [48; 61] | 88 [83; 92] | **35 % [29; 45]** |

**The chance to hold the due date**, 129 releases, of which 41 % held it. The error is the mean squared gap between the
chance and what happened, lower is better.

| Method | Error | Said, then held |
|---|---|---|
| The current chance (`forecast.md` R34) | 0.336 [0.279; 0.398] | 7 → 24, 53 → 46, **93 → 50** |
| How often the past releases held theirs | 0.234 [0.209; 0.263] | 29 → 31, 38 → 48 |
| Read on the corrected dates | 0.224 [0.189; 0.262] | 14 → 25, 51 → 45, **80 → 70** |

_Since 2026-12-30, the insight that a release will be late no longer quotes these thirds, made with the first
correction: its measures are in [`insights.md`](../spec/insights.md) (K4)._

**The other figures.**

| Use | Without learning | Learned |
|---|---|---|
| Time to finish 5 to 40 more items, 6,668 forecasts: the P85 holds | 74 [65; 81] | 83 [77; 88], corrected |
| ML1, closed within 28 days: error | 0.045 by age | 0.043 with labels and comments, 0.045 to 0.052 with the closest texts |
| ML5, additions to a release: mean miss | 4.0 items [3.4; 4.6] | 2.6 items [2.2; 3.2] |
| ML6, effort, four trackers: mean miss, in points of weight | 0.68, 0.92, 0.89, 0.69 | 0.61, 1.08, 0.95, 0.65 |
| ML8, type of an item: right | 62 % by similar items | 71 % by a classifier on the words |
| ML8, subject: right | 60 % by similar items, words alone | 64 % by similar items with the trained model, 66 % by a classifier with it |
| ML9, duplicates found in the first 3, 117 cases | 47 % by words | 52 % with the trained model and the subjects, +5 [+1; +10] |
| ML10, ordinary weeks outside the P5–P95 | 11 %, for 10 % expected | |
| ML14, priority: right, seven trackers | 46 %, the most frequent | 52 % |
| ML15, "looks finished" from the last comment: right | | 45 % to 52 %, for 80 % asked |

With the rule of the specification, a suggestion shown only where the earlier ones were right 80 % of the time:

| Criterion | Similar items | Classifier |
|---|---|---|
| Type, 1,879 items | 32 % served, 78 % right | **61 % served, 83 % right** |
| Subject, 1,473 items | 63 % served, 82 % right | 60 % served, 84 % right |

**What the other trackers bring.** For the dates, the corrected P85 holds, by the number of past releases of the
project:

| Past releases of the project | Its own past alone | With the other projects |
|---|---|---|
| Fewer than 5 | 64 | **77** |
| 5 to 14 | 87 | **93** |
| 15 or more | as good or better, error 0.61 | error 0.64 |

No choice of projects stands out for the dates: those that release at the same pace, those a replay picks, or all of
them give between 82 and 88 out of 100, within the same interval.

For the texts, on seven trackers and 452 work items, the model trained on the project alone finds a known link in its
first 3 answers for 52.9 % of the items. Adding the texts of the other trackers **costs** 1.8 points [0.1; 4.0];
those in the same language alone, 1.4 [-0.3; 3.5]. A project without history gains nothing from the others: -0.2
[-2.5; +1.6] against the published model. Projects of one tracker, which share more, were not measured.

ML4, ML7, ML12, ML13, ML16 and ML17 need the history of the states, the load, the declared blockers or the recorded
forecasts, which public trackers do not give. Only the base of an installation can tell.

### What it says

- **The current dates are too early.** The draw gives the whole throughput of the team to one release and adds nothing
  to it. In the releases measured, the release holds 7 % of the items the team finished over the last six months
  (median), and it still grows after the forecast. Counting the later additions, the P85 holds 59 times out of 100
  instead of 43, on the 169 releases before the first 20 are set aside; counting the share of the team alone, 94
  times. Neither is right: what the past releases really took is.
- **The correction widens the range**: the P85 is 1.6 times the P50 today, and 3.2 times once corrected. The model
  learned on the releases brings it down to 2.5: it is more honest and more precise.
- **One forecast is enough for the model.** Adding the pace of the release itself, or the remaining time of each item,
  changes nothing measurable. On its own, the end drawn from the remaining time of each item misses by 73 % of the
  time that remained, once corrected.
- **The corrected chance no longer promises too much**, but its error is not measurably lower than that of a plain
  past frequency: -0.010 [-0.048; +0.031].
- **The texts serve the texts.** They help the labels, the duplicates and the links; they bring nothing measurable to a
  duration, and the closest items alone make it worse.

## Decision

1. **The dates and the chances of a release are corrected by its past misses.** HERMES replays its own forecast on
   the delivered releases, and reads by how much reality exceeded it. The corrected P50, P85 and chance stand next to
   the current ones, which stay visible. The correction shows **with learning off** too (owner, 2026-12-26): it reads
   days and counts, and no text. Under 5 delivered releases of the project and 20 in all, it uses the factors
   measured here, 1.8 for the P50 and 5.0 for the P85, both applied to the current P50, and says so.
   _Changed on 2026-12-29, twice: 2.3 and 10, then what a measure on 43 public projects chose, as the owner asked. The past
   of the project counts from its first release, beside public releases that weigh 5 in all, and a short forecast is
   corrected more than a long one ([`machine-learning.md`](../spec/machine-learning.md) R10, R64 and its "Decisions and
   pitfalls")._
   _Changed again on 2026-12-30 (#220): the misses are measured against the days that such a release usually takes, read
   from its open work items, its age and what it finished over the last 28 days, and no longer against its P50. On 26
   new public projects, 335 releases, the loss is 11.5 % lower [8.3; 14.9] and the cautious date holds 85 times out of
   100 [81; 88]; 74 [65; 82] for a project without a delivered release, which the page says._
2. **The end of a release is learned on releases, not item by item** (ML2): from the current forecast, the items open
   and known, the age of the release and its due date. The trials by work item stay for what they alone can say,
   which item a release waits for, and never give a date.
   _Withdrawn on 2026-12-30 (#220) as a model that an installation trains: what it was to read is in the corrected dates
   of point 1, with constants measured on public projects, and training them on the spot added nothing, +9.1 % of loss
   [-2.6; 20.8] alone and +2.2 % [-1.1; 5.7] beside 3 other projects
   ([`machine-learning.md`](../spec/machine-learning.md) R21). The trials by work item are withdrawn the same day: on 50
   public projects, the work item they named was among the last ones closed no more often than the oldest open one (R70)._
3. **A classifier joins the similar items for the labels** (ML8): a logistic regression on the words, with the
   trained model where there is one. The replay chooses the method criterion by criterion.
4. **No text is read for a duration** (ML1, ML2, ML4, ML5): the state, the age and the project.
5. **Every figure and every suggestion says where it comes from**, the current ones included. One link, "Where this
   comes from", answers four questions: by which method, on what data, how often it was right here, and what it does
   not know. A label suggestion names the words that weighed most and the similar items, those that bear another
   label included.
6. **A suggestion is not judged by itself.** A label applied from a suggestion keeps that origin. The share of right
   suggestions that HERMES shows counts apart the labels people gave without one.
7. **The administrator selects what the models learn from**, by tracker and by project, on the page "Training". Two
   choices of reach, one for the dates and the durations, one for the texts: this project only, the projects of the
   same tracker, or every selected project. Unselecting a project deletes nothing. On request, HERMES measures what
   each project brings, and changes nothing by itself. By default the dates reach every selected project, which is
   where the others help, and the texts stay in the project, where they do not.
8. **The waves are put in the order of what is proven**: first the corrected dates with ML1, ML2, ML3 and ML5 (#220);
   then the labels, the duplicates and the links, ML8, ML9 and ML11 (#222); then ML4, ML7, ML10 and ML17, when the
   base holds enough history (#221). ML6, ML13, ML14 and ML15 show only where they pass the gate on the installation.
   ML12 (#223) and ML16 do not change.
   _Changed on 2026-12-30 (#220): ML3 is the corrected chance of point 1 and nothing more, and ML16 keeps the detected
   topics without the suggested order ([`machine-learning.md`](../spec/machine-learning.md) R22, R56)._
   _Changed again on 2026-12-30 (#221): once measured or examined, ML6, ML7 and ML16 are withdrawn, and ML10 keeps one sign, the pace
   that drops, as an insight (`machine-learning.md` R23 to R25, R28, R55; [`insights.md`](../spec/insights.md) K10)._

## Set aside

- **Counting only the share of the team that goes to a release**, or adding the usual additions to the forecast: each
  corrects one cause and misses the other (94 and 59 for 85). The usual additions stay a figure of their own (ML5).
- **Drawing the weeks otherwise**: windows of 12, 52 or 104 weeks, recent weeks weighing more, blocks of 4 weeks, an
  uncertain pace. The P85 on 5 to 40 items moves from 74 to 79 at best, where the correction gives 83.
- **Choosing the other projects by replay**, one by one, without asking: no better than all of them, 84 against 86.
- **Hiding the current dates** once corrected: the reader could no longer see what the correction does.
- **A selection for each project**, a table of who learns from whom: no gain shown, and hard to read.

## Changes to earlier decisions

- [0012](0012-machine-learning-across-steering.md), point 1, stands: one base, with every project. What changes is that
  a project in the base may be left out of the training.
- [0008](0008-ml-forecasting.md), kept by 0012, turns every learned figure off by default. The corrected dates are the
  one exception.
- [0017](0017-resemblance-of-texts.md) deferred the measure of the links of other projects: it is made here.
- The order of the waves of [0012](0012-machine-learning-across-steering.md) and
  [0013](0013-learning-record-and-proposals.md) gives way to point 8.

## Limits of the measure

- Public trackers, not the reference base. The scripts of the measure are not in this repository. The gate of R11 on
  each installation decides.
- Four projects that release every month give 104 of the 169 releases. The intervals count releases, and do not know
  how alike these are.
- The content of a release is the one of the day of the measure: an item taken out on the way is not seen. The end of a
  release is the day 95 % of its items were done.
- The current forecast was replayed without the costs of the states (`forecast.md` R29), whose history public
  trackers do not give. They shorten what remains, so the current dates would rather be earlier still.
- The shipped factors of point 1 come from the releases that measured them, and were not judged on others. _Done on
  2026-12-29 for those that replaced them._
- The labels were read as they are today, and the duplicates are those a comment declares.

## Deferred

- The levels of ML4, ML7, ML13 and ML17: to measure on the reference base (#221, #222). _ML4 was measured on public
  projects on 2026-12-30: it is a count, and its learned chance is withdrawn (#221)._
- The share of the trials in which a release waits for an item (ML16): to measure before its code (#221). _Measured on
  2026-12-30, and withdrawn (point 2)._
- What names a source on another tracker than the one of the profile: with the second provider (#46).
