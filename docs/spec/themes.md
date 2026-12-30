# Themes

_Role: the themes of a project: the tree of the theme labels the work items bear, the figures and the weighted
progress of each theme, the open work items without theme, and the report of one theme, with the list of its open
work items in the order to handle them, to copy into an answer; and the theme labels created, renamed and deleted
in the tracker. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/themes/Themes.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ThemesPage.kt`. Tests: `ThemesTest.kt`, `ThemesPageTest.kt`,
`ConformanceReplayTest.kt`._

Status: the overview and the report of a theme implemented on 2026-12-19 (#137), the writes of the theme labels and
the themes without work item on 2026-12-19 (#138); the figures of the two pages, the states in chips and the folded
form of a new theme (#204) on 2026-12-24. The dot of a theme (#244), fewer columns and the menu of a row (R4, R11
as rewritten, #245) implemented on 2026-12-25. The link to the setting that lacks and the pages of a profile without
workflow states (parts of R2, R4, R8 and R9, #349) implemented on 2026-12-27. The subjects of the product in
these pages (`product.md` R27, R43, R64, R65) on 2026-12-29 (#258). Tickets: #17, #137, #138, #204, #244, #245, #258,
#349.

## 1. Business need

### Problem and goal

A product is discussed by theme: a feature area, a customer subject, a technical stream. The people who ask about a
theme want one answer: where it stands, what is left, in which order, what holds it. A tracker gives a list of
labelled items, not that answer. HERMES reads the theme labels of the cached work items, shows every theme with its
progress, and writes for one theme the answer to send: its figures and its open work items in the order they should
be handled. The reference is the themes pages of the Python HERMES, inventoried in `docs/inventory/themes.md`.

### Users and roles

- **The product owner**, who follows the themes, finds the work items that have none, copies the report of a
  theme into a mail or a message, and creates, renames and deletes the theme labels. These writes are locked by
  role as every write to the delivery tracker (`providers.md` R14, `roles-permissions.md` R10).

### Requirements

#### The themes and their figures

- **R1.** When HERMES lists the themes of a project, it takes every theme label that a cached work item bears, open
  or closed: a label that starts with the prefix of the profile, the rest being the name of the theme, whose levels
  the separator of the profile divides (`dependencies.md` R16). A label whose rest starts with the separator belongs
  to another family and is no theme, so an item that bears only such labels has no theme (SUB-05). The themes come
  by name; each has its short name, the last level, its depth, 0 for a first level, and its parent, the name
  without its last level. A theme has children when another theme, among those listed or those known besides,
  starts with its name and the separator (SUB-10). A work item counts in every theme it bears, once in each.
- **R2.** When HERMES gives the figures of a theme, it counts its work items, the closed ones, the open ones, and
  among the open ones the must-have and the optional ones (`work-queues.md` R20); the closed share, a whole
  percent; and the weighted progress, the mean of the way each item went, a whole percent: 1 for a closed item, for
  an open one the rank of its workflow state, from 1, over the number of workflow states plus 1, and 0 for an open
  item without workflow state or in the blocked state of the profile (SUB-09). It counts apart the open items
  without state, those that have no workflow state and do not bear the blocked label (SUB-08, SUB-15): none when the
  profile names no workflow state, or takes such an item for one that is ready (`product.md` R14), since it then lacks
  nothing that the profile asks for. A work item closed
  without being done (`product.md` R12) is in no figure of a theme, nor in its closed work items (R6); a theme borne by
  such work items only stays listed, its figures at 0.
- **R3.** When HERMES tells the open work items of a theme by state, it gives, in the order of the workflow, each
  state that some of them are in, with their count and whether the state is near-final (SUB-08, SUB-16).

#### The overview

- **R4.** When `GET /themes` is requested, HERMES answers the page "Themes · HERMES", read from the cache: the
  navigation (`application-theme.md` R4), the line under the title, which names the project and ends with the refresh
  line (`work-queues.md` R25, `application-theme.md` R10), then a card of figures (`application-theme.md` R11):
  "themes", those of R1 (SUB-07); "themes without work item", those of R10, "–" when the labels could not be read; and
  "open work items without theme", those of R5. Then comes a table with one row per theme, in the order of R1, a row a
  step further to the right for each level of depth (SUB-10), in five columns: its short name after the dot of its
  colour (`application-theme.md` R22), linked to its report (SUB-26), with its full label under it, in the monospace;
  its progress as a bar with "<p> %" beside it and, under them, "<c> of <n> closed (<s> %)", its closed work items
  among all of them and their share; "Open", the count of its open items with, under it, "<m> must-have" and "<k>
  optional", each only when it is not zero; "By state", its open items by state, each state in a quiet tag of its value alone (`application-theme.md` R21) with its count,
  a near-final state followed by the chip "development done", in green, then "<n> without state" in a chip with an
  outline when some have none (`application-theme.md` R8); and the menu of R11 (SUB-01, SUB-08). The table has no
  column for the count of all the work items, of the closed, of the must-have, of the optional ones or of those
  without state: each stands with the value it goes with; nor has it the column "By state" when the profile names no
  workflow state. When no cached work item bears a theme, the page says "No
  work item of the cache bears a theme." and has no table. First comes the block of the insights about the themes that rise or take longer (`insights.md` R3). Above
  the table, the page shows the panel of the dependencies, with the order to treat the themes in (`dependencies.md` R37, R38). When the profile has no
  `dependencies.themes`, the page says "The profile <name> names no theme labels: `dependencies.themes` gives their
  prefix and their separator.", followed by the link to the setting (`settings.md` R10), and nothing else under its
  header, as does the page of a theme. In a product of several trackers, the page covers
  them as `product.md` R43 says, the subjects that they share first.
- **R5.** When the page of R4 is shown, HERMES lists under the table, under "Open work items without theme (<n>)",
  every open work item that bears no theme, in the order of the cache: its number, in the monospace and linked to
  the tracker, its title, and the link "Assign a theme" to its edit form on the page of work items (`backlog.md`
  R8), which holds the themes; "Every open work item bears a theme." when there is none (SUB-02).

#### The report of a theme

- **R6.** When HERMES reports a theme, it takes the work items that bear exactly its label, so a theme holds the
  items of its sub-themes only as far as they bear it too, which the dependency run sees to (`dependencies.md`
  R16); it gives the figures of R2 and R3, the open items without state, the number of open items that are
  blocked, those that still wait for a work item or for a request (`dependencies.md` R7), the open items in the
  order of R7 and the closed ones. A theme that no work item bears gives an empty report, not an error (SUB-03,
  SUB-15, SUB-24). A work item of another project blocks as one of this one does (`product.md` R18).
- **R7.** When HERMES orders the open work items of a theme, it computes the order over every open work item of
  the cache, then lists those of the theme: so a blocker outside the theme still gives its place to the items it
  holds. The urgency of an item is its importance, must-have, then none, then optional; then its release, the
  nearest due date first, then the lowest version number (`forecast.md` R7), a release without due date after the
  dated ones and no release last; then its priority, an item without one last. An item takes the strongest urgency
  among its own and those of the open items it unblocks, directly or not (`work-queues.md` R4). At equal urgency
  come first the items that wait for nothing, then those that wait for one level of blockers, and so on; then the
  most advanced workflow state, to finish what is started, an item without state or in the blocked state after
  them and an item in a near-final state last; then the lowest number (SUB-22). The page of a subject of the product
  has this order over several trackers (`product.md` R64).
- **R8.** When `GET /themes/<name>` is requested, the name being the theme without its prefix, HERMES answers the
  page "<label> · HERMES", headed "Theme <label>", with the header of R4 and, beside the title, the links "All
  themes", to the overview, and "Its work items", to the page of work items filtered on the label, where an item is
  edited and several are changed at once (SUB-04, SUB-26). First comes the block of the insights about the work items
  of the theme, and of what HERMES sees of the theme itself (`insights.md` R3). It gives a card of figures (`application-theme.md` R11):
  "progress", "<p> %" with "<c> % closed" (SUB-15); "work items", with "<n> closed"; "open", with "<n> must-have ·
  <n> optional"; and, when there are some, "without state" and "blocked". When the profile names workflow states, it
  gives, under "Progress by state", the states of R3, each in a chip with its count, a near-final one followed by the
  chip "development done", as in R4, then "no state: <n>" in an outlined chip, with the stateless items, each with its
  number, its title and its assignees or "unassigned", or "No open work item." (SUB-16); the list of R9; and under
  "Closed work items (<n>)" each closed item with its number, in the monospace as that of a stateless item, its title
  and its assignees or "unassigned", or "None." (SUB-23). For a theme no work item bears it says "No work item bears
  <label>." and nothing else (SUB-24). In a product of several trackers, the address names the tracker, whose work items
  alone are reported (`product.md` R4, R43), and the link "Its subject in the product" stands beside the others
  (`product.md` R64).
- **R9.** When a theme has open work items, HERMES shows under "Open work items (<n>), in the order to handle
  them" the button "Copy" and the block it copies, as rich text and as plain text, with the script and the
  fallbacks of the page "To do" (`work-queues.md` R33, SUB-19): the title "<label>: <n> work items, <p> % done";
  the bullets "Closed: <n> (<c> %)", "Open: <n>, of which <m> must-have (<must-have milestone of the profile>) and
  <o> optional", the milestone only when the profile names one, "<n> open work items are blocked" and "<n> open
  work items have no state" when there are some, and each state of R3, a near-final one followed by "(development
  done, integration pending)" (SUB-17); then one numbered list of the open items in the order of R7. Each line
  gives the number, linked to the tracker; "[P<priority> · must-have]" or "optional", with what the item has; the
  title; then, separated by " · ", its workflow state, "blocked" when it bears the blocked label, or "no state",
  unless the profile names no workflow state; its release, which leads to its page on screen (`forecast.md` R36), with "(due <day>)" or "(no due date)", or
  "no release"; its
  assignees or "unassigned"; and, when it waits for something, "blocked by" with the work items it still waits for,
  linked, those of other projects after its own (`product.md` R18), and the requests not lifted, linked when the
  profile gives their address (SUB-18, SUB-20, SUB-21). The closed items are not in the block.

#### The theme labels

- **R10.** When the page of R4 is shown, HERMES reads the labels of the tracker and lists after the items of R5,
  under "Themes without work item (<n>)", the theme labels (R1) that no cached work item bears, by name, each with
  the forms of R11; they count among the known themes that give a parent its children (R1). "Every theme of the
  tracker has a work item." when there is none. When the labels cannot be read, the page says "The labels of the
  tracker could not be read: the themes without work item are not listed.", shows the rest, and the failure is
  logged (SUB-11).
- **R11.** When the page of R4 lists a theme, in its table or under R10, it gives it the menu "Edit"
  (`application-theme.md` R13), named "Edit <label>" for who does not see the row, which opens two forms: one with the
  name of the theme, to change, and the button "Rename"; one with a box to tick, "Delete <label> and its sub-themes;
  the work items stay, without them.", and the button "Delete". At its end the page has the folded panel "New theme",
  "its name and its colour" (`application-theme.md` R11), with a form that has the name of the theme, to type after
  the prefix, its colour, `#6699cc` at first, and the button "Create the theme" (BKL-07).
