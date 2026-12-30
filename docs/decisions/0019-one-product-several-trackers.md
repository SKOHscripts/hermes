# One product steered over several trackers

Status: accepted on 2026-12-26. Issue: #255.

## Context

Phase 7 adds a second provider, GitHub Issues, with the three repositories of the suite as its real instance
([0010](0010-second-provider-github-issues.md)). On 2026-12-26 the owner set what comes after it: the three trackers
are linked, so that HERMES steers the product as a whole; and the finished application does the same for any product
planned in several trackers, GitLab, GitHub, Redmine or Jira. The words of a tracker may stay its own. The linked
subjects must be found, and every estimate, of time, texts, people and labels, must gain from the whole product
**without losing precision**.

Today a profile names one delivery tracker and one project. A native link to another project is ignored, a parent that
lives in another project is unknown, a release is a milestone of the project, and every figure is the project's.

## What was measured

On 2026-12-26, on the suite (315 issues of three public repositories) and on three families of public projects, each
the trackers of one product: A, in French (7 trackers, 2,566 work items), B (6 trackers, 9,507) and C (4 trackers,
9,639), in English. The figures in brackets are 95 % intervals.

**What a view of one tracker misses**

| | Suite | A | B | C |
|---|---|---|---|---|
| "Blocks" links that join two trackers | 27 of 58 | none recorded | 0 of 62 | 0 of 389 |
| Other links that join two trackers | 16 of 84 | 64 of 465 | 21 of 2,281 | 4 of 945 |
| Pairs that name each other across trackers | 52 of 339 | 29 of 183 | 85 of 1,797 | 12 of 1,881 |
| Work items of a release shared by several trackers, of those with a release | 0 of 206 | 688 of 1,703 | 261 of 3,310 | 3,466 of 3,515 |
| Open items of a person that are outside their main tracker | not assigned | 42 % | 13 % | 7 % |

- 41 of the 71 delivered releases shared by several trackers were ended by a work item outside the tracker that held
  most of them.
- In the suite, a blocked issue closed 73 hours after its blocker when the blocker was in another repository, and
  17 hours after it in the same one (medians, on 17 and 20 pairs).
- 20 of the suite's closed issues were closed as "not planned": they are no delivery.

**Finding the linked subjects**

- *The known linked item is among the first three* of the other tracker, by words, characters and pack: suite 94 %
  (51 cases), A 72 % (75), B 57 % (90), C 69 % (13). A pack alone: 88, 63, 39 and 46 %. The rarity of a word taken in
  each tracker or in the product: no difference.
- *The same title in two trackers*: 304 pairs, 207 of them created within 30 days. Those read, about 90, are almost all
  the same work done in each tracker, or a work item moved from one to the other; the pairs further apart in time are
  chores that come back under the same title. Without the same title, 54 pairs had a closeness of 0.55 or more within
  30 days: read one by one, 50 are the same work. Between 0.40 and 0.55, about half are.
- *A label finds its equivalent* in another tracker by the texts of its items: first proposal right 72 % (A), 33 %
  (B), 16 % (C), 5 of 8 (suite). The name does far better: most of the labels in use bear the same name in several
  trackers in A (30 of 36) and C (257 of 388), and the types and states do in the suite (13 of 37).

**Estimating over the product**

The end of a release shared by several trackers, 54 releases and 307 forecasts replayed at past dates:

| Forecast | P85 held | Error of the forecast against the first line |
|---|---|---|
| Each tracker at its own pace, the same weeks drawn for all, the end is the last one | 62 of 100 | reference |
| Each tracker at its own pace, drawn apart | 60 of 100 | +1 % |
| The main tracker alone | 55 of 100 | +20 % |
| Every work item and every closing in one pot | 20 of 100 | +99 % |

Corrected by the past releases ([0018](0018-corrected-dates-and-origin-of-figures.md)), on the 43 releases that have
enough past, the gap closes: the P85 holds 77 times in 100 [68; 85] for the first line, 78 for the main tracker alone,
87 for one pot. The first line still has the smallest error, by a gap that stays uncertain: +9 % [0; +17] for the main
tracker alone, +11 % [-2; +27] for one pot. It is also the only one that says which tracker ends last, and the closest
to 85 before a product has a past. _On 2026-12-30, on 79 shared releases of 5 other products, public ones, the first line is the
closest again: +19 % [8; 34] for the main tracker alone, and +12 % [7; 17] for one pot, which costs far less there than here
(`product.md` A3)._

| Use | On the history of | Result |
|---|---|---|
| Chance that an open item is closed within 28 days (16 trackers, error × 1,000) | the tracker alone | 93.5 |
| | the rule of 0018: others at 0.5, then none from 300 examples | 85.4, but no better than the tracker alone from 50 to 300 examples |
| | the tracker, then its product, then all, each at most 30 examples | 84.0: -9.5 [-26.6; -0.4] against the tracker alone, worse in no tracker |
| Dates of a release (149 releases) | the rule of 0018 | error -31 % against the current dates |
| | others at most 5 releases in all | -34 %, P85 held 86 of 100 both times |
| Similar work items, model trained on the texts (12 trackers, 1,057 cases) | the product instead of the tracker | +0.4 point [-1.4; +2.9]; +0.2 [-0.3; +0.8] in trackers of 60 cases or more |
| Type of a work item (11 to 15 trackers) | the product, with weights common to it and weights of the tracker | 10 examples of its own: 49 % against 43 %; 100: 62 against 60; 1,000: 83 against 82, no gap being certain; in one tracker, 35 against 65 |

