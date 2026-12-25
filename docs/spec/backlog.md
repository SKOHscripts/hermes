# Backlog steering

_Role: the page of work items of the application, the inventory of the backlog read from the local cache: its
filters, its figures, its columns, the type and the completeness of each item, the children under their parent
with the last comment of each, the hygiene panel and the CSV export; and the
edit of one work item, the first write the application sends, of several and of its blockers; and the page of the
milestones, which creates and changes them. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/backlog/Backlog.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/backlog/Hierarchy.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/backlog/Edit.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/BacklogPage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/BacklogEdit.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/MilestonesPage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/RefreshRoute.kt`. Tests: `BacklogTest.kt`,
`HierarchyTest.kt`, `BacklogPageTest.kt`, `BacklogEditTest.kt`, `MilestonesPageTest.kt`._

Status: the inventory implemented on 2026-12-19 (#90), the edit of one item (#94), of several (#96) and of the
blockers of one item (#98) and the milestones (#100) on 2026-12-19, the type of an item (#175), the hierarchy and the
last comment (#176) on 2026-12-23, the head of the page, its figures, its filters on one line and the chips of its
table, and the figures and the folded panels of the milestones (#204) on 2026-12-24. Tickets: #13, #90, #94, #96, #98, #100, #175, #176, #204.

## 1. Business need

### Problem and goal

The product owner steers a backlog of several hundred work items. Before changing anything they need to see it: which
items are open, in which milestone, carried by whom, and which ones nobody has looked at for weeks. The reference
implementation shows this as the "inventory" of its steering page, with filters, counters and a completeness score,
and exports it as CSV for the rare question a spreadsheet answers better.

The walking skeleton listed the work items of the project by reading the tracker at each display (`skeleton.md` R11
to R13, moved here). This slice turns that page into the inventory: it reads the local cache, as the "To do" page
does, so that it opens at once and filters without a request to the tracker.

### Users and roles

- **Product owner**: reads the inventory, filters it, exports it, and corrects an item without leaving it.
- **Team members**: read their own items, and are notified by the tracker of what HERMES changes on them.

Roles and capabilities come with the slice "Settings, secrets, roles, sharing, history" (§ Out of scope): until
then the one user of the machine sees everything.

### Requirements

#### The page

- **R1.** When `GET /work-items` is requested, HERMES answers 200 with a page titled "Work items · HERMES" that
  shows the heading "Work items" with, under it, the line "<project> on <host>" and when the cache was last
  refreshed (`application-theme.md` R10) and, beside them, "Refresh" (`work-queues.md` R25) and "Export as CSV"
  (R7); then the notice of `work-queues.md` R25, the card of figures (R3), the panels, the filters (R2) and the
  inventory of the cached work items of the profile's project (`storage.md` R13), open and closed (BKL-01, the
  header of BKL-18). The panels stand between the figures and the filters, in this order, each only when it has
  something to say: the dashboard of a release (`forecast.md` R17), the alert of the releases out of order
  (`dependencies.md` R39), then, folded, "Team flow" (`forecast.md` R24), "Dependencies" (`dependencies.md` R37) and
  "Backlog hygiene" (R6). The page reads nothing from the tracker. When the cache holds no work item of the project,
  it shows the heading with "Refresh", then "The cache holds no work item: refresh the backlog." and nothing else.
- **R2.** When the address carries filters, the inventory keeps the items that pass every one of them (BKL-12):
  `state`, "open" or "closed"; `milestone`, the exact title of the item's milestone; `label`, one of the item's
  labels, exactly; `type`, "tracked" or "development" (R18); `search`, a text, which an item passes when its title
  holds the text, without case, or when the text is its number, with or without "#", the spaces at the ends of the
  text left out. An empty value, another parameter or another value of `state` or `type` filters nothing. A form
  gives the five filters on one line that wraps (`application-theme.md` R12). The state is a segmented row, "All",
  "Open" and "Closed": each segment sends its state with the rest of the form as it is set, the one of the address
  is pressed, and each says how many cached items it would list with the other filters of the address. Then come
  three lists: the milestones and the labels that the cached items carry, in alphabetical order (the correction of
  BKL-13), and the two types, "development" and "tracked request", each list with "all" first and the active value
  selected; then the search field, "Number or title", with the text of the address. "Filter" sends the lists and the
  search and keeps the state of the address, and so does the Enter key in the search field. When a filter is active,
  the page shows it as "<filter>: <value>" linking to the same address without it, then "Clear all" linking to the
  page without filters. When no item passes, the page shows "No work item passes these filters." in place of the
  table.
- **R3.** When the cache holds work items, a card of figures (`application-theme.md` R11) says, in this order
  (BKL-14): "in the cache", the work items of the project, whatever the filters; then, of the filtered list, "open",
  "closed", "developments" ("development" for one) and "tracked requests" ("tracked request" for one, R18), with the
  note "<p> %" beside its number. The share <p> is the tracked requests among the list, rounded to the nearest whole
  number, a half going to the even one, and 0 for an empty list: it is the split between the two types (the rest of
  BKL-01). A line above the table says how many items the list has, "<n> work items" ("1 work item"), then what the
  completeness counts (R5).
- **R4.** When the inventory has items, it lists them by number, children under their parent (R20), in a table
  (BKL-15, BKL-16): "Item", "#<number>" linking to its web address, in the monospace; "Title", as text (markup in a
  title is shown, never interpreted); "State", "open" or "closed" in a chip, green when closed
  (`application-theme.md` R8); "Type", "tracked request" or "development" (R18); "Milestone", in the monospace;
  "Assignees", separated by ", "; "Labels", each as a tag that shows its scope apart, a theme label with the dot of
  its theme (`application-theme.md` R21, R22); "Completeness" (R5); "Updated", the day of the
  last update, in the monospace.
- **R5.** When the page shows an item, its completeness counts one point for each of what the item has, among what
  the profile can tell (BKL-17, corrected): a workflow state of the profile, compared without case; a theme, a label
  that starts with the theme prefix of the profile; a milestone; an assignee. The state counts only when the profile
  has a `dependencies` object, the theme only when that object has `themes`. The cell says "<points>/<possible>" in
  a chip; when points are missing the chip is outlined (`application-theme.md` R8) and "no <what is missing>, …" is
  written under it, in the order state, theme, milestone, assignee. The line above the table says what the score
  counts (R3).
- **R6.** When the filtered list has open items, a folded panel "Backlog hygiene" (`application-theme.md` R11)
  counts, among them (BKL-09): the items without milestone, without assignee, without label, and the stale ones, not
  updated for 30 days or more today, the day of the machine. The line of its title gives the four counts, "<m>
  without milestone · <a> without assignee · <l> without label · <s> not updated for 30 days"; unfolded, the panel
  repeats them in a sentence that says among how many open items, then lists the stale items by number, "#<number>"
  linked, the title and "last updated on <day>", the first 20, then "+ <h> more." when some are left out. An item
  whose update day is unknown is not stale.
- **R18.** When HERMES tells the type of a work item, the item is a "tracked request" when a link of the project's
  store names its number among the work items of a request (`links.md` R1), whatever the request and however many
  name it, and a "development" otherwise (the rest of BKL-01). The type is read when the page or the export is
  asked, from the links as they are then: nothing is cached, and nothing is read from a tracker. When the links
  cannot be read, every item is a development.
- **R19.** When a refresh has replaced the cache (`storage.md` R16) and the tracker has the "hierarchy" capability,
  HERMES reads the hierarchy of the project (`providers.md` R31) and, when the tracker has the "comments"
  capability, its recent comments (`providers.md` R32), of which it takes the last of each work item, and keeps
  beside the cache, in place of what the refresh
  before kept (PRV-21):
  - the parent of each cached item whose parent is cached too and is not the item itself;
  - the tasks of each cached item: the work items the tracker lists under it that the cache does not hold, by
    number, each with its number, its title, whether it is open and its web address;
  - the last comment of each cached item that has one: its author, its day and its text as one line, cut to 160
    characters, line breaks and the spaces around them becoming one space;
  - how many work items the tracker listed.

  When the tracker refuses the read of the comments, the rest is kept, with what the tracker said. When it refuses
  the read of the hierarchy, only what it said is kept. Neither refusal fails the refresh, whose counts and notice
  are the same. A tracker without the "hierarchy" capability is not asked, and nothing is kept.
- **R20.** When the inventory lists items and a refresh kept a hierarchy (R19), an item whose parent is in the list
  comes right after it, after the parent's earlier children and their own children, the children of one parent in
  the order of their numbers; any other item keeps its place by number: one without parent, one whose parent the
  filters left out, and one whose parents lead back to itself (BKL-15). Each row listed under its parent starts
  with the mark "↳", which a screen reader does not say, and adds under its title "child of #<parent>", the number
  linking to the parent's web address. A parent adds under its title "<n> children" ("1 child"), counting the
  children the list holds. An item with a last comment adds under its title "Last comment (<author>, <day>):
  <text>", the author or the day left out when empty, and "Last comment: <text>" when both are. The tasks of an
  item (R19) follow its row, before its children: "↳ #<number>" linking to its web address, its title with "task of
  #<item>" under it, its state, and nothing else, its other cells empty: a task has no box to select and no edit
  link, as the cache does not hold it. Without a kept hierarchy the list is the one of R4.
- **R21.** When the inventory is shown and a refresh kept a hierarchy (R19), a line above the table says how the
  read went (BKL-19): "Hierarchy at the last refresh: <n> work items read, <c> listed under their parent, <t>
  tasks."; when the comments were refused, it adds a chip "comments not read" and "The last refresh could not read
  the last comments: <what the tracker said>."; when the hierarchy was refused, the line is a chip "hierarchy not
  read" and "The last refresh could not read the hierarchy: <what the tracker said>. The work items are listed
  without it." The line is absent when no refresh kept a hierarchy, or when what is kept cannot be read.

#### The export

- **R7.** When `GET /work-items.csv` is requested, with the filters of R2, HERMES answers 200 with the filtered
  list as the file `work-items.csv` (BKL-11, BKL-45): `text/csv` in UTF-8 starting with a byte-order mark, fields
  separated by ";", lines ended by CR LF, a field quoted when it holds ";", a quote, a line break or a space at an
  end, its quotes doubled. The first line names the columns: `number`, `title`, `state`, `labels`, `milestone`,
  `milestone_due`, `assignees`, `author`, `created`, `closed`, `updated`, `weight`, `tracked_request`,
  `blocked_by_work_items`, `blocked_by_requests`, `link`. Labels and assignees are separated by a space; the weight
  is empty when the item has none; `tracked_request` is "yes" for a tracked request and "no" for a development
  (R18); the two blocker columns give the numbers declared in the item's blocked-by section (`dependencies.md`
  R1), lifted requests left out, separated by a space, and are empty when the profile has no `dependencies` object.
  A text field that starts with "=", "+", "-" or "@" is preceded by an apostrophe, so that a spreadsheet does not
  run it as a formula. Beside its title, the page links to the export with its current filters, "Export as CSV", a
  link with the look of a neutral button (`application-theme.md` R10).

#### Editing one work item

- **R8.** When the inventory lists an open item, its row ends with "Edit", labelled "Edit #<number>"
  (`application-theme.md` R15), linking to `/work-items/<number>/edit` with the filters of the page (BKL-03). When `GET
  /work-items/<number>/edit` is requested for an open cached item, HERMES answers 200 with a page titled "Edit #<number>
  · HERMES" that shows "#<number> <title>" and a form with, each under its label: the workflow state and the priority,
  each a list of the values of the profile after "unchanged", when the profile has a `dependencies` object; the
  milestone, a list of the open cached milestones after "unchanged"; the assignee, a list of the members of the project,
  read from the tracker, as "<name> (<username>)" after "unchanged"; the labels to add and the labels to remove, two
  texts; and, when the profile has themes, the themes of the cached items as boxes, ticked for those the item carries,
  with a text for new themes (BKL-04). When the members cannot be read, the page says "The members could not be read:
  <message>." in place of that list. For an item that is closed or not cached, HERMES answers 404.
- **R9.** When `POST /work-items/<number>` is requested for an open cached item, HERMES plans one change from the form
  and the cached item. A state that is a workflow state of the profile is added, and the item's other workflow states
  are removed (BKL-21); a priority that is a level of the profile's scale is added, and the item's other levels are
  removed (BKL-22); any other value is ignored. A milestone whose title is a cached milestone is set; an empty or
  unknown title changes nothing, and nothing removes the milestone (BKL-23). An assignee, the ID of a member, replaces
  the item's assignees; empty changes nothing (BKL-24). The labels to add and to remove are read between commas,
  blanks dropped (BKL-26); a theme label to add brings its ancestors. With themes, the wanted set is the ticked themes
  and those of the text, read between commas or semicolons, the prefix optional, a doubled separator read as one;
  their ancestors are wanted too; the wanted theme labels the item lacks are added, and the item's theme labels that
  are not wanted are removed (BKL-28); without the field that says the form shows the themes, they are left alone. A
  label to add is never removed; a label the item has is not added, and one it lacks is not removed. The workflow
  states and the priority levels are compared without case.
- **R10.** When the planned change is not empty, HERMES sends it in one write through the connector
  (`providers.md` R10), replaces the cached item with the tracker's answer (BKL-27, PRV-22, `storage.md` R18), and
  redirects (303) to the inventory with the filters of the request, where the notice says "#<number> changed.".
  When the change is empty, nothing is sent and the notice says "#<number>: nothing to change.". When the write
  fails, the cache is left as it was and the notice says "The change of #<number> failed: <message>.", which HERMES
  also writes on its standard error after "edit: ". While the dry run is on, nothing is sent and the notice says what
  would change (`dry-run.md` R11). For an item that is closed or not cached, HERMES answers 404, and for a form sent
  from another origin 403 (`work-queues.md` R34).

#### The same change on several work items

- **R11.** When the inventory lists items, its table is a form: each row starts with a box that selects the item,
  named "Select #<number>", and under the table "Change the selected work items" gives, each under its label, the
  milestone, a list of "unchanged", "remove the milestone" and the open cached milestones; the labels to add and
  the labels to remove, two texts; and, when the profile has themes, the theme to add and the theme to remove, two
  lists of the themes of the cached items after "none" (BKL-05). In a browser that runs scripts, a box in the header
  selects or clears every row, and the form says "<n> selected" as the boxes change (BKL-30).
- **R12.** When `POST /work-items/bulk` is requested, HERMES plans for each selected cached item, open or closed, the
  change of R9 that the form gives (BKL-29): the milestone set, or removed when the form says so, an unknown title
  changing nothing; the labels added and removed; the theme added with its ancestors; the theme removed, that label
  only, neither its sub-themes nor its ancestors. It sends one write for each item whose change is not empty, in the
  order of the numbers, replaces each cached item with the tracker's answer, and goes on after a failure. It
  redirects (303) to the inventory with the filters of the request, where the notice says "Changed: <n>. Already as
  asked: <k>." and, when writes failed, "Failed: #<number> (<message>), …", each failure also written on the standard
  error after "edit: ". When no cached item is selected or the form asks nothing, nothing is sent and the notice says
  "Nothing to change: select work items and say what to change.". While the dry run is on, nothing is sent and the
  redirect goes to the page of what was held back (`dry-run.md` R12). A form sent from another origin gets 403
  (`work-queues.md` R34).

#### The blockers of one work item

- **R13.** When the edit page of R8 is shown, the profile has dependencies and the tracker writes descriptions, the
  form gives "Blocked by", a list with several choices: the other cached items in the order of their numbers, each
  as "#<number> <title>", a closed one followed by "(closed)", and the work-item blockers that the item's cached
  description declares (`dependencies.md` R2) chosen; a declared blocker that the cache does not hold is listed as
  "#<number>" and chosen, so that saving the form does not drop it. A hidden field says that the form manages the
  blockers (BKL-25).
- **R14.** When `POST /work-items/<number>` carries that field, the wanted blockers are the chosen numbers, without
  the item itself, a number that is not positive or a second copy. When their set is not the set the cached
  description declares, HERMES reads the item live, then, when the profile keeps native links and the tracker has
  links, makes the links follow first: it reads the item's links to items of its project, creates an "is blocked
  by" link to each wanted blocker that has none, after removing a "relates to" link to it, creates none to an item
  that the item itself blocks, and removes the "is blocked by" links to the items that are not wanted. A link write
  that fails, like a link not created, is written on the standard error after "edit: " and the edit goes on. It then
  writes the blocked-by section of the live description with the wanted blockers (`dependencies.md` R13, R14), the
  requests and the statuses of the rows kept, the "is blocked by" links then present recorded as synchronised, and
  sends the description, when it is not equivalent to the live one (`dependencies.md` R4), in the one write of R10.
  The connector guards that write and saves the previous description in the local store before it (`providers.md`
  R12, R13, `storage.md` R5). When the set is the same, or without the field, no link is read and no description is
  written. A change of links alone counts as a change for the notice of R10; a read that fails is a failed edit
  (BKL-25). While the dry run is on, the links are planned with the change, and the notice says them (`dry-run.md`
  R11).

#### The milestones

- **R15.** When `GET /milestones` is requested, HERMES answers the page "Milestones · HERMES": the navigation
  (`application-theme.md` R4); the heading with the project line and the last refresh and, beside them, "Refresh", which
  returns to this page, and "Read the history" when the tracker has one (`storage.md` R26); the notice; a card of
  figures (`application-theme.md` R11); the cached milestones in a table; then two folded panels, "Roadmap"
  (`forecast.md` R28) and "New milestone". The figures are the team throughput (`forecast.md` R16); "units of remaining
  effort", the weighed work that remains in all the releases (`forecast.md` R32), written "≈ N" with one decimal; "open
  milestones" ("open milestone" for one); and, among them, those "with a due date". Under them, after a separator and in
  the secondary colour, the card says what was read of the history of the tracker (`storage.md` R26) and what the dates
  of the table rest on (`forecast.md` R16, R32). The table lists the open milestones first, then by due date, those
  without one last, then by title: the title in the monospace, linked to the inventory filtered on that milestone, with
  the description on a line under it; the state, "open" or "closed" in a chip, green when closed; the start date and the
  due date, a day in the monospace; the readiness of the release (`forecast.md` R16, which also lists the releases that
  only work items name); and "Edit", labelled "Edit <title>" (`application-theme.md` R15), which opens the form of that
  milestone: its title, its start date and its due date as dates, its description, and its state, a list of "unchanged"
  and "close" for an open milestone, "reopen" for a closed one (BKL-06). The panel "New milestone", whose line says "its
  title, its dates and its description", holds the form of a creation: title, required, start date, due date and
  description (BKL-31). An empty cache says "No milestone in the cache." above that panel, without figures: "Refresh"
  fills it, and nothing is read from the tracker to show the page (BKL-33).
- **R16.** When `POST /milestones` is requested, HERMES creates the milestone through the connector (`providers.md`
  R25) with the title, the dates and the description of the form, the title and the dates trimmed, then refreshes
  the cache (`storage.md` R16) and redirects (303) to the page, whose notice says "Milestone <title> created.". A
  blank title sends nothing and says "A milestone needs a title."; a date that is not written `YYYY-MM-DD` sends
  nothing and says "A date is written YYYY-MM-DD."; a failure of the write or of the refresh says "The milestone
  could not be saved: <message>.", also written on the standard error after "milestones: ". While the dry run is on,
  nothing is sent, the cache is not refreshed, and the notice says what would be created (`dry-run.md` R13). A form
  sent from another origin gets 403 (`work-queues.md` R34) (BKL-31).
- **R17.** When `POST /milestones/<id>` is requested for a cached milestone, HERMES changes it through the connector
  in one write: the title when it is not blank, a blank title keeping the old one; the start date, the due date and
  the description always, an empty one clearing it; and its closing or its reopening when the form asks it. It then
  refreshes the whole cache, as the work items carry the title and the due date of their milestone, redirects (303)
  to the page and says "Milestone <title> changed.", with the title the tracker answers. The dates, the failures,
  the dry run and the other origin are those of R16; an ID that is not a cached milestone gets 404 (BKL-32).

### Business rules and data

- **Work item**: as cached (`storage.md` R13), with every field the connector reads (`providers.md` R1).
- **Filters**: the four query parameters of R2. The same parameters filter the page and the export.
- **Type**: "tracked request" or "development" (R18), from the links of the project (`links.md` R1): the numbers
  that the links name, whether the cache holds those items or not.
- **Completeness**: a pair, points and possible points, with what is missing. The workflow states and the theme
  prefix are those of the profile's `dependencies` object (`dependencies.md` R25, `work-queues.md` R20).
- **Stale**: an open item whose last update day is 30 days or more before today. The window and the size of the list
  (20) are constants until the settings slice makes them settings.
- **Edit**: what the form of R8 sends: `state`, `priority`, `milestone` (a title), `assignee` (a member's ID),
  `addLabels`, `removeLabels`, `themes` (one per ticked box, without the prefix), `newThemes`, and `manageThemes`
  when the form shows the themes.
- **Theme label**: a label that starts with the theme prefix of the profile and does not go on with its separator
  (`work-queues.md` R20). Its ancestors are the labels of its shorter paths: "theme:a:b" has "theme:a".
- **Hierarchy**: what the last refresh read (R19), one JSON text among the settings of the project (`storage.md`
  R17, key `hierarchy`): the parents, the tasks, the last comments, the count of work items read and what the
  tracker said when it refused a read. It is replaced whole at each refresh and never edited.
- **Parity**: the fixtures `completenessScore`, `backlogHealth`, `backlogCounters`, `inventoryOrder`, `backlogCsv` and `themeChanges` of
  `conformance/fixtures/backlog/` are replayed (`conformance.md`), on what the rewrite computes (§ Decisions and
  pitfalls).

### Errors and edge cases

- An empty cache: the message of R1, with the heading and "Refresh"; no figures, no panel, no filter form, no export
  link.
- A filter value that no cached item carries (a milestone renamed since): no item passes; the active filter is shown
  and can be removed (R2).
- A profile without request tracker, or a project without any link: every item is a development, the figure of
  the tracked requests says 0 with "0 %", and the filter `type=tracked` keeps no item (R2).
- A link that names a work item the cache does not hold: it changes nothing. A link added or removed on the page of
  the links: the type follows at the next display, without a refresh (R18).
- Links that cannot be read: every item is a development (R18); the page of the links is the one that says what is
  wrong with them (`links.md`).
- A child whose parent the filters leave out: it keeps its place by number, without mark or caption, and the
  parent's count, were the parent listed alone, would not count it (R20).
- A parent of another project or of a group: the connector answers no parent (`providers.md` R31), and the item is
  listed as one without parent. A parent that the cache does not hold: not kept (R19).
- Parents that lead back to an item, by a fault of the tracker: each item of the loop keeps its place; an item under
  one of them follows it (R20).
- An item edited, added or closed in the tracker since the last refresh: the hierarchy is the one of the last
  refresh, like the cache. An edit made from HERMES replaces one cached item and leaves the hierarchy as it was.
- A tracker that does not answer the query endpoint, or not these fields: the refresh succeeds, and the line of R21
  says what the tracker answered.
- An item without web address, or with an address that is not `http` or `https`: its number is plain text.
- A title, a label, a milestone or an assignee with markup: shown as text. In the export, with a separator, a quote
  or a line break: quoted (R7).
- An item that carries several workflow states earns one point (R5).
- A refresh that fails: the notice of `work-queues.md` R25; the inventory shows the cache as it was.
- An item changed in the tracker since the last refresh: the plan of R9 is computed from the cache, and the tracker
  applies additions and removals of labels, not a whole list, so a label added by someone else stays.
- A form that names a state, a priority or a milestone the profile or the cache does not know: that part is ignored
  (R9). An assignee that is not a number: ignored.
- Two edits of the same item at once: each sends its own write; the cache keeps the answer of the last one.
- A description changed outside its managed regions between the read and the write of R14: impossible to produce,
  as the section is written from the live text. A blocker chosen that the tracker does not have: its link fails and
  is said on the standard error, and the section names it all the same, as a section written by hand would.
- An edit of blockers whose write of R10 fails after the links changed: the links stay, and the dependency run
  brings the section back in line with them (`dependencies.md` R5).
- A bulk change that names an item the cache does not hold, or twice the same: the first is left out, the second
  counted once (R12). A selected item that the tracker no longer has: a failure, and the others go on.

### Non-functional requirements

- **Security.** The page and the export only read the cache. Values that come from the tracker are escaped in the
  page, and neutralised in the export when a spreadsheet would run them (R7). The requests are subject to
  `skeleton.md` R21, and the forms to `work-queues.md` R34. An edit writes labels, a milestone and assignees only,
  never a description, through the connector and its role write lock (`providers.md` R14); it follows no address
  given by the form.
- **Performance.** The page is not paginated: 10,000 cached items are filtered and listed in one answer.
- **Accessibility.** Plain HTML with `lang`, a caption on each table, header cells with `scope="col"`, a label on
  each filter list; the completeness is text, not a colour or a drawing.

### Success criteria

- R1: the demo items from the cache with the header, nothing read from the tracker; the empty cache
  (`BacklogPageTest.kt::showsTheCachedWorkItems`).
- R2: each filter, the type and the search included, their combination, the ignored values, the segmented row of
  the state with its counts and its pressed segment, the lists and the search field of the form, "Filter" and the
  Enter key keeping the state, the active filters and their links, no item passing (`BacklogTest.kt::filtersTheBacklog`,
  `BacklogPageTest.kt::filtersByTheAddress`).
- R3: the counts by state and by type, the share rounded, a half included, an empty list
  (`BacklogTest.kt::countsTheBacklog`); the card of figures of the whole list and of a filtered one, and the count
  above the table (`BacklogPageTest.kt::countsTheFilteredList`); the fixture `backlogCounters` replays.
- R4: the columns of a row, the type included, the order, the chips of the state and of the labels, the monospace
  of the number, the milestone and the day, an item without web address, markup in a title
  (`BacklogPageTest.kt::listsEachWorkItemInARow`).
- R19: the parents kept and left out, the tasks, the comment as a day and one line, comments that could not be read
  (`HierarchyTest.kt::makesTheHierarchyOfTheCachedItems`); a refresh that reads the demo's hierarchy, one whose
  comments are refused, one whose hierarchy is refused, a kept text that cannot be read, a tracker without the
  capability (`StoreTest.kt::refreshReadsTheHierarchy`).
- R20: the case of the reference, a child of a child, parents in a loop, a filtered list
  (`HierarchyTest.kt::ordersChildrenUnderTheirParent`); on the page, the order, the marks, the captions, the counts,
  the last comments, the tasks and their links, a filter that leaves a parent out
  (`BacklogPageTest.kt::listsChildrenUnderTheirParent`); the fixture `inventoryOrder` replays.
- R21: no line without a hierarchy, the counts, the comments refused, the hierarchy refused, a kept text that cannot
  be read (`BacklogPageTest.kt::saysHowTheHierarchyWasRead`).
- R18: an item that a link names and one that none names (`BacklogTest.kt::tellsTheTypeOfAnItem`); on the page, no
  link, links that name cached items and one that is not cached, the links of another project, links that cannot
  be read (`BacklogPageTest.kt::tellsTrackedRequestsFromTheLinks`).
- R5: each point, several states, a profile without `dependencies` and one without themes
  (`BacklogTest.kt::scoresCompleteness`); the cell and the line above the table
  (`BacklogPageTest.kt::listsEachWorkItemInARow`).
- R6: the four counts, the 30-day limit on both sides, closed items left out, the list cut at its size
  (`BacklogTest.kt::measuresHygiene`); the panel on the page, on the filtered list
  (`BacklogPageTest.kt::showsTheHygieneOfTheOpenItems`).
- R7: the header line, each column, the type, the quoting, the neutralised formula, the blockers
  (`BacklogTest.kt::writesTheCsv`); the answer's type, name and byte-order mark, the filters, the type of each line,
  the link of the page (`BacklogPageTest.kt::exportsTheFilteredListAsCsv`); the fixture `backlogCsv` replays.
- R8: the link of an open row and none on a closed one, the form with each list, the ticked themes, a profile
  without `dependencies` or without themes, members that cannot be read, 404 for a closed or unknown item
  (`BacklogEditTest.kt::showsTheEditForm`).
- R9: each part of the plan, the ignored values, the theme rule with ancestors, the labels kept apart
  (`BacklogTest.kt::plansAnEdit`, `BacklogTest.kt::plansThemeChanges`); the fixture `themeChanges` replays.
- R10: one write with the planned change, the cached item replaced, the notice and the return with the filters;
  nothing sent for an empty change; a failed write; 404 and 403 (`BacklogEditTest.kt::appliesAnEdit`,
  `BacklogEditTest.kt::sendsNothingWhenNothingChanges`, `BacklogEditTest.kt::saysWhenTheWriteFails`).
- R11: the box of each row, the fields of the form with their lists, a profile without themes, the script and its
  hidden header box (`BacklogEditTest.kt::showsTheBulkForm`).
- R12: the removal of a milestone, alone among the edits (`BacklogTest.kt::plansAnEdit`); one write per item that
  changes, the items already as asked, a failure that does not stop the others, the notice, nothing selected,
  nothing asked, 403 (`BacklogEditTest.kt::changesTheSelectedItems`).
- R13: the list, its order, a closed item, the chosen blockers, one the cache does not hold, a profile without
  dependencies (`BacklogEditTest.kt::showsTheBlockers`).
- R14: the links to create, to replace and to remove, the mutual block (`BacklogTest.kt::plansTheBlockerLinks`);
  the links then the section in one write, the backup, the same set that writes nothing, the form without the
  field, a link that fails (`BacklogEditTest.kt::changesTheBlockers`).
- R15: the navigation, the order of the rows, their cells, the form of an open milestone and of a closed one, the
  creation form, the empty cache (`MilestonesPageTest.kt::listsTheMilestones`).
- R16: a creation and its notice, the cache refreshed, a blank title, a bad date, a failure, 403
  (`MilestonesPageTest.kt::createsAMilestone`).
- R17: a change of every part, a blank title, dates cleared, closing and reopening, the items of the cache that
  follow, 404, a failure (`MilestonesPageTest.kt::changesAMilestone`).
- **A2.** The owner selects rows with the header box in their browser and checks the count as it changes: no test
  runs the script.
- **A1.** The owner opens the export of the demo in the spreadsheet they use and checks the columns, the accents and
  the dates.

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part or the slice named here.

- **The theme labels**, created, renamed and deleted (BKL-07, BKL-34, BKL-35, BKL-36): the reference does it from
  its page of themes and returns there; they are `themes.md` R11 to R14.
- **The last comment as a tooltip and the icon of the reference** (a part of BKL-15): the text is written under
  the title, where a touch screen and a screen reader find it.
- **The questions of the steering page** (BKL-02) and the freshness of the history in the header (the rest of
  BKL-18): the slice "Forecasting, roadmap, weekly report".
- **The workflow states typed in a field** (BKL-44, fixture `labelList`) and cleaned when saved (a part of
  BKL-10): dropped. The states are a list of the profile, which refuses a blank or a duplicate instead of removing
  it (`skeleton.md` R6); the settings page edits the profile (`settings.md`). The blocked label shown as a state
  (BKL-43) is the "blocked" mark of the lines (`work-queues.md`).
- **Rights** (BKL-20), and the hygiene window and list size as settings (the rest of BKL-09): the slice "Settings,
  secrets, roles, sharing, history".
- **The label migration** (BKL-08, BKL-37, BKL-38, BKL-39, BKL-40, BKL-41, BKL-42): dropped, as
  it is never used any more in the reference (`docs/inventory/backlog.md`, "Decisions", #177). A label is renamed in
  the tracker, then in the profile.

## 2. Technical solution

### Design

- **`core`** (commonMain, `backlog/Backlog.kt`), pure functions: `ItemType` and `itemType` (R18), which take the
  numbers that the links name; `BacklogFilter` and `filterBacklog` (R2); `BacklogCounters` and `backlogCounters`
  (R3); `Completeness` and `completeness` (R5); `Hygiene` and `backlogHygiene` (R6), which counts days with the planner's
  `epochDay`; `backlogCsvRows` and `csv` (R7): the cells of the export, the tracked numbers and the blockers given
  by the caller, which reads the blockers with `declaredBlockers` (`dependencies.md` R1), then the text.
- **`core`** (commonMain, `backlog/Hierarchy.kt`), pure: `Hierarchy`, `ChildTask` and `LastComment`, what a refresh
  keeps, serialisable; `projectHierarchy`, which makes it from what the two reads answered and the numbers of the
  cache, and `excerpt` (R19); `InventoryOrder` and `inventoryOrder`, the order of the list with the parent of each
  listed child and the count of each parent (R20).
- **`core`** (commonMain, `backlog/Edit.kt`): `ItemEdit`, what the form says; `themeChanges` (R9, BKL-28); and
  `planEdit`, which turns an edit into the connector's `WorkItemChange` (R9); `blockerLinks`, the link writes that
  make the "is blocked by" links of an item the wanted ones (R14).
- **`app`** (jvmMain): `BacklogEdit.kt` holds `GET /work-items/<number>/edit` and `POST /work-items/<number>` (R8,
  R10): it reads the members live, the item and the milestones from the cache, and saves the tracker's answer with
  `LocalStore.saveWorkItem`; and `POST /work-items/bulk` (R12), one `planEdit` and one write per selected item. The
  form of R11 is written by `BacklogPage.kt` around the table; `bulk.js`, a resource the page carries inline, works
  the header box and the count. For R14 the route sends the link writes of `blockerLinks`, then writes the section
  with `withBlockedBySection`. `Main.kt` builds the tracker with `descriptionWrites(profile, store)`: the managed
  regions of the profile, and `LocalStore.saveDescriptionBackup` as the backup. `MilestonesPage.kt` holds the page
  of the milestones and its two writes (R15 to R17), each followed by `refreshCache`; `RefreshRoute.kt` lets a
  refresh return to it.
- **`app`** (jvmMain): `BacklogPage.kt` holds `GET /work-items`, `GET /work-items.csv` and the answer to
  any other path (`skeleton.md` R11), and renders the page with kotlinx.html, its texts from the catalogue
  (`work-queues.md` R35). For R18 it reads the links with the `LinkStore` of `LinksPage.kt` (`links.md`), once per
  request, and keeps the numbers of their work items. For R20 and R21 it reads the kept hierarchy with
  `LocalStore.hierarchy` (`Store.kt`), orders the filtered list with `inventoryOrder` and writes the task rows after
  their item. `Store.kt`: `refreshCache` calls `readHierarchy` (R19) once the cache is replaced; it catches the
  tracker's refusals, keeps the result under the key `hierarchy` and hands it, with the comments read, to the
  record of the learning base (`machine-learning.md` R5, R39), for which alone it asks the comments of a tracker
  without hierarchy; every refresh goes through it, the one of the button, of the
  synchronisation, and those that follow a write of milestones or of theme labels. `RefreshRoute.kt` holds what the two pages share: `POST /refresh`, the notice shown once,
  the refresh line and the check of `work-queues.md` R34.

### Data model and migrations

None: the page reads the cache of `storage.md` R13.

### Interfaces

| Route | Answer |
|---|---|
| `GET /work-items[?state=&milestone=&label=&type=]` | 200, the inventory (R1 to R6, R18). |
| `GET /work-items.csv[?state=&milestone=&label=&type=]` | 200, the export (R7). |
| `GET /work-items/<number>/edit[?…filters]` | 200, the edit form; 404 (R8). |
| `POST /work-items/<number>[?…filters]` | 303 to the inventory with the filters; 404; 403 (R10). The blockers: `blockedBy` (one per chosen item) and `manageBlockers` (R14). |
| `GET /milestones` | 200, the page of the milestones (R15). |
| `POST /milestones` | 303 to the page; 403 (R16). Fields: `title`, `startDate`, `dueDate`, `description`. |
| `POST /milestones/<id>` | 303 to the page; 404; 403 (R17). Fields: those of the creation, and `state`, empty, "close" or "reopen". |
| `POST /work-items/bulk[?…filters]` | 303 to the inventory with the filters; 403 (R12). Fields: `item` (one per selected row), `milestone` (a title, or "-" to remove it), `addLabels`, `removeLabels`, `addTheme`, `removeTheme`. |

```kotlin
data class BacklogFilter(val state: WorkItemState? = null, val milestone: String? = null, val label: String? = null)
fun filterBacklog(items: List<WorkItem>, filter: BacklogFilter): List<WorkItem>