- **R12.** When the form "New theme" is sent (`POST /themes`), HERMES reads the name: the prefix of the theme
  labels is taken off when it was typed, in any case, and each level is trimmed. When a level is empty, it says "A
  theme needs a name, and each of its levels, separated by "<separator>", needs one too." and sends nothing. Else
  it creates the label, the prefix and the name, in the colour sent, or `#6699cc` when that is not `#rrggbb`
  (`providers.md` R27), and says "Created: <label>."; when the tracker refuses, "The tracker refused: <reason>.",
  which is logged. It comes back to the page (303), which shows the sentence once (SUB-12, BKL-34).
- **R13.** When a form "Rename" is sent (`POST /themes/rename`), HERMES reads the new name as in R12 and refuses
  an empty level the same way; when the name is the theme's own, it says "<label> keeps its name." and sends
  nothing. Else it reads the labels of the tracker and renames the label of the theme and those of its
  sub-themes, each keeping what follows the name of the theme, one request each (`providers.md` R27); a label the
  tracker refuses is skipped and logged. When one at least was renamed, it refreshes the cache (`storage.md` R16),
  so that the work items show the new names at once. It says "Renamed: <n> labels of <label>.", followed by "The
  tracker refused: <label>: <reason>." or "<k> writes failed, the first: <label>: <reason>." when some failed, or
  "The tracker has no label <label>." when it has neither the theme nor a sub-theme, and comes back to the page
  (SUB-13, BKL-35). What a person said of the subject of a label renamed follows it (`product.md` R65).
