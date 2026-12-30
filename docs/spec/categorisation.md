# Categorisation

_Role: the categorisation of the open work items: the criteria that a profile asks of each of them, the rule that
says when one is missing, the view that counts and lists what is left to categorise, and the page that shows it
and fixes one work item at a time. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/categorisation/Categorisation.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/CategorisationPage.kt`, and the `categorisation` keys of
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/profile/Profile.kt`. Tests: `CategorisationTest.kt`,
`CategorisationPageTest.kt`, `ProfileTest.kt`, and the replay of `conformance.md`._

Status: implemented on 2026-12-19 (#119); the author reminders of WALL-E, which read the same criteria, are in
`ci-robot.md` (#120); the figures of the page, its choices on one line and the chips of its table (#204) on
2026-12-24; the link to the setting that lacks (#349) and the column of a tracker only read (#353), parts of R10,
on 2026-12-27; the values suggested for what a row lacks, parts of R10 and R11, on 2026-12-30 (#222), whose rules are in
`machine-learning.md` § The suggested values. Tickets: #14, #119, #204, #222, #349, #353.

## 1. Business need

### Problem and goal

A work item is steered through its labels: a priority, a theme, a state. An item that lacks one of them is invisible
to the queues, the forecasts and the reports that read it. The person who steers the backlog needs to see, at a
glance, which open items miss which label, and to give it without opening each item in the tracker.

### Users and roles

The person who steers the delivery project, on their own machine. Once an administrator exists, reading the page and
fixing a row each need their right (`roles-permissions.md` R10).

### Requirements

#### The criteria

- **R1.** When a profile holds the `categorisation` object, HERMES reads its criteria, each written
  "<name>=<prefix>": the name, shown on the page, and the label prefix, which ends with a colon. A prefix that ends
  with two colons is *exclusive*, one value at most per work item; any other takes several values (TRI-02). A
  criterion without name, without prefix or whose prefix does not end with a colon, and two criteria with the same
  prefix, make the profile invalid, the second as "categorisation.criteria: two criteria share the prefix <prefix>"
  (TRI-16). In place of a prefix, a criterion may list two labels or more, separated by commas, for a tracker whose
  labels have no prefix (`product.md` R16): "Type=bug, enhancement". It takes several values.
- **R2.** When HERMES looks for the values of a criterion on a work item, a label is one when it starts with the
  prefix and, for a prefix that is not exclusive, what follows the prefix does not start with a colon: "team::a",
  the exclusive form of the same family, is not a value of "team:" (TRI-08). For a listed criterion, a value is a label
  of its list, whatever the case. A criterion is *missing* on a work item
  that has no value for it.
- **R3.** When the profile names the theme labels (`dependencies.themes`) and `categorisation.preciseThemes` is
  not `false`, a theme of a work item is *to specify* when a label of the project is one of its sub-themes, the
  theme followed by the separator, and the item carries none of its sub-themes; the criterion whose prefix is the
  themes' is then missing on that item, with its values kept (TRI-09).
  The prefix of the themes and that of their criterion are compared without the space at the end of the former.

#### The view

- **R4.** When HERMES builds the view, it takes the open work items of the cache, and with a window of `days`
  days, from 1 to 365, those created on or after the day that many days before today, an item without creation
  date being left out; 0 is no window (TRI-01, TRI-11). Each row holds the work item, its values for each
  criterion in the order of its labels, the criteria missing, its themes to specify, and its score, the number of
  criteria that are not missing (TRI-12).
- **R5.** When HERMES counts the view, it counts the rows of the window, before any filter: all of them, the
  complete ones, which miss no criterion, the others, the rows that miss each criterion, and the percentage of
  complete rows, rounded to the nearest whole number, a half to the even one, 100 without any row (TRI-10).
- **R6.** When the view is filtered, `missing` keeps the rows that miss the criterion of that rank, from 0, a rank
  that is not one of the criteria filtering nothing; complete rows are left out unless `complete` asks for them.
  The rows go from the most recently created to the oldest, an item without creation date last; with the order
  "least filled", the rows that miss the most criteria come first, the others keeping that order (TRI-11).
- **R7.** When the view offers values for a criterion, they are the labels of every cached work item, open or
  closed, that are values of it (R2), in alphabetical order (TRI-13).
- **R8.** When labels are wanted on a work item, HERMES plans the labels to add, those the item lacks, once each,
  and the labels to remove: for each wanted label, the labels of the item that share its *scope*, itself apart. The
  scope of a label is the longest of the given prefixes that starts it, else the label up to its last double colon,
  included, else nothing, and a label without scope removes none (TRI-14). A theme to add brings, in the same change, the
  parents that the item lacks, as in the edit form (`backlog.md` R9), and none of its parents is removed.
- **R9.** When the profile names workflow states (`dependencies.workflowStates`) that share a prefix ending with a
  double colon, HERMES lists the labels under that prefix, whatever the case, that cached work items carry and
  that are neither a workflow state, whatever the case, nor the blocked label, each with the number of items that
  carry it, the most carried first, then by name (TRI-06).

#### The page

- **R10.** When `GET /categorisation` is requested, HERMES answers the page "Categorise · HERMES": the navigation
  (`application-theme.md` R4), the title with the project line, the notice of the last change, shown once, then the view
  of the cache (R4 to R7). In a product of several trackers, it covers them as `product.md` R43 says. A card of figures
  (`application-theme.md` R11) counts the window, before the filters: "open work items complete", the percentage of R5,
  with "<c> of <t>"; "to complete", the work items that are not; and one figure per criterion, "<name> to complete",
  those that lack it (TRI-04). The choices stand on one line (`application-theme.md` R12), a form that asks the page
  again: a segmented row "Missing", "All" then one segment per
  criterion, each with the count of its figure, a segment sending its criterion with the rest of the form; "Created in
  the last", a list of "all", "7 days", "14 days" and "30 days", and of the window of the address when it is another
  one; "Order", a list of "most recent first" and "least filled first"; the box "Show the complete ones"; and "Filter",
  which keeps the criterion of the row. Then the table of the rows: the work item, "#<number>" in the monospace, linked
  to its address and followed by its title; its author, "unknown" without one; the day it was created, in the monospace;
  its score, "<s>/<n>" in a chip, outlined while a criterion is missing (TRI-12); and "Fix", called "Missing" when
  HERMES writes to the tracker of no row (`product.md` R7), one cell that holds every
  criterion under its name, with the values the item has, each in a chip, "missing" in an outlined chip without any, "to
  specify" in an outlined chip after a theme that is (R3), and the list of R11, then "Save", the button of R11, on a row
  that has a list. The criteria share one cell so that the table folds (`application-theme.md` R16): a column that holds
  a field cannot. The address reads `days` (0 by default, kept between 0 and 365), `missing`, `complete` (any non-empty
  value) and `sort` ("least", anything else being the most recent first). Without a row the page says "Nothing to
  categorise."; under the table it names the criteria that no label of the project fills yet, "No label yet under:
  <prefix>, …" (TRI-13), and the state labels of R9, "State labels that the workflow of the profile does not name:
  <label> (<n>), …" (TRI-06). When the profile has no `categorisation` object, the page says "The profile has no
  categorisation criteria.", followed by the link to the setting (`settings.md` R10), and nothing else (TRI-18).
  A profile whose list of criteria is empty, which the page of the labels may leave, is shown as one without criteria.
  With learning on, HERMES suggests a value for a criterion that a row lacks, between its chips and its list, says over the table how
  many it suggests, with the link to the page that answers them value by value, and under the table where they come from
  (`machine-learning.md` R29 and § The suggested values); with learning off, the page is what this requirement says. With learning on or off, a row whose work item has the
  title of an older one says "Same title as #<n>" under it, with what a person may answer (`machine-learning.md` R30).
- **R11.** When `POST /categorisation/<number>` is requested for an open work item of the cache, HERMES takes the
  labels the form gives, one list per criterion on the row, which offers the values of R7 that the item lacks
  after "no change" for an exclusive criterion and "add none" for another, a criterion with nothing to offer
  having no list; it keeps those that are values of a criterion (R2), plans the change of R8 with the prefixes of the exclusive
  criteria, so that an exclusive criterion replaces its value and another one gains one (TRI-05). "Apply", beside a suggested value, sends the same form
  with that value (`suggested`), taken in place of what the list of its criterion says, and only while the work item has no value for it.
  HERMES sends the change to the
  delivery tracker, keeps the answer in the cache, and says "Work item #<number> categorised.", or "Nothing to
  change on work item #<number>." when the plan is empty, without writing. A write that fails says "Work item
  #<number> not changed: <error>", also written on the standard error after "categorise: ". While the dry run is on,
  nothing is sent and the sentence says what would change (`dry-run.md` R11). HERMES then redirects
  (303) to the page with the choices it was sent from, read as the parameters of R10 and written again. A work
  item that is closed or unknown gets 404, a form sent from another origin 403 (`work-queues.md` R34), and without
  criteria the route gets 404. With several trackers, the address names the tracker of the work item (`product.md` R4).

### Business rules and data

- **Criterion.** A name and a prefix, in the order of the profile, which is the order of the columns and of the
  ranks of `missing`.
- **Today** is the day of the machine, in its time zone, when the page is asked.
- **Parity.** The fixture `triageView` is replayed on `triageView`, its `since` apart, which the page says as a
  number of days; `labelScope` on `labelScope`; `scopedLabelChange` on `scopedLabelChange`; `unknownStateLabels`
  on `unknownStateLabels` (`conformance.md`).

### Errors and edge cases

- No criterion in the list: every open work item is complete, and the page lists none.
- A work item changed in the tracker since the refresh: the change adds and removes labels, never a whole list, so
  what someone else added stays (`backlog.md` § Errors and edge cases).
- A label asked that is not a value of any criterion is ignored: the form cannot be used to set any label.
- The cache is empty: the page says "Nothing to categorise."; the refresh is on the "To do" page
  (`work-queues.md` R25).

### Non-functional requirements

- **Performance.** The view is computed from the cache, without a request to the tracker; 5,000 cached items and
  10 criteria in less than a second.
- **Security.** The page binds to the loopback interface with the rest of the application (`skeleton.md` R21); the
  form is refused from another origin (`work-queues.md` R34), and its return address is rebuilt from the
  parameters it reads, never followed as given.
- **Accessibility.** Plain HTML with `lang`, a caption on the table, header cells with `scope="col"`, and a label
  on each list of the form that names the criterion and the work item.
- **Texts.** Every sentence of the page comes from the catalogue (`skeleton.md` R19).

### Success criteria

- R1: the criteria of a profile, exclusive or not, the defaults, and each refusal
  (`ProfileTest.kt::readsTheCategorisationSettings`); a listed criterion (`CategorisationTest.kt::readsAListedCriterion`).
- R2, R3: a value, the old exclusive form, a missing criterion, a theme to specify, the rule switched off
  (`CategorisationTest.kt::tellsWhatIsMissing`).
- R4, R5, R6, R7: the window, the counts, each filter, both orders, the values offered
  (`CategorisationTest.kt::buildsTheView`, and the replay of `conformance.md`).
- R8: a value replaced in its scope, a label already there, a configured prefix, a label without scope, a theme with its
  parents
  (`CategorisationTest.kt::plansScopedLabels`, and the replay).
- R9: the labels counted and ordered, no common prefix (`CategorisationTest.kt::listsUnknownStateLabels`, and the
  replay).
- R10: an empty list of criteria (`CategorisationPageTest.kt::takesAnEmptyListForNoCriteria`);
  the page, its figures, its choices and what each sends, its rows and their chips, its hints, a window that
  the list does not offer, and a profile without criteria (`CategorisationPageTest.kt::listsWhatToCategorise`); the name
  of the last column on a tracker only read (`CategorisationPageTest.kt::namesWhatItCannotFix`).
- R11: an exclusive value replaced, a value added, a theme and its parents in one write, nothing to change, a label that is no value, a failure, the
  return address, 404 and 403 (`CategorisationPageTest.kt::fixesARow`).
- R10, R11, the suggested values: `machine-learning.md` § Success criteria (`SuggestionsPageTest.kt::suggestsInTheRows`).

### Out of scope / deferred

- **Leaves parity**: the criteria that the reference gives when none was ever saved, with a workflow criterion
  added (TRI-03), and the dropped criterion of a retired family (TRI-17). The profile's list is used as it is, and
  the example profile shows a state criterion. A prefix written without its colon is refused, not completed
  (the other half of TRI-16). Their fixtures, `effectiveCriteria`, `savedCriteria` and `normalizeCriteria`, are not
  replayed.
- **Leaves parity, owner's decision of 2026-12-18** (`ci-robot.md` § Out of scope): the generated script, so the
  panel that shows and downloads it (TRI-07, TRI-19, TRI-20). What WALL-E does and how to schedule it is on the
  documentation site.
- **The author reminders** of WALL-E, which read these criteria: `ci-robot.md` R8 to R17 (#120).
- **The bulk bar on this page** and the capabilities (TRI-15): the inventory has the bulk change (`backlog.md`
  R12), and the suggested values are answered several at a time on their page (`machine-learning.md` R29); who may read or fix is `roles-permissions.md` R10.

## 2. Technical solution

### Design

- **`core`** (commonMain, `categorisation/Categorisation.kt`), pure: `Criterion` and `criteria`, which reads the
  profile's texts (R1); `labelFills` (R2); `impreciseThemes` (R3); `categorise`, one row, and `triageView`, the
  window, the counts, the filters, the order (`triageOrder`) and the values offered (R4 to R7); `labelScope` and
  `scopedLabelChange` (R8); `unknownStateLabels` and `statePrefix` (R9).
- **`core`** (`profile/Profile.kt`): `CategorisationSettings`, its two rules, and the refusal of a shared prefix
  when the profile is parsed (R1).
- **`app`** (jvmMain, `CategorisationPage.kt`): `categorisationPage` adds `GET /categorisation` and
  `POST /categorisation/<number>` (R10, R11), one for each tracker of the product; `ToDoView.kt`: `pagesNav` gains
  "Categorise".

### Data model and migrations

No table. The profile gains:

| Key | Type | Required | Meaning |
|---|---|---|---|
| `categorisation` | object | no | the categorisation; without it the page says so |
| `categorisation.criteria` | list of strings "<name>=<prefix>", or "<name>=<label>, <label>…" | yes | the criteria, in order (R1) |
| `categorisation.preciseThemes` | boolean | no | the rule of R3; `true` by default |
| `categorisation.reminders` | object | no | the author reminders of WALL-E, whose keys and rules are in `ci-robot.md` § Interfaces (R8 there) |

### Interfaces

| Request | Answer |
|---|---|
| `GET /categorisation[?days=&missing=&complete=&sort=&tracker=]` | 200, the page (R10). |
| `POST /categorisation/<number>`, or `/categorisation/<name>/<number>` with several trackers | 303 to the page; 404; 403 (R11). Fields: `label` (one per list, empty for none), `suggested` (the value applied, if any), `back`. |
| `GET` and `POST /categorisation/suggestions` | the page "Suggested values" and its answers (`machine-learning.md` § Interfaces). |

```kotlin
data class Criterion(val name: String, val prefix: String) { val exclusive: Boolean; val labels: List<String>; fun fills(label: String): Boolean }
fun CategorisationSettings.criteria(): List<Criterion>
fun labelFills(label: String, prefix: String): Boolean
fun impreciseThemes(labels: List<String>, known: Set<String>, themes: ThemeSettings): List<String>
fun categorise(item: WorkItem, criteria: List<Criterion>, known: Set<String>, themes: ThemeSettings?): Categorised
fun triageView(items: List<WorkItem>, criteria: List<Criterion>, themes: ThemeSettings?, query: TriageQuery, today: String): TriageView
fun triageOrder(leastFilled: Boolean): Comparator<Categorised>
fun labelScope(label: String, prefixes: List<String>): String
fun scopedLabelChange(current: List<String>, wanted: List<String>, prefixes: List<String>, themes: ThemeSettings? = null): LabelChanges
fun statePrefix(workflowStates: List<String>): String?
fun unknownStateLabels(items: List<WorkItem>, prefix: String?, workflowStates: List<String>, blockedLabel: String?): List<Pair<String, Int>>
```

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `Categorisation.kt`, `Profile.kt` | `ProfileTest.kt` |
| R2 to R9 | `Categorisation.kt` | `CategorisationTest.kt`, `ConformanceReplayTest.kt` |
| R10, R11 | `CategorisationPage.kt`, `SuggestionsPage.kt`, `SimilarWorkPage.kt`, `ToDoView.kt` | `CategorisationPageTest.kt`, `SuggestionsPageTest.kt`, `SimilarWorkPageTest.kt` |

### Decisions and pitfalls

- **The criteria are in the profile, one text each** (2026-12-19, #119): "<name>=<prefix>" keeps the profile's
  validation to strings, lists and objects, and the pair on one line; the settings page of the reference comes
  with its slice, if it comes.
- **The choices are a form, not links** (2026-12-24, #204): the page had three lines of links, each of which kept
  the other choices in its address. They are now one line, as on "Work items" (`application-theme.md` R12): the
  criterion is a segmented row of submit buttons, each with its count, the window and the order are lists, the
  complete ones a box. Nothing needs a script. "Filter" carries the criterion of the address, so that changing a
  list keeps it. The form sends its lists even at their default (`days=0`, `sort=`, `missing=`), which read as the
  defaults; the address a fix comes back to is still written without them. Rejected: the links kept beside the form,
  two ways to do the same thing.
- **The figures count the window, not the filtered list** (2026-12-24, #204): they are the counts of R5, which the
  segments repeat. A criterion filter that changed them would hide what is left for the other criteria.
- **"to specify" is a chip of its own, after the theme** (2026-12-24, #204): it was a word in parentheses in the
  list of the values. What a row lacks is what the page is read for, so "missing", "to specify" and a score short of
  its criteria are outlined chips (`application-theme.md` R8), and the values a row has are plain ones.
- **The fix has its own route** (2026-12-19, #119): the reference posts to the edit route of the backlog with a
  return address; here the edit route plans a whole form (`backlog.md` R9), and a fix is one label change that
  must come back to the filtered page.
- **One form per row** (2026-12-19, #119): one list per criterion and one "Save", instead of a form per cell.
- **The state prefix is read from the workflow states** (2026-12-19, #119): what they share up to a double colon;
  the reference has a setting for it, which a profile would repeat.
- **A theme comes with its parents** (2026-12-26, #311): the page added the label alone, and the next dependency run added
  the parents (`dependencies.md` R16), a second write and a second notification. The reference adds them at once.
- **Pitfall: the rank of `missing` is the rank in the profile**, or in the joined list of `product.md` R43 with several
  trackers. Reordering the criteria changes what a kept address filters.

### Open questions

None.

### Impacts on existing specs

- `skeleton.md`: the profile table gains the `categorisation` keys (R6, R7).
- `backlog.md`: `LabelChanges` is also what `scopedLabelChange` returns.
- `ci-robot.md`: the reminders (#120) read the criteria of R1 to R3, and add the `categorisation.reminders` keys.
