# Dependency engine

_Role: what a work item is blocked by, read from the blocked-by section of its description and merged with its native
links; whether a blocker still blocks, and the derived states that follow; the propagation of releases and priorities
along the dependencies; the blocked-by section that HERMES writes back, as pure functions of `core`; and the run that
reads a project through the connector, plans these steps in the reference's order and applies them item by item,
which the application and native WALL-E share; and what the work items and themes pages show of the dependencies:
the open items that declare a blocker, the order of the themes and the releases out of order. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Section.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Blockers.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Propagation.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Run.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/Panels.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/dependencies/RunEstimate.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/SyncPage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/DependencyPanels.kt`, and the `dependencies` keys of
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/profile/Profile.kt` and `profiles/profile.schema.json`. Tests:
`DependenciesTest.kt`, `DependencyRunTest.kt`, `DependencyPanelsTest.kt`, `RunEstimateTest.kt`, `SyncPageTest.kt`,
`DependencyPanelsPageTest.kt`, `ProfileTest.kt`, and the replay of `conformance/fixtures/dependencies/`
in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18, the pure engine (#70) and the run (#73), and on 2026-12-19 the requests in the
run (#110) and the run in the application, with its preview (#112), and on 2026-12-23 the panels of the work items
and themes pages (#114), and on 2026-12-25 the progress of a synchronisation and its time left (#113). The buttons
of "Synchronise" beside its title (a part of R30, #245) implemented on 2026-12-25. The link to a request declared by its
connector (R45, #288), and the keys that a profile may leave out (R46, R47, #349), implemented on 2026-12-27. Tickets:
#70, #73, #110, #112, #113, #114, #245, #288, #345, #349.

## 1. Business need

### Problem and goal

A team declares that a work item waits for another one, or for a stakeholder's request, in a "Blocked by" section of
its description or with the tracker's native "is blocked by" links. Today the reference implementation reads those
declarations, keeps the section tidy, marks the items that wait with a derived state, and raises the releases and
priorities of what blocks them, so that the work is done in the right order without anyone recomputing it by hand.
The generated script of the scheduled automation does the same in the delivery tracker's pipeline. This slice rewrites
the computations, written once in the core for the application and native WALL-E (plan, Phase 5, "Dependency engine
and native WALL-E"), with every text and tracker syntax given as configuration (decisions 0005 and 0006). The second
issue of the same plan slice (#73) adds the run: it reads the project through the connector, plans the steps in the
reference's order and applies them, so that native WALL-E replaces the generated script.

### Users and roles

- **Team members** declare blockers in a description, by hand or with native links, and read the section HERMES keeps.
- **Product owners and leads** rely on the derived states, releases and priorities the engine sets.
- **The run of the engine** (R15 to R24), called by native WALL-E (`ci-robot.md`) and later by the application, calls
  these functions and sends the writes they plan. No role is checked here: the write lock is the connector's
  (`providers.md` R14).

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
  it are removed, marks its requests lifted; a lifted request stays among the requests. In a product of several
  trackers, what names a work item of another project is taken out first, on a work-item row and in the free text, and
  gives that one beside the numbers (`product.md` R18): its number is none of the project's.
- **R45.** When HERMES looks for a link to a request in a text (R2, and the mentions of `machine-learning.md` R40), it
  takes what the connector of the request trackers declares, and asks the profile for nothing: for Redmine,
  `/issues/<n>` under any address, so that a row written before the tracker moved, or a link copied from another of its
  addresses, keeps its request. Redmine being the only connector, this also serves a profile that names no request
  tracker, as the one of a pipeline may be. A link that starts as the address of a request in the profile
  (`requestAddress`) is one too, whatever its shape, so that HERMES reads back the rows it writes; an address with no
  letter nor digit before the number, such as `#{id}`, adds nothing, since it would name every work item. Beside a
  GitHub repository, whose own links end the same way, only a link under an address of the profile names a request: the
  address of its request tracker (`requestTracker.apiUrl`) or `requestAddress`; without either, no link does. A link
  counts whether it starts with `http` or `https`, and in any case. A request that HERMES reads with the rest of the product stays one here;
  only the pages show the work item that it is (`product.md` R77).
- **R3.** When HERMES reads the rows already written in the table, it gives one row per blocker: its source, its number,
  its version, its status, and whether it is lifted (DEP-20). A current-format row gives the three cells after its
  source, in that order, a missing cell or a "-" being empty, and is lifted when its third cell is one of the lifted
  spellings, as in R2, a cell's `\|` being a `|` of its text; an older-format row gives only the version noted after
  each reference as ` _(<version>)_` (a reference being `[#<n>](<address>)` or a bare `#<n>`), with no status, not
  lifted. A blocker listed twice keeps its first row; without a section there is no row. A row that names a work item
  of another project gives no number of this one (`product.md` R18).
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
  marker, anywhere in the description, holding the numbers separated by commas; an empty marker records no link. The
  blockers of other projects are not merged: they stay as the section declares them (`product.md` R18). A link to a
  work item that moved to another tracker of the product (`product.md` R11) is merged as none: the section names the one
  it became, and the marker still records the link.
- **R6.** When HERMES decides the status of a work item that blocks another one, the status is "unread" when the
  blocker is not among the work items read, "closed" when it is closed, "development finished" when it is open with a
  label equal, in any case, to one of the near-final workflow states of the profile, and "open" otherwise; a blocker is
  lifted when its development is finished or it is closed, and an unread blocker counts as blocking (DEP-26, DEP-03).
  The status of a blocker of another project is read with the near-final states of its own tracker (`product.md` R18).
- **R7.** When HERMES decides whether a work item is blocked, a closed item never is; an open item is blocked when one
  of its request blockers is not marked lifted (R2), or one of its work-item blockers other than itself is not lifted
  (R6) (DEP-03, DEP-06). A blocker of another project counts as one of its work-item blockers (`product.md` R18). One
  that a person confirmed and that HERMES only knows counts on the pages, and in no run (`product.md` R71).
- **R8.** When HERMES puts the derived states of the open work items in line with R7, for each one it plans one change
  of labels (DEP-06): none when the profile gives no blocked label (derived states off); a blocked item without the
  blocked label, compared in any case, gets it; an unblocked item that has it loses it, as it is written, and gets the
  fallback state of the profile ("solvable") in the same change when no other workflow state of the profile remains
  on it and the profile gives one; otherwise nothing changes. The previous state is not restored, a blocker that goes
  back sets the label again, and a closed item is never changed. Only the items whose change is not empty are planned.
- **R40.** When HERMES computes the labels that a work item holds after a change of labels on a tracker with
  *exclusive scoped labels*, it takes the item's labels, drops those to remove, then adds each label to add in turn: a
  *scoped* label, one that contains a double colon, first drops the labels of its *scope*, the text before its last
  double colon, so that "state::step::two" replaces "state::step::one" and leaves "state::ready"; a label already
  there is not added twice, and the labels keep their order, a new one coming last (DEP-06).
- **R9.** When HERMES plans the propagation along the dependencies, it considers only the dependencies between two open
  work items read, a blocker that is not read or is closed propagating nothing (DEP-25). An item on a cycle of these
  dependencies (one that blocks itself, directly or through others) is reported among the cycles (sorted ascending);
  an item that a cycle blocks without being on one is not. The dependencies whose blocker is on a cycle are left out,
  so that a cycle member is never raised by the items it blocks and gives them nothing, not even a default priority,
  while those items propagate with the others; a dependency whose blocker is on no cycle still propagates, even when the item
  blocked is on a cycle (DEP-12).
- **R10.** When HERMES plans the priorities (DEP-09), level 1 being the highest and the lowest level being the size of
  the profile's priority scale (without a scale, no priority is planned: R47), every item on a dependency that R9 keeps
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
  `#<n>`; the addresses of the example are replaced first (`skeleton.md` R25). The sync marker records the numbers the
  caller gives, sorted ascending without duplicates, or else keeps the marker in place, if any. Writing the section of
  its own result again changes nothing. In a product of several trackers, a row per work item of another project that
  the section declares comes after them (`product.md` R18): its reference is the one its provider writes, on its web
  address, `[group/lib#7](<address>)`; its source is the name of the work items; its status is the one of R6 or, for
  one that nobody knows, the one its row already said, and an unknown one blocks. A blocker that a person confirms
  between two trackers is added as one line, the rest of the text left as it is (`product.md` R73).
- **R14.** When HERMES puts the section into the description (DEP-21), with a steering block present (its start marker
  found), the section goes just above it: an existing section is removed first, without the steering block when the
  block starts inside it, and the text before, the section and the rest from the block on are joined by a blank line,
  with a line break at the end. Without a steering block, an existing section is replaced where it stands, the text
  before and after it each joined by a blank line; without a section, it is appended after the trimmed text and a
  blank line, with a line break at the end, or is the whole text of a blank description. A description without a
  section, to which neither a blocker nor a native link is given, is returned unchanged: no empty section is created.

#### The run

- **R15.** When the run starts, HERMES reads every work item of the project, open and closed, through the connector
  (BOT-11), then the project's milestones when the tracker has milestones; a read that fails stops the run with the
  connector's error, before anything is planned or written. It then plans the steps on its own copy of the items read,
  each step seeing the labels, milestone and description that the earlier ones planned, in the reference's order
  (DEP-28): ancestor labels and must-have milestone (R16), native link mirror (R17), propagation (R18), section
  normalisation (R19), derived states (R20). Nothing is written while planning. The reference's first step, adding the
  request blockers of tracked links, is R28, planned before the others.
- **R16.** When the profile gives the theme family (a label prefix and a separator), HERMES plans, for every item read,
  open or closed, the ancestors of its theme labels that it does not carry (DEP-11): a theme label starts with the
  prefix and the rest does not start with the separator; for a rest `a<sep>b<sep>c`, the ancestors are `<prefix>a`
  and `<prefix>a<sep>b`, each planned once, in the order of the labels, when the item does not carry it exactly. When
  the profile gives the must-have label and milestone, an item that carries that label exactly and has no milestone
  gets that milestone (DEP-10), when a milestone of that title was read; otherwise the run notes once "milestone
  "<title>" not found: the must-have milestone is not set" and creates nothing (BOT-14). Both parts go in one write per
  item, journaled "ancestor labels <label>, <label>" and "milestone "<title>"", joined by "; ".
- **R17.** When the profile's mirror is on (the default) and the tracker has links, HERMES plans, for every open item,
  the native "is blocked by" links that make the section and the native links agree (DEP-05, DEP-24, BOT-12). It reads
  the item's links and keeps those to another item of the item's own project; when they cannot be read, it notes
  "links of #<n> unreadable (<error>): synchronisation deferred" and plans nothing for that item. The blockers wanted
  are R5's merge of the section's work items, the "is blocked by" links and the sync marker, the item itself left
  out. For each blocker wanted without such a link: when the item already "blocks" it, the run notes "#<n> and #<m>
  block each other: the native link is not created"; otherwise it plans the link, journaled ""blocked by" link to
  #<m>", preceded, when a "relates to" link joins them and the tracker has "related links" (`providers.md` R9), by that
  link's removal, the journal ending with " (replaces "relates to")". As R5 keeps every native link, the mirror never
  removes an "is blocked by" link: a blocker leaves only when a person removes the link. Then it writes the section
  (R13) with the blockers wanted, each row keeping the status it says, and a sync marker recording the links expected
  after these writes; when the result is not equivalent to the description (R4), it plans the rewrite, journaled
  "blocked-by section: " followed by the blockers added (`+#<m>`) then removed (`-#<m>`), separated by ", ", or
  "blocked-by section synchronised with the native links" when the list is the same.
- **R18.** When HERMES plans the propagation, it builds each item from its copy (the section's blockers, the priority
  of R12, the title of its milestone as its release), plans R9 to R12 with the request versions of R24, and notes the
  cycles, "cycle: #<a>, #<b> keep their values", and each tie, "#<blocked> and its blocker #<blocker> are both at the
  top priority" (DEP-12). Each change becomes R12's write, the milestone by the ID of the milestone of that title read
  by R15; a release without one is not set and the run notes "milestone "<title>" not found: not set on #<n>"
  (DEP-08, BOT-03, BOT-14), unless R44 creates it. The write is journaled "propagation: " then "milestone "<title>"
  (<cause>)", or "milestone "<title>" instead of "<old title>" (<cause>)" for an item that had a milestone, and
  "priority <label> (<cause>)", joined by "; ", the causes being "one level above #<a>, #<b> that it
  blocks", "default priority of an item in a dependency", "release of its blocker #<b>", "release required by a
  request blocker" and "version prefix added" (DEP-07, DEP-09, DEP-25).
- **R19.** When HERMES normalises the sections, for every item read, open or closed, it writes the section (R13) with
  the section's own work-item blockers and their statuses (R6) among the items as planned, the sync marker kept
  (DEP-02, DEP-20, DEP-26); when the result is not equivalent to the description (R4), it plans the rewrite, journaled
  "blocked-by section normalised". An item gets at most one description write per run, R28's apart: when R17 planned one, the
  normalised text replaces that write's text and its journal ends with ", normalised".
- **R20.** When HERMES puts the derived states in line, for every open item, it plans R8's change of labels from R7 on
  the items as planned (DEP-06), journaled ""<blocked label>" set" or ""<blocked label>" lifted", the latter followed
  by ", moved to "<fallback state>"" when the fallback state is added. A scoped label that the change adds takes the
  item's other labels of its scope with it: HERMES adds to the change the removal of every label that R40 would drop
  from the item as planned, so that the run leaves the same labels on a tracker that has exclusive scoped labels and
  on one that has not (decision 0005), and the preview of a run shows the state that the blocked label replaces.
- **R21.** When the tracker lacks a capability (decision 0005), the run plans nothing that needs it: without labels, no
  ancestor label (R16), no priority (R18) and no derived state (R20); without milestones, no milestone (R16, R18) and
  no note of a missing milestone; without links, no mirror (R17), the section alone declaring the work-item blockers;
  without description writes, no section rewrite (R17, R19, R28). A write left with nothing to send is not planned.
- **R22.** When HERMES applies the planned writes, in the order its caller gives, it sends each one through the
  connector on its own (GRD-23): a link creation, after the removal of the "relates to" link it replaces; a change of labels and milestone, in one write; a description rewrite, guarded (GRD-24): the item is read
  again just before, and when its description is no longer equivalent (R4) to the one read by R15, the write fails
  with "the description changed since it was read: rewrite deferred to the next run"; the sync marker of a rewrite
  planned by R17 is set to the item's "is blocked by" links of its own project, read just then and sorted, so that a
  link that failed is tried again at the next run; a text that this marker makes equivalent (R4) to the live one is not
  sent, and the write counts neither as sent nor as failed; then the connector guards the text against the live one
  (`providers.md` R12) and may refuse it. A write that fails, for any error the connector gives, keeps that error,
  and the next writes are sent, those of the same item included; a cancellation stops the run.
- **R23.** When the run has planned, it gives its caller the journal (DEP-13): the number of items read, the notes in
  the order found, and each planned write with its item, its step and its text from R16 to R20 and R28, which says what
  changes and why; the text of a note or of a write is given as its kind and the values of its sentence, a value
  being a text of its own in a composed one (a milestone and its cause), with the whole sentence in English; the
  caller counts the writes of each step for its summary (DEP-28). The journal also holds the work items read, each with the labels, the milestone and the description the plan leaves it, which the
  reminders of WALL-E read (`ci-robot.md` R8). Once applied, each write carries its error, or none when it was
  sent. The synchronisation page keeps the journal as history (`history.md` R4).
- **R24.** When the run is given the versions of request blockers, by request number, the propagation uses them (R11).
  Native WALL-E has no access to the request tracker and gives none, as the reference's script does: a request blocker
  then requires no release, and its row keeps the version, status and lifted state it says (R2, R13).
- **R26.** When the run is given what is known of requests, by request number (the version, the status, whether the
  request is resolved, the subject and the batch), the normalisation (R19) writes each request row whose request is
  known with that version and that status, lifted when the request is resolved and blocking when it is not, so that a
  request that is reopened blocks again (the request part of DEP-03, DEP-23); a request that is not known keeps what
  its row says (R13). The propagation uses the versions known this way with those of R24, for a resolved request as
  for the others (R11).
- **R27.** When the profile gives the texts of a context table (`requestContext`) and a request of a section is known
  (R26), the normalisation writes its context table between the context markers: the title, in which `{link}` is the
  request's reference as R13 writes it, a blank line, then a table of two columns with one row for the subject, the
  status, the target version and the batch, each value written as a cell of R13 (DEP-04). A request that a link ties
  to that work item gets none, and the one it had is removed: its context is the steering block's (`links.md`).
  Without the texts, or for a request that is not known, the context table stays as written (R13).
- **R28.** When the run is given the requests that the links tie to each work item, it plans first, for every item
  read, open or closed, the addition to its section of each of these requests that is known (R26), not resolved and
  not declared by the section, as a blocking row after the declared requests (the first step of DEP-28); the write
  is journaled "request blockers from the links: " followed by the requests added (`+#<r>`), separated by ", ". The
  run never removes a request row. The later rewrite of the same item (R17, R19) is planned on the result of this
  write and, when the write fails, is deferred by R22.
- **R29.** When the application plans the run, it gives it what it knows of the requests (R26): for each request of
  a link that was read at least once, the version, the status, the subject and the batch kept on the link, resolved
  when it has a closing date or a status that triggers the solvable state (`links.md` R11); then, when the key of the
  request tracker is known, for each other request that a cached description declares, what the request tracker
  answers, a request that cannot be read staying unknown (the reading of DEP-23). It also gives it the requests of
  the links of each work item (`links.md` R15).
- **R30.** When `POST /sync` is requested, HERMES does in order, one such operation at a time: the reads of the sync
  of the requests (`links.md` R8 to R14), when the key of the request tracker is known, and the plan of its writes;
  the refresh of the cache (`storage.md` R16); then, when the refresh succeeded and the profile holds the
  `dependencies` object, the plan of the run (R15, R29) on what these writes would leave; then it sends the writes of
  the links and those of the run, in the planned order (R22), and refreshes again when the run sent one, so that the
  pages show what was written (PRV-07). While the dry run is on, or above 50 writes, it sends none and shows them
  (`dry-run.md` R6 to R9). On a tracker that HERMES only reads, it reads, plans no write, and its page names
  the reads only (`product.md` R7).
  A refresh or a plan that fails is said in the notice, as "Dependency run impossible:
  <error>" for the plan, and written on the standard error after "sync: "; what to do about a refresh that failed ends
  the notice (`providers.md` R46); the notes of the run are written there as
  "sync: note: <note>", and each write that failed as "sync: #<n>: <text>: <error>". HERMES then redirects (303) to
  `/sync`, whose notice holds the sentence of the request sync, the sentence of the refresh, then "Dependency run: <w>
  writes sent, <f> failed (<a> request blockers, <b> ancestor labels and must-have milestone, <c> native links, <d>
  propagation, <e> blocked-by sections, <g> derived states)." or "Dependency run: nothing to write." (the summary of
  DEP-28). A form sent from another origin gets 403. `GET /sync` is the page of the operation: beside its title
  (`application-theme.md` R10), "Synchronise everything", the main button of the page, and "Preview the
  synchronisation", a neutral button, when the dry run of a tracker that it writes to is off and the profile has dependency settings or a
  request tracker; then the state of the dry run in its card (`dry-run.md` R4); under "What it does", the three steps in
  order, the requests, the refresh and the run, a step that the profile leaves out saying why on a line under it, in
  the secondary colour: "No key for the request tracker: …" and its link (`links.md` R7) or "The profile names no
  request tracker: the requests are left out." for the first, "The profile has no dependency settings: the dependency
  run is left out." for the third. The navigation of every page gains "Synchronise". In a product of several trackers,
  one synchronisation covers them all, and the page names each (`product.md` R4, R7, R8).
- **R31.** When `GET /sync/preview` is requested, HERMES plans the run (R15, R29) and writes nothing; with a request
  tracker, it first plans the sync of the links, and the run on what that sync would leave, under the heading
  "Dependency run" (`links.md` R24). The page, "Preview of the synchronisation", has "Back to "Synchronise
  everything"" beside its title, a neutral button. It counts the planned writes in a card of figures
  (`application-theme.md` R11): "writes planned" ("write planned" for one), then by kind, "writes of the links" with
  a request tracker, and one figure per step of the run, in their order, a step without a write showing 0; under the
  figures, in the secondary colour, what was read: the sentence of the requests, then "<n> work items read." ("1
  work item read.", "No work item read."). It lists the notes under "Notes", and shows the planned writes in order,
  one row each: the work item, "#<n>" in the monospace, linking to its web address and followed by its title when
  the cache knows it, the step, and what would change with its cause, the journal text of R16 to R20 and R28
  (DEP-14, DEP-29), the lines of a description that would change being folded in the row (`dry-run.md` R10). Nothing
  planned shows "Nothing to write."; a read that fails shows "Dependency run impossible: <error>"; a profile without
  the `dependencies` object shows the sentence of R30 in place of the run. In a product of several trackers, the page
  has a block for each (`product.md` R43).
- **R41.** When `POST /sync` is accepted, HERMES runs the synchronisation of R30 apart from the request, so that it
  goes on to its end whatever becomes of the page that asked, and waits for it one second: ended by then, it answers
  as R30 says; else it redirects (303) to `/sync/progress`. While a synchronisation runs, another `POST /sync` starts
  none and redirects there too, and the page `/sync` shows, in place of its buttons, beside its title, "A
  synchronisation is running." and the link "Follow it". When it ends, its notice waits for the next display of `/sync`, or the writes it held back
  for their page (`dry-run.md` R7, R9). A synchronisation that stops on an error R30 does not name says "The
  synchronisation stopped: <error>. The history says what was done." in that notice, and "sync: <error>" on the
  standard error. An error without a message is "an unexpected error" in the notice; its class is on the standard error
  alone.
- **R42.** When `GET /sync/progress` is requested while a synchronisation runs, HERMES shows the page
  "Synchronisation in progress", which the browser loads again every two seconds, without script: the step in
  progress, "Starting", "Reading the requests", "Reading the project", "Planning the dependency run", "Sending the
  writes" or "Reading the project again"; the time since it started; a progress bar and the time left (R43); the
  sentence "The synchronisation goes on if you leave this page: its result is in the history."; and the link "Back to
  Synchronise". When none runs, it redirects (303) to where the last one ended, `/sync` or the page of what was held
  back, and to `/sync` when none ran since HERMES started (PRV-08). In a product of several trackers, the step says
  which one it is about (`product.md` R8).
- **R43.** When a synchronisation reaches its end with its refresh succeeded, HERMES keeps how long it lasted, from
  the moment it had its turn, under its kind: "sent" when it sent its writes or had none to hold, "planned" when it
  held them back, as the dry run and the cap do. It keeps the five latest of each kind in the settings of the project
  (`storage.md` R17); one that fails its refresh or stops keeps nothing. The estimate of a synchronisation is the
  mean of what is kept for the kind it starts as, "planned" while the dry run is on and "sent" otherwise, rounded to
  the second, a duration of zero left out; without any, there is none (PRV-09). With an estimate, the bar of R42
  stands at the time spent over the estimate, 99 % at most, and the page says "About <time> left: the earlier runs
  lasted <time> on average.", or, once the estimate is spent, "Longer than the earlier runs, which lasted <time> on
  average."; without one, the bar has no value and the page says "No earlier run to learn from: the time left is
  shown from the next one.". A time reads "<s> s" under a minute, "<m> min <ss> s" from there. A product of several
  trackers keeps its durations as one (`product.md` R8).
- **R44.** When the profile asks for it (`createMissingReleases`) and R18 needs a release that has no milestone and
  whose title ends with the suffix of the release convention, the run of the application plans its creation, once,
  before the write of the first item that needs it: a milestone of that title, due the number of working days of the
  profile (`newReleaseDays`, 50 without it) after the day of the run, Saturdays and Sundays left out (DEP-08). The
  creation is a write of the propagation, of that item, journaled "milestone "<title>" created, due <date>"; the writes
  of the items that need the release follow, set it by the identifier that the tracker gave, and no note is made. When
  the tracker refuses the creation, the error is kept with it (R22), and each of these items gets the rest of its
  change, its write failing with "the milestone was not created, so it is not set"; the next run tries again. WALL-E
  gives the run no day, and so never creates a milestone (BOT-03).
- **R32.** When the application shows a note or a write of the run, in the preview (R31), on the page of what was held
  back (`dry-run.md` R8) or in the history (`history.md` R4), it words it in the language of the profile
  (`work-queues.md` R35), from its kind and its values, with its causes. The standard error (R30) and WALL-E
  (`ci-robot.md`) keep the English sentence.

#### The panels of the pages

- **R33.** When HERMES reads the dependencies between themes, it looks at each open work item that still waits for a
  work-item blocker (R6), the item itself left out and an unread blocker counted, and at the themes that the labels
  of each item give (`work-queues.md` R20), each theme once (DEP-15). Such an item counts once as blocked in each of
  its themes; each of these blockers counts once as blocking in each of its own themes; and each theme of a blocker
  blocks each other theme of the item, a dependency kept once and listed by blocker, then by theme blocked. A
  dependency inside one theme counts its items and gives no dependency between themes; a closed item, a lifted
  blocker and a request give nothing.
- **R34.** When HERMES orders the themes by the dependencies of R33, a theme on a cycle of these dependencies (one
  that blocks itself through others) is reported among the cycles, sorted by name, and is in no order; every other
  theme that a dependency names comes after each theme that blocks it, directly or through others, a cycle
  included. Among the themes that can come next, the one that blocks the most themes comes first, then the first by
  name. A theme that no dependency names is not in the order (DEP-15).
- **R35.** When HERMES lists the blocked items, it lists, by number, each open work item that declares a work-item
  blocker other than itself or a request blocker: its work-item blockers that still block (R6), an unread one
  included, and those lifted, in the order declared; its request blockers not marked lifted and those marked lifted
  (R2). The item is blocked when a work item or a request still blocks it (R7), and can be unblocked otherwise
  (DEP-16).
- **R36.** When HERMES looks for the releases out of order, it reports each pair of an open work item with a release
  and one of its work-item blockers that is read, open and has a release whose version is higher (R11's
  comparison), whether its development is finished or not: the item, its release, the blocker and the blocker's
  release. The pairs are sorted by the version of the blocked item's release, then by its number, then in the order
  declared (DEP-17).
- **R37.** When the work items page or the themes page is shown and an open work item of the cache declares a blocker
  (R35), whatever the filter of the page, it shows a folded panel "Dependencies" (DEP-16), a folded panel of the theme
  (`application-theme.md` R11). The line of its title says how many items are blocked, "<n> blocked items", and
  "cycle" after " · " when themes are on a cycle (R34). Unfolded, it says which section the blockers are read from,
  and the links too in a product of several trackers, and when a blocker no longer blocks, then lists the items of R35
  in a table "<n> open work items with blockers": the item, "#<number>" linked; its title; its themes, when the
  profile names theme labels; what still blocks, then what is lifted, each work item as "#<number>" linked, followed
  by "(not in the cache)" when it was not read and then linked by the profile's work item address, those of other
  projects after them (`product.md` R18, R19), each request as "request #<number>" linked by the profile's request
  address, separated by commas; the day the item became blocked, when the cache holds it (`storage.md` R19); and
  "blocked", in an amber chip (`application-theme.md` R8), or "can be unblocked". Without such an item, or without the
  `dependencies` object of the profile, there is no panel.
- **R38.** When the panel of R37 is shown and themes are on a cycle, it names them and says that removing one of
  their dependencies orders them. On the themes page, when the order of R34 holds a theme, the panel also shows
  "Recommended order": the themes in that order, each linked to its report (`themes.md` R8), followed by "blocks
  <n> times" when its items block others (R33) and "<n> items waiting" when some of its items wait (DEP-15). The
  work items page shows no order.
- **R39.** When the work items page is shown and R36 reports pairs, it shows, above the panel of R37, the heading
  "<n> work items blocked by a later release", a sentence that says what to do, and a table of the pairs: the
  blocked item, "#<number>" linked, and its title; its release; the blocker, the same way; the blocker's release
  (DEP-17). Without a pair there is nothing; the themes page never shows it.

#### The settings

- **R25.** When a profile holds the `dependencies` object, HERMES validates the keys that it gives, none of which is
  required (R46), as it validates the others (`skeleton.md` R6), every problem listed: every text and marker of
  § Interfaces is non-empty, the sync marker holds `{ids}`, the start marker of a context table and each address hold
  `{id}`, there are exactly five column titles and at least one lifted word; the texts of a context table, when given,
  are a title holding `{link}`, two column titles and four field names. The run reads its texts, markers, states, scale,
  suffix, theme family, must-have pair and mirror switch from there (decision 0006). The key `requestLink`, the pattern
  of a link to a request until 1.0.0, is no longer used (R45): a profile may still hold it, whatever its value
  (`skeleton.md` R6).
- **R46.** When the `dependencies` object leaves a key out, HERMES takes its default (§ Interfaces, "Profile keys"), so
  that a profile holds only the words that its team changes. The words, the column titles and the markers have those of
  the example profile. The headings, the near-final states, the workflow states and the priority scale are empty, as
  each of these lists may also be given, and the release convention has no suffix: HERMES does not guess the words of a
  team, and R47 says what stops without them. A profile without the object has the same defaults on the pages, which
  only read, and no run (§ Errors).
- **R47.** When a step rests on a key that the profile leaves out, or gives empty, it writes nothing and notes nothing:
  - without `headings`, nothing says what blocks a work item, nor that nothing does. The run adds and rewrites no
    section (R17, R19, R28), reads and creates no native link (R17), and neither sets nor lifts the blocked label (R20);
    the edit page has no "Blocked by" (`backlog.md` R13); a link with another project blocks nothing (`product.md` R18);
  - without `priorityScale`, it plans no priority and names no tie (R10);
  - without `releaseSuffix`, it plans no release: the propagation sets, corrects and creates no milestone (R11, R44);
  - without `workflowStates`, nothing says whether a work item has another state: the one that loses the blocked label
    gets no fallback state (R8), and a synchronisation gives no solvable state (`links.md` R11);
  - without `themes`, `mustHave` or `blockedLabel`, R16 and R8 say it.

### Business rules and data

- **Configuration** (decision 0006), read from the profile's `dependencies` object (R25, § Interfaces): the
  accepted spellings of the heading and of the lifted word (the first one written), the names of the two sources, the
  blocking word, the five column titles, the three status words of a work-item blocker (open, development finished,
  closed), the help sentence, the start and end markers of the table, the sync marker (`{ids}` standing for the
  numbers), the context markers (`{id}` in the start marker standing for the request's number), the near-final
  workflow states, the workflow states, the blocked label and the fallback state, the priority scale (labels from the
  highest level), the suffix of the release convention, the markers of the steering block (`guards.md` R7), the
  addresses written in links, the theme family, the must-have label and milestone, and the mirror switch. The pure
  functions take them as parameters, so the tests and the replay give their own. The fixtures' neutral values: heading
  `Blocked by`, sources `Request` and `Tracker`, lifted word `lifted`, context markers
  `<!-- BLOCKERS:CONTEXT {id} -->` and `<!-- BLOCKERS:CONTEXT:END -->`, suffix ` - maintenance`.
- **Tracker syntax** (decision 0005, `guards.md` § Decisions, "Tracker syntax is a parameter"): a work-item link and a
  request link are patterns whose first group is the number (for the reference trackers, `/-/issues/<n>` or
  `/-/work_items/<n>`, and `/issues/<n>`); the addresses written in links are templates with `{id}`, from the profile.
  Each connector declares its own: `GitLabTracker.WORK_ITEM_LINK`, `GitHubTracker.workItemLink` (`/issues/<n>` after the
  path of the repository) and `RedmineTracker.REQUEST_PATH` (what stands before the number of a request), which the
  pages and WALL-E take from the providers of the profile (R45, `providers.md` § Design).
- **The run** works on a copy of the items read: a planned change updates the copy (labels removed then added, the
  milestone's title, the description), so each step sees the earlier ones, in planning and in plan mode alike; the
  answers of the connector are not read back, since a connector in plan mode answers the item unchanged
  (`providers.md` R15). A **write** of the run is either a link creation (with the "relates to" link it replaces) or
  one change of labels, milestone and description, on one item.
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
- Beside a GitLab project, a link that ends in `/issues/<n>` and belongs to neither tracker, such as the one of an issue
  on GitHub: read as a request (R45).
- An item listed as its own blocker: ignored by R7; R9 reports it among the cycles, as the reference does.
- A blocker that is not read: blocking (R6, R7), propagates nothing (R9), and keeps the status its row says (R13).
- A request blocker without a known version: no release required (R11).
- An empty priority scale: no priority is planned, as there is no lowest level (R47); a scale of one level ties every
  blocked item at level 1 with its blocker.
- Hundreds of items: the cycles of R9 are found by one search per item, and the fixed points of R10 and R11 run at
  most as many passes as items plus two, each search and each pass linear in the dependencies; a description is read in time linear in its length times its number of lines.
- The project cannot be read, or its milestones: the run stops before any write (R15). An item's links cannot be read:
  a note, and that item's mirror waits for the next run (R17).
- A milestone that does not exist: a note, and the rest of the write is sent (R16, R18); that of a release is created
  when the profile asks for it (R44).
- Two items that block each other natively: no link is created, a note (R17).
- A link to another project: never touched, and not a blocker of the mirror (R17).
- A description changed by a person between the read and the write: the rewrite fails and waits for the next run, the
  other writes go on (R22). A rewrite that the guard refuses: the connector's refusal, as a failed write (R22).
- A link creation that fails: the sync marker records the links really present, so the next run tries it again (R22).
- A tracker without labels or links (the in-memory connector): what needs them is left out (R21).
- A tracker without exclusive scoped labels: the blocked label still replaces the state of its scope, since the
  change removes it (R20). A blocked label without a double colon has no scope and replaces nothing, on any tracker.
- An item that already bears the blocked label beside another label of its scope, as a run before this rule left it
  on a tracker without exclusive scoped labels: nothing is planned while it stays blocked; once unblocked it loses
  the blocked label and keeps the other (R8).
- A profile without the `dependencies` object: the run cannot be built; its caller says so (`ci-robot.md`).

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
- R45: beside GitLab, the requests linked in a section keep their rows through two runs: without request tracker, with
  the tracker and the address of the links, and with an address of another shape; a number alone stays a work item, even
  when the address of the profile is one (`DependencyRunTest.kt::keepsTheRequestsOfTheProfile`). Beside GitHub, the
  address of the request tracker and the one that the profile writes, an issue of another repository, and no address
  (`GitHubTrackerTest.kt::namesARequestByAnAddressOfTheProfile`). The fixtures of R2 and R3 replay with the path that
  the connector declares.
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
- R40: a scope replaced, a nested scope, a label without scope, a label already there, a removal with an addition,
  and the removals that a change gains from it (`DependenciesTest.kt::replacesTheLabelsOfAScope`); the fixture
  `dependencies/applyLabelChange.json` replays.
- R9: closed and unread blockers, cycles, items downstream of a cycle and between two cycles, a blocker outside a cycle
  (`DependenciesTest.kt::leavesCyclesAndClosedItemsOut`); the fixture `dependencies/propagationPlan.json` replays.
- R10: one level above, never lowered, chains, ties, default priority, causes
  (`DependenciesTest.kt::raisesBlockersOneLevelAbove`); the fixture `dependencies/propagationPlan.json` replays.
- R11: blocker releases by version, request versions, prefix harmonised on open items only, never lowered, causes
  (`DependenciesTest.kt::propagatesReleases`); the fixture `dependencies/propagationPlan.json` replays.
- R12: the plan's order, the labels swapped, the milestone by ID or left out, no write for nothing
  (`DependenciesTest.kt::turnsAPlannedChangeIntoOneWrite`).
- R13: rows, kept values, statuses, contexts, the sync marker, links, escaping, idempotence
  (`DependenciesTest.kt::writesTheSectionFromTheProfileTexts`).
- R14: above the steering block, in place, appended, alone, unchanged without dependency
  (`DependenciesTest.kt::placesTheSection`).
- R15: one scenario on the GitLab connector's stub plans the five steps in order, each seeing the earlier ones
  (`DependencyRunTest.kt::plansTheStepsInOrder`); a project that cannot be read stops the run before any write
  (`DependencyRunTest.kt::stopsWhenTheProjectCannotBeRead`).
- R16: ancestors once and in order, closed items included, the must-have milestone set or noted missing
  (`DependencyRunTest.kt::addsAncestorLabelsAndTheMustHaveMilestone`).
- R17: a link created, one replacing "relates to", a mutual block noted, a native link brought back into the section,
  another project's link and the item itself left alone, unreadable links noted, the section rewritten with its marker,
  the mirror switched off
  (`DependencyRunTest.kt::mirrorsTheNativeLinks`).
- R18: priorities and releases with their causes and the milestone an item leaves, a cycle and a tie noted, a missing
  milestone noted
  (`DependencyRunTest.kt::propagatesPrioritiesAndReleases`).
- R44: two releases created once each with their due date and set on three items, a creation refused, the option off, no
  day given (`DependencyRunTest.kt::createsTheMissingReleases`); the preview, the creation and the history of a
  synchronisation (`SyncPageTest.kt::createsTheMilestoneOfARelease`).
- R19: a closed item normalised, a mirror rewrite and its normalisation in one write
  (`DependencyRunTest.kt::rewritesADescriptionOnce`).
- R20: the blocked label set, lifted, lifted to the fallback state, the state it replaces removed with it, and the
  same labels left on a synthetic tracker with and without exclusive scoped labels
  (`DependencyRunTest.kt::setsAndLiftsTheBlockedLabel`).
- R21: on the in-memory connector, without labels and links, only milestones and descriptions are planned
  (`DependencyRunTest.kt::leavesOutWhatTheTrackerLacks`).
- R22: a failed write keeps its error and the next ones are sent; a changed description is deferred; the marker
  records the links present; a link refused at every run sends no description; the connector in plan mode records the same writes as the stub receives
  (`DependencyRunTest.kt::appliesEachWriteOnItsOwn`, `DependencyRunTest.kt::defersAChangedDescription`,
  `DependencyRunTest.kt::sendsNoDescriptionForARefusedLinkAlone`,
  `DependencyRunTest.kt::plansTheSameWritesInPlanMode`).
- R23: the journal's count, notes, steps, texts and planned items (`DependencyRunTest.kt::plansTheStepsInOrder`,
  `DependencyRunTest.kt::appliesEachWriteOnItsOwn`).
- R24: with a request version given, the release it requires; without, none
  (`DependencyRunTest.kt::propagatesPrioritiesAndReleases`).
- R26: a known request's row with its version and status, lifted when resolved and blocking again when reopened, an
  unknown one kept (`DependenciesTest.kt::refreshesRequestRows`); in the run, with the release its version requires
  and the blocked label that follows (`DependencyRunTest.kt::followsTheRequests`).
- R27: the context table written, escaped, replaced, removed for a linked request, kept without the texts
  (`DependenciesTest.kt::writesTheContextTable`); in the run (`DependencyRunTest.kt::followsTheRequests`).
- R28: the requests added once, a resolved one, an unknown one and a declared one left, the journal, the later
  rewrite planned on the result (`DependencyRunTest.kt::addsTheRequestBlockersOfTheLinks`).
- R29: a request known from its link, resolved by its date or its status, a link never read, a request read from
  the request tracker, one that cannot be read (`SyncPageTest.kt::gathersWhatIsKnownOfTheRequests`).
- R30: the three phases in order and their notice, the cache after the writes, the notes on the standard error, a
  failed refresh with what to do about it, the page with its buttons beside the title and its steps, a profile without
  dependency settings, without the key of the request tracker and without request tracker, 403
  (`SyncPageTest.kt::synchronisesEverything`).
- R41: a synchronisation that outlasts the wait answers the progress page and goes on, a second one starts none,
  the page "Synchronise" names the one that runs, the notice waits for its end, and one that stops says why, without
  the class of the error
  (`SyncPageTest.kt::followsALongSynchronisation`).
- R42: each step in turn, the time since the start, the bar, the reload and the two sentences, then the return to
  where it ended, and to "Synchronise" when none ran (`SyncPageTest.kt::followsALongSynchronisation`).
- R43: the mean of the five latest of a kind, a zero left out, none without a run
  (`RunEstimateTest.kt::estimatesFromTheLatestRuns`, and the replay of `providers/runEstimate.json` in
  `ConformanceReplayTest.kt`); the five latest of each kind kept (`RunEstimateTest.kt::keepsTheLatestRunsOfEachKind`);
  a duration kept by kind, a failed refresh that keeps none, the estimate of the kind
  that starts, the bar and its three sentences (`SyncPageTest.kt::learnsHowLongASynchronisationLasts`).
- R31: the figures by kind and what was read, the rows of the preview, the notes, nothing written, nothing to
  write, a failed read (`SyncPageTest.kt::previewsTheRun`).
- R32: every kind of text has its sentence in both catalogues, the English one being the run's own, and a note and a
  composed write with its causes are worded in French once the profile says so
  (`TextsTest.kt::wordsTheTextsOfTheRun`); the preview and the history of a profile in French show the writes in
  French (`SyncPageTest.kt::wordsTheWritesInTheLanguageOfTheProfile`); a value that looks like a placeholder is
  kept as written (`DependencyRunTest.kt::fillsTheSentenceOfANoteOnce`).
- R33: the counts by theme, several themes on both sides, an unread blocker, a lifted one, a closed item, an item
  that names itself, a dependency inside one theme (`DependencyPanelsTest.kt::readsTheDependenciesBetweenThemes`);
  the fixture `dependencies/themeDependencyOrder.json` replays.
- R34: the theme that blocks the most first, then by name, a chain, a cycle reported apart with a theme that blocks
  it and themes that wait for it ordered around it, nothing to order
  (`DependencyPanelsTest.kt::ordersTheThemesBlockersFirst`); the same fixture replays.
- R35: what still blocks and what is lifted in the order declared, a request alone, everything lifted, an item that
  names itself, a closed item, the order by number (`DependencyPanelsTest.kt::listsTheOpenItemsThatDeclareABlocker`);
  the fixture `dependencies/blockedItems.json` replays.
- R36: a later release, an equal one, a title that is not a bare version, an undated, closed or unread item, a
  blocker whose development is finished, the three sort keys
  (`DependencyPanelsTest.kt::reportsTheBlockersOfALaterRelease`); the fixture `dependencies/versionInversions.json`
  replays.
- R37: the summary, the sentence, the caption, every cell of the table and its links, on a filtered page; no themes
  column without theme labels; no panel without the `dependencies` object or without an open item that declares a
  blocker, on both pages (`DependencyPanelsPageTest.kt::listsTheBlockedItemsInAFoldedPanel`).
- R38: the order with its links and counts on the themes page, the cycle named on both pages, neither without a
  cycle or a dependency between themes (`DependencyPanelsPageTest.kt::givesTheOrderOfTheThemesOnTheirPage`).
- R39: the heading, the sentence and the row, nothing with equal releases, nothing on the themes page
  (`DependencyPanelsPageTest.kt::warnsOfABlockerPlannedForALaterRelease`).
- R25: a full `dependencies` object decodes, with its defaults; every problem is listed
  (`ProfileTest.kt::readsTheDependencySettings`, `ProfileTest.kt::listsEveryProblemOfTheDependencySettings`). The key no
  longer used is proved with `skeleton.md` R6.
- R46: an empty object, whose lists are empty; one word alone; a list given empty
  (`ProfileTest.kt::givesEachDependencyKeyItsDefault`); the words of the example profile
  (`ProfileFilesTest.kt::theDefaultsAreTheWordsOfTheExample`); the schema requires no key either (`skeleton.md` R7),
  and a field left blank on "Settings" leaves its key out (`settings.md` R2).
- R47: a plan without scale and one without suffix (`DependenciesTest.kt::plansNothingWithoutAScaleOrASuffix`); a run on
  a project with sections, native links, priorities, releases and blocked labels, first with an empty object, which
  reads no link and writes nothing, then with every key but one, which loses the writes of that key and no other
  (`DependencyRunTest.kt::writesNothingForAKeyLeftOut`); the edit page and the synchronisation in `backlog.md` R13 and
  `links.md` R11.

### Out of scope / deferred

Each feature of the inventory that this slice does not cover goes to the slice of the [plan](../plan/README.md),
Phase 5, named here.

- **What the run leaves to other specs**: keeping the journal as one history entry per item
  (the history part of DEP-13): `history.md` R4; running the run from the
  application, after the backlog refresh (the trigger of DEP-28): R30.
- **Stopping a synchronisation from its progress page**: the reference's page had a cancel link, which stopped the
  run between two steps when the page was left (PRV-08). Here a synchronisation goes on to its end (R41); see
  § Decisions and pitfalls.
- **The pages**: editing the blockers from the item edit form, DEP-22, is `backlog.md` R13 and R14. The panel of
  R37 is not on the report of one theme, where the reference does not show it either. The preview shows each write with its cause, not the
  current and target values side by side as the reference's page does (DEP-29), the lines of a description apart
  (`dry-run.md` R10): the journal text names the target.

## 2. Technical solution

### Design

- `Section.kt`: `SectionFormat` (the texts, markers and link syntax of § Business rules), `DeclaredBlockers`,
  `BlockerSource`, `BlockerRow`; `declaredBlockers` (R2), `blockerRows` (R3), `descriptionsEquivalent` (R4),
  `syncedBlockers` and `mergeBlockers` (R5), `withBlockedBySection` (R13, R14), which also takes a
  `SectionRequests`: the `RequestInfo` known by request number, the requests to add and those linked to the item
  (R26 to R28); `ContextTable` holds the texts of R27. The section's bounds are the guards'
  `blockedBySection` (R1), reused, and public so that the replay reaches it.
- `Blockers.kt`: `DependencyItem` (a work item as the engine sees it), `BlockerStatus`; `blockerStatus` (R6),
  `isBlocked` (R7), `derivedStateChange` and `derivedStateChanges` (R8), which answer a `WorkItemChange` of labels.
- `Propagation.kt`: `CauseKind`, `Cause`, `PlannedChange`, `Tie`, `PropagationPlan`; `propagationPlan` (R9 to R12),
  `priorityLevel` and `PlannedChange.toWorkItemChange` (R12).
- The plan of writes is a `WorkItemChange` per item and per step, ready for `DeliveryTracker.update`: the labels of
  R8, the labels and milestone of R12, and the description of R13 and R14 when R4 finds it changed. Nothing is sent
  here.
- `Panels.kt`: `ThemeEdge`, `ThemeOrder`, `BlockedItem`, `VersionInversion`; `themeDependencyOrder` (R33, R34),
  which takes the themes of each item by its number, `blockedItems` (R35) and `versionInversions` (R36), pure
  functions of the `DependencyItem`s read. They reuse `blockerStatus`, the cycle search of the propagation
  (`cycleMembers`, over themes here) and its comparison of releases (`higher`, `RELEASE_ORDER`).
- `DependencyPanels.kt`, in the application: `dependencyPanels` builds a `DependencyItem` per cached work item, its
  blockers read from the section of its description as the run reads them, its release from its milestone and its
  themes from its labels (`themeNames`), and computes the three results off the request thread;
  `dependencyPanel` (R37, R38) and `versionInversionAlert` (R39) write them. `BacklogPage.kt` calls both under the
  counters of the page, above the list, over the whole cache; `ThemesPage.kt` calls the panel with the order, above
  the table of the themes. The texts are the `dependencyPanel.*` and `inversions.*` keys of the two catalogues.
- `SyncPage.kt`, the progress of a synchronisation (R41 to R43): `syncPage` keeps a scope of its own, cancelled when
  the application stops, and the last synchronisation started, a `Running`: its estimate, the name of its `SyncStep`,
  the mark of its start and where it ended. `start` makes it the last one, so that its page knows it from its first
  step, then launches it there: it takes the turn of the operations (`LinkSync.syncing`), runs `everything`, which
  says each step it starts and answers whether every refresh succeeded, keeps the duration with `keepRun` in the
  setting `sync.durations`, then leaves the notice. `POST /sync` starts one under a lock, or finds the one that runs, and joins
  it for `patience`, one second, which the tests make endless or null;
  `GET /sync/progress` writes the page with `pageHead(title, reload = 2)` and reads the time on `ticks`, a
  `TimeSource` the tests move by hand. `spell` writes a time.
- `RunEstimate.kt`: `RunDuration` (a kind, seconds, the instant kept, a text in UTC to the second), `runEstimate`
  (R43), whose mean rounds a half to the even second as the reference does, and `keepRun`, which keeps the
  `ESTIMATE_RUNS` latest of each kind.
- The conformance replay (`ConformanceReplayTest.kt`, `build.md` R9) registers the replays of thirteen fixture files of
  `conformance/fixtures/dependencies/`, every file of the domain. The replay takes the link syntax from the connectors,
  holds the texts that the fixtures do not give, writes the workflow state of a panel fixture's item as its label, and
  gives the blocked items the themes that the fixture lists with each item.
- `Run.kt`: `DependencyRun` (R15 to R24), built with a `DeliveryTracker`, the profile's `DependencySettings`, the
  work-item link and the request link (R45), the request versions, what is known of the requests and the requests
  linked to each work item (none by default); in a product of several trackers, what the items have with those of other
  projects and, for WALL-E, that it believes the rows of these (`ci-robot.md` R18). `plan()` reads the items, unless its
  caller gives those it has read, and the milestones (R15), then runs the private
  steps over a mutable copy of each item (`Copy`: labels, milestone, description, and the description a rewrite
  expects): `requestBlockers` (R28), `themes` (R16), `links` (R17), `propagation` (R18), `sections` (R19, R26, R27),
  `derivedStates` (R20), each gated by the
  tracker's capabilities (R21), and answers a `RunPlan` of the count, the notes (each a `RunText`: a `RunTextKind`, its
  arguments, texts themselves in a composed one, and its `english` sentence), the `RunWrite`s, each with what it `says`,
  a `RunText` too, and the items as planned. `apply(writes)`
  sends them one by one (R22) and answers a `RunResult` per write, with its error or `null`. `sectionFormat` builds
  the `SectionFormat` of the profile and the connectors.
- `Profile.kt`: `DependencySettings`, `MarkerSettings`, `ThemeSettings`, `MustHaveSettings`, and their rules in
  `PROFILE_RULES` (R25), with the value types that they need: a list of strings and a boolean; `profile.schema.json`
  says the same, kept equal by `ProfileFilesTest.kt::schemaMatchesValidation` (`skeleton.md` R7).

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
| `applyLabelChange` | labels, labels to add, labels to remove | the labels after the change, with exclusive scoped labels (R40) |
| `withScopeRule` | a change, the labels of its item | the change, with the removals that R40 implies (R20) |
| `propagationPlan` | the items read, request versions by number, lowest level (0 without a scale), release suffix (empty without a convention) | `PropagationPlan(changes, cycles, ties)` |
| `priorityLevel` | labels, priority scale | the level from 1, or `null` |
| `toWorkItemChange` | the item's current level or `null`, priority scale, milestone IDs by title | `WorkItemChange` or `null` |

| `DependencyRun.plan` | the items when the caller has read them (the tracker, settings, links and request versions are the run's) | `RunPlan(items, notes, writes, planned)` |
| `DependencyRun.apply` | the writes to send, in order; the tracker they go to, the run's by default | one `RunResult(write, error)` per write |
| `DependencySettings.sectionFormat` | the work-item link, the request link (R45) | `SectionFormat` |

The fixtures' inputs map to these parameters: `section.heading` and `section.liftedWord` to one-spelling lists,
`contextMarkers` to `Markers`, `nearFinal` to near-final states, `lowestPriority` to the lowest level.

A `RunWrite` holds its item, its `RunStep` (`THEMES`, `LINKS`, `PROPAGATION`, `SECTIONS`, `DERIVED_STATES`), its
text (R16 to R20), and what it sends: a blocker to link (`link`, with the `replaces` link ID of a "relates to"
link, negative for a mark planned with the run, which is looked up when it is sent, `dry-run.md` R6), or a `WorkItemChange`, with the description read by R15 (`read`) and whether the sync marker is set when it
is sent (`syncLinks`).

**Profile keys** (R25, R46), in the optional `dependencies` object of a profile; every key is optional, every string has
at least one character, and every list holds strings of at least one character. In an object that is given, the keys
after the dot are required:

| Key | Type | Rule and default |
|---|---|---|
| `headings` | list, empty by default | the accepted spellings of the heading, the first one written (R1); empty, R47 |
| `columns` | list, exactly 5 | the column titles (R13); by default `Blocker`, `Source`, `Version`, `Status`, `Blocking` |
| `workItemSource`, `requestSource` | string | the names of the two sources (R2); by default `Tracker`, `Request` |
| `liftedWords` | list, ≥ 1 | the accepted spellings of the lifted word, the first one written (R2); by default `lifted` |
| `blockingWord`, `openWord`, `developmentFinishedWord`, `closedWord` | string | the words of a row (R13); by default `**blocking**`, `open`, `development finished`, `closed` |
| `help` | string | the help sentence (R13); by default `_Add a work item number or a request link here._` |
| `tableMarkers.start`, `tableMarkers.end` | string | the markers of the table (R13); by default `<!-- BLOCKERS:START -->`, `<!-- BLOCKERS:END -->` |
| `syncMarker` | string holding `{ids}` | the sync marker (R5); by default `<!-- BLOCKERS:SYNC {ids} -->` |
| `contextMarkers.start`, `contextMarkers.end` | string, the start holding `{id}` | the markers of a context table (R2); by default `<!-- BLOCKERS:CONTEXT {id} -->`, `<!-- BLOCKERS:CONTEXT:END -->` |
| `steeringMarkers.start`, `steeringMarkers.end` | string | the markers of the steering block (R14, `guards.md` R7); by default `<!-- STEERING:START -->`, `<!-- STEERING:END -->` |
| `workItemAddress`, `requestAddress` | string holding `{id}` | the addresses written in links; absent, `#<n>` (R13), and those of the example are replaced (`skeleton.md` R25); the second is also read as a link to a request (R45); with several delivery trackers, the first is in the `context` of each (`product.md` R5) |
| `nearFinalStates`, `workflowStates` | list, empty by default | the near-final and all the workflow states (R6, R8, R47) |
| `blockedLabel`, `fallbackState` | string, none by default | the derived states; no blocked label switches them off (R8) |
| `priorityScale` | list, empty by default | the priority labels, highest level first (R10, R12); empty, R47 |
| `releaseSuffix` | string, none by default | the suffix of the release convention (R11); without it, R47 |
| `createMissingReleases` | boolean, `false` by default | the creation of a missing release milestone (R44) |
| `newReleaseDays` | whole number, 1 to 520, 50 by default | its due date, in working days (R44) |
| `themes.prefix`, `themes.separator` | string | the theme family; absent, no ancestor labels (R16) |
| `mustHave.label`, `mustHave.milestone` | string | the must-have pair; absent, no must-have milestone (R16) |
| `nativeLinks` | boolean, `true` by default | the native link mirror (R17), which needs `headings` too (R47) |
| `requestContext.title` | string holding `{link}` | the title of a context table; absent, none is written (R27) |
| `requestContext.columns` | list, exactly 2 | the column titles of a context table (R27) |
| `requestContext.fields` | list, exactly 4 | the names of the subject, the status, the target version and the batch (R27) |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `DescriptionGuard.kt::blockedBySection` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |
| R2 to R5, R13, R14 | `Section.kt` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |
| R45 | `Connectors.kt` (`Profile.requestLink`), `RedmineTracker.kt` (`REQUEST_PATH`) | `DependencyRunTest.kt`, `GitHubTrackerTest.kt`, `ConformanceReplayTest.kt` |
| R6 to R8, R40 | `Blockers.kt` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |
| R9 to R12 | `Propagation.kt` | `DependenciesTest.kt`, `ConformanceReplayTest.kt` |
| R15 to R24 | `Run.kt` | `DependencyRunTest.kt` |
| R44 | `Run.kt`, `SyncPage.kt` | `DependencyRunTest.kt::createsTheMissingReleases`, `SyncPageTest.kt::createsTheMilestoneOfARelease` |
| R26, R27 | `Section.kt`, `Run.kt` | `DependenciesTest.kt`, `DependencyRunTest.kt` |
| R28 | `Run.kt` | `DependencyRunTest.kt` |
| R29 to R31 | `SyncPage.kt`, `DryRun.kt` (`plannedWrites`) | `SyncPageTest.kt` |
| R41, R42 | `SyncPage.kt` (`SyncRuns`, `SyncStep`), `Theme.kt::pageHead` | `SyncPageTest.kt::followsALongSynchronisation` |
| R43 | `RunEstimate.kt`, `SyncPage.kt` (`SyncRuns`) | `RunEstimateTest.kt`, `ConformanceReplayTest.kt`, `SyncPageTest.kt::learnsHowLongASynchronisationLasts` |
| R32 | `Run.kt` (`RunText`, `RunTextKind`), `DryRun.kt::worded`, `messages.properties`, `messages_fr.properties` | `TextsTest.kt::wordsTheTextsOfTheRun`, `SyncPageTest.kt::wordsTheWritesInTheLanguageOfTheProfile`, `DependencyRunTest.kt::fillsTheSentenceOfANoteOnce` |
| R33 to R36 | `Panels.kt`, `Propagation.kt` (`cycleMembers`, `higher`, `RELEASE_ORDER`) | `DependencyPanelsTest.kt`, `ConformanceReplayTest.kt` |
| R37 to R39 | `DependencyPanels.kt`, `BacklogPage.kt`, `ThemesPage.kt`, `messages.properties`, `messages_fr.properties` | `DependencyPanelsPageTest.kt` |
| R25, R46 | `Profile.kt`, `profiles/profile.schema.json` | `ProfileTest.kt`, `ProfileFilesTest.kt` |
| R47 | `Run.kt`, `Propagation.kt` | `DependencyRunTest.kt`, `DependenciesTest.kt` |

### Decisions and pitfalls

- **The journal says the milestone left** (2026-12-28, #264, R18): one moved blocker can empty a release, and the
  preview and the history are where to read how to put it back. "instead of" rather than "(was …)", as the cause
  follows in brackets.
- **A synchronisation runs apart from its request, and is not stopped from its page** (2026-12-25, #113, owner's
  decision to keep the progress page): the reference streamed its page from the request that ran the sync, so
  leaving the page, or its cancel link, stopped the run between two steps, some writes sent and others not. Here the
  run belongs to the application: a page closed, a phone that sleeps or a second reader change nothing, and the
  history says what was done. A way to stop one, while it only reads, was set aside until someone needs it.
- **The page loads itself again, without script** (2026-12-25, #113): a `refresh` of two seconds in its head. A
  stream or a script that asks for the state would tick every second, and would be one more script to keep; the
  whole state is five lines, and the page works where scripts are blocked.
- **The bar follows the time, not the steps** (2026-12-25, #113): the reference gave each step a fixed share (5, 40,
  45 %...), which says nothing of a project whose reading is most of the run. The step is named beside the bar, which
  stops at 99 %: the estimate is a mean, and a run longer than it says so.
- **Two kinds of durations** (2026-12-25, #113): a synchronisation that holds its writes back, as every one does
  while the dry run is on, skips the sending and the second reading of the project. Mixed with the others, it would
  halve the estimate of a real one. The reference had one kind, and no dry run.
- **The durations are a setting, not a table** (2026-12-25, #113): ten numbers a project at most, read and written
  whole. A table, as in the reference, would be a migration of the store for nothing more.
- **A short synchronisation answers as before** (2026-12-25, #113): under a second, the progress page would only
  flash. The wait is a parameter so that the tests of the other requirements keep one answer per request.
- **"Synchronise everything" has its page** (2026-12-19, #112): the reference puts the button on every tab; here
  every page links to the page of the operation, which says what it writes and offers the preview or the dry run. An
  operation that rewrites descriptions deserves one more click.
- **The run reads the project again** (2026-12-19, #112): the refresh fills the cache and the run reads the tracker
  itself (R15), so a full sync reads the work items twice, three times when it wrote. The run stays the one WALL-E
  runs; feeding it from the cache is an optimisation to make when a project is slow to read.
- **A link never read gives nothing to the run** (2026-12-19, #112): the reference takes its empty status as "not
  resolved" and registers the request as a blocker before knowing anything of it.

- **The request blockers of the links have their own write** (2026-12-19, #110): folding them into the item's later
  rewrite would put a write planned first after the link creations of the mirror, or record the sync marker before
  them. The reference also sends that step on its own. The later rewrite checks the description against the result
  of the first write, so a failed first write defers it instead of losing the addition.
- **A linked request has no context table** (2026-12-19, #110), as in the reference: its context is the steering
  block's, which the links write (`links.md`, the steering block being a later part there).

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
- **The run plans every step, then applies** (2026-12-18, #73), as the reference's script does: each step reads the
  run's copy of the items, never the connector's answer, so the dry run, whose connector answers the item unchanged
  (`providers.md` R15), plans what the real run sends, and the caller can sort and cap the writes (`ci-robot.md`).
  Rejected: writing step by step and reading each answer back, as the reference's application does, which the plan
  mode cannot follow. A `RunWrite` wraps the engine's `WorkItemChange` with what it cannot hold (the link writes, the
  text of the journal and the description read); it does not copy it.
- **One description write per item** (2026-12-18, #73): the reference's script folds the normalisation into the
  mirror's rewrite (R19), so the shadow run compares one rewrite; two would also run the guard twice on one change.
- **The theme family** (2026-12-18, #73): a label of the family starts with the prefix and the rest does not start with
  the separator, so a prefix `theme:` does not take the scoped `theme::x`. The reference tests a prefix ending with two
  colons apart; the one rule gives the same answer but for a rest starting with three colons, which no label has.
- **Links of the item's own project** (2026-12-18, #73): a link is compared by its project ID with the work item's,
  which the connector now reads (`providers.md` R1), as the reference compares them.
- **The mirror removes no link** (2026-12-18, #73): the reference's script plans the removal of an "is blocked by" link
  that is not wanted, but its merge keeps every native link, so that branch never runs; the run leaves it out (R17).
- **Native "blocks" links are not detected at run time** (2026-12-18, #73): a tracker edition without them refuses the
  link creation, a failed write (R22) at each run, until the team switches the mirror off (`nativeLinks`), as the
  reference's setting does. `providers.md` § Out of scope gave the detection to this slice: question 7.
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
  3. *A version is the first number found* (R11): a release outside the convention, such as "Sprint 12", compares as
     version 12.0.0, so it can win over a versioned release and be propagated to the items it blocks. No fixture case
     shows it. Answer: keep it for parity, and revisit after the shadow run.
  4. *A priority outside the scale is no priority* (R12): the reference reads any number after its priority prefix as
     a level, so a level beyond its scale counts; the rewrite reads only the labels of the profile's scale. Answer: keep
     the scale's labels only.
  5. *The request link is a profile key* (R25): the request tracker's syntax belongs to its connector (decision 0005,
     `guards.md` § Decisions), which comes with the slice "Redmine connector, links and sync"; until then a request link
     that nobody reads would make R13 drop its row. Answer: keep the key until that slice, then let the connector
     declare the pattern and remove the key. Applied on 2026-12-27 (#288): R45, and "The link to a request" below.
  6. *A rewrite refused by the guard is a failed write* (R22): the reference's script runs the guard while planning,
     notes the refusal and plans nothing, so its run ends without error; the run guards when it sends, in the connector,
     so the refusal is an error and the pipeline fails (`ci-robot.md` R5). Answer: keep the error, since a refused
     rewrite needs a person; the shadow run's comparison of exit codes names it as the one known difference.
  7. *Native "blocks" links are not detected* (above). Answer: keep the profile switch; detect the capability when a
     second tracker edition without it is steered.
  8. *A project with more than 100 milestones stops the run* (R15): the connector reads one page of 100 milestones
     (`providers.md` R8), while the reference looks a milestone up by its title. Answer: before the shadow run, count
     the reference project's milestones; past 100, add a lookup by title to the connector.
- **The run's notes and writes are a kind and its values** (2026-12-22, #188, #194): the core has no catalogue and
  WALL-E prints English, so a text carries what it says and the application words it (`run.<KIND>` in the catalogues).
  The English sentence lives once in the core (`RunTextKind.english`) and the English catalogue repeats it, which a
  test compares. A composed text nests its parts instead of being cut into a list, so that each language also chooses
  how two parts and a cause are joined. Rejected: a catalogue in the core, for some thirty sentences.
- **The texts of WALL-E's reminders stay English sentences** (2026-12-22, #194): only WALL-E shows them, and it prints
  English. They take the same form the day a page shows them.
- **Only the themes of a cycle are set apart** (2026-12-23, #114, DEP-15): the reference reports as a cycle every
  theme its ordering never reaches, so every theme that waits for a cycle, however far, loses its place. The rewrite
  fixes it, as it does for the items (answer 1 above): the cycle is named, and the other themes stay ordered. A
  theme that waits for a cycle still comes after the themes that block that cycle, so the order is the one a
  reader would follow once the cycle is broken. Rejected: ordering as if the themes of the cycle were absent, which
  can put a theme that waits for the cycle before one that blocks it. The case `cycle` of the fixture was changed in
  the exporter so that no theme waits for its cycle, and the defect is in the file's `excluded` (`conformance.md`).
- **"Blocked" in the panel is R7's** (2026-12-23, #114, DEP-16): the reference calls an item blocked only while a
  work item blocks it, so an item that waits for a request alone reads "can be unblocked" in its panel while its
  derived state says blocked. One rule serves both here; the case `lifted-and-requests` of the fixture was changed
  in the exporter so that it no longer reaches the defect, listed in the file's `excluded`. The same goes for an
  item that names itself, which the reference lists among its own blockers and R7 leaves out.
- **A blocker whose development is finished still counts in R36** (2026-12-23, #114): the alert is about planning,
  like the propagation of releases (R9), which follows every dependency between two open items. A blocker of a
  later release that is nearly done still says that one of the two releases is wrong.
- **The panels read the whole cache** (2026-12-23, #114): as in the reference, a filter of the work items page does
  not narrow them; a blocker outside the filter would otherwise read as unread. They are computed on each request,
  from the descriptions in the cache: a few hundred items take a few milliseconds, and nothing is stored.
- **Two columns instead of struck-through numbers** (2026-12-23, #114): the reference strikes the lifted blockers
  through in one cell, which a screen reader does not say. "Still blocking" and "Lifted" say it in the headings.
- **No panel without an open item that declares a blocker** (2026-12-23, #114): a dependency between themes needs
  such an item, so this one test covers the reference's two ("no dependency and no blocked item").
- **A refused link writes its item once, not at every run** (2026-12-26, #312): the plan marks the link it expects, so it
  always finds a difference; what is sent is compared again once the marker holds the links that exist.
- **The run applies the scope rule itself, and exclusive scoped labels are not a declared capability** (2026-12-23,
  #180): decision 0005 says that HERMES enforces the exclusivity where the tracker does not. The one write where the
  reference counted on the tracker is the blocked label, which replaces the state of its scope; the run now removes
  that state in the same change (R20), on every tracker. On a tracker that has the rule the removal changes nothing,
  so nothing has to detect the tracker's edition, the copy of the run holds the labels the tracker will hold, and a
  preview shows the state that goes. Rejected: detecting the capability and removing only where it is absent (a
  detection to maintain for the same labels); reading the answer and sending a second write (two writes, two
  notifications); removing the other workflow states of the profile rather than the labels of the scope (not what a
  tracker does, and decision 0005 names the scoped labels). Seen by the owner on their own tracker on 2026-12-27: it
  removes the state at the moment the blocked label is added, so the run asks for what that tracker does anyway.
- **The scope rule is not applied to the other writes** (2026-12-23, #180): the priorities, the version labels and
  the edits of the pages name what they remove (R18, `links.md` R12, `backlog.md` R9, `categorisation.md` R8), and
  the version labels must be able to hold several values under one prefix on a tracker without the rule. A label
  that a person types on a page is sent as typed: a tracker with exclusive scoped labels then applies its own rule,
  and the page shows the work item as the tracker answered it (`providers.md` R10).
- **`derivedStateChange` stays as the reference plans it** (2026-12-23, #180): the fixture
  `blockedLabelChange.json` expects the blocked label added and nothing removed, so the removal of the scope is
  added by the run (`withScopeRule`), not by that function.
- **The link to a request is as wide as the request tracker writes it, and the narrower one is for GitHub** (2026-12-27,
  #288, R45): a request row whose link nothing recognises is dropped by the next rewrite (R13), so where HERMES writes,
  beside GitLab, the path is enough, as in the pattern that the example profile gave. Beside GitHub, an issue of another
  repository taken for a request would be a false blocker. Since HERMES writes there too (2026-12-27, #264), a row whose
  address the profile does not give, a request or an issue of another repository, goes at the next rewrite of the
  section, as any other text of a section that HERMES writes: the description it replaces stays in the local store
  (`storage.md` R5).
  Rejected: the address of the request tracker in every pattern (a tracker that moved, or a `requestAddress` on another
  host than `requestTracker.apiUrl`, would lose its rows); no pattern without a request tracker (WALL-E does not need
  one in its profile, and would delete the request rows of the project).
- **The old key is accepted and not read** (2026-12-27, #288, R25): the profile of an installation must load after an
  update, and two sources for one pattern would never agree. What it was for is covered: the path of Redmine, the host
  beside GitHub, and another shape by `requestAddress`. Not covered: a profile that has a pattern of its own and gives
  no `requestAddress` of that shape. Its rows are plain numbers, which HERMES reads (R2), but a link of that shape
  pasted by hand is not; the settings page names the key that replaces the old one (`settings.md` R2). Rejected:
  honouring the key while a profile holds it (it would never go).
- **The usual pattern keeps its text**, `/issues/(\d+)` (2026-12-27, #288): the learning base reads every text again
  when the text of a pattern changes (`machine-learning.md` § What a refresh records).
- **Every key has a default, and the words of a team have an empty one** (2026-12-27, #349, R46): the object had
  eighteen required keys, so whoever wanted "To do" copied fourteen words of the blocked-by section that they did not
  mean to change, and a project without priority labels could not have the page at all. What HERMES writes for itself,
  the words and the markers of its table, has the words of the example. What names something of the project does not: a
  default heading would rewrite the "Blocked by" sections of a team at its first synchronisation, and a default scale
  would add `priority::3` to its work items. Rejected: a shorter first profile, which #295 had refused; defaults in the
  language of the profile, since the descriptions of a project would then hold two languages the day it changes. Those
  of the steering block are in English too.
- **Without heading, the blocked label stays as it is** (2026-12-27, #349, R47): HERMES then reads no blocker, so every
  work item would look free, and the first run would lift the label from all those that a person marked.
- **An empty suffix is no release convention** (2026-12-27, #349, R47): with "" for a suffix, every milestone whose
  title starts with a digit would follow the convention, and a "2027 budget" would move its work items to a "v2027
  budget". A team whose versions have no suffix has no propagation of releases, as before; a key of its own can come the
  day one asks for it.
- **What a key left out stops is decided by the run** (2026-12-27, #349, R47), and by `propagationPlan` for the scale
  and the suffix, whose fixtures always give both. `derivedStateChange` keeps the behaviour that
  `blockedLabelChange.json` replays: with no state named it gives the fallback state, and the run does not pass it one.

### Open questions

None.
