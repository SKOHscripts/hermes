# Local storage

_Role: the local store of HERMES, one SQLite file opened through SQLDelight, with its schema versions and migrations,
and its first two uses: the backups of descriptions taken before a rewrite, and the cache of the work items and
milestones of a project that a refresh replaces, with the days each work item entered its release, its workflow
state and its blocked state; the release note drafts of a project; with where the application keeps the file, how it
opens it when it starts, the refresh run that fills the cache, and the refreshes, the whole readings of a large project and
the readings of the history that HERMES starts by itself. Files covered:
`storage/src/jvmMain/kotlin/com/skohscripts/hermes/storage/LocalStore.kt`,
`storage/src/jvmMain/kotlin/com/skohscripts/hermes/storage/UpgradeCopies.kt`, `storage/build.gradle.kts`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/backlog/EntryDays.kt`, the
migrations and queries of `storage/src/commonMain/sqldelight/com/skohscripts/hermes/storage/db/`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Store.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/AutoRefresh.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/PagedReading.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/HistoryReading.kt`. Tests: `StorageTest.kt`,
`UpgradeCopiesTest.kt`, `StoreTest.kt`, `LockTest.kt`, `AutoRefreshTest.kt`, `PagedReadingTest.kt`,
`FollowedBudgetTest.kt`, `HistoryReadingTest.kt`, `EntryDaysTest.kt`,
`ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18 (#67); the application opens the store and refreshes the cache since 2026-12-19
(#83), keeps the settings of a project since #86, and the entry days of the work items since 2026-12-19 (#133); it
refreshes by itself since 2026-12-27 (#356), and since the same day reads the history of the tracker by itself, leaving
a part of its limit to the other tools (#238); it keeps a copy of the file before it upgrades it (R36, R37) since
2026-12-29 (#258); it reads a project of tens of thousands of requests page after page (R38) since 2026-12-30 (#461). Tickets: #67, #83, #86, #133,
#356, #238, #258, #461.

## 1. Business need

### Problem and goal

HERMES keeps data on the user's machine between runs: what it read from the trackers, so that its pages do not wait
for a tracker at each display, and the safety copies it takes before it rewrites a description. The reference
implementation keeps both in a SQLite database whose schema it patches in place at start-up. The rewrite keeps the
same uses in a store of its own design ([decision 0003](../decisions/0003-technical-stack.md): SQLDelight on SQLite,
versioned migrations, the `storage` module on the JVM), whose schema version is written in the file, so that an
upgrade of HERMES upgrades the file without losing a row, and an older HERMES never damages a file written by a newer
one.

The first slice (#67) made the store real with its first two uses. The second (#83) gives it to the application:
the file has a place, the application opens it when it starts, the cache keeps every field that the connector reads,
and a refresh run fills it. The "To do" page (#86) is the first to read the cache and to run the refresh
(`work-queues.md` R22, R25); it keeps its settings in the store (R17).

### Users and roles

- **The application**, the only caller: it chooses where the file lives, opens the store once, and gives it to the
  connectors and the pages. No user reads the file directly; a user who needs an old description back reads its
  backups with the store (R7) until a page shows them.
- **Team members**, whose descriptions are saved before HERMES rewrites them.

### Requirements

#### Opening and schema versions

- **R1.** When the application opens the store on a file that does not exist or is empty, HERMES creates the file and
  writes the current schema in it, with its version (§ Interfaces); when the file already holds that version, HERMES
  opens it as it is, with its data.
- **R2.** When the file holds an older version of the schema, HERMES upgrades it to the current version in one
  transaction, keeping every row; if a step fails, the file keeps its old version and its data, and the opening fails
  with the error of the step. A copy of the file is kept first (R36).
- **R3.** When the file holds a version newer than the one HERMES knows (it was written by a newer HERMES), HERMES
  refuses to open it, with "The local database <file> has schema version <n>, newer than version <m> that this HERMES
  knows: open it with a newer HERMES.", and changes nothing in the file. In a file that it opens, the rows of a kind of
  insight that it does not know, or of an outcome that it cannot read, are shown on no page.
- **R4.** When the file is a SQLite database that holds tables but no schema version (another application's
  database), HERMES refuses to open it, with "The file <file> is not a HERMES database: it holds tables but no schema
  version.", and changes nothing in the file.
- **R36.** When HERMES is about to upgrade a file (R2), it first keeps a copy of it in `backups/` of the data directory,
  named by the version that the file holds and the day of the machine, `hermes-v<version>-<day>.db`, then `-2`, `-3`
  before `.db` when that name is taken: it replaces no copy. The copy is the whole file as it was, with the last rows
  that a journal beside a file not closed properly still holds. HERMES checks the copy with SQLite, compares its version
  and each of its rows with those of the file, and puts it on the disk before it changes anything.
  - When a copy of that version already holds what the file holds, as after an upgrade that failed, no other is made. A
    new file, and one at the current version, give none.
  - When the copy cannot be written, or does not hold what the file holds, HERMES does not upgrade: the file stays as it
    is, nothing is left of the copy, and the opening fails with "The local database <file> was not upgraded, as no
    checked copy of it could be kept in <directory> first: <what failed>. Nothing was changed in it, and the HERMES
    before this one still opens it. Free some space on the disk or make that folder writable, then start HERMES again."
  - The copy of an encrypted file is encrypted with the same key, with nothing in clear on the way (`encryption.md` R7),
    and one in clear is encrypted with the installation (`encryption.md` R8).
- **R37.** Once a file is upgraded, HERMES keeps the 3 newest of these copies and deletes the older ones. It counts them
  apart from the copies of the learning base, automatic or kept before its own upgrade (`machine-learning.md` R41, R42):
  none ever takes the place of another. When a file is refused because a newer HERMES wrote it (R3) and `backups/` has a copy of a version that this
  HERMES knows, HERMES names the newest: on the standard error after the message of R14, "To go back to this HERMES,
  put the copy <copy> in the place of that file: what was done since that copy is lost.", and on the unlock page
  (`encryption.md` R10). HERMES never puts a copy back by itself.

#### Description backups

- **R5.** When a write path hands the store the previous text of a description it is about to rewrite, HERMES saves
  that text with the time of the save, and keeps the 20 newest backups of that item, deleting the older ones in the
  same transaction (GRD-07 for a work item, GRD-14 for a request). Every text handed is saved, an empty one or one
  equal to the newest backup included. Whether a project has backups tells that HERMES wrote its descriptions (`dry-run.md` R2).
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

- **R12.** When a refresh replaces the cache of a project, HERMES records the time of the replacement in the same
  transaction; the application reads it as the time of the last refresh of that project, and reads none for a
  project that was never refreshed.
- **R13.** When the application reads the cache of a project, HERMES gives each work item and each milestone with every
  field that the refresh handed, as the core defines them (`providers.md` R1, R8). A work item cached by version 2 of
  the schema, which kept its number, title, state and web address only, reads with the other fields empty, and such a
  milestone reads as open. Whether a closed item was not delivered (`product.md` R12) is unknown before version 9, and
  read as delivered until the next refresh.
- **R34.** When a refresh of a tracker of a product of several reads the links of its work items (`product.md` R18),
  HERMES keeps them after the cache (R16), in place of those of the project: for each, the number of the work item,
  whether the other end is its parent, blocks it, is blocked by it, is related to it by a native link or is mentioned (`product.md` R20; a request that
  HERMES reads whole and that a blocked-by section names is kept so too, `product.md` R77), the web address
  of the other end, empty when the tracker hides it, and its title and state when the tracker gave them. The links of
  a work item that the cache does not hold are left out. When the tracker refuses them, the last ones stay, beside the
  mentions of what was read, and what it said is the setting `links.failure` (R17), empty after a reading that went
  well. A refresh that does not ask for them, such as the one after a write, changes none, and a link that HERMES
  writes, native or in a description, is added to them (`product.md` R24). A file older than version
  10 has none. The store gives them back by number, and the web address of one cached work item, which says where the
  project stands. A refresh of a product of several also keeps, as the setting `links.moved` (R17), by number, the web
  address of what each work item that it left out became (`product.md` R11), whether or not it reads the links; the
  reading after a write reads it, and an older HERMES ignores it. It keeps too, as the setting `people.names` (R17), the
  displayed names of the assignees by username (`product.md` R32), which each refresh replaces; with one tracker, a
  refresh empties it when there is one, and makes none.
- **R31.** When two writes of the store meet, the second waits for the end of the first, and neither fails: a refresh
  replaces the cache while a reading of the history keeps its events (R25), for example. The driver gives up after 3
  seconds.

#### The store in the application

- **R14.** When the owner runs `hermes` to serve (`skeleton.md` R10), HERMES opens the store before it listens, on
  the file `hermes.db` of its data directory: `$XDG_DATA_HOME/hermes`, or `~/.local/share/hermes` when the variable
  is unset or empty. On an encrypted installation the store opens when the passphrase is typed, with the key of the
  installation, and one that does not open keeps HERMES locked, with the same message on the unlock page and the
  standard error (`encryption.md` R1, R3); an installation that has not said how it is protected opens it once it
  has (`encryption.md` R9). It creates the directory, with its parents, when it does not exist, readable and writable by the
  user only where the file system has POSIX permissions. When the directory cannot be created or the store does not
  open (R2 to R4, or SQLite's error), HERMES prints "local database <file>: <message>" on the standard error and
  exits with code 2 without listening. `hermes --version` and `hermes token set` do not open the store. The
  learning base is another file of the same directory, `learning.db`, which the store never reads nor writes
  (`machine-learning.md` R41), and its automatic copies are in `backups/` of that directory (`machine-learning.md`
  R42).
- **R15.** When the owner runs `hermes --demo` (`skeleton.md` R14), HERMES opens the store in a temporary folder of its own (`desktop.md` R19), which
  it deletes when it stops, so a demo never reads or writes the user's data; what the demo remembers of former days is
  written there first (`demo.md` R8). It refreshes the cache of each tracker of the demo
  once (R16) and gives it the history of its work items before it listens, and a refresh that fails there is printed on the standard error, prefixed
  with "refresh: ", without stopping the demo.
- **R16.** When the application refreshes the cache of the profile's project, HERMES reads the work items and the
  milestones of the project from the delivery tracker, by reads only, so that nothing is written and nobody is notified
  (PRV-03); replaces the cache with them (R9 to R12), under the tracker address and the project path of the profile,
  each item with the entry days that the tracking of the profile gives it (R19); and gives the counts: the items read,
  the open ones, the closed ones and the pruned ones (the counts of PRV-20). The hierarchy is read before the cache is
  replaced, and never fails the refresh (`backlog.md` R19); after it comes the record of the learning base, when the
  profile has one, which never fails it either (`machine-learning.md` R6, R19, R39, R41) and, afterwards and in the
  background, writes the copy of the day of that base (`machine-learning.md` R42) and reads the history of the work
  items (`machine-learning.md` R57), then the learning sources of the profile (`machine-learning.md` R7). When a read
  fails, HERMES leaves the cache as it was and raises the tracker's error to the caller (the cache side of PRV-20).
  When a refresh of the project that began after this one has already ended, as the one that follows the change of a
  milestone may, this one gives its counts and leaves the cache and the base as the other left them.
- **R17.** When the application keeps a setting of a project, a key and a text, HERMES stores it under the tracker
  and the project of the cache key, replacing the text kept before under that key; the application reads it back, and
  reads none for a key never kept. Two projects keep their settings apart: the links, the choices of the "To do" page,
  the dry run (key `dryRun`, `dry-run.md` R2), the hierarchy that the last refresh read (key `hierarchy`,
  `backlog.md` R19), how long its last synchronisations lasted (key `sync.durations`, `dependencies.md` R43), the events
  that the readings of the history gave, and how far one that stopped is (keys `history.events` and `history.cut`, R25).
  What a refresh reads beside the work items (the hierarchy, `links.moved` and `links.failure`, R34) is a change of the
  cache when it is another text than the one kept (`insights.md` R6); the other settings are none.
  The settings of the application itself, which belong to no project, are kept the same way under an empty tracker and
  an empty project (`roles-permissions.md` § Data model and migrations; key `guide:<role>`, `feature-guide.md` R21).
- **R18.** When the application saves one work item of a project, after it changed it in the tracker (`backlog.md`
  R10), HERMES replaces the cached item of that number, or adds it, and leaves the other items, the milestones and
  the time of the last refresh as they were. The item gets its entry days as at a refresh (R19, PRV-22). A refresh that
  was reading at that moment may have read the item before the change, or not have seen it: when it ends, the item stays
  as it was saved, unless the refresh read a later time of change.

#### The refreshes that nobody asks for

- **R28.** When the pages open, at the start of HERMES or at its unlock (`encryption.md` R3), and each time somebody who
  may refresh (`work-queues.md` R25) opens a page, HERMES refreshes by itself the trackers whose data is due, as R16
  and `product.md` R8 and R9 say. It reads in the background: neither the start nor the page waits for it.
  - The data of a tracker is due when it was never read, when its last refresh is `refreshAfterHours` old or more, and,
    for a value of 24 or less, when its last refresh was on an earlier day of the machine. The key is the tracker's, in
    the profile (`skeleton.md` § Business rules and data, `product.md` § Interfaces): 24 hours without it; with 0,
    HERMES never reads this tracker by itself.
  - HERMES reads nothing by itself in a demo (R15), for a shared view (`exports-and-sharing.md` R11), for a page that it
    refuses, nor from a tracker without a token that serves (`skeleton.md` R8). Once "Settings" has stored one that does
    (`settings.md` R9), the page that follows starts the reading.
  - It starts nothing while a refresh or a synchronisation runs. One of those asked while HERMES reads by itself waits
    for the end, but "Refresh" then takes what HERMES read, and reads the other trackers only. A reading of the history
    (R30) waits for none of them, and none waits for it.
  - A tracker that could not be read keeps its data (`product.md` R8), and HERMES asks it nothing by itself for 15
    minutes, or for as long as it asks to wait (`product.md` R9) when that is longer; the same after a "Refresh" that
    could not read it. Another token ends this wait.
  - When HERMES stops, it first stops reading, and keeps nothing of what it had not kept yet.
- **R38.** When a tracker gives its work items page after page (`providers.md` R59), HERMES reads the project whole once, in the background, then
  only what changed.
  - The **whole reading** starts when R28 would refresh a tracker that was never read, and runs beside the refreshes and the synchronisations: no
    page nor reading waits for it. Each page is kept as soon as it is read, with the place of the next one, apart from the cache: no page and no
    figure counts a part of a project. A reading that HERMES stopped, or that failed, goes on from that place.
  - The links that come with a page (`providers.md` R62) are kept with it, whatever the parts of the tracker (`product.md` R48), and those of a work item read again take the place of what was kept of it, at
    both ends: a link that is gone from the tracker leaves with the next change of either.
  - Meanwhile the chip of R29 says how far it is: "HERMES is reading the project for the first time: 12,400 of 48,000 work items read. The
    pages show them once it has finished.", and so do the notice of "Refresh", which is no failure, the page "Product" (`product.md` R77), the line of the tracker on the home page and its card on "Settings"
    (`settings.md` R19).
  - When the last page is kept, a refresh takes what was read (R16), with what changed during the reading: only then is the project
    in the cache, whole.
  - A **refresh** then asks for what changed since the last one, an hour of overlap included, puts it over the cached work items, and reads the
    milestones and the number of work items of the tracker. The rest is as R16 says: the whole list is kept, so the entry days, the parents, the record
    and the figures follow as for any tracker.
  - A **deleted** work item is in no answer. When the tracker counts another number of work items than the cache, a whole reading starts again
    7 days after the last one; without that, 30 days after it. It runs as the first one, the pages showing the cache meanwhile, and what it
    did not find leaves the cache.
  - It waits as long as a busy tracker asks (`product.md` R9), five times in a row at most, a minute when the tracker does not say. Another error is
    said once, as in R29, and the reading goes on by itself after the 15 minutes of R28.
  - A page on which none of its work items can appear does not read them all: those alone that a link, an answer or "To do" (`work-queues.md` R43) names, by
    their number. So do the links of a tracker whose requests are only followed (`product.md` R77), whatever the page. The pages that cover the
    whole product, "Product", "Releases", "Report" and the closest work items among them, read such a tracker so too: what they show of it is tied to a work item of another one.
    The list that somebody asks for of such a tracker (`product.md` R48) reads its open work items alone.
  - A large project takes seconds to write, during which SQLite lets nobody read the file: a page asked meanwhile waits, 30 s at most, in place of the
    3 s of the driver, after which it failed.
  - With `refreshAfterHours` at 0, a whole reading that is due starts at a "Refresh", and at nothing else; HERMES being stopped, the next "Refresh" goes on
    with it.
  - The **history** (R25) of such a project is that of its open work items: one request each. The days of the closed ones, their stays and what
    the base learns from them (`machine-learning.md` R57) are those that the refreshes see from the first one on, and the page "Product" says it. The
    stays that the refreshes recorded are left as they are. The list gives the days when each work item was created and closed: HERMES learns from them
    when a work item is closed (`machine-learning.md` R20), as for any tracker. It does not learn when one leaves its state, since the open ones alone
    would make each state longer than it is.
- **R29.** When HERMES reads by itself (R28), it says so, and says a success with no notice, as nobody asked for one:
  - While it reads, the header of every page has the chip "Reading the project" (`application-theme.md` R4), whose
    sentence is "HERMES is reading the project by itself: the pages show what it read once it has finished." A shared
    view does not have it. While the cache holds no work item, the page "Work items" says "HERMES is reading the project
    for the first time: its work items show here once it has finished." (`backlog.md` R1), and the browser loads it again
    every five seconds, without script, unless it shows a notice, which would go, or the card of the guided tour
    (`feature-guide.md` R12), whose buttons would lose the focus. No other page loads itself again:
    somebody may be typing there. "To do" says the same sentence of a project that was never read (`work-queues.md` R24).
  - When it ends, the history has one run, "refresh by HERMES itself", for each tracker it read, with one entry
    (`history.md` R1, R3).
  - When a tracker could not be read, HERMES says so in the words of "Refresh" (`work-queues.md` R25, `product.md` R8),
    with what to do about it (`providers.md` R46): once, in an alert at the top of the next page that somebody who may
    refresh opens (`application-theme.md` R27), and on its standard error. Nobody else is told, a page that loads itself
    again leaves the alert to the next one, and a refresh that succeeds in between leaves nothing to say. As long as no
    refresh of this tracker succeeds, the same kind of failure is said again neither there nor in the history. An error
    that is not a tracker's is said in the same way, once for all the trackers that it stopped, with "an unexpected
    error" in place of a message that it lacks; its class is then on the standard error alone.

#### Entry days and state durations

- **R19.** When a work item enters the cache, at a refresh or at a save, HERMES gives it the days it entered what
  it holds: its release, the title of its milestone; its workflow state, the most advanced of the profile's among
  its labels (`work-queues.md` R20); and its blocked state, when it bears the blocked label of the profile, or,
  without that key, when its blocked-by section declares a work item, of its project or, in a product of several
  trackers, of another one (`product.md` R18), or a request that is not lifted (PRV-25). An
  item the cache did not hold gets prudent bounds: the day of its creation for the release, the day of its last
  update for the state and for the blocked state (PRV-23). An item the cache held keeps a day while what it dates
  is the same as at the last refresh, gets the current day when it changed or when the day was missing, and loses
  the day of what it holds no more (PRV-04). Without the `dependencies` of the profile only the release is
  followed. The days are local: nothing of them is read from the tracker or written to it. HERMES keeps the day of the
  first refresh of a project, up to which these bounds may stand for a day it does not know (`weekly-report.md` R12); the
  day of the oldest snapshot of the project (R23) stands for it when it is earlier, or when an earlier version read the
  project first.
- **R20.** When a work item the cache held leaves a workflow state, for another or for none, HERMES records the
  whole days from the day it entered it to the current day, with the state and the day of the record, for its
  project; nothing when the entry day is missing, unreadable or after the current day, or when the work item was closed
  without being done (`product.md` R12). A recording deletes the
  records of the project older than 550 days (PRV-24).
- **R21.** When the application keeps a release note draft of a project (`release-notes.md` R6), HERMES stores it
  under the tracker address and the project path, with a number of its own, from 1 and never given twice in the
  file, even after a deletion, and the times of its creation and of its last save. It gives the drafts of a
  project, the last saved first, and one draft by its number; it replaces a draft that exists and dates the save;
  it deletes one; a save and a deletion answer whether the project had the draft (REL-02, REL-06).
- **R22.** When a synchronisation ends (`history.md` R1), HERMES stores its entries under the tracker address and
  the project path, in the order they are given: the start of the run, the time, the source, the outcome, the
  work item or the request, and the text. It gives the newest entries of a project, the last stored first, up to
  a number asked, and the number of entries the project has (PRV-10).
- **R23.** When a refresh replaces the cache of a project, HERMES records in the same transaction the snapshot of the
  day (R19's day): for each release that a work item of the new list bears, the number of its open items and the number
  of its closed ones, those closed without being done left out (`product.md` R12). The snapshot of a day replaces the
  one an earlier refresh of that day recorded, a release that no longer has an item included; the save of one work item
  (R18) records none. HERMES gives the snapshots of a release of a project, oldest day first, and never deletes one
  (PRV-05).

#### The history of the tracker

- **R24.** When HERMES reads what the tracker's history settles of a work item, from its milestone events and its
  label events (`providers.md` R8) taken in the order of their time, an event without a day being left out:
  - the day it entered its release is the day of the last addition of that milestone that no removal of it
    followed;
  - each workflow state of the profile, read without case, added then removed gives a stay: the state, the whole
    days from the addition to the removal, and the day it was left; a removal without addition gives none;
  - the day it entered its state is the day of the addition of that state that no removal followed;
  - with a blocked label in the profile, the day an item that bears it was blocked is the day of the last
    addition of that label that no removal followed.
  What the events do not settle has no day here: the release was removed last, the state was never added, the
  item holds no release or no state (PRV-06).
- **R25.** When HERMES reads the history of a project, by itself (R30) or on request (R26), it reads the two lists of
  events of every cached work item, by reads only, in one order: the closed ones first, the last closed first, then the
  open ones. It asks for them many at a time where the tracker can (R35). Once it has them all, it writes in one transaction: each item read gets the days R24
  settles, the days recorded staying for the others; with a blocked label in the profile, an item that does not bear it
  loses its blocked day; the state durations of the project are replaced by the stays found, each recorded on the day it
  was left, those left more than 550 days ago left out (R20), and those of a work item closed without being done
  (`product.md` R12); and the time of the reading is recorded, with that of the refresh whose data it looked at. A
  second reading gives the same store (PRV-06, PRV-26). Nothing is written for a project without a cached work item.
  - HERMES keeps the events it reads, after every 100 work items and when the reading stops, and does not ask again for
    those it has. They stand as long as the time of change, the milestone and the labels of the cached work item are the
    same as then, and the profile has the same workflow states and blocked label. A work item that entered the cache or
    changed while the reading went on is read before anything is written. The events stay once the reading has ended,
    for the next one.
  - A work item whose events the tracker refuses is asked for once more after the others, unless the tracker no longer
    has it; it is then skipped and counted. That holds as long as the tracker still gives the events of the work item
    read last, or of one of the two read before when it no longer has that one; when it does not, the reading stops with
    what it answers then. A reading that has read no work item yet, or none that the tracker still has, stops at the
    third refusal, or at the last work item.
  - When the tracker answers that its limit of requests is reached, HERMES waits as a refresh does (`product.md` R9).
    Beyond that patience, the reading stops there.
  - A reading that stops leaves the entry days, the state durations and the time of the last reading as they were.
    HERMES keeps how far it is, and goes on from there (R30).
  - The events read also go to the record of the learning base, when there is one, as each work item is read: it keeps
    them with their real days (`machine-learning.md` R6, R57) and never fails the reading. The reading may start before the base
    has recorded the refresh: what the base cannot take yet is given to it again when the reading ends, with its comments, and the
    tracker is not asked again. HERMES says on its error output how many the base still cannot take, and takes them later from the events
    it keeps (`machine-learning.md` R57).
- **R30.** When the pages open, at the start of HERMES or at its unlock (`encryption.md` R3), when a refresh that HERMES
  made by itself ends (R28), and each time somebody who may refresh (`work-queues.md` R25) opens a page, HERMES reads by
  itself the history (R25) of each tracker that has one and where it is due. It reads in the background: no page, no
  refresh and no synchronisation waits for it. Several trackers are read side by side, those at one address one after
  the other (R33), each by one reading at a time.
  - The history of a tracker is due, once its project was refreshed, as long as it was never read to its end, when a
    reading stopped, and from the refresh made on the 30th day after the one whose data the last reading looked at: it
    then asks only for what changed between the two (R25). With `refreshAfterHours` at 0 (R28), it is due only behind a
    refresh asked since HERMES started.
  - A reading that stopped goes on by itself, whether a page is open or not: when the wait that the tracker asked for is
    over, or one minute later when its limit names none; 15 minutes later after another failure, and after a try that
    read nothing, unless the tracker asks for longer. What stopped it is said on the standard error, after "history: ",
    once as long as it is the same.
  - When HERMES stops, so does the reading, which keeps what it read; it goes on at the next start.
  - A demo starts with the history of its work items (R15, `demo.md` R8). HERMES reads once what it would lack.
- **R32.** When the tracker says what is left of its limit of requests (`providers.md` R48), a reading of the history
  (R25) leaves the last of them to the other tools of the person and to HERMES itself. It looks before it asks for
  50 work items (R35), once whatever the number of requests that this takes, and before it asks for one alone; it uses
  what an answer already brought: when only those are left, it rests until the tracker counts again from nothing, then goes on by itself, whether a page
  is open or not. The page "Releases" says so (R26); the standard error has nothing, as nothing failed.
  - A reading that HERMES starts by itself (R30) leaves a fifth of the limit. One that a person asks for (R26) goes
    further, and leaves a tenth. A reading that already runs or rests becomes one that a person asked for with "Read the
    history", and stays so until it ends or HERMES stops.
  - Both leave what a synchronisation of the product can ask of the trackers at the same address, when that is more, so
    that the next action of the person finds what it needs: one request for each open work item, whose links it reads,
    and one for ten work items, for the lists. A synchronisation that the whole limit cannot hold does not count: it is
    refused whatever a reading leaves.
  - A tracker that says nothing of its limit is read at the same pace until it refuses (R25).
- **R33.** When several trackers of the product have the same API address, HERMES reads their histories (R25) one after
  the other, and those at another address beside them: at one address, they share the limit of an account and what the
  tracker accepts at once. A tracker whose turn has not come is asked for nothing, and the page "Releases" says that
  it waits (R26). The turn passes on when a reading ends, stops or rests (R30, R32): one that rests keeps nobody
  waiting, and waits for its turn again once its rest is over.
- **R35.** When a reading of the history (R25) comes to a work item whose events no request has brought, it asks the
  tracker for those of the 50 work items that come next in its order, or of all that are left when they are fewer, with
  their older comments when the learning base reads them (`machine-learning.md` R39), in one call (`providers.md` R55). A
  work item that the answer does not give, and every work item of a tracker that gives none this way, is read alone, as
  R25 says: its refusal, its second try and the count of the refusals are those of R25. When that call fails for another
  reason than the limit of requests, the 50 are read alone, which says what is wrong. The events of a work item read
  this way go to the record of the base with the time at which they were asked (`machine-learning.md` R6).
- **R26.** When the page "Releases" is shown and the tracker has a history, the page says, under its figures, or
  under its title while it lists no release (`backlog.md` R15), where the reading of that history stands:
  - while it runs, "HERMES is reading the history of the tracker: N of M work items read, about <time> left. The figures
    use it once it is read to its end.", with the time that the work items left take at the pace of those just read,
    written as `dependencies.md` R43 says, and without it before a first one is read;
  - while it waits to go on (R30), "The history of the tracker was read for N of M work items: HERMES goes on by itself
    at <local time>.", and, for whoever may refresh, "What stopped it: <error>.";
  - while it leaves the last requests to the others (R32), "The history of the tracker was read for N of M work items:
    HERMES leaves the last requests that the tracker allows to your other tools, and goes on by itself at <local
    time>.";
  - while it waits for its turn (R33), "The history of the tracker waits for its turn: HERMES reads the trackers at one
    address one after the other.";
  - when it stopped with an earlier start of HERMES and nothing goes on by itself (R30, `refreshAfterHours` at 0), "The
    history of the tracker was read for N of M work items only: the figures do not use it yet. HERMES goes on after the
    next refresh.";
  - otherwise "The history of the tracker was never read: the days a work item entered its release and its state are
    those the refreshes saw, its creation at first sight.", or "History of the tracker read on <local time>.", or, from
    30 days after the reading, "History of the tracker read on <local time>, N days ago: read it again.".

  The home page and the card of the tracker on "Settings" (`settings.md` R19) say after its last refresh, and the page
  "Learning" for each tracker by its name, how far the first reading of the history is, until its end: "past read for N of its M work items, about
  <time> left", or "of its M open work items" for a tracker read page after page (R38). Nobody has to open "Releases", which a followed tracker
  does not have, to know why its figures still change.

  "Read the history" stands among the buttons of the page, after "Refresh" (`application-theme.md` R10). When
  `POST /refresh/history` is requested, for the right of the refresh, HERMES starts the reading of R25 for each tracker
  that has a history and whose project was refreshed (`product.md` R8): one that runs or that stopped goes on, without
  waiting for its time, and one that went to its end starts again and asks for every work item. The answer waits for the
  end for one second at most, then redirects (303) to `/milestones`. Once every reading has ended or stopped, the notice
  says "History read for N work items: N release entry days settled, N stays in a state found, N skipped.", with "no"
  for 0 and the singular for 1; "No work item is cached: refresh first."; or "The history could not be read: <error>.
  Nothing was changed.", then what to do about it (`providers.md` R46). While one still runs, waits for its turn (R33)
  or leaves the last requests to the others (R32), there is no notice, as the page says how far it is. A form sent from
  another site is refused (403, `work-queues.md` R34).

#### What another application kept

- **R27.** For the import of `cutover-import.md`, the store runs several writes as one, all kept or none when one
  fails; saves a description backup and keeps a release note draft with the times it is given; gives the cached
  work items named the entry days it is given; adds state durations to those recorded, each on the day it is
  given, those older than the 550 days of R20 left out; and records the snapshot of a release on a given day,
  which fails when the store has one for that release and day.

### Business rules and data

- **The file.** One SQLite file, whose path the application gives when it opens the store. The parent directory must
  exist: the store creates the file, the application its directory (R14).
- **Schema version.** An integer written in the file, from 1. Version 1 holds the description backups; version 2 adds
  the work-item and milestone cache; version 3 adds the other fields of a work item and of a milestone, and the time of
  the last refresh; version 4 adds the settings of a project; version 6 adds the release note drafts; version 7 adds the
  history of the synchronisations; version 8 adds the daily snapshots of the releases; version 9 adds whether a closed
  work item was not delivered; version 5 adds the entry days of a work item and the durations of the states left. What
  the later ones add is in § Data model and migrations. A file without a version (version 0) and without tables is a new
  file.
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
- **Work item.** As the core defines it (`providers.md` R1): number (from 1, unique in its project), title (any
  text, possibly empty), state (open or closed), web address, description, labels, milestone title and due date,
  assignees, author, creation, update and closing dates, due date, weight, comment count and the tracker's identifier
  of its project. Labels and assignees keep their order. Dates are the tracker's texts, kept as they come.
- **Milestone.** As the core defines it (`providers.md` R8): identifier on its tracker, title, open or closed, start
  date, due date, description and web address.
- **Counts of a refresh** (R16): the items read, of which open and closed, and the pruned ones (R10).
- **Cache key.** A project of the cache is a tracker and a project path, as for the backups.

### Errors and edge cases

- **A file that is not SQLite**, a directory that does not exist, a file that cannot be read or written: the opening
  fails with SQLite's error, and HERMES does not write to the file.
- **A file written by a newer HERMES**: R3; the user keeps it for the newer version, or goes back to the copy that the
  upgrade kept (R37).
- **A journal left beside the file that a copy replaces**: SQLite would play it into the copy. HERMES leaves none when it
  stops; after a stop that was not one, the user deletes it with the file, as the documentation says.
- **HERMES stops while it writes a copy** (R36): the file is as it was, and the part of a copy,
  `hermes-v<version>-<day>.db.partial`, is deleted at the next start.
- **An older copy cannot be deleted** (R37): it stays, and the store opens.
- **Two saves in the same millisecond**: kept in the order they were saved (R5).
- **A refresh that reads nothing**: the cache of the project becomes empty, and every item that was cached counts as
  pruned (R10); deciding that an empty answer is an error is the connector's.
- **A duplicate in a refresh's list**: the refresh fails and the previous cache stays (R11), since a tracker that
  lists an item twice may also have skipped one, which would then be pruned wrongly.
- **A failed backup**: R8; the write path catches the error.
- **HERMES stops while a refresh takes a whole reading** (R38): the reading is still there, and the next refresh takes it.
- **A project taken out of the profile during its first reading** (R38): what was read stays in the file, apart, as the cache of such a project does.

### Non-functional requirements

- **Privacy**: the file holds descriptions written by teams and their work items; it stays on the user's machine and
  HERMES never sends it anywhere. The directory that HERMES creates for it is the user's only (R14); a directory that
  already exists keeps its permissions.
- **No write to the tracker**: a refresh sends `GET` requests only (R16).
- **Compatibility**: a file is upgraded in place by every later HERMES (R2), and refused by every earlier one whose
  schema version is lower (R3), which opens the copy that the upgrade kept (R36, R37).
- **Cost of a copy** (R36): once for each upgrade, the size of the file on the disk, and the time to read it three times.
  A cache of 82 MB (20,000 work items) opens after 1.0 s in clear and 3.2 s encrypted, on the development machine on
  2026-12-29; one of three real projects weighs 1.3 MB.
- **A project of 50,000 requests** (R38), 2,500 of them open, beside a project of 800 work items, with a heap of 1 GB, what Java takes on a machine of 4 GB;
  measured on 2026-12-30 with a tracker of invented data on the same machine, which answers at once, where one request in 25 has the same title:
  - the first reading takes 12 to 23 s: 500 requests, one at a time, so 4 to 9 minutes on a tracker that answers in half a second to a second. A page asked
    meanwhile answers in 1.7 s at most;
  - `hermes.db` weighs 109 to 143 MB, twice the project, as its whole reading stood beside the cache, and `learning.db` 61 to 73 MB;
  - in the background, with learning on, the texts are compared and the learned figures are there 15 to 70 s after the first reading, the pages saying meanwhile that HERMES compares;
  - "Refresh" takes 5 to 11 s when nothing changed there, half of the texts naming other work items or not.

  The pages depend on the parts of the tracker (`product.md` R77), whose requests are on the lists or are only followed, one of them taken in "To do":

  | Page | Only followed | On the lists |
  | --- | --- | --- |
  | "/" | 30 ms, 0.2 s the first time after a refresh | 40 ms, 1.7 to 3.4 s the first time |
  | "To do", "Work items" | 60 to 180 ms; the bound is 1 s | 1.3 to 2.8 s |
  | "Releases", "Report", "Themes" | 25 to 180 ms | 0.6 to 3.7 s |
  | "Product" | 95 to 130 ms; the bound is 1 s | 1.3 to 1.6 s |
  | the closest work items of one | 0.5 to 0.6 s | 0.8 to 1.1 s |
  | the similar work of a work item, of a request or of a title, among 50,000 (`machine-learning.md` R30) | 0.1 to 0.35 s; the bound is 1 s | 60 to 220 ms; the bound is 1 s |
  | "Load", "Links", "What HERMES sees" | 10 to 80 ms | 10 to 70 ms |

  These times are those of the pages once HERMES has learned what it can. While it still learns, or beside other work of the machine, they were up to three
  times as long: 0.3 s for "Product", 0.5 s for "To do", 0.9 s for "Releases" and 1.3 s for the closest work items. In the minute after the text of a request changed, while all the texts are read
  again, the search answers in 0.5 s at most, from the texts of before.

- **The memory for the requests of a project** (R38), by the heap; what is held was measured after a collection, on 2026-12-30:

  | Heap | Only followed | On the lists |
  | --- | --- | --- |
  | 512 MB | 50,000, 209 MB held | 25,000, 226 MB held; with 50,000 the pages run out of memory |
  | 1 GB | 100,000, 360 MB held | 50,000, 403 MB held; 100,000 are read, then the pages run out of memory |
  | 2 GB | not measured | 100,000, 556 MB held when the search read 10,000 work items |

  The search of similar work holds 25,000 of them at 512 MB and 50,000 from 1 GB (`product.md` R77), and those of before beside them while a change is read. With 50,000 at 512 MB, pages failed.

  With 100,000 requests the first reading asks 1,000 times, so 9 to 18 minutes on such a tracker, the pages take no longer when they are only followed, and "Refresh" takes 15 to 28 s. The test of a tracker says what the
  memory of the computer holds (`settings.md` R20).

### Success criteria

- R1: a missing file and an empty file get the current version and the tables of the backups and of the cache; a
  reopened file keeps its data (`StorageTest.kt::createsTheSchemaInANewFile`).
- R2: a file at version 1 with backups opens at the current version with its backups and an empty cache
  (`StorageTest.kt::upgradesAVersionOneFileKeepingItsBackups`); a file at version 2 with a cached item and a cached
  milestone opens at the current version with them (`StorageTest.kt::upgradesAVersionTwoFileKeepingItsCache`); a file at
  version 5 with a cached item opens at the current version with it and without draft
  (`StorageTest.kt::upgradesAVersionFiveFileKeepingItsCache`); a file at
  version 4 with a cached item opens at the current version with it, without entry days and without durations
  (`StorageTest.kt::upgradesAVersionFourFileKeepingItsCache`);
  a file at version 10, one at version 11, one at version 12, one at version 13, one at version 14, one at version 15 and one at
  version 16, with rows in each of their tables, open at the current version with every row as it was
  (`StorageTest.kt::losesNothingWhenTheSubjectsCome`, `StorageTest.kt::losesNothingWhenTheReleasesCome`,
  `StorageTest.kt::losesNothingWhenTheAnswersCome`, `StorageTest.kt::losesNothingWhenThePeopleCome`,
  `StorageTest.kt::losesNothingWhenTheOutcomesCome`, `StorageTest.kt::losesNothingWhenWhatIsTakenComes`).
- R36: a file in clear and an encrypted one, each with rows in every table, give one copy that holds them and opens with
  the key of the file only, a second start, a new file and a current one none
  (`UpgradeCopiesTest.kt::keepsACopyBeforeAnUpgrade`); each version from the first gives its copy
  (`UpgradeCopiesTest.kt::keepsACopyOfEachVersion`); a file not closed properly, with a write-ahead log or a rollback
  journal beside it, gives its last rows (`UpgradeCopiesTest.kt::missesNoRowOfAFileNotClosed`); a folder that cannot be
  written and a damaged file leave the file byte for byte (`UpgradeCopiesTest.kt::leavesTheFileWhenNoCopyCanBeKept`); an
  upgrade that fails twice has one copy (`UpgradeCopiesTest.kt::makesNoSecondCopyOfTheSameFile`), and a file that holds
  something else a second one (`UpgradeCopiesTest.kt::keepsTheThreeNewestApartFromThoseOfTheBase`); the copy follows the
  encryption of the installation (criteria of `encryption.md` R7, R8 and R11).
- R37: a second copy of one day beside the first, the 3 newest kept, whatever the clock says, and the copies of the
  learning base left alone, as they leave these (`UpgradeCopiesTest.kt::keepsTheThreeNewestApartFromThoseOfTheBase`); the
  newest copy that this HERMES knows (`UpgradeCopiesTest.kt::findsTheCopyToGoBackTo`), named on the standard error
  (`StoreTest.kt::stopsWhenTheStoreDoesNotOpen`) and on the unlock page, then put back (criteria of `encryption.md` R10).
- R22: the entries of two runs stored and read newest first, limited, counted, kept apart by project; a file at
  version 6 with a setting opens at the current version with it and without entry (`StorageTest.kt::keepsTheHistory`).
- R23: the snapshot of a refresh by release, the items without release left out, a second refresh of the day that
  replaces it, the save of one item that records none, the next day, two projects kept apart; a file at version 7
  with a setting opens at the current version with it and without snapshot (`StorageTest.kt::keepsTheSnapshotOfEachDay`).
- R34: the links replaced whole, one hidden and one of an unknown state included, two projects kept apart, the address
  of a work item; a file at version 9 with a cached item opens at the current version with it and without link
  (`StorageTest.kt::keepsTheLinksOfAProject`); a reading refused, and one that asks for no link, keep the last ones
  (`ProductRefreshTest.kt::keepsTheLastLinks`).
- R24: the three days and the stays of an item, events out of order and in another case, what is left out, what
  the item does not hold, nothing conclusive, a state added twice, a stay of 0 day, no event
  (`EntryDaysTest.kt::readsTheHistoryOfAnItem`).
- R35: 50 asked ahead, one left out, a call that fails, the limit that stops and the reading that goes on
  (`StoreTest.kt::asksForFiftyWorkItemsAhead`); a rest that keeps what was brought
  (`HistoryReadingTest.kt::usesWhatItBroughtBeforeItRests`, which proves R32 too); the comments that come with the events, not asked again, by
  the test of `machine-learning.md` R39.
- R25: the days of the items named and the durations replaced, the bound of 550 days, the time of the reading and that
  of its data, another project untouched (`StorageTest.kt::replacesTheRecordedHistory`); an empty cache, a token
  refused, missing or that a request cannot carry, a web page and a redirection in place of the tracker, which writes
  nothing, the days settled and those that stay, the blocked day cleared, an item skipped, a second reading
  (`StoreTest.kt::readsTheHistoryOfTheTracker`); the stays of an item closed without being done, left out
  (`StoreTest.kt::leavesTheStaysOfWhatWasNotDelivered`); a reading that the tracker stops, then the one that goes on and
  leaves the store of one reading in one go, and one that follows (`StoreTest.kt::goesOnFromACutReading`); the order of
  the work items, one refused once then twice, one gone with the one read last, a tracker that is down, and what is kept
  after every 100 (`StoreTest.kt::tellsARefusedItemFromATrackerThatIsDown`); what changed while the reading went on
  (`HistoryReadingTest.kt::letsTheRefreshPass`); what the base cannot take yet, by the tests of R57 (`machine-learning.md`).
- R26: the three sentences of the line, the button, the notice of a reading, of a failure and of an empty cache, what to
  do about it, the error logged, the form of another site (`MilestonesPageTest.kt::readsTheHistoryOfTheTracker`); the
  sentence of a reading that an earlier start left (`MilestonesPageTest.kt::saysWhereTheReadingStopped`); how far a
  reading is, when it goes on, what stopped it, a shared view, and the button while it runs, while it waits and once it
  has ended (`HistoryReadingTest.kt::saysWhereItStands`); what the home page, "Settings" and "Learning" say of a first reading, and no more once it
  has ended (`HistoryReadingTest.kt::saysTheFirstReadingElsewhere`); at the very moment when it comes to rest
  (`HistoryReadingTest.kt::goesOnFromTheMomentItRests`); the sentence of one that leaves requests to the others, without
  a notice (`HistoryReadingTest.kt::goesFurtherWhenAsked`), and that of one that waits for its turn
  (`HistoryReadingTest.kt::takesTurnsAtAnAddress`); the right, by the test of `roles-permissions.md` that lists the
  right of every address.
- R31: a write beside a transaction that has read first, beside a refresh and beside a save, in clear and encrypted
  (`StorageTest.kt::letsTwoWritesMeet`).
- R27: a write that fails keeps nothing of the others; the times given, the entry days, the durations beside
  those recorded and within the days kept, the snapshot beside the one of the refresh
  (`StorageTest.kt::writesWhatAnotherApplicationKept`).
- R3: a file at the version after the current one is refused with the message, and its bytes are unchanged
  (`StorageTest.kt::refusesAFileOfANewerHermes`); a kind of insight that only a newer HERMES knows is left out, and its
  answer kept (`StorageTest.kt::readsNoInsightOfANewerKind`).
- R4: a SQLite file with another application's table is refused with the message, and its bytes are unchanged
  (`StorageTest.kt::refusesAnotherApplicationsDatabase`).
- R5: 25 saves of one item keep the 20 newest; an empty text and a text equal to the newest one are saved, in the
  order of saving when they share an instant; the time comes from the store's clock (`StorageTest.kt::keepsTheTwentyNewestBackupsOfAnItem`).
- R6: the same number in two projects, and the same project on two trackers, keep separate backups and separate
  counts of 20, and only the project that has backups says so (`StorageTest.kt::keepsBackupsApartByTrackerProjectAndItem`).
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
- R12: no time before a refresh, the store's clock after it, per project, and the old time kept when a refresh fails
  (`StorageTest.kt::recordsTheTimeOfARefresh`).
- R13: a work item and a milestone with every field set read back equal, labels and assignees in their order
  (`StorageTest.kt::keepsEveryFieldOfTheCache`); the rows of a version-2 file read with their other fields empty
  (`StorageTest.kt::upgradesAVersionTwoFileKeepingItsCache`).
- R14: the directory from `XDG_DATA_HOME` and from the home directory, created for the user only, the file created,
  an existing directory kept as it is (`StoreTest.kt::opensTheStoreInTheDataDirectory`); a directory that cannot be
  created and a file of a newer HERMES stop the start with the message and code 2, and `--version` opens nothing
  (`StoreTest.kt::stopsWhenTheStoreDoesNotOpen`).
- R15: the demo's cache holds the demo project before the first request, in a folder outside the data directory, gone
  after the stop (`StoreTest.kt::demoKeepsItsStoreInATemporaryFile`).
- R16: the cache replaced with the items and the milestones read, the four counts, no write attempted
  (`StoreTest.kt::refreshReplacesTheCacheByReadsOnly`); a read that fails raises and keeps the cache and its time
  (`StoreTest.kt::keepsTheCacheWhenARefreshFails`); the entry days of the profile's tracking at first sight and
  after a change, with the duration of the state left (`StoreTest.kt::refreshFollowsTheEntryDays`); a refresh that
  another one overtook (`StoreTest.kt::leavesWhatALaterRefreshKept`).
- R17: no text before, the text kept, replaced, apart by project and by tracker, and still there after a refresh
  and a reopening (`StorageTest.kt::keepsTheSettingsOfAProject`).
- R18: an item replaced with every field, another one added, the rest and the refresh time untouched
  (`StorageTest.kt::replacesOneCachedWorkItem`); an item saved while a refresh reads, with the same time of change, a
  later one in the list, and one saved before (`StorageTest.kt::keepsWhatWasSavedDuringARefresh`).
- R28: the key in the two forms of a profile, its default, and its refusals
  (`ProductProfileTest.kt::readsTheAgeOfARefresh`); a tracker never read, the hours, the earlier day, more than a day, 0,
  and each tracker by its own key (`AutoRefreshTest.kt::readsWhatIsDue`); a page that answers while the tracker does
  not, and a stop meanwhile, which keeps nothing (`AutoRefreshTest.kt::makesNoPageWait`); a shared view, somebody who is
  not signed in and a role that may not refresh (`AutoRefreshTest.kt::readsForWhoMayRefresh`); a refresh or a
  synchronisation that runs, and "Refresh" asked meanwhile (`AutoRefreshTest.kt::readsBesideNothing`); "Refresh" beside
  a reading of the history (`HistoryReadingTest.kt::letsTheRefreshPass`); the 15 minutes and the wait that the tracker
  asks for, which another token ends, nothing asked without any, and an error that is not a tracker's
  (`AutoRefreshTest.kt::leavesAFailedTrackerAlone`); the start,
  without a page asked, one without token, a demo, and the unlock of an encrypted installation
  (`AutoRefreshTest.kt::readsOnceThePagesOpen`).
- R30: the history behind the first refresh, each work item asked once, then on the 30th day what changed only
  (`HistoryReadingTest.kt::readsBehindTheRefresh`); a month away, with a history that a stop had cut, then with one read
  to its end: what the refresh brings (`HistoryReadingTest.kt::readsWhatAMonthAwayChanged`); the data of a reading, and
  one that does not say it (`StorageTest.kt::replacesTheRecordedHistory`); the key at 0
  (`HistoryReadingTest.kt::waitsForTheRefreshAskedFor`); the rests of a limit, of another failure and of a try that read
  nothing, without a page (`HistoryReadingTest.kt::goesOnByItself`); a stop of HERMES, and a machine that slept through
  a rest (`HistoryReadingTest.kt::goesOnAfterAStop`); the start, the unlock and a demo
  (`AutoRefreshTest.kt::readsOnceThePagesOpen`).
- R32: a reading of HERMES's own, which leaves a fifth of the limit, what a synchronisation can take at its address when
  that is more, and a fifth again when the limit cannot hold one, and which goes on without a page nor an error
  (`HistoryReadingTest.kt::leavesAFifthOfTheLimit`, `HistoryReadingTest.kt::usesWhatItBroughtBeforeItRests`); one that a person asked for while it ran, then while it rested:
  what it leaves, what the page says, no notice, and the next one, which is HERMES's own again
  (`HistoryReadingTest.kt::goesFurtherWhenAsked`); a tracker that says nothing of its limit, by the tests of R30.
- R33: two trackers at one address and one at another: their order, the sentence of the one that waits, the turn that
  passes on when a reading rests, and HERMES that stops while one is read and another one waits
  (`HistoryReadingTest.kt::takesTurnsAtAnAddress`).
- R29: the chip, the page "Work items" that fills, a reading that ends while this page is made, and the runs of the history
  (`AutoRefreshTest.kt::saysThatItReads`); no reload over the card of the tour
  (`AutoRefreshTest.kt::doesNotLoadAgainOverTheTour`); a failure said once, beside the notice of an action, to nobody else, not on a
  page that loads itself again, not once the tracker was read, and again after a success
  (`AutoRefreshTest.kt::saysAFailureOnce`).
- R38: a first reading beside the pages, what they say, and the refresh that takes it (`PagedReadingTest.kt::readsTheProjectBesideThePages`); one cut
  by a stop, while work items change, come and go (`PagedReadingTest.kt::goesOnWhereItStopped`); what a refresh asks for afterwards
  (`PagedReadingTest.kt::asksForWhatChanged`); a deleted work item (`PagedReadingTest.kt::findsWhatWasDeleted`); a busy tracker and one that fails
  (`PagedReadingTest.kt::waitsAsTheTrackerAsks`, `PagedReadingTest.kt::startsAgainAfterAFailure`); a tracker that HERMES does not read by itself
  (`PagedReadingTest.kt::startsWhenAsked`); the history (`PagedReadingTest.kt::readsThePastOfTheOpenOnes`) and what is learned without that of the closed ones
  (`PagedReadingTest.kt::learnsWhenItsWorkItemsAreClosed`); the pages kept apart
  with their links (`StorageTest.kt::keepsPagesBesideTheCache`), which a refresh replaces at both ends (`PagedReadingTest.kt::replacesTheRelations`); a page that waits for a long writing (`StorageTest.kt::waitsForALongWriting`); the work items read by their number, and the open ones alone
  (`StorageTest.kt::readsWorkItemsByTheirNumber`); the budget, measured on request (`FollowedBudgetTest.kt::holdsTensOfThousandsOfRequests`).
- R19: the bounds at first sight, and no day for what an item does not hold
  (`EntryDaysTest.kt::boundsTheEntryDaysAtFirstSight`); a day that stays, changes, is filled and goes, each of the
  three on its own (`EntryDaysTest.kt::followsTheEntryDays`); what the tracking of a profile reads, with the
  blocked label, a declared blocker, one of another project, a lifted request, and without dependencies
  (`EntryDaysTest.kt::readsWhatAnItemHolds`); the previous item and the day the store hands to the tracking at a
  refresh and at a save, and the item it keeps (`StorageTest.kt::keepsTheEntryDaysTheTrackingGives`);
  `StoreTest.kt::refreshFollowsTheEntryDays`; the day of the first refresh, which no later one changes, that of an older
  snapshot, and none (`StorageTest.kt::keepsTheDayOfTheFirstRefresh`).
- R20: the days in the state left, and the cases that give none (`EntryDaysTest.kt::measuresTheStateLeft`); the
  durations recorded per project, kept 550 days, deleted by the next recording
  (`StorageTest.kt::recordsTheDurationsOfTheStatesLeft`).
- R19, R20: the fixture `providers/transitionDates.json`, replayed (the replay of `conformance.md`).
- R21: two drafts of a project and one of another, their numbers, their order, a save and its time, a draft of
  another project or tracker not found, a deletion, and a number not given again
  (`StorageTest.kt::keepsReleaseNoteDrafts`); a file of the version before opens without draft
  (`StorageTest.kt::upgradesAVersionFiveFileKeepingItsCache`).

### Out of scope / deferred

- **The write paths that call the backup**: comparing the new text with the live one and skipping the backup when
  they are equal, and writing the description even when the backup fails (the caller's side of GRD-15), with the
  backup of a work item (GRD-07): `providers.md` R13, whose connector takes a function of the shape
  `suspend (itemId: String, previous: String) -> Unit` that the application adapts to R5; the re-read and backup of a
  request (GRD-14): `providers.md` R40, to which the application gives the same function (`sectionWrites` in `Main.kt`).
- **A page that shows or restores the backups**: none in the reference either; the backups are read with R7.
- **Running the refresh from a page**: the button, the notice with the counts and the notice of a failure (the
  rest of PRV-20's notices) are the "To do" page's (`work-queues.md` R25). The history entry of a refresh (PRV-20, PRV-10): `history.md` R3. The isolation
  of a failed refresh from the request sync of the same run, "Sync everything", which runs the refresh with the
  request sync and the dependency engine (PRV-07), is `dependencies.md` R30; its progress page (PRV-08) is
  `dependencies.md` R41 and R42.
- **The run durations** of the remaining-time countdown (PRV-09): a setting of the project (R17), which
  `dependencies.md` R43 writes and reads.
- **The page of the sync history** (PRV-28, PRV-29, PRV-30): `history.md`; its table is R22.
- **The upgrade of the reference's database in place** (PRV-31): the rewrite never opens the reference's database; its
  own files are upgraded by R2, and the reference's data is imported at cutover (Phase 6, #28).
- **The rest of the data directory**: the instance lock, the file of a failed start and the browser profile
  (DSK-09, DSK-11, DSK-14) are in `desktop.md`. The directory that each operating system expects for an installed
  application comes with the other systems (`build.md` § Out of scope): the directory of R14 is the same on every
  system.
- **Cleaning the cache of a project that is no longer configured**: its rows stay until a refresh of that project;
  nothing reads them.

## 2. Technical solution

### Design

- `LocalStore.kt`, package `com.skohscripts.hermes.storage`:
  - `LocalStore.open(file, clock)` (R1 to R4): opens the file with SQLDelight's JDBC SQLite driver, reads
    `PRAGMA user_version`, and in one transaction refuses a newer version (R3) or a version-0 file with tables (R4),
    else runs the missing migrations of the generated schema from that version and writes the new version (R1, R2).
    On any failure it closes the driver before raising. `clock` is a `java.time.Clock`, UTC by default. Between the
    reading of the version and the transaction, `UpgradeCopies.keep` keeps the copy of a file to upgrade (R36), and
    `UpgradeCopies.prune` deletes the older ones once the transaction is written (R37).
  - `copyBefore(file, key)` (R37): the newest copy whose version this HERMES knows, for a file that a newer one wrote;
    `openStore` prints it, and the door of an encrypted installation gives it to the unlock page.
  - `saveDescriptionBackup(tracker, project, item, previous)` (R5, R6, R8): in one transaction, inserts the backup
    and deletes the item's backups beyond the 20 newest (`BACKUPS_KEPT`).
  - `descriptionBackups(tracker, project, item)` (R7): the item's backups, newest first, as `DescriptionBackup(text,
    savedAt)`.
  - `replaceProjectCache(tracker, project, items, milestones)` (R9 to R12): in one transaction, reads the cached
    numbers, deletes the project's items and milestones, inserts the new lists, writes the store's clock as the time
    of the refresh, and returns the count of cached numbers absent from the new list.
  - `workItems(tracker, project)` and `milestones(tracker, project)` (R9, R13): the cache of a project, as the core's
    `WorkItem` and `Milestone`. Labels and assignees are each one column, a JSON array of texts.
  - `refreshedAt(tracker, project)` (R12): the time of the project's last refresh, or `null`.
  - `setting(tracker, project, key)`, `saveSetting(tracker, project, key, value)`, and `saveRead`, the same for what a
    refresh read beside the work items (R17).
  - `changes`, `seeInsights`, `insightAnswers`, `answerInsight` and `forgetAnswer`: how often the cached work items and
    their links have changed, the insights in force with the day each was first seen, and the last answer to each (`insights.md` R6, R11,
    R12); `outcomes`, `keepOutcome`, `saveOutcome` and `forgetOutcome`: what came of the answers (R13 there), which move
    `changes` by nothing.
  - `close()`: closes the driver. `StoreOpenException` carries the messages of R3 and R4; `NewerStoreException`,
    one of them, is what the learning base throws for a file of a newer HERMES (`machine-learning.md` R43).
- `UpgradeCopies.kt`, same package (R36, R37): `keep` reads the content of the file through a connection of its own, which
  has SQLite deal with a journal left there, writes the copy with `VACUUM INTO` under `<name>.partial`, encrypted as the
  file is, and compares both by a digest of the version, the tables, the columns and every row (`Rows.write`), after
  `PRAGMA quick_check`; the copy is put on the disk, then takes its name in one step, and only then the upgrade starts.
  `Encrypting` encrypts each copy with the key of the cache, in whose place it goes, and deletes the unfinished ones at
  each start.
- The SQL is in `storage/src/commonMain/sqldelight/com/skohscripts/hermes/storage/db/`: the migrations, one file for each
  version (§ Data model and migrations), and the queries, one file for each group of tables; SQLDelight generates the
  database class `HermesDatabase` and its queries into `storage/build/`, and derives the schema from the migrations.
- The functions are blocking (JDBC): a caller in a coroutine runs them on `Dispatchers.IO`. The application adapts
  `saveDescriptionBackup` to the connector's `suspend (itemId: String, previous: String) -> Unit`, with the tracker
  and project of that connector (`descriptionWrites` in `Main.kt`, `backlog.md` R14).
- `Store.kt`, package `com.skohscripts.hermes.app`:
  - `dataDirectory(env)` and `openStore(env, err, clock)` (R14), the clock being the machine's but for the import
    (`cutover-import.md`): the directory, created with `rwx------` where the default
    file system has the POSIX attribute view, then `LocalStore.open` on `hermes.db`; any failure is printed and gives
    `null`, on which `launch` exits with code 2.
  - the demo (R15): `openStores` in its temporary folder (`Demo.start` of `Demo.kt`), deleted by `Launch.Running.stop()` and, failing
    that, when the JVM exits.
  - `refreshCache(tracker, store, settings, track, record)` (R16): `workItems()`, then `milestones()` when the tracker
    has the milestones capability, then `replaceProjectCache` on `Dispatchers.IO` under `settings.apiUrl` and
    `settings.project`, then the hierarchy and the recent comments (`readHierarchy`) and `record?.refreshed` with both
    (`machine-learning.md` § The record of a refresh, as built); returns `RefreshCounts(items, open, closed, pruned)`.
    Each reading takes a rank from the store before it begins (`LocalStore.reading`), as each save of one item does, in
    one count kept in memory: `replaceProjectCache` compares them (R16, R18).
  - `launch` (`Main.kt`) opens the store after it has chosen the port, and `Launch.Running` holds it and closes it
    when it stops.
- `AutoRefresh.kt` (R28, R29), same package: `AutoRefresh.start` reads the trackers that are due with `refreshProduct`, in
  a scope of its own, once it holds the lock of the refresh route and that of the synchronisations, which it only tries.
  `autoRefresh` calls it when the pages open and at each `GET` that the gate of the roles let through, and closes it when
  the application stops, before the store. `Viewer.reading` carries its state to the header, and `Viewer.unread` what it
  could not read to `page` (`Theme.kt`), which every page of the navigation is made with.
- `PagedReading.kt` (R38), same package: `readWhole` reads the pages, `LocalStore.held` gives what a refresh starts from (a whole reading that is
  done, or the cache), `readChanges` makes a `ProjectRead` of it and of what changed, and `keepPlace` keeps where the next one begins. `AutoRefresh`
  runs the whole reading in a coroutine of its own scope, without its locks, then asks for a refresh until one has taken it. The pages of a whole
  reading are in the tables of the cache, under the name of the project followed by " (reading)", and its place is a setting of the
  project (R17): no table was added.
- `HistoryReading.kt` (R25, R26, R30, R32, R33), same package: for each tracker, one coroutine of a scope of its own
  runs `backfillHistory`, which tells how far it is before each work item. A try that stops leaves a `Standing`, which
  the page reads with `HistoryReading.of`, and starts the next one after its rest. `start` starts what is due:
  `autoRefresh` calls it beside `AutoRefresh.start` and once a refresh of HERMES has ended. `ask` is the button's.
  `read` gives the try that runs, or starts one, and `end` ends it: each holds its entry in `tries` meanwhile, so that
  whoever sees a reading end or come to rest may start the next one at once. A lock for each address gives the turns
  (R33): `read` takes it for one try, and gives it back before the rest. `DeliveryTracker.sparedUntil` says when only
  what R32 leaves is left; the reading of the learning base asks it too, for a fifth. `refreshRoute` closes the readings
  when the application stops, before the stores.
- The application image gains the JDK module `java.sql`, which the SQLite driver needs (`build.md` § Design).

### Data model and migrations

The schema is written once, in the numbered migrations: migration `N.sqm` takes a file from version N to N + 1, and a
new file runs them all from 0. SQLDelight derives the schema from them (`deriveSchemaFromMigrations`), so the current
version is the number of migration files.

| Version | Migration | Tables |
|---|---|---|
| 1 | `0.sqm` | `description_backup` (`id` integer key, autoincrement; `tracker`, `project`, `item`, `description` texts; `saved_at` milliseconds since 1970 UTC), indexed on `tracker`, `project`, `item` |
| 2 | `1.sqm` | `work_item` (`tracker`, `project`, `number`, `title`, `state` (`OPEN` or `CLOSED`), `web_url`; key `tracker`, `project`, `number`), `milestone` (`tracker`, `project`, `id`, `title`, `due_date` (ISO date or null); key `tracker`, `project`, `id`) |
| 3 | `2.sqm` | `work_item` gains `description` (default empty), `labels` and `assignees` (JSON arrays of texts, default `[]`), `milestone`, `milestone_due_date`, `author`, `created_at`, `updated_at`, `closed_at`, `due_date` (texts or null), `weight`, `project_id` (integers or null) and `comment_count` (default 0); `milestone` gains `open` (0 or 1, default 1), `start_date` (text or null), `description` and `web_url` (default empty); new table `cache_refresh` (`tracker`, `project`, `refreshed_at` milliseconds since 1970 UTC; key `tracker`, `project`) |
| 4 | `3.sqm` | `setting` (`tracker`, `project`, `key`, `value` texts; key `tracker`, `project`, `key`) |
| 5 | `4.sqm` | `work_item` gains `release_since`, `state_since`, `blocked_since` (ISO dates or null); `state_duration` (`tracker`, `project`, `state` texts; `days` integer; `recorded_on` ISO date) |
| 6 | `5.sqm` | `release_note` (`id` integer, the key, never given twice; `tracker`, `project` texts; `document`, the draft as JSON; `created_at`, `updated_at` in milliseconds) |
| 7 | `6.sqm` | `history_entry` (`id` integer, the key, in the order stored; `tracker`, `project` texts; `run`, `at`, ISO instants; `source`, `outcome`, `text` texts; `item`, `request` integers or null) |
| 8 | `7.sqm` | `release_snapshot` (`tracker`, `project`, `day`, `release` texts, the key; `open`, `closed` integers) |
| 9 | `8.sqm` | `work_item` gains `not_delivered` (0 or 1, default 0) |
| 10 | `9.sqm` | `item_link` (`tracker`, `project` texts, `number` integer, `kind` (`PARENT`, `BLOCKED_BY`, `BLOCKS` or `MENTION`) and `other`, a web address or empty, the key; `title` text; `state` (`OPEN` or `CLOSED`) or null) |
| 11 | `10.sqm` | `insight_seen` (`kind`, `subject`, `first_day` texts; key `kind`, `subject`): the insights in force (`insights.md` R6); `insight_answer` (`id` integer, the key, in the order given; `kind`, `subject`, `answer`, `day`, `reason` texts; `figure` integer; one row for a `kind` and a `subject`): the last answer to each (`insights.md` R11) |
| 12 | `11.sqm` | `product_subject_label` (`tracker`, `project`, `label` texts, the key; `subject` text): what a person said of a label, the name of the subject of the product that it is in, empty when it is not in the subject of its own name (`product.md` R27, R65) |
| 13 | `12.sqm` | the product releases (`product.md` R29, R68, R69): `product_release` (`id` integer, the key, in the order made; `name` text; `due_date` text or null; `aside` 0 or 1); `product_release_part` (`release` integer, `tracker`, `project` texts, `kind` (`MILESTONE` or `PARENT`), `number` integer, 0 for a milestone without identifier, `title` text; all of them the key); `product_release_day` (`release` integer, `day` text, the key; `open`, `closed` integers); `product_release_item` (`release`, `tracker`, `project`, `number`, the key; `first_day` text) |
| 14 | `13.sqm` | `proposal_answer` (`id` integer, the key, in the order given; `tracker`, `project` texts, `number` integer; `other_tracker`, `other_project` texts, `other_number` integer; `answer` (`SAME_WORK`, `MOVED`, `RELATED`, `BLOCKS` or `REFUSED`), `day` texts; one row for the two work items, in either order): what a person said of two work items, what the first is for the other (`product.md` R23) |
| 15 | `14.sqm` | `person_answer` (`id` integer, the key, in the order given; `tracker`, `username`, `other_tracker`, `other_username` texts; `same` 1 or 0; `day` text; one row for the two accounts, in either order): what the administrator said of two accounts, one person or two (`product.md` R74) |
| 16 | `15.sqm` | nothing: HERMES 1.4.0 writes in `insight_seen` and `insight_answer` a kind of insight that HERMES 1.3.0 fails on (§ Decisions and pitfalls) |
| 17 | `16.sqm` | `insight_outcome` (`id` integer, the key, in the order given and never given twice; `kind`, `subject` texts; `document`, the outcome as JSON): what an answer to an insight became, one row at most without an outcome for a `kind` and a `subject` (`insights.md` R13) |
| 18 | `17.sqm` | `taken_item` (`tracker`, `project` texts, `number` integer, the key; `name` text, the name of the tracker; `title`, `day` texts; `role` text or null): the work items that a person took in "To do" (`work-queues.md` R43); a refresh keeps them all |

The version is SQLite's `PRAGMA user_version`.

### Interfaces

| Function | Parameters | Result |
|---|---|---|
| `LocalStore.open` | `file: Path`, `clock: Clock = Clock.systemUTC()` | the open store; throws `StoreOpenException` (R3, R4), `NotUpgradedException`, one of them (R36), or SQLite's error |
| `LocalStore.copyBefore` | `file: Path`, `key`, none in clear | the copy to go back to, or `null` (R37) |
| `saveDescriptionBackup` | `tracker`, `project`, `item`, `previous`: texts; `savedAt: Instant`, now without it (R27) | nothing; throws on failure (R8) |
| `transaction` | `block: () -> T` | what `block` returns; every write of `block` is kept, or none when it throws (R27) |
| `setEntryDays` | `tracker`, `project`, `days: Map<Long, EntryDays>` | nothing (R25, R27) |
| `addStateDurations` | `tracker`, `project`, `stays: List<Stay>` | nothing; those left more than 550 days ago are left out (R25, R27) |
| `addSnapshot` | `tracker`, `project`, `day`, `release`, `open`, `closed` | nothing; throws when the release has a snapshot of that day (R27) |
| `descriptionBackups` | `tracker`, `project`, `item` | `List<DescriptionBackup>`, newest first |
| `hasDescriptionBackups` | `tracker`, `project` | whether the project has a backup |
| `reading` | none | the rank of a reading, a `Long` to take before the tracker is read (R16, R18) |
| `replaceProjectCache` | `tracker`, `project`, `items: List<WorkItem>`, `milestones: List<Milestone>`, `track: EntryTracking = NO_TRACKING`, `since: Long`, the rank of the reading, a new one without it | the pruned count, `null` when a reading that began later was kept already (R16); throws on failure (R11) |
| `saveWorkItem` | `tracker`, `project`, `item: WorkItem`, `track: EntryTracking = NO_TRACKING` | nothing; throws on failure (R18) |
| `stateDurations` | `tracker`, `project` | `List<StateDuration>`, oldest record first (R20) |
| `releaseSnapshots` | `tracker`, `project`, `release` | `List<BurnPoint>`, one for each day that has a snapshot, oldest first (R23) |
| `itemHistory` (core) | `now: Held`, `milestoneEvents`, `labelEvents`, `workflowStates`, `blockedLabel` | an `ItemHistory(release, state, blocked, stays)`, each `Stay(state, days, leftOn)` (R24) |
| `holding` (core) | `dependencies: DependencySettings?`, `workItemLink: Regex`, `requestLink: Regex`, `elsewhere: FarReader?` | what a work item holds, `(WorkItem) -> Held`, shared with `entryTracking` |
| `replaceHistory` | `tracker`, `project`, `days: Map<Long, EntryDays>`, `stays: List<Stay>?` | nothing; one transaction (R25); without `stays`, those recorded are left (R38) |
| `firstReadOn` | `tracker`, `project` | `LocalDate?`, the day of the first refresh, kept as the setting `firstReadOn` of the project, or that of its oldest snapshot when it is earlier (R19) |
| `historyReadAt` | `tracker`, `project` | `Instant?`, kept as the setting `historyReadAt` of the project (R25) |
| `historyDataAt` | `tracker`, `project` | `Instant?`, the time of the refresh whose data that reading looked at, kept as the setting `historyDataAt` of the project; `historyReadAt` when an earlier version made the reading, without keeping it (R30) |
| `backfillHistory` (application) | the `DeliveryTracker`, the store, the profile's `DeliveryTrackerSettings` and `DependencySettings?`, the link to a request (`dependencies.md` R45), the record of the learning base or `null`, and what hears how far it is, `(read, items)` | `BackfillCounts(items, releases, stays, skipped)`; throws the `TrackerException` that stopped it (R25) |
| `cutReading` (application) | the profile's `DeliveryTrackerSettings` | `CutReading(read, items)`, the work items read out of those cached; `null` after a reading that went to its end (R25) |
| `forgetHistory` (application) | the profile's `DeliveryTrackerSettings` | nothing; the next reading asks for every work item (R26) |
| `POST /refresh/history` | none | 303 to `/milestones` (R26) |
| `entryDays` (core) | `now: Held`, `previous: Held?`, `since: EntryDays`, `createdAt`, `updatedAt`, `today` | the `EntryDays(release, state, blocked)` and the `StateDuration(state, days)` of the state left, or `null` (R19, R20) |
| `entryTracking` (core) | `dependencies: DependencySettings?`, `workItemLink: Regex`, `requestLink: Regex`, the labels of what was not done, `elsewhere: FarReader?`, which reads the work items of other projects (`product.md` R18) | an `EntryTracking`: `(previous: WorkItem?, item: WorkItem, today: String) -> TrackedItem(item, left)` (R19) |
| `workItems`, `milestones` | `tracker`, `project` | the cached lists, sorted |
| `openWorkItems` | `tracker`, `project` | the open work items of the cache, sorted (R38) |
| `itemLinks` | `tracker`, `project` | `List<ItemLink>`, by number (R34) |
| `replaceItemLinks` | `tracker`, `project`, `links: List<ItemLink>` | nothing; one transaction (R34) |
| `saveItemLink` | `tracker`, `project`, `link: ItemLink` | nothing: added to those of the project, or in place of the same one (R34) |
| `workItemAddress` | `tracker`, `project` | the web address of a cached work item, or `null` (R34) |
| `savePage` | `tracker`, `project`, `items: List<WorkItem>`, `parents: Map<Long, Long>`, `links: List<ItemLink>` | nothing; one transaction, which adds them to those kept beside the cache, or replaces them there (R38) |
| `pagesRead`, `forgetPages` | `tracker`, `project` | what `savePage` kept, the work items, their parents and their links; nothing (R38) |
| `refreshedAt` | `tracker`, `project` | `Instant?` |
| `setting` | `tracker`, `project`, `key` | `String?` |
| `saveSetting` | `tracker`, `project`, `key`, `value` | nothing |
| `saveRead` | `tracker`, `project`, `key`, `value` | nothing; `changes` moves when the text is another one (R17) |
| `changes` | none | `Long`, one more once the work items of a project were replaced (R9), one was saved (R18), what was read beside them is another text (R17), their links were replaced (R34), what a person said of two work items changed (`product.md` R23), or a product release was saved (`product.md` R68) |
| `seeInsights` | `inForce: Set<Pair<InsightKind, String>>`, a kind and a subject, `today`, `unknown`: the kinds that are not known for now | the day each of them was first seen; those that are not in force any more are forgotten, but for the kinds `unknown` |
| `subjectLabels` | `tracker`, `project` | `Map<String, String>`: the subject that a person gave to a label, empty for none (`product.md` R65) |
| `saveSubjectLabels` | `tracker`, `project`, `said: Map<String, String?>`: the subject of each label, `null` to forget what was said of it | nothing; one transaction (`product.md` R65) |
| `productReleases` | none | `List<ProductRelease>`: those of every product and those set aside, in the order made (`product.md` R29) |
| `saveProductRelease` | `release: ProductRelease`, a new one when its `id` is 0 | its id; the name, the date, the parts and `aside` replaced, what was recorded of it kept; one transaction (`product.md` R68) |
| `proposalAnswers` | none | `List<AnsweredPair>`: what a person said of two work items, the last answer last (`product.md` R23) |
| `answerProposals` | `answers: List<AnsweredPair>` | each takes the place of what was said of the same two, in either order; one transaction; `changes` moves (`product.md` R23) |
| `forgetProposalAnswer` | `one`, `other: ItemAddress` | what was said of the two is forgotten, in either order; `changes` moves (`product.md` R70) |
| `personAnswers` | none | `List<AnsweredAccounts>`: what was said of two accounts, the last answer last (`product.md` R74) |
| `answerPerson` | `answer: AnsweredAccounts` | nothing; it takes the place of what was said of the same two, in either order; one transaction (`product.md` R74) |
| `forgetPerson` | `one`, `other: Account` | what was said of the two is forgotten, in either order (`product.md` R74) |
| `recordRelease` | `id`, `point: BurnPoint`, `items`: the numbers of its work items by tracker and project | nothing; the day replaces the one it had, and a work item keeps its first day; one transaction (`product.md` R69) |
| `releaseDays`, `releaseEntries` | `id`; `id`, `tracker`, `project` | `List<BurnPoint>`, oldest first; `Map<Long, LocalDate>`, the first day of each work item (`product.md` R69) |
| `insightAnswers`, `answerInsight`, `forgetAnswer` | none; an `Answered`; `kind`, `subject` | the answers in the order given; nothing |
| `outcomes`, `keepOutcome`, `saveOutcome`, `forgetOutcome` | none; an `InsightOutcome`; one of those given, read again; `kind`, `subject` | the outcomes in the order given, those that only a newer HERMES can read left out; nothing: `keepOutcome` takes the place of an open case with another answer whose change was not seen, and is dropped beside any other open one, `forgetOutcome` removes an open case whose change was not seen; one transaction (`insights.md` R13) |
| `refreshCache` (application) | the `DeliveryTracker`, the store, the profile's `DeliveryTrackerSettings`, its tracking, the record of the learning base or `null` | `RefreshCounts`; throws `TrackerException` when a read fails, or the store's error (R11) |

| Constant | Value |
|---|---|
| `LocalStore.BACKUPS_KEPT` | 20 |
| copies kept before an upgrade (`UpgradeCopies.KEPT`) | 3 |
| schema version | the last one of § Data model and migrations (`HermesDatabase.Schema.version`, generated) |
| data directory | `$XDG_DATA_HOME/hermes`, else `~/.local/share/hermes`; file `hermes.db` |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R4 | `LocalStore.kt` (`open`), `0.sqm`, `1.sqm`, `2.sqm`, `11.sqm`, `12.sqm`, `13.sqm`, `14.sqm`, `15.sqm`, `16.sqm`, `17.sqm` | `StorageTest.kt` |
| R36 | `UpgradeCopies.kt`, `LocalStore.kt` (`open`), `Encrypting.kt` | `UpgradeCopiesTest.kt` |
| R37 | `UpgradeCopies.kt` (`prune`), `LocalStore.kt` (`copyBefore`), `Store.kt` (`openStore`), `Lock.kt` (`lockPages`) | `UpgradeCopiesTest.kt`, `StoreTest.kt`, `LockTest.kt` |
| R5 to R8 | `LocalStore.kt`, `DescriptionBackup.sq` | `StorageTest.kt` |
| R9 to R13 | `LocalStore.kt`, `Cache.sq`, `2.sqm` | `StorageTest.kt` |
| R17 | `LocalStore.kt`, `Setting.sq`, `3.sqm` | `StorageTest.kt` |
| R18 | `LocalStore.kt` (`saveWorkItem`, `replaceProjectCache`), `Cache.sq` | `StorageTest.kt` |
| R28, R29 | `Profile.kt`, `Product.kt`, `AutoRefresh.kt`, `Main.kt`, `RefreshRoute.kt`, `RoleGate.kt`, `ToDoView.kt` (`pagesNav`), `Theme.kt` (`page`), `BacklogPage.kt`, `SyncPage.kt`, `FeaturesPage.kt` | `AutoRefreshTest.kt`, `ProductProfileTest.kt` |
| R19, R20 | `EntryDays.kt`, `LocalStore.kt`, `Cache.sq`, `4.sqm`, `Store.kt` | `EntryDaysTest.kt`, `StorageTest.kt`, `StoreTest.kt`, `ConformanceReplayTest.kt` |
| R21 | `LocalStore.kt`, `ReleaseNote.sq`, `5.sqm` | `StorageTest.kt` |
| R22 | `LocalStore.kt`, `History.sq`, `6.sqm` | `StorageTest.kt` |
| R23 | `LocalStore.kt`, `Snapshot.sq`, `7.sqm` | `StorageTest.kt` |
| R24 | `EntryDays.kt` | `EntryDaysTest.kt` |
| R25 | `Store.kt`, `LocalStore.kt`, `Cache.sq`, `EntryDays.kt` | `StoreTest.kt`, `StorageTest.kt`, `HistoryReadingTest.kt` |
| R26 | `RefreshRoute.kt`, `HistoryReading.kt`, `MilestonesPage.kt`, `RoleGate.kt` | `MilestonesPageTest.kt`, `HistoryReadingTest.kt`, `LaunchTest.kt` |
| R30 | `HistoryReading.kt`, `AutoRefresh.kt`, `Main.kt` | `HistoryReadingTest.kt`, `AutoRefreshTest.kt` |
| R32 | `HistoryReading.kt`, `RefreshRoute.kt` | `HistoryReadingTest.kt` |
| R33 | `HistoryReading.kt`, `RefreshRoute.kt` | `HistoryReadingTest.kt` |
| R38 | `PagedReading.kt`, `AutoRefresh.kt`, `Store.kt`, `ProductReader.kt`, `Record.kt` (`catchUp`), `LocalStore.kt`, `Link.sq`, `RoleGate.kt`, `ToDoView.kt` | `PagedReadingTest.kt`, `StorageTest.kt`, `FollowedBudgetTest.kt` |
| R35 | `Store.kt` | `StoreTest.kt`, `HistoryReadingTest.kt`, `CatchUpTest.kt` |
| R27, R31 | `LocalStore.kt` | `StorageTest.kt` |
| R34 | `LocalStore.kt`, `Link.sq`, `Cache.sq`, `9.sqm`, `Store.kt` | `StorageTest.kt`, `ProductRefreshTest.kt` |
| R14 to R16 | `Store.kt`, `Main.kt` | `StoreTest.kt` |

### Decisions and pitfalls

- **A whole reading stays apart until it is whole** (2026-12-30, #461, R38): a cache that fills page after page would make every count, forecast and
  proposal of the first hours wrong without a word. So the pages have the last whole data, or say how far the first reading is. It costs the size of
  the project once more in the file, which SQLite then uses again. No migration: the tables of the cache hold work items of any project.
- **A refresh still keeps the whole list** (2026-12-30, #461, R38; opens again "The refresh reads the whole project", below, for the trackers that give pages): only what is
  asked of the tracker is bounded. The entry days, the record and the pruning have one path, whatever the tracker. Replacing 50,000 rows takes 2 s in the background.
- **What a deletion costs is bounded by days** (2026-12-30, #461, R38): a whole reading at each difference would ask 500 requests for one deleted issue. Until then the
  deleted work item is in the lists, for 7 days at most.
- **The past of the closed work items is not read** (2026-12-30, #461, R38): 48,000 requests would take a day, and be asked of another team's server. What needs it is said.
- **What a refresh reads beside the work items is a change too** (2026-12-30, #256, R17): the hierarchy and the moves
  are kept after the work items, as settings, which nothing counted. A refresh that reads the links replaces them last,
  which counts. One that does not, after a write or for a tracker without the part `links`, could leave the insights on the
  hierarchy of before until the replay that ends it, and "None now." said of a product release that was not counted
  whole. Counting every setting was set aside: a run, a share or a page of the history would have the insights computed
  again for nothing.
- **HERMES copies the file before it changes its format** (2026-12-29, #258, R36). The documentation asked the user to
  copy the folder first; whoever forgot had no way back, as an older HERMES refuses the upgraded file. Set aside: a copy of
  the bytes, which misses what a journal holds; the compressed copy of the learning base, which only a restore opens,
  while this one is put back by its name; and an upgrade without a copy when the disk is full, which would be the one
  time the copy is missed.
- **3 copies** (2026-12-29, #258, R37): the one that goes back from the version just installed, and two more, as a fault
  may be seen after the next upgrade, and whoever goes back and upgrades again makes another one. Each is as large as the
  cache. No key of the profile: nobody asked for one, and an upgrade that changes the format is rare.
- **A copy replaces none** (2026-12-29, #258, R36): somebody who starts again with an empty file on the day of an upgrade
  would otherwise replace the only copy of their data by a copy of nothing.
- **A value that the version before cannot read is a new version of the file** (2026-12-30, #256, R3). HERMES 1.4.0 changed no
  table of `hermes.db`, so no copy was kept, and HERMES 1.3.0 opened the file again: its page "What HERMES sees" then
  failed on the first row of the kind K4. Version 16 changes no table either; it makes HERMES 1.3.0 refuse the file, and
  keeps the copy that it opens. From 1.4.0 on, HERMES leaves out a kind that it does not know, so that a new kind of
  insight alone asks for no new version. Version 17 adds a table that HERMES 1.4.0 does not have: it refuses the file, and
  the copy of version 16 is its way back. An outcome that a newer HERMES wrote with a word that this one does not know is
  read by no page, and its row stays.
- **`learning.db` has its copy too** (2026-12-30, #220, `machine-learning.md` R41). On 2026-12-29 it had none: its upgrade
  goes through the same function as the snapshots, the restores and the copies being encrypted, and a base that does not
  open is set aside as damaged, which a full disk must not cause. Its copy of the day was held to be enough. But the
  history it holds cannot be read again, and the format changes with version 4: the opening of the installation alone now
  asks for the copy, and a base that cannot be copied is left as it is, never set aside.
- **A link is kept as its tracker writes it** (2026-12-27, #257, R34): the web address, not the tracker and the number it
  leads to. Which tracker of the product an address names depends on the profile, which changes without a refresh: a
  tracker added to the product turns a link outside it into one inside. The pages resolve the address each time.
- **HERMES reads by itself** (the owner's request of 2026-12-27 to spare every manual action, #356, R28): a new user met
  empty pages until they found "Refresh", and whoever forgot it steered on the data of the day before. A reading writes
  nothing in the tracker, so the dry run is not concerned. Rejected: a clock that reads while nobody opens a page, which
  would ask a tracker for what nobody looks at; and a start that waits for the reading.
- **The first page of a day, not only 24 hours** (2026-12-27, #356, R28): with the hours alone, a start at 8:30 after a
  refresh at 9:00 the day before would show that day's data, and a refresh at 17:00 would put the next one off to 17:00.
  Above 24, the hours alone count: the profile then asks for less than one reading a day.
- **15 minutes after a failure** (2026-12-27, #356, R28): without a pause, each page would ask a tracker that is out of
  reach. It is short enough for a network that comes back, a private network opened after HERMES for example, to need
  nobody, and the same failure is said once, so that the tries that follow disturb nobody either.
- **Another token ends the pause** (2026-12-27, #348, R28): whoever has just corrected a token that was refused would
  otherwise wait 15 minutes for the first reading, or have to find "Refresh".
- **What a page saves during a refresh wins** (2026-12-27, #356, R16, R18): a refresh that nobody asked for reads while
  people work, and would put back the older state of what they had just changed until the next day. Set aside: making the
  write wait for the end of the reading; and comparing the time of change of every item, saved meanwhile or not: a
  tracker restored from a backup would then never replace what the cache holds. The time of change alone does not
  decide between two equal ones: what was saved during the reading wins. The order is a count and not the clock, which
  gives two events the same millisecond and may be put back.
- **A failure that nobody asked for is not the notice of an action** (2026-12-27, #356, R29): there is one notice for the
  whole application, which the next page of anybody takes, that of a share link included, and the sentence may hold the
  address of the tracker. In one notice with what an action did, it would also turn a success into a failure.
- **"Refresh" takes what HERMES is reading** (2026-12-27, #356, R28): somebody who presses it at the first start would
  otherwise wait for two readings in a row, and spend the requests twice.
- **`profiles/example.json` does not name the key** (2026-12-27, #356, R28): WALL-E reads the same profile in the CI of
  the project, and one older than the key refuses it. Whoever starts from the example needs nothing there, as the
  default is what most teams want.
- **The tracking is a function the store is handed** (2026-12-19, #133): what a release, a state and a blocked
  item are comes from the profile, which the store does not know. The application hands `entryTracking` of the
  profile to each refresh and each save; the store reads the previous item and calls it in the transaction that
  replaces the row, so a day never rests on a cache that moved meanwhile. Without it, `NO_TRACKING` keeps the days
  an item carries, which is what the storage tests and a caller without profile need.
- **The entry days are fields of the work item** (2026-12-19, #133): `releaseSince`, `stateSince` and
  `blockedSince` are the only fields of `WorkItem` that no tracker gives. They travel with it so that every reader
  of the cache has them without a second query; a connector leaves them empty.
- **A lifted request blocks nothing** (2026-12-19, #133): without a blocked label, the reference counts every
  request of the blocked-by section; here a lifted one is left out, as in the plan (`work-queues.md` R20), so that
  an item whose only blocker is lifted has no blocked day.
- **The day is the machine's** (2026-12-19, #133): the store's clock read in the zone of the machine, the day its
  user sees on the pages, not the UTC day of the refresh time of R12.
- **The durations were recorded before they were read** (2026-12-19, #133), so that the history existed when its
  reader came: the costs of the workflow states (`forecast.md` R29, 2026-12-20, #127).
- **What the tracker refuses is weighed with the work item read last** (2026-12-20, #127; reopened on 2026-12-27, #238,
  R25, as nobody watches the reading any more). Nothing is written before everything is read: the reference deleted the
  durations of the project first, and a network cut left none. The first rule stopped at a list of errors of the project
  and skipped the work item at any other: an outage that answers HTTP 500 skipped every work item left, and one work
  item whose access is denied stopped every reading. HERMES now asks again for the events of the work item read last:
  when the tracker gives them, it is the work item that it refuses; when it does not, it is the tracker that is down.
  The work item read last may itself be gone, deleted or moved with the one refused: the two read before then tell, as
  the reading would otherwise stop at the same place every 15 minutes until a refresh. Set aside: a longer list, which
  the next tracker would make wrong; a count of refusals in a row, which skips work items before it stops; one work
  item read before in place of three, which a move of a few work items defeats.
- **A work item refused once is asked for again** (2026-12-27, #238, R25): one answer HTTP 502 in passing left it
  without its days and its durations until the reading of 30 days later, and a reading that nobody asked for says no
  count of what it skipped. It comes back after the others, which leaves the tracker the time to recover, for one
  request more. A work item that the tracker no longer has is not asked for again. Set aside: asking again at once.
- **The limit of the tracker cuts a reading; it neither fails it nor skips a work item** (2026-12-27, #342, R25).
  Counted as skipped, the work items left lost their days and their durations without a word: on an invented project of
  10 work items whose tracker refuses after 3, 3 durations of 10 were kept. What was read waits outside the figures,
  because a stored duration does not name its work item: one part of a reading could only replace the durations of all
  the parts. The time of change alone does not tell whether kept events still stand: the title of a milestone or of a
  label belongs to the project, and its work items keep their time when it is renamed. Set aside: one setting for the
  events and for what the page says, which each display of the page would decode whole. The events stay once a reading
  has ended (reopened on 2026-12-27, #238): the one of 30 days later asks for what changed only. An event takes some 90
  characters.
- **One minute when the tracker names no wait** (2026-12-27, #342, R25), so that the page always says a time: it is what
  GitHub asks for in that case, and GitLab documents a wait on the refusals of its user and IP limits. A try that read
  nothing rests 15 minutes (#238, R30): a limit that comes back at once would otherwise be asked every minute.
- **A transaction writes before it reads** (2026-12-27, #238, R31). SQLite makes a first write wait for the end of
  another, but refuses at once, whatever that patience, a transaction that writes after it has read when another write
  came in between. A refresh and a save read the cache first: beside another write, they failed with "database is
  locked", seen in a test. A statement that deletes no row now comes first. Set aside: a lock in the application, which
  each new writer would have to know.
- **A stay is recorded on the day it was left** (2026-12-20, #127), not on the day of the reading as in the
  reference, so that the 550 days of R20 mean the same for a duration the refreshes recorded and for one the
  history gave, and a second reading gives the same store.
- **HERMES reads the history by itself, and the button stays** (2026-12-20, #127; reopened on 2026-12-27, #238, R26,
  R30, for the owner's request of that day to spare every manual action). The first version was a button of the page
  "Releases", which did not answer before the end: a new user had figures dated from the first refresh until they
  found it. The page stays the place that says how far the reading is, as the figures it corrects are there. The reading
  costs two requests a work item, and a third for the older comments when the learning base keeps them
  (`machine-learning.md` R39): at 7,200 requests an hour, the limit of a GitLab that keeps its default, some 2,400 work
  items an hour, of which R32 leaves a fifth to the rest. Set aside: filling the entry days from the first reading of
  the learning base, which reads 500 work items a refresh and does not exist without a record; a ceiling of requests an
  hour chosen by HERMES, which would slow down every tracker for the sake of some, where R32 takes the one that the
  tracker gives; a page that loads itself again, which would lose what is typed in its forms.
- **A reading of the history is dated by its data** (2026-12-27, #238, R25, R30), beside its own time, which the page
  shows. After more than 30 days without HERMES, its first page started the refresh and the reading of the history
  together. The reading looked at a cache as old as the last visit, found nothing new to ask for and was noted as read
  to its end that day: what had changed meanwhile kept the day of the refresh for 30 more days. So did the rest of a
  reading that a stop had cut near its end. The 30 days now run from the data that was read to the data there is,
  whichever ends first. A test that failed now and then showed it: its refresh is about as quick as the look at the
  cache, where that of a real tracker never is. The days are counted as the page counts them (R26), which would
  otherwise ask a person to read again what HERMES reads by itself the next day. Set aside: a reading that waits for the
  refresh to end, as one that was cut goes on meanwhile, and a refresh that fails would hold it.
- **A reading leaves requests to the others, by what the tracker says of its limit** (2026-12-27, #238, R32). GitHub
  counts 5,000 an hour for a person, whatever the tool: `gh`, an editor, HERMES. At three for a work item, a first
  reading of 1,700 work items took them all, and any other command of the person failed until the hour ended, "Refresh"
  included. A fifth is 1,000 of them, for one hour more on such a project. The share is no setting: it follows the limit
  that each tracker gives, and nobody asked for another one.
  - *What a synchronisation can ask for* was counted in the code: seven requests for 100 work items, two refreshes of
    three lists and the list of the plan, then the links of each open work item. Set aside: a fifth at most. On GitHub,
    1,500 open work items out of 3,000 take some 1,700 requests, which the limit holds and which a reading would then
    have made fail. The reading is the slower for it: where a synchronisation takes 4,000 of the 5,000, it reads some
    330 work items an hour. The writes of a synchronisation have their own limit on GitHub; on GitLab they count in the
    same one, where the share leaves room for them, and, once a synchronisation takes more than the share, for three for
    100 work items. The reading of the learning base stops at a fifth, whatever a synchronisation takes
    (`machine-learning.md` R57).
  - *Known bounds*: the share is looked at before each work item, so a reading may take three requests of it, and some
    more on GitHub, which counts in several places: in the measure below, 34 answers of 157, the four of the refresh
    included, gave the count of another one, 4,962 left where the others said 4,748, five in a row at most. The next one
    of the others stops the reading; "about <time> left" does not count a rest to come; a limit counted by the minute,
    which GitLab.com has, makes the reading rest until the end of each minute. The refresh that HERMES makes by itself
    (R28) is not held back: four requests for 100 work items.
  - *Set aside*: a pace that spreads the requests over the hour, which would make a reading last as long when nobody
    else uses the tracker; a reading that a person asked for without any reserve, whose synchronisation would then fail.
- **One work item at a time** (2026-12-27, #238, R25; first computed, then measured the same day). Read from GitHub, a
  public repository of 51 work items, whose comments the learning base keeps, took 153 requests, three for a work item
  and each one point of the limit:

  | | One at a time | Four at once |
  |---|---|---|
  | The reading | 70 s | 18 s |
  | The time that GitHub takes to answer, in one minute | 58 s | 227 s |
  | The four fifths of the 5,000 of an hour (R32), at this pace | 1,333 work items, after 31 min | 1,333 work items, after 8 min |

  GitHub gives the queries of a person 60 s of its processors in each minute, which it says to estimate by the time of
  its answers, and asks to "make requests serially instead of concurrently": four at once take nearly four times that,
  for the same work items in an hour. It refused none of the 153 all the same: the reason is what it writes, not what it
  did in these 18 s. What four at once would spare is three minutes on a project of 189 work items, that nobody waits
  for. Each request went through a `gh` started for it, some 50 ms: the times are upper bounds. GitLab was not measured:
  at its default limit of 7,200 an hour, four fifths of it are 1,920 work items.

  What would change the pace on GitHub is not requests side by side, but one query for several work items: the events
  and the comments of 50 of them came in one, for one point and in 1.7 s, where they take 150 today. To reopen with it.
- **Trackers at one address take turns** (2026-12-27, #238, R33), where `product.md` R8 read them all side by side. What
  holds above for two work items holds for two trackers: one reading takes 58 of the 60 s that GitHub gives in a minute,
  two would take twice that, for the same work items in the hour. Two projects now take the time of both, which nobody
  waits for. The address alone decides: HERMES cannot tell whose account a token belongs to, so two accounts at one
  address take turns too, which costs time only. *Known bounds*: the reading of the learning base after a refresh
  (`machine-learning.md` R57), 500 work items at most, may still run beside; and when HERMES stops, a reading asked for
  again whose turn has not come is not kept, as nothing was read of it.
- **What a reading says and whether it runs change together** (2026-12-27, #238, R26, R30). The page said that a reading
  rested some microseconds before its try was over: "Read the history" pressed in between joined that try, and nothing
  went on; of 1,311 presses sent at that moment, 396 were lost. The other way round, a visit that had found a reading
  due could start it again after it had run and come to rest. *Known bound*: a person who asks while a reading that
  leaves requests to the others (R32) writes down what it read still joins it; the page says that it rests, and asking
  again makes it go on.
- **A reading of the history holds no lock** (2026-12-27, #238, R28, R30): it may last hours (on GitLab, which reads one work item at a time), and "Refresh" would wait
  for it; the turns of R33 are between readings only. It looks at the cache again before it writes, and reads what
  changed meanwhile; two writes that meet wait for each other (R31).
- **A snapshot is one row per release and day, with two counts** (2026-12-20, #127). The reference keeps one row a
  day with the counts of the whole project, and for each release its counts and its due date; nothing reads the
  project counts or the due date, so they are not kept. Nothing is deleted: a row a day for each release is small,
  and the burn-up of a release that ended is still read.
- **The snapshot is the day's of the store's clock** (2026-12-20, #127), as the entry days: a page that is given
  another day, in a test, sees a snapshot of the machine's day.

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
  `Milestone` instead (question 2 of the owner's answers, below), in the slice that first refreshes the cache: done
  on 2026-12-19 (#83), with version 3 of the schema.
- **Blocking functions** (2026-12-18): JDBC is blocking, and the module is on the JVM only. The caller chooses its
  dispatcher. Rejected: SQLDelight's asynchronous generation, which only the browser driver needs.
- **The cache keeps every field, one column each** (2026-12-19, #83). The cache holds the core's `WorkItem` and
  `Milestone` whole, so a page never has to ask which fields were kept; the columns are added to the tables of
  version 2, so a file of that version keeps its rows (R2). Labels and assignees are JSON arrays in one column each:
  they are always read with their item, never searched. Rejected: one JSON column for the whole item, which the
  transition tracking could not update field by field (§ Out of scope); tables of labels and assignees, which nothing
  queries.
- **The application opens the store now, not with the desktop slice** (2026-12-19, #83). This spec first left the
  place of the file and its opening to the "Desktop packaging" slice; the "To do" page, which comes long before it,
  reads the cache and keeps its settings in the store. The smallest part moves up: one directory, the same on every
  system, by the rule the profile path already follows (`skeleton.md` R10). The reference keeps its own database
  under another name, so the two never open the same file.
- **The demo keeps nothing** (2026-12-19, #83): its store is a temporary file, so trying HERMES leaves the user's
  data directory untouched, and the demo project never mixes with a real one. Since 2026-12-31 (#490), it holds a learning
  base too, and starts with what HERMES would remember of former days (`demo.md` R8, R9), in the same folder.
- **The refresh reads the whole project** (2026-12-19, #83), open and closed items, as the reference does: the
  forecasts need the closed ones. Rejected for now: reading only what changed since the last refresh, which needs the
  update of rows that the transition tracking brings. Since 2026-12-30 a tracker that gives pages is read so (R38).
- **The SQL files are in `commonMain`** (2026-12-18), SQLDelight's default folder, though the module has only the JVM
  target; the Kotlin code is in `jvmMain`.

- **The owner's answers to the questions of this slice** (owner, 2026-12-18: every recommendation taken). The
  questions were recorded while writing the slice, each keeping the smallest option until answered:
  1. *The licence of SQLite*: the SQLite JDBC driver (Apache-2.0) bundles the SQLite library, which is in the public
     domain, a case the licence list of `build.md` did not name. Answer: the public domain joins that list, with SQLite
     as its case (`build.md` § Business rules, "Licences"); it puts no condition on distribution.
  2. *The milestone type*: `CachedMilestone` belonged to the store while the core had no milestone; the connector slice
     has since added the core's `Milestone`. Answer: the store takes the core's `Milestone` in place of its own.
     Applied on 2026-12-19 (#83), with the migration that makes the cache keep every field of both types: switching
     before it would have read back an open state that the cache never stored.
  3. *The tracker part of the key is the API address as written* (§ Business rules, "Item key"): two spellings of one
     address split the backups and the cache. Answer: keep it; the profile schema normalises the address (no trailing
     `/`) when it is loaded, in the settings slice.

### Open questions

None.
