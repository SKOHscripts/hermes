# Backlog steering

_Role: the page of work items of the application, the inventory of the backlog read from the local cache: its
filters, its counts, its columns, the type of each item and what it misses, the children under their parent
with the last comment of each, the hygiene panel and the CSV export; and the
edit of one work item, the first write the application sends, with its closing, of several and of its blockers; and
the page of the milestones, which creates and changes them. Files covered:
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
table, and the figures and the folded panels of the milestones (#204) on 2026-12-24. The order of the page, the
list that opens on the open items, the columns of a work item with what it misses and the panel of the selection
(R1 to R5 and R11 as rewritten), and the edit page that shows what the item has, with its blockers as boxes and
numbers (R8 and R13 as rewritten), implemented on 2026-12-25 (#245), as are the eight columns and the menu of a
row of the milestones (R15 as rewritten). Closing and reopening a work item (R22), and the edit of a closed one (R8
to R10 as rewritten), implemented on 2026-12-27 (#224).
A profile that names no state, priority or heading (R4, R5, R8 and R13 as rewritten) implemented on 2026-12-27 (#349).
The long list cut in pages (R24, with R8 and R10 to R12) implemented on 2026-12-30 (#486).
The project that holds nothing and the words of a description (parts of R1 and R15, #353) implemented on 2026-12-27.
Tickets: #13, #90, #94, #96, #98, #100, #175, #176, #204, #224, #245, #349, #353, #486.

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

Once an administrator exists, reading the inventory and changing an item each need their right
(`roles-permissions.md` R10).

### Requirements

#### The page

- **R1.** When `GET /work-items` is requested, HERMES answers 200 with a page titled "Work items · HERMES" that
  shows, in this order: the heading "Steer" with, under it, the line "<project> on <host>" and when the cache
  was last refreshed (`application-theme.md` R10) and, beside them, "Refresh" (`work-queues.md` R25) and "Export as
  CSV" (R7); the notice of `work-queues.md` R25; "Before you create a work item, look for similar work", which leads to that search
  (`machine-learning.md` R30) but not in a shared view; the filters (R2); what the filters call for, each only when it has
  something to say, the line that leads to the page of a release (R23) and the alert of the releases out of order
  (`dependencies.md` R39); three folded panels side by side on one row (`application-theme.md` R11), "Team flow"
  (`forecast.md` R24), "Dependencies" (`dependencies.md` R37) and "Backlog hygiene" (R6); the count of the list
  (R3); and the inventory of the cached work items of the profile's project (`storage.md` R13) (BKL-01, the header
  of BKL-18). The page has no card of figures. It reads nothing from the tracker. In a product of several trackers, it
  covers them as `product.md` R43 says. When the cache holds no work item
  of the project, it shows the heading with "Refresh", then one sentence and nothing else: "The cache holds no work
  item: refresh the backlog." until every tracker of the page was read once, and after that "The project has no work
  item yet: those you create in the tracker show here after a refresh.". While HERMES reads the project by itself,
  another sentence takes its place (`storage.md` R29).
- **R2.** When the address carries filters, the inventory keeps the items that pass every one of them (BKL-12): `state`,
  "open", "closed" or "all"; `milestone`, the exact title of the item's milestone; `label`, one of the item's labels,
  exactly; `type`, "tracked" or "development" (R18); `search`, a text, which an item passes when its title holds the
  text, without case, or when the text is its number, with or without "#", the spaces at the ends of the text left out.
  The page opens on the open items: an address without `state`, with an empty one or with another value lists the open
  items, and "all" lists every item. A link from another page lists the items that the figures beside it count: every
  state from the name of a milestone, of a placed release or of a theme whose row or page counts what is done with what
  remains, the open items from a row that counts what remains (R15, `forecast.md` R28, `themes.md` R8). An empty value
  of another filter, another parameter or another value of `type` filters nothing. The export of R7 reads the address
  the same way. A form gives the five filters on one line that wraps (`application-theme.md` R12). The state is a
  segmented row, "Open", "Closed" and "All": each segment sends its state with the rest of the form as it is set, the
  one in effect is pressed, and each says how many cached items it would list with the other filters of the address.
  Then come three lists: the milestones and the labels that the cached items carry, in alphabetical order (the
  correction of BKL-13), and the two types, "development" and "tracked request", each list with "all" first and the
  active value selected; then the search field, "Number or title", with the text of the address. "Filter" sends the
  lists and the search and keeps the state in effect, and so does the Enter key in the search field. When a filter is
  active, the page shows it as "<filter>: <value>" linking to the same address without it, then "Clear all" linking to
  the page without filters; the state is such a filter when it is "closed" or "all", never when it is "open". When no
  item passes, the page shows "No work item passes these filters." in place of the table; the segments still say how
  many items the other states hold.
  - `order=chances` is no filter but an order: the list begins with the open items that have the best chance to be closed within
    6 months, those without one last. It is offered above the table, "See first those that have the best chance to be closed within 6
    months", where that chance is shown for a tracker of the list (`machine-learning.md` R71), and does nothing elsewhere. Once
    asked, it stays with the filters, which name it "Order", and leaves with a press as they do. A child is then not under its parent (R20). The
    export of R7 has neither this order nor the chances.
- **R3.** When the cache holds work items, the page counts them in two places (BKL-14): the segments of the state
  say how many open, closed and all items pass the other filters (R2), and a line above the table says how many
  items the list has among the work items of the project in the cache, "<n> of <N> work items", or "<N> work items"
  ("1 work item") when the list holds them all; then, when the list has tracked requests (R18), " · <k> tracked
  requests (<p> %)" ("1 tracked request"). The share <p> is the tracked requests among the list, rounded to the
  nearest whole number, a half going to the even one: it is the split between the two types (the rest of BKL-01), which leaves out the work items of a tracker that
  somebody picked beside others (`product.md` R48).
  The line is one sentence in the secondary colour, its numbers in the face of the text.
- **R4.** When the inventory has items, it lists them by number, children under their parent (R20), a long list one page at a time (R24), in a table
  (BKL-15, BKL-16): "Item", "#<number>" linking to its web address, in the monospace; "Title", as text (markup in a
  title is shown, never interpreted), after the chip "request" when the item is a tracked request (R18); "State",
  for an open item its workflow states of the profile, each in a plain chip, in the order of the workflow, or
  "open" in a plain chip when the profile names no workflow state or takes an item without one for one that is ready
  (`product.md` R14), and for a closed item "closed" in a green
  chip (`application-theme.md` R8); "Priority", the item's level of the profile's scale, in the monospace;
  "Theme", the short name of each theme the item bears after its dot (`application-theme.md` R22), one a line;
  "Milestone", in the monospace; "Assignee", the names separated by ", "; "Other labels", the labels that are no
  workflow state, no priority level and no theme, each as a tag that shows its scope apart
  (`application-theme.md` R21); "Updated", the day of the last update, in the monospace; then the link of R8. The
  table has no column "Priority" without `dependencies.priorityScale`, and no column "Theme" without
  `dependencies.themes`; "Other labels" then holds those labels too. A value that the item lacks is written as R5
  says. In the order of the chances (R2), and with a tracker listed only because somebody picked it (`product.md` R48), a column "Closed within 6 months", before the milestone, gives that of each.
- **R5.** When the page shows an open item, each value that its completeness expects and that the item lacks is
  written "missing", in a chip with an outline (`application-theme.md` R8), in the column of that value. The
  completeness expects, among what the profile can tell (BKL-17, corrected): a workflow state of the profile,
  compared without case; a theme, a label that starts with the theme prefix of the profile; a milestone; an
  assignee. The state is expected only when the profile names workflow states, the theme only when it has
  `dependencies.themes`: a list of states left empty names none, and no item lacks one; nor does it where an item
  without state is one that is ready (`product.md` R14). The page shows no score: the
  points and the possible points are still counted, and replayed with the reference. Any other value that an item
  lacks, a priority, another label, or any value of a closed item, is written "–", which recedes
  (`application-theme.md` R21): a closed item misses nothing, nor does one of a tracker that the page lists only because somebody picked it (`product.md` R48). The dash is no value: a folded column writes no line for
  it (`application-theme.md` R16).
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
- **R19.** When a refresh has read the work items (`storage.md` R16) and the tracker has the "hierarchy" capability,
  HERMES reads the hierarchy of the project (`providers.md` R31) and, when the tracker has the "comments"
  capability, its recent comments (`providers.md` R32), of which it takes the last of each work item. It keeps beside
  the cache, once this one is replaced and in place of what the refresh before kept (PRV-21):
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
  link, as the cache does not hold it. Without a kept hierarchy the list is the one of R4. In a product of several
  trackers, the parent may be a work item of another one, and what the texts mention is under the title too
  (`product.md` R19, R20). Work items confirmed as the same work follow one another as children do, and a closed one
  confirmed as moved leaves the list, whether a tracker holds that answer or HERMES only (`product.md` R25, R71).
- **R21.** When the inventory is shown and a refresh kept a hierarchy (R19), a line above the table, in the
  secondary colour unless a read was refused, says how the read went (BKL-19): "Hierarchy at the last refresh: <n> work items read, <c> listed under their parent, <t>
  tasks."; when the comments were refused, it adds a chip "comments not read" and "The last refresh could not read
  the last comments: <what the tracker said>."; when the hierarchy was refused, the line is a chip "hierarchy not
  read" and "The last refresh could not read the hierarchy: <what the tracker said>. The work items are listed
  without it." The line is absent when no refresh kept a hierarchy, or when what is kept cannot be read. In a product
  of several trackers, <c> counts those whose parent is in another one too, and a line under this one says that the
  links with other projects could not be read (`product.md` R18).

- **R23.** When the inventory is filtered on a release (R2) that a milestone or a work item of a tracker shown names,
  and the `parts` of that tracker hold `releases`, HERMES shows, where what the filters call for stands (R1), the line
  "Release <title>: its figures, its burn-up and its go/no-go are on its page." with "<title>" leading to that page
  (`forecast.md` R35), followed by " · <name>" in a product of several trackers, one line for each such tracker.
  A title that names no release has no line.
- **R24.** When the inventory has more than 100 lines, the tasks of R20 counted, HERMES cuts it, in its order, in pages of 100
  lines at most and shows one of them: the one that `page` names in the address, the first without it or with a value that is
  no whole number from 1, the last for a number past it. A list of 100 lines at most has nothing of what follows, and looks as
  the other requirements say.
  - **What stays together**: an item with its tasks, its children and theirs, and the work items confirmed as the same work that
    follow it (R20), are on one page. The page before them is then shorter, and those that make more than 100 lines by
    themselves have a page of their own, whole.
  - **What covers the whole list, whatever the page**: the filters, the order, every count of the page (R2, R3), the children
    that a parent counts, the panels and the export (R7). The line of the count (R3) ends with " · page <p> of <P>", which
    leads to the navigation.
  - **The navigation**, under the list, is named "Pages of the list": "First", "Previous", "Page <p> of <P>", "Next" and
    "Last", without the first two on the first page and the last two on the last. "Page <p> of <P>" is said to a screen reader
    as the current page. Each link keeps the filters and the order, and opens its page at the count of the list.
  - **The address**: `page` stands beside the filters, and is left out for the first page. "Edit" (R8), the form of R11 and "Put in
    “To do”" (`work-queues.md` R43) carry it, so that each comes back to the page it was opened from. The form of the filters and a link that adds or drops a
    filter or the order do not: another list opens on its first page.
  - **The same change on several work items** (R11): the box of the header is named "Select every work item of this page", is absent from a page whose rows have no box, and the
    closed line of the panel says "<n> selected on this page". The panel has one box more, never ticked by HERMES, "Every work item of the list that
    has a box, on all its pages: <n>", and under it "Otherwise, the change is for those ticked on this page: another page starts
    with none ticked.". Ticked, the change of R12 is for those <n> work items, the ones that the list held when the page was
    shown, whichever boxes are ticked, and, in a browser that runs scripts, the closed line says "<n> selected, on all the pages".
  - **From an insight** (`insights.md` R10), the work items ticked come first in the list, each with those that stay with it, all
    of them on the first page however many they are, and the line "HERMES filled this form in…" (R11) goes on with "The work items ticked come first in
    the list.". The navigation keeps what the insight filled in; "Edit" does not, and comes back to the list in its own order.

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
  In a product of several trackers, `blocked_by_work_items` gives the native links too, then the work items of other
  projects that block the item, `lib#7` or a web address, or "?" for one that the tracker hides (`product.md` R18).
  A text field that starts with "=", "+", "-" or "@" is preceded by an apostrophe, so that a spreadsheet does not
  run it as a formula. Beside its title, the page links to the export with its current filters, "Export as CSV", a
  link with the look of a neutral button (`application-theme.md` R10).

#### Editing one work item

- **R8.** When the inventory lists an item, open or closed, its row ends with "Edit", labelled "Edit #<number>"
  (`application-theme.md` R15), linking to `/work-items/<number>/edit` with the filters of the page and the page of the list (R24) (BKL-03). When
  `GET /work-items/<number>/edit` is requested for a cached item, HERMES answers 200 with a page titled "Edit
  #<number> · HERMES" whose title is "#<number> <title>", with under it the project line, the state of the item as
  its row says it (R4) and, when the item has a web address, the link "Open in the tracker"; beside the title
  stands "Back to the work items", a neutral button, which returns to the inventory with the filters and the page of the list
  (`application-theme.md` R10); before it, "Put in “To do”" for an open item of a tracker that is not in "To do" (`work-queues.md` R43), whose answer comes
  back here with its notice; a form that an insight opened has "Back to what HERMES sees" instead, and what HERMES
  filled in (`insights.md` R10). An open item then has its days in its state beside the other stays in it (`forecast.md` R23) and, with
  learning on, the time that remains until it leaves its state and until it is closed (`machine-learning.md` R20), or before which day it
  will probably not be (R71 there). "Look for similar work" leads to the closest
  work items, and an open one that has the title of an older one says so (`machine-learning.md` R30). The form then gives, each under its label and each saying what the item has: the
  workflow state and the priority, each a list of the values of the profile after "unchanged: <value of the item>",
  or "unchanged: none" when the item has none, each when the profile names some; the milestone, a list
  of the open cached milestones after "unchanged: <its milestone>" or "unchanged: none"; the assignee, a list of
  the members of the project, read from the tracker, as "<name> (<username>)" after "unchanged: <its assignees>" or
  "unchanged: none"; whether the item is open or closed (R22); "Labels", the labels of the item as tags
  (`application-theme.md` R21), or "none"; the labels to add and the labels to remove, two texts; and, when the
  profile has themes, the themes of the cached items as boxes, ticked for those the item carries, with a text for
  new themes (BKL-04). "Save" is the main button of the
  page (`application-theme.md` R9), in a bar that stays at the bottom of the window (`application-theme.md` R28).
  The first choice of a list still sends "unchanged": showing a value never writes it, and the page saved as it
  was shown writes nothing. When the members cannot be read, the page says "The members could not be read: <message>." in place
  of that list. For an item that is not cached, HERMES answers 404.
- **R9.** When `POST /work-items/<number>` is requested for a cached item, HERMES plans one change from the form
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
  redirects (303) to the inventory with the filters and the page (R24) of the request, or to the insights when one of them opened the form
  (`insights.md` R10), where the notice says "#<number> changed.".
  When the change is empty, nothing is sent and the notice says "#<number>: nothing to change.". When the write
  fails, the cache is left as it was and the notice says "The change of #<number> failed: <message>.", which HERMES
  also writes on its standard error after "edit: ". While the dry run is on, nothing is sent and the notice says what
  would change (`dry-run.md` R11). For an item that is not cached, HERMES answers 404, and for a form sent
  from another origin 403 (`work-queues.md` R34).
- **R22.** When the edit page of R8 is shown, its form gives "State", in the words of a milestone (R15): a list of
  "unchanged: open" and "close" for an open item, of "unchanged: closed" and "reopen" for a closed one. When
  `POST /work-items/<number>` asks to close an open cached item, or to reopen a closed one, HERMES does it in the one
  write of R10, with the rest of the form; asked for the state that the item already has, or for any other value, that
  part changes nothing.
  - A closing changes nothing else of the item. Its workflow state and its other labels, its milestone, its assignees,
    its description with the blocked-by section, and its links stay, so that a reopening gives the item back as it was;
    a workflow state chosen in the same form goes in the same write.
  - HERMES writes nothing on the work items that it blocks. A closed blocker is lifted (`dependencies.md` R6): the next
    synchronisation writes its status in their blocked-by sections and takes off the blocked label of those that
    nothing else blocks (`dependencies.md` R8, R19). Until then, an item that bears that label shows as blocked. A
    reopened item blocks them again the same way.
  - After a closing, the notice of R10 says "#<number> closed. It is now under "Closed", where "Edit" can reopen it."
    A link that failed (R14) and the dry run (`dry-run.md` R11) keep their own notice.

#### The same change on several work items

- **R11.** When the inventory lists items, its table is a form: each row starts with a box that selects the item,
  named "Select #<number>", and "Change the selected work items" is a folded panel that stays at the bottom of the
  window while the list scrolls (`application-theme.md` R28). Open, it gives, side by side when the width allows
  (`application-theme.md` R19), the milestone, a list of "unchanged", "remove the milestone" and the open cached
  milestones; the labels to add and the labels to remove, two texts; and, when the profile has themes, the theme
  to add and the theme to remove, two lists of the themes of the cached items after "none" (BKL-05). In a browser
  that runs scripts, a box in the header selects or clears every row shown, and the closed line of the panel says "<n>
  selected" as the boxes change (BKL-30; the words of a list cut in pages are those of R24), then "change pending" while a field of the closed panel asks for something; the
  page is written with "0 selected", what it holds when it opens.
  - From an insight that moves work out of a release (`insights.md` R10), the page opens with the boxes of those work
    items ticked, their number on the line of the panel, the panel open with the release chosen, the line "HERMES filled
    this form in: nothing is written until you save." and the link back to the insights. From the one that names old open
    work items (K6 there), it opens in the same way, the release left to choose.
- **R12.** When `POST /work-items/bulk` is requested, HERMES plans for each selected cached item, or each that the box of the whole list names (R24), open or closed, the
  change of R9 that the form gives (BKL-29): the milestone set, or removed when the form says so, an unknown title
  changing nothing; the labels added and removed; the theme added with its ancestors; the theme removed, that label
  only, neither its sub-themes nor its ancestors. It sends one write for each item whose change is not empty, in the
  order of the numbers, replaces each cached item with the tracker's answer, and goes on after a failure. It redirects
  (303) to the inventory with the filters and the page of the request, or to the insights that opened the form (`insights.md` R10),
  where the notice says "Changed: <n>. Already as asked: <k>." and, when writes failed, "Failed: #<number> (<message>),
  …", each failure also written on the standard error after "edit: ". When no cached item is selected or the form asks
  nothing, nothing is sent and the notice says "Nothing to change: select work items and say what to change.". While the
  dry run is on, nothing is sent and the redirect goes to the page of what was held back (`dry-run.md` R12). A form sent
  from another origin gets 403 (`work-queues.md` R34).

#### The blockers of one work item

- **R13.** When the edit page of R8 is shown, the profile has `dependencies.headings` (`dependencies.md` R47) and the
  tracker writes descriptions, the form gives "Blocked by": first the work-item blockers that the item's cached
  description declares (`dependencies.md` R2), each a ticked box named "#<number> <title>", a closed one followed by
  "(closed)", and one that the cache does not hold named "#<number>", so that saving the form does not drop it; "none"
  when it declares none; then the field "Add blockers", "numbers, separated by spaces or commas", where a number may
  start with "#". The form sends each box it
  showed in a hidden field, the boxes left ticked and the numbers typed: a box shown and no longer ticked takes its
  blocker away, a typed number adds one, and a box that the page did not show removes nothing. Each typed piece is the
  number of another work item of the project that the cache holds, open or closed; when one is not,
  `POST /work-items/<number>` writes nothing, not even the properties asked with it, and leaves the alert
  (`application-theme.md` R27) "#<number>: nothing was written. "Add blockers" takes the numbers of work items of the
  project, other than #<number>; refused: <the pieces>.", in the dry run as well. A hidden field says that the form
  manages the blockers (BKL-25), and the boxes and the numbers typed mean nothing without it. In a product of several
  trackers, the blockers of other projects are named under the boxes, without one: "Also blocked by lib#7. Change a link
  with another project in the tracker."; saving the form leaves them as they are (`product.md` R18).
- **R14.** When `POST /work-items/<number>` carries that field and the form takes a blocker away or adds one (R13),
  HERMES reads the item live: the wanted blockers are those that the live description declares, without the ones taken
  away and with the ones added, in the order of their numbers, without the item itself, a number that is not positive or
  a second copy. A blocker declared in the tracker since the last refresh therefore stays, with its link. When their set
  is not the set the live description declares, then, when the profile keeps native links and the tracker has links,
  HERMES makes the links follow first: it reads the item's links to items of its project, creates an "is blocked by"
  link to each wanted blocker that has none, after removing a "relates to" link to it on a tracker that has "related
  links" (`providers.md` R9), creates none to an item that the item itself blocks, and removes the "is blocked by" links
  to the items that are not wanted. A link write that fails, like a link not created, is written on the standard error
  after "edit: " and the edit goes on. It then writes the blocked-by section of the live description with the wanted
  blockers (`dependencies.md` R13, R14), the requests and the statuses of the rows kept, the "is blocked by" links then
  present recorded as synchronised, and sends the description,
  when it is not equivalent to the live one (`dependencies.md` R4), in the one write of R10. The connector guards that
  write and saves the previous description in the local store before it (`providers.md` R12, R13, `storage.md` R5). When
  the form takes no blocker away and adds none, or without the field, nothing is read from the tracker for the blockers;
  when the set is the same, no link is read and no description is written. A change of links alone counts as a change
  for the notice of R10; when a link write failed, the notice is the alert "#<number> changed, except its "blocked by"
  links: <count> failed, detailed on the error output." (`application-theme.md` R27); a read that fails is a failed edit
  (BKL-25). While the dry run is on, the links are planned with the change, and the notice says them (`dry-run.md` R11).

#### The milestones

- **R15.** When `GET /milestones` is requested, HERMES answers the page "Milestones · HERMES": the navigation
  (`application-theme.md` R4); the heading with the project line and the last refresh and, beside them, "Refresh",
  which returns to this page, and "Read the history" when the tracker has one (`storage.md` R26); the notice; a
  block of the insights about the releases (`insights.md` R3); the releases to close, when there are some
  (`machine-learning.md` R54); a card of figures (`application-theme.md` R11); what the
  corrected dates rest on (`machine-learning.md` R64); the cached milestones in a table; then three folded panels, "Where
  this comes from" (`machine-learning.md` R66), "Roadmap" (`forecast.md` R28) and "New milestone". In a product of several trackers, it covers them, and its forms write to
  them, as `product.md` R43 and R4 say. The figures are the team throughput (`forecast.md` R16); "units of
  remaining effort", the weighed work that remains in all the releases (`forecast.md` R32), written "≈ N" with one
  decimal; "open milestones" ("open milestone" for one); and, among them, those "with a due date". Under them,
  after a separator and in the secondary colour, the card says what was read of the history of the tracker
  (`storage.md` R26) and what the dates of the table rest on (`forecast.md` R16, R32). The table lists the open
  milestones first, then by due date, those without one last, then by title, each in eight columns: the title in
  the monospace, which leads to the page of that release (`forecast.md` R36), and
  with the words of its description, without the marks of their Markdown, the box of a task and "~~" included, on a
  line under it; "Risk" (`forecast.md` R16), where a closed milestone says "closed", in a
  green chip, before its risk; the progress, with what is done under its bar; "Remaining"; the due date, a day in
  the monospace, with "from <start date>" under it when the milestone has one, alone in the cell when it has no
  due date; "Projected end"; "Cautious date
  (P85)" (`forecast.md` R16, which says each cell and also lists the releases that only work items name); and
  "Edit", a menu (`application-theme.md` R13) named "Edit <title>" for who does not see the row, which opens the
  form of that milestone: its title, its start date and its due date as dates, its description, and its state, a
  list of "unchanged" and "close" for an open milestone, "reopen" for a closed one (BKL-06). A tracker without "start
  dates" (`providers.md` R9), such as GitHub, has no field for them, here nor in the creation. The table has no
  column for the state, for the start date or for what is done: each stands with the value it goes with. A finished
  release, a closed milestone or one that only work items name, without any open work item, is in a second table of the same
  columns, folded under the first: "Finished releases (36)", as nothing is left to decide there. When every release is
  finished, there is one table and no panel. The
  panel "New milestone", whose line says "its title, its dates and its description", holds the form of a creation:
  title, required, start date, due date and description (BKL-31). Without a release to list, the page has no
  figures, and says above that panel "No milestone in the cache.", which "Refresh" fills, until every tracker of the
  page was read once; after that "The project has no milestone yet: create one with a due date, and this page says when
  its work items end at the pace of the team, and whether the date holds.", then the sentence of the team throughput
  (`forecast.md` R16) when a work item is done. Nothing is read from the tracker to show the page (BKL-33).
- **R16.** When `POST /milestones` is requested, HERMES creates the milestone through the connector (`providers.md`
  R25) with the title, the dates and the description of the form, the title and the dates trimmed, then refreshes
  the cache (`storage.md` R16) and redirects (303) to the page, whose notice says "Release <title> created.". A
  blank title sends nothing and says "A milestone needs a title."; a date that is not written `YYYY-MM-DD` sends
  nothing and says "A date is written YYYY-MM-DD."; a failure of the write or of the refresh says "The milestone
  could not be saved: <message>.", also written on the standard error after "milestones: ". While the dry run is on,
  nothing is sent, the cache is not refreshed, and the notice says what would be created (`dry-run.md` R13). A form
  sent from another origin gets 403 (`work-queues.md` R34) (BKL-31).
- **R17.** When `POST /milestones/<id>` is requested for a cached milestone, HERMES changes it through the connector
  in one write: the title when it is not blank, a blank title keeping the old one; the start date, the due date and
  the description always, an empty one clearing it; and its closing or its reopening when the form asks it. It then
  refreshes the whole cache, as the work items carry the title and the due date of their milestone, redirects (303)
  to the page and says "Release <title> changed.", with the title the tracker answers. When the form asked to
  close it and open work items of the project still name it, a line follows in the notice (`application-theme.md`
  R27): "<n> work items of this release are still open."
  ("1 work item of this release is still open." for one), with the link "See them" to "Work items" filtered on that milestone,
  when the tracker's `parts` hold `backlog` and the viewer may read that page. Nothing is asked: it can be reopened. The
  dates, the failures,
  the dry run and the other origin are those of R16; an ID that is not a cached milestone gets 404 (BKL-32).
  - From an insight that moves the due date of a release (`insights.md` R10), the page shows this form above its list,
    under "Edit <title>", with the date filled in, the line that says so and the link back to the insights, where the
    form then leads. From the line of the releases to close (`machine-learning.md` R54), it shows it in the same place, with
    "close" chosen; the form then leads to the page.

### Business rules and data

- **Work item**: as cached (`storage.md` R13), with every field the connector reads (`providers.md` R1).
- **Filters**: the five query parameters of R2. The same parameters filter the page and the export, and for both
  an absent `state` means "open".
- **Type**: "tracked request" or "development" (R18), from the links of the project (`links.md` R1): the numbers
  that the links name, whether the cache holds those items or not.
- **Completeness**: a pair, points and possible points, with what is missing. The workflow states and the theme
  prefix are those of the profile's `dependencies` object (`dependencies.md` R25, `work-queues.md` R20). The page
  reads what is missing and shows no score (R5).
- **Stale**: an open item whose last update day is 30 days or more before today. The profile may set this window and the
  length of the list, 20 without it (`backlog.staleDays`, `backlog.listLength`, `settings.md` R8).
- **Edit**: what the form of R8 sends: `state`, `priority`, `milestone` (a title), `assignee` (a member's ID),
  `closing` ("close" or "reopen", R22), `addLabels`, `removeLabels`, `themes` (one per ticked box, without the
  prefix), `newThemes`, and `manageThemes` when the form shows the themes.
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
- An item closed in the tracker since the last refresh, that the form closes too: the tracker changes nothing, and its
  answer puts the cache right (R22).
- Two edits of the same item at once: each sends its own write; the cache keeps the answer of the last one.
- A description changed outside its managed regions between the read and the write of R14: impossible to produce,
  as the section is written from the live text. A blocker chosen that the tracker does not have: its link fails and
  is said on the standard error, and the section names it all the same, as a section written by hand would.
- An edit of blockers whose write of R10 fails after the links changed: the links stay, and the dependency run
  brings the section back in line with them (`dependencies.md` R5).
- A page of the list asked by an address kept from a longer list, or left empty by an edit: the last page shows (R24).
- A refresh between the display of a page and its next one: each page cuts the list as it is when it is asked, so an item
  may move from one page to another (R24). The box of the whole list names the work items one by one: one that came in
  since is not changed, and one that left the list is (R24, R12).
- A bulk change that names an item the cache does not hold, or twice the same: the first is left out, the second
  counted once (R12). A selected item that the tracker no longer has: a failure, and the others go on.

### Non-functional requirements

- **Security.** The page and the export only read the cache. Values that come from the tracker are escaped in the
  page, and neutralised in the export when a spreadsheet would run them (R7). The requests are subject to
  `skeleton.md` R21, and the forms to `work-queues.md` R34. An edit writes labels, a milestone, assignees, a closing
  or a reopening (R22) and, for the blockers, the blocked-by section of the description (R14), through the connector,
  its guards and its role write lock (`providers.md` R12, R14); it follows no address given by the form.
- **Performance.** The cached items are filtered and ordered in one answer, and 100 lines of them are written (R24): with 1,324 open
  requests, the list shows in less than a second, the server included.
- **Accessibility.** Plain HTML with `lang`, a caption on each table, header cells with `scope="col"`, a label on
  each filter list; the completeness is text, not a colour or a drawing.

### Success criteria

- R1: the demo items from the cache with the header, nothing read from the tracker; the empty cache, the empty project
  (`BacklogPageTest.kt::showsTheCachedWorkItems`); the blocks in the order of R1, without a card of figures, with
  and without a release in the filters (`BacklogPageTest.kt::ordersThePage`); the first row of the list on the
  first screen (`application-theme.md` R28).
- R2: each filter, the type and the search included, their combination, the ignored values, the segmented row of the
  state with its counts and its pressed segment, the lists and the search field of the form, "Filter" and the Enter
  key keeping the state, the active filters and their links, no item passing (`BacklogTest.kt::filtersTheBacklog`,
  `BacklogPageTest.kt::filtersByTheAddress`); the page and the export without `state`, with "all", with "closed" and
  with another value, the pressed segment and the state among the active filters
  (`BacklogPageTest.kt::opensOnTheOpenItems`).
- R3: the counts by state and by type, the share rounded, a half included, an empty list
  (`BacklogTest.kt::countsTheBacklog`); the line above the table for the whole list and for a filtered one, one
  item, no tracked request, one and several (`BacklogPageTest.kt::countsTheFilteredList`); the counts of the
  segments (`BacklogPageTest.kt::filtersByTheAddress`); the fixture `backlogCounters` replays.
- R2, R4: the order of the chances and its column (`NotBeforeTest.kt::beginsWithTheBestChances`).
- R3, R4, R5: what the list of a tracker that somebody picked counts, has in a column and does not miss is proved with `product.md` R48.
- R4: the columns of a row and their order, the chip of a tracked request, the states of an open item and of a
  closed one, the priority, the themes with their dots, the other labels as tags, the monospace of the number, the
  milestone and the day, an item without web address, markup in a title, a profile without `dependencies` and one
  without themes (`BacklogPageTest.kt::listsEachWorkItemInARow`); one whose lists of states and of priorities are empty
  (`BacklogPageTest.kt::asksForNothingThatTheProfileDoesNotName`).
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
- R5: each point, several states, a profile without `dependencies`, one whose list of states is empty and one without
  themes (`BacklogTest.kt::scoresCompleteness`); "missing" in each of the four columns for an open item, none for a
  closed one, the dash of an absent priority, a profile without `dependencies` and one without themes, and no score
  on the page (`BacklogPageTest.kt::saysWhatAnOpenItemMisses`); a profile whose lists are empty
  (`BacklogPageTest.kt::asksForNothingThatTheProfileDoesNotName`; the cells of a complete item by
  `BacklogPageTest.kt::listsEachWorkItemInARow`).
- R6: the four counts, the 30-day limit on both sides, closed items left out, the list cut at its size
  (`BacklogTest.kt::measuresHygiene`); the panel on the page, on the filtered list
  (`BacklogPageTest.kt::showsTheHygieneOfTheOpenItems`).
- R7: the header line, each column, the type, the quoting, the neutralised formula, the blockers
  (`BacklogTest.kt::writesTheCsv`); the answer's type, name and byte-order mark, the filters, the type of each line,
  the link of the page (`BacklogPageTest.kt::exportsTheFilteredListAsCsv`); the fixture `backlogCsv` replays.
- R8: with learning on, the time that remains, by the tests of `machine-learning.md` R20.
- R8: the link of an open row and of a closed one, the form with each list, the ticked themes, a profile
  without `dependencies` or without themes, members that cannot be read, 404 for an unknown item
  (`BacklogEditTest.kt::showsTheEditForm`); the title block with the state, the link to the tracker and the way
  back with the filters, what each list says the item has, with and without a value, its labels as tags, the main
  button, and a save of the untouched form that writes nothing (`BacklogEditTest.kt::showsWhatTheItemHas`); neither
  list when the profile has none to offer (`BacklogEditTest.kt::offersOnlyWhatTheProfileNames`).
- R9: each part of the plan, the ignored values, the theme rule with ancestors, the labels kept apart
  (`BacklogTest.kt::plansAnEdit`, `BacklogTest.kt::plansThemeChanges`); the fixture `themeChanges` replays.
- R10: one write with the planned change, the cached item replaced, the notice and the return with the filters;
  nothing sent for an empty change; a failed write; 404 and 403 (`BacklogEditTest.kt::appliesAnEdit`,
  `BacklogEditTest.kt::sendsNothingWhenNothingChanges`, `BacklogEditTest.kt::saysWhenTheWriteFails`).
- R22: the part planned for an open item and for a closed one, alone and with a workflow state, and nothing for the
  state it has (`BacklogTest.kt::plansAClosing`); the list of an open item and of a closed one, the closing alone in
  one write, the rest of the item kept, the item it blocks left as it was, the notice, the reopening from the page of
  the closed item, a value that is neither, a selection that asks for it
  (`BacklogEditTest.kt::closesAndReopensAWorkItem`).
- R23: the line of a release that a work item names, and none without a release in the filter or for an unknown title
  (`BacklogPageTest.kt::leadsToThePageOfTheRelease`).
- R24: 100 lines and no page, one more and two pages, the count and its link, the navigation of the first, of a middle and of the last page with the
  filters in its links, a page past the last and values that are no page, what covers the whole list, the export included, what carries the page and what
  starts again on the first (`BacklogPageTest.kt::cutsALongListInPages`); a family with its tasks across the hundredth line, one of more
  than 100 lines (`BacklogPageTest.kt::keepsAFamilyOnOnePage`); the same work across it (`SameWorkPagesTest.kt::keepsTheSameWorkOnOnePage`); the edit
  that comes back to its page, the words of the selection, the box of the whole list with a filter, more than 1,000 work items changed at
  once, an item that is in no list (`BacklogEditTest.kt::changesTheWholeListFromOnePage`); the work items that an insight ticks, first
  (`BacklogEditTest.kt::showsFirstWhatAnInsightTicks`); the list of a tracker that somebody picked, which has no box, and its "Put in
  “To do”" that comes back to its page (`TakenTest.kt::comesBackToThePageOfALongList`). The time in a browser is measured by hand (§ Decisions and pitfalls).
- R11: the box of each row, the folded panel and its fields with their lists, a profile without themes, the script
  and its hidden header box (`BacklogEditTest.kt::showsTheBulkForm`); "change pending" once a field is set, in a
  browser (`tools/layout_check.mjs`, pass "phone"); the panel in view at the bottom of the window
  (`application-theme.md` R28).
- R12: the removal of a milestone, alone among the edits (`BacklogTest.kt::plansAnEdit`); one write per item that
  changes, the items already as asked, a failure that does not stop the others, the notice, nothing selected,
  nothing asked, 403 (`BacklogEditTest.kt::changesTheSelectedItems`).
- R13: the ticked boxes of the declared blockers, a closed one, one the cache does not hold, none declared, the
  field of the numbers, a profile without dependencies (`BacklogEditTest.kt::showsTheBlockers`); a box unticked, a
  number typed with and without "#", one declared already, a box that the page did not show, the form without the
  field (`BacklogEditTest.kt::sendsTheBlockersOfTheForm`); a piece that is no number, an unknown number, the item
  itself, refused with nothing written and the alert (`BacklogEditTest.kt::refusesATypedBlockerThatIsNoWorkItem`); no
  field without heading, and none taken from an older form (`BacklogEditTest.kt::offersOnlyWhatTheProfileNames`).
- R14: the links to create, to replace and to remove, the mutual block (`BacklogTest.kt::plansTheBlockerLinks`);
  the links then the section in one write, the backup, the same set that writes nothing, the form without the
  field, a link that fails (`BacklogEditTest.kt::changesTheBlockers`); a blocker declared in the tracker since the
  refresh, kept with its link when a number is typed and when another box is unticked
  (`BacklogEditTest.kt::keepsABlockerDeclaredSinceTheRefresh`). The alert of a link that failed is tested with
  `application-theme.md` R27.
- R15: the navigation, the order of the rows, their eight cells, a closed milestone in the column of the risk, the
  link of each title with every state, the start date under the due date and alone without one, the menu of an open
  milestone and of a closed one with its label, the creation form
  (`MilestonesPageTest.kt::listsTheMilestones`); a project never read, one without milestone, with and without a pace
  (`MilestonesPageTest.kt::saysWhatAMilestoneBrings`); a menu opened in each row changes neither the height of its row
  nor the width of the page (`tools/layout_check.mjs`).
- R16: a creation and its notice, the cache refreshed, a blank title, a bad date, a failure, 403
  (`MilestonesPageTest.kt::createsAMilestone`).
- R17: a change of every part, a blank title, dates cleared, closing and reopening, the items of the cache that
  follow, 404, a failure (`MilestonesPageTest.kt::changesAMilestone`); the open work items that a closing leaves, none
  said without one or without closing (`MilestonesPageTest.kt::saysWhatAClosingLeavesOpen`), without the link where the tracker holds no backlog
  (`MilestonesPageTest.kt::saysWhatIsOpenWithoutAListToOpen`).
- **A2.** The owner selects rows with the header box in their browser and checks the count as it changes: no test
  runs the script.
- **A1.** The owner opens the export of the demo in the spreadsheet they use and checks the columns, the accents and
  the dates.

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part or the slice named here.

- **The theme labels**, created, renamed and deleted (BKL-07, BKL-34, BKL-35, BKL-36): the reference does it from
  its page of themes and returns there; they are `themes.md` R11 to R14.
- **The words of the navigation** (#246, deferred). The home page of the morning is `skeleton.md` R35, the page of a
  version `forecast.md` R17.
- **Closing several work items at once**: a slip on a selection would notify as many people as it has rows, and each
  would be reopened one by one.
- **The reason of a closing** (not planned, a duplicate): GitLab keeps none, and the labels of the profile that say it
  (`notDelivered`, `product.md` R12) are added in the same form. GitHub keeps one: an issue that HERMES closes is
  "completed" there, and whoever means "not planned" says so on GitHub, which HERMES reads (`providers.md` R34).
- **A hue for a priority or a workflow state**: `application-theme.md` R22.
- **The last comment as a tooltip and the icon of the reference** (a part of BKL-15): the text is written under
  the title, where a touch screen and a screen reader find it.
- **The questions of the steering page** (BKL-02), one block per question: each is answered on the page that holds its
  figures, the dates and the risks on "Releases" (`forecast.md` R16), what blocks in "Team flow" (`forecast.md` R24),
  the health of the backlog in R6. The home page gathers them (`skeleton.md` R36).
- **The freshness of the history** (the rest of BKL-18): on the page "Releases", `storage.md` R26.
- **The workflow states typed in a field** (BKL-44, fixture `labelList`) and cleaned when saved (a part of
  BKL-10): dropped. The states are a list of the profile, which refuses a blank or a duplicate instead of removing
  it (`skeleton.md` R6); the settings page edits the profile (`settings.md`). The blocked label shown as a state
  (BKL-43) is the "blocked" mark of the lines (`work-queues.md`).
- **Rights** (BKL-20): `roles-permissions.md` R10 and R11, and for the shared view `exports-and-sharing.md` R11.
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
- **`app`** (jvmMain): `BacklogEdit.kt` holds `GET /work-items/<number>/edit` and `POST /work-items/<number>` (R8, R10):
  it reads the members live, the item and the milestones from the cache, and saves the tracker's answer with
  `LocalStore.saveWorkItem`; and `POST /work-items/bulk` (R12), one `planEdit` and one write per selected item. The form
  of R11 is written by `BacklogPage.kt` around the table; `bulk.js`, a resource the page carries inline, works the
  header box and the count. For R13 and R14 the route reads what the form asks (`blockerDelta`), refuses a typed piece
  that names no work item, applies the rest to the live description (`withBlockers`), sends the link writes of
  `blockerLinks`, then writes the section with `withBlockedBySection`. `Main.kt` builds the tracker with
  `descriptionWrites(profile, store)`: the managed regions of the profile, and `LocalStore.saveDescriptionBackup` as the
  backup. `MilestonesPage.kt` holds the page of the milestones and its two writes (R15 to R17), each followed by
  `refreshCache`; `RefreshRoute.kt` lets a refresh return to it.
- **`app`** (jvmMain): `BacklogPage.kt` holds `GET /work-items`, `GET /work-items.csv` and the answer to any other path
  (`skeleton.md` R11), and renders the page with kotlinx.html, its texts from the catalogue (`work-queues.md` R35). For
  R18 it reads the links with the `LinkStore` of `LinksPage.kt` (`links.md`), once per request, and keeps the numbers of
  their work items. For R20 and R21 it reads the kept hierarchy with `LocalStore.hierarchy` (`Store.kt`), orders the
  filtered list with `inventoryOrder` and writes the task rows after their item. `Store.kt`: `readProject` calls
  `readHierarchy` (R19), which catches the tracker's refusals; `keep` replaces the cache, keeps the hierarchy under the
  key `hierarchy` and hands it, with the comments read, to the record of the learning base (`machine-learning.md` R5,
  R39), for which alone it asks the comments of a tracker without hierarchy. Every refresh goes through these two: the
  one of the button, over the trackers of the product (`ProductReader.kt`, `product.md` R8), that of the
  synchronisation, and those that follow a write of milestones or of theme labels (`refreshCache`). `RefreshRoute.kt`
  holds what the two pages share: `POST /refresh`, the notice shown once, the refresh line and the check of
  `work-queues.md` R34.

### Data model and migrations

None: the page reads the cache of `storage.md` R13.

### Interfaces

| Route | Answer |
|---|---|
| `GET /work-items[?state=&milestone=&label=&type=&page=]` | 200, the inventory (R1 to R6, R18, R24). From an insight, `from=insights`, `select` and `fill-milestone` (`insights.md` § Interfaces). |
| `GET /work-items.csv[?state=&milestone=&label=&type=]` | 200, the export (R7). |
| `GET /work-items/<number>/edit[?…filters&page=]` | 200, the edit form; 404 (R8). From an insight, `from=insights` and the fields filled in, `fill-…`, instead of the filters (`insights.md` § Interfaces). |
| `POST /work-items/<number>[?…filters&page=]` | 303 to the inventory with the filters and the page, or to `/insights` with `from=insights`; 404; 403 (R10). The state: `closing`, empty, "close" or "reopen" (R22). The blockers: `shownBlockers` (one per box shown), `blockedBy` (one per box ticked), `addBlockers` and `manageBlockers` (R13, R14). |
| `GET /milestones[?tracker=]` | 200, the page of the milestones (R15). From an insight, `from=insights`, `edit` and `fill-dueDate` (`insights.md` § Interfaces). |
| `POST /milestones`, or `/milestones/<name>` with several trackers | 303 to the page; 403 (R16). Fields: `title`, `startDate`, `dueDate`, `description`. |
| `POST /milestones/<id>`, or `/milestones/<name>/<id>` with several trackers | 303 to the page, or to `/insights` with `from=insights`; 404; 403 (R17). Fields: those of the creation, and `state`, empty, "close" or "reopen". |
| `POST /work-items/bulk[?…filters&page=]` | 303 to the inventory with the filters and the page, or to `/insights` with `from=insights`; 403 (R12). Fields: `item` (one per selected row), `listed` (the work items of the whole list, between spaces, R24), `milestone` (a title, or "-" to remove it), `addLabels`, `removeLabels`, `addTheme`, `removeTheme`. |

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
    val open: Boolean? = null,
)
data class LabelChanges(val add: List<String>, val remove: List<String>)
fun themeChanges(labels: List<String>, checked: List<String>, free: String, themes: ThemeSettings): LabelChanges
fun planEdit(item: WorkItem, edit: ItemEdit, dependencies: DependencySettings?, milestones: List<Milestone>): WorkItemChange
```

`ItemEdit.themes` is `null` when the form does not show the themes, and `ItemEdit.open` when it asks neither for a
closing, `false`, nor for a reopening, `true` (R22).

`Completeness.missing` holds the names "state", "theme", "milestone" and "assignee", which the page reads in the
catalogue.

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 to R4 | `BacklogPage.kt`, `Backlog.kt` (`filterBacklog`, `backlogCounters`), `RefreshRoute.kt` | `BacklogPageTest.kt`, `BacklogTest.kt`, `NotBeforeTest.kt`, `ConformanceReplayTest.kt` |
| R5 | `Backlog.kt` (`completeness`), `BacklogPage.kt`, `Tables.kt` (`absent`) | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R6 | `Backlog.kt` (`backlogHygiene`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R7 | `Backlog.kt` (`backlogCsvRows`, `csv`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R8 | `BacklogEdit.kt` (`editForm`, `unchanged`), `BacklogPage.kt` (`itemState`) | `BacklogEditTest.kt` |
| R9 | `Edit.kt` | `BacklogTest.kt`, `ConformanceReplayTest.kt` |
| R10 | `BacklogEdit.kt` | `BacklogEditTest.kt` |
| R22 | `Edit.kt`, `BacklogEdit.kt` | `BacklogTest.kt`, `BacklogEditTest.kt` |
| R23 | `BacklogPage.kt`, `ReleasePages.kt` | `BacklogPageTest.kt` |
| R24 | `BacklogPage.kt` (`Inventory`, `pages`, `address`), `BacklogEdit.kt`, `bulk.js` | `BacklogPageTest.kt`, `BacklogEditTest.kt`, `SameWorkPagesTest.kt`, `TakenTest.kt` |
| R11 | `BacklogPage.kt`, `bulk.js`, `assets/app.css` (`.stay`) | `BacklogEditTest.kt`, `LateReleasesPageTest.kt`, `tools/test_application_theme.py` |
| R12 | `BacklogEdit.kt`, `Edit.kt` | `BacklogEditTest.kt`, `BacklogTest.kt` |
| R13 | `BacklogEdit.kt` (`editForm`, `blockerDelta`, `withBlockers`) | `BacklogEditTest.kt` |
| R15 to R17 | `MilestonesPage.kt`, `RefreshRoute.kt`, `ReleaseNotePdf.kt` (`plainText`) | `MilestonesPageTest.kt`, `LateReleasesPageTest.kt` |
| R14 | `BacklogEdit.kt`, `Edit.kt`, `Main.kt` | `BacklogEditTest.kt`, `BacklogTest.kt` |
| R18 | `Backlog.kt` (`itemType`), `BacklogPage.kt`, `LinksPage.kt` (`LinkStore`) | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R19 | `Hierarchy.kt` (`projectHierarchy`), `Store.kt` (`refreshCache`) | `HierarchyTest.kt`, `StoreTest.kt` |
| R20, R21 | `Hierarchy.kt` (`inventoryOrder`), `BacklogPage.kt`, `Store.kt` | `HierarchyTest.kt`, `BacklogPageTest.kt`, `ConformanceReplayTest.kt` |

### Decisions and pitfalls

- **A page of the list has 100 lines** (2026-12-30, #486, R24): the owner asked for the pages, which opens again "The page is not paginated"; their length comes from a measure, in Chromium at 1280 by 900 with the 1,324 open
  requests of an invented Redmine, the middle of five displays. The whole list, 70,312 elements and 3.2 MB, showed in 4.1 s; its
  first page shows in 0.4 to 0.5 s, the server included. The number comes from the same measure on another list, the lines alone, without the 0.3 s of its server: 0.27 s for 50, 0.37 s for
  100, 0.67 s for 200, 0.87 s for 300 and 1.26 s for 500, and 1.0, 1.5, 2.1 and 3.0 s for the first four with a processor slowed four times: 200 lines would pass
  the second with their server. It is no setting: nobody steers with it. Rejected: lines added by a script as one scrolls, which needs the script and puts the end of the page out of reach.
- **One box takes the whole list, and its value names the work items** (2026-12-30, #486, R24): what is changed is what the page counted, even when a refresh or
  somebody else moved the list since. It is one field: HERMES reads 1,000 fields of a form at most, so that until then the box of the header, over 1,100
  rows, sent a form whose change was cut off, and the notice said "Nothing to change". Rejected: the boxes kept from one page to another, which needs a script or a memory
  of each person, and changes lines that are out of sight; the filters read again when the form is sent, which change what came in since.
- **What an insight ticked is moved to the first page** (2026-12-30, #486, R24): the form says a number, and each of those lines is there to be read before it is sent. Rejected:
  the page that holds the first of them, the others left on pages that nobody opened.
- **A family is never cut** (2026-12-30, #486, R24), even when it is longer than a page: a child without its parent above it would say "child of #<parent>" of a line that is elsewhere, and the count of
  the parent would name lines out of sight. shortcut: a family of a thousand lines is as slow as before; fold the children when a project has one.
- **A page of the list opens at its count, by an anchor** (2026-12-30, #486, R24). Pitfall: `app.js` shows again where it was left a page reached by a link to its own
  path (`application-theme.md` R6), so that "Next" without an anchor would open the next page at its end.
- **The best chances first is asked for, never the order of the page** (2026-12-30, #461, R2): the page opens by number, as it always did, so
  that a line stays where it was after a training. The list is then flat: a child with a good chance would otherwise be hidden under its parent.
- **A closing asks nothing** (2026-12-28, #264, R17): it says what it leaves open, with the list, and the milestone
  can be reopened. Set aside: a box to confirm.
- **The page of work items is the inventory, at the same address** (2026-12-19, #90): the skeleton's list and the
  inventory show the same thing, and two pages for it would confuse. The page keeps `/work-items`, which the start
  line prints and the packaging checks read. Rejected: a second page `/backlog` beside the skeleton's.
- **The page reads the cache, never the tracker** (2026-12-19, #90), like the "To do" page: the skeleton's live read
  and its error page (`skeleton.md` R13) are withdrawn; a tracker that cannot be read is the notice of a failed
  refresh.
- **The list comes first** (owner, 2026-12-25, #242, #245): reopens the order of R1 and the card of figures of R3
  (#204). The first row of the list stood 816 px down a window of 1280 by 800, under the figures and three panels
  of one line each. The filters now come first, the three panels share one row, and the counts are where they are
  used: on the segments of the state and in the line above the table. Rejected: keeping the card and moving the
  panels only, which leaves the first row about 110 px lower for five numbers that the segments already give.
- **The page opens on the open items** (owner, 2026-12-25, #242, #245): reopens "an empty value filters nothing"
  of R2 for the state. What is done is one press away ("Closed", "All") and counted on its segment. The export
  follows the page, so that a file holds what the screen lists. A link from another page carries "all" when the
  row it stands in counts what is done (2026-12-25, review of the pull request): the title of a milestone, of a
  placed release, the page of a theme; "6 of 6 done" would otherwise lead to "No work item passes these filters".
  A row that counts what remains (the releases of the report, the rebalancing of the roadmap) keeps the open list. An address that HERMES writes says the state only when it is not the open items
  (`address`): `/work-items` and `/work-items?state=open` are one list, and the way back from an edit, the form of
  the selection and the export say the shorter one. Pitfall: the count line reads "440 work items" on the demo
  ("90 of 440 work items"), which the start check of the packaged application waits for (`build.md`); that is why
  its numbers are not set apart in the monospace, as the draft of R3 had it: the check reads the text of the page,
  and a number in its own element would cut the sentence it looks for.
- **A dash is not a value** (2026-12-25, #245): the folded line of a row (`application-theme.md` R16) leaves out a
  cell that holds only "–" (`absent`, `Tables.kt`), so that a closed item does not list five names followed by a
  dash on a narrow screen. "missing" is written in the folded line: it is what the reader looks for.
- **A column for each thing a work item must have, "missing" where it lacks** (owner, 2026-12-25, #242, #245):
  reopens the columns of R4 and the score of R5. The column "Labels" held the state, the priority and the theme in
  one run of chips, and "Completeness" said "2/4" with the names of what lacked under it: the reader had to look
  for the hole. The points are still counted (`completeness`, replayed with the reference): they say which columns
  write "missing". "Type" was a column for two values: a tracked request has a chip before its title, and the
  filter stays. Rejected: keeping the score beside the columns, which says the same thing twice.
- **The edit page shows values without sending them** (2026-12-25, #245): each list starts with "unchanged: <what
  the item has>". Rejected: opening each list on the value of the item, as the audit proposed: saving the form
  would then send four values nobody chose, and a second person's change made meanwhile would be undone.
- **Blockers as boxes and numbers** (2026-12-25, #245, asked to the owner with the approval): reopens the list of
  R13, which offered every cached item, hundreds of lines in a box of several choices where one misplaced press
  loses the selection. The declared blockers are boxes, as the themes of the same form; a new one is typed.
  Rejected: a search field with suggestions, which needs a script. The route sorts what the form sends
  (`withBlockers`): the list sent its numbers in order, and the section must not be rewritten because a number was
  typed before a box. The hint of the field is its placeholder, as the search of the inventory.
- **The form sends a change of blockers, not their list** (2026-12-25, #245, review of the pull request): the
  route compared what the form sent with the cached description, then wrote that list over the live one, so a
  blocker that a colleague declared in the tracker after the last refresh was dropped, with its link, by anyone who
  saved the page (also true of the list that the boxes replace). The page now says what it showed, and only a box
  shown then unticked removes. Rejected: reading the item live to draw the page, which makes a page of the cache
  wait for the tracker and still leaves the time between the page and the save.
- **A typed blocker that names no work item refuses the save** (2026-12-25, #245, review of the pull request):
  reopens "a typed piece that is no number is left out" of the first draft of R13. A slip of the keyboard would
  otherwise be dropped while the notice says the item changed, or declare and link another item than the one
  meant; the list that the field replaces, like the page of the reference implementation, offered only known
  items. The whole save is refused, properties included, so that nothing is half done: the page is filled again.
  A number of the cache that is the wrong one cannot be told from the right one; the boxes show its title at the
  next opening. The item must be in the cache: an item created since the last refresh needs a refresh first.
- **"Save" stays in sight** (2026-12-25, #245): with the labels shown and the blockers in a card of their own the
  form is taller than a window of 1280 by 800, so its main button is in the bar of `application-theme.md` R28.
  Rejected: two columns of fields, which would separate what is read (the labels) from what changes it.
- **Fewer columns on "Releases"** (2026-12-25, #245, asked to the owner with the approval): 8 for 11. "State"
  said "open" on almost every row and "closed" is a state of the risk; "Done" repeated the bar; the start date is
  read with the due date. The form of a row is a menu (`application-theme.md` R13): it opened in the row and made
  it as tall as a form.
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
- **Closing is a choice of the edit form, in the words of a milestone** (2026-12-27, #224; the owner approved the
  action on 2026-12-24, `machine-learning.md` § Decisions): the same page, address, right and dry run, and one write
  with what else the person changes. Rejected: a "Close" button on each row, one slip away from notifying a team, on
  hundreds of rows. The field is named `closing`, as `state` is the workflow state.
- **A closed item has its edit** (2026-12-27, #224): reopens R8, which gave it none. A closing is taken back where it
  was made; without the page, only the tracker could. The change of several items already took closed ones (R12).
- **A closing leaves the labels as they are** (2026-12-27, #224): every figure counts a closed item as done whatever
  its labels, the tracker keeps them too, and the state they name is where the item stands again once reopened.
  Rejected: setting the last workflow state at the closing: the profile does not say that a state means "closed", and
  nothing would remember the state to give back.
- **The items it blocked wait for the next synchronisation** (2026-12-27, #224), as after a closing made in the
  tracker, and as the statuses of an edit of blockers do (below). Rejected: starting the dependency run at each
  closing: it reads the whole project and may write to items that nobody spoke of.
- **A closing has a notice of its own** (2026-12-27, #224): the list opens on the open items, so the item just closed
  is no longer there, and "changed" would leave the person looking for it. A closed milestone stays in its table.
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
- **The figures are not links any more** (2026-12-24, #204; the card itself left the page on 2026-12-25, above): each
  of the five counters opened the list filtered to it, which hid a filter under a number and left the form saying
  something else. The segmented row of the state and the list of the types do it, with the other filters kept, and a
  card of figures of the theme has nothing to click. Rejected: figures as links, a second way to filter beside the
  form.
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
  their line says what the reader would open them for. The line of R23 and the alert of the releases out
  of order stay open: they are what the page was asked for.
- **The description of a milestone is a line under its title, not a column** (2026-12-24, #204): few milestones have
  one, and a column of blanks widened a table that already has eleven. It is said where the last comment of a work
  item is, in the same quieter colour. Its words only since 2026-12-27 (#353): a description is Markdown, whose marks
  were shown as typed; the form of the milestone keeps them. Rejected: the Markdown rendered, whose headings, lists and
  images have no room under a title.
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
- `build.md` and the workflows: unchanged, the page still held "12 work items" for the demo of that day.
- With #245: `application-theme.md` R9 to R11, R13 and R16 follow the new order, columns and menus, and its R28
  holds the first screen; `forecast.md` R16 says the cells of a release in the order of R15; `themes.md` R4 and R11
  take the same menu.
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
- With #224: `providers.md` R9, R10 and R38, `guards.md` § Out of scope, `dry-run.md` R11, `roles-permissions.md`
  § Business rules and `skeleton.md` R18 name the closing of a work item.
