# Dependency engine

_Role: what a work item is blocked by, read from the blocked-by section of its description and merged with its native
links; whether a blocker still blocks, and the derived states that follow; the propagation of releases and priorities
along the dependencies; and the blocked-by section that HERMES writes back, as pure functions of `core` that the run
of the engine and native WALL-E call. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Section.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Blockers.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Propagation.kt`. Tests: `DependenciesTest.kt`,
and the replay of `conformance/fixtures/dependencies/` in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18, for the pure engine; the run that applies it, the request tracker's side and the
pages come with their slices (§ Out of scope). Ticket: #70.

## 1. Business need

### Problem and goal

A team declares that a work item waits for another one, or for a stakeholder's request, in a "Blocked by" section of
its description or with the tracker's native "is blocked by" links. Today the reference implementation reads those
declarations, keeps the section tidy, marks the items that wait with a derived state, and raises the releases and
priorities of what blocks them, so that the work is done in the right order without anyone recomputing it by hand.
The generated script of the scheduled automation does the same in the delivery tracker's pipeline. This slice rewrites
the computations, written once in the core for the application and native WALL-E (plan, Phase 5, "Dependency engine
and native WALL-E"), with every text and tracker syntax given as configuration (decisions 0005 and 0006). Reading and
writing the trackers, and the run that applies the plan, follow in the second issue of the same plan slice.

### Users and roles

- **Team members** declare blockers in a description, by hand or with native links, and read the section HERMES keeps.
- **Product owners and leads** rely on the derived states, releases and priorities the engine sets.
- **The run of the engine** (application and native WALL-E, next issue) calls these functions and sends the writes
  they plan. No role is checked here: the write lock is the connector's (`providers.md` R14).

### Requirements

- **R1.** When HERMES looks for the blocked-by section of a description, it takes the first line made of 1 to 6 `#`,
  optional spaces or tabs, one of the accepted spellings of the heading that the profile lists (its words separated by
  any run of spaces or tabs, in any case), an optional colon and optional spaces or tabs; the section runs from the
  start of that line to the start of the next line made of 1 to 6 `#` followed by a space or a tab and a non-blank
  character, or to the end of the text. A description without such a line has no section, and declares no blocker
  (DEP-18). The guards find the same section (`guards.md` R3), with the same function.
- **R2.** When HERMES reads what a work item is blocked by, it reads the section only (DEP-01, DEP-19): it skips the
  context tables of requests (from a context start marker to the next context end marker) and every line that is the
  help sentence, trimmed; it reads each table row by its source cell, the table's text first and the free text after
  it; and it removes duplicates, keeping each number's first place, and the number 0. A row is a trimmed line
  `| <references> | <source> | …` (current format) or `| <source> | <references> |` (older format), its source cell
  being exactly the profile's name for work items or for requests. On a work-item row, the references are the
  work-item links, then the short references; on a request row, the request links, the work-item links removed first,
  then the short references, so that a bare `#<n>` on a request row is a request. The free text gives the work-item
  links, then the request links once the work-item links are removed, then the short references. A short reference is
  `#<n>` or `!<n>` that is not preceded by a letter, a digit, `_`, `#` or `!`, not followed by a letter, a digit or `_`,
  and that is neither inside a Markdown link `[…](…)` nor inside a work-item link. A request row in the current format
  whose last cell is one of the accepted spellings of the lifted word, in any case and once spaces, `*` and `_` around
  it are removed, marks its requests lifted; a lifted request stays among the requests.
- **R3.** When HERMES reads the rows already written in the table, it gives one row per blocker: its source, its number,
  its version, its status, and whether it is lifted (DEP-20). A current-format row gives the three cells after its
  source, in that order, a missing cell or a "-" being empty, and is lifted when its third cell is one of the lifted
  spellings, as in R2, a cell's `\|` being a `|` of its text; an older-format row gives only the version noted after
  each reference as ` _(<version>)_` (a reference being `[#<n>](<address>)` or a bare `#<n>`), with no status, not
  lifted. A blocker listed twice keeps its first row; without a section there is no row.
