# Application theme

_Role: the look of the application's pages: the suite theme that every page loads from the application itself, the
header with the navigation on two rows and the session, the application's own stylesheet, the tables of data whose
columns fold, the type of a text by its role, the dots of the themes, the bars, the band of the header, and the
script that keeps the scroll of a page across its forms and the header of a table in view.
Files covered: `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Theme.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Tables.kt`, `app/src/jvmMain/resources/assets/app.css`,
`app/src/jvmMain/resources/assets/app.js`, `tools/layout_check.mjs`, `tools/package.json`. Tests: `ThemeTest.kt`,
`TablesTest.kt`, `MilestonesPageTest.kt`, `ReportPageTest.kt`, `tools/test_application_theme.py`, `tools/test_ci.py`._

Status: implemented on 2026-12-19 (#37). The theme itself (tokens, shared components, fonts) is specified in
SKOHscripts/wip, `docs/spec/theme.md`; the documentation site took it with `docs-site.md`. The softer look that the
owner asked for after the first real use (#204) comes in steps: the navigation on two rows is implemented on
2026-12-24, with the main button of a page, the project line in the secondary colour and the tables that scroll in
their card on a narrow screen; the title of a page with its line and its buttons, the card of figures and the
folded panel on 2026-12-24 too, the last two on "To do" first, then the chips of the tables and the filters on one
line, page by page; the menu of a filter of several values and of the forms of a row came with "Links". After a
week of real use the owner found that tables went past the right edge and that every text looked alike (#242): the
design approved on 2026-12-25 comes in lots, the suite theme first (SKOHscripts/wip#74), then the tables whose columns
fold and never widen the page and the forms on a grid (R15 to R19, #243, implemented on 2026-12-25), then the type
of a text by its role, the values that recede, the dots of the themes, the bars and the band of the header (R20 to
R25, #244, implemented on 2026-12-25), then the states of the header as chips, the list of a page before what
explains it, the menu of a row on "Releases" and "Themes", the landmarks, the notice that says a failure and the
first screen (#245: R4, R8 to R11, R13, R16 and R24 as rewritten, and R26 to R28, implemented on 2026-12-25). The header and the filters on a phone and the sentence of a state for the
keyboard (R29 to R31, #246) are implemented on 2026-12-28, as are the words of the interface (R32, R33, #246).
Tickets: #37, #204, #242, #243, #244, #245, #246.

## 1. Business need

### Problem and goal

The pages of the application had no style: black on white in the browser's serif, the navigation as a line of
links, tables without separators. The suite has one look, approved on a HERMES screen (the preview of
SKOHscripts/wip, `docs/theme/preview/hermes.html`): Cadran's values, one accent, the system font for text and
JetBrains Mono for identity and data. The goal: every page of the application in that look, light and dark, with
no value of its own and nothing fetched from elsewhere.

### Users and roles

- **Whoever reads a page**, signed in or not, on a desktop or a phone, in a light or a dark system.

### Requirements

- **R1.** The application serves the theme under `/assets/`: the suite's tokens (`tokens.css`) and shared
  components (`theme.css`), its fonts with their licence (`fonts/`), the application's stylesheet (`app.css`) and
  script (`app.js`), and the logo of HERMES (`logo.svg`). The suite's files are those of the `wip` pin: the repository
  holds no copy of them.
- **R2.** The assets ask for no right and no sign-in, so that the sign-in page and a shared view have their look;
  they are read only, and an asset that does not exist is not found.
- **R3.** Every page of the application loads the tokens, then the shared components, then the application's
  stylesheet, and the script, deferred; no page loads a stylesheet, a script or a font from another origin. The
  colours follow the light or dark setting of the system.
- **R4.** Every page starts with a header: the logo and the name "HERMES", the navigation, and the session. The navigation has
  two rows (§ Business rules). The first holds "Today" and five headings; a heading leads to the first of its pages
  that the role may read. The second holds the pages of the heading that the page shown is under; the home page
  and a heading with one page have none. The heading of the page shown is marked, and the page shown is marked as
  the current page in the second row, or on its heading when the heading has one page. A page that is under a page
  of the navigation (the form of a work item, the preview of a synchronisation, a draft of release notes) marks
  that page in both rows, where it stays a link; a page outside the navigation marks nothing. A page that the role
  may not read is greyed with the right it needs, and a heading only when the role may read none of its pages,
  with the right of the first (`roles-permissions.md` R11). The session: who is signed in with "Sign out"
  (`roles-permissions.md` R8), and "Quit" (`desktop.md` R4). The states of the installation are chips in the first
  row, between the navigation and the session, each a link to the page where the state changes and each saying its
  whole sentence to who points at it, to who reaches it with the keyboard (R31) and to a screen reader: "Dry run" while the dry run is on (`dry-run.md` R5),
  "No password" while the application is open (`roles-permissions.md` R4). "Demo", in a demo (`skeleton.md` R34), and
  "Reading the project", while HERMES
  refreshes by itself (`storage.md` R29), is a chip of the same row and no link, as no page changes it. The name that a
  screen reader says starts with the word of the chip, "No password: <the sentence>", and a chip that is no link, this
  one or that of who may not read the page where the state changes, is still reached with the keyboard. The header writes no sentence under its
  navigation. The banner of a shared view follows the header (`exports-and-sharing.md` R11).
- **R5.** The rows of the navigation are the theme's own components. For the rest, the application's stylesheet
  gives the elements of the pages the look of the theme's components: the page frame, headings, tables as data
  tables (on a card, the header on the sunken colour, a hairline between rows, the header kept in view, the veil on
  the row under the pointer),
  buttons as pills, fields, groups of fields as cards, the notices (a status, an alert in the error colours, a
  note), the tiles and the cards of the home page. It writes no colour, length or font of its own: every value reads a token. No
  page writes a style of its own either: only what a copy takes keeps inline styles (the to-do list, the summary of
  a theme, the table of the links to copy), and a drawing, the burn-up of a version or the bar of a release, takes
  its size from the stylesheet. No page scrolls sideways, at any width from 360 px (R17), and a word longer than
  its line, the path of a file, breaks. A card of the application, the card of a table and a group of fields, has
  the hairline edge of the theme's cards (theme R12). Under its title, a page that reads the project names it and
  its tracker in one line, in the secondary colour.
- **R6.** When a page is shown again after one of its forms was sent, or after a link to the same page was followed, it
  is shown at the scroll position it was left at (CFG-35), unless the address names a place of the page. "Settings" is
  shown from its top after one of its forms: that is where it says what was saved and what was refused (`settings.md`
  R3).
- **R7.** In a shared view, the forms that write are not shown: a form that wraps a table keeps its table and loses
  its boxes and its fields, and the links to an edit page go with them. A folded panel or a menu (R13) that holds
  such forms and neither a link nor a table goes with them: its name would open on nothing. The gate refuses them in
  any case (`exports-and-sharing.md` R11).
- **R8.** When a page tells what needs attention, it writes the word in a chip of the suite theme, and the word is
  always there. Green says done, red says late, failed or refused, amber says to watch, and an outline says a
  measure that falls short or a note, since a column of them must stay quiet (theme R13): the risk of a release
  (green for "done", red for "overdue", amber for "at risk", a plain chip otherwise), the verdict of a go/no-go
  (green for "GO", red for "NO GO"), an overloaded or late release in the load of the roadmap (red), a change for
  the worse in the weekly report (amber), a blocked item in the panel of the dependencies (amber,
  `dependencies.md` R37), a hierarchy or last comments that the last refresh could not read (amber, `backlog.md`
  R21), a release of the capacity panel that is overdue (red) or above the team throughput (amber,
  `work-queues.md` R38), and a work item of the links that is shared by several requests (amber) or whose requests
  are all resolved (green, `links.md` R26), in the header, the dry run (amber) and the open application (an
  outline, R4), in the inventory, a closed work item (green) and a value that an open work item misses (an
  outline, `backlog.md` R4, R5), and, on the page of the milestones, a closed milestone (green)
  and a team throughput that the last weeks do not give (amber, `forecast.md` R16), on the dashboard of a version,
  a projected end or a cautious date that is late (amber, `forecast.md` R17), and, on "Categorise", a criterion
  that is missing, a theme to specify and a score short of its criteria (an outline, `categorisation.md` R10),
  and, on the pages of the themes, a state whose development is done (green) and the open items without state (an
  outline, `themes.md` R4, R8), and, on the pages of the release notes, a draft or a section whose PDF would lack
  a text (an outline, `release-notes.md` R15), and, on "Links", the status of a resolved request (green), a drift
  (amber), a sync that failed (red, `links.md` R10, R16) and the workbook to import again (amber,
  `collaborative-priorities.md` R14), and, on "Synchronise", the dry run while it is on (amber, `dry-run.md` R4),
  and, in its preview and in what was held back, a label that the project does not have (an outline, `dry-run.md` R8),
  and, on "Sync log", the outcome of an entry and the notes and failures of a run (green for "done", an outline
  for a note, red for a failure, `history.md` R5), and, on "Report", the state of a work item to raise (green when
  closed, `weekly-report.md` R9), and, on "Roles", a role that is not enabled (an outline, `roles-permissions.md`
  R12), and, on "Learning", a base set aside and a restore that waits (amber, `machine-learning.md` R43, R44), and, on "Load", a
  person above capacity (an outline, never a colour, `machine-learning.md` R33). The
  bar of a release on the roadmap is red when the release is late or overloaded, green when it is done, and of the
  colour of the text otherwise (parts of FCS-29 and RPT-07).
- **R9.** A page has one main button at most, in the accent, for the action the page is there for: "Copy for the team"
  on "To do", "Create the draft" on "Release notes" and "Save" on a draft, "Record the link" on "Links", "Synchronise
  everything" on "Synchronise", "Save the settings" on "Settings", "Save the role" on "Roles", "Save" on the edit page
  of a work item (`backlog.md` R8), "Sign in" on the sign-in page and "Create the administrator" on the first start.
  Every other button is neutral. The main button is in sight when the page opens (R28). A page that only reads has no
  main button, and a button that deletes is never the main one.
- **R10.** On a page that says when the cache was last refreshed ("Today", "To do", "What HERMES sees", "Work items",
  "Themes", "Releases", "Report"), the title stands with the line under it and, beside them, the buttons of the
  page, which go under them
  when the width lacks. The line names the project and its tracker (R5), then says " · last refresh <yyyy-MM-dd
  HH:mm>", the time in the monospace, or " · never refreshed". Where the page can refresh the cache ("To do",
  "What HERMES sees", "Work items", "Releases"), "Refresh" is the first of the buttons, a text button of the theme
  (`work-queues.md` R25). A
  download of the page stands there too, as a link with the look of a neutral button: "Export as CSV" on "Work items"
  (`backlog.md` R7). "Read the history" follows "Refresh" on "Releases", a neutral button (`storage.md` R26). The
  pages that say no refresh write their title and the line under it in the same block: "Categorise"
  (`categorisation.md` R10), "Release notes" and a draft (`release-notes.md` R5, R7). The links that leave a page
  stand beside its title as neutral buttons too: "All themes" and "Its work items" on the report of a theme
  (`themes.md` R8), "Export as PDF" and "Back to the drafts" on a draft (`release-notes.md` R7). "Links" has its title
  in the same block, with "Synchronise the requests" beside it, a neutral button, when the key of the request tracker
  is known (`links.md` R3, R10). "Synchronise" has its title in that block too, with its two buttons beside it,
  "Synchronise everything" and "Preview the synchronisation" (`dependencies.md` R30), and its two other pages their
  way back beside the title: "Back to "Synchronise everything"" on the preview (`dependencies.md` R30, R31), "Back" on
  the page of what was held back (`dry-run.md` R8). The edit page of a work item has its title in that block, with
  "Back to the work items" beside it (`backlog.md` R8). The file of the roles is such a link too, under their list, as
  "Roles" has no line under its title (R5, `roles-permissions.md` R12). "Features" has under its title, in that block,
  the sentence that says what it holds, and beside them "Take the tour", a neutral button (`feature-guide.md` R10).
  The title that opens a page stands at the padding of the page, 32 px under the header, and what follows the
  title, a form, a card, a sentence, stands 20 px under it, on every page. The card of a step of the guided tour,
  when the page shows it, takes the place of the title, which stands 24 px under it (`feature-guide.md` R12).
- **R11.** When a page shows key numbers, it shows them in a card of figures of the theme: each number in the
  monospace over its name, a note beside the number when it has one, in a chip when it calls for attention (R8). A
  figure that is a day is never cut in two: on a narrow screen it takes the width of two figures. What the figures
  rest on is said under them in the same card, after a separator, in the secondary colour ("Releases",
  `backlog.md` R15; the dashboard of a version, `forecast.md` R17, whose card starts with its answer, in a larger text,
  and names each of its rows). "Categorise" has its figures too
  (`categorisation.md` R10), as have the overview of the themes, which folds the form of a new theme at its end, and
  the report of a theme (`themes.md` R4, R8, R11). When a page folds a part, the part is a folded panel of the
  theme: a title, then a line in the secondary colour that says what the panel holds, and, but for the runs of
  "Sync log" and the sections of "Settings", an identifier by which an address leads to it (`feature-guide.md` R2). The
  folded panels come after the content ("To do", `work-queues.md` R22, R38 to R40; "Releases", `backlog.md` R15,
  `forecast.md` R28), or
  under the figures they explain ("By when, really?", "What if" and "Where this comes from" on the page of a release,
  `machine-learning.md` R48, R49, R66), or
  above the list when the content is a list without an end in sight: between the filters and the list on "Work
  items" (`backlog.md` R1, R6), above the table on "Themes" (`dependencies.md` R37). Panels that follow one
  another above a list stand side by side on one row, each as wide as the others and never narrower than
  `panel-min`, so that three closed panels take one line and not three; an open panel takes the whole row, and the
  line of a closed one is cut with an ellipsis rather than push its neighbours. On "Links" the name of a figure is
  the link to the list that the figure counts (`links.md` R17); the form of a new link is a panel above the
  tables, and two panels follow them, the workbook and the exports (`links.md` R3, `collaborative-priorities.md`
  R14, `exports-and-sharing.md` R1). On "To do" the name of a queue's figure leads to that queue
  (`work-queues.md` R40). A panel may say on its closed line what calls for attention, in a chip (R8): the
  workbook to import again. The preview of a synchronisation and the page of what was held back count the planned
  writes by kind (`dependencies.md` R31, `dry-run.md` R8); their names are long, and the numbers of a row of figures
  stay on one line when a name takes several. A card that says a state in words, the dry run on "Synchronise"
  (`dry-run.md` R4), is as wide as a text, with its chip beside its title. The runs of "Sync log" are folded panels
  too, the last one open, each with its table (`history.md` R5). "Report" opens on the essentials of its period, the
  period as the line under them (`weekly-report.md` R7).
  Under the title of a page, the sentence that says nothing is there yet ("Nothing was synchronised yet.") stands
  in a frame in dashes, as wide as the page, in the place of what will come.
  The element that the address of a page names, a panel or not, has the outline of the focus, and the script of the page
  opens the panels that hold it; the content that the skip link leads to (R26) has none, since it is the whole page. A
  list that is empty leaves its identifier to the sentence that says so.
- **R12.** When a page filters a list, its filters stand on one line above the list, which wraps when the width
  lacks: a filter with a few values that the page can count is a segmented row of the theme, each segment with its
  count in the monospace and the active one pressed, whose segments wrap too when the page is narrower than the row;
  the other filters are lists, then the search field when the page has one, then "Filter". On a phone, those of "Work
  items" are folded (R30).
  In a table of work items or of releases, a number, a version and a day are in the
  monospace and stay on one line, a text that starts with a day has that day alone in the monospace, its other days
  staying on one line too, and each label is a plain chip. "Work items" is the first page that does both (`backlog.md` R2, R4); "Releases" follows for its
  table (`backlog.md` R15), "Categorise" for both (`categorisation.md` R10), the pages of the themes for the labels
  and the numbers outside the block that is copied (`themes.md` R4, R5, R8), those of the release notes for the
  parents, the sections and the last save (`release-notes.md` R5, R7), and "Links" for both (`links.md` R3, R18):
  there a filter of several values is a menu (R13), the views are the segmented row, without counts, and the words
  that name the row stay with it when the line wraps. "Report" chooses its period on such a line, made of two forms:
  its sliding windows as the segmented row, without counts, then the two dates of a free range; its tables and its
  lists follow the rule of the monospace and of the chips (`weekly-report.md` R1, R5, R7, R9, R10). On "Roles" each
  right of a role is a plain chip, as a label is (`roles-permissions.md` R12).
- **R13.** When a page offers several values of one filter, or the forms of one row of a table, it puts them in a
  menu, which works without script: a name that opens a panel over what follows, under the name, or against the end
  of the line for the menu of a row. In the line of the filters the name is drawn as a field, followed by the values
  that are chosen, in the secondary colour; the panel lists one box per value, and scrolls when the list is long. In
  a window under 40rem, a menu of the filters has a line of its own, and its panel is no wider than that line (R17).
  In a list, the panel is no wider than its line at every width.
  The menus of a page share a name, so that a browser that knows it keeps one of them open at a time; the others
  let several stay open. An open panel is drawn above the header of a table. The name of the menu of a row is a
  short word in the colour of a link, without the mark of a folded part, with a label that says the row for who
  does not see it ("Edit the link of request #<number>"). In a
  table that scrolls in its card (R17) the menu of a row opens inside its cell, which the card scrolls to, since
  the card would cut a panel drawn over it. "Links" is the first page with both (`links.md` R3, R18); the rows of
  "Releases" and of "Themes" open their forms in such a menu too (`backlog.md` R15, `themes.md` R11), so that an
  open form changes neither the height of its row nor the width of the page.
- **R14.** When something leaves the application, a list copied into a mail (`work-queues.md` R33), the table for an
  e-mail or the PDF of the links (`exports-and-sharing.md` R4 to R7), it is written on a light sheet in the light
  colours of the suite theme, as a mail or a PDF has no dark theme to follow: the colour of the text, the secondary
  colour for what is quieter, the separator for the lines of a table, the colour of the page behind the head of a
  table and a shaded row, the fill behind the row that names a group, the accent for a link, red for what is wrong,
  and the tint of a selection behind a highlighted row. The values are read by the name of their token from the
  tokens of the `wip` pin, as the PDF of a release note reads them (`release-notes.md` R12): no file of the
  application types a colour of a page or of a document by hand. The colour of a theme label created on the tracker
  is data, not a style (`themes.md` R12).
- **R15.** Every column of a table of data has a kind, which gives it its width and the way it breaks, so that a
  table shares its width by what its columns hold and not by the length of their headers:
  The table of the meanings of the labels has a circle for each meaning, and in a card under 76rem each label is a block
  (`label-words.md` R13).

  | Kind | What it holds | Rule |
  |---|---|---|
  | main | the title or the name that says what the row is, with its secondary lines | wraps anywhere, except inside a day; takes the room the others leave; 16rem at least, 12rem in a card under 56rem, 8rem under 36rem |
  | key | a number, a version, an identifier | one line, as wide as its contents |
  | date | a day, or a day and what follows it | the day on one line, 6rem at least, even while the column is empty; words wrap under it |
  | state | one chip | one line |
  | number | a figure to compare down the column | one line, right-aligned, tabular figures |
  | text | a name, a short free text | wraps; 9rem at least, no least width in a card under 56rem |
  | labels | chips | the chips wrap and never widen their column; 12rem at least; a chip longer than 16rem, or than its cell, is cut with an ellipsis, its whole text in its title; a state in the words of HERMES, "development done", takes two lines instead |
  | progress | a bar and its percentage | the bar takes the room, 3rem at least, with its percentage beside it and what the row adds under them; 9rem at least, no least width in a card under 56rem; the percentage without its bar under 36rem, on one line with what the row adds once folded |
  | actions | a link or the forms of the row | one line; the name is the word of its column, "Edit", with a label that says the row (R13); forms opened in the cell wrap, and closed they take no width |
  | controls | the fields of a row | the fields wrap in the cell, each under its name; 20rem, or half of the card when it is narrower; in a card under 36rem the row is a block, what names it then its fields, and the table shows no header; a value suggested for a field stands over it (`machine-learning.md` R29), and the fields of that row start on the same line |
  | check | the box of a row | the box alone |

  A header wraps, stands on the last line of its row and never asks for more than its longest word. A cell has 8 px
  on each side, 16 px against an edge of the card. A table of data is every table of a page but the ones a copy
  takes (R14), which keep their inline styles. A column that names no kind is a text. The tables that a page still
  writes cell by cell, those without a rank (R16), give their columns no kind yet: their cells wrap as a text does,
  without a least width, and they follow R17.
- **R16.** A column may have a rank from 2 to 5; a column without one is always shown. When the card of the table is
  narrower than 36rem, the columns of rank 2 and over fold; under 56rem those of rank 3 and over; under 76rem those
  of rank 4 and over; under 96rem those of rank 5. A folded column is not drawn, and its value is shown in the
  main cell of the row, on a secondary line, as its name then its value, which wrap as one; the chips of a folded
  column of labels come last, on their own line, and they and the link of an action say what they are without a
  name. A line under a value (R20) follows it there, after a point. Nothing a row says disappears: the page writes the
  value in its column and in the main cell, and the stylesheet draws one of the two at every width, never both. An
  empty value writes no line, nor does the dash of a value that a row lacks (`backlog.md` R5), nor a value that the
  row always says elsewhere: the tracker of a work item, which its number names (`product.md` R43). The main column, a
  column of controls and the box of a row never fold: a field cannot be written twice. The widths are those of the
  card, not of the window, so that a table in a folded panel follows its own room. The ranks of the tables that fold:

  | Table | Always | Rank 2 | Rank 3 | Rank 4 | Rank 5 |
  |---|---|---|---|---|---|
  | "Work items" | box, number, title | state, edit, the chance to be closed | priority, milestone | theme, assignee | other labels, updated, the tracker when the product has several |
  | "Releases" | title, progress, edit | risk, projected end | due date | remaining, cautious date | the tracker when the product has several |
  | "Themes" | name, progress, edit | open | by state | the tracker when the product has several | |
  | "Categorise" | work item, fix | score | the tracker when the product has several | author, created | |
  | "Bottlenecks" | state, median age | open, oldest age | oldest work item | | |
  | "Stuck work items" | item, age | state, level | release, first day to leave the state | second day | |
  | "Product", trackers | tracker, open | closed, next release | access, last reading | provider | |
  | "Product", waiting | item, blocked by, days | state, release | assignee | | |
  | the releases of the product | name, probable end | progress, remaining, due date | scope growth | state | trackers |
  | the trackers of a product release | tracker, cautious date, ends last | remaining, median date | | | |
  | "Report", period statistics | indicator, change | this period, previous period | | | |
  | "Report", slices | days; created and closed when the product has one tracker | created and closed, with the part of each tracker, when it has several | | | |
  | "Report", ongoing releases | release, risk | projected end | due date, cautious date, remaining, the tracker when the product has several | | |

  The other tables have no rank yet: they follow R15 and R17.
- **R17.** No page scrolls sideways, at any width of the window from 360 to 1920 px, whatever its rows hold: a title
  of 150 characters, five scoped labels, full names, a label of 60 characters without a space, a folded panel open.
  Every table of data stands in a card, a region that the keyboard reaches and that is named by the caption of its
  table, or by the heading it follows. When a table is still wider than its card after R15 and R16, the card scrolls
  sideways and the page does not: the first column stays in view, with the number that follows a box, and a shade
  on the right edge says that more waits there. The header of a table stays in view while its rows scroll: against
  the top of the window when the table fits its card, which the script of the page finds and marks; against the top
  of its card otherwise, and without script, the card being never taller than the window. `tools/layout_check.mjs`
  opens every page of the navigation of the demo, and the form of the first blocked work item (`backlog.md` R13), in a browser
  at 360, 683, 960, 1280 and 1920 px, as the demo gives them, with the long contents above written into their tables,
  then with every menu and every form of a row opened, and fails when a page, or the card of a table that folds (R16) on
  "Work items", "Releases", "Themes", "Categorise" and "Report", scrolls sideways, a card in a closed panel being measured with its
  panel open; a form opened in a row may scroll its card, never the page. It opens the table of the
  features at the same widths, and follows each of its links to an element of a page (`feature-guide.md` R1, R2). It
  takes the guided tour from its first step to its last at 360 and 1280 px, by the buttons of its cards
  (`feature-guide.md` R12). CI runs it on the packaged application it starts on the demo (`build.md` R8).
- **R18.** A page whose main content is a table of eight columns or more, "Work items", "Releases" and "Themes",
  is as wide as the window up to 100rem; the other pages keep 76rem. Its header, its figures, its panels and its
  table share the same edges, and its figures do not spread: each is 14rem wide at most, so that a number stays
  near its neighbours. A text keeps the measure of the theme.
- **R19.** The fields of a form are aligned: a name and its field are a row, the names in one column of 14rem, the
  fields in the next, each as wide as what it holds: 24rem for a name, labels or a password; 10rem for a day or a
  number; a list as wide as its longest choice, 8rem at least; 40rem for a field that its page declares long (an
  address, a path, a title), a list of several choices or a text of several lines. A field is never wider than its
  line. A box that follows a field starts where the fields do. Under 40rem of width the name stands over its
  field. A button keeps the width of its words; one that is longer than its line takes two, with room above and under
  them. A group of fields has the edges of what stands above it. In a group of fields, a line of several fields, the change of
  several work items, puts them side by side, each under its name and as wide as its column, in columns of 18rem at
  least. A field in a cell of a table is as wide as its column, 4rem at least, 8rem when it suggests values, and
  the column of a rank or of a weight asks for 6rem; the fields of a form opened in a cell stand under their names,
  13rem wide or half of the card when it is narrower. The lines of the filters (R12) keep their layout: there the
  search field takes the room the line has left, from 14rem to 24rem, and "Filter" stays beside it. The settings of
  the profile keep theirs too, the name, what it changes, then the field (`settings.md` R7).

  The name of a group of fields stands at the top of its card, and what the group holds under it. The boxes of a
  choice among several, the themes of a work item, are on a grid of columns of 10rem at least, each box beside its
  name. On "Settings", the origin of a secret stands under its name, in the secondary colour, so that the name of a
  variable is not cut in the column of the names.
- **R20.** A text has the look of its role, so that a reader tells what names a thing from what explains it. The
  titles, the figures, the folded panels, the chips and the navigation are the theme's (theme R11); the
  application's stylesheet gives the other roles theirs, each from the tokens of the theme:

  | Role | Size / line | Weight | Colour |
  |---|---|---|---|
  | the page title on a screen under 40rem | 24/32 | bold | text |
  | the caption of a table | 14/20 | semibold | text |
  | a column header | 12/16 | semibold | secondary |
  | the first line of the cell that names a row (the main column, R15) | 14/20 | medium | text |
  | any other cell | 14/20, tabular figures | regular | text |
  | a line under the first line of a cell, and the line of a folded value (R16) | 12/18 | regular | secondary |
  | a note: what figures rest on, how a list is built, the help under a field | 12/18 | regular | secondary |
  | the sentence of an empty list or section ("None.", "No link recorded.") | 14/20 | regular | secondary |
  | the name of a field | 14/20 | medium, regular beside a box | text |
  | what qualifies the name of a field ("(required)") | 12/16 | regular | secondary |
  | the key of a setting, the name of an environment variable | 14/20, monospace | bold | text |
  | a field, on a screen under 40rem | 16/24 | regular | text |

  The monospace is for what is compared in a column or copied as it is: a number of a work item or of a request, a
  version, a day and a time, a lone number of a numeric column, the count of a segment, a key, a path. A number
  inside a phrase ("5 of 6", "83 %", "1 (≈ 0.8 units)") stays in the text face with tabular figures, and a label is
  never in the monospace. Inside a role of 12 px the monospace has the size of the text around it; no text of a
  page is smaller than 12 px, what a copy takes apart (R14). A page writes no upper case and no italic of its own.
- **R21.** What says nothing recedes. A value that is zero or empty ("0", "0 %", "–", "=", "n/a") is in the
  secondary colour: in a card of figures, the number and its note; in a table, the cell of a numeric column and the
  bar at 0. A zero that is a problem is not told by its colour: the chip of its row says it (R8). A label of the
  tracker is a quiet tag, the set-in ground with a hairline ring, so that a filled chip is always a state that
  HERMES tells (R8); it shows its scope, what the label holds up to its last "::", or the prefix of the theme
  labels of the profile, in the secondary colour, and its value in the colour of the text: "state::" then "review".
  A label without a scope is its value alone.
  In a column, or a line, whose heading names the scope, the state and the priority of "Work items", the workflow
  state of the report, the states of a theme, the value alone is written, "review", and the whole label is its
  title: the state of an item in a filled chip, as a state; the count of a state of a theme in a quiet tag.
- **R22.** A theme has a dot of its colour before its name, wherever a page names it as a theme: its row in the
  overview of the themes and the title of its report (`themes.md` R4, R8), and the tag of its label in a table
  (R21). The dot is 8 px wide and never fills a chip: a filled chip is a state. The colours are five tokens of the
  theme, `kind-1` to `kind-5`, given to the themes of the first level in the alphabetical order of all the themes
  of the project (`themes.md` R1), whatever the list a page shows; a theme of a deeper level has the dot of its
  first level; from the sixth theme of the first level the dot is in the secondary colour. The name always follows
  the dot: the colour alone says nothing. Nothing else has a hue of its own: a priority, a completeness and a state
  of the workflow are ordered, not named.
- **R23.** A bar of progress is drawn by the stylesheet, the same in every browser: 6 px high, rounded, its track
  in the fill colour, its value in the secondary colour. It takes a colour only when its row has a state that R8
  tells with that colour: green when what it measures is done, red when it is late or overloaded, amber when it is
  at risk. The bars of the table of the milestones follow the risk of their release (`forecast.md` R16); those of
  the themes are green at 100 % (`themes.md` R4); the others stay neutral. A bar is never alone to say something:
  its percentage is beside it (R15), and the chip of its row says the state. It stays the element that tells its
  value to assistive technologies.
- **R24.** The first row of the header is a band in the deep blue of the suite, `brand`, across the whole width of
  the window, the same in the light and in the dark theme: the logo of HERMES, of the size `logo` (28 px) and in its own
  colours, then the name "HERMES" in `on-brand`; the headings in
  `on-brand-2`, the one of the page shown in `on-brand` with a line of 3 px under it, a heading under the pointer in
  `on-brand`; the session in `on-brand-2`, and its button, "Sign out" or "Quit", in `brand-raised` with its word in
  `on-brand`; the focus ring of what stands on the band in `on-brand`. A greyed heading keeps the opacity the theme
  gives a greyed entry. A chip of the band (R4) keeps its tint when it has one; one with an outline has its word in
  `on-brand` and its ring in `on-brand-2`. The second row and the page keep the colours of the page, and the
  current page of the second row keeps the accent. The band wraps as the row did, and its edges are those of the
  window while its contents keep those of the page (R18). The pages without a header, the sign-in, the first start
  and the page that unlocks an installation, have no band. In a shared view the band is there too.
- **R25.** A French page follows the typography of French: where a text of the catalogue has a space before ";",
  ":", "!" or "?", the page writes a narrow no-break space (U+202F), and a no-break space (U+00A0) after "«" and
  before "»", so that none of them starts or ends a line alone; an apostrophe between two letters is the
  typographic one, "’". The mark is one that ends its word: a space, a closing bracket, a closing quotation mark
  or the end of the text follows it. The catalogue keeps ordinary spaces and its own apostrophes: the change is
  made where a page reads a text (`work-queues.md` R35). What the profile and the tracker bring, a title, a
  comment, a name, is written as it is. A page in English changes nothing, and neither does a file that HERMES
  gives to download or a line written to the terminal.

  Where a page composes a name and what follows it around a colon, it writes the colon of its language, with the
  narrow no-break space in French. A count of one is in the singular, in both languages ("1 optionnelle"). A count of
  1,000 or more has its thousands apart as its language writes them: "1,756" in English, "1 756" in French, with the
  narrow no-break space. A number with decimals that a person reads has the decimal mark of the language, a point in
  English and a comma in French ("24,0 j"): on a page, in the table to copy into an e-mail and in the PDF report.
  What a program reads keeps its point in both: a CSV, JSON or workbook file, the value of a form field, a
  coordinate of a drawing, an address, a line written to the terminal.
- **R26.** Every page has the landmarks of a document: its header in `header`, its content in one `main`, and, as
  the first thing the keyboard reaches, the link "Skip to the content", which leads to `main` and is drawn only
  while it has the focus. A page without a header (the sign-in, the first start, the page that unlocks an
  installation) has its `main` and no such link. Every page ends with a `footer` after `main`, which says the
  version (`skeleton.md` R28).
- **R27.** When a page shows the notice of the last action (`work-queues.md` R25), the notice says whether the
  action failed. The notice of an action that did what was asked is a status, as it was. The notice of an action
  that failed, wholly or for some of what was asked, is an alert for assistive technologies and starts with the
  chip "failed", in red (R8). What to do about a reading that failed follows in the notice, on a line of its own
  (`providers.md` R46), as does what a change leaves to look at, with a link that says where it leads (`backlog.md`
  R17). The action says which it is when it leaves the notice: a refresh or a reading of the
  history that failed (`work-queues.md` R25, `storage.md` R26); a change of a work item, of several, of a milestone
  or of a theme that the tracker refused, for one of several included (`backlog.md` R10, R12, R16, R17,
  `themes.md` R12 to R14); a link that was refused (`links.md` R4); a synchronisation, a dependency run or a held
  write that failed, a request or a work item of several included (`dependencies.md` R30, `dry-run.md` R9). A form
  that HERMES refused before the tracker was asked failed too: a date or a priority that cannot be read, a name
  that lacks, a box to tick that was not, a link that exists already, a dry run forced at the start that a form
  tries to turn. So did, on the other pages, what could not be done: a draft of a release note or one of its
  parents that could not be read, a role that was refused, a profile that was refused or that could not be
  written, a secret that the keyring refused, a passphrase that was not changed, a file or a copy of the learning
  base that could not be saved or restored, an address of the share link that was refused, a restart that would cut
  what HERMES is doing (`desktop.md` R13), a workbook that could not be read. What HERMES could not read by itself,
  which is nobody's action, is an alert of its own at the top of the page (`storage.md` R29).
- **R28.** What a page is there for is on its first screen, when it is opened on the demo in a window of 1280 by 800
  and of 960 by 1000, outside the guided tour, whose card stands above the title (`feature-guide.md` R12). On "Work
  items" of one tracker, none of whose work items is blocked by a later release, the first row of the list is wholly inside the window
  (`backlog.md` R1): those that are blocked come first, on purpose. On "To do", the title of the explanation of how
  the list is built is (`work-queues.md` R32), under what HERMES sees and the figures. The main button of a page (R9) is inside
  the same windows: beside the title on "Synchronise" (R10); in the panel "New link" above the tables on "Links"
  (`links.md` R3); and, where it ends a form longer than the window, in a bar that stays at the bottom of the window
  while the page scrolls: "Save the settings" on "Settings", where the bar follows the form, which its button names, so
  that it shows from the top of the page, whatever stands above the form; "Save" on the edit page of a work item
  (`backlog.md` R8); and the folded panel of the selection on "Work items" (`backlog.md` R11). A main button in a
  folded panel is in sight when the line that opens its panel is. The bar has the raised ground and the shadow of what
  floats, the width of the page, and is drawn above the header of a table and under an open menu; a field that takes
  the focus is scrolled clear of it; at the end of the page it rests in its place in the form. An open panel in a bar
  takes half the height of the window at most and scrolls past that; a row that takes the focus is scrolled clear of
  it.
  The page of the labels keeps "Save" in a bar at the bottom of the window, as "Settings" does, and so does each value of "Suggested
  values" with its two answers (`machine-learning.md` R29), one under the other where the line lacks room.
- **R29.** Under 40rem of width, the header keeps two lines above the second row: the name with the states of the
  installation beside it, at the end of the line, then the headings. Each row of the navigation is one line that
  scrolls sideways, without a scroll bar, and fades at its end, which says that a longer one goes on; a row that fits
  keeps the fade, and the last entry of a longer one can leave it.
  In a browser that runs scripts the entry of the page shown is in sight when the page opens. The session goes under
  the name when the line lacks room, its button on one line, and the states then wrap.
- **R30.** Under 40rem, the lists of the filters of "Work items", its search and "Filter" are folded under the name
  "Filters", after the segments of the state, which stay. The name says how many of them are on, "2 on" (`backlog.md`
  R2). A press or the space bar on it opens them, without script. On a wider window they stand on their line (R12), and
  the name is not there.
- **R31.** When the keyboard reaches a state of the header (R4), its sentence shows under it, over the page, which does
  not move; it is never wider than the window.
- **R32.** The interface, in each language, gives one thing one word (§ Business rules, table of the words), on the
  pages, the titles of the browser, the names read aloud, the messages, the feature table, the tour, the tips, the
  report and the documentation. A retired word comes back in a catalogue only in the keys that the table leaves to
  it.
- **R33.** A heading of the navigation with several pages names an activity, never one of them. With several trackers
  the heading "Report" is "Review" / "Faire le point" and holds "Report" and "Product"; so it is while the load by person is on
  (`machine-learning.md` R34), with "Load" / "Charge" last.

### Business rules and data

- **The navigation**, in this order. The names are those of the interface, in English and in French.

  | Heading | Pages, in order |
  |---|---|
  | Today / Aujourd'hui | the home page |
  | Steer / Piloter | To do, What HERMES sees, Work items, Categorise, Themes |
  | Deliver / Livrer | Releases, Release notes |
  | Connect / Relier | Links, Synchronise, Sync log |
  | Report / Rapport | Report; for a product of several trackers (`product.md` R44) the heading is Review / Faire le point, with Report and Product / Produit; while the load by person is on, with Load / Charge last (R33) |
  | Set up / Configurer | Settings, Roles, Learning |

  Nothing opens under the pointer and no script is needed: the second row is always shown. The addresses of the
  pages do not change. A shared view keeps the headings that still hold one of its pages (`exports-and-sharing.md`
  R11).
- **The words of the interface** (R32). The code, the addresses and the specs keep the words of the trackers
  (`milestone` is the name of a field); the interface says the words of this table.

  | The thing | English | French | Never |
  |---|---|---|---|
  | what the team delivers | release | version | "milestone" / "jalon", but where the reader must find the object in the tracker (help of a setting) or reads what HERMES writes there (lines of a dependency run and of a dry run) |
  | the number of a software, the target version of a request | version | version | "release" |
  | the unit of work of the delivery tracker | work item | fiche | "ticket"; "issue" but where the tracker's own word is quoted |
  | what each synchronisation did (page `/history`) | sync log | journal | "history" / "historique" |
  | what was read in the tracker or recorded of the work items over time | history | historique | "sync log" / "journal" |
- **Red** is for an error, an overrun and a delay; **green** for what is done; the accent for links, the focus
  ring and the current page (theme, direction points 1 and 2). A state is a word, never a colour alone.
- **What a copy takes with it** (the to-do list, the table of the links to copy) keeps its inline styles: a mail
  reads no stylesheet (`work-queues.md` R33, `exports-and-sharing.md` R4). The page shows it as the mail will:
  on a light sheet, in the dark theme too.
- **Bars** (a progress, a count) are neutral, in the secondary text colour, but where the row has a state that a
  colour tells (R23).
- **Hues**: the accent, the three states (R8), the five dots of the themes (R22) and the band (R24). A page adds no
  other, and none of them is the only sign of what it says.

### Errors and edge cases

- **The `wip` submodule is not initialised at build**: the build fails and says to run
  `git submodule update --init`.
- **A browser without scripts, or private browsing without session storage**: the page is shown from its top.
- **A narrow screen**: each row of the navigation is one line that scrolls (R29). The columns of a table fold into the cell that names the
  row (R16), and a table still too wide scrolls sideways inside its card (R17); a block that a copy takes scrolls as
  a whole, and its tables keep the display that the copy takes; a label and its field are never wider than their
  line. The page itself does not scroll sideways.
- **A browser without container queries**: no column folds, and a wide table scrolls in its card (R17).
- **A browser without scripts**: the header of a table stays against the top of its card, not of the window, and
  the menu of a row opens inside its cell, in every card (R13, R17). On a phone, a row of the navigation shows its start,
  whichever its current entry is (R29).
- **A name hidden from the eye inside a card that scrolls** (the label of a menu): the card is positioned, so that
  the name scrolls with its column and never widens the page.
- **A text at twice its size**: the widths of R15 to R19 are in rem and follow it; a window of 1280 px then folds
  as one of 640 px does.
- **An address that only starts like a page** (`/themesque` for `/themes`, `/work-items.csv`): it is not under
  that page, and marks nothing.
- A browser that does not know the shared name of the menus (R13) leaves several of them open; each one still closes
  from its name, and nothing else changes.

- **Several states of the header at once** (an open application in a dry run, which reads the project by itself):
  "Dry run", then "No password", then "Reading the project", so that the two that stay do not move; on a narrow screen
  they stand beside the name and wrap there (R29). A chip wider than the screen, which names several trackers
  (`product.md` R4), takes several lines.
- **A reader who may not read "Synchronise"**: the chip "Dry run" is not a link (`dry-run.md` R5).
- **A page that fits its window**: the bar of R28 is the last line of its form and floats over nothing.
- **A window shorter than the bar and a field** (a phone in landscape with its keyboard): the bar stays; the field
  that has the focus is scrolled above it (R28).
- **A notice of several changes of which one failed**: it is an alert, and its sentence still counts what was
  done (R27).
- **More than five themes of the first level**: the sixth and the following ones have the neutral dot (R22); their
  names tell them apart, as they do for a reader who does not see the hues.
- **A theme created or deleted**: the dots follow the alphabetical order, so the colour of a theme may change that
  day (R22); nothing is stored.
- **A label that is only a scope** ("state::"), or that starts with "::": it is written whole, as a value (R21).
- **A value that is zero and is the point of its row** (0 of 4 done on a late release): it recedes as any zero; the
  red chip of the row says the delay (R21, R8).
- **A browser that does not draw the bar as R23 says** (an older engine): the native bar is shown, in the neutral
  colour; its percentage is beside it.
- **Forced colours** (a high-contrast mode of the system): the band, the dots and the bars take the system's
  colours; every word and every percentage is still there.
- **A French text that holds code** (an option such as `--dry-run`, a key, a path): R25 changes the spaces before a
  punctuation mark and the apostrophes only; a code that holds neither is unchanged, and a time such as "16:43"
  has no space to change. A scoped label written after a space (" ::1"), a mark glued to its word ("fini;") and a
  quoted word ('x') are left as they are.

### Non-functional requirements

- **No third party** (theme R8): fonts, stylesheets and scripts come from the application.
- **Accessibility**: the contrasts are those of the tokens (theme R6); the focus ring on every control; the
  navigation is a labelled list, and the current page is said to assistive technologies. Every pair of a text and
  its ground that the application forms itself is at 4.5:1 at least, and every mark (a dot, the value of a bar on
  its track) at 3:1, in both themes (R21 to R24).

### Success criteria

- R1, R2: each asset served with its type, the fonts named by the tokens among them; served without a sign-in and
  in a shared view; nothing written, nothing outside the folder (`ThemeTest.kt::servesTheTheme`).
- R3: every page of the demo loads the three stylesheets in their order and the script, and nothing from another
  origin (`ThemeTest.kt::everyPageLoadsTheTheme`).
- R4: the header of a page: name, headings and their first pages, second row, the two marks, greyed entry and
  greyed heading, session (`ThemeTest.kt::showsTheHeader`); the home page and a heading with one page, a page under
  a page of the navigation, a page outside it (`ThemeTest.kt::marksWhereTheReaderIs`); the header looked at in
  Chromium at 1280 and 360 px, light and dark, on the demo (manual check, 2026-12-24); the chips of the first
  row, each alone and together, with their sentences and their links, and no sentence under the navigation
  (`ThemeTest.kt::showsTheStatesOfTheInstallationAsChips`; each chip on its pages by the tests of `dry-run.md` R5
  and of `roles-permissions.md` R4).
- R5: the application's stylesheet reads only tokens, and every token it reads exists
  (`tools/test_application_theme.py::ApplicationThemeTest.test_stylesheet_reads_only_tokens`); no page but the three
  that hold a copy writes an inline style, and the two drawings are sized by the stylesheet
  (`tools/test_application_theme.py::ApplicationThemeTest.test_pages_write_no_style_of_their_own`); the rows of the
  navigation are components of the theme at the pin, and the stylesheet only draws the line under the second and
  the colours of the first on the band (R24)
  (`tools/test_application_theme.py::ApplicationThemeTest.test_navigation_rows_come_from_the_theme`); the cards of
  the application have the hairline edge
  (`tools/test_application_theme.py::ApplicationThemeTest.test_cards_have_an_edge`); the project line under the title of
  the pages that read the project, and none on the settings, the roles and the learning page
  (`ThemeTest.kt::mutesTheProjectLine`); the learning page, with the path of its copies, measured in Chromium at 360 px,
  not wider than the screen (manual check, 2026-12-25); the pages looked at in Firefox at 1280 and 360 px, light and
  dark (manual check, listed in the pull request).
- R6: the position kept after a form and after a link to the same page, not after a link to another page (manual check
  with the script run on a stand-in page, listed in the pull request); "Settings" from its top after a save that was
  accepted and after two that were refused in a row (manual check in Firefox, 2026-12-27).
- R7: the header of a shared view carries the mark, the stylesheet hides the forms and the edit links under it, with
  a folded panel and a menu that hold nothing else, and the banner follows the header
  (`ThemeTest.kt::hidesTheFormsOfASharedView`).
- R8: a done release, one at risk, a late end and an overload with their chips, the two coloured bars and the third
  left alone (`MilestonesPageTest.kt::chipsTheRisks`); a change for the worse in its amber chip, one for the
  better as a text (`ReportPageTest.kt::chipsAChangeForTheWorse`); the verdict of the go/no-go, by the test of
  `forecast.md` R20; the chips of "Links", by the tests of `links.md` R10 and R16; the chip of the dry run, by the
  test of `dry-run.md` R4; the chips of "Sync log", by the test of `history.md` R5; the chips of "To raise", by the
  test of `weekly-report.md` R9; the chips of a role, by the test of `roles-permissions.md` R12.
- R9: the main button of each page of the demo, of a draft, of the sign-in page and of the settings of a profile
  kept in a file, and none on the pages that only read (`ThemeTest.kt::showsOneMainButtonAtMost`).
- R10: the title, its line and the buttons of the five pages, "Refresh" as a text button on three of them, and the
  last refresh in the monospace once the cache was refreshed (`ThemeTest.kt::showsTheTitleOfAPage`); the stylesheet
  lets the buttons go under the title
  (`tools/test_application_theme.py::ApplicationThemeTest.test_title_and_buttons_wrap`). The file of the roles as a
  neutral button, by the test of `roles-permissions.md` R12.
- R11: a card of figures and a folded panel as the theme's components, with the number, its name, its note, the note
  that is a chip, the day that is marked as one, the title of the panel and its line
  (`ThemeTest.kt::showsFiguresAndFoldedPanels`); the stylesheet sets what the figures rest on apart, under a
  separator, keeps a day whole, on two columns on a narrow screen, keeps the numbers of a row on one line and a card
  of state as wide as a text
  (`tools/test_application_theme.py::ApplicationThemeTest.test_method_under_the_figures`), and lays the panels
  above a list on one row, an open one across it, the line of a closed one cut
  (`tools/test_application_theme.py::ApplicationThemeTest.test_panels_side_by_side`); "To do", "Work items",
  "Releases", the dashboard of a version, "Categorise", "Themes", the report of a theme, "Links", "Synchronise",
  its preview, "Writes held back", "Sync log" and "Report" looked at in Chromium at 1280 and 360 px, light and dark,
  on the demo (manual check, listed in the pull request); a figure whose name is a link, by the test of `links.md`
  R17; the figures of the report, by the test of `weekly-report.md` R7; the identifiers of the panels, their outline and
  their opening, by the checks of `feature-guide.md` R2.
- R12: the filters of "Work items" in one form, the state as a segmented row with its counts in the monospace, and
  the monospace and the chips of its table (`ThemeTest.kt::showsFiltersOnOneLine`); the day a text starts with in
  the monospace, its other days on one line, the rest as text (`ThemeTest.kt::writesTheDayOfATextInTheMonospace`); the stylesheet lets the line
  and a row of segments wrap, keeps a day on one line, never shows a hidden button and takes the forms of a line of
  several forms as its pieces
  (`tools/test_application_theme.py::ApplicationThemeTest.test_filters_wrap`); the period of the report, by
  the test of `weekly-report.md` R1.
- R13: a menu as it is written, with the name its kind shares, its label and its panel, at the start and at the end
  of the line (`ThemeTest.kt::writesAMenu`); the stylesheet draws the panel over what follows, above the header of a
  table, at the end of the line for the menu of a row, inside the cell in a card that scrolls, no wider than its line
  in a list, and gives a menu of the filters its own line under 40rem
  (`tools/test_application_theme.py::ApplicationThemeTest.test_menu_opens_over_what_follows`); a menu of filters
  and the forms of a row opened in Chromium at 1280 and 360 px, light and dark, on the demo, one open at a time
  (manual check, listed in the pull request).
- R14: no source of the application writes a colour in a style but the default colour of a theme label
  (`tools/test_application_theme.py::ApplicationThemeTest.test_documents_type_no_colour`); the colours of the copied
  list, by the test of `work-queues.md` R33; those of the table for an e-mail and of the PDF of the links, by the
  tests of `exports-and-sharing.md` R5 and R7; the copies opened in a mail client (Thunderbird 162, on
  2026-12-27) and the PDF read on a page (manual checks, #172).
- R15: a column written with its kind, a header and a cell alike, and a column without one as a text
  (`TablesTest.kt::writesAColumnWithItsKind`); the stylesheet gives each kind its rule and its least width from the
  tokens, lets a header wrap and cuts a long chip
  (`tools/test_application_theme.py::ApplicationThemeTest.test_columns_by_kind`).
- R16: a column with a rank and the line of its value in the main cell, the chips of the labels last, no line for
  an empty value, none for controls (`TablesTest.kt::writesAFoldedValueInTheMainCell`); the ranks of the four widest
  tables on their pages, each ranked column with its line in every row, and no line that holds a field, a form or an
  identifier (`TablesTest.kt::ranksTheColumnsOfTheWidestTables`); those of the report, for one tracker
  (`ReportPageTest.kt::foldsItsTables`) and for several (`ProductPagesTest.kt::foldsThePartsOfTheTrackers`);
  the stylesheet folds each rank under the width of its token, hides the column and shows the line, and never both
  (`tools/test_application_theme.py::ApplicationThemeTest.test_columns_fold_under_the_widths_of_the_tokens`).
- R17: every table of data of the pages of the demo in its card, a named region that the keyboard reaches, and a table
  that a copy takes outside one (`TablesTest.kt::putsEveryTableOfDataInItsCard`); the stylesheet lets the card scroll
  and not the page, keeps the first column and the header, positions the card and limits it to the window, and opens the
  menu of a row in its cell there
  (`tools/test_application_theme.py::ApplicationThemeTest.test_table_scrolls_in_its_card`); the pages measured in a
  browser at the five widths, with the demo's contents, the long ones, then every menu and form opened, none scrolling
  sideways (`tools/layout_check.mjs`, run by CI and listed in the pull request); the step of CI that runs it on the
  packaged application, with the driver of the lockfile, and stops the application
  (`tools/test_ci.py::CiTest.test_layout_check_runs_on_the_packaged_application`); the header of a table against the
  window with the script and against its card without (manual check, listed in the pull request).
- R18: the three wide pages marked, the others not (`TablesTest.kt::widensThePagesOfWideTables`); the stylesheet
  gives them the wide maximum and keeps their figures together
  (`tools/test_application_theme.py::ApplicationThemeTest.test_wide_pages`).
- R19: the stylesheet aligns the names and the fields of a form, sizes a field by what it holds, puts the name over
  the field on a narrow screen, the fields of a change of several rows side by side and a field of a cell at the
  width of its column, and gives the search the room of its line
  (`tools/test_application_theme.py::ApplicationThemeTest.test_forms_on_a_grid`); the search and "Filter" written
  as one piece of the line (`ThemeTest.kt::showsFiltersOnOneLine`); the forms of the edit page of a work item, of
  "Roles", of "Settings", of "Releases" and of the change of several work items looked at in Chromium at 1280 and
  360 px, in French (manual check, listed in the pull request).

- R20: the stylesheet gives each role of the table its size, its line, its weight and its colour from the tokens,
  the monospace its tabular figures and the size of the text around it in a note, and the two rules of a screen
  under 40rem (`tools/test_application_theme.py::ApplicationThemeTest.test_type_by_role`); the first line of a main
  cell, a line under it, a note, an empty sentence, a qualifier and a key written with their role
  (`ThemeTest.kt::writesTheRoleOfATextInItsMarkup`); no text under 12 px on a page of the demo, what a copy takes
  apart, at the five widths (`tools/layout_check.mjs`, which lists such a text); "Work items", "Releases",
  "Report" and "Settings" looked at in light and dark at 1280 and 360 px, in French (manual check, listed in the
  pull request).
- R21: a figure and a cell at zero or empty written as receding, a number that is not zero left alone
  (`ThemeTest.kt::recedesWhatSaysNothing`); a scoped label, a theme label, a label without scope and a label that
  is only a scope, each as its tag (`TablesTest.kt::splitsTheScopeOfALabel`); the stylesheet draws the tag and the
  receding value from the tokens, and no chip but the three states has a hue
  (`tools/test_application_theme.py::ApplicationThemeTest.test_quiet_values_and_label_tags`);
  the value alone of a label under a heading that names its scope, the whole label in its title
  (`TablesTest.kt::writesTheValueOfAScope`; on the pages, by the tests of `backlog.md` R4, `themes.md` R4 and
  `weekly-report.md` R9).
- R22: the first five themes of the first level with their dot in alphabetical order, a sub-theme with the dot of
  its first level, a sixth theme and a theme filtered alone with the neutral and the same dot
  (`ThemesPageTest.kt::dotsTheThemes`); the stylesheet draws a dot of 8 px from the five tokens and never a ground
  (`tools/test_application_theme.py::ApplicationThemeTest.test_dots_never_fill_a_chip`).
- R23: a release that is done, one at risk, one overdue and one on time with their bar, and a theme at 100 %
  (`MilestonesPageTest.kt::coloursTheBarOfARelease`, `ThemesPageTest.kt::dotsTheThemes` for the theme); the
  stylesheet draws the track and the value for both engines and colours the three states only
  (`tools/test_application_theme.py::ApplicationThemeTest.test_bars_are_drawn_by_the_stylesheet`); the bars looked
  at in Chromium and in Firefox (manual check, listed in the pull request).
- R24: the header written with its band around the first row, on a page, in a shared view, and none on the sign-in
  page (`ThemeTest.kt::drawsTheHeaderAsABand`); the stylesheet gives the band, the name, the headings, the current
  one, the session, its button and the focus ring their tokens, and leaves the second row alone
  (`tools/test_application_theme.py::ApplicationThemeTest.test_band_of_the_header`); the header looked at in light
  and dark at 1280 and 360 px, with a greyed heading and with the keyboard (manual check, listed in the pull
  request).
- R21 to R24: the contrast of each pair the application forms itself, computed from the tokens of the pin in both
  themes: the three texts of the band, the two texts of a label tag at rest and on a row under the pointer, a
  receding value on a card, on the head of a table, on a row under the pointer and on the page, the four colours
  of a bar on its track, the five dots on a card, on the head of a table, on a row under the pointer and on the
  page (`tools/test_application_theme.py::ApplicationThemeTest.test_contrast_of_the_pairs_of_the_application`).
- R25: a French text with each of the four marks, with quotation marks and with an apostrophe, a text with a time
  and an option, an argument that comes from the tracker, and the same keys in English
  (`TextsTest.kt::writesFrenchPunctuation`); no text of the French catalogue reaches a page with an ordinary
  space before one of the four marks or inside quotation marks, nor with a straight apostrophe in a word, and the
  words of a file are those of the catalogue (`TextsTest.kt::writesFrenchPunctuation`, on the catalogue itself).
  A number with one or two decimals and a priority are written with a point in English and a comma in French
  (`TextsTest.kt::writesDecimalsInTheLanguageOfThePage`); the figures of a French report, those of its sentences
  included, have the comma (`ReportPageTest.kt::writesTheFiguresOfAFrenchReportWithAComma`), as do the priorities of
  the table to copy and of the PDF report, the CSV file keeping the point
  (`LinkExportsTest.kt::writesPrioritiesInTheLanguageOfThePage`).

- R26: `header`, one `main` and the link first on every page of the navigation, `main` without the link on the
  sign-in page (`ThemeTest.kt::wrapsEveryPageInItsLandmarks`); the stylesheet draws the link only with the focus
  (`tools/test_application_theme.py::ApplicationThemeTest.test_skip_link_shows_with_the_focus`).
- R27: the notice of an action done as a status, of one that failed and of a change of several of which one
  failed as an alert with its chip, a notice shown once and nothing without one
  (`ThemeTest.kt::saysWhenANoticeFailed`); what to do after it, by the tests of `providers.md` R46; each action that
  fails is read as an alert by the test of its own requirement, in its spec; the edit of a work item whose link write
  failed while the rest was written (`BacklogEditTest.kt::saysALinkThatCouldNotBeWritten`).
- R28: on the demo, at 1280 by 800 and 960 by 1000, the first row of the list of "Work items" of the app, above its bar, the
  title of the explanation of the list of "To do", and the main button of "Synchronise", of "Links", by the line of its panel, and
  of the edit page of a work item inside the window, and the bar of "Work items" and of the edit page still inside it
  once the page is scrolled to its middle (`tools/layout_check.mjs`, pass "first screen", which names the page, the
  window and the distance when it fails, and measures the button of "Settings" when the page has one: the demo keeps
  no profile file, and shows no form); the bar of "Settings" after its form, with the button that names it
  (`SettingsPageTest.kt::keepsSaveInSight`); the stylesheet keeps the bar at the bottom, on the raised ground,
  above a table header and under a menu
  (`tools/test_application_theme.py::ApplicationThemeTest.test_bar_stays_at_the_bottom`; the panels above a list on
  one row, by the test of R11); the eight pages looked at in light and dark at 1280 and 360 px, with the keyboard on
  "Settings" (manual check, listed in the pull request).
- R29: under 40rem the states come before the navigation, whose rows are one line that scrolls, with a fade that the last
  entry leaves (`tools/test_application_theme.py::ApplicationThemeTest.test_header_on_a_phone`); on each page of the demo
  at 360 px, each row on one line, the entry of the page shown in sight and the states beside the name
  (`tools/layout_check.mjs`, pass "phone").
- R30: the box and its name, with the count of the filters that are on, and the box out of what the form sends
  (`BacklogPageTest.kt::foldsTheFiltersOnAPhone`); folded under 40rem only
  (`tools/test_application_theme.py::ApplicationThemeTest.test_filters_fold_on_a_phone`), opened with the space bar in a
  browser (`tools/layout_check.mjs`, pass "phone").
- R31: the sentence of the chip drawn on its focus, out of the cut of the band
  (`tools/test_application_theme.py::ApplicationThemeTest.test_sentence_of_a_state_on_focus`); shown inside the window at
  360 and 1280 px, by the keys of a person (`tools/layout_check.mjs`, pass "phone").
- R32: no catalogue holds a retired word outside the keys left to it (`WordsTest.kt::noRetiredWordComesBack`).
- R33: in both languages, for a signed-in reader, a shared view and a product of several trackers, no heading of
  several pages has the name of one of them (`WordsTest.kt::noHeadingHasTheNameOfOneOfItsPages`).

### Out of scope

- **A navigation that folds** (the other part of CFG-35): the navigation is two rows at the top that wrap, not a
  side panel; nothing to fold.
- **The rest of the softer look** (#204): one line under the title, the figures of a page in a card, chips in the
  tables, one main button per page, the filters on one line, folded panels, tables that scroll in their card on a
  phone. Approved on three pages (SKOHscripts/wip, `docs/theme/preview/hermes-to-do.html`,
  `hermes-work-items.html`, `hermes-milestones.html`), to do page by page.
- **The rest of the design approved on 2026-12-25** (#242), deferred to #246: the home page of the morning (`skeleton.md`
  R35) and the page of a version (`forecast.md` R17) are done; the words of the navigation remain.
- **The other findings of the audit on reading aids** (#245 leaves them): a title inside the name of a folded
  panel, a caption on the six tables that have none, the first cell of a row as its header, a page with the header
  for an unknown address, the right a greyed entry needs as visible text, "Refresh" on "Themes" and "Report", one
  pattern for every empty list. Each is small and none moves the first screen; to take with the page it belongs to.
- **A link beside the title that opens a folded panel lower on the page**: it needs a script or a browser that
  opens a panel from an address; the panel of a new link stands above the tables instead (R28).
- **The colour that the tracker gives a label**, as the dot of a theme: it cannot be checked for contrast nor told
  apart from its neighbours, and a value of a page would no longer be a token (R22, § Decisions).
- **A hue for a priority, a type or a state of the workflow**: they are ordered or few, and a second set of hues
  would make the page a rainbow (R22).
- **The key figures in the text face**: they keep the bold monospace approved on 2026-12-24, with its dotted zero.
- **A mark on a ticked row, the verdict "no" of a go/no-go in red, quieter lines in the burn-up**: proposed by the
  audit, small, and not in the lot (#244); to take with the page they belong to.
- **Typographic quotation marks and apostrophes in English**, and the texts of the files that HERMES gives to
  download: the workbook and the CSV of the links, the table to copy, their PDF and the PDF of a release note
  (`exports-and-sharing.md`, `collaborative-priorities.md`, `release-notes.md`). R25 is the French interface.
- **Ranks for the tables of the folded panels and of "Report", "Links", "Sync log", "Synchronise", "Learning" and the
  release notes**: they follow R15 and R17, and scroll in their card when they lack room. To rank when one of them
  is found too wide in use.
- **A secondary line cut after two lines**: proposed by the audit, not taken; nothing is hidden behind a title.
- **A choice of light or dark kept by the application**: the system's setting decides.
- **The suite bar** (the links to the sites of the suite and their search): it belongs to the published sites;
  the application runs on one machine, without their search index.
- **Chips in the lists that are copied** (the to-do lists, the list of a theme with the states and the importance
  of its items, a part of SUB-20): a copy keeps no stylesheet, so these lists keep their own inline styles and
  their words (§ Decisions).
- **The font of the PDF files**: Noto Sans, the print font of the suite, embedded by the `reports` module
  (`release-notes.md` R12).
- **Pages that render only what the role may do**, instead of hiding in a shared view: when a role without the
  right to write reads the pages every day.

## 2. Technical solution

### Design

- `app/build.gradle.kts`: the task `suiteTheme` copies `tokens.css`, `theme.css` and `fonts/` of
  `wip/tools/suite/`, and `assets/logo.svg`, under `assets/` of the generated resources, and fails when the submodule is
  empty; `app.css` and `app.js` are resources of the application.
- `Theme.kt`: `themeAssets()` serves the resources of `assets/` under `/assets/`; `HTML.pageHead(title, reload)`
  writes the head of every page (R3), with the seconds after which a page asks for itself again (`dependencies.md`
  R42); `pagesNav` of `ToDoView.kt` writes the header (R4) from `HEADINGS`, the headings with their pages, and
  `headingsFor` gives those of a viewer. The place of a page is the longest address of the navigation that its own
  address equals or starts with, up to a "/". The first row is a `nav` of class `tabs`, the second one of class
  `subtabs`, named by its heading; `aria-current` is `page` on the page shown and `true` on its heading and on a page
  it is under. `MAIN_BUTTON` is the class of the main button of a page (R9), which each page gives to its one button,
  and `SECONDARY` the class of the project line under a title (R5); both are classes of the theme.
- `RoleGate.kt`: `/assets/` passes the gate for a reading (R2).
- Type by role (R20): `Theme.kt` writes the roles that an element does not tell: `under` gives the line under a
  cell the class `SUB`, "sub", `note` writes a note, `empty` the sentence of an empty list, and a page writes a
  qualifier in a `span` of class `QUALIFIER`, "qualifier"; `assets/app.css` holds one rule per role of the table
  of R20, each reading the theme's type tokens (`type-body-s`, `line-note`, `weight-medium`, `weight-semibold`,
  `type-mono-in-note`…).
  `tools/layout_check.mjs` also lists a text whose computed size is under 12 px, outside the blocks a copy takes.
- What recedes (R21): `figure` (`Theme.kt`), the cells of a numeric column and `bar` at zero (`Tables.kt`) add the
  class `ZERO`, "zero", from `recedes(text)`, one function that knows the values that say nothing;
  `labelValue` and `valueChip` (`Tables.kt`) write the value alone of a label where a heading names its scope;
  `labelChip(label, themePrefix)` (`Tables.kt`) writes the tag of a label, `chip chip-label`, with its scope in a
  `span` of class `scope`, from the theme prefix of the profile, which "Work items" and "Categorise" give it.
- The dots (R22): `themeDots(cached, settings)` (`ThemesPage.kt`) gives each theme of the first level its place,
  once per page, from the themes that the cached work items bear (`themes.md` R1); `ThemeDots.of(theme)` and
  `ThemeDots.ofLabel(label)` give the classes `KIND`, "kind", and `kind-<n>` for the first five: on the `span`
  around the name of a theme in the overview, on the `h1` of its report (`pageTitle`, its `mark`) and on the tag of
  its label (`labelChip`, its `kind`). `assets/app.css` draws the dot before the name, `dot` wide, in the secondary
  colour, then in `kind-1` to `kind-5`.
- The bars (R23): `bar` (`Tables.kt`) takes the state of its row, a `BarState`, "done", "late" or "watch", as the
  class of its `progress`; `barState` (`ReleasePages.kt`) gives it from the risk of a release, the overview of
  the themes at 100 %. `assets/app.css` draws the track and the value with the two engines' pseudo-elements, each
  in a rule of its own, and gives the bar back to the browser when the colours of the system are forced.
- The band (R24): `pagesNav` (`ToDoView.kt`) wraps the first row in a `div` of class `app-band`, which holds the
  row at the width of the page; `assets/app.css` colours the band and what stands on it, and carries its ground to
  the edges of the window with a shadow of the same colour, cut above and below (`box-shadow`, `clip-path`), on a layer
  under the band, `::before`, so that the cut spares the sentence of a state (R31).
- The phone (R29 to R31): `assets/app.css` moves the navigation after the states by `order`, keeps its rows on a line
  and draws the sentence of a chip from its `title` on `:focus-visible`; `assets/app.js` scrolls the current entry of
  each row into sight; `filterForm` (`BacklogPage.kt`) writes the box without a name and its label, and
  `tools/layout_check.mjs` has the pass "phone".
- The states of the header (R4): `pagesNav` (`ToDoView.kt`) writes them in a `p` of class `app-state`, between the
  navigation and the session, each with `stateOfHeader`: a `chip` that is a link when the reader may follow it,
  else a `span` with the role of a note, with its sentence as `title` and `aria-label`; the two notes under the
  navigation are gone.
- Landmarks (R26): `pagesNav` writes the skip link and the `header`; `page` (`Theme.kt`), a helper that every page
  of the navigation calls for its body, writes the header then `main` with the identifier the link names,
  `CONTENT`; `bare` writes the body of a page without a header, its `main` alone. `assets/app.css` lays the link
  over the page (`.skip`) and cuts it to nothing while it has no focus.
- The notice (R27): `Notice.set(text, failed)` (`RefreshRoute.kt`) keeps the kind with the text, as a `Said`, and
  `lastNotice` (`Theme.kt`) writes it, in place of the paragraph that each page wrote. `SyncEnd` (`LinksPage.kt`)
  carries whether a synchronisation failed: `LinkSync.send` says it of the requests and of the work items,
  `everything` (`SyncPage.kt`) of each of its steps.
- The first screen (R28): `assets/app.css` lays `.insights`, the row of the panels above a list, as a grid of
  columns of `panel-min` at least, and `.stay`, the bar, as a block that sticks to the bottom of the window on
  `raised` with `shadow`; `tools/layout_check.mjs` gains the pass "first screen".
- French typography (R25): `message` (`Texts.kt`) passes the pattern of a French text through `frenchTypography`
  before it puts the arguments in, so the arguments stay as they were given. `catalogueText` gives the text as the
  catalogue holds it: `workbookTexts` (`WorkbookPages.kt`), the table to copy and the PDF of the links
  (`LinkExports.kt`), the PDF of a release note and its lines on the terminal (`ReleaseNotesPage.kt`), and the
  count of `hermes import` (`ImportCommand.kt`) read it.
- `Tables.kt`: `dataTable(columns, rows, …)` writes a table of data in its card (R17) from its columns, each a
  `Column` with its name, its `Kind` (R15), its rank (R16) and what it writes for a row; the helper writes the cell
  of each column with the classes of its kind and of its rank, and the lines of the folded values in the main cell,
  from the same function as the cell, so that a value and its line cannot differ. `cardTable(name) { … }` writes
  in its card (`tableCard`) a table that a page still writes cell by cell, with its name as caption unless the
  heading before it says it; `labelChip` writes a label with its title, `bar` a bar with its percentage and its
  note, `rowAction` the word of an action with its label; `WIDE` is the class of the body of a page of R18.
- `assets/app.css`: the kinds (`.col-<kind>`), the ranks (`.fold-<n>` on a column, `.folded-<n>` on the line of its
  value), the widths of the card under which a rank folds (container queries on `.table-card`, which repeat the
  values of the tokens `fold-2` to `fold-5`, since a query cannot read a custom property; a test compares them), the
  card that scrolls, the wide page (`body.page-data`), the grid of the forms (R19), by the elements of a form and
  without a class but `filters-send`, the piece of a line of filters that holds the search and its button.
- `assets/app.js`: marks the card of a table that fits it (`data-fits`), on load and when the card or the table
  changes size, so that its header stays against the window and the menu of a row opens over the page (R17); opens, on
  load and when the address changes, the panels that hold the element it names (R11).
- `tools/layout_check.mjs`: a Node script on `playwright-core`, or `playwright`, and the browser of the machine
  (`CHROME_PATH`, else the installed Chrome, else the one of the library), which `tools/browser.mjs` starts for it and
  for the film (`film.md`); it takes the address of an application
  started on the demo, finds the pages in its navigation and on its home page, opens them at the five widths,
  writes the long contents of R17 into the tables and opens the folded panels for its second pass, opens every
  other `details` element, the menus and the forms of a row, for a third pass that measures the page alone, after
  it took from the menus the name they share, which would keep one of them open at a time, and lists each page or
  card that scrolls sideways with the number of pixels. The home page leads it to the table of the features, whose
  places it follows last. It also lists a page that answers with another address, a
  sign-in or a first start, and a table of R16 without a row, which would measure nothing. Exit status 1 when it
  lists something, 2 when it cannot run or when the navigation lacks one of the four pages of R16.
- `tools/package.json` and `tools/package-lock.json`: the one dependency of that script, `playwright-core` at an
  exact version, with its checksum; `npm ci --prefix tools` installs it in `tools/node_modules/`, which Git
  ignores. CI installs it with `--ignore-scripts`: the driver needs none, and a script of a package runs nothing.
- `.github/workflows/checks.yml`, job `jvm`, step "No page scrolls sideways": installs the driver, starts the
  packaged application on the demo, runs the script and stops the application (`build.md` § Design).

### Data model and migrations

None. The script keeps the path and the position of the page in the session storage of the browser, under
`hermes-scroll`, until the next page is shown.

### Interfaces

| Address | Answer |
|---|---|
| `GET /assets/<file>` | `tokens.css`, `theme.css`, `app.css`, `app.js`, `logo.svg`, `fonts/Inter-Variable.woff2`, `fonts/JetBrainsMono-Regular.woff2`, `fonts/JetBrainsMono-Bold.woff2`, `fonts/OFL.txt`, `fonts/OFL-Inter.txt` (R1). |

```bash
npm ci --prefix tools                               # once: the browser driver, at the version of the lockfile
node tools/layout_check.mjs http://127.0.0.1:8000   # R17: exit 1 when a page of the demo scrolls sideways
```

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1, R2, R3 | `Theme.kt`, `RoleGate.kt`, `app/build.gradle.kts` | `ThemeTest.kt` |
| R4 | `ToDoView.kt`, `assets/app.css` | `ThemeTest.kt` |
| R5 | `assets/app.css`, `Theme.kt`, `ReleasePages.kt` (`versionDashboard`, `roadmap`), the pages that read the project | `tools/test_application_theme.py`, `ThemeTest.kt` |
| R6 | `assets/app.js`, `SettingsPage.kt` | manual |
| R7 | `assets/app.css`, `ToDoView.kt` | `ThemeTest.kt` |
| R8 | `Theme.kt`, `ReleasePages.kt`, `MilestonesPage.kt`, `BacklogPage.kt`, `ToDoView.kt`, `DependencyPanels.kt`, `ReportPage.kt`, `CategorisationPage.kt`, `ThemesPage.kt`, `ReleaseNotesPage.kt`, `LinksPage.kt`, `WorkbookPages.kt`, `DryRun.kt`, `HistoryPage.kt`, `RolesPages.kt`, `assets/app.css` | `MilestonesPageTest.kt`, `ReportPageTest.kt` |
| R9 | `Theme.kt`, `ToDoView.kt`, `ReleaseNotesPage.kt`, `LinksPage.kt`, `SyncPage.kt`, `SettingsPage.kt`, `RolesPages.kt`, `assets/app.css` | `ThemeTest.kt` |
| R10 | `Theme.kt` (`pageTitle`), `RefreshRoute.kt` (`refreshed`, `refreshButton`), `ToDoView.kt`, `BacklogPage.kt`, `ThemesPage.kt`, `MilestonesPage.kt`, `ReportPage.kt`, `CategorisationPage.kt`, `ReleaseNotesPage.kt`, `LinksPage.kt`, `SyncPage.kt`, `DryRun.kt`, `HistoryPage.kt`, `RolesPages.kt`, `assets/app.css` | `ThemeTest.kt`, `tools/test_application_theme.py` |
| R11 | `Theme.kt` (`figure`, `fold`), `ToDoView.kt`, `BacklogPage.kt`, `MilestonesPage.kt`, `ReleasePages.kt` (`roadmap`, `versionDashboard`), `CategorisationPage.kt`, `ThemesPage.kt`, `TeamFlowPanel.kt`, `DependencyPanels.kt`, `LinksPage.kt`, `WorkbookPages.kt`, `LinkExports.kt`, `SyncPage.kt`, `DryRun.kt` (`dryRunState`, `plannedWrites`), `HistoryPage.kt`, `ReportPage.kt`, `assets/app.css` | `ThemeTest.kt`, `tools/test_application_theme.py` |
| R12 | `Theme.kt` (`MONO`, `dated`, `chip`, `stateChip`, `under`), `BacklogPage.kt`, `MilestonesPage.kt`, `CategorisationPage.kt`, `ThemesPage.kt`, `ReleaseNotesPage.kt`, `LinksPage.kt`, `HistoryPage.kt`, `ReportPage.kt`, `RolesPages.kt`, `assets/app.css` | `ThemeTest.kt`, `tools/test_application_theme.py` |
| R13 | `Theme.kt` (`menu`), `LinksPage.kt`, `assets/app.css` | `ThemeTest.kt`, `tools/test_application_theme.py` |
| R14 | `Theme.kt` (`lightColour`), `ToDoView.kt`, `LinkExports.kt`, `ReleaseNotePdf.kt` (`PRINT_COLOURS`) | `tools/test_application_theme.py`, `ToDoPageTest.kt`, `LinkExportsTest.kt` |
| R15 | `Tables.kt` (`Kind`, `Column`, `dataTable`, `labelChip`, `bar`, `rowAction`), the pages that write a table, `assets/app.css` | `TablesTest.kt`, `tools/test_application_theme.py` |
| R16 | `Tables.kt` (`dataTable`), `BacklogPage.kt`, `MilestonesPage.kt`, `ThemesPage.kt`, `CategorisationPage.kt`, `ReportPage.kt`, `assets/app.css` | `TablesTest.kt`, `ReportPageTest.kt`, `ProductPagesTest.kt`, `tools/test_application_theme.py` |
| R17 | `Tables.kt` (`dataTable`, `cardTable`, `tableCard`), the pages that write a table, `assets/app.css`, `assets/app.js`, `tools/layout_check.mjs`, `tools/package.json`, `tools/package-lock.json`, `.github/workflows/checks.yml` | `TablesTest.kt`, `tools/test_application_theme.py`, `tools/test_ci.py` |
| R18 | `Tables.kt` (`WIDE`), `BacklogPage.kt`, `MilestonesPage.kt`, `ThemesPage.kt`, `assets/app.css` | `TablesTest.kt`, `tools/test_application_theme.py` |
| R19 | `assets/app.css`, `BacklogPage.kt`, `BacklogEdit.kt`, `SettingsPage.kt` | `tools/test_application_theme.py`, `ThemeTest.kt` |
| R20 | `Theme.kt` (`under`, `note`, `empty`), `SettingsPage.kt`, the pages that write a note or an empty list, `assets/app.css`, `tools/layout_check.mjs` | `ThemeTest.kt`, `tools/test_application_theme.py` |
| R21 | `Theme.kt` (`figure`, `recedes`), `Tables.kt` (`dataTable`, `labelChip`, `labelValue`, `valueChip`), `assets/app.css` | `ThemeTest.kt`, `TablesTest.kt`, `tools/test_application_theme.py` |
| R22 | `ThemesPage.kt` (`themeDots`), `Tables.kt` (`labelChip`), `assets/app.css` | `ThemesPageTest.kt`, `tools/test_application_theme.py` |
| R23 | `Tables.kt` (`bar`), `MilestonesPage.kt`, `ThemesPage.kt`, `assets/app.css` | `MilestonesPageTest.kt`, `ThemesPageTest.kt`, `tools/test_application_theme.py` |
| R24 | `ToDoView.kt` (`pagesNav`), `assets/app.css` | `ThemeTest.kt`, `tools/test_application_theme.py` |
| R25 | `Texts.kt` (`message`, `frenchTypography`, `catalogueText`, `colon`, `decimal`, `localDecimal`) | `TextsTest.kt`, `ReportPageTest.kt`, `LinkExportsTest.kt` |
| R26 | `ToDoView.kt` (`pagesNav`), `Theme.kt` (`page`, `bare`), `assets/app.css` | `ThemeTest.kt`, `tools/test_application_theme.py` |
| R27 | `RefreshRoute.kt` (`Notice`, `Said`), `Theme.kt` (`lastNotice`, `page`), `LinksPage.kt` (`SyncEnd`), the routes that leave a notice | `ThemeTest.kt` |
| R28 | `assets/app.css`, `BacklogPage.kt`, `BacklogEdit.kt`, `ToDoView.kt`, `SyncPage.kt`, `LinksPage.kt`, `SettingsPage.kt`, `tools/layout_check.mjs` | `tools/layout_check.mjs`, `SettingsPageTest.kt`, `tools/test_application_theme.py` |
| R29 | `assets/app.css`, `assets/app.js` | `tools/test_application_theme.py`, `tools/layout_check.mjs` |
| R30 | `BacklogPage.kt` (`filterForm`), `assets/app.css` | `BacklogPageTest.kt`, `tools/test_application_theme.py`, `tools/layout_check.mjs` |
| R31 | `ToDoView.kt` (`stateOfHeader`), `assets/app.css` | `tools/test_application_theme.py`, `tools/layout_check.mjs` |
| R32 | `messages.properties`, `messages_fr.properties` | `WordsTest.kt` |
| R33 | `ToDoView.kt` (`HEADINGS`, `headingsFor`) | `WordsTest.kt` |

### Decisions and pitfalls

- **The decimal mark follows the language** (R25, 2026-12-30, #220): `decimal` and `localDecimal` of `Texts.kt`
  write every number with decimals that a page composes. Set aside: handing the number to the pattern of the
  catalogue, which drops a final zero ("24" for "24,0"). A new figure goes through `decimal`, never through
  `String.format` or "$value". A setting that holds a decimal (`learning.loadShares`) reads a point only, and its
  help keeps "ana=0.5".

- **Served by the application, from the pin**: a site of the suite serves the files of its pin and holds no copy
  (theme § Interfaces); the application does the same at build, so its look cannot drift from the tokens.
- **Elements, not classes**: the pages are written as plain HTML (headings, tables, forms), and the stylesheet
  styles those elements, where the shared components style classes. One stylesheet to change instead of the
  markup of every page; the price is that a table or a button cannot opt out, but for what a copy takes (inline
  styles win). **Reopened by the owner on 2026-12-22 (#204)**, after the first real use: plain elements give every
  part of a page the same weight, which reads as abrupt. A page takes the theme's components where one exists,
  step by step, starting with the navigation (2026-12-24); the elements keep their look until their page is done.
- **No primary button**: the theme wants one per screen; the pages do not say which of their buttons it is, so
  all are secondary. To revisit page by page. **Reopened the same day (#204)**: one main button per page at most,
  none on a page that only reads, never a deletion (R9, 2026-12-24). The button carries the theme's class
  `button-primary`; the stylesheet keeps its accent under the pointer, where the rule of the plain buttons would
  grey it. The other class a page writes for a button is `button-text`, for "Refresh" beside a title (R10): it is
  asked on every visit and must not weigh as much as the buttons of the page. A link that downloads carries
  `button button-secondary`, the theme's classes: a link is not a button for the stylesheet, and a download beside
  a title must look like the action it is (R10).
- **One line under the title, not two** (owner, 2026-12-22, #204): the project and the last refresh were two
  paragraphs in the text colour, and "Refresh" a grey button in the second. The sentences "Last refresh: <time>."
  and "Never refreshed." became the end of the line. Rejected: keeping the button in the line, which a phone
  breaks in the middle of a sentence.
- **Figures and folded panels are helpers, not markup repeated by each page** (2026-12-24): `figure` and `fold`
  write the theme's components, so that a page cannot draw them another way. A panel that a page folds is closed
  when the page opens, whatever it holds: what must be seen is not folded.
- **Tables inside a folded panel keep their card**, the same colour as the panel: they lose their edge and keep
  their separators, which is enough inside a panel.
- **No main button on the pages that edit a list in place** ("Work items", "Categorise", "Themes", "Releases"):
  each row or panel has its own "Save", and none of them is what the page is for.
- **The navigation on two rows** (owner, 2026-12-22, approved on the preview on 2026-12-24, #204): thirteen entries of
  equal weight became "Home", "Today" since #246, and five headings; "Learning" is the fourteenth, under "Set up" (#218), and "What HERMES
  sees" the fifteenth, under "Steer" (#273). Rejected: a menu that opens under the pointer or by a script (it hides
  the pages and asks for a script on every page); a side panel that folds (CFG-35).
- **A heading leads to a page, it is not a page**: the first page of its list that the role may read, so that a
  heading is never a dead end. "Steer" leads to "To do", the page of every day, and to "What HERMES sees" for a role
  that may not read the work items: that page opens for every role (`insights.md` R14).
- **A page under a page of the navigation marks it** (2026-12-24): the form of a work item shows the second row of
  "Steer" with that page marked and still a link, which is the way back. Before, such a page marked nothing.
  The mark is `aria-current="true"`, kept apart from `page`, which says the page shown.
- **The line under the navigation is the application's** (2026-12-24, changed on 2026-12-25 with the band): the
  theme gives the two rows, and the stylesheet draws the line under the second. A heading with one page has no
  second row and no line: the band ends the navigation there (R24). The states of the header (dry run, open
  application) are chips of the first row since 2026-12-25 (R4): nothing follows the navigation.
- **The header's name is not a link**: "Home" is the first entry of the navigation (`skeleton.md` R11).
- **The logo stands before the name** (owner, 2026-12-29, R24), as that of Kairos in its top bar and at the same size, the
  token `logo` of the suite. It is the file of the documentation site, `assets/logo.svg`, copied by the build. A screen
  reader says nothing of it (`alt=""`): the name beside it says it all.
- **A table keeps its header in view against the page**, not in a card that scrolls (the preview's choice): the
  pages hold several tables, and a box that scrolls inside a page that scrolls is hard to use with a keyboard.
  **Amended on 2026-12-24 (#204)** for a narrow screen only: under 40rem a wide table made the whole page scroll
  sideways, header and navigation included (up to 728 px too wide at 360 px on the demo). There the table scrolls
  sideways in its card, and its header stays with it; the card never scrolls downwards, so the page stays the
  only thing that does. Nothing changes on a desktop. **Reopened on 2026-12-25 (#243)**: see "The header against
  the window needs a script" below.
- **The narrow screen is a rule on the element, not a wrapper** (2026-12-24): the table itself becomes the box
  that scrolls (`display: block`), which asks for no markup around the tables of thirteen pages. Rejected: the
  theme's `.table-card` around each table, which limits the height and needs every page rewritten first.
  **Superseded on 2026-12-25 (#243)**: a table cannot be the container whose width its own columns read, and the
  first column cannot stay in view in a table shown as a block. Every table of data now stands in the theme's card
  (R17), no taller than the window.
- **System colours, for the sheet of a copy**: the tokens have no colour that stays light in both themes, and
  the copied list carries dark inline colours. Its block declares a light colour scheme and takes the system's
  canvas colour; the check of R5 reads it as a keyword. A link of the block that has no inline colour, as in the
  list of a theme, takes the system's too: the accent of the dark theme has a contrast of 2.3 on white (#349). The view by release of the "To do" page, copied the same
  way, is a second such block (`work-queues.md` R39).
- **Native progress bars stay**, in a neutral colour: the text bars in block characters of the portal are text in
  a page of text; here a bar is an element that says its value to assistive technologies. **Reopened by the owner's
  choice of 2026-12-25 (#242, #244)**: the element stays, the stylesheet draws it (R23). The browser's own drawing
  differs from one browser to the next, and a full bar and a late one looked alike.
- **Colour where something is to do, and only there** (2026-12-19, #37): green says done, red says late, overrun or
  refused, an outline says "to watch", as the suite's direction had it then (amber since 2026-12-25, below). A change
  for the better, a release that is on time and the passing checks of a go/no-go keep the colour of the text.
  Rejected: the green and red arrows of the reference on every change.
- **Amber says "to watch", an outline says "short"** (owner, 2026-12-25, #242, SKOHscripts/wip#74): the suite
  theme gives "to watch" a tint, between the green of "done" and the red of "late". A page keeps it for what asks
  for a look: a risk, a block, a drift, a dry run that is on, something held back. A measure that falls short (a
  completeness, a score, a missing criterion, items without state, a text that a PDF would lack), a note of the
  history and a role that is not enabled keep the outline, the theme's `chip-short`: they fill columns, and a
  column of amber would say that every row is at risk.
- **A document that leaves the application follows the softer ink** (2026-12-25, #242): the colour of the text of
  the theme went from `#000000` to `#1C1C1E`, and R14 reads it by the name of its token, so a PDF and a copied
  table print it. Rejected: black kept for what is printed, which would type a colour by hand (R14) for a
  difference that paper does not show.
- **No chip in a copied list** (2026-12-19, #37): the classes of a chip do not survive a paste into a mail; the
  lists made to be copied keep their inline styles on a light sheet.
- **Pitfall**: the shared components set the margins of headings and paragraphs to zero; the application's
  stylesheet gives the flow its spacing.
- **The drawings take their size from the stylesheet** (2026-12-24, #204): the burn-up of a version and the bar of a
  release wrote their width and their height in the page, the last lengths a page wrote outside a copy. They read
  tokens now, at the nearest value: the burn-up keeps its height, four times the largest space, and is as wide as a
  document at most; the bar is as tall as a line of text and never narrower than a card. A test names the three
  pages that may still write an inline style, those that hold a copy (#172).
- **What leaves the application takes the light colours of the theme** (2026-12-24, #172): the copies and the PDF of
  the links carried the slate grey and the blue links of the former charter. They read the tokens of the pin now, by
  name, through the map that the PDF of a release note already reads. The head of a table is the colour of the page
  with bold text, as on the pages, where it was a dark band; the row to look at in the PDF of the links has the tint
  of a selection, as the theme has no amber. The fonts of a copy stay those a mail client has. Rejected: values
  generated into a Kotlin file at build, one more generated source for a dozen colours that a resource of the pin
  already gives.
- **A menu is a `details` element, without script** (2026-12-24, #204): the values of a filter are boxes of the form
  that asks the page again, and the forms of a row are forms, so a panel that opens and closes is all that was
  missing. Rejected: the list boxes of several values that the page had, four tall boxes in the line of the filters;
  a page per link for its two forms, which adds a route for a text and two numbers; a panel opened by a script, when
  nothing else on the page needs one. The same panel serves both uses, as the suite theme has no menu; it moves to
  SKOHscripts/wip the day Kairos's site needs one.
- **On a phone a menu of the filters has a line of its own** (2026-12-27, #257, R13): under a name that ends a line,
  its panel, which may be 22rem wide, passes the edge of a page of 360 px. Rejected: the panel at the start of the
  line of the filters, where that of "Versions" stands under the name "Batches". Known limit: from 40rem, the page
  still widens while a menu is open when its name ends a line and one of its values is long, by 133 px at 960 px for a
  tracker named in 28 characters.
- **Pitfall**: the header of a table is sticky, with an order above the page; an open panel takes a higher one, or
  the header of the next table is drawn over it: 2 for a header, 3 for its first cell while the card scrolls
  sideways, 4 for a panel. A card that scrolls (R17) cuts what stands over it: there the menu of a row opens in its
  cell.
- **The page "Synchronise" reads nothing when it is shown** (2026-12-24, #204): the figures of what a
  synchronisation would write, by kind, are on its preview and on the page of what was held back, which plan it.
  Rejected: the figures on the page of the button, which would ask both trackers at each display, as slowly as a
  sync of every link (`links.md`, § Decisions). The button comes after the state of the dry run and the steps: the
  page is read before it is used. **Reopened on 2026-12-25 (#245), asked to the owner with the approval**: the
  buttons stand beside the title (R10, R28). The page is the same on every visit, the state of the dry run is a
  chip of the header on every page (R4), and the button was under the first screen of a window of 800 px.
- **Pitfall**: the theme stacks a figure from its end, the name first in the markup and shown under the number; in a
  row where one name takes three lines, the numbers stood at three heights. The application's stylesheet packs each
  figure towards the start of its cell.
- **Pitfall**: a `summary` shown as a flex box loses its marker; the name of a filter is one, and the stylesheet
  writes its mark after the name.

- **Columns fold, reopening "a wide table widens the page"** (owner, 2026-12-25, #242, #243): above 40rem nothing
  caught a table wider than its page, and each of the four widest tables is wider than half a screen: the page
  scrolled sideways by up to 672 px with real titles. The table that scrolls in its card, kept for a narrow screen
  on 2026-12-24, hides columns behind a gesture; folding keeps every value in sight, so it comes first and the
  scroll is the last resort, at every width. Rejected: hiding the columns of low rank (a value disappears); one
  card per row under a width (a second layout to keep for every table); the scroll alone at every width.
- **The folded value is written twice in the markup, and drawn once** (2026-12-25, #243): a stylesheet cannot move
  a cell into another. The helper writes both from one function. An assistive technology reads the one that is
  drawn, since the other has no display.
- **The widths of a fold are those of the card, by container queries** (2026-12-25, #243): a table in a folded
  panel or on a wide page follows its own room. A query cannot read a custom property, so the stylesheet repeats
  the four widths, and `test_columns_fold_under_the_widths_of_the_tokens` compares them with the tokens.
- **The header against the window needs a script** (2026-12-25, #243): a box that scrolls sideways is the box its
  header sticks to, in every browser. So the card scrolls only when it must, and the script says when it need not.
  Without script nothing overflows and the header sticks to the card. Reopens "a table keeps its header in view
  against the page, not in a card that scrolls": both now, by what the table needs.
- **The card is positioned** (2026-12-25, #243): a name hidden from the eye is positioned out of the flow, and
  inside a card that scrolls it widened the page by the width of the columns scrolled away (536 px in the first
  prototype).
- **The criteria of "Categorise" share one cell** (2026-12-25, #243): one column a criterion cannot fold, since
  each holds a field; the cell of controls holds them all (`categorisation.md` R10).
- **A browser check in CI, on the machine's browser** (2026-12-25, #243): a width is the one thing a test of the
  markup or of the stylesheet cannot prove. `tools/layout_check.mjs` drives the browser the runner already has
  through `playwright-core`, and downloads none. The driver is pinned with its checksum in
  `tools/package-lock.json`, which `npm ci` enforces, as the Python dependencies are pinned with their hashes.
  The step starts the packaged application again rather than keep the one of the step before, whose order a test
  of `build.md` R8 holds. The release workflow does not run it: the checks of `main` have, on the commit it
  releases, and a release must not wait for a package registry.
- **The comfort widths give way before a card scrolls** (2026-12-25, #243): with the least widths of the draft, the
  five columns that "Releases" keeps between 36rem and 56rem asked for 41.6rem, and its card scrolled by 15 px at
  683 px. Under 56rem a text and a bar keep no least width, and under 36rem the percentage stands without its bar:
  the columns that stay share what the card has. Rejected: one more rank for these columns, which would fold what
  the page is read for.
- **The start date of a milestone folds first** (2026-12-25, #243): at 1280 px the card of "Releases" is 78rem
  wide, over the 76rem under which rank 4 folds, and its eleven columns asked for 45 px more with the headers in
  French. The start date, the least read of its four days, takes rank 5.
- **The action of a row is one word** (2026-12-25, #243): "Edit theme:connector" kept 140 px of a card of 328 px.
  The link and the forms of a row show the word of their column, with the label that says the row, as the menu of
  a row does (R13). The forms of a theme listed outside the table keep their full name.
- **Pitfall**: the forms of a closed `details` still gave their width to their column; the stylesheet takes them
  out of the layout while they are closed.
- **A row with fields is a block in a narrow card** (2026-12-25, #243): under 36rem the fields of "Categorise" and
  what names the row cannot stand side by side. The row keeps its cells, drawn one under the other, and its header
  is not shown: each field has its name over it.
- **The tables written cell by cell keep no kind yet** (2026-12-25, #243): the twenty-seven tables without a rank
  stand in their card through `cardTable`, which changes no cell. They take `dataTable`, and kinds, with their
  ranks. Rejected: classes typed by hand on every cell, which a helper would then replace.
- **A row of a task writes every cell** (2026-12-25, #243): it spanned seven columns; a spanned cell stays when its
  columns fold, and pushed the table past its card. Its cells are empty instead (`backlog.md` R20).
- **The grid of the forms is a rule on the elements** (2026-12-25, #243): every form writes a name and its field in
  a `label`, in a paragraph; the stylesheet makes that label a row of two columns, and no page changes. Rejected: a
  class on each form, the prototype's choice, which the next form would forget. The one class is `filters-send`: two
  elements wrap as one only inside a common parent.
- **A list is as wide as its longest choice** (2026-12-25, #243): the draft gave a short list 10rem; a list cut
  shorter than its choices hides the one that is chosen.
- **A form opened in a cell stays narrow** (2026-12-25, #243): at the width of a name it widened its column until
  the card scrolled. It keeps the width of a field of a row, until the forms of a row of "Releases" and "Themes"
  open as a menu (#245). Opened, it may still scroll its card, which the check of R17 accepts in its third pass:
  the page never scrolls. **Pitfall**: in a grid whose column may shrink to zero, the fields left their cell and
  widened the page by 70 px while the script still read the table as fitting; the column is as wide as its fields
  at least.
- **A wide page is the whole page, not its table alone** (owner, 2026-12-25): the header, the figures and the table
  keep the same edges. Rejected: the card of the table alone wider than the page (two widths on one page); 76rem
  everywhere with more folding.

- **Size says the level of a title, weight says "this names something", 12 px in the secondary colour says "this
  explains"** (owner, 2026-12-25, #242, #244): one style held 58.6 % of the characters of six pages and 13 of the
  30 kinds of information; the roles of R20 bring it to about 38 %. No upper case for the column headers: in
  French it adds 15 to 24 % to their width. No third colour of text: between the secondary colour and 4.5:1 there
  is no level the eye can tell.
- **The monospace by rule** (2026-12-25, #244): identifiers and what is compared in a column; a number in a phrase
  keeps the text face with tabular figures. At 12 px the ratio of the theme would give 11 px: the monospace takes
  the size of its note there. The monospace of the suite has a regular and a bold face: in the cell that names a
  row, at the medium weight, it is drawn regular.
- **A line under a value is a block, and its break is not drawn** (2026-12-25, #244): as a `span` on a line of its
  cell it kept the 20 px of the cell; a block has the 18 px of a note. The `br` stays in the markup, for a reader
  without the stylesheet, and the stylesheet hides it (`br:has(+ .sub)`). In the line of a folded value (R16) the
  line follows its value, as before.
- **What is a note, and what is not** (2026-12-25, #244): a note explains (`note`: the hint of a form, what the dry
  run does, how the list of the linked work items is read; the sentences under the figures of a card; the help
  under a setting). The line under the title of a page (R5), the count above a list, what a folded panel holds and
  the note beside a figure keep the body size in the secondary colour, the class `SECONDARY` of the theme: they
  name or count, at the level of what they stand beside. The name of a field of a row (`control-name`, R15) keeps
  the look of a column header, which it is. A refusal or a state said in a sentence ("No key for the request
  tracker…") is not the sentence of an empty list, and keeps the colour of the text.
- **A label is a tag, never a filled chip** (2026-12-25, #244): beside the chip of a state, a run of filled grey
  chips read as states. The scope is cut at the last "::", the convention of scoped labels, and at the theme prefix
  of the profile, the one separator the profile declares; a lone ":" is not a scope, as an address or a time
  holds one.
- **What recedes is read from what the cell says** (2026-12-25, #244): `dataTable` writes the cell of a numeric
  column apart first, strips its tags and asks `recedes`, so that no page says twice what its column holds. Only
  the columns of kind `NUMBER` are asked: a text that reads "0" in another column is a value. A table that a page
  writes by hand (`cardTable`) names no kind and recedes nothing. The word for what is not known is the one of the
  catalogue (`report.unknown`), so that "n/d" recedes on a French page.
- **Five dots, by first level, in alphabetical order** (2026-12-25, #244; the owner chose the dots on 2026-12-25,
  the source of their colours is asked): tokens can be tested for contrast and told apart with a colour-vision
  deficiency, the colour of a label in the tracker cannot. By first level, or the sub-themes of one theme would
  take the five colours. By the whole list of the project, or the colour of a theme would change with a filter.
  Rejected: the colours of the tracker; a hash of the name, which gives two neighbours the same hue. The list is
  the themes that a cached work item bears (`themes.md` R1), the one list every page can read: a theme of the
  tracker that no work item bears has no place in it, and the title of its report has the neutral dot.
- **The dot is drawn before the name, by the stylesheet** (2026-12-25, #244): a `::before` of the element that
  holds the name, so that the markup holds no element without text, and a copy of the page takes the name alone.
  Each colour has its rule (`.kind-1::before`…): a property of the application's own that the classes would set
  would not be a token of the suite (R5).
- **Each engine has its own rules for the bar** (2026-12-25, #244): a selector list that holds a pseudo-element
  an engine does not know is dropped whole by that engine. With forced colours a ground is not drawn, so the
  stylesheet gives the bar back to the browser there (`appearance: auto`); the dots are not drawn then, and the
  names stay.
- **A bar has a colour only with a state** (owner, 2026-12-25, #242): reopens "bars are neutral" for done, late and
  at risk. The four colours are not told apart by hue alone under a red-green deficiency: the percentage and the
  chip stay.
- **The band is the suite's deep blue, in both themes** (owner, 2026-12-25, #242, "with the band"): the application
  is recognised at a glance among the windows, and the page under it reads quieter. Its tokens are the suite's
  (`brand`, `on-brand`, `on-brand-2`, `brand-raised`, SKOHscripts/wip#74). The heading of the page shown is white
  on the band and the page of the second row keeps the accent: two ways to say "here", accepted for the band.
  A real element wraps the row, so that the second row and the notes stay outside the band. Its ground reaches
  the edges of the window by a shadow of the same colour, cut above and below, as in the prototype: `body` keeps
  the width of the page for every page, and an element as wide as the window (`100vw`) is wider than the page by
  the scroll bar wherever the browser draws one, so the page would scroll sideways (R17). A shadow is not laid
  out. With the colours of the system forced, no shadow is drawn and the band has the colours of the page.
- **The button of the session keeps its ground under the pointer** (2026-12-25, #244): the veil that a button of
  the page takes there is light and would leave a white word on it; the theme has no veil on `brand`. Its word is
  underlined instead.
- **French typography where a text is read, not in the catalogue** (2026-12-25, #244): 386 lines have a space
  before a mark, and a no-break space typed in a properties file is invisible to who edits it. Only existing
  spaces change, so a time or an address is safe. The arguments are data and stay as given: the pattern is
  changed, then the arguments are put in. In a pattern a doubled apostrophe is one apostrophe; it becomes the
  typographic one before the pattern is formatted, or the format would read it as a quote.
- **A file keeps the words of the catalogue** (2026-12-25, #244): an import reads the headings of a workbook back
  (`collaborative-priorities.md` R13), and a workbook exported before this change must still be read; a
  spreadsheet, a mail client and the print font are not the page either. So the pages call `message` and the
  files `catalogueText`; a new file takes `catalogueText`. The plan and the report that a page shows before its
  "Copy" button are parts of the page and take its typography: a mail shows them as the page does.
- **The monospace has no narrow no-break space**: JetBrains Mono lacks U+202F, so a French sentence set in it
  takes that one space from another face of the system. Accepted: the monospace holds figures, numbers and code,
  whose texts come from the data.
- **The pairs the application forms are tested in the application** (2026-12-25, #244): the theme tests its own
  pairs (theme R6); the band, the tag of a label and the bars are pairs that only `app.css` makes.

- **The colour of a dot comes from the theme, not from the tracker** (2026-12-25, #244): the five tokens `kind-1`
  to `kind-5`, by the place of the theme in the list. The colour of a label in the tracker has no dark value and
  no tested contrast. The owner left this choice of interface to the implementation when approving the lot.
- **The key figures stay in the bold monospace** (2026-12-25, #244): with the roles of R20 in place they read as
  the one large figure of a block, and their dotted zero tells a zero from an "O". Reopen with a new decision.
- **The states of the installation are chips of the band** (owner, 2026-12-25, #242, #245): `dry-run.md` and
  `roles-permissions.md` say why. On the band an outlined chip cannot keep the colours of the page, dark on dark:
  it takes those of the band. Pitfall: in the dark theme the amber ground of "Dry run" is at 1.75:1 against the
  band, so the chip is told by its word, at more than 4.5:1 on its own ground, not by its edge.
- **What is used first, what explains after** (owner, 2026-12-25, #242, #245): the order of "Work items" and of
  "To do" (`backlog.md`, `work-queues.md`, § Decisions), and the panels of a list on one row. R28 makes it a
  measure, on the two windows the audit used, so that a later block cannot push the list down unnoticed. On "To do"
  the owner took the explanation back above the list on 2026-12-27 (#317), and R28 measures the explanation there.
  Rejected: measuring a phone too: there the list starts under the filters whatever the order, about 900 px down.
- **A bar at the bottom of the window for a long form** (2026-12-25, #245): the button of "Settings" stood under
  thirty fields, and the form of the selection under a list without an end. Sticking, not fixed: at the end of the
  page the bar is where the form ends, and it hides nothing. Rejected: a second button at the top of the form,
  two controls for one action; a floating button, which the theme does not have. Pitfall: a sticking bar stays
  inside the block that holds it, so a bar inside the form of the profile showed only once the page was scrolled
  to that form, under the secrets. On "Settings" the bar is therefore written after the form, and its button
  names the form (the `form` attribute): the same form is sent, with the same fields. The first row of "Work
  items" is measured above the bar, which covers the bottom of the window.
- **"Remaining" folds a rank earlier, and the name of a row menu is a bare word** (2026-12-25, #245, choice of
  the implementation, measured in French): the approved ranks kept seven columns of "Releases" in a card of 58rem
  (a window of 960 px), which need 948 px in French for 928: the card scrolled sideways. "Remaining" is of rank 4,
  with the cautious date, and its line goes under the title sooner. The name of the menu of a row lost the mark
  of a folded part and took the colour of a link: "Modifier" with its mark was 94 px wide, the widest column of a
  phone. Under 36rem what stands under a bar wraps, for the same reason. The panel of the menu of a row opens
  towards the start of the line, where a page cannot scroll: it is never wider than the window less its margins,
  and the layout check lists a panel that the window cuts. Pitfall: the check of CI runs on the
  demo in English, whose words are shorter; a table that fits there may not in French.
- **The first screen is that of one tracker** (2026-12-31, #490). R28 was written on a demo of one tracker and 12 work items. On City
  Library, whose three trackers each have a line under the title and one on their hierarchy, the first row of "Work items"
  is 181 px under a window of 1280 by 800, and the explanation of "To do", which now comes after two suggestions, ends 334 px under it.
  The check measures what still holds. A shorter top for a product of several trackers would be a change of these pages.
- **"Level" folds on a phone** (2026-12-31, #490): in "Stuck work items", the sentence under it made the table 42 px wider than its card at
  360 px, in a column of three words. Nobody saw it before: the former demo had too little past for that sentence.
- **A main button in a folded panel** (2026-12-25, #245, choice of the implementation): on "Links" the main
  button is "Record the link", in the panel "New link", folded when the page has links. The line that opens the
  panel is what R28 measures: the button is one press away, and an open form of four fields above every table
  would push the links down, against the order of R28 itself. The panel is open when no link is recorded.
- **A box beside its sentence** (2026-12-25, #245): a label wrapped its box alone on a first line when its
  sentence was longer than the panel of a menu ("Delete … and its sub-themes"). A label that starts with a box
  does not wrap: the sentence wraps in its own column.
- **"Settings" is shown from its top after a save** (2026-12-27, #347): the page is longer than the window and came
  back where it was left, so that the notice of a save was out of sight, and that of a second refusal in a row would
  have been. The page says it of itself with `data-top`, which `assets/app.js` reads. Rejected: the notice in the bar of
  the button, where the list of what was refused would cover the fields it links to.
- **One helper writes the notice** (2026-12-25, #245): each page wrote its own paragraph, always as a status, so a
  failure was announced as calmly as a success and looked the same. The word "failed" is in a chip: red alone
  would say nothing (§ Business rules).
- **Landmarks and a skip link** (2026-12-25, #245): the navigation is up to twelve links before the content of
  every page.
- **What "failed" covers** (2026-12-25, #245, choice of the implementation): everything that was asked and not
  done, whoever refused it, the tracker, the keyring, a file or HERMES itself on reading the form; the list of R27
  was completed to every action that leaves a notice, so that no page keeps a paragraph of its own. "Nothing to
  change" and "already as asked" are not failures: nothing was asked that was not done. Rejected: only what the
  tracker refused, which would announce "A date is written YYYY-MM-DD." as calmly as a success.
- **A chip that is not a link has the role of a note** (2026-12-25, #245): a `span` has no accessible name, so its
  `aria-label`, the whole sentence, would not be read.
- **The final look before 0.6.0** (2026-12-25, #242, choices of interface left to the implementation):
  - *The value alone under a heading that names its scope* (R21): "state::review" under "State" said the scope
    twice, and the scope took the room of the value. The whole label stays in the title of the chip, and the lists
    of the edit page keep the whole label, which is what is written to the tracker. Rejected: the tag with its scope
    in grey, which is right for "Other labels", where no heading names a scope.
  - *The states of a theme are quiet tags* (R21): they are counts by label, not a state that HERMES tells; the
    green "development done" beside them is one, and now stands out.
  - *One step under every title* (R10): the title had its own margin over the padding of the page, 56 px of void
    under the header; a form or a card that followed it stood at 12 px. Both are now on the rhythm of the page.
  - *The sections of the profile are the folded panels of the theme* (R11): bare triangles read as an unfinished
    page; the fields and what the form posts are unchanged.
  - *The chip of a figure has the corners of a tag*: it may run on two lines in a narrow cell (the note of the
    throughput), which a pill does not hold.
  - *An open panel in a bar takes half the window at most* (R28): the selection panel of "Work items" covered the
    rows it changes; `scroll-padding-bottom` follows, so that a focused row is not under it.
  - *A cell with a line under its value keeps 10rem in a table written by hand* (R17): on a phone the note of a
    request of "Links" was written one word a line, in a column that the card scrolls anyway.
  - *The copied list of "To do" keeps plain tables with inline styles* (`work-queues.md` R33): its cells now have a
    line under each row, in the hairline of the theme, and more room, in place of a full grid. The width of each
    table is left to its content: a mail client that ignores `max-width` would stretch a table set to 100 %.
  - *A page that has nothing yet shows a frame in dashes* (R11): "Sync log", "Release notes" and "Roles" opened on one
    grey line under their title, which read as a page that failed to load. Only the sentence that follows the title
    is framed: the "None." of a section of the report stays a line.
  - *The numbers of "Learning" stand in a card of figures* (R11), as on every other page: they stood bare under
    their heading, against the table that follows.
  - *The colon of a composed text* (R25): four texts of "To do" and one of a release were composed in code with
    ": ", which the typography of the catalogue never reached; `colon()` (`Texts.kt`) writes it.
- **All that follows a legend goes under it** (2026-12-27, #257, R19): the legend floats, to stand inside its card, and
  only the element right after it was put under it. In "Blocked by" that element is a hidden field, so the first box
  stood at the right of the card and past the window. `tools/layout_check.mjs` now opens the form of a blocked work
  item.
- **One word for each thing** (2026-12-28, #246, accepted by the owner on 2026-12-27): headings are verbs, so that
  none can meet the name of a page. "Release" / "version" is what the team delivers: the trackers call it a
  milestone, which a team reads as a step of a plan. The page of the synchronisations is "Sync log" / "Journal",
  because "History" also named what is read in the tracker; rejected: "Synchronisations", too close to the page
  "Synchronise" beside it. The addresses and anchors keep their old words, so that bookmarks live. A text written to
  a tracker or read back from one did not change.
- **The navigation of a phone scrolls** (2026-12-28, #246, R29): on two rows that wrap, the header took 249 px of a
  phone at 360 px, and 133 on one line each. Rejected: a menu behind a button, one more press for every page. The order
  of the keyboard stays that of the page, the navigation then the states, although the states are drawn first: they lead
  to pages that the navigation has too.
- **A box folds the filters, not a `details`** (2026-12-28, #246, R30): a stylesheet cannot open a closed `details` again
  on a wide window in every engine, that of the window of HERMES included, and a script would fold them after the first
  drawing. The list of "Work items" starts at 570 px on a phone, 933 before.
- **The sentence of a state is its `title`, drawn on focus** (2026-12-28, #246, R31): one text for the pointer, the
  keyboard and the screen reader. Pitfall: the band was cut above and below with all that it held; the cut is now that
  of the layer that carries its ground.
- **A card in a closed panel is measured with its panel open** (2026-12-30, #221, R17): side by side, the closed panels of
  "Work items" are laid out at 261 px, narrower than any card that someone sees, and the check refused there a table that
  fits at every width once its panel is open. Rejected: to leave out what is closed, since the table of the stuck work
  items would then be measured with the long contents only.
- **The tables of the report fold too** (2026-12-30, #220, R16): at 360 px the ongoing releases scrolled sideways, and
  the risk, the column to look at, was out of sight. The release and its risk stay, as the change of an indicator does.
  In a product, the figures that carry the part of each tracker fold as well: in columns, their parts took a line a word.
  The browser check measures the cards of the report from now on, in the demo, which had one tracker then.

### Open questions

None.
