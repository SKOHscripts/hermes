# Backlog steering

_Role: the page of work items of the application, the inventory of the backlog read from the local cache: its
filters, its counters, its columns, the completeness of each item, the hygiene panel and the CSV export. The edits
(one item, several at once, milestones, theme labels) are the next parts of the slice. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/backlog/Backlog.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/BacklogPage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/RefreshRoute.kt`. Tests: `BacklogTest.kt`,
`BacklogPageTest.kt`._

Status: the inventory implemented on 2026-12-19 (#90); the edits are not specified yet. Tickets: #13, #90.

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

- **Product owner**: reads the inventory, filters it, exports it.
- **Team members**: read their own items.

Roles and capabilities come with the slice "Settings, secrets, roles, sharing, history" (§ Out of scope): until
then the one user of the machine sees everything.

### Requirements

#### The page

- **R1.** When `GET /work-items` is requested, HERMES answers 200 with a page titled "Work items · HERMES" that shows
  the heading "Work items", the line "<project> on <host>", "<n> work items in the cache." ("1 work item in the
  cache."), the refresh line and the notice of `work-queues.md` R25, and the inventory of the cached work items of
  the profile's project (`storage.md` R13), open and closed (BKL-01, the header of BKL-18). The page reads nothing
  from the tracker. When the cache holds no work item of the project, it shows "The cache holds no work item: refresh
  the backlog." in place of the inventory.
- **R2.** When the address carries filters, the inventory keeps the items that pass every one of them (BKL-12):
  `state`, "open" or "closed"; `milestone`, the exact title of the item's milestone; `label`, one of the item's
  labels, exactly. An empty value, another parameter or another value of `state` filters nothing. A form gives the
  three filters as lists: the two states, the milestones and the labels that the cached items carry, in alphabetical
  order (the correction of BKL-13), each with "all" first and the active value selected. When a filter is active,
  the page shows it as "<filter>: <value>" linking to the same address without it, then "Clear all" linking to the
  page without filters. When no item passes, the page shows "No work item passes these filters." in place of the
  table.
- **R3.** When the inventory is shown, three counters count the filtered list (BKL-14): "<n> work items" ("1 work
  item"), linking to the page without filters; "<o> open" and "<c> closed", each linking to the page with that state
  as its only filter.
- **R4.** When the inventory has items, it lists them by number in a table (BKL-15, BKL-16): "Item", "#<number>"
  linking to its web address; "Title", as text (markup in a title is shown, never interpreted); "State", "open" or
  "closed"; "Milestone"; "Assignees" and "Labels", each separated by ", "; "Completeness" (R5); "Updated", the day of
  the last update.
- **R5.** When the page shows an item, its completeness counts one point for each of what the item has, among what
  the profile can tell (BKL-17, corrected): a workflow state of the profile, compared without case; a theme, a label
  that starts with the theme prefix of the profile; a milestone; an assignee. The state counts only when the profile
  has a `dependencies` object, the theme only when that object has `themes`. The cell says "<points>/<possible>",
  followed by ": no <what is missing>, …" when points are missing, in the order state, theme, milestone, assignee.
  A line above the table says what the score counts.
- **R6.** When the filtered list has open items, a folded panel "Backlog hygiene" counts, among them (BKL-09): the
  items without milestone, without assignee, without label, and the stale ones, not updated for 30 days or more
  today, the day of the machine. Under the counts it lists the stale items by number, "#<number>" linked, the title
  and "last updated on <day>", the first 20, then "+ <h> more." when some are left out. An item whose update day is
  unknown is not stale.

#### The export

- **R7.** When `GET /work-items.csv` is requested, with the filters of R2, HERMES answers 200 with the filtered
  list as the file `work-items.csv` (BKL-11, BKL-45): `text/csv` in UTF-8 starting with a byte-order mark, fields
  separated by ";", lines ended by CR LF, a field quoted when it holds ";", a quote, a line break or a space at an
  end, its quotes doubled. The first line names the columns: `number`, `title`, `state`, `labels`, `milestone`,
  `milestone_due`, `assignees`, `author`, `created`, `closed`, `updated`, `weight`, `blocked_by_work_items`,
  `blocked_by_requests`, `link`. Labels and assignees are separated by a space; the weight is empty when the item
  has none; the two blocker columns give the numbers declared in the item's blocked-by section (`dependencies.md`
  R1), lifted requests left out, separated by a space, and are empty when the profile has no `dependencies` object.
  A text field that starts with "=", "+", "-" or "@" is preceded by an apostrophe, so that a spreadsheet does not
  run it as a formula. The page links to the export with its current filters.

### Business rules and data

- **Work item**: as cached (`storage.md` R13), with every field the connector reads (`providers.md` R1).
- **Filters**: the three query parameters of R2. The same parameters filter the page and the export.
- **Completeness**: a pair, points and possible points, with what is missing. The workflow states and the theme
  prefix are those of the profile's `dependencies` object (`dependencies.md` R25, `work-queues.md` R20).
- **Stale**: an open item whose last update day is 30 days or more before today. The window and the size of the list
  (20) are constants until the settings slice makes them settings.

### Errors and edge cases

- An empty cache: the message of R1, with the refresh line; no filter form, no counters, no export link.
- A filter value that no cached item carries (a milestone renamed since): no item passes; the active filter is shown
  and can be removed (R2).
- An item without web address, or with an address that is not `http` or `https`: its number is plain text.
- A title, a label, a milestone or an assignee with markup: shown as text. In the export, with a separator, a quote
  or a line break: quoted (R7).
- An item that carries several workflow states earns one point (R5).
- A refresh that fails: the notice of `work-queues.md` R25; the inventory shows the cache as it was.

### Non-functional requirements

- **Security.** The page and the export only read the cache. Values that come from the tracker are escaped in the
  page, and neutralised in the export when a spreadsheet would run them (R7). The requests are subject to
  `skeleton.md` R21, and the refresh form to `work-queues.md` R34.
- **Performance.** The page is not paginated: 10,000 cached items are filtered and listed in one answer.
- **Accessibility.** Plain HTML with `lang`, a caption on each table, header cells with `scope="col"`, a label on
  each filter list; the completeness is text, not a colour or a drawing.

### Success criteria

- R1: the demo items from the cache with the header, nothing read from the tracker; the empty cache
  (`BacklogPageTest.kt::showsTheCachedWorkItems`).
- R2: each filter, their combination, the ignored values, the lists of the form, the active filters and their links,
  no item passing (`BacklogTest.kt::filtersTheBacklog`, `BacklogPageTest.kt::filtersByTheAddress`).
- R3: the counters of a filtered list and their links (`BacklogPageTest.kt::countsTheFilteredList`).
- R4: the columns of a row, the order, an item without web address, markup in a title
  (`BacklogPageTest.kt::listsEachWorkItemInARow`).
- R5: each point, several states, a profile without `dependencies` and one without themes
  (`BacklogTest.kt::scoresCompleteness`); the cell and the line above the table
  (`BacklogPageTest.kt::listsEachWorkItemInARow`).
- R6: the four counts, the 30-day limit on both sides, closed items left out, the list cut at its size
  (`BacklogTest.kt::measuresHygiene`); the panel on the page, on the filtered list
  (`BacklogPageTest.kt::showsTheHygieneOfTheOpenItems`).
- R7: the header line, each column, the quoting, the neutralised formula, the blockers
  (`BacklogTest.kt::writesTheCsv`); the answer's type, name and byte-order mark, the filters, the link of the page
  (`BacklogPageTest.kt::exportsTheFilteredListAsCsv`).
- **A1.** The owner opens the export of the demo in the spreadsheet they use and checks the columns, the accents and
  the dates.

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part or the slice named here.

- **The edits**: the edit panel and its rules (BKL-03, BKL-04, BKL-21, BKL-22, BKL-23, BKL-24, BKL-25, BKL-26,
  BKL-27, BKL-28), the bulk bar (BKL-05, BKL-29, BKL-30), the milestones (BKL-06, BKL-31, BKL-32, BKL-33) and the
  theme labels (BKL-07, BKL-34, BKL-35, BKL-36): the next parts of this slice, each with its issue.
- **The type of an item**, "tracked request" or "development": its badge and the split rate (the rest of BKL-01),
  its filter (the rest of BKL-12), its counters (the rest of BKL-14) and its column of the export (the rest of
  BKL-45) need the links between requests and work items: the slice "Redmine connector, links and sync".
- **The hierarchy and the last comment** (the rest of BKL-15, BKL-19) need the hierarchy read of PRV-21: a later
  part of this slice.
- **The questions of the steering page** (BKL-02) and the freshness of the history in the header (the rest of
  BKL-18): the slice "Forecasting, roadmap, weekly report".
- **The workflow states as settings** (BKL-10, BKL-44) and the display of the blocked label as a state (BKL-43):
  with the edit panel, which shows and changes the state. The states themselves are already in the profile.
- **Rights** (BKL-20), and the hygiene window and list size as settings (the rest of BKL-09): the slice "Settings,
  secrets, roles, sharing, history".
- **The label migration** (BKL-08, BKL-37, BKL-38, BKL-39, BKL-40, BKL-41, BKL-42): deferred to after the cutover (`docs/inventory/backlog.md`,
  "Decisions").

## 2. Technical solution

### Design

- **`core`** (commonMain, `backlog/Backlog.kt`), pure functions: `BacklogFilter` and `filterBacklog` (R2);
  `Completeness` and `completeness` (R5); `Hygiene` and `backlogHygiene` (R6), which counts days with the planner's
  `epochDay`; `backlogCsv` (R7), which reads the blockers with `declaredBlockers` (`dependencies.md` R1).
- **`app`** (jvmMain): `BacklogPage.kt` holds `GET /`, `GET /work-items`, `GET /work-items.csv` and the answer to
  any other path (`skeleton.md` R11), and renders the page with kotlinx.html, its texts from the catalogue
  (`work-queues.md` R35). `RefreshRoute.kt` holds what the two pages share: `POST /refresh`, the notice shown once,
  the refresh line and the check of `work-queues.md` R34.

### Data model and migrations

None: the page reads the cache of `storage.md` R13.

### Interfaces

| Route | Answer |
|---|---|
| `GET /work-items[?state=&milestone=&label=]` | 200, the inventory (R1 to R6). |
| `GET /work-items.csv[?state=&milestone=&label=]` | 200, the export (R7). |

```kotlin
data class BacklogFilter(val state: WorkItemState? = null, val milestone: String? = null, val label: String? = null)
fun filterBacklog(items: List<WorkItem>, filter: BacklogFilter): List<WorkItem>

