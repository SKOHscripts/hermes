# Dry run

_Role: the dry-run mode of the application, which holds back every write to the delivery tracker, whatever its
connector, and shows what it would have been, and the confirmation of a large synchronisation. Files covered:
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/DryRun.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/UnknownWords.kt` (the words that the project does not know),
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/HeldTracker.kt`. Tests: `DryRunTest.kt`, `SyncPageTest.kt`,
`ProductPagesTest.kt`, `PlanningTrackerTest.kt`, `LinkSyncTest.kt`, `DependencyRunTest.kt`, `TrackerContractTest.kt`,
`ImportCommandTest.kt`._

Status: specified, approved by the owner and implemented on 2026-12-22; acceptance step A1 is the owner's. The
state of the header as a chip (R5 as rewritten) implemented on 2026-12-25 (#245). The words of the example (a part of
R4) and the labels that the project does not have (a part of R8) implemented on 2026-12-27 (#345). The dry run of the requests (a part of
R2, R4 and R7) implemented on 2026-12-30 (#461). Tickets: #201, #245, #345, #461.

## 1. Business need

### Problem and goal

A tracker notifies people of every change. A wrong button, or a profile whose words differ from those of the project,
can rewrite hundreds of work items and notify a whole team for a mistake. HERMES can preview "Synchronise everything",
but the button that writes stands next to the preview, the two other synchronisations have no preview, and the edits
are sent at once.

The need is sharpest at the cutover (#28): both versions run side by side for a while and only one of them writes. The
new HERMES must then be used in full, synchronisations included, with the certainty that nothing leaves it.

The goal is a mode where HERMES works as usual but writes nothing to the tracker: it says what it would have written.
The owner turns it off on purpose, once the lists are right. From then on, a synchronisation that plans many writes
still asks first.

### Users and roles

- **The owner**, who runs the application and turns the mode on and off.
- **Whoever has the right to manage the project** (`project.manage`, `roles-permissions.md` R10) may turn it on and off
  too; the application is open to all on its own machine until it has an administrator.
- **Everybody who uses this HERMES** is under the mode while it is on, whatever their role.
- **The team**, whom the tracker notifies: it sees nothing of a dry run.

### Requirements

#### The mode

- **R1.** While the mode is on, HERMES sends no write to a tracker, whatever the connector, the page, the form, the
  role and the token. A lock stands in front of the connector, the same one for every connector that HERMES has or
  will have: it refuses each write before the connector does anything, with "the dry run is on: nothing is written to
  the trackers", and it asks for the state of the mode at each write. What HERMES reads, and what it keeps on
  its own machine, is not held back: the refresh, the links and their ratings, the drafts of release notes, the
  settings and the roles work as usual.
- **R2.** The mode is kept for each project, across restarts. It is on until somebody turns it off, for a project that
  HERMES opens for the first time as after the update from a version without the mode, and `hermes import --write`
  (`cutover-import.md` R3) turns it on again. A kept value that is neither "on" nor "off" counts as on. The demo, whose
  trackers are synthetic, starts with the mode off.
  - The **request tracker** has a mode of its own, whether HERMES reads it whole or not (`product.md` R77): it holds back all that is written there,
    the steering sections (`links.md` R28) and the links that a person confirms. It is on when that tracker is new to HERMES, and on again once HERMES,
    which wrote nothing there, writes to it: when its access becomes `write`, or when the profile gets the steering section. An import turns it on
    with that of the project.
  - A request tracker that a former version wrote to, under the dry run of the page "Links", takes the mode that this one has, once: a team that
    synchronises its sections goes on without a change. HERMES knows it by the copies of the descriptions that it kept (`storage.md` R5).
- **R3.** When HERMES is started with `--dry-run`, the mode is on until it stops, and the choice kept by R2 is neither
  used nor changed. The option goes with `--profile`, `--port`, `--network`, `--no-window` and `--demo`. When the mode is
  on at a start, HERMES prints, after the line that gives its address, "Dry run: nothing is written to the tracker.",
  or the names of the trackers that the mode holds in a product of several (`product.md` R4). A tracker without a name is called there "work items" or
  "requests", when the mode holds one of the two only.
  When a HERMES already runs on the data folder, the option changes nothing to it, and the message of `desktop.md` R3
  goes on with "Its dry run is unchanged: --dry-run is ignored."
- **R4.** The page "Synchronise" says the state of the mode in a card, "Dry run" with a chip beside it, and changes
  it, unless HERMES only reads the tracker, for which the mode changes nothing (`product.md` R7):
  - on: the amber chip "on", "The dry run is on: HERMES reads everything, and lists what it would write instead of
    writing it.", then, in the secondary colour, "Once it is off, the synchronisations and the edits are written to
    <project> on <host>, and the tracker notifies the people concerned." and the button "Turn the dry run off"; the
    link "Preview the synchronisation" is not shown, as the button of the page does the same;
  - off: the plain chip "off", "The dry run is off: HERMES writes to the tracker." and the button "Turn the dry run
    on";
  - on by R3: the amber chip "on", "HERMES was started with --dry-run: the dry run stays on until HERMES is
    started without it.", and no button.

  In the three states, when a synchronisation would write words of the example to a tracker (`skeleton.md` R25), the
  card goes on with "The profile still holds words of the example, which a synchronisation writes to the tracker:" and
  one line for each of their keys, with its words; the key leads to its field on the page "Settings", for who may change
  it there. These words are the labels that the dependency run sets; those that the sync of the links sets, once the
  address of the request tracker is no longer that of the example; and, from then on, the names of the stakeholders,
  when the profile writes the steering block (`links.md` R22). The card of the requests names the stakeholders alone, when the profile writes the
  section (`links.md` R28). A tracker that HERMES only reads gets none of them. While the mode is on, "Turn the dry run off"
  then asks to tick the box "Write these words to the tracker"; without it, the mode stays on, and the notice, that of a
  failure, says "Tick the box to turn the dry run off: the profile still holds words of the example.". In a product of
  several trackers, the card of each names the words that its tracker would get, those of the links on the card of the
  tracker that the page "Links" covers (`product.md` R49); the one card of R3 names them all.

  The buttons send `POST /sync/dry-run`, which comes back to the page (303) with "The dry run is now on." or "The dry
  run is now off." as notice. Under R3 it changes nothing and gives the sentence above. A state that is neither "on"
  nor "off" gets 400, and a form sent from another origin 403. In a product of several trackers, each has its card and
  its address (`product.md` R4, R7).

  The **requests** have their card after the others while HERMES writes to them (R2), "Dry run · <name>", or "Dry run · requests" for a request tracker
  without a name, and its hint is "Once it is off, what HERMES writes on the requests goes to <host>, and the tracker notifies the people concerned." The
  card of a delivery tracker without a name is then "Dry run · work items". Their form is sent to `/sync/dry-run/<name>` or `/sync/dry-run/requests`.
- **R5.** While the mode is on, the header of every page shows the chip "Dry run", in amber, in its first row
  (`application-theme.md` R4, R8). The chip says "Dry run: nothing is written to the tracker." to who points at it
  and to a screen reader, and it is a link to the page "Synchronise", where the mode is changed (R4), for who may
  read that page; for another it is the chip alone. A shared view (`exports-and-sharing.md` R11), which cannot
  write, does not show it. In a product of several trackers, the sentence names those that the mode holds, and the
  text of the chip too while HERMES writes to another (`product.md` R4). The work items and the requests of a profile without names are two such trackers:
  "Dry run · requests" says that the work items are written.

#### The synchronisations

- **R6.** Each of the three synchronisations ("Synchronise everything", "Synchronise the requests", which the import of
  a workbook starts too, and "Synchronise" on the row of a link) plans all its writes before it sends the first one. It
  reads the requests and discovers their sub-requests (`links.md` R8, R9), and plans the writes on their work items
  (`links.md` R11 to R14, R22, R23) and the steering sections of the requests (`links.md` R28). "Synchronise everything"
  then refreshes the cache and plans the dependency run on what these writes would leave (`links.md` R24,
  `dependencies.md` R29). Only then does it send, in the planned order: the writes of the links, the sections of the
  requests, then the writes of the run. A refresh or a plan of the run that fails leaves the run out, and the writes of
  the links are still sent. A mark "related" planned with the links and replaced by a blocking link of the run is looked
  up when the run is sent, as the tracker gave it its identifier meanwhile. The notices, and the refresh after the
  writes, stay those of `links.md` R8 and R14 and of `dependencies.md` R30; the history tells the refresh before the
  writes of the links, in the order things happen.
- **R7.** When a synchronisation is asked while the mode is on, HERMES does everything of R6 but send, then shows the
  page of R8 (303). What it read is kept: the data of the requests, their errors, the sub-requests discovered, and
  the refreshed cache. What only a write changes stays as it was: the work items of the cache as the tracker has them,
  and the time of the last sync of a link, which moves only when its request changed or was read for the first time.
  The history gets the entries of the requests and of the refresh (`history.md` R2, R3), then, when there is a write
  to hold back, one note: "Dry run: <n> writes held back, nothing was sent." It gets none for each write held back,
  nor the notes of the run, which the page shows. That note is how a tip knows that the mode held writes back
  (`feature-guide.md` R16). When a tracker could not be read, the top of the page of R8 has the
  notice of `dependencies.md` R30, with what to do about it (`providers.md` R46). The report of the import of a workbook
  (`collaborative-priorities.md` R15), which starts such a synchronisation, says the note in place of the sentence of
  the sync, with a link to the page of R8, "Read what would be written", for who may read it.
  - The **work items and the requests** are each held back or sent by the mode of their own tracker (R2). A synchronisation that sends the ones and holds the others
    back shows the page of R8 with the notice of what it wrote, and the note of the history starts with the name of what was held: "requests: Dry run: 5 writes held
    back, nothing was sent."
- **R8.** `GET /sync/held`, the page "Writes held back", shows the last operation that HERMES held back since it
  started: its name and its time, the time in the monospace, and "Dry run: nothing was sent."; then what the preview
  shows (`links.md` R24, `dependencies.md` R31): the card of figures, whose total is named "writes held back" ("write
  held back" for one) and which has the kinds of the writes only for an operation with a dependency run, what was read
  under the figures, each failure, the notes, and one row for each write, with its work item, or its request for a
  section, what would change, and its step for a write of the run; an operation that would write nothing says "Nothing
  to write." Beside the title, the neutral button "Back" leads to the page that asked, with its filters. Without such an
  operation the page says "Nothing was held back since HERMES started.", and the button leads back to "Synchronise
  everything". In a product of several trackers, the page has a block for each one that held writes (`product.md` R4).

  Here and in the preview, a label that a write would add and that the project does not have is marked in the row of the
  write, under what would change: the outline chip "not in the project", then the label. Under the figures, a line
  counts these labels, each once: "<n> labels do not exist in the project: the tracker would create them." ("1 label
  does not exist in the project: the tracker would create it."). A label that a cached work item bears is in the
  project; HERMES reads the labels of the project for the others only, each time it shows the list. When they cannot be
  read, the line is "The labels of the project could not be read: <error>", and no row is marked. In a product of
  several trackers, each block has its line, on the labels of its own project.
- **R9.** When a synchronisation plans more than 50 writes while the mode is off, HERMES sends none and does as in
  R7, but the page of R8 says "Nothing was sent yet: more than 50 writes are planned. Read the list, then confirm; the
  tracker notifies the people concerned." in place of the sentence of the dry run, and ends with the button "Write
  these <n> changes to the tracker". The note of the history is "<n> writes to confirm, nothing was sent." The button
  asks for the same synchronisation with the number it shows. HERMES then plans again, and sends when the new plan has
  50 writes or fewer, or no more than that number; otherwise it shows the new list and asks again. In a product of
  several trackers, the writes are counted, and confirmed, over them (`product.md` R4), and so are those of the work items and of the requests.
- **R10.** When a row of the page of R8, or of the preview, changes a description, it has a folded part "Description"
  with two blocks, "Before" and "After": the lines of each text from the first line that differs to the last one that
  differs. A side without such a line says "nothing".

#### The edits

- **R11.** When a form changes one work item while the mode is on (its edit, its closing, its blockers, its
  categorisation), HERMES plans the change as it otherwise would, sends nothing, leaves the cache as it is, and comes
  back to the same page as after a write, with the notice "Dry run, nothing was sent. #<n>: <what would change>.". A
  form that asks for no change says so as it does with the mode off. A link between two trackers that a person confirms
  (`product.md` R24) is held back when the mode is on for a tracker that it would change: the answer is kept in HERMES, and the
  notice is "Dry run, nothing was sent. <items>: answer kept, would be written in <place>.". One
  between two work items of the same tracker (`machine-learning.md` R30) is held back too, and nothing of it is kept.
- **R12.** When the form for several work items is sent while the mode is on, HERMES shows the page of R8 with one row
  for each work item that would change, and says "<n> already as asked." for the others.
- **R13.** When a form creates or changes a milestone, or creates, renames or deletes a theme, while the mode is on,
  the checks of the form apply as usual, nothing is sent, the cache is not refreshed, and the notice begins with "Dry
  run, nothing was sent." and goes on with one of:
  - "The milestone <title> would be created." or "Milestone <title>: <what would change>.";
  - "The label <name> would be created.";
  - "Labels that would be renamed: <old> → <new>, …" or "Labels that would be deleted: <name>, …", 20 labels at most,
    then "and <n> more".

### Business rules and data

- **A write** is one row of the list: the change of one work item (its description, labels, milestone, assignees and
  closing go together), one link added, one link removed, or the section of one request. A blocking link that replaces a
  "relates to" link is one write. The 50 of R9 counts these rows, those of the links, of the requests and of the run
  together. 50 is the default cap of WALL-E (`ci-robot.md` R4); it is not a setting.
- **What would change**, in this order, separated by "; ": "labels added: <names>", "labels removed: <names>",
  "milestone <old> → <new>", "assignees <old> → <new>", "description updated", "closed", "reopened", "blocked by
  #<m>", "no longer linked to #<m>", "marked as related to #<m>". For a milestone: "title <old> → <new>", "start date
  <old> → <new>", "due date <old> → <new>", "description updated", "closed", "reopened", or "nothing to change". A
  missing value is "-".
- **The kept mode**: "on" or "off", by tracker and project, on this machine; nothing of it is sent to the tracker, to
  the profile or to an export. That of the requests is kept under the address of their tracker alone, as a request has its number in the whole of it: naming a
  project, or reading them whole, changes nothing of it.
- **The last operation held back** is one for the application, whoever asked for it. The next one replaces it. It is
  kept in memory only, and lost when HERMES stops.

### Errors and edge cases

- **The mode is turned on during a synchronisation that sends**: the writes already sent stay, each of those left
  fails with the sentence of R1, and the notice and the history list them as failed. The button is thus also a way to
  stop.
- **The mode is turned off during a dry run**: that operation goes on without sending.
- **A write that a page does not hold back by itself**: the lock refuses it (R1), and the page says the failure as any
  other.
- **The team changes a work item between the plan and the sending**: a description that lost a team line is refused by
  the guard (`providers.md` R12), and one that changed since the run read it is put off (`dependencies.md` R22).
  The write is said as failed, and the next synchronisation plans it again.
- **A tracker that cannot be read**: the failures are listed on the page of R8, as in the preview; a plan with
  failures and 50 writes or fewer is sent when the mode is off.
- **The confirmation is sent after the mode was turned on**: it is a dry run (R7).
- **The confirmation carries no number, or a text that is no whole number**: it is asked as if for the first time.
- **Two synchronisations at once**: the second waits for the first.
- **A role that may synchronise the links but not read the delivery pages**: the synchronisation is done, and the page
  of R8 is refused with 403 (`roles-permissions.md` R10).
- **What the tracker itself would refuse** (a right the token lacks, a label that exists) is not known by a dry run,
  which lists the write as planned.

### Non-functional requirements

- **No reading twice**: a synchronisation reads the requests once and plans once, whether it sends or not. With 50
  writes or fewer, it sends no more reads to the trackers than version 0.1.0 for the same data: the labels of the
  project (R8) are read for a list that is shown, never by a synchronisation.
- **Privacy**: the texts of descriptions shown by R10 are neither stored nor written to the error output.
- **Languages**: every text above in English and in French. The French name of the mode is "essai à blanc":
  "simulation" is already the word of the forecasts.
- **Accessibility**: the state of the mode is always a sentence, never a colour or an icon alone.

### Success criteria

- R1: with the mode on, every address of the running application that takes a `POST` is called with a form that would
  write, and the synthetic tracker counts no write; the test fails when the application has a `POST` address it does
  not know; the same forms, with the mode off, do write (`DryRunTest.kt::noAddressWritesWhileOn`). In front of each
  connector of the contract tests, which have different capabilities, the lock refuses a change, a link, a milestone,
  a label and a comment, answers the reads, and lets the writes pass once the mode is off
  (`TrackerContractTest.kt::holdsEveryWriteBack`). A link, a draft and the refreshed cache are kept while the mode is
  on (`DryRunTest.kt::keepsWhatStaysOnTheMachine`). The mode turned on while a synchronisation sends stops it
  (`DryRunTest.kt::turningItOnStopsASynchronisation`).
- R2: on for a new project and for an unknown value; kept across a restart, apart for two projects, off in the demo
  (`DryRunTest.kt::isOnUntilTurnedOff`); on after an import when it was off before
  (`ImportCommandTest.kt::turnsTheDryRunOn`). The mode of the requests: on when new, on again once HERMES writes there, taken once from the page "Links" where a former
  version wrote (`DryRunTest.kt::isOnForRequestsThatAreNew`); HERMES started on a profile of 1.4.0, in either form, goes on writing its sections, and sends none where it had written
  none (`ProductLaunchTest.kt::keepsWritingTheSectionsOfAFormerVersion`).
- R3: the option forces the mode and leaves the kept choice; each option it goes with; the line of the start; the
  message of a second launch (`DryRunTest.kt::theOptionForcesTheMode`); what a start says when the requests alone are held back
  (`DryRunTest.kt::holdsTheRequestsBackOnTheirOwn`).
- R4: the states of the page with their chips, the notices, 400 and 403
  (`DryRunTest.kt::theSyncPageTurnsItOnAndOff`); the state under R3, by the test of R3. The words of the example named
  in each state, those of the run alone while the request tracker is the example's, the links to their fields and who
  gets none, a tracker that HERMES only reads, no word once they are replaced or borne by a work item
  (`SyncPageTest.kt::namesTheWordsOfTheExample`); the box, and the mode that stays on without it
  (`DryRunTest.kt::asksBeforeItWritesTheWordsOfTheExample`); the words and the box of each tracker of a product, and the
  one card of R3 (`ProductPagesTest.kt::namesTheWordsOfTheExampleForEachTracker`); the two cards of a profile without names, and the address of that of
  the requests (`DryRunTest.kt::holdsTheRequestsBackOnTheirOwn`).
- R5: the chip with its sentence on each page of the navigation and on none of a shared view, the link for who
  may read, and no sentence under the navigation (`DryRunTest.kt::everyPageSaysTheDryRun`); the chip that names the requests or the work items, when one of the
  two is held back (`DryRunTest.kt::holdsTheRequestsBackOnTheirOwn`).
- R6: nothing is sent before the last read of the plan, and the work items end as with the order of version 0.1.0
  (`DryRunTest.kt::plansEverythingBeforeItSends`); the planned writes of the links are sent in order, a failure apart
  from the others (`LinkSyncTest.kt::sendsWhatWasPlanned`); a mark planned with the run is replaced
  (`DependencyRunTest.kt::replacesAMarkPlannedWithIt`); a failed refresh leaves the run out
  (`DryRunTest.kt::sendsTheLinksWithoutTheRun`); nothing is read twice, in front of the synthetic trackers
  (`DryRunTest.kt::readsOnce`) and within one plan (`PlanningTrackerTest.kt::readsOnce`).
- R7: for the three synchronisations, no write, the data of the requests kept, the time of the last sync and the
  cached work items unchanged, the entries of the history (`DryRunTest.kt::keepsWhatItReadAndSendsNothing`); a refresh
  that failed, and what to do about it (`DryRunTest.kt::sendsTheLinksWithoutTheRun`); the report of an import
  (`WorkbookPagesTest.kt::saysWhatTheSyncOfAnImportHeldBack`); the work items written and the sections held back, then the other way round, with the notice and the note of the
  history (`DryRunTest.kt::holdsTheRequestsBackOnTheirOwn`).
- R8: the page after each of the three, its rows and its figures equal to those of the preview on the same data, the
  total alone for an operation without run, the way back with its filters, and the page without operation
  (`DryRunTest.kt::showsWhatWasHeldBack`); the labels that the project does not have, marked and counted in the preview
  and in what was held back, one that no work item bears but that the project has, one label alone, none, and labels
  that cannot be read (`SyncPageTest.kt::marksTheLabelsThatTheProjectDoesNotHave`); the labels that each project of a
  product does not have (`ProductPagesTest.kt::marksTheLabelsThatEachProjectLacks`).
- R9: 50 writes are sent and 51 are not; the confirmation sends them; a plan that grew past the number asks again; one
  that shrank is sent (`DryRunTest.kt::asksAboveFiftyWrites`); 40 work items and 11 requests ask once, for them all
  (`DryRunTest.kt::holdsTheRequestsBackOnTheirOwn`).
- R10: a block replaced in the middle of a text, a text added at the end, an empty text before
  (`DryRunTest.kt::showsTheLinesThatDiffer`).
- R11: the notice for labels, milestone, assignees, blockers, a closing, a reopening and a categorisation, the cache
  unchanged, nothing to change (`DryRunTest.kt::anEditSaysWhatItWouldWrite`); a link between two trackers
  is tested with `product.md` R24.
- R12: the rows and the count of the others (`DryRunTest.kt::aBulkEditListsItsRows`).
- R13: the notices of a milestone and of a theme, 21 labels, the checks of the forms
  (`DryRunTest.kt::milestonesAndThemesSayWhatTheyWouldWrite`); the planned milestones and labels
  (`PlanningTrackerTest.kt::keepsMilestonesAndLabels`).
- **A1.** (the owner's, on the real tracker, before the mode is first turned off) With the mode on, run the three
  synchronisations and edit one work item. **Pass**: the activity of the project on the tracker shows nothing from
  HERMES since the start, and the list of R8 holds no write that the owner cannot explain.

### Out of scope / deferred

- **WALL-E** has its own `--dry-run` and its own cap (`ci-robot.md` R1, R4); the mode of the application does not reach
  it.
- **A confirmation of the edits of several work items**: the person has just ticked them one by one, and the page says
  how many are selected.
- **Choosing some writes of the list to send, and not the others**: a synchronisation would find the others again at
  its next run. The way to keep a write out is the profile or the link.
- **A dry run for one person only**: the mode protects the tracker from the whole application.
- **Running the description guard in a dry run**: the choice of `links.md` § Decisions (#189) stands, and a write that
  the guard would refuse is listed as planned.
- **The comparison of the list with the one of the Python version**: done by eye, or by the shadow runs (#25).

## 2. Technical solution

### Design

- `app`, `DryRun.kt` (new):
  - `DryRun(store, delivery, forced, byDefault)`: `on`, read from the store at each use, `forced` first; `turn(on)`;
    `lock(connector)`, the connector behind the lock of R1; `planning(tracker)`, a `PlanningTracker` when the mode is
    on, else `null`, which each form asks for once, at its start; `hold(operation, planned, dry, confirmed, total)`,
    which decides whether the writes are sent, held back or to confirm (R7, R9), and `last`, the last `HeldBack`;
  - `Operation`, its name, its way back and the address of its confirmation; `Planned`, the sentence and the failures
    of what was read, the planned writes of the links, the plan of the run or why there is none; `HeldBack`, both with
    their time;
  - `dryRunPages`: `GET /sync/held` and `POST /sync/dry-run`; `plannedWrites`, the list that this page and the preview
    share;
  - `differingLines(before, after)`: both texts without their common first lines, then without their common last lines.
- `app`, `DryRun.kt`, for the requests: `requestDryRun` gives their mode (R2), `requestsOf` the `Reached` of a request tracker that is not read whole, and
  `with`, `writtenTo` and `held` add it to the trackers of the product, for the cards, the header, the start and the page of R8.
- `app`, `UnknownWords.kt`: what the pages say of the words that the project does not know. `wordsWritten`, those of the
  example that a synchronisation would write (R4), keeps from the function of the core (`skeleton.md` R25) what the
  trackers would be given; `checked` completes a plan with its `NewLabels`, those that the project does not have (R8),
  or why they could not be read; and the lines that show both.
- `core`, `HeldTracker.kt`: `HeldTracker(inner, refusal, held)`, a `DeliveryTracker` in front of another one: it asks
  `held` at each write and fails with `refusal`, `TrackerError.DryRun` by default, before the connector asks the role
  lock, takes a backup or sends anything. It knows the interface alone, so it holds for any connector. No member is
  delegated with `by`: a write added to `DeliveryTracker` does not compile there until it is held back.
- `core`, `PlanningTracker.kt`: `PlannedChange` gains the creation and the change of a milestone, and the creation, the
  renaming and the deletion of a label; only the comment stays refused. What it read once is not read again, the list
  of the work items apart.
- `core`, `links/Writes.kt`: `sendWorkItems(planned, tracker, markers, failed)` sends the changes that `writeWorkItems` left in a
  `PlanningTracker`, and answers the same `WriteResult`. `dependencies/Run.kt`: `apply` takes the tracker to send to, as
  the run was planned on a planning tracker.
- `app`, `LinksPage.kt`: `LinkSync` has the three steps of a synchronisation, `plan`, `keep` and `send`, and `run` that
  chains them for the links; `SyncPage.kt` chains the same steps with the refresh and the run, and its preview uses
  `plan` alone, which keeps nothing of what it reads. `LinkSync` stamps what it writes with the time of its `clock`,
  the machine's unless a test fixes it (#240).
- `app`, `BacklogEdit.kt`, `CategorisationPage.kt`, `MilestonesPage.kt`, `ThemesPage.kt`: they write to
  `planning(tracker) ?: tracker`, and word what the planning tracker kept.
- `app`, `RoleGate.kt`: `Viewer` has the sentence of R5 while the mode holds a tracker, and `pagesNav`
  (`ToDoView.kt`) shows it.
- `app`, `Main.kt`: the option, the line of the start, the message of a second launch. `ProductReader.kt` (`reach`):
  the lock, put in front of each connector at the one place that builds it: the pages know no other tracker.
  `ImportCommand.kt`: the mode turned on in the transaction of the import.

### Data model and migrations

The key `dryRun`, "on" or "off", among the settings of a project (`storage.md` R17). No migration: a project without
the key is on (R2). The key of the requests is that of the project without a name of their tracker.

### Interfaces

| Interface | Detail |
|---|---|
| `hermes [--dry-run]` | R3. Refused, as an unknown option, by `hermes token set`, `hermes import` and `hermes shadow`. |
| `POST /sync/dry-run`, `/sync/dry-run/<name>` in a product of several trackers, `/sync/dry-run/requests` for a request tracker without a name | `state`: `on` or `off`. Right: `project.manage`. 303 to `/sync`, 400, 403. |
| `GET /sync/held` | The page of R8. Right: `delivery.read`. |
| `POST /sync`, `POST /links/sync`, `POST /links/<request>/sync` | `confirmed`: the number of R9, a whole number of 1 or more, optional. 303 to `/sync/held` when nothing was sent, else to the page the synchronisation came from. |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `HeldTracker.kt`, `DryRun.kt`, `ProductReader.kt`, `Main.kt` | `TrackerContractTest.kt`, `DryRunTest.kt` |
| R2 | `DryRun.kt`, `Main.kt`, `ImportCommand.kt` | `DryRunTest.kt`, `ImportCommandTest.kt` |
| R3 | `Main.kt` | `DryRunTest.kt` |
| R4 | `SyncPage.kt`, `DryRun.kt`, `UnknownWords.kt` | `DryRunTest.kt`, `SyncPageTest.kt`, `ProductPagesTest.kt` |
| R5 | `RoleGate.kt`, `ToDoView.kt` | `DryRunTest.kt` |
| R6 | `SyncPage.kt`, `LinksPage.kt`, `Writes.kt`, `Run.kt`, `PlanningTracker.kt` | `DryRunTest.kt`, `LinkSyncTest.kt`, `DependencyRunTest.kt`, `PlanningTrackerTest.kt` |
| R7, R8, R9 | `DryRun.kt`, `SyncPage.kt`, `LinksPage.kt`, `WorkbookPages.kt`, `UnknownWords.kt` | `DryRunTest.kt`, `SyncPageTest.kt`, `ProductPagesTest.kt`, `WorkbookPagesTest.kt` |
| R10 | `DryRun.kt` | `DryRunTest.kt` |
| R11, R12 | `BacklogEdit.kt`, `CategorisationPage.kt` | `DryRunTest.kt` |
| R13 | `MilestonesPage.kt`, `ThemesPage.kt`, `PlanningTracker.kt` | `DryRunTest.kt`, `PlanningTrackerTest.kt` |

### Decisions and pitfalls

- **A chip in the header, not a sentence under it** (owner, 2026-12-25, #242, #245): reopens the sentence of R5.
  With the note of an open application, the header took 153 px before the title of a page, on every page, for a
  state that changes once a week. The chip keeps the word in view, in the amber of "to watch", and leads to the
  page that changes it; the whole sentence is in its label and on the card of "Synchronise" (R4). Rejected:
  keeping the sentence on "Synchronise" pages only, which hides the mode on the page where a work item is edited.
- **The requests have a dry run of their own** (2026-12-30, #461): with one mode for the page "Links" and the requests, a tracker that a team had just added, and given
  the access `write`, was written at the first synchronisation, 5 sections in the trial, because the dry run of the work items had been off for months. The
  first write in a tracker is a deliberate act (below), and that tracker is often another team's. Set aside: asking once at the first write, a second way of holding back;
  starting with the mode on for everybody, which would stop without a word the sections that a team already writes.
- **Every write is held back, not only those of the synchronisations** (2026-12-22, the owner). Rejected: a mode of the
  synchronisations alone, under which a form still notifies.
- **On until somebody turns it off** (2026-12-22, the owner): the first write is a deliberate act. An installation
  updated from 0.1.0 finds it on as well: at worst a person reads one sentence and presses one button. Rejected: off by
  default, as in 0.1.0.
- **A confirmation above 50 writes** (2026-12-22, the owner), the default cap of WALL-E. Not a setting: no second value
  is known to be needed. Rejected: no confirmation.
- **The lock is in front of the connectors, not in one of them** (2026-12-22, the owner): the mode is about every
  delivery tracker that HERMES can write to, and the second provider (decision 0010) must not have to think of it. The
  first version of this spec put the lock in the GitLab connector, after the role lock. The price: the role lock is not
  asked in a dry run, so a write that the role may not do is refused by the rights of the page alone. Rejected: a
  parameter of each connector, which the next one could forget.
- **What is read is kept** (2026-12-22, the owner): the mode holds back what leaves the machine, and nothing else. The
  first wording of #201 left the links, the history and the time of the last sync as they were. During the weeks when
  both versions run, the links would then keep the data of the day of the import, and the dashboard, the priorities
  and the drifts could not be compared with those of the Python version. Rejected: keeping nothing, as the preview does.
- **Two locks** (2026-12-22): the pages plan and say what they held back, and the lock of R1 refuses whatever a page
  forgot. The pages alone would let a form added later write; the lock alone would show one failure per write in place
  of a list.
- **A synchronisation plans, then sends** (2026-12-22): the list of a dry run is what would be sent, as both come from
  one plan, and the number of writes is known before the first one. The price: a write of the links waits for the plan
  of the run, so a change made meanwhile on the tracker is met by the guards of § Errors and edge cases. Rejected:
  running the preview, then the operation of 0.1.0, which would read everything twice at each synchronisation.
- **The confirmation plans again** (2026-12-22) rather than sending the list kept in memory, which may be hours old.
  Its number bounds what was agreed: a plan that grew is shown again.
- **The right to switch is `project.manage`** (2026-12-22), the one "Synchronise everything" asks for.
  Rejected: "settings and roles", which would keep who synchronises from stopping it.
- **The page of R8 comes from memory** (2026-12-22): coming back to a list must not read hundreds of work items again,
  and the texts of descriptions have no reason to be on the disk.
- **The words of the example are named where the dry run is turned off** (2026-12-27, #345): it is the last page before
  the tracker is written to, and the list of the writes names their effect, not the setting to change. The box is asked
  for them alone: whoever has replaced them turns the dry run off in one press, as before. Rejected: refusing to turn it
  off, since a team may want these very words; a warning at each synchronisation, once the choice is made. Whoever had
  turned it off before is not asked: the words are named on the page of the button that synchronises.
- **The labels of the project are read when the list is shown** (2026-12-27, #345), not when the writes are planned: a
  synchronisation that sends has no use for them, and a label created in the tracker meanwhile is found the next time.
  The labels that the cached work items bear are asked first, so a project whose labels are all known costs no read.
  GitLab creates a label that it does not have when a work item is given it, which no notice says. The line counts, and
  the rows name: a label alone does not say which work item would get it.
- **Pitfall, the sync marker**: the run sets the marker of the native links when it sends a section
  (`dependencies.md` R22), so the "After" of R10 can show the marker as it was before.

### Open questions

None.

### Impacts on existing specs

Reported on 2026-12-22, with the code:

- `providers.md`: R14, the lock of R1 before the role lock.
- `links.md`: R8, R14 and R20, planned before they are sent; R24, the lines of a description; § Decisions, "the writes
  no preview plans are refused" is left with the comments alone.
- `dependencies.md`: R30, the order of R6, the confirmation, and the page "Synchronise" of R4; R31, the lines of a
  description.
- `history.md`: R2 to R4, the notes of R7 and R9, the entries that a run held back does not get, and the refresh told
  before the writes.
- `backlog.md`: R10, R12, R14, R16 and R17; `categorisation.md`: R11; `themes.md`: R12 to R14: the notices of the mode.
- `collaborative-priorities.md`: R15, the report of an import whose sync was held back.
- `application-theme.md`: R4, the sentence of the header. `exports-and-sharing.md`: R11, its absence from a shared view.
- `skeleton.md`: R10, R14 and § Interfaces, the option and the line of the start. `desktop.md`: R3, the message.
- `storage.md`: R17, the key `dryRun`. `roles-permissions.md`: the two addresses in the table of the rights.
- `cutover-import.md`: R3, an import that writes turns the mode on.
- `user-pages.md` and the page "Use HERMES": the mode, before the first synchronisation, in place of the advice to read
  the preview.