- **R14.** When a form "Delete" is sent (`POST /themes/delete`), HERMES deletes nothing unless its box is ticked,
  and says "Tick the box to delete <label>."; ticked, it deletes the label of the theme and those of its
  sub-themes as R13 renames them, refreshes the cache, and says "Deleted: <n> labels of <label>." with the same
  sentences for what failed. No work item is deleted: each stays, without the labels (SUB-14, BKL-36). While the dry
  run is on, the forms of R12 to R14 send nothing, do not refresh the cache, and name the labels that would be created,
  renamed or deleted (`dry-run.md` R13). The three forms answer 403 to a form of another site (`work-queues.md` R34), and 404 when the profile names no theme
  labels or a form names no theme. In a product of several trackers, the address of each names the tracker, whose labels
  alone are written (`product.md` R4).

### Business rules and data

- **Theme label.** `<prefix><level><separator><level>…`, the prefix and the separator being those of
  `dependencies.themes` in the profile. The name of a theme is the label without the prefix.
- **Weight of an item** (R2): closed 1; open in the state of rank r, from 1, among n workflow states: r / (n + 1);
  open without state or in the blocked state: 0. Progress = round(100 × sum of the weights / items), a half going
  to the even number; a theme without item has 0.
- **Priority of an item without one**: after every level of the scale.
- **Importance**: the must-have and optional labels of `workQueues.importance`; a profile without `workQueues`
  gives none to any item.