data class Completeness(val points: Int, val possible: Int, val missing: List<String>)
fun completeness(item: WorkItem, dependencies: DependencySettings?): Completeness

data class Hygiene(val noMilestone: Int, val noAssignee: Int, val noLabel: Int, val staleCount: Int, val stale: List<WorkItem>)
fun backlogHygiene(items: List<WorkItem>, today: String, staleDays: Int = 30, top: Int = 20): Hygiene

fun backlogCsv(items: List<WorkItem>, dependencies: DependencySettings?, workItemLink: Regex): String
```

`Completeness.missing` holds the names "state", "theme", "milestone" and "assignee", which the page reads in the
catalogue.

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 to R4 | `BacklogPage.kt`, `Backlog.kt` (`filterBacklog`), `RefreshRoute.kt` | `BacklogPageTest.kt`, `BacklogTest.kt` |
| R5 | `Backlog.kt` (`completeness`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R6 | `Backlog.kt` (`backlogHygiene`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |
| R7 | `Backlog.kt` (`backlogCsv`), `BacklogPage.kt` | `BacklogTest.kt`, `BacklogPageTest.kt` |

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
- **A counter links to its own filter only** (2026-12-19, #90), as in the reference: it counts the filtered list,
  and a click on "open" leaves the other filters. Kept as observed.

### Open questions

None.

### Impacts on existing specs

- `skeleton.md`: R11 keeps the redirect of `GET /` and the answer to unknown paths, and names this spec for the
  page; R12 moves here (R1); R13 is withdrawn; the page's tests move to `BacklogPageTest.kt`.
- `work-queues.md`: R25 redirects to the page the refresh was asked from, and § Design names `RefreshRoute.kt`.
- `build.md` and the workflows: unchanged, the page still holds "12 work items" for the demo.
- `traceability.md`: the example of a test that cites `skeleton.md` R13 names a test that exists.
