# Data safety guards

_Role: the rules that keep HERMES from losing what a team wrote in a tracker: the description guard, the managed
regions and their change detection, the finished requests, and the role write lock, as pure functions of `core` that
the connectors, the sync and WALL-E call before they write. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/guards/DescriptionGuard.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/guards/ManagedBlocks.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/guards/WriteLock.kt`. Tests: `GuardsTest.kt`, and the replay
of `conformance/fixtures/guards/` in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18, for the pure guards; the delivery tracker's writes that call them are in
[`providers.md`](providers.md) (#66), the others come with their slices (§ Out of scope). Ticket: #62.

## 1. Business need

### Problem and goal

HERMES rewrites parts of the descriptions a team writes in its trackers: the steering block of a work item, the
blocked-by section, the steering section of a request. A wrong rewrite can erase a description, cut the link to an
attachment, or drop lines the team wrote, and a stale or timestamp-only rewrite notifies everyone for nothing. The
reference implementation guards every such write; the rewrite keeps the same guards, written once in the core, with
everything that depends on a tracker's markup or on an instance given as configuration (decisions 0005 and 0006), so
that the GitLab connector, the request-tracker connector and native WALL-E share them.

### Users and roles

- **Team members** who write descriptions in a tracker: their text and attachments are protected.
- **The application's write paths** (connectors, sync, dependency engine, WALL-E): they ask the guards before every
  description write and every tracker request.
- **Roles** of the application (settings slice): the write lock compares the current role's capabilities with the
  ones a tracker write requires.

### Requirements

- **R1.** When a write would replace a description that is not blank (any character other than whitespace) by a blank
  one, the guard refuses it with the single problem "erased", whatever else the write would lose (GRD-03). A blank
  description may stay blank, and a missing description counts as an empty one.
- **R2.** When a write would remove an attachment reference that the old description holds, the guard refuses it and
  names the lost attachments by file name (GRD-04). The tracker's connector declares what an attachment reference is;
  a reference kept anywhere in the new text, or a new one, passes.
- **R3.** When a write would remove a line the team wrote outside the managed regions of a work item, the guard
  refuses it and quotes the line (GRD-05). Every non-empty line of the old description, trimmed, must appear somewhere
  in the new description, so a line may move, even into a managed region. The managed regions are every steering
  block between its markers and the first blocked-by section, from its heading to the next heading.
- **R4.** When a write would rewrite a request's description, the guard applies the same three rules as R1 to R3, its
  only managed region being the steering section between its markers; the request tracker's attachment references are
  its attachment links, compared whole, and its inline images, compared by file name whatever their style or
  alignment (GRD-13).
- **R5.** When the guard refuses a write, it reports every broken rule: "erased" alone, or the lost attachments
  (file names sorted) followed by the lost team lines (the first three, each cut at 60 characters, in their order in
  the old text, duplicates kept, and the count of the others); a refusal reads as one sentence (GRD-16): "The
  description is not written, as it would lose content: " followed by the problems joined by "; ", each one of "the
  whole description would be erased", "attachments would disappear: <names, joined by ", ">", and "team lines would
  disappear: <each line in double quotes, joined by " / ">", followed by " (+<n> more)" when lines are left out.
- **R6.** When HERMES compares the managed block it would write with the one in place, it ignores the line endings
  (CR LF and CR count as LF), the timestamp-only lines (the "last synchronised" line and the request's "modified" row,
  whose texts the profile gives) and the blank lines around the block, so that a timestamp alone never causes a write
  or a notification (GRD-19, GRD-06).
- **R7.** When HERMES writes a work item's steering block, it replaces every block between the markers with the new
  one, where it stands; a description without a block receives it at its end, after its trailing whitespace is
  removed and a blank line is added, and a blank description receives the block alone; the result ends with a line
  break when the block was appended (GRD-06).
- **R8.** When HERMES writes a request's steering section, it removes every section between the markers wherever it
  stands, removes the trailing whitespace, and appends the new section after a blank line, so that it stays the last
  lines even when the team added text after it; a description left blank receives the section alone, and the result
  ends with a line break (GRD-21).
- **R9.** When HERMES puts free text (a stakeholder's name or comment) in a table cell of the request tracker's
  Textile markup, it makes the text inert: every run of whitespace, line breaks included, becomes one space and the
  text is trimmed; the column separator "|" becomes "&#124;"; the result is wrapped in "==" and "=="; a missing or
  blank text is "-" (GRD-20).
- **R10.** When HERMES decides whether a request is finished, a status that starts with one of the finished statuses
  of the profile, both compared in lower case, without accents and trimmed, is finished, and an empty or missing
  status is not (GRD-11).
- **R11.** When a tracker request is about to be sent, the write lock lets it pass when it is a read (method GET, HEAD
  or OPTIONS, in any case, or a path ending with one of the connector's read-only paths, such as a query endpoint
  reached with POST), when there is no current role (outside an interactive request: start-up, scripts, tests, batch
  runs), or when the current role holds at least one of the capabilities the write requires; otherwise it refuses
  the request, even when the personal token would allow it (GRD-09, GRD-17, GRD-18).
- **R12.** When HERMES puts free text in a table cell of the request tracker's Textile markup (R9), every "=" of the
  text becomes "&#61;" before the text is wrapped, so that a "==" inside the text cannot end the inert wrapper early
  and let the rest be read as markup (GRD-20).

### Business rules and data

- **Markers**: a managed region runs from a start marker to the next end marker, across lines; a start marker without
  an end marker opens no region. The markers are the profile's (neutral example: `<!-- STEERING:START -->` and
  `<!-- STEERING:END -->` for a work item, `<!-- STEERING-REQUEST:START -->` and `<!-- STEERING-REQUEST:END -->` for a
  request).
- **Blocked-by heading**: a line made of 1 to 6 `#`, optional spaces or tabs, one of the accepted spellings of the
  heading that the profile lists, its words separated by spaces or tabs and compared in any case, an optional colon,
  and optional spaces or tabs; the section ends at the next
  line made of 1 to 6 `#` followed by a space or a tab and a non-blank character, or at the end of the text. Only the
  first section counts. A request has no such section.