- **R4.** When HERMES compares the description it would write with the one in place, it counts them equivalent when
  they are equal once CR LF and CR are made LF, the spaces and tabs at the end of each line are removed, and the blank
  lines at the start and at the end are removed; leading spaces, a blank line inside the text or any other change make
  them different, so that a round trip through the tracker never causes a write (DEP-27). The run writes a description
  only when it is not equivalent.
- **R5.** When HERMES merges the work-item blockers of the section with the work item's native "is blocked by" links,
  the native links are the source of truth (DEP-05): every native link is kept; a number of the section that the sync
  marker did not record is kept, to be created as a native link; a number of the section that the marker recorded and
  that is no longer a native link goes; a native link removed from the section alone comes back. Without a sync
  marker (never synchronised), the union is kept. The merged list holds the section's numbers in their order, each at
  its first place, then the other kept numbers in ascending order; a number that is not positive is dropped everywhere
  (the reference put it back at the end: a defect, fixed by the owner's decision). The sync marker is the profile's
  marker, anywhere in the description, holding the numbers separated by commas; an empty marker records no link.
- **R6.** When HERMES decides the status of a work item that blocks another one, the status is "unread" when the
  blocker is not among the work items read, "closed" when it is closed, "development finished" when it is open with a
  label equal, in any case, to one of the near-final workflow states of the profile, and "open" otherwise; a blocker is
  lifted when its development is finished or it is closed, and an unread blocker counts as blocking (DEP-26, DEP-03).
- **R7.** When HERMES decides whether a work item is blocked, a closed item never is; an open item is blocked when one
  of its request blockers is not marked lifted (R2), or one of its work-item blockers other than itself is not lifted
  (R6) (DEP-03, DEP-06).
- **R8.** When HERMES puts the derived states of the open work items in line with R7, for each one it plans one change
  of labels (DEP-06): none when the profile gives no blocked label (derived states off); a blocked item without the
  blocked label, compared in any case, gets it; an unblocked item that has it loses it, as it is written, and gets the
  fallback state of the profile ("solvable") in the same change when no other workflow state of the profile remains
  on it and the profile gives one; otherwise nothing changes. The previous state is not restored, a blocker that goes
  back sets the label again, and a closed item is never changed. Only the items whose change is not empty are planned.
- **R9.** When HERMES plans the propagation along the dependencies, it considers only the dependencies between two open
  work items read, a blocker that is not read or is closed propagating nothing (DEP-25). An item on a cycle of these
  dependencies (one that blocks itself, directly or through others) is reported among the cycles (sorted ascending);
  an item that a cycle blocks without being on one is not. The dependencies whose blocker is on a cycle are left out,
  so that a cycle member is never raised by the items it blocks and gives them nothing, not even a default priority,
  while those items propagate with the others; a dependency whose blocker is on no cycle still propagates, even when the item
  blocked is on a cycle (DEP-12).
- **R10.** When HERMES plans the priorities (DEP-09), level 1 being the highest and the lowest level being the size of
  the profile's priority scale (at least one level, else the plan is refused), every item on a dependency that R9 keeps
  and that has no priority starts at the lowest level; then, repeatedly until nothing changes, a blocker whose level is
  lower than one level above the item it blocks (level 1 at best) is raised to that level. A priority is never lowered,
  and only work-item blockers raise one. When an item at level 1 is blocked by one at level 1, both stay there and the
  pair is reported as a tie (sorted by the blocked item, then the blocker). Each new priority gives its cause: one level
  above the items it blocks whose final level put it there (sorted ascending), else the default priority of an item in a
  dependency.
- **R11.** When HERMES plans the releases (DEP-07), it first adds the version prefix `v` to the release of every open
  item read that follows the profile's release convention (it ends with the convention's suffix, and the part before
  the suffix starts with a digit); a closed item keeps its release (DEP-25). A request blocker's version becomes the release of the convention: the version trimmed,
  prefixed with `v` unless it starts with `v` or `V`, then the suffix; an empty version gives none. An open item
  requires the highest of its request blockers' releases (the first one on equal versions). Then, repeatedly until
  nothing changes, a blocked item takes its blocker's release when the blocker's version is higher, and an item takes
  its required release when it is higher. A release is never lowered. A version compares by the first `v<a>.<b>.<c>`
  found in the title (the `v` and the last two numbers optional, missing numbers being 0); a title without a number is
  the lowest. Each new release gives its cause: the release required by a request blocker, else the release of the
  first blocker that has the same release, else the version prefix added.
