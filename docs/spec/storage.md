# Local storage

_Role: the local store of HERMES, one SQLite file opened through SQLDelight, with its schema versions and migrations,
and its first two uses: the backups of descriptions taken before a rewrite, and the cache of the work items and
milestones of a project that a refresh replaces. Files covered:
`storage/src/jvmMain/kotlin/com/skohscripts/hermes/storage/LocalStore.kt`, `storage/build.gradle.kts`, the
migrations and queries of `storage/src/commonMain/sqldelight/com/skohscripts/hermes/storage/db/`. Tests:
`StorageTest.kt`._

Status: implemented on 2026-12-18; no part of the application opens the store yet (§ Out of scope). Ticket: #67.

## 1. Business need

### Problem and goal

HERMES keeps data on the user's machine between runs: what it read from the trackers, so that its pages do not wait
for a tracker at each display, and the safety copies it takes before it rewrites a description. The reference
implementation keeps both in a SQLite database whose schema it patches in place at start-up. The rewrite keeps the
same uses in a store of its own design ([decision 0003](../decisions/0003-technical-stack.md): SQLDelight on SQLite,
versioned migrations, the `storage` module on the JVM), whose schema version is written in the file, so that an
upgrade of HERMES upgrades the file without losing a row, and an older HERMES never damages a file written by a newer
one.