- **Attachment references**: each is declared by the connector as a pattern; the reference is the pattern's first group
  when it has one, else the whole match; its name is the text after its last `:`, then after its last `/`. The reference
  trackers' patterns: on the delivery tracker, declared by the GitLab connector (`providers.md` R12) and used by the
  replay, an upload path `/uploads/<32 hexadecimal digits>/<file name>`; on GitHub, declared by its connector
  (`providers.md` R43), `/user-attachments/assets/<identifier>`, `/user-attachments/files/<number>/<file name>` and the
  older `/assets/<number>/<identifier>`, `/files/<number>/<file name>` of a repository and
  `user-images.githubusercontent.com/<path>`; on the request tracker, declared by the Redmine
  connector (`providers.md` R40) and used by the replay, a link `attachment:<file name>` and an inline image `!<file
  name>.<png, jpg, jpeg, gif, bmp, svg, webp, tif or tiff>!`, in any case, with an optional style in braces or an
  alignment `<`, `>` or `=` before the name.
- **Timestamp lines**: a line that starts with the profile's synchronisation prefix (neutral example:
  `_Last synchronised:`), and a table row whose first cell is the profile's modified label (neutral example:
  `Modified in the request tracker`), spaces around the label allowed. Such a line is blanked, not removed, before the
  two blocks are compared.
- **Finished statuses**: a list of the profile, no default in the core (the reference's default list is an instance
  value). Accents are removed from the precomposed letters of Latin-1 and Latin Extended-A, and combining marks are
  dropped.
- **Capabilities**: names the application's roles define; the connector says which capabilities a tracker write
  requires (at least one of them is needed), and which paths are reads whatever the method.

### Errors and edge cases

- Missing old or new description: counts as empty (R1); `null` text in a cell is "-" (R9); `null` status is not
  finished (R10).
- A huge description: the guard runs in time linear in the description times the number of its lines (each line is
  looked up in the new text); no bound is set.
- Two steering blocks in one description: both are managed regions (R3); R7 replaces both with the new block, R8
  removes both and appends one.
- A heading that differs from every accepted spelling by more than case, spaces, `#` count or a colon is not the
  blocked-by section, and its lines are team text (R3); with no spelling given, there is no section.
- No role capabilities at all (an empty set, not "no role"): every write is refused (R11).
- Carriage returns in a description: lines are split at CR LF, LF and CR (R3), and change detection treats them as LF
  (R6).

### Non-functional requirements

- Pure common Kotlin: no I/O, no clock, no network; compiled for the JVM and linuxX64, so native WALL-E applies the
  same guards.
- Nothing names a tracker instance: markers, headings, timestamp texts, finished statuses, attachment patterns,
  read-only paths and capabilities are parameters.

### Success criteria

