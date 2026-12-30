# History

_Role: the history of the synchronisations: what each run read, changed and failed to change, kept in the local
database, and the page that shows it by run. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/history/History.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/HistoryPage.kt`. Tests: `HistoryTest.kt`,
`HistoryPageTest.kt`._

Status: implemented on 2026-12-19 (#160). The history of the forecast (the daily snapshots and the backfill) is
not part of it: `providers.md` § Out of scope.
Tickets: #10, #160.

## 1. Business need

### Problem and goal

A synchronisation changes labels, descriptions and links on the delivery tracker, from what the requests and the
dependencies say. What it did is said once, in the notice of the page that started it. The next day, the person
who finds a label changed cannot tell which run changed it, nor why, and a failure seen by nobody stays unseen.
The goal: every run leaves its entries, and one page shows them, the last run first.

### Users and roles

- **Whoever has the right "history"** reads the page.
- **Whoever synchronises** writes entries without doing anything for it.

### Requirements

#### The journal

- **R1.** A run is one synchronisation asked by one click: "Synchronise everything" (source "whole
  synchronisation"), or the synchronisation of the links, of one link, or the one that follows the import of a
  workbook (source "links"); or one refresh that HERMES made by itself, which nobody asked for (source "refresh by HERMES
  itself", `storage.md` R28). Each run keeps its entries with its start, its source, and for each entry its time,
  its outcome ("done", "note" or "failed"), the work item or the request it is about when there is one, and its
  text. The entries are saved when the run ends, failed or not (PRV-10). The entries that the import of
  `cutover-import.md` R12 brought bear the source "the Python version (import)", "la version Python (import)" in
  French. In a product of several trackers, a whole synchronisation is a run for each, and so is a refresh that HERMES
  made by itself, for each one it read (`product.md` R43).
- **R2.** The synchronisation of the requests writes: one entry "done" for each request whose last-synchronised time
  changed (`links.md` R8), with "First synchronisation: status <status>." or what changed among the status and the
  version, as "status <before> → <after>", or "The data of the request changed." for anything else; one entry "done" for
  each work item written, with the labels added, the labels removed and "description updated", whichever apply, and one
  for each request whose steering section was written (`links.md` R28), "Steering section written in the description of
  the request.", none when the writes are held back; one entry "note" for each section that was not, "Steering section
  not written: <message>" (`links.md` R29); and one entry "failed" for each failure that the synchronisation reports: a
  request that cannot be read, a write that the tracker or the guard refuses, each isolated to its item (PRV-30, LNK-22,
  GRD-22, GRD-23, PRV-17). A synchronisation that held writes back ends with one entry "note" in place of theirs: "Dry
  run: <n> writes held back, nothing was sent." or "<n> writes to confirm, nothing was sent." (`dry-run.md` R7, R9). The
  work items and the requests may be held back one without the other (`dry-run.md` R2): what was sent has its entries, and the sections held
  back their note, which starts with the name of their tracker, "requests: Dry run: <n> writes held back, nothing was sent."
- **R3.** In a whole synchronisation, the refresh writes one entry: "done" with the sentence of its counts, or
  "failed" with the sentence of its failure (PRV-20). It comes after the entries of the requests and before those of
  the work items written, as every write waits for the whole plan (`dry-run.md` R6). The second refresh, which reads
  again what the run wrote, writes an entry only when it fails. A refresh that HERMES made by itself writes one
  entry the same way for each tracker it read, in the run of that tracker, and none for a failure said already
  (`storage.md` R29).
- **R4.** The dependency run writes one entry "note" for each of its notes, worded in the language of the profile
  (`dependencies.md` R32), then one entry for each write, about
  its work item, with the text of the write, which says its cause, worded the same way: "done", or "failed" followed
  by the error
  (DEP-13). A run that cannot be planned writes one entry "failed". A run whose writes are held back writes neither
  its notes nor its writes: the page of `dry-run.md` R8 shows them.

#### The page

- **R5.** `GET /history`, for the right "history", shows the 2,000 newest entries of the project, grouped by run,
  each run a folded panel of the theme (`application-theme.md` R11), the last run first and open, the others folded.
  The line of a run gives its start, in the monospace, its source, "<n> entries: <d> done" in the secondary colour
  ("1 entry"), then, only when the run has some, its notes in an outlined chip, "<n> notes" ("1 note"), and its
  failures in a red one, "<f> failed". Under it, a table: the time, in the monospace, what the entry is about, the
  outcome in a chip, green for "done", outlined for "note" and red for "failed", and the text. When a text
  says why a tracker could not be reached and that cause holds a control character, such as a line break, the text stops
  before the cause, at "cannot reach <host>". A work item is
  "#<number>", in the monospace, linked to its address when the cache has it; a request is "request #<number>",
  linked when the profile gives the address of a request (PRV-28, PRV-29). When older entries exist, the page says
  "Only the 2,000 newest entries are shown." Without entry: "Nothing was synchronised yet." In a product of several
  trackers, the page covers them as `product.md` R43 says.
- **R6.** The navigation has the entry "Sync log", and the roles ask for the right "history" to read it
  (`roles-permissions.md` R10).

### Business rules and data

- **An entry**: the start of its run (the instant, which names the run with the source), its time, the source
  (`sync` or `links`), the outcome (`OK`, `INFO`, `ERROR`), the number of a work item or of a request, or
  neither, and a text.
- **The entries are kept by project** (`storage.md` R22), and never deleted by HERMES.

### Errors and edge cases

- **The application stops during a run**: the entries of that run are lost; what the run wrote is on the
  trackers.
- **A text with markup** is shown as text.
- **Two runs of one project at the same instant** cannot happen: one synchronisation runs at a time (`links.md` R8).

### Non-functional requirements

- The page asks nothing of a tracker.
- No entry holds a token or a password: the texts are those of the notices and of the failures already shown.

### Success criteria

- R1: the entries of a run grouped under its start and its source, counted by outcome, the last run first
  (`HistoryTest.kt::groupsTheEntriesByRun`); a run saved though it fails
  (`HistoryPageTest.kt::journalsAWholeSynchronisation`).
- R2: the first synchronisation of a request, a status that changes, a work item written with its labels and its
  description, a request that cannot be read (`HistoryPageTest.kt::journalsTheSynchronisationOfTheLinks`); the note of the requests held back beside
  the entries of the work items written, by the test of `dry-run.md` R7.
- R3, R4: the refresh, the notes and the writes of the run with their causes, a refresh that fails
  (`HistoryPageTest.kt::journalsAWholeSynchronisation`).
- R5: the page of several runs, the open one, the line of a run with its chips, the chips of the outcomes, the
  links, the limit and the empty page (`HistoryPageTest.kt::showsTheHistory`); a cause that is not plain text
  (`HistoryPageTest.kt::leavesOutACauseThatIsNotPlainText`).
- R6: the entry of the navigation and the right asked (`HistoryPageTest.kt::showsTheHistory`).

### Out of scope

- **A refresh that somebody asks for, alone, and the changes made by hand** (the edit of a work item, the categorisation, the
  milestones, the themes): they are not runs; their notice says what they did.
- **"Expand all" and "collapse all"** (PRV-28): the application has no script; a run opens by its summary.
- **Entries without run** (PRV-28): the rewrite never wrote any.
- **The history of the forecast** (PRV-05, PRV-06): `providers.md` § Out of scope.

## 2. Technical solution

### Design

- `core`, package `history`, `History.kt`: `HistoryEntry`, `Outcome`, `HistoryRun` and `historyRuns`, the
  grouping of R5.
- `app`, `HistoryPage.kt`: `Journal`, which opens a run, collects its entries and saves them when it ends; a list of
  journals, one for each tracker of a product, opens as many runs of one start (`product.md` R43); `historyPage`, the
  page; `plainCause`, the text without a cause that is not plain text, which the list of the links uses too
  (`links.md` R10). `LinkSync` (`LinksPage.kt`) and the synchronisation page (`SyncPage.kt`) write their entries in
  the run they are given.
- `storage`: the table `history_entry` and its two queries (`storage.md` R22).

### Data model and migrations

The table `history_entry`, version 7 of the schema (`storage.md`).

### Interfaces

| Interface | Detail |
|---|---|
| `GET /history` | The page (R5). |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `History.kt`, `HistoryPage.kt` | `HistoryTest.kt`, `HistoryPageTest.kt` |
| R2 | `LinksPage.kt` | `HistoryPageTest.kt` |
| R3, R4 | `SyncPage.kt` | `HistoryPageTest.kt` |
| R5, R6 | `HistoryPage.kt`, `RoleGate.kt`, `ToDoView.kt` | `HistoryPageTest.kt` |

### Decisions and pitfalls

- **The entries of a run are saved at its end**, in one write: a run that stops with the application leaves no
  entry, which is cheaper than a write to the database for each line while the trackers are waited for.
- **What an entry is about is a column**, not a mark in its text: the reference wrote "!12" and "#34" in its
  texts and turned them into links when it showed them; here a work item and a request are both "#<number>" in
  the pages, and a text would not tell them apart.
- **The work item written is compared with the cache** to say what changed: an item that the cache does not
  hold yet is said "updated".
- **A cause that is not plain text is left out when a text is read** (2026-12-27), not when it is kept: one function then
  serves the history, the list of the links and a shared view. Rejected: doing it in each place that keeps a text, which
  are many more.
- **The history is never pruned**: an entry is a few hundred bytes, and a run a few dozen entries. To revisit if
  a database grows.
- **The chips are the three outcomes that an entry records** (2026-12-24, #204): "done" in green, "note" outlined,
  "failed" in red. The design named "written, held back, refused": a write that was made is an entry "done", writes
  held back are one entry "note" of their run, and a write that the tracker or the guard refuses is an entry
  "failed" (R2). Rejected: three new outcomes, which no entry stores and which would split what a reader already
  tells apart.

### Open questions

None.