This slice makes the store real with its first two uses. The connector slice (#66) calls the backup before each
description write; the refresh that fills the cache, and the pages that read it, come with later slices (§ Out of
scope).

### Users and roles

- **The application**, the only caller: it chooses where the file lives, opens the store once, and gives it to the
  connectors and the pages. No user reads the file directly; a user who needs an old description back reads its
  backups with the store (R7) until a page shows them.
- **Team members**, whose descriptions are saved before HERMES rewrites them.

### Requirements

#### Opening and schema versions

- **R1.** When the application opens the store on a file that does not exist or is empty, HERMES creates the file and
  writes the current schema in it, at version 2; when the file already holds version 2, HERMES opens it as it is, with
  its data.
- **R2.** When the file holds an older version of the schema, HERMES upgrades it to the current version in one
  transaction, keeping every row; if a step fails, the file keeps its old version and its data, and the opening fails
  with the error of the step.
- **R3.** When the file holds a version newer than the one HERMES knows (it was written by a newer HERMES), HERMES
  refuses to open it, with "The local database <file> has schema version <n>, newer than version <m> that this HERMES
  knows: open it with a newer HERMES.", and changes nothing in the file.
- **R4.** When the file is a SQLite database that holds tables but no schema version (another application's
  database), HERMES refuses to open it, with "The file <file> is not a HERMES database: it holds tables but no schema
  version.", and changes nothing in the file.

#### Description backups

- **R5.** When a write path hands the store the previous text of a description it is about to rewrite, HERMES saves
  that text with the time of the save, and keeps the 20 newest backups of that item, deleting the older ones in the
  same transaction (GRD-07 for a work item, GRD-14 for a request). Every text handed is saved, an empty one or one
  equal to the newest backup included.
- **R6.** When two items have the same number in two projects, or the same project path on two trackers, HERMES keeps
  their backups apart: an item is identified by its tracker, its project and its reference in that project.
- **R7.** When the application reads the backups of an item, HERMES returns them newest first, each with its text and
  the time it was saved; an item without backups has none.
- **R8.** When saving a backup fails, HERMES raises the error to the write path and leaves the backups of the item as
  they were; whether the description is still written is the write path's decision (the storage side of GRD-15).

#### Work-item and milestone cache

- **R9.** When a refresh hands the store the work items and the milestones it read for a project, HERMES replaces the
  cached items and milestones of that project with them, and leaves the cache of every other project unchanged; the
  cached items of a project read sorted by number, its milestones by identifier (the storage side of PRV-03).
- **R10.** When a refresh replaces the cache, the items and milestones of the project that the new lists no longer
  hold are removed, and HERMES returns the number of items removed, the "pruned" count (the storage side of PRV-19).
- **R11.** When a refresh fails while the cache is being replaced, HERMES keeps the whole previous cache of the
  project, items and milestones, and raises the error to the refresh (the storage side of PRV-20). A list that holds
  the same work-item number or milestone identifier twice is such a failure.

### Business rules and data

- **The file.** One SQLite file, whose path the application gives when it opens the store. The parent directory must
  exist; HERMES creates the file, not the directory. Where the application keeps the file is the desktop slice's
  choice (§ Out of scope).
- **Schema version.** An integer written in the file, from 1. Version 1 holds the description backups; version 2 adds
  the work-item and milestone cache. A file without a version (version 0) and without tables is a new file.
- **Item key.** A tracker, a project and an item reference, three texts, compared exactly:
  - the tracker is the address of its API as the profile gives it (`deliveryTracker.apiUrl`, for example
    `https://tracker.example.org/api/v4`), so that two instances never share a key;
  - the project is the project path on that tracker (`group/app`), as work-item numbers are unique only in their
    project; a tracker that numbers its items across its projects, as the request tracker does, gives an empty
    project, so that a request moved to another project keeps its backups;
  - the item reference is the text the write path gives for the item, its number for a work item (`12`) or a request
    (`4321`).
  The same item written two ways (a trailing `/` on the tracker address) gets two keys: its backups are split, never
  mixed with another item's. The profile schema normalises the address when it is loaded, in the settings slice
  (§ Decisions).
- **Backups.** 20 per item, the newest kept, by order of saving; the time of a save is the store's clock in UTC, to
  the millisecond. There is no bound on the number of items.
- **Work item.** As the core defines it: number (from 1, unique in its project), title (any text, possibly empty),
  state (open or closed), web address.
- **Milestone.** Identifier on its tracker, title, and due date (a calendar day, or none).
- **Cache key.** A project of the cache is a tracker and a project path, as for the backups.

### Errors and edge cases

- **A file that is not SQLite**, a directory that does not exist, a file that cannot be read or written: the opening
  fails with SQLite's error, and HERMES does not write to the file.
- **A file written by a newer HERMES**: R3; the user keeps it for the newer version or moves it aside.
- **Two saves in the same millisecond**: kept in the order they were saved (R5).
- **A refresh that reads nothing**: the cache of the project becomes empty, and every item that was cached counts as
  pruned (R10); deciding that an empty answer is an error is the connector's.
- **A duplicate in a refresh's list**: the refresh fails and the previous cache stays (R11), since a tracker that
  lists an item twice may also have skipped one, which would then be pruned wrongly.
- **A failed backup**: R8; the write path catches the error.

### Non-functional requirements

- **Privacy**: the file holds descriptions written by teams and the titles of their work items; it stays on the
  user's machine and HERMES never sends it anywhere. The permissions of the directory that holds it are the desktop
  slice's.
- **Compatibility**: a file is upgraded in place by every later HERMES (R2), and refused by every earlier one whose
  schema version is lower (R3).

### Success criteria

- R1: a missing file and an empty file get version 2 and the tables of the backups and of the cache; a reopened file
  keeps its data (`StorageTest.kt::createsTheSchemaInANewFile`).
- R2: a file at version 1 with backups opens at version 2 with its backups and an empty cache
  (`StorageTest.kt::upgradesAVersionOneFileKeepingItsBackups`).
- R3: a file at version 3 is refused with the message, and its bytes are unchanged
  (`StorageTest.kt::refusesAFileOfANewerHermes`).
- R4: a SQLite file with another application's table is refused with the message, and its bytes are unchanged
  (`StorageTest.kt::refusesAnotherApplicationsDatabase`).
- R5: 25 saves of one item keep the 20 newest; an empty text and a text equal to the newest one are saved, in the
  order of saving when they share an instant; the time comes from the store's clock (`StorageTest.kt::keepsTheTwentyNewestBackupsOfAnItem`).
- R6: the same number in two projects, and the same project on two trackers, keep separate backups and separate
  counts of 20 (`StorageTest.kt::keepsBackupsApartByTrackerProjectAndItem`).
- R7: backups read newest first; an unknown item has none
  (`StorageTest.kt::keepsTheTwentyNewestBackupsOfAnItem`).
- R8: a save that fails while deleting the oldest backup raises, and the 20 backups of the item are unchanged
  (`StorageTest.kt::keepsTheBackupsWhenASaveFails`).
- R9: a refresh replaces the items and milestones of its project, sorted, and leaves another project's cache unchanged
  (`StorageTest.kt::replacesTheCacheOfOneProject`).
- R10: items and milestones that vanished are removed, and the count of removed items is returned
  (`StorageTest.kt::prunesWhatVanishedAndCountsIt`).
- R11: a refresh with a duplicate number, and one with a duplicate milestone, raise and keep the previous items and
  milestones (`StorageTest.kt::keepsThePreviousCacheWhenARefreshFails`).

### Out of scope / deferred

- **The write paths that call the backup**: comparing the new text with the live one and skipping the backup when
  they are equal, and writing the description even when the backup fails (the caller's side of GRD-15), with the
  backup of a work item (GRD-07): the GitLab connector slice (#66), whose connector takes a function of the shape
  `suspend (itemId: String, previous: String) -> Unit` that the application adapts to R5; the re-read and backup of a
  request (GRD-14): the request-tracker connector slice ("Redmine connector, links and sync").
- **A page that shows or restores the backups**: none in the reference either; the backups are read with R7.
- **The refresh run**: reading the tracker (GET only, no notification), then handing the lists to the store (the rest
  of PRV-03), the history entry and the notices with the counts (the rest of PRV-20), and the isolation of a failed
  refresh from the request sync of the same run: the first slice whose page reads the cache, the work queues slice in
  the plan's order; "Sync everything", which runs it with the request sync and the dependency engine (PRV-07), and its
  progress page (PRV-08): the "Redmine connector, links and sync" slice.
- **Transition tracking**: the entry dates in a milestone and in a phase, the blocked-since date and the phase
  durations maintained at each refresh (PRV-04, PRV-23, PRV-24, PRV-25), and **the daily snapshots** that feed burn-up
  and scope growth (PRV-05): the "Forecasting, roadmap, weekly report" slice, their first reader. They add columns
  and tables to the cache, with migrations (R2); the replacement of R9 becomes an update of the rows that keeps what
  the refresh does not read.
- **The run durations** of the remaining-time countdown (PRV-09): the "Redmine connector, links and sync" slice, with
  the progress page.
- **The sync history** and its page (PRV-10, PRV-28, PRV-29, PRV-30): the "Settings, secrets, roles, sharing, history"
  slice.
- **The upgrade of the reference's database in place** (PRV-31): the rewrite never opens the reference's database; its
  own files are upgraded by R2, and the reference's data is imported at cutover (Phase 6, #28).
- **Where the application keeps the file**, the permissions of that directory, and opening the store at start-up: the
  "Desktop packaging" slice, which owns the data directory (DSK-09, DSK-11, DSK-14 name it); until then no part of the
  application opens the store. That slice also adds the JDK's `java.sql` module to the application image, which the
  SQLite driver needs.
- **More fields of a work item or a milestone**: the connector slice added fields to the core's `WorkItem` and a core
  `Milestone`; the slice that first refreshes the cache (the work queues slice, with the refresh run above) chooses
  which of them the cache keeps, and replaces `CachedMilestone` by the core's `Milestone`, in one migration
  (§ Decisions).
- **Cleaning the cache of a project that is no longer configured**: its rows stay until a refresh of that project;
  nothing reads them.

## 2. Technical solution

### Design

- `LocalStore.kt`, package `com.skohscripts.hermes.storage`:
  - `LocalStore.open(file, clock)` (R1 to R4): opens the file with SQLDelight's JDBC SQLite driver, reads
    `PRAGMA user_version`, and in one transaction refuses a newer version (R3) or a version-0 file with tables (R4),
    else runs the missing migrations of the generated schema from that version and writes the new version (R1, R2).
    On any failure it closes the driver before raising. `clock` is a `java.time.Clock`, UTC by default.
  - `saveDescriptionBackup(tracker, project, item, previous)` (R5, R6, R8): in one transaction, inserts the backup
    and deletes the item's backups beyond the 20 newest (`BACKUPS_KEPT`).
  - `descriptionBackups(tracker, project, item)` (R7): the item's backups, newest first, as `DescriptionBackup(text,
    savedAt)`.
  - `replaceProjectCache(tracker, project, items, milestones)` (R9 to R11): in one transaction, reads the cached
    numbers, deletes the project's items and milestones, inserts the new lists, and returns the count of cached
    numbers absent from the new list.
  - `workItems(tracker, project)` and `milestones(tracker, project)` (R9): the cache of a project, as the core's
    `WorkItem` and as `CachedMilestone(id, title, dueDate)`.
  - `close()`: closes the driver. `StoreOpenException` carries the messages of R3 and R4.
- The SQL is in `storage/src/commonMain/sqldelight/com/skohscripts/hermes/storage/db/`: the migrations `0.sqm` and
  `1.sqm`, and the queries `DescriptionBackup.sq` and `Cache.sq`; SQLDelight generates the database class
  `HermesDatabase` and its queries into `storage/build/`, and derives the schema from the migrations.
- The functions are blocking (JDBC): a caller in a coroutine runs them on `Dispatchers.IO`. No code calls the store
  yet; the slice that wires the connector to it (§ Out of scope) adapts `saveDescriptionBackup` to the connector's
  `suspend (itemId: String, previous: String) -> Unit`, with the tracker and project of that connector.

### Data model and migrations

The schema is written once, in the numbered migrations: migration `N.sqm` takes a file from version N to N + 1, and a
new file runs them all from 0. SQLDelight derives the schema from them (`deriveSchemaFromMigrations`), so the current
version is the number of migration files.

| Version | Migration | Tables |
|---|---|---|
| 1 | `0.sqm` | `description_backup` (`id` integer key, autoincrement; `tracker`, `project`, `item`, `description` texts; `saved_at` milliseconds since 1970 UTC), indexed on `tracker`, `project`, `item` |
| 2 | `1.sqm` | `work_item` (`tracker`, `project`, `number`, `title`, `state` (`OPEN` or `CLOSED`), `web_url`; key `tracker`, `project`, `number`), `milestone` (`tracker`, `project`, `id`, `title`, `due_date` (ISO date or null); key `tracker`, `project`, `id`) |

The version is SQLite's `PRAGMA user_version`. A later slice adds `2.sqm` for version 3, and a test that opens a
version-2 file with data.

### Interfaces

| Function | Parameters | Result |
|---|---|---|
| `LocalStore.open` | `file: Path`, `clock: Clock = Clock.systemUTC()` | the open store; throws `StoreOpenException` (R3, R4) or SQLite's error |
| `saveDescriptionBackup` | `tracker`, `project`, `item`, `previous`: texts | nothing; throws on failure (R8) |
| `descriptionBackups` | `tracker`, `project`, `item` | `List<DescriptionBackup>`, newest first |
| `replaceProjectCache` | `tracker`, `project`, `items: List<WorkItem>`, `milestones: List<CachedMilestone>` | the pruned count; throws on failure (R11) |
| `workItems`, `milestones` | `tracker`, `project` | the cached lists, sorted |

| Constant | Value |
|---|---|
| `LocalStore.BACKUPS_KEPT` | 20 |
| schema version | 2 (`HermesDatabase.Schema.version`, generated) |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R4 | `LocalStore.kt` (`open`), `0.sqm`, `1.sqm` | `StorageTest.kt` |
| R5 to R8 | `LocalStore.kt`, `DescriptionBackup.sq` | `StorageTest.kt` |
| R9 to R11 | `LocalStore.kt`, `Cache.sq` | `StorageTest.kt` |

### Decisions and pitfalls

- **The version is read and written by HERMES, not by the driver** (2026-12-18): the JDBC driver's constructor that
  takes a schema creates or migrates by itself, but opens a file of a newer version without a word, and does not run
  the migration in a transaction. HERMES reads `user_version` itself, as Kairos does for its own reasons
  (SKOHscripts/Kairos, `KairosStore`). Rejected: that constructor.
- **The schema lives in the migrations only** (2026-12-18): with the tables in `.sq` files, each table would be written
  twice, in its `CREATE TABLE` and in its migration, and SQLDelight would need a copy of every old schema to check
  that they agree (Kairos's `verifyMigrations` and its `.db` files). Derived from the migrations, a table is written
  once. The migrations are numbered from 0 so that the version written in the file is the number of migrations: from
  `1.sqm`, SQLDelight would count one version more than there are steps.
- **Two versions in the first slice** (2026-12-18): the backups (version 1) and the cache (version 2) arrive together,
  but are split so that the migration path is proven by a test on real tables before a released file depends on it
  (`upgradesAVersionOneFileKeepingItsBackups`). No released HERMES wrote version 1. Rejected: one version and a
  migration that exists only in the tests, which would need a second database definition.
- **One backup table for work items and requests** (2026-12-18): the reference has two, keyed by project and number
  for one and by number for the other. The tracker address separates them here, so one table and one function serve
  both. The project is in the key because work-item numbers are unique only in their project.
- **The item reference is text** (2026-12-18): the connector's backup function gives `itemId: String`; the store does
  not parse it. Rejected: a number, which would make the application convert what the connector already gives.
- **Order by saving, not by time** (2026-12-18): the reference orders by the time of the save, so two saves in the same
  instant have no order. The autoincrement key orders them; the time is kept for the reader.
- **Every text is saved** (2026-12-18): the reference compares the old and new text before it calls the backup, not
  after; the store does not compare again, so a write path that rewrites a description with the text of its newest
  backup still gets a backup of what it replaces.
- **A duplicate fails the refresh** (2026-12-18): the reference keeps the last of two rows read with the same number.
  Here the table's key refuses it and the whole replacement is rolled back (R11), as a list with a duplicate is a sign
  of a read that shifted between pages, which may have skipped another item.
- **Replace, not update** (2026-12-18): the cache holds only what a refresh reads, so deleting the project's rows and
  inserting the new ones gives the same result as an update, in fewer lines. The transition tracking turns it into an
  update when rows carry what the refresh does not read (§ Out of scope).
- **The milestone type is the store's until the cache is refreshed** (2026-12-18): the core had no milestone when this
  slice was written, and the connector slice, which reads them, worked on the core at the same time. `CachedMilestone`
  holds the three fields a reader of the cache needs first (the due date of PRV-22). The store takes the core's
  `Milestone` instead (question 2 of the owner's answers, below), in the slice that first refreshes the cache.
- **Blocking functions** (2026-12-18): JDBC is blocking, and the module is on the JVM only. The caller chooses its
  dispatcher. Rejected: SQLDelight's asynchronous generation, which only the browser driver needs.
- **The SQL files are in `commonMain`** (2026-12-18), SQLDelight's default folder, though the module has only the JVM
  target; the Kotlin code is in `jvmMain`.

- **The owner's answers to the questions of this slice** (owner, 2026-12-18: every recommendation taken). The
  questions were recorded while writing the slice, each keeping the smallest option until answered:
  1. *The licence of SQLite*: the SQLite JDBC driver (Apache-2.0) bundles the SQLite library, which is in the public
     domain, a case the licence list of `build.md` did not name. Answer: the public domain joins that list, with SQLite
     as its case (`build.md` § Business rules, "Licences"); it puts no condition on distribution.
  2. *The milestone type*: `CachedMilestone` belonged to the store while the core had no milestone; the connector slice
     has since added the core's `Milestone`. Answer: the store takes the core's `Milestone` in place of its own. Not
     applied yet: nothing reads the cache, the core's type holds fields the cache does not keep (whether the milestone
     is open, its start date, description and web address), and the slice that first refreshes the cache (the work
     queues slice, § Out of scope) decides which of the new `WorkItem` and `Milestone` fields the cache keeps, in one
     migration. Switching today would read back an open state the cache never stored, or need that migration now.
  3. *The tracker part of the key is the API address as written* (§ Business rules, "Item key"): two spellings of one
     address split the backups and the cache. Answer: keep it; the profile schema normalises the address (no trailing
     `/`) when it is loaded, in the settings slice.

### Open questions

None.
