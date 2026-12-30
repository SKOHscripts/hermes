# Collaborative priorities

_Role: the stakeholders of a product, the priority and the comment each gives to a request, the arbitration, and
the final priority that orders the links dashboard, and the workbook that carries the ratings between the
stakeholders. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/priorities/Priorities.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/priorities/Workbook.kt`,
`reports/src/jvmMain/kotlin/com/skohscripts/hermes/reports/WorkbookFile.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/WorkbookPages.kt`. Tests: `PrioritiesTest.kt`,
`WorkbookTest.kt`, `WorkbookFileTest.kt`, `WorkbookPagesTest.kt`, `ProfileTest.kt`, `LinksPageTest.kt`,
`ConformanceReplayTest.kt`._

Status: the stakeholders, the ratings and the final priority implemented on 2026-12-19 (#145), the workbook on
2026-12-19 (#147), the sync after an import on 2026-12-19 (#149). The steering block and the "to arbitrate"
label, which write the priorities to the delivery tracker, are in `links.md` R21 to R23.
Tickets: #21, #145, #147, #149.

## 1. Business need

### Problem and goal

Several people wait for the same product and do not agree on what comes first. Each of them rates the requests, 0
for the most urgent; HERMES weighs the ratings, shows where each person stands, and lets the owner of the product
settle a request by hand when the mean says nothing useful. The result, the final priority, orders the links
dashboard (`links.md` R19), so that the order of the work is the one the stakeholders gave and not the one of the
last meeting. The reference is the prioritisation of the Python HERMES, inventoried in
`docs/inventory/collaborative-priorities.md`.

### Users and roles

- **The owner of the product**, the stakeholder the profile names: rates the requests in the application, reads
  the ratings of the others, and arbitrates.
- **The other stakeholders**: each fills their own columns of the workbook that the owner sends them (R9), and
  the owner imports the files back, one after the other (R11).

### Requirements

#### The stakeholders

- **R1.** When the profile declares stakeholders (`priorities.stakeholders`), each is a text "<ID>=<name>" or
  "<ID>=<name>*<weight>": the ID is made of letters, digits and underscores, the name is not blank, and the weight
  is a number, 0 or more, 1 when it is not given; the spaces around each part are dropped. The profile is refused
  when an ID ends with `_WEIGHT`, as "priorities.stakeholders[<i>]: an ID may not end with _WEIGHT", when two
  stakeholders share an ID, as "priorities.stakeholders: two stakeholders share the ID <ID>", and when
  `priorities.owner` names none of them, as "priorities.owner: no stakeholder has the ID <ID>": nothing
  disappears from the list without a word (PRI-01, PRI-11).
- **R2.** When the profile declares no stakeholder, there are four: "Lead" (`lead`), of weight 2, and "Reviewer 1",
  "Reviewer 2" and "Reviewer 3" (`reviewer1` to `reviewer3`), of weight 1, in that order; the owner is the one
  `priorities.owner` names, else the first (PRI-09).
- **R3.** When HERMES lists declared stakeholders, the owner comes first, then the others by ID; the owner is the
  one `priorities.owner` names, else the one whose ID sorts first (PRI-10).

#### The ratings and the final priority

- **R4.** A link holds, for each stakeholder, a priority, a whole number of 0 or more where 0 is the most urgent,
  or none, and a comment; and an arbitration, a whole number of 0 or more, or none. The weighted mean of a link is
  the sum of the priorities given by the stakeholders of the profile, each multiplied by the weight of its
  stakeholder, divided by the sum of those weights: a stakeholder who did not rate is left out, never counted as
  0, and so is the rating of somebody the profile does not declare. There is no mean when nobody rated, or when
  the weights of those who rated add up to 0. The final priority is the arbitration when there is one, else the
  mean, else none (PRI-02, PRI-10).
- **R5.** When HERMES shows a mean or a final priority, it rounds it to two decimals and drops the zeros at the
  end: "2.25", "1.67", "3" (PRI-14). A page, the table to copy into an e-mail and the PDF report write it with the decimal
  mark of their language (`application-theme.md` R25).

#### On the links dashboard

- **R6.** When the links page lists links (`links.md` R3), each table has, before "Edit", one column per
  stakeholder, headed by the name, with the priority that the stakeholder gave or "·" for none, in the monospace;
  then "Priority", the final priority (R4, R5) in a chip, with what it comes from on a line under it: "mean",
  "arbitrated", or "arbitrated, mean <m>" when the arbitration replaces a mean; "–" for a link without final
  priority. Under the request, each comment is a line "<name>: <comment>", in the order of the stakeholders, in the
  secondary colour. The links are ordered by final priority (`links.md` R19), and the filter "My priority" keeps the
  links by the owner's own rating (`links.md` R18) (PRI-15, PRI-30).
- **R7.** When `POST /links/<request>` is requested (`links.md` R5) with the fields `priority`, `comment` or
  `arbitration`, HERMES also records, for the owner, the priority and the comment, and the arbitration of the
  link: a blank field clears the value, the comment is kept without the spaces around it, and a field the form
  does not carry leaves its value as it is. A priority or an arbitration that is not a whole number of 0 or more
  changes nothing of the link, work items included, and says "A priority is a whole number, 0 or more: nothing was
  changed.". The form of "Edit" carries the three fields, filled with the current values, under "My priority (0 is
  the most urgent)", "My comment" and "Arbitration (replaces the mean)" (PRI-03).
- **R8.** When `POST /links` records a link (`links.md` R4), it records the owner's priority and comment that the
  form gives, both optional and empty in the form; a priority that is not a whole number of 0 or more records
  nothing and says the sentence of R7 (PRI-29).

#### The workbook

- **R9.** When `GET /links/export.xlsx` is requested, HERMES answers the links as a workbook to download under the
  name `priorities.xlsx`, with the filters of the address and in the order of the dashboard (`links.md` R18, R19).
  Its one sheet, "prioritisation", has a row of keys, a row of labels, then one row per link. The columns, by key
  and label: `requestId` "Request", `batch` "Batch", `subject` "Subject", `status` "Status", `version` "Version",
  `followed:<name>` and the name for each followed field of the profile, `workItems` "Work items", the numbers as
  "<project>#<n>" separated by commas, `workItemState` "Work item state", "closed" when every work item of the
  link is closed in the cache, "open" when it has work items, else nothing; then `priority:<ID>` "<name>:
  priority" and `comment:<ID>` "<name>: comment" for each stakeholder of the profile, `arbitration`
  "Arbitration", and `mean` "Weighted mean", the mean of R4 rounded to two decimals, empty when there is none
  (PRI-04, PRI-16, PRI-17).
- **R10.** When HERMES writes the workbook, the request of a row is its number; for a sub-request it
  is the text "↳ #<number> (sub-request of #<parent>)". The request links to its address when the profile gives one
  (`dependencies.requestAddress`), and the work items to the address of the first one the cache holds. A text is
  written as a text whatever it starts with: a comment "=1+1" comes back as it was. The two first rows stay in
  place when the sheet scrolls, the keys in small grey italics, the labels in bold white on a dark fill; the
  columns have fixed widths, the subject and the comments wider (PRI-18, PRI-19, PRI-20).
- **R11.** When HERMES imports a sheet, it finds the columns by the keys of row 1 and nothing else: `requestId`,
  `arbitration`, and `priority:<ID>` and `comment:<ID>` for every ID the row holds, declared in the profile or
  not; the other columns are not read, the followed fields included. Row 2 is skipped as the labels, unless its
  request holds a number. For each following row whose request is not blank, the request is the cell when it is
  a number, else the first number of its text, so that a sub-request is itself and never its parent. A request
  without link gets one, with no work item; the import removes no link and touches no work item. A filled
  priority, comment or arbitration replaces the stored one; an empty cell never erases: the stored value stays. A
  priority is a whole number of 0 or more, written "3" or "3.0" (PRI-05, PRI-08, PRI-17, PRI-18, PRI-21, PRI-25).
- **R12.** When the import ends, its report says: how many requests that had a link were read; the requests it
  created; the IDs of the file that the profile does not declare, sorted; the divergences, one for each filled
  value that replaced a different stored one on a request that had a link, with the request, the field, the name
  of the stakeholder, or the ID when the profile does not declare it, the old value, none when there was none,
  and the new one; and the errors by row. A request that is neither blank nor a number is the error "invalid
  request" of its row, and a priority or an arbitration that is no whole number of 0 or more the error "invalid
  value": the row is skipped whole, nothing of it is applied or counted, and the other rows are. A sheet whose
  row 1 has no `requestId` is refused with the one error "no request key" on row 1 and changes nothing; an empty
  sheet gives an empty report (PRI-06, PRI-22, PRI-23, PRI-24).
- **R13.** When `POST /links/import` is requested with a workbook in the field `workbook`, HERMES imports its
  first sheet (R11), keeps the links, records the time as the last import, and redirects (303) to
  `/links/import`, which shows the report of R12 once: "Import of the workbook · HERMES", the counts, then "Links
  created", saying that a sync reads their request, "Stakeholders the profile does not declare", saying that
  their ratings are kept and neither shown nor counted, "Values replaced", a table of the divergences, and
  "Rows skipped", each with its row and its reason, a part without content being left out; then the link "Back
  to the links". Requested again, `/links/import` redirects to `/links`. A refused sheet (R12) shows its report
  and records no time. A file that is not a workbook changes nothing and says, on the links page, "The file is
  not a workbook HERMES can read.". A form sent from another origin gets 403, and without a request tracker in
  the profile both routes of the workbook get 404 (`links.md` R4) (PRI-05, PRI-06, PRI-26, PRI-27).
- **R14.** When the links page is shown with a request tracker in the profile, "Workbook of the priorities", a
  folded panel after the tables (`links.md` R3), holds the link "Export the links as a workbook", which keeps the
  filters of the view, and the form of R13. Its closed line says the last import: "Last import: <local time>, <n>
  days ago." with "day" in the singular for one, followed by the amber chip "to import again" from
  `priorities.reimportAfterDays` days, 5 when the profile does not say; or "No workbook was imported yet." (PRI-07).

- **R15.** When an import read at least one request that had a link and created none, and the key of the request
  tracker is known, HERMES then synchronises the links (`links.md` R8 to R14), so that the steering blocks say
  the new priorities, and the report says the sentence of that sync, or, when its writes were held back, how many,
  with a link to their list (`dry-run.md` R7, R9). Else the report says why no sync ran: "No
  sync ran: the import changed no request that had a link.", "No sync ran: synchronise the links the import
  created, once their work items are given.", or "No sync ran: the key of the request tracker is not known."
  (PRI-06). Before that last reason, a role that may not synchronise (`roles-permissions.md` R10) reads "No sync ran:
  your role lacks the right "<right>".", and its import is kept.

### Business rules and data

- **Profile.** `priorities` is an optional object: `stakeholders`, an optional list of texts (R1), `owner`, an
  optional ID, `reimportAfterDays`, an optional whole number of 1 or more (R14), `arbitrateLabel`, an optional
  label, `divergenceThreshold`, an optional whole number of 1 or more (`links.md` R23), and `steeringBlock`, an
  optional object whose presence switches the block on and whose sixteen optional texts are its words
  (`links.md` R21): `title`, `severalRequests`, `requestHeading`, `field`, `value`, `request`, `subject`,
  `status`, `version`, `batch`, `finalPriority`, `modified`, `stakeholder`, `priority`, `comment` and `syncLine`.
  A profile with `steeringBlock` and without `dependencies`, which holds the markers, is refused as
  "priorities.steeringBlock: needs dependencies.steeringMarkers". They are in the profile table of
  `skeleton.md`.
- **Several files, one after the other.** Each stakeholder sends back a file where only their columns are filled:
  as an empty cell erases nothing, importing them in any order gives the same ratings (R11). Clearing a value is
  done on the links page (R7).
- **Whose rating.** What the form writes is the rating of the owner (R3), whatever the role that sends it: a role is not
  a stakeholder. The ratings of the others come from the workbook.
- **Kept with the link.** The ratings and the arbitration are part of the link, in the local store (`links.md`
  R1): deleting a link deletes them, and a sync never touches them.
- **A stakeholder removed from the profile** keeps its ratings in the store; they are not shown and not counted
  (R4), and come back with it.

### Errors and edge cases

- A weight of 0 is allowed: the rating is shown and counts for nothing (R4).
- A rating of 0 is a rating: it is the most urgent, and it is not the absence of a rating (R4).
- An arbitration alone gives a final priority to a link nobody rated (R4).
- A link without final priority comes after the rated ones of its batch (`links.md` R19).
- A workbook whose rows were sorted, filtered or partly deleted is imported as it is: the rows are found by their
  request, and a request that is absent is left alone (R11).
- A column whose key was renamed or removed is not read; the stakeholders may be renamed, added or removed in the
  profile between the export and the import (R11).
- A row that names the same request twice is applied twice, in the order of the sheet (R11).

### Non-functional requirements

- **Computed at each display** from the links of the store: nothing derived is kept.
- **No tracker is read or written**: this part changes the local store only.
- **The import is one change of the store**: the links are read, merged and kept under the lock of the links
  (`links.md`), so a form sent during an import is not lost.

### Success criteria

- R1: the three forms of a stakeholder text, and the texts and profiles that are refused, with their messages
  (`ProfileTest.kt::readsTheStakeholders`); an unreadable ID and a blank name left out, a weight that is not a
  number read as 1, in the fixture `collaborative-priorities/stakeholders.json`, replayed, and
  `PrioritiesTest.kt::readsADeclaredStakeholder`.
- R2, R3: the fixture `collaborative-priorities/stakeholders.json`, replayed; the defaults with their names and the
  order of declared stakeholders (`PrioritiesTest.kt::ordersTheStakeholders`).
- R4: the fixture `collaborative-priorities/finalPriority.json`, replayed; the mean, the arbitration and the cases
  without mean (`PrioritiesTest.kt::computesTheFinalPriority`).
- R5: the fixture `collaborative-priorities/finalPriority.json` (its `shown`), replayed; the three shapes of a
  number and none (`PrioritiesTest.kt::showsAPriority`).
- R6: the columns, a rating, "·", the mean, the arbitration, the comments under the request, and the order by final
  priority (`LinksPageTest.kt::showsThePrioritiesOfTheStakeholders`); the fixture
  `collaborative-priorities/requestOrder.json`, replayed.
- R7: the three fields recorded, cleared by a blank, left by a form without them, refused when they are not whole
  numbers of 0 or more, and the fields of the form (`LinksPageTest.kt::recordsTheOwnersRating`); the number of a
  field, blank or not (`PrioritiesTest.kt::showsAPriority`).
- R8: a link recorded with its rating, and one refused (`LinksPageTest.kt::recordsTheOwnersRating`).

- R9: the keys, the labels and the rows of a filtered view, with a sub-request, a followed field, the work items,
  their state and the mean (`WorkbookTest.kt::laysOutTheWorkbook`); the answer, its file name and its rows read
  back (`WorkbookPagesTest.kt::exportsTheLinksAsAWorkbook`).
- R10: a number, a text that starts with "=", the links, the frozen rows and the widths, read back from the file
  (`WorkbookFileTest.kt::writesAndReadsAWorkbook`); the cells of a sub-request and of a linked work item
  (`WorkbookTest.kt::laysOutTheWorkbook`).
- R11, R12: the fixture `collaborative-priorities/excelImport.json`, replayed; a divergence of arbitration, a
  priority that is not whole or below 0, a row applied twice, and a row in error that changes nothing
  (`WorkbookTest.kt::importsASheet`).
- R13: the import of an exported and edited workbook, its report shown once, the refused sheet, the file that is
  no workbook, and the refusals (`WorkbookPagesTest.kt::importsAWorkbook`).
- R15: the sync after an import and its sentence, and the three reasons for none
  (`WorkbookPagesTest.kt::synchronisesAfterAnImport`); the reason of the role is
  tested with `roles-permissions.md` R10.
- R14: the section, its link with the filters, and the three states of the last import
  (`WorkbookPagesTest.kt::saysWhenTheLastImportWas`); the key of the profile
  (`ProfileTest.kt::readsTheStakeholders`).
- The keys of the steering block and of the label to arbitrate, and the profile refused without markers, are
  tested with `links.md` R21 and R23.

### Out of scope

Each feature of the inventory that this part does not cover goes to the part named here; each part has its issue
when it starts.

- **The stakeholder form of the settings** (PRI-12, and the form of PRI-01): dropped. The stakeholders are a key
  of the profile, which its rules check and the settings page edits (`settings.md`); the fixture `stakeholderForm`,
  the form of the reference row by row, is left out.
- **Stakeholders declared through environment variables** (PRI-13): not rewritten. The profile is the one place
  that declares them (§ Decisions and pitfalls).
- **The progress of an import, step by step** (the streamed steps of PRI-27): the pages have no script, and an
  import reads no tracker; its report is the page that follows.
- **The rights** (PRI-28): the entry and the import need the right to write links, `roles-permissions.md` R10.
- **Saving a row in place** (PRI-31): the pages have no script; the form comes back to the same filtered view
  (`links.md` R18).

## 2. Technical solution

### Design

- `core`, package `priorities`, `Priorities.kt`: `Stakeholder` and `Review`, the data; `declaredStakeholder`, one
  stakeholder from its three texts, `null` when the ID or the name is not readable (R1); `stakeholderOf`, the same
  from a text of the profile; `stakeholders`, the list with its owner and its defaults (R2, R3); `weightedMean` and
  `finalPriority` (R4); `shownPriority` (R5); `wholePriority`, the number of a form field (R7).
- `core`, `RequestLink` (`links.md`) gains `reviews`, by stakeholder ID, and `arbitration`; `linkRow` takes the
  stakeholders and gives the row its final priority and the owner's rating, which `dashboardRows` already sorts
  and filters on.
- `core`, `Profile.kt`: `PrioritySettings`, and the three checks of R1 that the rule table cannot say.
- `app`, `LinksPage.kt`: the columns, the comments, the fields of the two forms and the filter (R6 to R8).
- `core`, package `priorities`, `Workbook.kt`: `workbookRows`, the sheet of R9 as rows of `SheetCell`, a text or
  a number with an optional address; `importSheet`, the merge of R11 on rows of texts, which answers the links
  and an `ImportReport` (R12). Both are pure, so that the fixture replays the merge without a file.
- `reports`, `WorkbookFile.kt`, on the JVM: `writeWorkbook`, the file of R10 with fastexcel, and `readWorkbook`,
  the first sheet of a file as rows of texts, a number without its useless zeros, with fastexcel-reader.
- `app`, `WorkbookPages.kt`: the three routes (R9, R13) and the section of the links page (R14). The last report
  waits in memory for its one display; the time of the last import is the setting `linksImportedAt` of the
  project.

### Data model and migrations

- The links stay one JSON text among the settings of the project (`links.md` § Design). A link written before this
  part has no `reviews` and no `arbitration`, and reads as a link nobody rated: no migration.

### Interfaces

| Element | Kind | Purpose |
|---|---|---|
| profile `priorities.stakeholders` | list of texts "<ID>=<name>" or "<ID>=<name>*<weight>", optional | the stakeholders (R1) |
| profile `priorities.owner` | text, optional, an ID | the owner (R2, R3) |
| `POST /links/<request>` fields `priority`, `comment`, `arbitration` | form fields, optional | the owner's rating and the arbitration (R7) |
| `POST /links` fields `priority`, `comment` | form fields, optional | the owner's first rating (R8) |
| `GET /links?mine=<n>` or `mine=none` | query, repeatable | the filter on the owner's rating (`links.md` R18) |
| profile `priorities.reimportAfterDays` | whole number, optional, 1 or more, default 5 | the age that asks for a new import (R14) |
| profile `priorities.steeringBlock` | object, optional; sixteen optional texts of at least 1 character, `requestHeading` holding `{id}` | the steering block and its words (`links.md` R21, R22) |
| profile `priorities.arbitrateLabel` | text, optional, at least 1 character | the label of the work items to arbitrate (`links.md` R23) |
| profile `priorities.divergenceThreshold` | whole number, optional, 1 or more, default 2 | the spread from which opinions diverge (`links.md` R23) |
| `GET /links/export.xlsx` | query: the filters of `/links` | the workbook (R9) |
| `POST /links/import` | multipart form, file field `workbook` | 303 to the report (R13) |
| `GET /links/import` | none | the report once, then 303 to `/links` (R13) |

### Traceability

| Requirement | Code | Test |
|---|---|---|
| R1 | `Priorities.kt`, `Profile.kt` | `ProfileTest.kt`, `PrioritiesTest.kt`, `ConformanceReplayTest.kt` |
| R2, R3 | `Priorities.kt` | `PrioritiesTest.kt`, `ConformanceReplayTest.kt` |
| R4, R5 | `Priorities.kt` | `PrioritiesTest.kt`, `ConformanceReplayTest.kt` |
| R6 | `LinksPage.kt`, `Dashboard.kt` | `LinksPageTest.kt`, `ConformanceReplayTest.kt` |
| R7, R8 | `LinksPage.kt` | `LinksPageTest.kt` |
| R9 | `Workbook.kt`, `WorkbookPages.kt` | `WorkbookTest.kt`, `WorkbookPagesTest.kt` |
| R10 | `WorkbookFile.kt`, `Workbook.kt` | `WorkbookFileTest.kt`, `WorkbookTest.kt` |
| R11, R12 | `Workbook.kt` | `WorkbookTest.kt`, `ConformanceReplayTest.kt` |
| R13, R14, R15 | `WorkbookPages.kt`, `WorkbookFile.kt` | `WorkbookPagesTest.kt`, `ProfileTest.kt` |

### Decisions and pitfalls

- **The stakeholders are in the profile** (2026-12-19, #145): the reference keeps them in its settings file, and
  reads others from environment variables that win on conflict (PRI-13). The rewrite has one configuration file per
  product, the profile, and no second source: two places that declare the same people give two answers.
- **A text per stakeholder**, as for the categorisation criteria (`categorisation.md`): the rule table of the
  profile knows texts and lists of texts, and three values fit in one line that reads well.
- **An unreadable ID stops the profile** (2026-12-19, #145): the reference drops it without a word (PRI-11), and
  the stakeholder vanishes from the dashboard. `declaredStakeholder` still leaves it out, which the fixture pins,
  and the profile refuses it before. The suffix `_WEIGHT` is the reference's, where it marks a weight among the
  environment variables: an ID that ends with it cannot come from the reference, and stays refused so that the
  import at cutover and the fixture agree.
- **The first rating is empty in the form** (2026-12-19, #145): the reference fills 0, the most urgent, so a link
  recorded in a hurry goes to the top of its batch. An empty field records no rating, and the link goes last.
- **The comments are listed under the request, not in a hover text**: a hover text is out of reach of a keyboard
  and of a touch screen, and the line under the request already says them all (PRI-30).
- **The keys of the workbook are the rewrite's own** (2026-12-19, #147): `requestId`, `priority:<ID>`,
  `comment:<ID>`, `arbitration`, the neutral names of the fixture. A workbook exported by the reference is not
  imported: export again after the cutover.
- **A row in error is skipped whole** (owner, 2026-12-18, `docs/inventory/collaborative-priorities.md`): the
  reference applies the cells read before the bad one and miscounts (PRI-23). Each row is read first, then applied.
- **A priority that is not a whole number of 0 or more is an error** (2026-12-19, #147): the reference cuts 3.7 to
  3 and takes a negative number. Both are typing mistakes, and the row says so.
- **One message for a sheet without the request key** (2026-12-19, #147): the reference has a second one for a
  file that starts with the labels row, which it recognises by its labels (PRI-22). The one message says what to
  do in both cases: export again and keep the first row.
- **fastexcel for the file** (2026-12-19, #147), writer and reader, Apache-2.0: a workbook comes back from
  spreadsheet programs with shared texts, styles and typed cells, which a reader of our own would get wrong.
  Rejected: Apache POI, ten times the size for the same two functions.
- **The words of the steering block are in the profile** (2026-12-19, #149): the reference writes the block in
  its own language, and a block in other words would differ from every block the tracker holds: the first sync
  after the cutover would rewrite the description of every linked work item and notify everyone. With the
  reference's words in the profile, that sync rewrites only the blocks named in the two entries below. The defaults
  are English.
- **A cell of the block is made safe** (2026-12-19, #149): the reference writes a comment as it is, and a line
  break or a "|" breaks the table; it also keeps a space at either end of a value, which HERMES drops. The work items
  whose block holds one are rewritten once, at the first sync after the cutover (accepted by the owner, 2026-12-26, #28).
- **The requests of a block are in the order of their numbers**: the reference lists them in the order of its
  database, which nothing else shows. The work items linked to several requests whose block has another order are
  rewritten once, at the first sync after the cutover (accepted by the owner, 2026-12-26, #28).
- **Pitfall: a cell that links is a text**: the library writes a link with its text, so the request of a row is
  the text "101" when the profile gives the requests an address, and the import reads both.
- **Pitfall: the first sheet is imported, whatever its name**, as the reference imports the active one: a
  stakeholder who renames the sheet loses nothing.
- **Pitfall: the ratings of a stakeholder who left the profile are kept**, so that a profile edited by mistake
  loses nothing; they do not count while it is away.

### Open questions

None.