- **Blocked.** An open item is counted blocked when it waits for an open work item that is not in a near-final
  state, for a work item the cache does not hold, or for a request its section does not mark lifted.

### Errors and edge cases

- **A profile without `dependencies` or without `dependencies.themes`**: both pages say that the profile names no
  theme labels (R4).
- **An unknown theme**: an empty report (R8); the address is not an error.
- **A name with a character an address reserves**: the overview encodes it in the link; the report reads it
  decoded.
- **A work item that bears a theme twice** counts once in it.
- **A cycle of blockers**: every item keeps its own urgency and a finite depth (`work-queues.md` R4).
- **A blocker the cache does not hold** is listed in "blocked by" with the address the profile gives for a work
  item, and counts as open.
- **An empty cache**: no theme, no item without theme.

### Non-functional requirements

- **Writes.** The report of a theme reads only. The overview reads the labels of the tracker at each display, one
  request per 100 labels, and its three forms are the only writes of the domain: labels, never work items.
- **Accessibility.** The progress is a `progress` element labelled "Progress", followed by its figures in text; a
  near-final state is told in words.
- **Security.** Titles and labels are escaped; only a web address becomes a link (`work-queues.md` R27).
- **Purity.** The functions of the core read neither the clock nor the store.
- **Parity.** The fixtures `themesOverview`, `orphanItems` and `themeReport` of `conformance/fixtures/themes/` are
  replayed (the replay of `conformance.md`).

### Success criteria

- R1: the names, short names, depths and parents, a parent by a known theme, the open items by importance then
  priority, no theme without label, another separator, a theme borne twice
  (`ThemesTest.kt::placesTheThemesInTheirTree`).
- R2: the counts, the closed share and the progress of a theme with a closed item, three states, a stateless and a
  blocked item, of a theme wholly closed, and without workflow states (`ThemesTest.kt::weighsTheProgressOfATheme`).