data class Completeness(val points: Int, val possible: Int, val missing: List<String>)
fun completeness(item: WorkItem, workflowStates: List<String>?, themes: ThemeSettings?): Completeness

data class Hygiene(val noMilestone: Int, val noAssignee: Int, val noLabel: Int, val staleCount: Int, val stale: List<WorkItem>)
fun backlogHygiene(items: List<WorkItem>, today: String, staleDays: Int = 30, top: Int = 20): Hygiene

fun backlogCsvRows(items: List<WorkItem>, blockers: (WorkItem) -> DeclaredBlockers?): List<List<String>>
fun csv(rows: List<List<String>>): String

data class ItemEdit(
    val state: String? = null, val priority: String? = null, val milestone: String? = null, val removeMilestone: Boolean = false,
    val assigneeId: Long? = null,
    val addLabels: List<String> = emptyList(), val removeLabels: List<String> = emptyList(),
    val themes: List<String>? = null, val newThemes: String = "",
)
data class LabelChanges(val add: List<String>, val remove: List<String>)
fun themeChanges(labels: List<String>, checked: List<String>, free: String, themes: ThemeSettings): LabelChanges
fun planEdit(item: WorkItem, edit: ItemEdit, dependencies: DependencySettings?, milestones: List<Milestone>): WorkItemChange
```

`ItemEdit.themes` is `null` when the form does not show the themes.

`Completeness.missing` holds the names "state", "theme", "milestone" and "assignee", which the page reads in the
catalogue.

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 to R4 | `BacklogPage.kt`, `Backlog.kt` (`filterBacklog`, `backlogCounters`), `RefreshRoute.kt` | `BacklogPageTest.kt`, `BacklogTest.kt`, `ConformanceReplayTest.kt` |
| R5 | `Backlog.kt` (`completeness`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R6 | `Backlog.kt` (`backlogHygiene`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R7 | `Backlog.kt` (`backlogCsvRows`, `csv`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R8 | `BacklogEdit.kt`, `BacklogPage.kt` | `BacklogEditTest.kt` |
| R9 | `Edit.kt` | `BacklogTest.kt`, `ConformanceReplayTest.kt` |
| R10 | `BacklogEdit.kt` | `BacklogEditTest.kt` |
| R11 | `BacklogPage.kt`, `bulk.js` | `BacklogEditTest.kt` |
| R12 | `BacklogEdit.kt`, `Edit.kt` | `BacklogEditTest.kt`, `BacklogTest.kt` |
| R13 | `BacklogEdit.kt` | `BacklogEditTest.kt` |
| R15 to R17 | `MilestonesPage.kt`, `RefreshRoute.kt` | `MilestonesPageTest.kt` |
| R14 | `BacklogEdit.kt`, `Edit.kt`, `Main.kt` | `BacklogEditTest.kt`, `BacklogTest.kt` |
| R18 | `Backlog.kt` (`itemType`), `BacklogPage.kt`, `LinksPage.kt` (`LinkStore`) | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R19 | `Hierarchy.kt` (`projectHierarchy`), `Store.kt` (`refreshCache`) | `HierarchyTest.kt`, `StoreTest.kt` |
| R20, R21 | `Hierarchy.kt` (`inventoryOrder`), `BacklogPage.kt`, `Store.kt` | `HierarchyTest.kt`, `BacklogPageTest.kt`, `ConformanceReplayTest.kt` |

### Decisions and pitfalls

- **The page of work items is the inventory, at the same address** (2026-12-19, #90): the skeleton's list and the
  inventory show the same thing, and two pages for it would confuse. The page keeps `/work-items`, which the start
  line prints and the packaging checks read. Rejected: a second page `/backlog` beside the skeleton's.
- **The page reads the cache, never the tracker** (2026-12-19, #90), like the "To do" page: the skeleton's live read
  and its error page (`skeleton.md` R13) are withdrawn; a tracker that cannot be read is the notice of a failed
  refresh.
- **Completeness is text and counts only what the profile can tell** (2026-12-19, #90): the reference draws four
  dots and counts a state and a theme even when none is configured, so a profile without themes could never reach
  the top score. Its legend said "labels" for the state: corrected (owner's decision of 2026-12-18 on reference
  defects).
- **The label filter lists the labels of the cached items** (2026-12-19, #90): the reference left the list empty
  (BKL-13, a defect to correct).
- **The export neutralises formulas** (2026-12-19, #90): titles and labels are written by anyone who can write to
  the tracker, and the file is made to be opened in a spreadsheet. The reference does not.
- **The export's columns are in English and the blockers are plain numbers** (2026-12-19, #90): the reference names
  its columns in French and prefixes the numbers with the sign of each tracker; the rewrite keeps one column per
  kind of blocker, so the sign says nothing more.
- **The edit is a page, not a panel over the table** (2026-12-19, #94): the reference opens a panel in place with a
  script; a page needs none, keeps its address, and returns to the inventory with its filters.
- **A failed edit is said** (2026-12-19, #94): the reference logs it and returns to the page as if it had worked
  (BKL-27). The rewrite shows the notice; the behaviour after a success is the reference's.
- **The priority levels are the profile's scale** (2026-12-19, #94), not three fixed labels (BKL-22, genericity
  note of the inventory).
- **A label to add wins over the same label to remove, and nothing is sent for what the item already has**
  (2026-12-19, #94): the reference sends both lists as typed and lets the tracker decide; the rewrite decides, so
  that an empty change sends no write and notifies nobody.
- **The members are read live, the milestones from the cache** (2026-12-19, #94): the cache holds no members, and
  an edit is rare enough for one read; the milestones are those of the last refresh, as in the reference.
- **What the parity replays compare** (2026-12-19, #94): `completenessScore`, the points, with the theme separator
  ":" that the fixtures do not carry; `backlogHealth`, the counts and the list of stale items, not the lists the
  reference computes without showing them, nor "without state", which the "To do" page lists as an inconsistency
  (`work-queues.md` R18), with today the day of the case's `now`; `backlogCsv`, every cell, a state "opened" read
  as "open", the `tracked` cell as "yes" or "no" and the blockers without the reference marks that the rewrite
  drops (above); `backlogCounters`, the six numbers (#175); `inventoryOrder`, the order, the listed children and
  the count of each parent (#176); `workflowStates`, the state that the labels name
  among the states of the case as the reference cleaned them, not the cleaning (§ Out of scope) nor the name
  shown, which is the page's.
- **A milestone write refreshes the whole cache** (2026-12-19, #100): the reference refreshes the milestones after
  a creation and everything after a change. The rewrite has one refresh, the one of the "Refresh" button, and uses
  it for both: no second way to write the cache, at the price of reading the items again after a creation.
- **The milestones have their own page** (2026-12-19, #100), not a panel of the inventory: the forms work without a
  script, and the inventory stays a table.
- **A date is checked before it is sent** (2026-12-19, #100): the reference sends what the form holds and logs the
  tracker's refusal; the rewrite says what is wrong.
- **The edit of blockers writes no status** (2026-12-19, #98): a new row of the section has an empty status, as in
  the reference; the dependency run fills it (`dependencies.md` R19). The current blockers are read from the cached
  description, so a section changed on the tracker since the last refresh is compared late: the write itself starts
  from the live text.
- **A link write that fails does not stop the edit** (2026-12-19, #98): as in the reference, the section is
  written, and the dependency run retries the link.
- **The bulk form is always shown, and each answer updates the cache** (2026-12-19, #96): the reference hides its
  bar until a row is ticked, with a script, and refreshes the whole cache after the writes. The rewrite shows the
  form under the table, so that it works without a script, keeps the script for the header box and the count only,
  and saves the tracker's answer of each write, which reads nothing more.
- **The bulk change says what it did** (2026-12-19, #96): the reference logs the count and the failures; the rewrite
  shows them, like a failed edit.
- **The milestone to remove is the value "-" of the list** (2026-12-19, #96): one field says the milestone to set
  or its removal. A milestone titled "-" cannot be set by the bulk form; the edit of one item sets it.
- **A counter links to its own filter only** (2026-12-19, #90), as in the reference: it counts the filtered list,
  and a click on "open" leaves the other filters. Kept as observed.
- **The type comes from the links, not from a label** (2026-12-23, #175): as in the reference, an item is a tracked
  request because a request is linked to it, which the page of the links decides; a label would be a second truth
  to keep in step. The links name the numbers of the profile's own project (`links.md`), so no project is compared.
- **The type is a word in its column, without a chip** (2026-12-23, #175): the reference shows a coloured badge.
  In the theme of the application a chip tells what needs attention (`application-theme.md` R8), and neither type
  does; the figures and the filter are what makes the split readable.
- **The figures are not links any more** (2026-12-24, #204): each of the five counters opened the list filtered to
  it, which hid a filter under a number and left the form saying something else. The segmented row of the state and
  the list of the types do it, with the other filters kept, and a card of figures of the theme has nothing to click.
  Rejected: figures as links, a second way to filter beside the form.
- **The figures count the filtered list, "in the cache" the whole project** (2026-12-24, #204): the sentence "<n>
  work items in the cache." became the first figure, and the four others still follow the filters, as the counters
  did. The count of the list itself is the line above the table, where the list starts.
- **The state is a row of submit buttons of the form, without script** (2026-12-24, #204): each segment is a button
  named `state` that sends its value with the lists, so that one click changes the state and keeps the rest.
  "Filter" is a button named `state` too, with the state of the address: without it, sending the lists would drop
  the state. A segment counts what it would list, over the items that pass the other filters, not over the whole
  cache.
- **The search reads the title and the number, nothing else** (2026-12-24, #204): the line of filters approved for
  the page ends with a search, which the application lacked. A title is what one remembers of an item and a number
  what one is given; the labels, the milestone and the type have their own filters, and the description is not in
  what the page shows. The number is compared whole, so that "12" finds #12 and the titles that hold "12", not #120
  to #129. The export takes the search with the other filters (R7).
- **A hidden button comes first in the form of the filters** (2026-12-24, #204): the Enter key in a field sends a
  form as its first submit button would, and the first one is the segment "All", which would drop the state at each
  search. The hidden button carries the state of the address, as "Filter" does.
- **The panels stand above the filters, not after the table** (2026-12-24, #204): the inventory has hundreds of rows
  and no end in sight, so a panel after it would never be seen. Folded, the three panels take one line each, and
  their line says what the reader would open them for. The dashboard of a release and the alert of the releases out
  of order stay open: they are what the page was asked for.
- **The description of a milestone is a line under its title, not a column** (2026-12-24, #204): few milestones have
  one, and a column of blanks widened a table that already has eleven. It is said where the last comment of a work
  item is, in the same quieter colour.
- **"Roadmap" and "New milestone" are folded, the roadmap even when releases are placed** (2026-12-24, #204): the
  table of the releases is what the page is opened for, and the roadmap is long. Its line says what would make one
  open it: how many releases are placed, between which days, and how many are overloaded or late. Rejected: a
  roadmap open as soon as one release is dated, which pushes the creation off the screen.
- **"Read the history" stands beside the title, as a neutral button** (2026-12-24, #204): it was in the sentence
  that says when the history was read, above the table. The sentence went under the figures it explains; the button
  is asked once a month, so it is neither the main button nor a text button like "Refresh".
- **A closed item is green, an incomplete one outlined** (2026-12-24, #204): "closed" is "done" in the theme, and an
  item that lacks a milestone or an assignee falls short, never an error: the outline of a measure, which stays quiet
  down a column, where the amber of "to watch" would not (`application-theme.md` R8, 2026-12-25). An open item and a
  complete one are plain chips: the word and the figure are always there, the colour only repeats them. The type stays a
  word (above).
- **The split rate is the share written in the counter of the tracked requests** (2026-12-23, #175), as in the
  reference, whose header has no other figure for it; a half goes to the even number, as the reference rounds and
  as the other shares of the application do (`themes.md`, `forecast.md`).
- **Links that cannot be read make every item a development** (2026-12-23, #175): this page only reads the links.
  Refusing the whole inventory for a text that the page of the links already reports would hide the backlog for a
  fault that is not its own.
- **The export says "yes" or "no"** (2026-12-23, #175), where the reference writes "oui" or "non": the file is in
  English like its column names, whatever the language of the interface, so that a sheet built on it keeps working.
- **A child of a child stays in the list** (2026-12-23, #176): the reference places the children of the items
  without listed parent only, so that a child of a child, and every item of a loop of parents, disappears from its
  inventory. The rewrite places every item: a defect fixed, on the owner's standing decision. The fixture
  `inventoryOrder` has one level and replays as it is.
- **The hierarchy is kept as one text beside the cache** (2026-12-23, #176), like the links (`links.md`), not as
  columns of the cached items as in the reference: it is read and replaced whole, by a read that may fail when the
  refresh succeeded, and the cache needs no migration. shortcut: make it columns when a query must filter on the
  parent in SQL.
- **The tasks of an item come before its children** (2026-12-23, #176), as in the reference, which writes them
  right after the row of their item.
- **What the tracker said is kept as it said it** (2026-12-23, #176): the line of R21 shows the message of the
  failed read, in English whatever the language, as the notice of a failed refresh does (`work-queues.md` R25). The
  reference keeps the name of the error type too; the message is enough to correct a query.
- **A tracker that no longer has the capability keeps what an earlier refresh read** (2026-12-23, #176): nothing
  is erased when the tracker is not asked. A project does not change tracker in place, and erasing would need a
  delete that the settings of a project do not have.

### Open questions

None.

### Impacts on existing specs

- `skeleton.md`: R11 keeps the redirect of `GET /` and the answer to unknown paths, and names this spec for the
  page; R12 moves here (R1); R13 is withdrawn; the page's tests move to `BacklogPageTest.kt`.
- `work-queues.md`: R25 redirects to the page the refresh was asked from, and § Design names `RefreshRoute.kt`.
- `build.md` and the workflows: unchanged, the page still holds "12 work items" for the demo.
- `traceability.md`: the example of a test that cites `skeleton.md` R13 names a test that exists.
- `storage.md`: R18, one cached work item replaced after an edit.
- `skeleton.md`: R18, the synthetic tracker answers the members of a project and applies the assignees of a
  change; R19, the demo project has members and milestones.
- `links.md`: the links have a second reader, the inventory (R18), which never writes them.
- `conformance.md`: `backlogCounters` is replayed, and `backlogCsv` compares its `tracked` cell (#175);
  `inventoryOrder` is replayed (#176).
- `providers.md`: R31 and R32, the two reads of the hierarchy (#176). `storage.md`: R16 names the read that follows
  a refresh, and R17 a third user. `skeleton.md`: R18, the synthetic tracker answers the two reads; R19, the demo
  has a child, two tasks and a last comment. `application-theme.md`: R8, the two chips of the line of R21.
