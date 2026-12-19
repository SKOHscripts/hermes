# Collaborative priorities

_Role: the stakeholders of a product, the priority and the comment each gives to a request, the arbitration, and
the final priority that orders the links dashboard. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/priorities/Priorities.kt`. Tests: `PrioritiesTest.kt`,
`ProfileTest.kt`, `LinksPageTest.kt`, `ConformanceReplayTest.kt`._

Status: the stakeholders, the ratings and the final priority implemented on 2026-12-19 (#145); the steering block,
the "to arbitrate" label and the workbook are not specified yet (§ Out of scope). Tickets: #21, #145.

## 1. Business need

### Problem and goal

Several people wait for the same product and do not agree on what comes first. Each of them rates the requests, 0
for the most urgent; HERMES weighs the ratings, shows where each person stands, and lets the owner of the product
settle a request by hand when the mean says nothing useful. The result, the final priority, orders the links
dashboard (`links.md` R19), so that the order of the work is the one the stakeholders gave and not the one of the
last meeting. The reference is the prioritisation of the Python HERMES, inventoried in
`docs/inventory/collaborative-priorities.md`.

### Users and roles

- **The owner of the product**, the stakeholder the profile names: rates the requests in the application, reads
  the ratings of the others, and arbitrates.
- **The other stakeholders**: their ratings are read here, and written by the import of the workbook, which is not
  specified yet (§ Out of scope).

### Requirements

#### The stakeholders

- **R1.** When the profile declares stakeholders (`priorities.stakeholders`), each is a text "<ID>=<name>" or
  "<ID>=<name>*<weight>": the ID is made of letters, digits and underscores, the name is not blank, and the weight
  is a number, 0 or more, 1 when it is not given; the spaces around each part are dropped. The profile is refused
  when an ID ends with `_WEIGHT`, as "priorities.stakeholders[<i>]: an ID may not end with _WEIGHT", when two
  stakeholders share an ID, as "priorities.stakeholders: two stakeholders share the ID <ID>", and when
  `priorities.owner` names none of them, as "priorities.owner: no stakeholder has the ID <ID>": nothing
  disappears from the list without a word (PRI-01, PRI-11).
- **R2.** When the profile declares no stakeholder, there are four: "Lead" (`lead`), of weight 2, and "Reviewer 1",
  "Reviewer 2" and "Reviewer 3" (`reviewer1` to `reviewer3`), of weight 1, in that order; the owner is the one
  `priorities.owner` names, else the first (PRI-09).
- **R3.** When HERMES lists declared stakeholders, the owner comes first, then the others by ID; the owner is the
  one `priorities.owner` names, else the one whose ID sorts first (PRI-10).

#### The ratings and the final priority

- **R4.** A link holds, for each stakeholder, a priority, a whole number of 0 or more where 0 is the most urgent,
  or none, and a comment; and an arbitration, a whole number of 0 or more, or none. The weighted mean of a link is
  the sum of the priorities given by the stakeholders of the profile, each multiplied by the weight of its
  stakeholder, divided by the sum of those weights: a stakeholder who did not rate is left out, never counted as
  0, and so is the rating of somebody the profile does not declare. There is no mean when nobody rated, or when
  the weights of those who rated add up to 0. The final priority is the arbitration when there is one, else the
  mean, else none (PRI-02, PRI-10).
- **R5.** When HERMES shows a mean or a final priority, it rounds it to two decimals and drops the zeros at the
  end: "2.25", "1.67", "3" (PRI-14).

#### On the links dashboard

- **R6.** When the links page lists links (`links.md` R3), each table has, before "Edit", one column per
  stakeholder, headed by the name, with the priority that the stakeholder gave or "·" for none; "Mean", the
  weighted mean (R5) or "–"; and "Arbitration", the arbitration or "–". Under the request, each comment is listed
  as "<name>: <comment>", in the order of the stakeholders. The links are ordered by final priority
  (`links.md` R19), and the filter "My priority" keeps the links by the owner's own rating (`links.md` R18)
  (PRI-15, PRI-30).
- **R7.** When `POST /links/<request>` is requested (`links.md` R5) with the fields `priority`, `comment` or
  `arbitration`, HERMES also records, for the owner, the priority and the comment, and the arbitration of the
  link: a blank field clears the value, the comment is kept without the spaces around it, and a field the form
  does not carry leaves its value as it is. A priority or an arbitration that is not a whole number of 0 or more
  changes nothing of the link, work items included, and says "A priority is a whole number, 0 or more: nothing was
  changed.". The form of "Edit" carries the three fields, filled with the current values, under "My priority (0 is
  the most urgent)", "My comment" and "Arbitration (replaces the mean)" (PRI-03).
- **R8.** When `POST /links` records a link (`links.md` R4), it records the owner's priority and comment that the
  form gives, both optional and empty in the form; a priority that is not a whole number of 0 or more records
  nothing and says the sentence of R7 (PRI-29).

### Business rules and data

- **Profile.** `priorities` is an optional object: `stakeholders`, an optional list of texts (R1), and `owner`, an
  optional ID. Both are in the profile table of `skeleton.md`.
- **Whose rating.** The application has one user until the roles exist: what the form writes is the rating of the
  owner (R3). The ratings of the others come from the workbook.
- **Kept with the link.** The ratings and the arbitration are part of the link, in the local store (`links.md`
  R1): deleting a link deletes them, and a sync never touches them.
- **A stakeholder removed from the profile** keeps its ratings in the store; they are not shown and not counted
  (R4), and come back with it.

### Errors and edge cases

- A weight of 0 is allowed: the rating is shown and counts for nothing (R4).
- A rating of 0 is a rating: it is the most urgent, and it is not the absence of a rating (R4).
- An arbitration alone gives a final priority to a link nobody rated (R4).
- A link without final priority comes after the rated ones of its batch (`links.md` R19).

### Non-functional requirements

- **Computed at each display** from the links of the store: nothing derived is kept.
- **No tracker is read or written**: this part changes the local store only.

### Success criteria

- R1: the three forms of a stakeholder text, and the texts and profiles that are refused, with their messages
  (`ProfileTest.kt::readsTheStakeholders`); an unreadable ID and a blank name left out, a weight that is not a
  number read as 1, in the fixture `collaborative-priorities/stakeholders.json`, replayed, and
  `PrioritiesTest.kt::readsADeclaredStakeholder`.
- R2, R3: the fixture `collaborative-priorities/stakeholders.json`, replayed; the defaults with their names and the
  order of declared stakeholders (`PrioritiesTest.kt::ordersTheStakeholders`).
- R4: the fixture `collaborative-priorities/finalPriority.json`, replayed; the mean, the arbitration and the cases
  without mean (`PrioritiesTest.kt::computesTheFinalPriority`).
- R5: the fixture `collaborative-priorities/finalPriority.json` (its `shown`), replayed; the three shapes of a
  number and none (`PrioritiesTest.kt::showsAPriority`).
- R6: the columns, a rating, "·", the mean, the arbitration, the comments under the request, and the order by final
  priority (`LinksPageTest.kt::showsThePrioritiesOfTheStakeholders`); the fixture
  `collaborative-priorities/requestOrder.json`, replayed.
- R7: the three fields recorded, cleared by a blank, left by a form without them, refused when they are not whole
  numbers of 0 or more, and the fields of the form (`LinksPageTest.kt::recordsTheOwnersRating`); the number of a
  field, blank or not (`PrioritiesTest.kt::showsAPriority`).
- R8: a link recorded with its rating, and one refused (`LinksPageTest.kt::recordsTheOwnersRating`).

### Out of scope

Each feature of the inventory that this part does not cover goes to the part named here; each part has its issue
when it starts.

- **The stakeholder form of the settings** (PRI-12, and the form of PRI-01): the profile is a file until the
  settings page exists, in the slice "Settings, secrets, roles, sharing, history"; the fixture `stakeholderForm` is
  replayed with it.
- **Stakeholders declared through environment variables** (PRI-13): not rewritten. The profile is the one place
  that declares them (§ Decisions and pitfalls).
- **The workbook**: its export (PRI-04, PRI-16, PRI-17, PRI-18, PRI-19, PRI-20), its import (PRI-05, PRI-08,
  PRI-21, PRI-22, PRI-23, PRI-24, PRI-25, PRI-26, PRI-27), the import report (PRI-06) and the staleness indicator
  (PRI-07): the next part of the slice, with the fixture `excelImport`.
- **The rights** (PRI-28): the entry needs the right to write links once the roles exist, in the slice "Settings,
  secrets, roles, sharing, history".
- **Saving a row in place** (PRI-31): the pages have no script; the form comes back to the same filtered view
  (`links.md` R18).
- **The steering block and the "to arbitrate" label** (`links.md` § Out of scope): they write the priorities to the
  delivery tracker, in the part after the workbook.

## 2. Technical solution

### Design

- `core`, package `priorities`, `Priorities.kt`: `Stakeholder` and `Review`, the data; `declaredStakeholder`, one
  stakeholder from its three texts, `null` when the ID or the name is not readable (R1); `stakeholderOf`, the same
  from a text of the profile; `stakeholders`, the list with its owner and its defaults (R2, R3); `weightedMean` and
  `finalPriority` (R4); `shownPriority` (R5); `wholePriority`, the number of a form field (R7).
- `core`, `RequestLink` (`links.md`) gains `reviews`, by stakeholder ID, and `arbitration`; `linkRow` takes the
  stakeholders and gives the row its final priority and the owner's rating, which `dashboardRows` already sorts
  and filters on.
- `core`, `Profile.kt`: `PrioritySettings`, and the three checks of R1 that the rule table cannot say.
- `app`, `LinksPage.kt`: the columns, the comments, the fields of the two forms and the filter (R6 to R8).

### Data model and migrations

- The links stay one JSON text among the settings of the project (`links.md` § Design). A link written before this
  part has no `reviews` and no `arbitration`, and reads as a link nobody rated: no migration.

### Interfaces

| Element | Kind | Purpose |
|---|---|---|
| profile `priorities.stakeholders` | list of texts "<ID>=<name>" or "<ID>=<name>*<weight>", optional | the stakeholders (R1) |
| profile `priorities.owner` | text, optional, an ID | the owner (R2, R3) |
| `POST /links/<request>` fields `priority`, `comment`, `arbitration` | form fields, optional | the owner's rating and the arbitration (R7) |
| `POST /links` fields `priority`, `comment` | form fields, optional | the owner's first rating (R8) |
| `GET /links?mine=<n>` or `mine=none` | query, repeatable | the filter on the owner's rating (`links.md` R18) |

### Traceability

| Requirement | Code | Test |
|---|---|---|
| R1 | `Priorities.kt`, `Profile.kt` | `ProfileTest.kt`, `PrioritiesTest.kt`, `ConformanceReplayTest.kt` |
| R2, R3 | `Priorities.kt` | `PrioritiesTest.kt`, `ConformanceReplayTest.kt` |
| R4, R5 | `Priorities.kt` | `PrioritiesTest.kt`, `ConformanceReplayTest.kt` |
| R6 | `LinksPage.kt`, `Dashboard.kt` | `LinksPageTest.kt`, `ConformanceReplayTest.kt` |
| R7, R8 | `LinksPage.kt` | `LinksPageTest.kt` |

### Decisions and pitfalls

- **The stakeholders are in the profile** (2026-12-19, #145): the reference keeps them in its settings file, and
  reads others from environment variables that win on conflict (PRI-13). The rewrite has one configuration file per
  product, the profile, and no second source: two places that declare the same people give two answers.
- **A text per stakeholder**, as for the categorisation criteria (`categorisation.md`): the rule table of the
  profile knows texts and lists of texts, and three values fit in one line that reads well.
- **An unreadable ID stops the profile** (2026-12-19, #145): the reference drops it without a word (PRI-11), and
  the stakeholder vanishes from the dashboard. `declaredStakeholder` still leaves it out, which the fixture pins,
  and the profile refuses it before. The suffix `_WEIGHT` is the reference's, where it marks a weight among the
  environment variables: an ID that ends with it cannot come from the reference, and stays refused so that the
  import at cutover and the fixture agree.
- **The first rating is empty in the form** (2026-12-19, #145): the reference fills 0, the most urgent, so a link
  recorded in a hurry goes to the top of its batch. An empty field records no rating, and the link goes last.
- **The comments are listed under the request, not in a hover text**: a hover text is out of reach of a keyboard
  and of a touch screen, and the line under the request already says them all (PRI-30).
- **Pitfall: the ratings of a stakeholder who left the profile are kept**, so that a profile edited by mistake
  loses nothing; they do not count while it is away.

### Open questions

None.