- R3: the states in workflow order, only those that have items, the near-final one marked
  (`ThemesTest.kt::countsTheOpenItemsByState`).
- R4: the title, the navigation, the header, the three figures, the five columns of each row with what stands under
  the bar and under the count of the open items, a zero left out, the states in their chips, the step of a sub-theme,
  the link of a report, a cache without theme, one theme, a profile without theme labels on both pages
  (`ThemesPageTest.kt::showsTheOverviewOfTheThemes`); a profile without workflow states
  (`ThemesPageTest.kt::asksForNoStateThatTheProfileDoesNotName`).
- R5: the open items without theme and none (`ThemesTest.kt::findsTheItemsWithoutTheme`); the list with its two
  links, its place under the table, a label of another family, and the sentence without any
  (`ThemesPageTest.kt::listsTheItemsWithoutTheme`).
- R6: the items of a theme and of a sub-theme, the stateless items, what an item still waits for, the blocked
  count with a request, an unknown theme (`ThemesTest.kt::reportsOneTheme`).
- R7: each key of the order in turn, a blocker inside and outside the theme, the states, a cycle
  (`ThemesTest.kt::ordersTheOpenItemsOfATheme`).
- R8: the title, the links beside it, the figures with and without stateless and blocked items, the progress by
  state in its chips, the closed items, a sub-theme, an unknown theme, a theme without open item
  (`ThemesPageTest.kt::showsTheReportOfATheme`); no progress by state without workflow states
  (`ThemesPageTest.kt::asksForNoStateThatTheProfileDoesNotName`).
- R9: the button, the block, its title, its bullets, each part of a line, a request and a work item waited for
  (`ThemesPageTest.kt::showsTheListToCopy`); a line of a profile without workflow states
  (`ThemesPageTest.kt::asksForNoStateThatTheProfileDoesNotName`).
- R10: no theme without work item, two of them sorted with their forms, a label of another family left out, a parent
  that gains a child, their figure, their place on the page, and a tracker that fails
  (`ThemesPageTest.kt::listsTheThemesWithoutWorkItem`).
- R11: the three forms and their fields, one menu per theme with its label, the folded panel of a new theme at
  the end of the page (`ThemesPageTest.kt::showsTheFormsOfTheThemes`); a menu opened in each row changes neither
  the height of its row nor the width of the page (`tools/layout_check.mjs`).
- R12: the label and the colour sent, the prefix typed, a colour that is none, each kind of empty level, a refusal
  of the tracker, a form of another site (`ThemesPageTest.kt::createsATheme`).
- R13: the two requests, the cache after them, an unchanged name, an empty level, an unknown theme, a name taken,
  a form of another site, a form without theme (`ThemesPageTest.kt::renamesAThemeAndItsSubThemes`).
- R14: the box not ticked, the two requests, the work items kept and the cache after them, a theme already
  deleted, a form of another site, a profile without theme labels
  (`ThemesPageTest.kt::deletesAThemeAndItsSubThemes`).
- R1 to R3, R5 to R7: the fixtures `themesOverview`, `orphanItems` and `themeReport`, replayed (the replay of
  `conformance.md`).

### Out of scope / deferred

- **Hiding and showing the descendants of a theme** (the rest of SUB-10): the tree is shown whole; a project has a
  few dozen themes.
- **The banner of the labels to migrate** (SUB-06): deferred with the label migration
  (`docs/inventory/themes.md` § Decisions).
- **The shared, read-only pages of the themes** (SUB-25): `exports-and-sharing.md` R11.
- **The edit panel and the bulk bar inside the report** (the rest of SUB-04), and **the table of the open items
  with its badges** (the rest of SUB-20 and SUB-21, a lifted blocker struck through): the report has one list,
  R9, and links the page of work items filtered on the theme, with every state (`backlog.md` R2), which edits
  (§ Decisions).
- **The colours of the states and of the importance** (a part of SUB-20): the list is made to be copied, and a
  copy keeps no stylesheet (`application-theme.md`, § Decisions).

