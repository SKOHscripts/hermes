# Cutover import

_Role: the one-shot import that brings what the reference implementation keeps, and that no tracker can give back,
into the local store at the cutover: the export file it reads, the checks before it writes, what it takes, what it
leaves, and its report. Files covered: `core/src/commonMain/kotlin/com/skohscripts/hermes/core/cutover/Export.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ImportCommand.kt`. Tests: `ExportTest.kt`,
`ImportCommandTest.kt`._

Status: specified on 2026-12-20, approved by the owner on 2026-12-20, not implemented. Ticket: #28.

## 1. Business need

### Problem and goal

The owner has used the reference implementation for months. Part of what it keeps is a copy of the trackers, which a
refresh rebuilds. The rest exists nowhere else: the links between requests and work items with what each stakeholder
said of them, the drafts of release notes, the descriptions saved before a rewrite, the days a work item entered its
release and its state, the history of the synchronisations, the settings of the "To do" page. Typing them again is
days of work, and some cannot be typed again at all.

The import moves them in one command, once, and says what it did. After it, the new application shows the same
links, the same drafts and the same dates as the reference, and the reference can be archived (#28).

### Users and roles

- **The owner**, on the machine that holds both applications, from a terminal: the only user. The import is not a
  page, and no role of `roles-permissions.md` reaches it.

### Requirements

#### The export file

- **R1.** The data of the reference reaches HERMES as one JSON file, the export, in the format of § Interfaces,
  whose names are those of this repository. A script kept with the reference writes it from the reference's
  database and settings file; HERMES never opens the files of the reference. The export holds no token of a
  tracker, no password and no hash of one.
- **R2.** When the export is not a JSON object, has another `format` than 1, lacks a required key or holds a value
  of another type than § Interfaces gives, the import stops before any check of the store, names the first key at
  fault by its path, and exits 2.

#### The command

- **R3.** `hermes import <file> [--profile PATH]` reads the export, runs the checks of R5, and prints the report of
  R14 for what it would write. It writes nothing. `--write` makes it write.
- **R4.** When `--write` is given and a check of R5 fails, nothing is written. When a write fails, nothing is kept:
  every write of the import is one transaction of the store.
- **R5.** Before it writes, the import checks, in this order, and stops at the first that fails, with exit code 2
  and one sentence that says what to do:
  1. the profile loads, as at a start of the application (`skeleton.md` R6);
  2. no HERMES runs on the data folder (`desktop.md` R3): the import holds its lock while it works;
  3. the project of the export is the project of the profile's delivery tracker, compared as texts without the
     spaces around them;
  4. the cache of the project was refreshed at least once (`storage.md` R12): the entry days of R9 are set on its
     work items;
  5. the store holds no trace of an earlier import, no link and no draft of a release note for the project: the
     import fills an application that has none.
- **R6.** When the import has written, it keeps the day and time of the import and the `exportedAt` of the file
  among the settings of the project, which is the trace that check 5 of R5 reads.

#### What it takes

- **R7.** Links. Each link of the export becomes a link of the store (`links.md` R1): its request, its work
  items, the request it was discovered under, the subject, status, batch, version, closing and update times that
  the reference had read, the followed fields now and at the sync before, the last error, the time of the last
  sync, what each stakeholder said, priority and comment, and the arbitration (`collaborative-priorities.md` R4).
  A work item number that is not a whole number above 0 is left out, and a number given twice is taken once
  (`links.md` R2). The time of the last workbook import comes with them (`collaborative-priorities.md` R14).
- **R8.** Release notes. Each draft of the export becomes a draft of the store (`storage.md` R21), with its
  parents, its title, its summary, its sections (work item, heading, text, order, included or not), its components
  and its final section, and keeps the times it was created and last saved. The drafts get the numbers of the
  store, in the order of their creation.
- **R9.** Entry days. For each work item of the export that the cache holds, the import sets the day it entered
  its release when the cache gives it the same release, the day it entered its workflow state when the cache gives
  it the same state, and the day it was blocked when the cache says it is blocked (`storage.md` R19). A day of the
  export that is not a calendar day, or that is after the day of the import, is left out. A work item that the
  cache does not hold is counted and left out.
- **R10.** State durations. Each sample of the export, a workflow state, a number of days and the day it was
  recorded, joins the samples of the store (`storage.md` R20), when its day is within the 550 days the store keeps.
- **R11.** Description backups. Each saved description of a work item of the export joins the backups of the store
  under the delivery tracker of the profile, with the time it was saved (`storage.md` R5). The store keeps the 20
  newest of an item, as it does of its own. The saved descriptions of requests are counted and left out: the store
  keeps none (§ Out of scope).
- **R12.** History. Each entry of the export becomes an entry of the history (`storage.md` R22) with its time, its
  outcome, its request when it has one and its text as it was written, under the source "reference". Entries of
  the same run stay one run; an entry without run is a run of its own.
- **R13.** Settings of the "To do" page and of the share link. The queue limit, the initiatives with their themes
  and weights and the weight of the other themes become those of the project (`work-queues.md` R30, R31). The
  token and the address of the share link become those of the application (`exports-and-sharing.md` R8, R9), so
  that a link already given keeps working.

- **R17.** Snapshots. Each release of each daily snapshot of the export, with its open and closed counts, becomes
  the snapshot of that release on that day (`storage.md` R23), unless the store has one for that release and day,
  which a refresh of the new application recorded and which stays.

#### The report

- **R14.** The import prints, for each kind of R7 to R13 and of R17, how many entries the export holds, how many it
  writes and how many it leaves out, each count of left-out entries with its reason; then what it does not import
  (R15, R16); then "Nothing was written: run again with --write." or "Imported on <day and time>.". It names work items
  and requests by their numbers only: no title, description or comment of the export is printed.
- **R15.** Profile. For each key of the profile that the export gives a value for (`settings`), the import prints
  nothing when the profile holds the same value, and otherwise the key with both values, the profile's first. A
  list is compared in its order. This check stops nothing: the profile is the owner's, and a difference may be
  wanted. A stakeholder that a rating of the export names and the profile does not declare is listed: its ratings
  are imported, and are neither shown nor counted until the profile declares it (`collaborative-priorities.md`).
- **R16.** Roles. The import prints the name of each role of the export with its rights, in the reference's
  names, and writes none: a password of the reference cannot be checked here, and the rights have other keys
  (`roles-permissions.md` § Decisions), so each role is created again on the "Roles" page.

### Business rules and data

- **Once.** The import runs against an application that was installed, given its profile and its token, and
  refreshed. It is not a synchronisation: a second import is refused (R5), and the owner who wants one removes the
  data folder and starts over.
- **What a refresh rebuilds is not exported**: the cache of the work items and of the milestones, the result of
  the last refresh, the state of a request beyond what a link holds.
- **Times** in the export are ISO 8601 in UTC; days are `YYYY-MM-DD`. The script converts the reference's own
  forms.
- **The entry days of the store win when the situation changed**: the reference may not have been refreshed since
  an item moved. Only a day that describes the release, the state or the blocking the cache shows today is taken.
- **The export is private.** It holds descriptions and comments of the instance and the token of the share link.
  The script writes it readable by its owner only; the import does not copy it, and the owner deletes it or
  archives it with the reference.

### Errors and edge cases

- The file does not exist or cannot be read: "cannot read <file>: <reason>", exit 2.
- `--write` without a file, an unknown option: the usage, exit 2.
- An export with nothing in a kind: the report says 0 for it, and the import goes on.
- A link whose request appears twice in the export: the import stops at R2, naming the second.
- A draft whose section names a work item that the cache does not hold: imported as it is; the page of the draft
  shows it as it shows any section whose item was removed since.
- A rating without priority and without comment: left out, as the store keeps none.
- The store's file is from a newer HERMES: refused by the store itself (`storage.md` R3).
- The import is interrupted: the transaction is not committed, and the next run starts from the same store.

### Non-functional requirements

- **Privacy**: R14 prints no content of the instance; nothing of the export goes to a log.
- **No network**: the import reaches no tracker.
- **Language**: the report is in English, as every message of the command line (`work-queues.md` § Out of scope).

### Success criteria

- R1, R2: an export of every kind is read; a wrong format, a missing key and a value of the wrong type are each
  named by their path, and an export with a key the format does not have is refused
  (`ExportTest.kt::readsTheExport`).
- R3, R4: without `--write` the store is unchanged; with it and a failing write, unchanged too
  (`ImportCommandTest.kt::writesOnlyWhenAsked`).
- R5, R6: each of the five checks with its sentence, in order, and the trace that refuses a second import
  (`ImportCommandTest.kt::checksBeforeItWrites`).
- R7, R8: the links and the drafts read back from the store as the pages read them, with their times
  (`ImportCommandTest.kt::importsLinksAndDrafts`).
- R9, R10, R17: a day taken for the same release, state and blocking, kept from the store otherwise, a day after
  the import and an unknown item left out; the samples within the days kept; the snapshots, the one of the store
  kept (`ExportTest.kt::plansTheEntryDays`, `ImportCommandTest.kt::importsTheDays`).
- R11, R12, R13: the backups with their times and the 20 newest, the history by run under its source, the
  settings of the "To do" page and the share link that answers (`ImportCommandTest.kt::importsTheRest`).
- R14, R15, R16: the report of an export of every kind, with its counts and reasons, the differences with the
  profile, the undeclared stakeholder, the roles and their rights, and no text of the instance
  (`ImportCommandTest.kt::reportsWhatItDid`).
- **A1.** The owner runs the script on the reference, then the import without `--write` on a refreshed
  application, reads the report, runs it with `--write`, and compares the links dashboard, one draft and the
  history with the reference's pages.

### Out of scope / deferred

- **The durations of the past runs**: the countdown of a run is #113, and the durations of the reference's runs
  say nothing of this application's.
- **The saved descriptions of requests**: nothing in HERMES saves the description of a request yet
  (`storage.md` § Out of scope); those of the reference stay in its archived database.
- **The tokens of the trackers**: `hermes token set` asks for them (`skeleton.md` R9); nothing reads the
  reference's keyring entries.
- **The roles and their passwords**: R16.
- **The profile**: written by the owner (`skeleton.md` R6); R15 compares, it does not write.
- **The script that writes the export**: it lives with the reference, in SKOHscripts/dotfiles, knows the
  reference's tables, and is removed with it (#28). This spec gives its output.
- **An import from a reference of another instance**: the export format is all HERMES knows of the reference.

## 2. Technical solution

### Design

- `core`, `Export.kt`: the export as data classes read with kotlinx.serialization, strict (a key the
  format does not have is refused, so that a token cannot ride along); `entryDayPlan`, the pure choice of R9 from the
  exported days and the cache.
- `app`, `ImportCommand.kt`: `import` in `Main.kt`'s command line; the checks of R5, the writes of R7 to R13 and of R17 in
  one transaction of the store, the report of R14 to R16.

### Data model and migrations

No new table. The trace of R6 is two settings of the project, `import.at` and `import.exportedAt`.

### Interfaces

The export, one JSON object:

| Key | Type | Required | Content |
|---|---|---|---|
| `format` | integer | yes | 1 |
| `exportedAt` | string | yes | when the script ran |
| `project` | string | yes | the project of the delivery tracker |
| `links` | list | yes | `request`, `workItems` (text, as typed), `parent`, `subject`, `status`, `batch`, `version`, `closedAt`, `updatedAt`, `followed`, `followedBefore`, `error`, `syncedAt`, `reviews` (stakeholder ID → `priority`, `comment`), `arbitration` |
| `workbookImportedAt` | string or null | yes | the last workbook import |
| `releaseNotes` | list | yes | `parents`, `title`, `intro`, `sections` (`id`, `heading`, `text`, `order`, `included`), `components` (the seven texts of `release-notes.md` § Business rules), `extra`, `createdAt`, `updatedAt` |
| `entryDays` | list | yes | `item`, `release`, `releaseSince`, `state`, `stateSince`, `blocked`, `blockedSince` |
| `stateDurations` | list | yes | `state`, `days`, `recordedOn` |
| `descriptionBackups` | object | yes | `workItems` and `requests`, each a list of `item`, `description`, `savedAt` |
| `history` | list | yes | `at`, `run`, `outcome` (`ok`, `info`, `error`), `request` or null, `text` |
| `toDo` | object | yes | `queueLimit`, `initiatives` (`name`, `themes`, `weight`), `otherWeight` |
| `share` | object | yes | `token`, `base`; both blank when nothing is shared |
| `snapshots` | list | yes | `day`, `releases` (title → `open`, `closed`) |
| `roles` | object | yes | role name → list of rights, in the reference's names |
| `settings` | object | yes | profile key, as a dotted path → the value the reference's settings give it, in the profile's form |

`hermes import <file> [--profile PATH] [--write]`: exit 0 when the report was printed, 2 otherwise.

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1, R2, R9 | `Export.kt` | `ExportTest.kt` |
| R3 to R8, R10 to R17 | `ImportCommand.kt` | `ImportCommandTest.kt` |

### Decisions and pitfalls

- **An export file between the two applications, not a reader of the reference's database** (2026-12-20, #28).
  The tables and columns of the reference bear the names of the instance it was written for, which a public
  repository does not hold, and its schema has no version. The script that knows them sits with the reference
  and dies with it, as the exporter of the parity fixtures does (`conformance.md` R9). HERMES gets a format it
  owns and can test with invented data.
- **Nothing is written without `--write`** (2026-12-20): the import cannot be undone short of removing the data
  folder, and its report is how the owner finds a wrong project or a stale export before it matters.
- **An empty application only** (2026-12-20): merging two sets of links, with their ratings, needs rules that one
  run in the life of an installation does not pay for.
- **The history is imported as it was written** (owner, 2026-12-20): its texts are in the reference's language
  and words. Rejected: leaving it in the archived database, where only a query reads it.
- **The snapshots are imported** (2026-12-20, #127): the store has their table since `storage.md` R23. The
  reference's counts of the whole project and the due date of a release in a snapshot are not exported: nothing
  reads them.
- **Roles are listed, not written**: see `roles-permissions.md`, "PBKDF2, not scrypt".
- **Pitfall**: the reference keeps two older columns for the work items of a link and for the followed fields in
  databases that an old SQLite could not alter; the script reads the current ones, which the reference fills at
  its start. The export is taken from a reference that has started at least once on its current version.
- **Pitfall**: the settings file of the reference may still hold older names when it was read and never saved;
  the script applies the reference's own renames before it writes `settings`.

### Open questions

None.

### Impacts on existing specs

- `storage.md`: a transaction that spans several writes; the entry days of one item set from outside a refresh;
  a state duration, a description backup, a draft, a history entry and a snapshot written with a given time.
- `history.md` and the catalogues: the source "reference" and its name on the page.
- `skeleton.md`: the usage line of `import`.
- `desktop.md` R3: the import takes the lock of the data folder.
- `docs/about/`: a page "Moving from the Python version", with the order of the cutover.
