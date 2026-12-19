# Exports and sharing

_Role: the exports of the links dashboard for people who do not open HERMES: a CSV file, a table to copy into an
e-mail and a PDF report by batch. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Exports.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LinkExports.kt`. Tests: `ExportsTest.kt`,
`LinkExportsTest.kt`, `ConformanceReplayTest.kt`._

Status: the three exports implemented on 2026-12-19 (#151). The read-only share link is not specified yet: it
needs the roles. The workbook, the fourth export of the links, is in `collaborative-priorities.md` R9 to R14.
Tickets: #22, #151.

## 1. Business need

### Problem and goal

The priorities of the requests are decided with people who never open HERMES: a steering committee reads a
report, a manager wants the list in a spreadsheet, a colleague expects the table in the body of an e-mail. The
owner of the dashboard must be able to hand over the view they are looking at, with its filters, in the form each
reader expects, and the reader must know which selection the document shows.

### Users and roles

- **The owner of the dashboard** exports the view they filtered.
- **The readers** receive a file or an e-mail; they do not use HERMES.

### Requirements

#### The exports of a view

- **R1.** When the profile names a request tracker, the links page offers, under "Exports", the CSV file, the
  PDF report and the table to copy, each link carrying the filters and the grouping of the view. Every export
  lists the links that pass these filters, in the order of the dashboard (`links.md` R18, R19), and has one
  column per followed field of the profile, in the order of the profile, right after the version (EXP-04,
  EXP-08). The CSV file and the PDF report are downloaded as `priorities.csv` and `priorities.pdf`; the table to
  copy is a page. An export reads the local database only.

#### The CSV file

- **R2.** `GET /links/export.csv` answers a UTF-8 text that starts with a byte-order mark, its cells separated by
  ";" and its lines ended by a carriage return and a line feed; a cell that holds ";", a quotation mark or a line
  break, or that starts or ends with a space, is between quotation marks, a quotation mark inside it doubled.
  The first line names the columns: the request, the request it is a sub-request of, the batch, the subject, the
  status, the version, the followed fields by their names, the work items, their state, the final priority, the
  weighted mean, then the priority and the comment of each stakeholder, "<name>: priority" and
  "<name>: comment", as in the workbook. The work items are their numbers joined by ","; their state is "closed" when all are
  closed, "open" otherwise, and empty without work item. The final priority and the mean have two decimals at
  most, without useless zero, and are empty without rating (EXP-02, EXP-11).
- **R3.** In the CSV file, a text that starts with "=", "+", "@", a tab or a carriage return gets an apostrophe in
  front, so that a spreadsheet does not run it as a formula. A text that starts with "-" is left as it is
  (EXP-12).

#### The table to copy into an e-mail

- **R4.** `GET /links/export.html` answers a page that holds a table and one line under it, and nothing else, so
  that selecting the whole page and copying it gives what goes into the e-mail (EXP-03). The columns are: the
  final priority, the request, the subject, the status, the version, the followed fields, the day the request
  last changed, the work items, the rating of each stakeholder, the mean, the arbitration and the comment of the
  owner. The request is "#<number>", a link when the profile gives the address of a request, with "↳ " in front
  of a sub-request; the status of a closed request is followed by "(closed)"; the work items are "#<number>",
  each a link when the cache knows its address, joined by ", " and followed by "(open)" or "(closed)". A missing
  value is "-", and the rating a stakeholder did not give is "·". The links are grouped as in the view: a row
  that spans the table says "Batch: <name> (<count>)" or "Version: <name> (<count>)" before each group, "No
  batch" or "No version" for the links without one. Without any link, one row says "No request." (EXP-13).
- **R5.** The line under the table says the number of requests, the rule of the order, the filters of the view and
  the time of the export: "3 requests · order = final priority (the arbitration if given, else the weighted
  mean) · filters: batch = Batch A · exported on <time>". The filters are said in this order, each only when
  set, joined by " · ": "batch = ", "status = ", "version = " and "my priority = " with their values joined by
  ", ", the requests the owner did not rate being "not rated", then "remaining only", "resolved only", "drifts
  only" and "without work item". Without filter, the line has no "filters:" part. Every style of the page is a
  `style` attribute: no style sheet, no class, no script and no file from elsewhere, because e-mail programs
  drop them (EXP-14).

#### The PDF report

- **R6.** `GET /links/export.pdf` answers an A4 document. Its first page is a cover: the title "Prioritisation
  of the requests", the project, the time of the export, the number of requests, and the filters: the batches,
  the statuses and the versions are always said, "all" when the view does not filter on them, and the other
  filters of R5 only when set. Then comes one section per batch, whatever the grouping of the view, headed
  "Batch: <name> (<count>)", and each page says "page <n> / <N>" at its foot. Without any link, the document
  says "No request matches the filters." (EXP-01, EXP-09).
- **R7.** The table of a section has the columns: the final priority, the mean, the request, the subject, the
  status, the version, the followed fields and the work items. The request is "#<number>", a link when its
  address is known, with "sub-request of #<parent>" under it for a sub-request; the status of a closed request
  carries the badge "closed"; the work items are links followed by the badge "open" or "closed", and "-" without
  work item. Under a request that has comments, a row lists them, each as "<stakeholder>: <comment>". The row
  of a request that is closed while its work is not is highlighted, and the row of a sub-request is shaded
  (EXP-10).

### Business rules and data

- **The view** is the query of the links page (`links.md` R18, R19): the same names and values, so that an export
  link is the address of the page with another path.
- **The order rule** of R5 is `collaborative-priorities.md` R4; the two decimals are its R5.
- **A closed request** is one the request tracker closed (`links.md` R16); its work is closed when the link has
  work items and all are closed.

### Errors and edge cases

- **No request tracker in the profile**: the three addresses answer "not found", and the links page offers no
  export.
- **A stakeholder removed from the profile**: its ratings are not exported (`collaborative-priorities.md`).
- **A character outside Latin-1 in the PDF** prints as "#": the report uses the built-in fonts, as the release
  note does (`release-notes.md`).
- **A line break in a comment** stays a line break inside the quoted cell of the CSV file.

### Non-functional requirements

- An export sends nothing to a tracker and reads no tracker.
- The table to copy is readable without HERMES running and without network: it loads nothing.

### Success criteria

- R1: the links page offers the three exports with the query of the view, and none without request tracker
  (`LinkExportsTest.kt::offersTheExports`); each export lists the filtered links in the order of the dashboard,
  with the followed fields (`LinkExportsTest.kt::exportsTheCsv`, `LinkExportsTest.kt::showsTheTableToCopy`,
  `LinkExportsTest.kt::exportsThePdf`).
- R2: the lines of a file with a sub-request, a rating with decimals, two work items and a link without work
  item (`ExportsTest.kt::laysOutTheCsv`); the file served, its mark, its name and its quoted cells
  (`LinkExportsTest.kt::exportsTheCsv`); the fixture `exports-and-sharing/csvExport.json`, replayed.
- R3: the five starts and the "-" (`ExportsTest.kt::laysOutTheCsv`); the fixture
  `exports-and-sharing/csvCellSafe.json`, replayed.
- R4: the table by batch and by version, with a sub-request, a closed request, a link without work item and the
  empty table (`LinkExportsTest.kt::showsTheTableToCopy`).
- R5: the filters in their order (`ExportsTest.kt::recallsTheFilters`), the fixture
  `exports-and-sharing/filterRecall.json`, replayed; the line with and without filter, and a page without style
  sheet, class or script (`LinkExportsTest.kt::showsTheTableToCopy`).
- R6, R7: the cover, the sections by batch even for a view by version, the comments row, the highlighted and
  shaded rows, the empty report, and a PDF document served under its name (`LinkExportsTest.kt::exportsThePdf`).

### Out of scope

- **The read-only share link** (EXP-05, EXP-06, EXP-07, EXP-15, EXP-16, EXP-20): it needs the roles, and comes
  with them. The capability an export needs (EXP-08) comes with the roles too: until then, whoever reaches the
  application exports.
- **The diagnostic of network sharing** (EXP-17, EXP-18, EXP-19): deferred to after the cutover
  (`docs/inventory/exports-and-sharing.md` § Decisions).
- **The button that copies the table** (EXP-03): see the decisions.

## 2. Technical solution

### Design

- `core`, package `links`, `Exports.kt`: `csvSafe`, the apostrophe of R3; `linkCsvRows`, the lines of R2 as
  cells, written by `csv` of the backlog (`backlog.md` R7); `filterRecall`, the filters of R5 as kinds and values,
  without their words. The three are pure, so that the fixtures replay them.
- `app`, `LinkExports.kt`: the three routes, the section of the links page, `tableToCopy`, the page of R4 and R5,
  and `linksReport`, the page the PDF of R6 and R7 is rendered from by `pdf` of the `reports` module. Both pages
  are built with the HTML builder of the application and take their words from its messages.

### Data model and migrations

None.

### Interfaces

| Interface | Detail |
|---|---|
| `GET /links/export.csv` | The CSV file of the view, `priorities.csv` (R2, R3). |
| `GET /links/export.html` | The table to copy of the view (R4, R5). |
| `GET /links/export.pdf` | The PDF report of the view, `priorities.pdf` (R6, R7). |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `LinkExports.kt` | `LinkExportsTest.kt` |
| R2, R3 | `Exports.kt`, `LinkExports.kt` | `ExportsTest.kt`, `LinkExportsTest.kt`, `ConformanceReplayTest.kt` |
| R4, R5 | `LinkExports.kt`, `Exports.kt` | `LinkExportsTest.kt`, `ExportsTest.kt`, `ConformanceReplayTest.kt` |
| R6, R7 | `LinkExports.kt` | `LinkExportsTest.kt` |

### Decisions and pitfalls

- **No copy button.** The reference copies the table to the clipboard with a script, then falls back to opening
  the page (EXP-03). The application has no script: the page is the export, and holds nothing but what is to be
  copied, so that "select all, copy" does the same. To add with the first script of the application, if the
  need shows.
- **A leading "-" is not neutralised in this CSV file**, unlike the backlog's (`backlog.md` R7): the comments of
  the stakeholders often start with "- ", and the reference chose to keep them readable. The fixture pins it.
- **The CSV file has the words of the application as column names**, not keys: it is read by people and is never
  imported. The workbook is the file that comes back (`collaborative-priorities.md` R11).
- **Numbers without useless zero** in the CSV file ("2", "1.33"), where the reference wrote "2.0": same value,
  and the form the pages already show.
- **Work items are "#<number>"** in the table to copy, as on the pages, where the reference wrote "!<number>".
- **No arrow in the PDF report** before a sub-request: the built-in fonts cannot print it. The line "sub-request
  of #<parent>" says it.
- **The PDF report is always by batch**, as the reference's: a report by version is what the version dashboard
  prints.
- **The cover names the project**, where the reference had a fixed subtitle of its instance.

### Open questions

None.