## 2. Technical solution

### Design

- `Themes.kt` (core, common) works on the `PlanItem` of the work queues, which already carries the themes, the
  importance, the priority, the state and the blockers of an item as the profile reads them. `themesOverview`
  groups by theme and builds the rows (R1 to R3); `itemsWithoutTheme` (R5); `themeReport` filters one theme and
  orders its open items (R6, R7). The order reuses the graph of the planner, `Ordering` of `WorkQueues.kt`, for
  what each item unblocks, its depth and what it still waits for, and applies its own urgency. That order,
  `processingOrder`, is also the one of the plan by release (`work-queues.md` R36), which calls it.
- `PlanItem` gains `release` and `releaseDue`, filled by `planItems` from the milestone of the work item.
- `ThemesPage.kt` (app): `themesPages` serves the two routes from the cache, a `Themes` for each tracker of the
  product; the copy button reuses `to-do.js` through the same identifiers. `ToDoView.kt`: `pagesNav` gains "Themes".
  `Main.kt` installs the pages.
- The three `POST` routes, `writeRoutes` for each tracker, call the label writes of the connector (`providers.md` R27):
  `themeName` reads a name from a form; `writeFamily` lists the labels of the tracker, applies one write to the
  theme and to each sub-theme, refreshes the cache with `refreshCache` of `Store.kt`, and sets the notice.

### Data model and migrations

None.

### Interfaces

| Interface | Input | Output |
|-----------|-------|--------|
| `GET /themes` | none | the overview (R4, R5) |
| `GET /themes/<name>` | the name of a theme without its prefix, encoded | the report (R8, R9) |
| `POST /themes` | `name`, `color` | 303 to `/themes` (R12) |
| `POST /themes/rename` | `theme`, the name without prefix; `name`, the new one | 303 to `/themes` (R13) |
| `POST /themes/delete` | `theme`; `confirm`, "yes" | 303 to `/themes` (R14) |
| `themesOverview` | `items: List<PlanItem>`, `rules: ThemeRules`, `known: Collection<String> = emptyList()` | `List<ThemeRow>`: `name`, `shortName`, `depth`, `parent`, `hasChildren`, `figures`, `withoutState`, `openItems`, `closedItems` |
| `itemsWithoutTheme` | `items` | the open `PlanItem`s without theme |
| `themeReport` | `items`, `theme`, `rules` | `ThemeReport`: `name`, `figures`, `withoutState`, `blockedCount`, `openItems`, `closedItems`, `openBlockers` |
| `ThemeRules` | `separator`, `workflowStates`, `nearFinalStates`, `blockedLabel` | what the themes read of a profile |
| `ThemeFigures` | | `total`, `open`, `closed`, `mustHave`, `optional`, `progress`, `closedPercent`, `byState: List<StateCount(state, count, nearFinal)>` |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R3 | `Themes.kt` (`themesOverview`) | `ThemesTest.kt`, `ConformanceReplayTest.kt` |
| R4, R5 | `ThemesPage.kt`, `Themes.kt` (`itemsWithoutTheme`) | `ThemesPageTest.kt`, `ThemesTest.kt`, `ConformanceReplayTest.kt` |
| R6, R7 | `Themes.kt` (`themeReport`), `WorkQueues.kt` (`Ordering`) | `ThemesTest.kt`, `ConformanceReplayTest.kt` |
| R8, R9 | `ThemesPage.kt` | `ThemesPageTest.kt` |
| R10 to R14 | `ThemesPage.kt` (`themeName`, `writeFamily`), `DeliveryTracker.kt` | `ThemesPageTest.kt` |

### Decisions and pitfalls

- **Five columns for ten, and a menu for the forms of a row** (2026-12-25, #245, asked to the owner with the
  approval): the counts of all, closed, open, must-have, optional and stateless items were six columns of small
  numbers around one bar, and the row folded at every width. Each count now stands under the value it explains.
  The two forms opened in the row and made it as tall as they were: they are the menu of a row
  (`application-theme.md` R13). Rejected: dropping the full label under the name, as the audit proposed: it is the
  one place that shows what the tracker calls the theme.