- **R12.** When HERMES plans the propagation, it lists one change per work item whose priority or release changes,
  sorted by number, each with its new priority and its new release (none when unchanged) and their causes, together
  with the cycles of R9 and the ties of R10, so that every automatic change can be journaled with its cause (DEP-14,
  DEP-13). When HERMES turns one change into a write, it removes the label of the item's current priority from the
  scale, when it has one, and adds the label of the new one, and sets the release by its milestone ID; a release whose
  milestone the caller does not know is left out, and a change left with nothing to send plans no write. An item's
  priority is the level of its first label equal, in any case, to a label of the scale.
- **R13.** When HERMES writes the blocked-by section of a description, it builds it from the profile's texts (DEP-02):
  the first accepted heading as a level-2 heading, a blank line, the table's start marker, the sync marker when there is
  one, the five column titles and their separator row, one row per request (in the order R2 reads them) then one row per
  work-item blocker (in the order given, each once, 0 dropped), or a single row of dashes when there is none, the
  context tables kept, the table's end marker, a blank line and the help sentence. A request row keeps the version,
  status and lifted state its row already says (empty and blocking when it has none), so that a lifted row stays until a
  person removes it (DEP-03, DEP-23); a work-item row has no version, and its status is the word of its R6 status, or,
  for an unread blocker, the status its row already says, the row being lifted when that word is the profile's word for
  development finished or closed. An older-format table is rewritten in the current format with its versions (DEP-20). A
  request's context table that the table holds, between the table's markers, stays as written, after the rows, for every
  request still listed (DEP-04). Each cell is trimmed, its line breaks are spaces, its `|` is escaped `\|`, and an empty
  cell is "-". A reference is a link `[#<n>](<address>)` when the profile gives the address of that tracker, else
  `#<n>`. The sync marker records the numbers the caller gives, sorted ascending without duplicates, or else keeps the
  marker in place, if any. Writing the section of its own result again changes nothing.
- **R14.** When HERMES puts the section into the description (DEP-21), with a steering block present (its start marker
  found), the section goes just above it: an existing section is removed first, without the steering block when the
  block starts inside it, and the text before, the section and the rest from the block on are joined by a blank line,
  with a line break at the end. Without a steering block, an existing section is replaced where it stands, the text
  before and after it each joined by a blank line; without a section, it is appended after the trimmed text and a
  blank line, with a line break at the end, or is the whole text of a blank description. A description without a
  section, to which neither a blocker nor a native link is given, is returned unchanged: no empty section is created.

### Business rules and data