What this says: another tracker of the product helps a young tracker and does not harm an old one, on average; it can
harm one of them badly. So the product is used by default, and a check by tracker decides.

## Decision

Proposed to the owner on 2026-12-26.

1. **A profile describes a product: one or more trackers.** A *tracker* is one project of one provider, at one
   address, with a short name, a role (delivery or requests) and an access (read or write). Today's profile is a
   product of one tracker, and its pages do not change.
2. **A work item is named by its tracker and its number**, `wip#73`. No number is ever compared across trackers.
3. **Each tracker keeps its words.** Its states, priorities, labels and releases are shown as they are written there.
   To compare, HERMES places them on a **common scale**: the queue of a state, the rank of a priority, the name of a
   criterion. The conventions are written once for the product, and a tracker states only what differs.
4. **Linked subjects come from four sources, from the surest to the least**: the native links, across trackers too;
   the addresses and references that the texts hold; "the same work in another tracker", proposed when the titles are
   the same or the texts very close, within 30 days; the closest items, on request. A proposal links nothing until a
   person confirms it, and a refusal is final.
5. **A moved work item counts once, and what was closed without being done is not a delivery**, in every figure. A
   move is read from the tracker or confirmed by a person, never guessed from the texts.
6. **Subjects, releases and people of the product are groups kept by HERMES**: labels, milestones and accounts of
   several trackers under one name. The same name proposes a group; the texts only order the list a person chooses
   from. Nothing is renamed in a tracker.
7. **The end of a product release is the end of its last tracker**, each at its own pace, the same past weeks drawn for
   all, then corrected by the past releases. Trackers are never thrown into one pot. A blocker planned later in
   another tracker is said next to the date.
8. **The examples of others weigh a bounded total**: 30 examples for the durations, 5 releases for the dates, the
   product completing the tracker, and the other selected projects completing the product. This replaces, in 0018 and
   `machine-learning.md` R10, the weight of 0.5 that stopped at 300 examples or 15 releases: no threshold where a
   figure jumps, and as good or better everywhere it was measured. _Since 2026-12-29, for the dates, public releases that
   HERMES ships complete the others up to these 5 (`machine-learning.md` R10)._ _Since 2026-12-30 the bound of 30 examples
   is withdrawn: the days that ship read the past of their own project alone (`product.md` R37)._
9. **"The projects of the product" becomes a reach**, and the default one for the texts and the labels. **No loss of
   precision is a check, not a hope**: the replay compares each tracker with its own history alone, and the tracker
   goes back to it, for that use, when the product harms it. _Since 2026-12-30 it is a reach for the dates; the default for
   the texts and the labels waits for a measure from one tracker to another (`product.md` R38, #222)._
10. **The load by person covers the product**, with its right and its switch as they are. HERMES still suggests no
    assignee ([0013](0013-learning-record-and-proposals.md), `machine-learning.md` R34).
11. **Several trackers are read-only unless the profile says otherwise**, tracker by tracker: this is the list of
    0010. Each has its own token.
12. **A tracker that does not answer never stops the others.** The page says from when its data is, and no date of the
    product is given as whole when a tracker is missing from it.
13. **Three lots**: the foundations with the GitHub connector (Phase 7, #46); the linked subjects, releases and people
    (start of Phase 8); the estimates over the product, with the waves of 0018. Jira comes after them, as the third
    provider, and Redmine as a delivery tracker with it.

The requirements are in [`product.md`](../spec/product.md).

## Rejected

- **One profile by tracker and a file that groups them**: the shared conventions would be copied in each, and
  0006 wants one instance described in one place.
- **One neutral vocabulary imposed on every tracker**, labels renamed: the owner wants each context kept, and the
  teams of a tracker read their own words.
- **One pot for the whole product**: it forecasts the end of the whole as if every person could work on every tracker;
  its P85 held 20 times in 100. The correction repairs it (87 of 100), at the price of more error.
- **Linking or grouping by the texts alone, without a person**: right one time in two or less under a closeness of
  0.55, and one time in three or less for the labels.
- **Never using the other trackers**: a young tracker would keep poor figures that its product can improve.
- **A server that holds the product for several people**: nothing here needs it; the shared pages and roles stay as
  they are.

## Consequences

- `ItemRef` (tracker, number) replaces the bare number wherever items of two trackers can meet. Within one tracker,
  the number stays, so the existing engines keep their inputs.
- The specs of the providers, the storage, the dependencies, the links, the forecast, the queues, the learning and the
  settings change; `product.md` lists how.
- The suite profile is committed (0010), and becomes the second example of a profile and the first of a product.
- The tests get a synthetic product of three trackers on two providers, with invented data.

## Deferred

- The effect of a blocker in another tracker inside the draws themselves: to measure once 50 blocked items across
  trackers have a recorded history. Until then the page says which dates wait for which.
- One calendar of working days by tracker or by person.
- Writing a common label or milestone into every tracker of the product.