- **The figures of a theme are a card, and its bar is gone from its report** (2026-12-24, #204): the report gave one
  line of seven counts and a bar. It now gives three figures, each with what details it (the progress with the share
  closed, the work items with the closed ones, the open ones with the must-have and the optional), and two more only
  when there is something to say, the stateless and the blocked. The bar stays in the table of the overview, where
  it compares the themes; on a report it repeated the figure beside it, as on the dashboard of a version
  (`forecast.md` R17).
- **A state is a chip, and "development done" a second one** (2026-12-24, #204): the overview wrote "<state>: <n>
  (development done)" in a sentence. The word that matters, that the development of these items is done, is now a
  green chip after the state it qualifies, and "no state" an outlined one (`application-theme.md` R8). The block
  that is copied keeps its sentences (R9): it is read in a mail, without the stylesheet.
- **The open work items without theme come before the themes without work item, and the form last** (2026-12-24,
  #204): an item without theme is work to do, a theme without item rarely is, and a theme is created a few times in
  the life of a project. The form of a new theme is folded at the end, as that of a new milestone (`backlog.md`
  R15).
- **A blocked item is never without state** (2026-12-19, #137): the overview of the reference counts it so, its
  report does not. The owner ruled that reference defects are fixed (`docs/inventory/themes.md` § Decisions): both
  count the same, and the fixture keeps blocked items out of its overview cases.
- **An item in the blocked state counts 0 in the progress** (2026-12-19, #137): the reference weighs every state
  by its rank, and a profile may list the blocked label among its states, as the example profile does, last. Its
  rank says nothing of the way done; a blocked item weighs as one without state, the prudent reading.
- **An item that waits for a request is blocked** (2026-12-19, #137): the report of the reference counts only the
  items that wait for a work item, while its own dependency engine counts both. One rule: `dependencies.md` R7.
- **One list, not a list and a table** (2026-12-19, #137): the reference shows the open items twice, in the block
  to copy and in a table with edit panels. The line of R9 carries every datum of the table; editing lives on the
  page of work items, one link away, filtered on the theme.
- **The order of a theme is not the order of the queues** (2026-12-19, #137): the queues rank by due date and by
  step (`work-queues.md` R5, R7); the report of a theme ranks by release, which is what its readers plan by. The
  two share the graph of the blockers, not the urgency. The fixture `themeReport` pins it.
- **A refresh after a write, not a rewrite of the cache** (2026-12-19, #138): the reference rewrites the labels of
  its cached items by hand after a rename or a deletion. The tracker has already done it on its side; reading it
  again is the one way the cache cannot drift, and it is what the milestone writes do (`backlog.md` R16).
- **What failed is said** (2026-12-19, #138): the reference logs a label it could not rename or delete and
  returns to the page without a word. The notice counts what was written and gives the first refusal.
- **The name is typed without the prefix** (2026-12-19, #138): the reference's form refuses a name that does not
  start with it. The page says the prefix before the field and takes it off when it is typed anyway.
- **The box to tick replaces the confirmation prompt** (2026-12-19, #138): the pages have no script but the copy;
  a required box, with the sentence that says what is deleted and what stays, asks the same question.
- **The themes without work item are read at each display** (2026-12-19, #138), as the reference does: they exist
  in the tracker only, and a page that could not list a theme just created would hide it. A tracker out of reach
  costs the page that list, not the rest.
- **Pitfall: a group label cannot be renamed or deleted from a project**: the tracker refuses, and R13 and R14 say
  so; nothing is retried at the group.
- **No refresh button on these pages** (2026-12-19, #137): they say when the cache was refreshed; the pages that
  steer the work refresh it.
- **Pitfall: `PlanItem.themes` has no prefix**, and `planItems` has already left out the labels of another family
  written with the same prefix: `Themes.kt` never reads a label.
- **Pitfall: the copy script wires `copy-plan` and `plan-copy`**, the identifiers of the page "To do": the report
  of a theme uses the same two so that one script serves both pages.

### Open questions

None.
