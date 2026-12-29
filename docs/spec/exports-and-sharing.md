# Exports and sharing

_Role: what HERMES gives to people who do not use it: the exports of the links dashboard (a CSV file, a table to
copy into an e-mail and a PDF report by batch), the read-only share link, and the network mode that lets another
machine open it. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Exports.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LinkExports.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/SharePages.kt`. Tests: `ExportsTest.kt`,
`LinkExportsTest.kt`, `SharePagesTest.kt`, `LaunchTest.kt`, `ConformanceReplayTest.kt`._

Status: the three exports implemented on 2026-12-19 (#151); the share link and the network mode implemented on
2026-12-19 (#158). The workbook, the fourth export of the links, is in `collaborative-priorities.md` R9 to R14.
Tickets: #22, #151, #158.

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

- **R1.** When the profile names a request tracker, the links page offers, in the folded panel "Exports" after its
  tables (`links.md` R3), the CSV file, the PDF report and the table to copy, each link carrying the filters and the
  grouping of the view. Every export lists the links that pass these filters, in the order of the dashboard
  (`links.md` R18, R19), and has one column per followed field of the profile, in the order of the profile, right
  after the version (EXP-04, EXP-08). The CSV file and the PDF report are downloaded as `priorities.csv` and
  `priorities.pdf`; the table to copy is a page. An export reads the local database only.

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
  value is "-", and the rating a stakeholder did not give is "·". The links are grouped as in the view, by batch for the view by work item (`links.md` R26): a row
  that spans the table says "Batch: <name> (<count>)" or "Version: <name> (<count>)" before each group, "No
  batch" or "No version" for the links without one. Without any link, one row says "No request." (EXP-13).
- **R5.** The line under the table says the number of requests, the rule of the order, the filters of the view and
  the time of the export: "3 requests · order = final priority (the arbitration if given, else the weighted mean) ·
  filters: batch = Batch A · exported on <time>". The filters are said in this order, each only when set, joined by
  " · ": "batch = ", "status = ", "version = " and "my priority = " with their values joined by ", ", the requests
  the owner did not rate being "not rated", then "remaining only", "resolved only", "drifts only" and "without work
  item". Without filter, the line has no "filters:" part. Every style of the page is a `style` attribute: no style
  sheet, no class, no script and no file from elsewhere, because e-mail programs drop them (EXP-14). The colours are
  the light ones of the suite theme (`application-theme.md` R14): the head of the table on the colour of the page,
  the row of a group on the fill, the lines in the separator, the links in the accent, the line under the table in
  the secondary colour.

#### The PDF report

- **R6.** `GET /links/export.pdf` answers an A4 document. Its first page is a cover: the title "Prioritisation
  of the requests", the project, the time of the export, the number of requests, and the filters: the batches,
  the statuses and the versions are always said, "all" when the view does not filter on them, and the other
  filters of R5 only when set. Then comes one section per batch, whatever the grouping of the view, headed
  "Batch: <name> (<count>)", and each page says "page <n> / <N>" at its foot. Without any link, the document
  says "No request matches the filters." (EXP-01, EXP-09).
- **R7.** The table of a section has the columns: the final priority, the mean, the request, the subject, the
  status, the version, the followed fields and the work items. The request is "#<number>", a link when its address
  is known, with "sub-request of #<parent>" under it for a sub-request; the status of a closed request carries the
  badge "closed"; the work items are links followed by the badge "open" or "closed", and "-" without work item.
  Under a request that has comments, a row lists them, each as "<stakeholder>: <comment>". The row of a request that
  is closed while its work is not is highlighted, and the row of a sub-request is shaded (EXP-10). The document is
  in the light colours of the suite theme (`application-theme.md` R14): the highlight is the tint of a selection,
  the shade the colour of the page, the links are in the accent.

#### The share link

- **R8.** The roles page has a section "Share link", for the administrator. It says whether a link exists, and
  shows it. "Create a new link" draws a new link at random, and the link before it stops working, with the views
  it opened; "Stop sharing" leaves no link. `POST /roles/share` does one or the other (EXP-05).
- **R9.** The address of the link is "<base>/shared/<token>". The base is the "Address of HERMES for the others"
  of the same section, kept without its final "/"; when it is blank, the base is the address the page was asked
  at. An address that is no "http://" or "https://" address is refused, and the one before stays (EXP-06).
- **R10.** `GET /shared/<token>`, with the token of the link, opens a shared view and goes to the links page,
  with the filters of the address. It asks for no sign-in. A person who is signed in keeps their role. A wrong
  token, or any token while no link exists, answers 404 (EXP-05). While an encrypted installation is locked, the
  link leads to the unlock page as every page does (`encryption.md` R2, R16).
- **R11.** A shared view reads the links with their exports, the work items with their CSV file, the milestones,
  the themes and the report, from what the application has in its database: no page of the view reads a tracker,
  nor makes HERMES read one by itself (`storage.md` R28; EXP-15, EXP-16, RPT-16, SUB-25). For a product of
  several trackers, it reads the page "Product" and those of the subjects, of the product releases and of the closest
  work items too (`product.md` R22, R44, R64, R67), without what the administrator says of the people: its report joins
  no accounts (`product.md` R75). It reads the page of each release, under "Releases"
  (`forecast.md` R35). Its navigation has these five pages, and "Product" then, each at its ordinary address, under the headings that still hold one ("Steer" for the work items and the themes,
  "Deliver" for the releases, "Connect" for the links, "Report"; `application-theme.md` R4), and says "Read-only view,
  shared by a link." (EXP-20). Its pages show no form that writes, and say neither the state of the dry run
  (`dry-run.md` R5) nor that HERMES is reading the project (`storage.md` R29). The tiles of its home page name what
  these addresses serve, and no more (`feature-guide.md` R5), and its figures are those that lead to them
  (`skeleton.md` R37). Any other address, that of the table of the features among them, and any form sent, answers 403
  "A shared view only reads: this address is not part of it." A shared view lasts fourteen days, or until its link is
  replaced or stopped.
- **R12.** While a link exists, the links page shows "Link to share this view (read only)" to who may read the
  links and the delivery: the address of the link followed by the filters and the grouping of the page (EXP-07).

#### The network mode

- **R13.** `hermes --network` listens on every network interface of the machine instead of 127.0.0.1 only, and
  prints, after the line of `skeleton.md` R10, "Network mode: other machines reach HERMES at
  http://<name of the machine>:<port>." A request is answered when its `Host` names the machine: a loopback name,
  an address of one of its interfaces, its name, or the host of the base of R9; any other answers 403, as
  `skeleton.md` R21. Without the option nothing changes (DSK-07).
- **R14.** In network mode, while no administrator exists, a request that comes from another machine answers 403
  "Set an administrator password on the machine that runs HERMES first.": everybody can do everything only on
  the machine itself. A locked installation shows the other machines its unlock page without a form, and takes
  no passphrase from them (`encryption.md` R4).

### Business rules and data

- **The token** of a link is 32 random bytes, written in hexadecimal.

- **The view** is the query of the links page (`links.md` R18, R19): the same names and values, so that an export
  link is the address of the page with another path.
- **The order rule** of R5 is `collaborative-priorities.md` R4; the two decimals are its R5.
- **A closed request** is one the request tracker closed (`links.md` R16); its work is closed when the link has
  work items and all are closed.

### Errors and edge cases

- **No request tracker in the profile**: the three addresses answer "not found", and the links page offers no
  export.
- **A stakeholder removed from the profile**: its ratings are not exported (`collaborative-priorities.md`).
- **A character Noto Sans does not have in the PDF** (an arrow, a symbol) prints as "#": the report embeds the
  print font of the suite, as the release note does (`release-notes.md` R12).
- **A line break in a comment** stays a line break inside the quoted cell of the CSV file.
- **A share link followed from a machine that cannot reach HERMES** (no network mode, a firewall, another
  network): the browser says it; HERMES sees nothing. The section of R8 says "HERMES answers on this machine
  only: start it with --network for the link to open elsewhere." when the network mode is off.
- **A shared view asks for a page it does not have** (a link in a page, an address typed): 403, R11.
- **The link replaced while a shared view is open**: its next page goes to the sign-in page.

### Non-functional requirements

- **Security of the network mode.** HERMES speaks HTTP: on the network, a page, a password typed and a share link
  travel in clear. The network mode is for a network that its owner trusts. The token of a link is compared in
  constant time, and leaves the address bar at once (R10).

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
  `exports-and-sharing/filterRecall.json`, replayed; the line with and without filter, a page without style
  sheet, class or script, and no colour but those of the theme (`LinkExportsTest.kt::showsTheTableToCopy`).
- R6, R7: the cover, the sections by batch even for a view by version, the comments row, the highlighted and
  shaded rows in the colours of the theme, the empty report, the family of the print font, and a PDF document
  served under its name (`LinkExportsTest.kt::exportsThePdf`).

- R9: the base without its trailing "/" and the blank one, by the replay of the fixture
  `exports-and-sharing/shareBase.json` in `ConformanceReplayTest.kt`.
- R8, R9: the section without link and with one, a link created, replaced and stopped, the base kept without its
  "/", refused when it is no address, and the address of the page when it is blank
  (`SharePagesTest.kt::managesTheShareLink`).
- R10, R11: a link opened without sign-in and with one, the wrong token, the five pages and the exports read,
  the navigation, no form shown, the other addresses and a form refused, the link replaced
  (`SharePagesTest.kt::opensASharedView`).
- R12: the link of the links page with its filters, shown to who has the two rights only
  (`SharePagesTest.kt::showsTheLinkToShare`).
- R13: the line printed, the hosts answered and refused (`LaunchTest.kt::listensOnTheNetwork`).
- R14: another machine refused while no administrator exists, then sent to the sign-in page
  (`SharePagesTest.kt::refusesAnotherMachineWhileOpen`).

### Out of scope

- **The right an export asks for** (EXP-08) is `links.read` (`roles-permissions.md` R10).
- **HTTPS, and a proxy in front of HERMES**: see the decisions.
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
- `app`, `SharePages.kt`: `ShareLink`, the token and the base kept in the settings of the application
  (`storage.md` R17) and the cookie of a shared view; `sharedOpens`, the addresses of R11; `sharePages`, the
  route of R10 and the form of R8; `shareSection`, the section of the roles page; `machineNames`, the names of
  R13. The gate of `RoleGate.kt` knows a shared view (`Viewer.shared`) and the rule of R14; `KnownHosts` of
  `Main.kt` is the rule of R13.

### Data model and migrations

None.

### Interfaces

| Interface | Detail |
|---|---|
| `GET /links/export.csv` | The CSV file of the view, `priorities.csv` (R2, R3). |
| `GET /links/export.html` | The table to copy of the view (R4, R5). |
| `GET /links/export.pdf` | The PDF report of the view, `priorities.pdf` (R6, R7). |
| `POST /roles/share` | Field `action`: `create`, `stop` or `save`; field `base` (R8, R9). |
| `GET /shared/<token>` | Opens a shared view: the cookie `hermes_shared`, then 303 to `/links` with the same query (R10). |
| `hermes --network` | The network mode (R13, R14). |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `LinkExports.kt` | `LinkExportsTest.kt` |
| R2, R3 | `Exports.kt`, `LinkExports.kt` | `ExportsTest.kt`, `LinkExportsTest.kt`, `ConformanceReplayTest.kt` |
| R4, R5 | `LinkExports.kt`, `Exports.kt` | `LinkExportsTest.kt`, `ExportsTest.kt`, `ConformanceReplayTest.kt` |
| R6, R7 | `LinkExports.kt` | `LinkExportsTest.kt` |
| R8 to R12 | `SharePages.kt`, `RoleGate.kt`, `RolesPages.kt`, `LinksPage.kt`, `ToDoView.kt` | `SharePagesTest.kt` |
| R13 | `Main.kt`, `SharePages.kt` | `LaunchTest.kt` |
| R14 | `RoleGate.kt` | `SharePagesTest.kt` |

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
- **No arrow in the PDF report** before a sub-request: the print font has none. The line "sub-request
  of #<parent>" says it.
- **The PDF report is always by batch**, as the reference's: a report by version is what the version dashboard
  prints.
- **The cover names the project**, where the reference had a fixed subtitle of its instance.

- **A share link asks for no sign-in**, where the reference sent its visitor to the sign-in page once an
  administrator existed: a link that needs a password is a role, and the roles already give that. The link is
  off until the administrator creates one, and reaches nobody without the network mode.
- **The token is traded for a cookie**, and the view lives at the ordinary addresses: the reference served copies
  of its pages under the link, one of which did not exist (EXP-20). One set of pages, and the token does not
  stay in the address bar, the history or a screenshot.
- **The cookie of a shared view is `SameSite=Lax`**, not `Strict` as the cookie of a role: a link followed from a
  mail would lose a strict cookie on the way to the links page. A shared view only reads, which is what "Lax"
  lets another site ask.
- **A shared view exports** (EXP-16): an export is a reading of what the view shows.
- **No "copy" button** (EXP-07): the application has no script; the link is copied as any link.
- **The forms that write are hidden by the stylesheet** in a shared view (`application-theme.md` R7), and
  refused by the gate: the pages still carry them.
- **The to-do list, the categorisation and the synchronisation page are not part of a shared view**: they are
  workplaces, and the reference left them out too. So is "What HERMES sees" (`insights.md` R14): what it suggests is for
  the team that decides.
- **No HTTPS.** The certificate of a machine on a local network is its owner's business; a proxy that adds HTTPS
  in front of HERMES makes every request come from the machine itself, so R14 protects nothing behind one: set
  the administrator password before.
- **IPv4 only** in network mode: the first need is a colleague on the same network.

### Open questions

None.