- **Configuration** (decision 0006), given by the caller until the profile keys arrive with the run (next issue): the
  accepted spellings of the heading and of the lifted word (the first one written), the names of the two sources, the
  blocking word, the five column titles, the three status words of a work-item blocker (open, development finished,
  closed), the help sentence, the start and end markers of the table, the sync marker (`{ids}` standing for the
  numbers), the context markers (`{id}` in the start marker standing for the request's number), the near-final
  workflow states, the workflow states, the blocked label and the fallback state, the priority scale (labels from the
  highest level), and the suffix of the release convention. The fixtures' neutral values: heading `Blocked by`,
  sources `Request` and `Tracker`, lifted word `lifted`, context markers `<!-- BLOCKERS:CONTEXT {id} -->` and
  `<!-- BLOCKERS:CONTEXT:END -->`, suffix ` - maintenance`.
- **Tracker syntax** (decision 0005, `guards.md` § Decisions, "Tracker syntax is a parameter"): a work-item link and a
  request link are patterns whose first group is the number (for the reference trackers, `/-/issues/<n>` or
  `/-/work_items/<n>`, and `/issues/<n>`); the addresses written in links are templates with `{id}`. The run declares
  them with the connectors (next issue); the tests and the replay hold them until then.
- **A work item as the engine sees it**: its number; open or closed; its labels; its work-item blockers (R5) and its
  request blockers and lifted requests (R2); its priority level (R12); its release, the title of its milestone or none.
- **Numbers** are positive integers; a reference whose number does not fit in a signed 64-bit integer is not read.
- **Causes** of a planned change, as the fixtures name them: `oneLevelAboveBlocked` (with the items blocked),
  `defaultPriority`, `blockerRelease` (with the blocker), `requestBlockerVersion`, `versionPrefixAdded`.

### Errors and edge cases

- No description, or one without a section: no blocker and no row (R1 to R3); a sync marker is read wherever it
  stands (R5).
- A heading inside a sentence, or with other words: not the section (R1); its references are team text.
- A context table, or a help sentence holding a reference: never read as a blocker (R2).
- An item listed as its own blocker: ignored by R7; R9 reports it among the cycles, as the reference does.
- A blocker that is not read: blocking (R6, R7), propagates nothing (R9), and keeps the status its row says (R13).
- A request blocker without a known version: no release required (R11).
- An empty priority scale: the plan is refused, as there is no lowest level (R10); a scale of one level ties every
  blocked item at level 1 with its blocker.
- Hundreds of items: the cycles of R9 are found by one search per item, and the fixed points of R10 and R11 run at
  most as many passes as items plus two, each search and each pass linear in the dependencies; a description is read in time linear in its length times its number of lines.

### Non-functional requirements

- Pure common Kotlin: no I/O, no clock, no network; compiled for the JVM and linuxX64, so that native WALL-E computes
  the same plan as the application.
- Nothing names a tracker instance: every text, marker, state, label, suffix and link pattern is a parameter.

### Success criteria

- R1: any level, case, colon, spaces between words, the second spelling of the list, a heading inside a sentence
  refused (`DependenciesTest.kt::findsTheSectionByAnyAcceptedSpelling`); the fixture
  `dependencies/blockedBySectionBounds.json` replays.
- R2: rows by source, free text by kind, links and anchors, context tables and the help sentence skipped, duplicates
  and 0 dropped, lifted spellings (`DependenciesTest.kt::readsTheBlockersOfTheSection`); the fixture
  `dependencies/blockedBySection.json` replays.
- R3: current and older formats, dashes, missing cells, escaped pipes, first row kept
  (`DependenciesTest.kt::readsTheRowsAlreadyWritten`); the fixture `dependencies/blockedByRows.json` replays.
- R4: line endings, trailing spaces, edge blank lines; leading spaces and inner blank lines count
  (`DependenciesTest.kt::comparesDescriptionsByTheirContent`); the fixture `dependencies/descriptionsEquivalent.json`
  replays.
- R5: union, import, return, removal, order, non-positive numbers dropped, the marker read
  (`DependenciesTest.kt::mergesTheSectionWithNativeLinks`); the fixture `dependencies/mergeBlockers.json` replays.
- R6: unread, closed over near-final, near-final in any case, open
  (`DependenciesTest.kt::decidesTheStatusOfAWorkItemBlocker`); the fixture `dependencies/blockerStatus.json` replays.
- R7: closed item, requests lifted or not, open and lifted blockers, unread, itself
  (`DependenciesTest.kt::decidesWhetherAnItemIsBlocked`); the fixture `dependencies/isBlocked.json` replays.
- R8: set, kept, lifted with a state left, lifted to the fallback, switched off, closed items untouched
  (`DependenciesTest.kt::putsTheDerivedStatesInLine`); the fixture `dependencies/blockedLabelChange.json` replays.
- R9: closed and unread blockers, cycles, items downstream of a cycle and between two cycles, a blocker outside a cycle
  (`DependenciesTest.kt::leavesCyclesAndClosedItemsOut`); the fixture `dependencies/propagationPlan.json` replays.
- R10: one level above, never lowered, chains, ties, default priority, causes, an empty scale refused
  (`DependenciesTest.kt::raisesBlockersOneLevelAbove`); the fixture `dependencies/propagationPlan.json` replays.
- R11: blocker releases by version, request versions, prefix harmonised on open items only, never lowered, causes
  (`DependenciesTest.kt::propagatesReleases`); the fixture `dependencies/propagationPlan.json` replays.
- R12: the plan's order, the labels swapped, the milestone by ID or left out, no write for nothing
  (`DependenciesTest.kt::turnsAPlannedChangeIntoOneWrite`).
- R13: rows, kept values, statuses, contexts, the sync marker, links, escaping, idempotence
  (`DependenciesTest.kt::writesTheSectionFromTheProfileTexts`).
- R14: above the steering block, in place, appended, alone, unchanged without dependency
  (`DependenciesTest.kt::placesTheSection`).

### Out of scope / deferred

Each feature of the inventory that this slice does not cover goes to the slice of the [plan](../plan/README.md),
Phase 5, named here. "The run" is the second issue of the plan slice "Dependency engine and native WALL-E", which
applies these plans through the connector (#66) and replaces the generated script by native WALL-E.

- **The run**: the fixed order of the steps and their summary, DEP-28; journaling every automatic change with its
  cause, one history entry per item, DEP-13 (the causes are R12's); creating a missing release milestone, its setting
  and its due date, or else the warning when the milestone is not imposed, DEP-08; the must-have milestone, DEP-10, and
  the ancestor labels, DEP-11, which are steps of the same run with no fixture; and the native link mirror, DEP-24, with
  the link writes of DEP-05 (creating a link for a number added to the section, replacing a "relates to" link by an
  "is blocked by" one, never creating a mutual block, an item never blocking itself, the links of other projects left
  alone, a failed link retried at the next run because the sync marker records the links really present after the
  writes). The run also isolates a refused write to its item (GRD-23).
- **The request tracker's side**: deciding that a request blocker is lifted when it is resolved or closed (the request
  part of DEP-03), refreshing the version and status of request blockers from the links or the request tracker,
  best-effort, DEP-23, and building the context table of a request entered by hand, DEP-04: the slice "Redmine
  connector, links and sync". Until then a request row keeps what it says (R13).
- **The pages**: the preview of the plan without writing, DEP-14 and its content DEP-29 (the plan itself is R12's); the
  dependencies panel of the backlog and theme pages, DEP-15 (fixture `dependencies/themeDependencyOrder.json`); the
  blockages panel, DEP-16 (fixture `dependencies/blockedItems.json`); the version inversion alert, DEP-17 (fixture
  `dependencies/versionInversions.json`); editing the blockers from the item edit form, DEP-22: the slice "Backlog
  steering", which owns those pages. The three fixtures stay pending until then.
- **The labels after a label write** (fixture `dependencies/applyLabelChange.json`): the reference predicts them, a
  scoped label replacing the labels of its scope, when the tracker does not answer them; the connector answers the
  work item after each change (`providers.md` R10), and exclusive scoped labels are a capability of the slice
  "Backlog steering" (`providers.md` § Out of scope), which replays the fixture.
- **The profile keys** for the texts, markers, states, scale and suffix of § Business rules: they arrive in
  `profiles/profile.schema.json` with the run, the first slice that reads a profile for them; until then the callers,
  the tests and the replay give the values.

## 2. Technical solution

### Design

- `Section.kt`: `SectionFormat` (the texts, markers and link syntax of § Business rules), `DeclaredBlockers`,
  `BlockerSource`, `BlockerRow`; `declaredBlockers` (R2), `blockerRows` (R3), `descriptionsEquivalent` (R4),
  `syncedBlockers` and `mergeBlockers` (R5), `withBlockedBySection` (R13, R14). The section's bounds are the guards'
  `blockedBySection` (R1), reused, and public so that the replay reaches it.
- `Blockers.kt`: `DependencyItem` (a work item as the engine sees it), `BlockerStatus`; `blockerStatus` (R6),
  `isBlocked` (R7), `derivedStateChange` and `derivedStateChanges` (R8), which answer a `WorkItemChange` of labels.
- `Propagation.kt`: `CauseKind`, `Cause`, `PlannedChange`, `Tie`, `PropagationPlan`; `propagationPlan` (R9 to R12),
  `priorityLevel` and `PlannedChange.toWorkItemChange` (R12).
- The plan of writes is a `WorkItemChange` per item and per step, ready for `DeliveryTracker.update`: the labels of
  R8, the labels and milestone of R12, and the description of R13 and R14 when R4 finds it changed. Nothing is sent
  here.
- The conformance replay (`ConformanceReplayTest.kt`, `build.md` R9) registers the replays of nine fixture files of
  `conformance/fixtures/dependencies/`; the domain joins the started domains with its last slice ("Backlog steering"),
  so its four other files stay pending until then. The replay holds the link syntax and the texts that the fixtures do
  not give.

### Data model and migrations

None: nothing is stored.

### Interfaces

| Function | Parameters | Result |
|---|---|---|
| `declaredBlockers` | description or `null`, `SectionFormat` | `DeclaredBlockers(workItems, requests, liftedRequests)` |
| `blockerRows` | description or `null`, `SectionFormat` | the `BlockerRow(source, id, version, status, lifted)` list |
| `descriptionsEquivalent` | two descriptions or `null` | true when equivalent |
| `syncedBlockers` | description or `null`, `SectionFormat` | the recorded numbers, `null` when never synchronised |
| `mergeBlockers` | the section's numbers, the native links' numbers, the recorded numbers or `null` | the merged numbers |
| `withBlockedBySection` | description or `null`, work-item blockers, their `BlockerStatus` by number, the native links to record or `null` to keep the marker, `SectionFormat`, the steering `Markers` | the new description |
| `blockerStatus` | the blocker or `null` when unread, near-final states | `BlockerStatus` |
| `isBlocked` | the item, the items read by number, near-final states | true when blocked |
| `derivedStateChange` | labels, blocked, blocked label or `null`, fallback state or `null`, workflow states | `WorkItemChange` of labels |
| `derivedStateChanges` | the items read, near-final states, blocked label, fallback state, workflow states | the non-empty changes by number |
| `propagationPlan` | the items read, request versions by number, lowest level (≥ 1), release suffix | `PropagationPlan(changes, cycles, ties)` |
| `priorityLevel` | labels, priority scale | the level from 1, or `null` |
| `toWorkItemChange` | the item's current level or `null`, priority scale, milestone IDs by title | `WorkItemChange` or `null` |

The fixtures' inputs map to these parameters: `section.heading` and `section.liftedWord` to one-spelling lists,
`contextMarkers` to `Markers`, `nearFinal` to near-final states, `lowestPriority` to the lowest level.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `DescriptionGuard.kt::blockedBySection` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |
| R2 to R5, R13, R14 | `Section.kt` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |
| R6 to R8 | `Blockers.kt` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |
| R9 to R12 | `Propagation.kt` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |

### Decisions and pitfalls

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18, inventory § Decisions): a non-positive number
  is dropped by the merge (R5), where the reference put it back at the end; `mergeBlockers.json` excludes the case.
- **Accepted spellings, not one word compared loosely** (owner, 2026-12-18, `guards.md` question 5): the profile lists
  the accepted spellings of the heading, the first being the one written. The lifted word follows the same rule, for
  the same reason: the reference accepts its own word with or without an accent. Rejected: folding accents (the
  answer chose the list), and one word compared in any case (a spelling would become team text).
- **One section finder for the guards and the engine** (2026-12-18): R1 is the guards' `blockedBySection`, so the
  guard's managed region and the engine's section can never disagree.
- **The help sentence is skipped by its text** (2026-12-18): the reference never reads it because its own sentence
  holds no reference; with a sentence from the profile, the reader skips its line instead, so no wording can create a
  blocker. Rejected: a profile rule refusing a reference in the sentence (one more check, in another slice).
- **An escaped pipe stays in its cell** (2026-12-18): R13 writes a `|` of a value as `\|`, and the reference then
  split the row at every pipe, so a version or status holding one was read back cut and rewritten at every run. The
  rows are split at unescaped pipes and each cell unescaped, so that R13's result reads back the same. No fixture
  holds a `\|`.
- **Equivalence is its own function** (2026-12-18): the guards' `sameBlockContent` trims every edge whitespace and
  blanks the timestamp lines, so it would find "  Goal" equal to "Goal", which `descriptionsEquivalent.json` refuses.
- **The placement is not the steering block's** (2026-12-18): the section has no end marker of its own (it runs to the
  next heading) and goes above the steering block, so `replaceOrAppendBlock` (`guards.md` R7) does not apply.
- **The plan is one `WorkItemChange` per item and step** (2026-12-18): the run sends the steps in the reference's order,
  each reading what the previous one wrote, so the plans are not merged into one write per item. The milestone is
  given by its ID, from a map the run builds from the tracker's milestones. Rejected: a plan type of its own, which
  would only copy `WorkItemChange`.
- **The priority scale is a list of labels** (2026-12-18): the level is the position in the profile's list, which
  replaces the reference's hard-coded prefix and numbers (inventory, genericity notes); the label removed is the
  scale's label for the current level, as the reference removes its canonical label. Question 4 of the owner's
  answers, below.
- **Version numbers past a signed 64-bit integer** compare as the largest one; a reference number past it is not read.
  The code carries a `shortcut:` comment.
- **Native pitfalls**: the markers with `{id}` or `{ids}` are split around the placeholder before each part is escaped,
  as an escaped text may be quoted as a whole; regions match with `[\s\S]*?`.

- **The owner's answers to the questions of this slice** (owner, 2026-12-18: every recommendation taken). The
  questions were recorded while writing the slice, each keeping the reference's behaviour (or the smallest option)
  until answered:
  1. *Items downstream of a cycle were reported as cycles* (R9): an item blocked by a cycle member was listed with the
     cycle and received nothing from it, as `propagationPlan.json` pinned (case `cycle-downstream`); for themes the
     owner had ruled the same behaviour a defect (DEP-15). Answer: report only the members of a cycle, and let an item
     downstream receive nothing from the cycle but propagate with the others. Applied: R9, found by a search per item
     rather than the reference's topological sort, which leaves the downstream items with the members; the case is
     removed from the export and listed in the file's `excluded` (`conformance.md` § Business rules).
  2. *The releases of closed items were harmonised too* (R11): the prefix was added to every release read, a closed
     item included, while every other part of the propagation leaves closed items out (DEP-25). Answer: add it to open
     items only. Applied: R11; no exported case showed a closed item harmonised, and the reference's behaviour is listed
     in the `excluded` of `propagationPlan.json` so that no case pins it.

### Open questions

The reference's doubtful behaviours found while writing this slice, recorded rather than chosen. Each keeps the
reference's behaviour (or the smallest option, said so) until the owner answers; they are left open on purpose while
the status says implemented, an exception to the suite's rule that the answers close, as `guards.md` did.

3. **A version is the first number found** (R11): a release outside the convention, such as "Sprint 12", compares as
   version 12.0.0, so it can win over a versioned release and be propagated to the items it blocks. No fixture case
   shows it. Recommendation: keep it for parity, and revisit after the shadow run.
4. **A priority outside the scale is no priority** (R12): the reference reads any number after its priority prefix as
   a level, so a level beyond its scale counts; the rewrite reads only the labels of the profile's scale (the smallest
   option). Recommendation: keep the scale's labels only.
