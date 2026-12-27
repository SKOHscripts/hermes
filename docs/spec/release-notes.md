# Release notes

_Role: the drafts of release notes: a draft is built from one or several parent work items, one section per parent
and per child, pre-filled with the description and the comments people wrote, then edited and kept locally, with
its header table and its final section, resynced without losing the edits, and exported as a PDF with its images
embedded. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/releasenotes/ReleaseNotes.kt`,
`reports/src/jvmMain/kotlin/com/skohscripts/hermes/reports/ReleaseNotePdf.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ReleaseNotesPage.kt`,
`app/src/jvmMain/resources/release-note.js`. Tests: `ReleaseNotesTest.kt`, `ReleaseNotePdfTest.kt`,
`ReleaseNotesPageTest.kt`, `ProductPagesTest.kt`, `ConformanceReplayTest.kt`, `tools/test_release_note_script.py`._

Status: the drafts implemented on 2026-12-19 (#141), the export as a PDF and its embedded images on 2026-12-19 (#142);
the state of a draft, and the buttons beside the title of a draft (#204), on 2026-12-24; the parents added to a draft,
the save as it is typed and the PDF in the look of the suite (#213), on 2026-12-24; the size of an image left out of
the PDF (#316), the PDF made without the network (#321), and the drafts of several trackers (#257), on 2026-12-27; a
product of several trackers is still refused at start (`product.md`, Status). Tickets: #20, #141, #142, #204, #213,
#257, #316, #321.

## 1. Business need

### Problem and goal

At each delivery the owner of a product writes a release note: what the version brings, item by item. The matter
is already in the tracker, as a parent work item and its child tasks, with their descriptions and the remarks made
along the way; copying it by hand into a document takes an afternoon and forgets a task. HERMES reads the parents
and their children, lays out one section per work item, and keeps the result as a draft that the owner rewrites
freely: the draft is the owner's text, and the tracker is never written. The reference is the release notes of the
Python HERMES, inventoried in `docs/inventory/release-notes.md`.

### Users and roles

- **The product owner**, who creates a draft, rewrites its sections, leaves some out, fills the header table and
  resyncs when tasks were added, then exports the PDF that is sent with the delivery. Reading the drafts needs the right
  to read the release notes; creating, saving, resyncing and deleting one needs the right to write them
  (`roles-permissions.md` R10). The drafts have no shared, read-only copy (REL-18).

### Requirements

#### What a draft is made of

- **R1.** When HERMES reads the parent numbers typed for a draft, it keeps the whole numbers from 1, with or
  without a "#" before them, each once, in the order typed; anything else is left out (REL-07).
- **R2.** When HERMES reads a parent for a draft, it asks the tracker for the work item and its children
  (`providers.md` R28) and takes them when there is one child or more. Else the parent keeps the title and the
  description that read gave, or, when it gave no title, those of the work item read on its own; its children are
  then the work items related to it in the same project, each read on its own, without comments, an unreadable one
  being skipped; and the parent itself is then taken without comments. A read that fails counts as a read that
  gave nothing, and a tracker without hierarchy or without links is not asked for them (REL-01, REL-11).
- **R3.** When HERMES builds the sections of a draft, each parent gives a section for itself, then one per child,
  in that order; a work item met twice, as a parent and as a child or under two parents, is kept once, where it
  was first met. The sections are numbered from 0 in that order and are all included. The heading of a section is
  "#<number> <title>". Its text is the description, trimmed, then, when people commented, the heading "##
  Comments" and one paragraph per comment in order of arrival, "<author> — <day> : <text>", the author being "?"
  when unknown, the day the first ten characters of the comment's time, left out with its dash when unknown, and
  the text trimmed; the parts are separated by an empty line (REL-02, REL-08, REL-09).
- **R4.** When a draft is created without a title, HERMES names it "Release Note — <title of the parent>" for one
  parent that has a title, "Release Note (#a, #b)" for several parents or for one without title, and "Release
  Note" without parent (REL-10).

#### The drafts

- **R5.** When `GET /release-notes` is requested, HERMES answers the page "Release notes · HERMES": the navigation
  (`application-theme.md` R4), the heading, the project line, the notice of the last action once, and the drafts of
  the project, the last saved first, in a table: the title, which links to the draft, the parents as "#a, #b", in
  the monospace, the number of sections, the state of the draft (R15), and the day and time of the last save, in the
  monospace; "No draft yet." when there is none; each row ends with the link "PDF" (R11). Under "New release note",
  a form takes the parent work items, "their numbers separated by spaces or commas", required, an optional title of
  500 characters at most, and the button "Create the draft" (REL-06, REL-17). In a product of several trackers, the
  page covers them, with a form for each, as `product.md` R62 says.
- **R6.** When that form is sent (`POST /release-notes`), HERMES reads the numbers (R1), separated by spaces,
  commas or semicolons. Without number it says "A release note needs the number of one parent work item or more."
  and creates nothing. Else it reads each parent (R2); when one gave neither title, nor description, nor child, it
  says "Work item #<n> could not be read: no draft was created." and creates nothing. Else it keeps a draft
  (`storage.md` R21) with the parents, the title typed, trimmed and cut at 500 characters, or the default one
  (R4), the sections (R3), an empty summary, an empty final section and no component, and answers 303 to the page
  of the draft, which says "Created with <n> sections.". When reads of the tracker failed, the sentence "<k>
  reads of the tracker failed, the first: <what>: <reason>." follows either notice, `<what>` being "the children
  of #<n>", "work item #<n>" or "the work items related to #<n>", and each failure is logged. The profile always
  names its delivery tracker, so the form is never disabled (REL-07, REL-10). In a product of several trackers, the
  address of the form names one of them (`product.md` R63).
- **R7.** When `GET /release-notes/<id>` is requested, HERMES answers the page "Release note · HERMES" of that draft
  of the project, or 404 when the project has none of that number: the title as heading, with beside it the buttons
  "Export as PDF" (R11) and "Back to the drafts"; the notice once; the line "Parents: #a, #b · <n> sections · last
  saved <day and time>", the numbers and the time in the monospace, followed by the state of the draft (R15); and
  one form with the title, required; the summary; under "Header table", one group of seven fields per component,
  "Software", "URL", "Version", "Type", "Format", "Release note URL" and "Date", then one empty group, "New
  component"; under "Sections (<n>)", one group per section in their order, named by the number of its work item, in
  the monospace, followed by the chip "left out" for a section that is not included and by the outlined chip "no
  text" for an included one whose text is blank, with the box "Include", the heading and the text; after the
  sections, the field "Add parent work items, their numbers separated by spaces or commas" with the button "Add" and
  "Each one comes with its child work items; the sections already here are kept." (R16); under "Additional
  elements", the final section; and the button "Save", followed by "The PDF is the draft as last saved, with the
  included sections.". After it come the button "Resync" and a box to tick with the button "Delete" (REL-12, REL-14,
  REL-15). In a product of several trackers, the address of the page and of its forms names the tracker, and so do its
  numbers (`product.md` R62, R63).
- **R8.** When that form is sent (`POST /release-notes/<id>`), HERMES replaces the title, trimmed and cut at 500
  characters, a blank one keeping the old; the summary and the final section; the header table, built from the
  groups in their order, each value trimmed, a group with seven empty fields being left out, so that emptying a
  component removes it; and, for each section the form carries, its heading, its text and whether its box is
  ticked. The order of the sections is not sent and stays. The line ends CR LF that a browser sends become LF.
  HERMES dates the save, adds the parents the form names (R16), says "Saved." and comes back to the page; 404 for an
  unknown draft (REL-13, REL-14). A form sent in the background is answered as R17 says.
- **R9.** When "Resync" is sent (`POST /release-notes/<id>/refresh`), HERMES reads the parents of the draft again
  (R2) and builds their sections (R3). A work item the draft already has keeps its heading, its text, its box and
  its order: the newer description of the tracker is not taken. A new work item is added with the tracker's text,
  after the last order kept, in the order of the fresh list, so that no two sections share an order. A section
  whose work item is no longer returned is dropped, unless a read of the tracker failed: then every section is
  kept. The title, the summary, the final section and the header table are untouched. HERMES dates the save and
  says "Resynced: <a> added, <d> dropped.", followed, when reads failed, by the sentence of R6 and "No section was
  dropped."; 404 for an unknown draft (REL-03, REL-16).
- **R10.** When "Delete" is sent (`POST /release-notes/<id>/delete`), HERMES deletes nothing unless the box is
  ticked, and says "Tick the box to delete the draft."; ticked, it deletes the draft, comes back to the list and
  says "Deleted: <title>."; 404 for an unknown draft. Nothing of these pages writes to the tracker, and the four
  forms answer 403 to a form of another site (`work-queues.md` R34) (REL-06).
- **R15.** When HERMES tells the state of a draft, on the list of R5 and on the page of R7, it reads what its PDF
  would print (R12): "no section included", in an outlined chip, when the draft includes no section; "<n> sections
  without text", in an outlined chip, when <n> included sections have a blank text, which the PDF prints as "No
  content for this item."; and "ready", in a plain chip, otherwise (`application-theme.md` R8). A section left out
  counts for nothing. The state is counted from the draft as last saved, and is kept nowhere.
- **R16.** When the form of R7 is sent with numbers in "Add parent work items" (`parents`, read as in R1), HERMES
  saves the form first (R8), then adds as parents of the draft the numbers it does not have yet: it reads each of
  them with its children (R2) and builds their sections (R3). A work item the draft already has keeps its section as
  it is; a new one is added with the tracker's text, after the last order of the draft, in the order read. A number
  that names nothing readable (R6) is not added, and the others are. A resync (R9) reads the added parents as the
  first ones, and so keeps their sections. After "Saved.", HERMES says "Added <p> parents, with <s> new sections."
  when it added some, "Already a parent: #a, #b." for the numbers the draft had, "Could not be read, not added: #c."
  for those that name nothing readable, and the sentence of R6 when reads of the tracker failed.
- **R17.** When the page of a draft runs its script, what is typed in the form of R7 is saved without "Save". The
  script sends the form in the background (`POST /release-notes/<id>` with `background`), without the numbers of
  "Add parent work items": two seconds after the last change of a field, at once when a field that changed is left
  or a box is ticked, and when the page is hidden or left with a change that is not saved. HERMES then saves the
  form as in R8, adds no parent, sets no notice, and answers the line of R7, parents, sections, last save and state,
  in place of the page; the script shows it in place of the line, followed by "Saved as you type.". The chips "left
  out" and "no text" of a section follow its box and its text as they change. While a change is not saved, a link of
  the page that is followed and another form that is sent, "Resync" or "Delete", wait for the save, so that the PDF
  and the resync read what was typed. When a save fails, the page says "Not saved: HERMES did not answer. Your text
  is still on this page; "Save" tries again.", in an alert, and the next change tries again. Under "Save", the
  script shows "What you type is saved as you go.". Without script, the page works as R7 and R8 say.

#### The drafts of a product of several trackers

- **R18.** When the trackers of the profile change, from one to several, back to one, or to another name, HERMES finds
  every draft of a tracker that stays, as it was written: a draft is kept under the address and the project of its
  tracker, never under a name (`storage.md` R21). An address kept from before the change leads to it by its number,
  alone (`/release-notes/<id>`) or after any name (`/release-notes/<name>/<id>`): the page answers 303 to the address
  that the draft has now (R7, `product.md` R63), and the PDF is given at once. A draft whose tracker left the profile,
  or takes no part in the releases any more (`product.md` R48), is on no page and answers 404; it stays in the store,
  and is back with its tracker.
- **R19.** When a form comes from a page of a draft opened before such a change, "Save", the save of the script (R17),
  "Resync" or "Delete", HERMES does what it asks on the draft of that number, then leads to the address that the draft
  has now. Nothing typed in that page is lost.
- **R20.** When HERMES reads for a draft its parents and their children (R2) or its images (R14), it asks the tracker of
  the draft, with the token of that tracker and no other, whatever numbers the trackers have in common. In a form of the
  tracker `lib`, "lib#12" is read as "12"; "app#12", which names another tracker, is left out as what is not a number is
  (R1). An image on another server than that of the tracker, be it the server of another tracker, is read as one of any
  other site, without a token (`providers.md` R29).

#### The export

- **R11.** When `GET /release-notes/<id>/export.pdf` is requested, HERMES answers the draft as last saved as a
  PDF, `application/pdf`, to download under the name `release-note-<id>.pdf`; 404 for an unknown draft. The PDF
  is built at each request and kept nowhere (REL-04, REL-21).
- **R12.** When HERMES lays a draft out, the PDF is A4, in the look of the suite. Each page ends with "Release Note
  · <title>" on the left, a title of more than 60 characters being cut there and ended with "…", and with "page <n>
  / <total>" on the right. The first page opens on the title block: "Release Note" in small spaced capitals in the
  accent colour, the title, "Generated on <day>", and a rule in the accent colour. Then come the header table when
  the draft has components, in a tinted card that is never cut between two pages, one row per field in the order of
  R7 and one column per component, the name of the field first, the names of the components in bold; under
  "Summary", the summary, when it is not blank; under "Details", each included section in their order, a fine line
  between two of them, its heading, where the number of the work item that starts it is shown as a label, then its
  text, or "No content for this item." when the text is blank, and "No section is included." when none is; under
  "Additional elements", the final section, when it is not blank. A section left out is not printed (REL-04,
  REL-19). A heading is never the last line of a page. In a text (R13), a heading is printed in small spaced
  capitals, smaller than the headings of the note; a table has a tinted header row and fine lines, and none of its
  rows is cut between two pages; a code block is on a tinted background; a quote has a bar in the accent colour; a
  link is in the accent colour. Every colour is one of the suite theme in its light scheme (`docs/spec/theme.md` R1
  of SKOHscripts/wip), read from the `wip` pin when HERMES is built: the page colour for the tints, the text, the
  secondary text, the separator, the fill and the accent. The text is set in Noto Sans, the print font of the suite
  (`docs/spec/theme.md` R10 of SKOHscripts/wip), embedded in the file with its bold and its italics, so that it
  prints the same on every machine; code keeps the monospace built into the format.
- **R13.** When HERMES prints a text of a draft, the summary, the text of a section or the final section, it renders
  its Markdown: headings, lists, bold, links, tables, code blocks, quotes, and a line end inside a paragraph as a line
  break; the HTML the text holds is kept as it is, as the texts come from the owner's own tracker and edits. The
  attributes in braces that a tracker writes right after a Markdown image, such as `{width=600 height=400}`, are not
  printed: the image keeps its own size, never wider than the text. A cell of the header table renders the Markdown of
  one line, so that it may hold a link (REL-20).
- **R14.** When HERMES prints a text of a draft, it first embeds its images: for each Markdown image and each HTML
  `img` of the summary, of the included sections and of the final section, it reads the file and puts it in the page
  in place of its address; the draft itself is not changed. An upload of the tracker,
  `/uploads/<32 hexadecimal digits>/<file>`, relative or not, is read through the API of the project (`providers.md`
  R29), then, when its address was a whole web address, at that address; another web address is read as it is; any
  other reference has no source. A reference without source, a file that could not be read, and a file that is not a
  PNG, a JPEG, a GIF or a BMP by the end of its address stay as they are: a link the PDF cannot follow costs an image,
  never the export. An address met twice in a text is read once. While it makes the PDF, HERMES reads nothing else: no
  address left in a text is asked for, an image, a style sheet or a background, and the links of the text stay links.
  HERMES logs "release notes: images of draft <id>: <f> found, <e> embedded, <u> without source, <r> not read, <s> not
  images" when the texts hold an image, each file not read with its reason, and "release notes: draft <id> holds <n>
  upload references, none written as an image" when they hold uploads but no image (REL-05, REL-22, REL-23, REL-24).

### Business rules and data

- **A draft** belongs to a project of a tracker. It has a number given by the store, its parents, a title, a
  summary, sections, a final section, a header table, and the times it was created and last saved.
- **A section** has the number of the work item it came from, a heading, a text in Markdown, an order and whether
  it is included. Leaving a section out does not lose it.
- **A component** of the header table has seven texts: software, URL, version, type, format, release note URL and
  date. A text may hold a Markdown link.
- **The words written into a draft**, "Release Note" and "Comments", come from the message catalogue, as every
  text of the pages.

### Errors and edge cases

- A parent number that names no work item creates no draft (R6); at a resync it gives a section the draft already
  has or an empty one, and, as its reads failed, drops nothing (R9).
- A tracker that fails for the children only gives a draft from the related work items, and the notice says so
  (R6); nothing is retried.
- A link to a work item of another project is not followed: its number would name another work item of this
  project (R2).
- A draft of a project that the page does not cover, or an unknown number, is not found (R7 to R10, R18).
- A form that carries no section, or not all of them, leaves the others as they are (R8).
- A number to add that the draft already has as a parent, or that names nothing readable, adds nothing, and the
  notice names it (R16).
- A save in the background that fails, or that is sent for a draft deleted since, leaves the text in the page and
  says so (R17).
- An image on another host than the tracker's is read without the token (`providers.md` R29).
- A character Noto Sans does not have (an arrow, a symbol, a script other than Latin, Greek and Cyrillic) prints as
  "#" (R12).

### Non-functional requirements

- **Read-only for the tracker.** Creating and resyncing read; no request with a method other than GET is sent but
  the query of `providers.md` R28, which is a read.
- **Requests.** A parent costs one query, at the creation, at a resync and when it is added; in the fallback, two
  requests for the related work items, then one per related work item. An export costs one request per distinct
  image of a text, two for an upload whose API read fails.
- **Rendering.** The PDF is rendered off the request thread, on `Dispatchers.Default`.
- **Saves.** The script writes the store once per pause of two seconds at most, never at each key, and sends nothing
  while nothing changed (R17).
- **Accessibility.** The sentence of a failed save is an alert; "Saved as you type." is said politely to a screen
  reader, once, as it is shown at the first save and stays (R17).

### Success criteria

- R1: the numbers kept and left out, with and without "#" (`ReleaseNotesTest.kt::readsTheParentNumbers`), and the
  fixture `release-notes/parentNumbers.json`, replayed (the replay of `conformance.md`).
- R2: the fixture `release-notes/fallbackSource.json`, replayed; through the page, the related work items of the
  project when there is no child, a link to another project left out, and the fallback when the read of the
  children fails (`ReleaseNotesPageTest.kt::fallsBackOnTheRelatedWorkItems`).
- R3: the fixture `release-notes/draftSections.json`, replayed, and the sections of a draft of two parents
  (`ReleaseNotesPageTest.kt::createsADraftFromItsParents`).
- R4: the fixture `release-notes/defaultTitle.json`, replayed, and the titles of three drafts
  (`ReleaseNotesPageTest.kt::createsADraftFromItsParents`).
- R5: the empty page with its form, then the table, its order, its link, the state of each draft in its chip and the
  drafts of another project left out (`ReleaseNotesPageTest.kt::listsTheDrafts`).
- R6: the draft created from two parents, its sections, the three titles, no number, an unreadable parent, a form
  of another site, and no write attempt (`ReleaseNotesPageTest.kt::createsADraftFromItsParents`), and
  `ReleaseNotesPageTest.kt::fallsBackOnTheRelatedWorkItems` for the sentence of the failed reads.
- R7: the buttons beside the title, the line and the state after it, each field of the form, the order of the
  sections, the chip of a section left out and of one without text, the empty component, the field that adds
  parents, the other forms, an unknown draft (`ReleaseNotesPageTest.kt::showsTheDraftToEdit`).
- R8: each part replaced, the line ends, an unticked box, an empty component left out, a blank title, a section
  the form does not carry, an unknown draft, a form of another site (`ReleaseNotesPageTest.kt::savesADraft`), and
  the fixture `release-notes/componentTable.json`, replayed.
- R9: the fixture `release-notes/resyncMerge.json`, replayed; the orders after a resync and a dropped section
  (`ReleaseNotesTest.kt::ordersNewSectionsAfterTheKeptOnes`); every section kept when a read failed
  (`ReleaseNotesTest.kt::keepsEverySectionWhenAReadFailed`); through the page, with its notices
  (`ReleaseNotesPageTest.kt::resyncsADraft`).
- R11: the status, the type, the file name, the first bytes of a PDF, an unknown draft, no write attempt
  (`ReleaseNotesPageTest.kt::exportsADraftAsAPdf`).
- R12: the texts of the page in their order, the title block, the header table by rows in its card, the number of a
  work item as a label, the placeholders, the parts left out when blank, the two feet of a page, a long title cut,
  and no colour but those of the light scheme (`ReleaseNotePdfTest.kt::laysOutTheNote`); the PDF, its texts, its
  feet with the page count, a section left out, and one image of the size embedded
  (`ReleaseNotePdfTest.kt::rendersThePdf`); the four faces embedded, and a ligature, a typographic apostrophe, Greek
  and Cyrillic printed as written (`ReleaseNotePdfTest.kt::embedsThePrintFont`).
- R13: each construct and the HTML kept (`ReleaseNotePdfTest.kt::rendersTheMarkdown`); the attributes of an image left
  out in a paragraph, a link and a table, the other braces and a code span kept
  (`ReleaseNotePdfTest.kt::leavesOutTheSizeOfAnImage`), and none in the texts of the PDF
  (`ReleaseNotePdfTest.kt::rendersThePdf`); a link in a cell of the header table
  (`ReleaseNotePdfTest.kt::laysOutTheNote`).
- R14: the fixture `release-notes/imageSources.json`, replayed; a Markdown and an HTML image embedded, the second
  source, one read for two references, and the three kinds left as they are, with the counts
  (`ReleaseNotePdfTest.kt::embedsTheImages`); through the page, an upload read with the token, an image of another
  host not read, a section left out not read, and the two log lines
  (`ReleaseNotesPageTest.kt::exportsADraftAsAPdf`); no call to a server while the PDF is made, for an image, a style
  sheet, an import and a background, and a link kept (`ReleaseNotePdfTest.kt::asksNothingOfTheNetwork`).
- R15: a draft that is ready, included sections without text, a blank text, a section left out, a draft that
  includes nothing and one without section (`ReleaseNotesTest.kt::tellsTheStateOfADraft`).
- R10: the box not ticked, the deletion and its notice, an unknown draft, a form of another site
  (`ReleaseNotesPageTest.kt::deletesADraft`).
- R16: the parents and the sections after an addition, a work item the draft already has, the orders that follow the
  last one (`ReleaseNotesTest.kt::addsParentsToADraft`); through the page, the form saved first, a parent added with
  its children, a number the draft has, one that names nothing, the notices, and a resync that keeps the added
  sections (`ReleaseNotesPageTest.kt::addsParentsToADraft`).
- R17: the form saved in the background without notice, the line answered, the numbers to add left alone, an unknown
  draft, a form of another site, and the page that carries the script with its sentences
  (`ReleaseNotesPageTest.kt::savesADraftInTheBackground`); the script, run in Node: a save two seconds after the
  last change and at once when a field is left, the numbers to add not sent, the line replaced, the chips of a
  section (`tools/test_release_note_script.py::ReleaseNoteScriptTest.test_saves_what_is_typed`); a failed save said
  and tried again (`tools/test_release_note_script.py::ReleaseNoteScriptTest.test_says_a_failed_save`); a link and
  another form that wait for the save, and a page that is hidden
  (`tools/test_release_note_script.py::ReleaseNoteScriptTest.test_makes_the_page_wait`); a hidden chip that the
  stylesheet does not draw
  (`tools/test_release_note_script.py::ReleaseNoteScriptTest.test_a_hidden_chip_is_not_drawn`).
- R18: a draft written with one tracker, found with three at its address of before, on the list and in its PDF, then
  under another name, then with one tracker again, the same in the store each time; one whose tracker takes no part in
  the releases, then left the profile, and is back (`ProductPagesTest.kt::findsADraftWhenTheTrackersChange`).
- R19: the forms of a page opened with one tracker, sent when there are three, and the other way round: the save of the
  script, "Save", "Resync" and "Delete"; a tracker whose name is the number of the draft
  (`ProductPagesTest.kt::savesAPageOpenedBeforeTheTrackersChanged`).
- R20: trackers with the same numbers, each refusing any token but its own: the sections of a new draft, of a parent
  added and of a resync, an image of the tracker, one on the server of another, and the numbers typed with a name
  (`ProductPagesTest.kt::readsForADraftInItsTracker`).

### Out of scope

- **A second font for arrows and symbols, and the monospace of the theme for code**: when a note needs them; the
  suite keeps one print font.
- **A comparison with the reference's PDF**, page by page: parity is on content (`docs/plan/README.md`), and step
  A2 of `skeleton.md` leaves the owner's sample to the owner.
- **The rights that read and write the release notes** (REL-18): `roles-permissions.md` R10.
- **Changing the order of the sections**: the reference does not offer it either.
- **Removing a parent from a draft**: its sections are left out one by one, or the draft is started again.
- **A release note over several trackers**: it comes with the releases of a product (`product.md` R29).
- **A cover page and a table of contents in the PDF**: the owner chose the sober layout on 2026-12-24 (#213).
- **Keeping in the browser what could not be saved**: a failed save leaves the text in the page, which says so
  (R17).

## 2. Technical solution

### Design

- `core`, `releasenotes/ReleaseNotes.kt`, pure and common: `parentNumbers` (R1), `releaseParent` (R2), which takes
  the three reads as functions and is inline so that they may suspend, `draftSections` (R3), `defaultTitle` (R4),
  `componentTable` (R8), `resyncMerge` (R9), `draftState` (R15) and `withParents` (R16), with the types
  `ReleaseNote`, `NoteSection` and `DraftState`, serialisable for the store where the store keeps them, and
  `COMPONENT_FIELDS`.
- `app`, `ReleaseNotesPage.kt`: `releaseNotesPages` installs the list, a creation for each tracker, and the five routes
  of a draft at two addresses, by its number alone and after a name (R18). `draft` finds it by its number among the
  trackers covered, with the `Reached` (`ProductReader.kt`) that everything about it goes through. `families` reads the
  parents through the connector and gathers the failures; the drafts are read and kept through `LocalStore`
  (`storage.md` R21). `ToDoView.kt`: `pagesNav` gains "Release notes". `Main.kt` installs the pages.
- `app`, `ReleaseNotesPage.kt`: the route of R8 saves, then adds the parents of R16 through `families` and
  `withParents`; sent with `background`, it answers `draftLine`, the line the page also writes, as a fragment of
  HTML (R17). `release-note.js`, read from the resources and written in the page of a draft, saves as it is typed:
  it finds the form by its `data-autosave` attribute, which names the element of the line, and shows the three
  sentences the page writes hidden, `draft-saved`, `draft-failed` and `draft-autosave`. The page writes the two
  chips of each section, `left-out-<n>` and `no-text-<n>`, the one that does not apply hidden, so that the script
  only shows and hides them (`assets/app.css`: a hidden chip is not drawn).
- `core`, `ReleaseNotes.kt`: `imageSources` (R14), the addresses to try for a reference.
- `reports`, `ReleaseNotePdf.kt`, on the JVM: `releaseNoteHtml` builds the page of R12 from a draft and
  `NotePdfTexts`, the texts the application gives it from its catalogue; `markdown` renders a text with commonmark
  and its tables extension (R13); `pdf` hands the page to OpenHTMLtoPDF through jsoup, which reads HTML as a
  browser does, with the four faces of the print font, which `reports/build.gradle.kts` takes from the `wip` pin
  into the resources of the module, under `print/`, with their licence and with `tokens.css`, the tokens of the
  theme, whose light scheme `PRINT_COLOURS` reads by token name; `PDF_FONT` is the family a page names, and
  `FOOTER_TITLE_LENGTH` the longest title of a foot; `embedImages` rewrites the image references of a text from
  the sources and the read it is given, and counts them in `ImageCounts` (R14).
- `app`, `ReleaseNotesPage.kt`: the route of R11 embeds the images through `DeliveryTracker.attachment`, logs
  their counts, and renders.
- The demo tracker gives work item 1 an image, a comment and two child tasks (`skeleton.md` R19).

### Data model and migrations

The table `release_note` of `storage.md` (version 6 of the schema): a draft is one JSON document, with the times of
its creation and of its last save beside it. Several trackers need no migration: a draft is kept under the address and
the project of its tracker since the first version of the table, and its number is given once in the file.

### Interfaces

With several trackers, `<id>` is `<name>/<id>`, and each route takes `tracker=<name>`, repeated for several, the
trackers shown (`product.md` R43). Both forms lead to the draft, whatever the trackers are (R18).

| Route | Parameters | Answer |
|---|---|---|
| `GET /release-notes` | none | the list and the form (R5) |
| `POST /release-notes`, or `/release-notes/<name>/new` with several trackers | `parents`, `title` | 303 to the draft, or to the list when nothing was created (R6) |
| `GET /release-notes/<id>` | none | the page of the draft, or 404 (R7) |
| `POST /release-notes/<id>` | `title`, `intro`, `extra`; one of each of the seven fields per component; `heading-<n>`, `body-<n>`, `included-<n>` per section of work item `<n>`; `parents`, the numbers to add (R16); `background`, any value, for a save of the script (R17) | 303 to the draft (R8, R16); with `background`, 200 and the line of the draft as HTML (R17) |
| `POST /release-notes/<id>/refresh` | none | 303 to the draft (R9) |
| `GET /release-notes/<id>/export.pdf` | none | the PDF, or 404 (R11) |
| `POST /release-notes/<id>/delete` | `confirm`, "yes" | 303 to the list, or to the draft when not confirmed (R10) |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 to R4 | `ReleaseNotes.kt` | `ReleaseNotesTest.kt`, `ConformanceReplayTest.kt`, `ReleaseNotesPageTest.kt` |
| R5 to R7, R10 | `ReleaseNotesPage.kt` | `ReleaseNotesPageTest.kt` |
| R8, R9 | `ReleaseNotesPage.kt`, `ReleaseNotes.kt` | `ReleaseNotesPageTest.kt`, `ReleaseNotesTest.kt`, `ConformanceReplayTest.kt` |
| R11 | `ReleaseNotesPage.kt` | `ReleaseNotesPageTest.kt` |
| R12, R13 | `ReleaseNotePdf.kt`, `reports/build.gradle.kts` | `ReleaseNotePdfTest.kt` |
| R14 | `ReleaseNotePdf.kt`, `ReleaseNotes.kt` (`imageSources`), `ReleaseNotesPage.kt` | `ReleaseNotePdfTest.kt`, `ConformanceReplayTest.kt`, `ReleaseNotesPageTest.kt` |
| R15 | `ReleaseNotes.kt` (`draftState`), `ReleaseNotesPage.kt` | `ReleaseNotesTest.kt` |
| R16 | `ReleaseNotes.kt` (`withParents`), `ReleaseNotesPage.kt` | `ReleaseNotesTest.kt`, `ReleaseNotesPageTest.kt` |
| R17 | `ReleaseNotesPage.kt` (`draftLine`), `release-note.js`, `assets/app.css` | `ReleaseNotesPageTest.kt`, `tools/test_release_note_script.py` |
| R18 to R20 | `ReleaseNotesPage.kt` | `ProductPagesTest.kt` |

### Decisions and pitfalls

- **The state of a draft is what its PDF would lack, counted and never stored** (2026-12-24, #204): the approved
  look asks for a chip that tells the state of a draft, and a draft has no state of its own: nobody declares it
  finished. What can be told without asking is what the export would print in place of a text, "No content for this
  item." and "No section is included." (R12), so the chip says that before the export does. It is outlined when
  something lacks and plain when the draft is "ready": green is kept for what is done (`application-theme.md` R8),
  and a draft is never done here, it is sent. Rejected: a state stored with the draft ("to review", "sent"), a field
  to keep up by hand that the reference does not have; "edited or not", which a resync or a save without change
  would make false.
- **"Export as PDF" and "Back to the drafts" are buttons beside the title of a draft** (2026-12-24, #204): they were
  two links under the forms, after a long page. The sentence that says what the PDF holds stays under "Save", where
  it matters: the export reads the draft as last saved, not the fields being typed.
- **The blocks that HERMES writes in a description stay in the note** (2026-12-26, #294): a section starts with the
  whole description, the "Blocked by" table and the steering block with the opinions of the stakeholders included, as
  in the reference. The owner keeps them in their notes. Whoever sends a note outside removes them by hand. Rejected:
  leaving out both blocks, or the steering block alone.
- **A new section never shares the order of a kept one** (2026-12-19, #141): the reference gives a new work item
  its position in the fresh list, which can equal the order of a kept section (REL-16). The owner decided on
  2026-12-18 that the defect is fixed; a new section comes after the last kept order.
- **A failed read drops nothing** (2026-12-19, #141): in the reference a tracker out of reach at a resync gives
  parents without children, and every child section is dropped with its edits. The resync keeps every section as
  soon as one read failed, and says so.
- **A parent that cannot be read creates no draft** (2026-12-19, #141): the reference creates a draft of one empty
  section for a mistyped number.
- **The failed reads are said** (2026-12-19, #141): the reference falls back on the related work items silently,
  and the draft then misses the tasks without a word.
- **One field for the parents, one empty component** (2026-12-19, #141): the reference adds and removes rows and
  cards with a script. The pages have no script but the copy: the numbers are typed in one field, and a new
  component is offered after the others at each display.
- **A box to tick before deleting**, as for the themes (`themes.md`), and the deletion on the page of the draft
  only: the list has no button per row.
- **A draft is one JSON document** (2026-12-19, #141), as in the reference, where the sections and the components
  are JSON columns: nothing queries inside a draft.
- **The token never leaves the tracker** (2026-12-19, #142): the reference reads every image with its tracker
  client, so an image of another site receives the token. The connector sends it to the tracker's own address
  only (`providers.md` R29).
- **The type of an image is read from its address** (2026-12-19, #142), as the reference does, and only the types
  the PDF library draws are embedded: PNG, JPEG, GIF and BMP. An SVG or a WebP stays a link.
- **The PDF is made without the network** (2026-12-27, #321): OpenHTMLtoPDF downloads by itself what the page still
  names: an image that HERMES could not read, a style sheet, a background. It has no time limit and logs nothing, so a
  server that never answered held the export for ever. What the page needs is embedded first, by the client of HERMES,
  which gives up after a while and logs what it could not read (R14). Rejected: a time limit on the downloads of the
  renderer, which would ask again for what HERMES has just failed to read.
- **commonmark for the Markdown** (2026-12-19, #142): the reference uses a Markdown library with tables, fenced
  code and line breaks; commonmark with its tables extension and a soft break rendered as a line break gives the
  same constructs. Rejected: a renderer of our own.
- **The size written after an image is left out, not applied** (2026-12-27, #316): GitLab writes it after each image
  pasted in a text. The reference reads it and prints the image at its own size, bounded by the width of the text, and
  the owner found their notes right but for this text beside the images. Rejected: the image extension of commonmark,
  which would give the image that size, and so change images the owner accepts.
- **The headings of a text are printed smaller than those of the page** (2026-12-19, #142): the "## Comments" of a
  section would else look like a part of the note.
- **The export prints the draft as saved**: an edit that is not saved is not in the PDF, and the page says so. Where
  the script runs, the link waits for the save (R17).
- **A work item added along the way is one more parent** (2026-12-24, #213, the owner's choice): it comes with its
  children, and a resync reads it as the first ones. Rejected: the work item alone, which a resync would have to
  remember apart from the parents; a box to choose at each addition.
- **Adding is sending the form of the draft** (2026-12-24, #213): the field is part of that form, so that what is
  typed is saved before the parents are read, with or without script. Rejected: a form of its own, which loses the
  text typed where the script does not run.
- **The save as it is typed is the form of R8, sent in the background** (2026-12-24, #213): one route and one way to
  save, and the answer is the line of the page, so that the time and the state are written in one place. Rejected: a
  route of its own; a save at each key, which writes the store for nothing; a text kept in the browser, which a
  second machine would not see. "Save" stays: it is the page without script, and the way to try again.
- **The PDF takes the look of the suite, sober and without cover page** (2026-12-24, #213, the owner's choice): the
  layout no longer follows the reference, parity staying on content. Rejected: a table of contents; a cover page
  with a table of contents.
- **The colours of the PDF are the tokens of the pin, read when HERMES is built** (2026-12-24, #213): the reports
  module writes no colour, and a change of the theme reaches the PDF with the pin. The light scheme, as a PDF is
  printed.
- **The foot of a page names the note** (2026-12-24, #213): a page printed alone says where it comes from. A long
  title is cut at 60 characters, so that it never meets the page count.
- **The number of a draft leads to it, whatever name comes before** (2026-12-27, #257, R18, R19): it is given once in
  the file, so that HERMES has no tracker to choose, as it would for the number of a work item (`product.md` R4).
  Rejected: 404 without the right name, which loses the address of every draft, and the text of a page left open, the
  day a second tracker is listed; and the name kept with the draft, which would be wrong once it changes. Pitfall: the
  answer is 303, which a browser does not keep. With 301, it would go round in circles once the product is back to one
  tracker.
- **The text of a draft does not name its tracker** (2026-12-27, #257, `product.md` R62): a release note is read outside
  HERMES, by people who do not know the names of the profile. Rejected: "lib#12" in the headings and in the title given
  by default, where the PDF would then depend on the other trackers.
- **Pitfall: the numbers to add are never sent in the background**: a number half typed would be read as a parent.
- **Pitfall: a save in the background and a form that reads the draft would cross**, the older text winning: the
  script makes the other forms, the links and its own next save wait for the save in flight.
- **Pitfall: a page that closes may send 64 KiB at most**: the script asks the browser to keep that request alive
  only under that size; a larger draft relies on the save two seconds after the last change.
- **Pitfall: the line between two sections of the PDF belongs to the heading of the second**: drawn under the first,
  it would stay alone at the foot of a page.
- **Pitfall: capitals spaced wide are copied one letter per word** by a reader that searches or copies the PDF: the
  capitals of the title block and of the headings of a text are spaced lightly, and the test reads them as words.
- **Pitfall: the title is written in the stylesheet of the PDF**, for the foot of the pages: its quotes and its
  backslashes are escaped, and a "</" in it cannot end the stylesheet.
- **Pitfall: a chip is drawn even with the attribute `hidden`**, as the theme gives it a display: the stylesheet of
  the application says that a hidden chip is not drawn.
- **Pitfall: the renderer logs on the error output**, one line per font; its log is turned off.
- **Pitfall: the fallback path reads no comment**, even for the parent, whose comments the first read may have
  given: the fixture `fallbackSource` pins it.
- **Pitfall: a text area is sent with CR LF**: kept as sent, a section would never equal the text of the tracker
  again, and the PDF would print stray characters.

### Open questions

None.