- R1: a non-blank description emptied is refused with "erased" alone; blank to blank and a missing old description
  pass (`GuardsTest.kt::refusesErasingADescription`); the fixture `guards/descriptionGuard.json` replays.
- R2: lost references are named by file name, sorted, compared whole; an image compares by name
  (`GuardsTest.kt::refusesLosingAnAttachmentReference`).
- R3: lines may move but not go, the managed regions are free, only the first section is managed
  (`GuardsTest.kt::keepsEveryTeamLineOutsideManagedRegions`); the heading variants and every accepted spelling are
  found (`GuardsTest.kt::findsTheBlockedBySectionWithItsVariants`).
- R4: a request applies the three rules with its section as only managed region
  (`GuardsTest.kt::appliesTheSameRulesToRequests`); the fixture `guards/requestDescriptionGuard.json` replays.
- R5: problem order, three lines cut at 60 characters, duplicates and the count, and the message
  (`GuardsTest.kt::reportsEveryBrokenRuleInOneMessage`).
- R6: line endings, timestamp lines and blank edges are ignored, a value change is not
  (`GuardsTest.kt::ignoresTimestampsAndLineEndings`); the fixtures `guards/steeringBlockSame.json` and
  `guards/requestBlockSame.json` replay.
- R7: replaced in place, appended, alone, with `$` and `\` kept literal
  (`GuardsTest.kt::replacesOrAppendsTheSteeringBlock`); the fixture `guards/steeringBlockUpsert.json` replays.
- R8: moved to the end, appended, alone (`GuardsTest.kt::movesTheRequestSectionToTheEnd`); the fixture
  `guards/requestBlockUpsert.json` replays.
- R9: flattened, escaped, wrapped, dash (`GuardsTest.kt::makesCellTextInert`); the fixture
  `guards/requestCellText.json` replays.
- R10: prefix, case and accents, decomposed accents, empty (`GuardsTest.kt::recognisesFinishedStatuses`); the fixture
  `guards/finishedRequestStatus.json` replays.
- R11: reads, read-only paths, one capability enough, no role, empty role
  (`GuardsTest.kt::locksWritesTheRoleLacks`); the fixture `guards/writeLock.json` replays.
- R12: "==" and a trailing "=" are escaped (`GuardsTest.kt::escapesEqualsSignsInCells`); no case of the fixture
  `guards/requestCellText.json` holds an "=", so none depends on the reference's defect.

### Out of scope / deferred

- **The writes themselves**, which call these guards, are in the spec of what writes to each tracker:
  - GRD-01 (no delete operation, the only request write is its description), GRD-02 (the live item re-read just
    before its description is written), GRD-08 (weight read, never written) and GRD-12 (no comment written but the
    robot's reminders): for the delivery tracker, `providers.md` R4 and R12; for the requests, `providers.md` R40.
  - GRD-07 (the last 20 descriptions of an item saved locally before a rewrite), GRD-14 (the same for a request,
    after a re-read) and GRD-15 (a backup only when the text changes, and a failed backup never blocks the write):
    for the delivery tracker, the caller's side in `providers.md` R13; for the requests, `providers.md` R40; the store
    is `storage.md` R5.
  - Closing and reopening a work item: neither rewrites a description, so R1 to R5 have nothing to check and no backup
    is taken; the write lock (R11) asks for it what it asks of any write. In one change with a description that the
    guard refuses, the closing is not sent either: `providers.md` R10 and R12, `backlog.md` R22.
  - GRD-10 (the request-tracker write is opt-in, off by default, a section at the end with no link to work items):
    `links.md` R27 and R28; R8 and R9 are its pure parts.
  - Skipping the steering-section write of a finished request (the rest of GRD-11, which R10 decides): `links.md` R28.
  - The refusal message of the write lock, which says that the role is at fault and not the token (the message part of
    GRD-17), and the per-tracker capabilities a write requires: `providers.md` R14 for the delivery tracker, with the
    client hook that calls R11; the request tracker's (`project.manage` alone), `providers.md` R40. Setting and
    releasing the current role per HTTP request (the scoping part of GRD-18): `roles-permissions.md` R10.
- **What a refused or failed write does to a run**: GRD-22 (a failed request-section write does not fail the sync) and
  GRD-23 (a refused write is isolated to its item, in the sync and in the dependency engine): `links.md` R29 and R14
  for the sync; the dependency engine's part is `dependencies.md` R22.
- **The scheduled automation**: GRD-24 (WALL-E re-reads, defers and guards each rewrite): `dependencies.md` R22, which
  native WALL-E runs (`ci-robot.md` R5).
- **The list of repositories that may be written**, which holds the autonomous agents to their sandbox
  ([decision 0010](../decisions/0010-second-provider-github-issues.md), point 4): the access of each tracker,
  `product.md` R7, whose lock stands before every connector.
- **The profile keys** for the markers, the accepted spellings of the blocked-by heading, the timestamp texts and the
  finished statuses are in `profiles/profile.schema.json`, with the specs that read them: `dependencies.md`, `links.md`
  and `providers.md` R24. The guards take the values from their callers.
- **The text of the blocks** (their headings, rows and labels): display text, built by the connector slices; the
  guards only compare, place and escape it.
- **The shadow run** of this slice against real data is the one of the delivery tracker's writes, acceptance step A1
  of `providers.md`: the guards alone plan no write.

## 2. Technical solution

### Design

- `DescriptionGuard.kt`: `Markers` (with its `region` regex), `DescriptionRules` (the attachment patterns, the
  steering markers and the accepted spellings of the blocked-by heading of one tracker), `DescriptionProblem`
  (`Erased`, `LostAttachments`, `LostLines`), `descriptionProblems(old, new, rules)` (R1 to R5),
  `refusalMessage(problems)` (R5), and `blockedBySection(text, headings)`, the character range of the first
  section (R3), which the dependency engine reuses (`dependencies.md` R1).
- `ManagedBlocks.kt`: `TimestampLines` and `sameBlockContent(a, b, timestamps)` (R6), `replaceOrAppendBlock` (R7),
  `moveBlockToEnd` (R8), `textileCellText` (R9, R12), `isFinishedStatus` with its accent table (R10).
- `WriteLock.kt`: `writeAllowed(method, path, required, roleCapabilities, readOnlyPaths)` (R11).
- The conformance replay (`ConformanceReplayTest.kt`, `build.md` R9) lists `guards` among the started domains and
  replays the nine fixture files of `conformance/fixtures/guards/` against these functions; it takes the
  delivery tracker's attachment pattern from the GitLab connector and the request tracker's from the Redmine connector,
  and holds the reference's read-only path for the lock's own fixture.

### Data model and migrations

None.

### Interfaces

| Function | Parameters | Result |
|---|---|---|
| `descriptionProblems` | `old`, `new`: text or `null`; `rules`: `DescriptionRules(attachments: List<Regex>, steering: Markers, blockedByHeadings: List<String> = [])` | the problems, empty when the write is safe |
| `refusalMessage` | the problems | the sentence of R5 |
| `sameBlockContent` | two blocks, `TimestampLines(syncLinePrefix, modifiedRowLabel)` | true when equal after R6's normalisation |
| `replaceOrAppendBlock`, `moveBlockToEnd` | description or `null`, block, `Markers(start, end)` | the new description |
| `textileCellText` | text or `null` | the cell text |
| `isFinishedStatus` | status or `null`, the finished statuses | true when finished |
| `writeAllowed` | method, path, required capabilities, the role's capabilities or `null` for no role, read-only paths | true when the request may be sent |

The fixtures' neutral inputs map to these parameters: `steeringMarkers` to `Markers`, `section.heading` to
`blockedByHeadings` (a list of one spelling), `timestampLines` to `TimestampLines`, `roleCapabilities: null` to no role.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R5 | `DescriptionGuard.kt` | `GuardsTest.kt`, `ConformanceReplayTest.kt` |
| R6 to R10, R12 | `ManagedBlocks.kt` | `GuardsTest.kt`, `ConformanceReplayTest.kt` |
| R11 | `WriteLock.kt` | `GuardsTest.kt`, `ConformanceReplayTest.kt` |

### Decisions and pitfalls

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18): a fixture never demands a defect
  (`conformance.md` § Business rules). None of the nine guard fixtures lists one; the doubtful behaviours found while
  writing this slice were answered by the owner (§ "The owner's answers", below).
- **Instance values are configuration; the fixtures use neutral ones** (owner, 2026-12-18: "translate"): markers,
  heading, timestamp texts, finished statuses, capabilities and read-only paths are parameters, given by the case in
  the replay and by the profile or the connector in the application. Rejected: constants in the core.
- **Tracker syntax is a parameter, markup language rules stay in the core** (2026-12-18): the attachment patterns name
  a tracker's resources (an upload path, an `attachment:` link), so the connector declares them (decision 0005);
  Textile's escaping of a cell (R9) is a rule of the markup language, not of a tracker or an instance, so it is a
  function of the core. Rejected: the patterns in the core (a tracker assumed by the core), or an empty connector
  module for the request tracker before its slice.
- **One function per rule, shared by both trackers** (2026-12-18): the reference has two description guards and two
  change detections that differ only by their parameters; `descriptionProblems` and `sameBlockContent` serve both
  fixtures each. The two placements (R7, R8) stay two functions, as their behaviour differs.
- **A reference is the first group, else the whole match** (2026-12-18): an upload path or an attachment link compares
  whole (a file re-uploaded under the same name is another reference), an inline image by file name, which the
  `attachments` case of the request fixture requires. The name is the text after the last `:` then the last `/`; for
  an upload path whose file name holds a `:`, the reported name is cut at it (display only, no case shows it).
- **A team line is looked up in the whole new text** (2026-12-18), as the reference does on purpose: a line moved into
  a table cell of a managed region is kept. Its cost is question 1 of the owner's answers, below.
- **The timestamp line is matched on its prefix** (2026-12-18): the reference also requires the line to end with the
  `_` that closes its italics, a detail of the line its block builder writes; the rewrite's builder writes the whole
  line, so the prefix suffices. A hand-written line starting with the prefix without that closing is ignored here and
  counted by the reference; no case shows it.
- **Lines split at CR LF, LF and CR** (2026-12-18): the reference's line splitting also breaks at rarer separators
  (form feed, Unicode line and paragraph separators); a description holding one is checked on longer lines here.
- **Accents without a Unicode library** (2026-12-18): common Kotlin has no normalisation, so a table of the precomposed
  letters of Latin-1 and Latin Extended-A maps each to its base letter, and combining marks are dropped, as Kairos's
  `SearchFold` does with its own table (SKOHscripts/Kairos, `kmp/core`); letters that do not decompose (`ø`, `ł`,
  `œ`, `ß`) stay, as in the reference. The code carries a `shortcut:` comment.
- **The blocked-by section is found here, not in the dependency engine** (2026-12-18): the guard needs its bounds
  before the dependency engine exists; the dependencies slice reuses `blockedBySection` and replays its own fixture
  against it rather than parsing the heading twice.
- **Native pitfalls**: regions match with `[\s\S]*?` rather than a dot-matches-all flag, and the replacement of R7 is
  a lambda so that `$` and `\` in a block stay literal.

- **The owner's answers to the questions of this slice** (owner, 2026-12-18: every recommendation taken). The
  questions were recorded while writing the slice, each keeping the reference's behaviour until answered:
  1. *Short team lines are found too easily* (R3): a short line ("-", "Goal") is almost always found somewhere in the
     new text. Answer: keep the rule, which lets a line move into a table cell, and revisit after the shadow run if a
     loss slips through.
  2. *Two steering blocks become two copies of the new block* (R7). Answer: keep; two blocks only come from a hand
     copy, and replacing both keeps the guard's view consistent.
  3. *An empty finished status makes every request finished* (R10: every status starts with the empty text), which
     would silently stop every request write. Answer: the profile schema refuses an empty entry; applied by the
     settings slice, which brings the key.
  4. *`==` inside a cell's text ended the inert wrapper early* (R9), so the rest of the text was read as markup.
     Answer: a reference defect, fixed: `textileCellText` escapes `=` (R12), before the request-tracker connector
     slice writes cells. No fixture case depends on the defect.
  5. *The blocked-by heading loses the reference's accent tolerance*: the reference accepts its own heading with or
     without an accent, while the profile gives one heading compared ignoring case only, so a description using the
     other spelling would be read as team text. Answer: the profile lists the accepted spellings of the heading;
     applied by the dependencies slice, which owns the section (#70): `DescriptionRules.blockedByHeadings`, given by
     the caller until the profile key arrives (§ Out of scope).
  6. *Three small divergences from the reference*: the timestamp line matched on its prefix without the closing `_`,
     an upload path's reported name cut at a `:`, and lines split at CR LF, LF and CR only (the decisions above).
     Answer: keep them.
  7. *A read-only path is trusted on its path alone* (R11): the lock lets every request to a query endpoint pass, so it
     holds only while no connector sends a mutation there. Answer: the GitLab connector slice proves it by a test, or
     asks the lock per operation, whichever is smaller and true. Applied in `providers.md` R14: the connector sends
     nothing to the query endpoint, so it declares no read-only path, and a test shows that a POST there is locked like
     any write; the slice that adds the query endpoint client declares the path and proves that it builds queries only.
     Done on 2026-12-19 with the release notes (`providers.md` R28).

### Open questions

None.
