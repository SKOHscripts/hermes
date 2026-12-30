# Request links

_Role: the links between a request of a stakeholder and the work items that answer it: the link itself, kept in the
local store, the page that records, changes and deletes links, and the sync that reads the linked requests from the
request tracker and writes the solvable state, the version labels, the related marks, the steering block and the "to
arbitrate" label on the work items, the steering section at the end of the requests, and the dashboard that counts,
filters and groups the links, by batch, by version or by work item. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Links.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Sync.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Writes.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/SteeringBlock.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/SteeringSection.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Dashboard.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LinksPage.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/PlanningTracker.kt` (the preview). Tests: `LinksTest.kt`,
`SteeringSectionTest.kt`, `LinkSyncTest.kt`, `DryRunTest.kt`, `LinksPageTest.kt`, `PlanningTrackerTest.kt`._

Status: the link and its page implemented on 2026-12-19 (#102), the sync of the requests on 2026-12-19 (#105), its
labels and related marks on 2026-12-19 (#108), the request blockers through the dependency run on 2026-12-19 (#112),
the dashboard on 2026-12-19 (#116), its view by work item on 2026-12-23 (#117), the look of the page approved for
the application on 2026-12-24 (#204). The form of a new link above the tables (a part of R3, #245) implemented on
2026-12-25. The steering section of the requests (R27 to R29) implemented on 2026-12-26 (#280). The stakeholders of the
example (a part of R3, #345) implemented on 2026-12-27, what a tracker of requests that is read whole adds to them (parts of R3, R10 and R26, #461) on 2026-12-30, as are the link to the setting that lacks and the solvable state
of a profile without workflow states (parts of R3 and R11, #349) and the link to the key (a part of R7, #353). Tickets:
#11, #102, #105, #108, #112, #116, #117, #204, #245, #280, #345, #349, #353, #461.

## 1. Business need

### Problem and goal

Stakeholders ask for changes in a request tracker; the team delivers them as work items in a delivery tracker. The
product owner needs to know, for each request, which work items answer it, and for each work item, who is waiting
for it. Neither tracker knows the other: the reference implementation keeps the pairs itself, and everything it does
between the two trackers (the sync of a request's data, the steering block of a work item, the dashboard of what is
resolved and what drifts) starts from these links.

The first part gives the rewrite the link and the page where the product owner records it; the second reads the
linked requests from the request tracker, so that the page says what each request is and where it stands. The sync then
writes on the work items what their requests change and, when the profile asks for it, tells the people who follow a
request its priority, in the request itself.

### Users and roles

- **Product owner**: records the link when a request is accepted, adds work items to it as the team splits the work,
  and deletes a link recorded by mistake.

Once an administrator exists, reading the links and changing them each need their right (`roles-permissions.md` R10).

### Requirements

#### The link

- **R1.** A link pairs one request, named by its number in the request tracker of the profile, with the work items
  of the profile's project that answer it, named by their numbers, none included: a request can be followed before
  any work item exists (LNK-01). A request has several work items, and a work item is in the links of several
  requests (LNK-02). The links belong to the project of the delivery tracker and are kept in the local store.
- **R2.** When HERMES reads the work items of a link from a text, it splits the text at commas and semicolons, keeps
  the positive whole numbers, drops the blanks and everything else, and removes duplicates, keeping the first place
  of each number (LNK-14).

#### The page

- **R3.** When `GET /links` is requested, HERMES answers the page "Links · HERMES": the navigation
  (`application-theme.md` R4), the title with the project line, the notice of the last change, shown once, and the
  links in tables, grouped and ordered as R19 says. A row gives the request, "#<number>" in the monospace, linked to
  its address when the profile gives one (`dependencies.requestAddress`); its work items, one per line, each
  "#<number>" in the monospace, linked to the cached item's address and followed by its title, and by the green chip
  "closed" when it is closed, a number the cache does not hold shown alone, and "no work item", in the secondary
  colour, for none, then, when the request has a subject, "Look for similar work" (`machine-learning.md` R31), for who may read the work
  items; an open work item has "Put in “To do”" under it when its tracker is not in "To do" (`work-queues.md` R43), as a request has under its number when HERMES reads its tracker whole (`product.md` R77); and "Edit", a menu (`application-theme.md` R13) named "Edit the link of request #<number>" for
  who does not see the row, which opens the two forms of that link (R5, R6). A table has no column for what its
  caption says: the batch in the tables by batch, the version in those by version. A version that a release has for
  title, as it is or as the dependencies name it, leads to the page of that release (`forecast.md` R36). When HERMES reads the tracker of the requests whole, "See all the open requests of
  <name>", after the figures, leads to the page "Work items" with that tracker alone (`product.md` R48), for who may read it, a shared view excepted. Above the tables, between the
  figures and the line of the filters, stands the folded panel "New link" (`application-theme.md` R11, R28), the
  form of R4 with the sentence that names the project the work items belong to (LNK-01); after the tables come
  two more, the workbook
  (`collaborative-priorities.md` R14) and the exports (`exports-and-sharing.md` R1). Without a link, the page says
  "No link recorded.", shows the panel "New link" open, and keeps the two others. When
  the profile names no request tracker, the page says "The profile names no request tracker: links need one.",
  followed by the link to the setting (`settings.md` R10), and shows no form (LNK-27, the part of the profile). While
  stakeholders of the profile come from the example (`skeleton.md` R25), the page names them under its notice, "Amy
  Lind, Bo Chen come from the example profile: replace them with those who rate your requests.", then "Settings", which
  leads to their field, for who may change it; a shared view does not say it.
- **R4.** When `POST /links` is requested, HERMES records the link of the request whose number the form gives, with
  the work items read from its text (R2), redirects (303) to the page, and says "Link of request #<number>
  recorded.". A number that is not a positive whole number records nothing and says "A link needs the number of a
  request."; a request that has a link records nothing and says "Request #<number> already has a link: change it in
  the list." (LNK-13). A form sent from another origin gets 403 (`work-queues.md` R34), and without a request
  tracker in the profile the three forms get 404.
- **R5.** When `POST /links/<request>` is requested for a recorded link, HERMES replaces its work items with those
  read from the form's text (R2), an empty text leaving none, and says "Link of request #<number> changed."; an
  unknown request gets 404 (LNK-03, LNK-15).
- **R6.** When `POST /links/<request>/delete` is requested for a recorded link with the form's box ticked, HERMES
  deletes the link, and only the link: neither tracker is touched; it says "Link of request #<number> deleted.".
  The box, required by the form, is the confirmation: without it nothing is deleted and the page says "Tick the box
  to delete the link of request #<number>.". An unknown request gets 404 (LNK-03, LNK-16).

#### The sync of the requests

- **R7.** When the application starts with a profile that names a request tracker, it takes the tracker's key from
  the environment variable `HERMES_REQUEST_TRACKER_KEY` when it is set and not empty, otherwise from the system
  keyring (service "HERMES", account "<profile name>/request-tracker"), without the white space around it as for the
  token (`skeleton.md` R8), and starts without one when neither holds
  it or the keyring cannot be read: the page of links then says "No key for the request tracker: HERMES reads none of
  its requests." and offers no sync (LNK-27). A key stored on the page "Settings" offers the sync at once, or once
  HERMES restarts, and the page of links then says so instead (`settings.md` R9). A key of the keyring that was given for
  another address than that of the profile is as none: the page says so, and offers no sync (`settings.md` R17). Each of
  these sentences is followed by a link "Settings" for whoever may open that page (`roles-permissions.md` R10): to its
  secrets for a key to give, to its top, where the button that restarts HERMES is, for a key that waits. When the owner runs
  `hermes token set --request-tracker [--profile PATH]`, HERMES stores the line read as that key, as `skeleton.md`
  R9 does for the token, and prints "Key of the request tracker stored in the keyring for profile <name>.".
- **R8.** When `POST /links/sync` is requested and the key is known, HERMES reads each linked request through the
  connector (`providers.md` R17), one sync at a time, and keeps on its link the request's subject, status, batch,
  target version, closing date and last update, and the values of the custom fields that the profile follows
  (`requestTracker.followedFields`), a field being found by its name without case or accents and a missing one kept
  as empty, with the values of the sync before (LNK-04). A link without work item is read the same (LNK-26). A
  request that cannot be read keeps its error on its link, written on the standard error after "sync: ", and does
  not stop the others; the next read that succeeds clears it (LNK-21). The date of the last sync of a link changes
  when its request's data changed, the followed fields apart, or at its first sync (LNK-22). HERMES then redirects
  (303) to the page, which says "Synchronised: <n> requests read, <f> failed, <d> sub-requests discovered.",
  "request" and "sub-request" in the singular for one. The work items of a link changed during a sync are kept,
  and a link deleted during it stays deleted. The writes on the work items (R11 to R14) are planned with this read
  and sent after it, or held back (`dry-run.md` R6 to R9): the redirect then goes to `/sync/held`. Without the key the
  route gets 404, and a form sent from another origin 403.
- **R9.** When the request tracker has sub-requests (`providers.md` R21), HERMES discovers them: for a link that is
  not itself a discovered one and has at least one work item, the leaves of the request's tree (`providers.md`
  R18) that have no link yet are linked to the same work items and marked as sub-requests of that request. This
  happens at each sync, before the reads, which include the new links, when a link is recorded with work items,
  and when work items are given to a link that had none (LNK-12, LNK-15). A discovery that fails is written on the
  standard error after "sync: " and is tried again at the next sync; outside a sync it is not an error of the form.
  After a form, the notice goes on with "Sub-requests linked: #<a>, #<b>." when some were.
- **R10.** When the page lists links that were synchronised, each row also shows the subject after the request's
  number; for a discovered link, the mark "↳" before the number and "sub-request of #<parent>" on a line under it;
  the status in a chip, green once the request is resolved (R16), or "not synchronised", in the secondary colour,
  for a link without status that was never read; the batch or the target version (R3); the followed fields as
  "<name>: <value>", followed by "(was <old>)", or "(was empty)", when the value changed at the last sync; the time
  of the last sync in the machine's time zone, in the monospace; and, for a link whose last read or write failed,
  the red chip "failed" after the status, with the message on a line under it, without a cause that is not plain text
  (`history.md` R5). When HERMES reads the tracker of the requests whole, the column "Closed within 6 months" after the status gives
  the chance of each open one that the last refresh read, where `machine-learning.md` R71 shows it, "–" for the others; a page whose listed requests have none has
  no such column. A request that its last synchronisation, or the last refresh, has closed has neither this chance nor the button of R3. When the key is known, "Synchronise
  the requests", the button of R8, stands beside the title of the page.

#### What the sync writes on the work items

- **R11.** When a sync has read the requests (R8) and the profile names a solvable state
  (`workQueues.solvableState`), HERMES gives that state to each work item that a link targets, whose links were
  all read at least once and all have a status that starts with one of the profile's trigger statuses
  (`requestTracker.solvableStatuses`, "Resolved" and "Closed" by default), compared without case or accents, and
  that has no workflow state yet: none of its labels is a workflow state of the profile, its blocked label or the
  solvable state. The sync never removes the state (LNK-07, LNK-18). A profile that names no workflow state cannot say
  that a work item has none: the sync then gives no solvable state (`dependencies.md` R47).
- **R12.** When the profile gives a prefix for the version labels (`requestTracker.versionLabelPrefix`), the sync
  makes the version labels of each work item whose links were all read at least once follow its requests: it adds
  the label "<prefix><version>" of each target version of its links that the item lacks, and removes the item's
  labels that start with the prefix and name none of these versions (LNK-08, LNK-19). When a work item has several
  versions and the prefix ends with "::", the standard error says "sync: work item #<n>: <m> versions under the
  scoped prefix <prefix>: the tracker keeps one label per scope; use a prefix that ends with one separator.".
- **R13.** When the profile does not switch them off (`requestTracker.relatedLinks`, true by default) and the tracker
  has "related links" (`providers.md` R9), the sync marks the work items of each link that has several as related to
  each other, pair by pair: a pair that the tracker already links, whatever the type, is left, and a mark that the
  tracker refuses with HTTP 422 counts as there (LNK-06). Any other failure is written on the standard error as "sync:
  related #<a> and #<b>: <message>" and does not stop the others.
- **R14.** When the sync writes labels (R11, R12), it reads each work item live, plans its additions and removals
  in one change, only when there is one, sends the changes once they are all planned (`dry-run.md` R6), and keeps in
  the cache what the tracker answers. A work item that cannot
  be read or written keeps "work item #<n>: <message>" as the error of the links that target it, written on the
  standard error after "sync: ", and does not stop the others (LNK-21). The time of the last sync of a link also
  moves when one of its work items was written. The notice of R8 goes on with "Work items: <w> changed, <e> failed;
  related marks added: <p>.". A link without work item writes nothing.

- **R15.** When the application plans the dependency run (`dependencies.md` R30, R31), it gives it the requests of
  the links of each work item, so that a linked request that is not resolved is registered as a blocker of its work
  items, is marked lifted once it is resolved, is not added when it is already resolved when first seen, and is
  never removed by HERMES (`dependencies.md` R26, R28, R29) (LNK-11).

#### The dashboard

- **R16.** When HERMES compares a link with its work items, the link is *resolved* when its request has a closing
  date, its work is *closed* when it has work items and the cache holds every one of them as closed, it is
  *remaining* when its work is not closed, and *to close* when it is resolved and remaining. A link with work
  items drifts in two ways: "to close", and "reopened" when its work is closed while its request is not resolved;
  a link without work item never drifts (LNK-23). The row of a link that drifts says it after its status, in an
  amber chip, "to close" or "reopened", with the sentence on a line under it: "The request is resolved, the work
  is open." or "The work is closed, the request is not resolved.".
- **R17.** When the page lists links, it counts them all, whatever the filters, in a card of figures above the list
  (`application-theme.md` R11): "links", "to synchronise", the links that were never read, "resolved", with the
  percentage beside it, rounded to the nearest whole number, a half to the even one, "remaining", "to close",
  "drifts" and "without work item", "link" and "drift" in the singular for one; then, on a line under the card, one
  count per target version, sorted by name, as "<version>: <m> of <t> remaining", and "No version: <m> of <t>
  remaining" last when a link has none (LNK-10). The name of each figure but the first two, and each count of a
  version but that of the links without version, links to the list filtered to it (R18), in the current view (R19),
  "to close" being resolved and remaining.
- **R18.** When `GET /links` is requested with filters, HERMES lists the links that pass them all: `batch`, `status`
  and `version`, each given once or several times, a link passing one of them when its value is one of those given;
  and the flags `remaining`, `resolved`, `drift` and `unlinked`, set by any non-empty value, which keep the links
  that are remaining, resolved, drifting and without work item (R16) (LNK-25). The filters are one form on one line
  above the list (`application-theme.md` R12): a menu (`application-theme.md` R13) per filter of several values,
  "Batches", "Statuses" and "Versions", each with one box per value that the links hold and, beside its name, the
  values chosen, a filter with no value to offer having no menu; the four flags; the views (R19) as a segmented row
  named "Group by", the current one pressed, each segment asking the page in its view with the filters of the form;
  then "Filter", which keeps the view. With a filter the page says "<n> of <t> links shown.", offers "Show all
  links", and says "No link matches the filters." when none passes. The forms of the page, R5, R6 and R20, come back
  to the same filtered view (the return of LNK-16). `mine`, given once or several times, keeps the links by the
  owner's own rating (`collaborative-priorities.md` R4), a number, or "none" for a link the owner did not rate; its
  menu, "My priority", offers the ratings that the links hold and "not rated by me".
- **R19.** When the page lists links, it orders them by batch, a link without batch first, then by final priority,
  the lowest number first and a link without priority last, then by request number; a sub-request directly follows
  its parent, in the same order between sisters, and a sub-request whose parent is not listed goes last. It shows
  one table per batch, in that order, captioned "<batch>: <n> links" or "No batch: <n> links", "link" in the
  singular for one; with `view=version`
  one table per target version, sorted by name, "No version" last, each keeping the order of the list (LNK-24).
  The final priority is the one of `collaborative-priorities.md` R4.
- **R25.** When HERMES lists the work items that some links target, it gives each one every recorded link that
  targets it, the requests without parent first and the sub-requests after them, each by request number, and says
  whether it is *shared*, targeted by several links, and whether its requests are *all resolved*: every link that
  targets it was read at least once and has a status that starts with one of the profile's trigger statuses, as R11
  reads them. The work items come by number (the table of LNK-09).
- **R26.** When `GET /links` is requested with `view=work-items`, HERMES shows, in place of the tables of links, one
  table of the work items that the listed links target (R18), captioned "Work items of the links: <n> work items"
  ("1 work item"), each with every link that targets it, whatever the filters (R25). A row gives the work item,
  "#<number>" linked to the cached item's address and followed by its title, and by the chip "closed" when it is
  closed, a number the cache does not hold shown alone; its requests, one per line: "#<number>", linked to its
  address when the profile gives one, then its status between brackets, "(not synchronised)" for a link never read,
  a sub-request having the mark "↳" before it and "sub-request of #<parent>" after, then the button of R3 when it has one, and no chance; and, under "To check", an
  amber chip "shared by <n> requests" and a green chip "all resolved". Above the table, a sentence says what the
  two marks ask: to check that a shared work item answers each of its requests, and, when all the requests of a work
  item are resolved, that no other request is still to link to it (the notices and the reminder of LNK-09). The rows
  have no form: a link is changed in the two other views. The row of the views offers the three, and the counts, the
  filters and their sentences stay those of the links (R17, R18). When no listed link has a work item, the page says
  "No work item is linked.".
- **R20.** When `POST /links/<request>/sync` is requested for a recorded link and the key is known, HERMES
  synchronises that link alone: the discovery of its sub-requests (R9), the read of its request and of the
  sub-requests just discovered (R8), then the labels and the related marks of its work items only (R11 to R14),
  planned with every link that targets them. It says the sentence of R8, with that of R14 when the delivery tracker
  is there, and comes back to the list (LNK-17), or goes to `/sync/held` when its writes are held back (`dry-run.md`
  R7, R9). Each row has the button "Synchronise" for it, a text button under the time of its last sync, named
  "Synchronise request #<number>" for who does not see the row, when the key is known. An unknown request, or no
  key, gets 404; a form sent from another origin 403.

#### The steering block and the "to arbitrate" label

- **R21.** The steering block of a work item says, for each request that targets it, in the order of their
  numbers, what the people who do the work need of it. Between the steering markers of the profile
  (`dependencies.steeringMarkers`), it holds "### <title>"; for several requests, the quoted sentence of
  `severalRequests`, where `{count}` is their number and `{ids}` their numbers as "#<n>" separated by commas, and
  before each request "#### " and `requestHeading`, where `{id}` is its number; then, for each request, a table of
  two columns, `field` and `value`: the request, "#<n>", linked to its address when the profile gives one
  (`dependencies.requestAddress`), its subject, its status, its target version, its batch, its final priority in
  bold (`collaborative-priorities.md` R4), and when the request was modified in its tracker; and a table of three
  columns, `stakeholder`, `priority` and `comment`, with a row per stakeholder of the profile. The block ends
  with the line "_<syncLine> <time>_", the local time of the sync. A value that is missing is "-"; a priority is a whole
  number, or has one decimal; a time is its sixteen first characters, the "T" as a space; in a cell, a line break
  is a space, the blanks at both ends are dropped and "|" is written "\|". Every text
  between quotes above is a key of `priorities.steeringBlock`, so that a profile writes the block in the words its
  tracker already holds (LNK-05).
- **R22.** When the profile has `priorities.steeringBlock` and the sync writes the work items (R14), it writes the
  block of each work item whose links were all read: in place of the block the description holds, else after the
  description, a blank line between them (`guards.md` R7). It writes nothing when the block of the description
  says the same thing, the line of the sync and the row of the modification aside (`guards.md` R6): a sync that
  changes no priority and no request data notifies nobody. The description goes with the labels in the one change
  of R14, through the description guard, which keeps a copy of the description before (`providers.md` R12, R13)
  (LNK-05). When the change is sent, the block goes into the description that the work item has at that moment, not into
  the one that the plan read: what somebody typed or removed in between stays.
- **R23.** When the profile names a label to arbitrate (`priorities.arbitrateLabel`), the sync adds it to a work
  item while the opinions on one of its requests diverge, and removes it as soon as none does. The opinions on a
  request diverge when it has no arbitration, at least two stakeholders of the profile rated it, and the highest
  rating minus the lowest reaches `priorities.divergenceThreshold`, 2 when the profile does not say (LNK-08,
  LNK-20).
- **R24.** When `GET /sync/preview` is requested and the profile has a request tracker, HERMES reads the requests
  as a sync of every link does (R8, R9) and plans its writes on the work items (R11 to R14, R22, R23) without
  sending one and without saving the links: the card of figures of the preview counts them as "writes of the
  links", with the sentence of the sync (R8) under the figures; then come each failure and, under "Requests and
  their work items", one row per planned write, or "Nothing to write.", in order: the work item, as in the preview
  of the run, and what would change, in the words of the history
  (`history.md` R2) for its labels and its description, whose lines that would change are folded in the row
  (`dry-run.md` R10), or "marked as related to #<m>" (R13). The dependency run
  that follows on the page is planned on what these writes would leave: the descriptions, the labels and the related
  marks as planned, and the links as just read (`dependencies.md` R31). A description write that the description
  guard would refuse (`providers.md` R12) is listed as planned. The sections of R28 come after the writes on the work
  items, under "Steering sections of the requests", one row for each: the request, "steering section written" and the
  lines of its description that would change. The card counts them as "sections of the requests". Without a section to
  write, neither shows.

#### The steering section of a request

- **R27.** The steering section of a request says to the people who follow it how it is ranked. It is in Textile, the
  markup of the request tracker, between the markers of the profile (`requestTracker.steeringSection.markers`): the
  title, "h3. <title>"; a table of two columns, `field` and `value`, with the final priority in bold
  (`collaborative-priorities.md` R4) and when the request was modified in its tracker; a table of three columns,
  `stakeholder`, `priority` and `comment`, with a row per stakeholder of the profile; and the line
  "_<syncLine> <time>_", the local time of the sync. Values, priorities and times are written as in R21, and the texts
  of people as `guards.md` R9 and R12 say. It names no work item: they say nothing to those people. Every text between
  quotes or in code above is a key of `requestTracker.steeringSection`, so that a profile writes the section in the
  words its tracker already holds (GRD-10).
- **R28.** When the profile has `requestTracker.steeringSection`, each sync writes the section of each request that it
  read, with a work item or not, unless the status of the request is one of `finishedStatuses` (`guards.md` R10):
  HERMES never writes to a finished request (GRD-11). The sync of one link (R20) writes the section of its request, and
  of the sub-requests just discovered. The section goes to the end of the description, wherever it was
  (`guards.md` R8). Nothing is written when the section of the description says the same thing, the line of the sync and
  the row of the modification aside (`guards.md` R6): the tracker notifies the people who watch a request at each
  change, and each write moves the time of the request. Without the key, no request is ever written.
- **R29.** When the sync sends the sections, after the writes on the work items, each one goes into the description that
  the request has at that moment, not into the one that the plan read, through the description guard, which keeps a copy
  of the description before (`providers.md` R40). A section that is refused or fails is written on the standard error as
  "sync: section of request #<n>: <message>" and as a note of the history (`history.md` R2); it does not stop the
  others, its link is not in error and the sync has not failed (GRD-22). The notice of R8 goes on with "Steering
  sections of the requests: <w> written, <e> failed.", and the time of the last sync of a link moves when its section
  was written. When HERMES only reads the delivery tracker (`product.md` R7), the sections are written all the same. The dry run
  of the requests, which is not that of the work items (`dry-run.md` R2, R4), holds them back; the page "Synchronise" has its card, and says, under the
  reading of the requests, "Then writes, at the end of the description of each linked request that is not finished, its final priority and the
  opinions of the stakeholders."

### Business rules and data

- **Link.** A request number and an ordered list of work item numbers without duplicates. One link per request and
  per project. After a sync it also holds the request's data (R8), the request it is a sub-request of (R9), the
  time of its last sync and the error of its last read.
- **Followed fields.** Names given by the profile, in its order; none by default.
- **Parity.** The fixture `workItemIds` is replayed on `workItemIds`, `solvableStatus` on `statusIsSolvable`,
  `linkDrift` on `LinkRow`, `linkStats` on `linkStats`, `linkFilters` on `dashboardRows` and `linkGroups` on
  `groupRows` (`conformance.md`). In the replay a link's final priority is the mean of its ratings, and the owner
  is the stakeholder "amy".

### Errors and edge cases

- A work item number that the project does not have, or does not have yet in the cache: recorded as given and shown
  alone; the sync will say what the tracker answers.
- A profile whose request tracker changes: the links recorded for the project stay, with the numbers of the former
  tracker. The owner deletes them; nothing tells one tracker's numbers from another's.
- Two forms sent at once: the changes are applied one after the other, each on the list the other left.
- A request deleted from the request tracker: its read fails at each sync, and its link keeps the last data read
  with the error, until the owner deletes the link.
- A leaf that is already linked, as a root or under another request: left as it is (R9).
- A profile without request tracker, or a tracker without sub-requests: no discovery.
- A work item targeted by a link that was never read (its first read failed): no label is written on it, as its
  requests are not all known (R11, R12).
- A work item of several requests without any target version: its labels under the prefix are removed (R12).
- A profile without solvable state, without prefix and with the related marks off: the sync writes nothing and
  reads no work item.
- A work item targeted by a link that a filter leaves out and by one that it keeps: its row lists both requests,
  so that "shared" and "all resolved" never depend on the filters (R25, R26).
- A link without work item: not in the view by work item; its count and its filter are those of R17 and R18.
- A section that a person edited: it no longer says what HERMES would, so the next sync writes it again. A section
  copied twice: the first copy is the one compared, and the next section written replaces them all (`guards.md` R8).
- A text typed in the description between the plan and the write, or a line removed from it: kept as it is now (R22, R29).
- Another request tracker than Redmine: the section is Textile, and the connector of a tracker that writes another
  markup will say so with its own capability (`providers.md` R21).
- A stored list that cannot be read (a file edited by hand): the page fails with the error instead of showing an
  empty list, so that a later change cannot replace the links with nothing.

### Non-functional requirements

- **Security.** The page reads and writes the local store only. The requests are subject to `skeleton.md` R21 and
  the forms to `work-queues.md` R34. Every text is escaped by the page; the address of a request comes from the
  profile, with the number as its only variable part.
- **Performance.** The links of a project are read and written as one list: a few thousand links at most.
- **Accessibility.** Plain HTML with `lang`, a caption on the table, header cells with `scope="col"`, a label on
  each field; the confirmation of a deletion is a labelled box, not a script.

### Success criteria

- R1: a request without work item, a work item in two links, and the links of two projects kept apart
  (`LinksPageTest.kt::recordsALink`).
- R2: the separators, the values dropped and the duplicates (`LinksTest.kt::readsWorkItemNumbers`).
- R3: the navigation, the order, the cells for a cached open item, a closed one and an unknown one, a link without
  work item, the menu of the forms and its label, the panel of the new link above the tables, the empty list with
  its form open, a profile without request tracker (`LinksPageTest.kt::listsTheLinks`); the column that a table leaves
  out, by batch and by version (`LinksPageTest.kt::showsTheDashboard`); the stakeholders of the example, several and
  one, for who may change them, for who may not and on a shared view, and the page without any
  (`LinksPageTest.kt::saysThatTheStakeholdersComeFromTheExample`).
  What a request read whole has beside it, and the link to the list of all of them, are proved with `work-queues.md` R43 (the button) and `machine-learning.md` R71 (the chance).
- R4: a link recorded, a bad number, a request that has a link, 403, 404 without request tracker
  (`LinksPageTest.kt::recordsALink`).
- R5: work items replaced and emptied, an unknown request (`LinksPageTest.kt::changesALink`).
- R6: a deletion with the box, without it, an unknown request, and no request to either tracker
  (`LinksPageTest.kt::deletesALink`).

- R7: the environment, the keyring, neither, the white space around the key, the command and its sentence
  (`TokenTest.kt::keepsTheRequestTrackerKey`);
  the page without the key, with its link and without it for who may not open "Settings"
  (`LinksPageTest.kt::synchronisesTheRequests`); a key stored while HERMES runs is `settings.md` R9.
- R8: the data kept, the followed fields and their previous values, an error and its clearing, the date of the
  last sync (`LinksTest.kt::keepsWhatARequestSays`, `LinkSyncTest.kt::synchronisesTheLinks`); the route, its notice, a
  link changed during the sync, 404 and 403 (`LinksPageTest.kt::synchronisesTheRequests`).
- R9: the leaves linked once, a link without work item, a discovered link, a failure, a tracker without
  sub-requests (`LinkSyncTest.kt::discoversSubRequests`); the discovery at a sync
  (`LinkSyncTest.kt::synchronisesTheLinks`); the discovery after the two forms
  (`LinksPageTest.kt::discoversAfterAForm`).
- R10: the cells of a synchronised link, of a sub-request with its mark and of a failed one with its chip
  (`LinksPageTest.kt::synchronisesTheRequests`); the error of a write, said with the status
  (`LinksPageTest.kt::writesAtSync`); a link never read (`LinksPageTest.kt::showsTheDashboard`); a cause that is not
  plain text, left out of the page (`LinksPageTest.kt::leavesOutACauseThatIsNotPlainText`) and of a shared view
  (`SharePagesTest.kt::leavesOutACauseThatIsNotPlainText`).

- R11: a status that triggers, by prefix, without case or accents (`LinksTest.kt::tellsASolvableStatus`, and the
  replay of `conformance.md`); the state given, an item with a workflow state,
  a request not resolved, a link never read, no solvable state (`LinksTest.kt::plansTheLabels`); a profile without
  workflow states (`LinksPageTest.kt::givesNoSolvableStateWithoutWorkflowStates`).
- R12: the labels added and removed, no version, no prefix (`LinksTest.kt::plansTheLabels`); the warning of a
  scoped prefix (`LinkSyncTest.kt::writesTheWorkItems`).
- R13: the pairs marked once, a pair already linked, a refusal with 422, another failure, the marks switched off
  (`LinkSyncTest.kt::writesTheWorkItems`).
- R14: one change per work item, none when nothing changes, a work item that fails
  (`LinkSyncTest.kt::writesTheWorkItems`); the cache, the error on the links, the time of the last sync and the
  notice (`LinksPageTest.kt::writesAtSync`).

- R16: to close, reopened, both open, both finished, no work item, a work item the cache does not know
  (`LinksTest.kt::tellsTheDrift`, and the replay of `conformance.md`); the chips and the sentences of a row
  (`LinksPageTest.kt::showsTheDashboard`).
- R17: the counts, the percentage, the versions, no link (`LinksTest.kt::countsTheLinks`, and the replay); the
  figures of the page, their links, the links to synchronise, the singular (`LinksPageTest.kt::showsTheDashboard`).
- R18: several values of one field, two fields together, each flag, the owner's rating
  (`LinksTest.kt::filtersAndOrdersTheLinks`, and the replay); the form, its menus with the choice ticked and
  named, a filter without a value to offer, the row of the views, the sentence of a filtered list, no link matched,
  the return of a form to the filtered view (`LinksPageTest.kt::filtersTheLinks`).
- R19: the order, the sub-requests, the groups by batch and by version (`LinksTest.kt::filtersAndOrdersTheLinks`,
  and the replay); the tables of the page in both views (`LinksPageTest.kt::showsTheDashboard`).
- R20: one request read and the others left, its work items written with every link that targets them, an unknown
  request, no key, 403 (`LinksPageTest.kt::synchronisesOneRow`).
- R25: a work item of one request and of several, the parents before the sub-requests, a link never read, a status
  that is not a trigger, the links left out by a filter still counted (`LinksTest.kt::listsTheLinkedWorkItems`).
- R26: the table, its caption, a closed work item and one the cache lacks, the lines of the requests, the two
  chips, the sentence, a filter, no linked work item, the choice of the form
  (`LinksPageTest.kt::showsTheWorkItemsOfTheLinks`).
- R21: the block of one request and of two, with its texts from the profile, a missing value, the two shapes of a
  priority, a cell with a line break and a "|" (`LinksTest.kt::buildsTheSteeringBlock`); the keys of the profile
  (`ProfileTest.kt::readsTheSteeringSettings`).
- R22: a block appended, replaced in place, left when only its times differ, with the labels in one change, and not
  written while a link was never read (`LinkSyncTest.kt::writesTheSteeringBlock`); through the page and the
  connector's guard, the blocks of two work items, one with two requests, and a second sync that writes nothing
  (`LinksPageTest.kt::writesAtSync`); a description changed since the plan
  (`LinkSyncTest.kt::putsTheBlockInTheLiveDescription`).
- R23: the fixture `links/opinionsDiverge.json`, replayed; the label added, left and removed
  (`LinkSyncTest.kt::writesTheSteeringBlock`); its keys (`ProfileTest.kt::readsTheSteeringSettings`).
- R27: the section, line by line, a missing value, a comment with line breaks, "|" and "=", the words of the profile
  (`SteeringSectionTest.kt::writesTheSectionInTextile`); its keys are those of `providers.md` R24.
- R28: a section appended, moved to the end, left when only its times or the line endings differ, a finished request, a
  request that was not read, a request without work item (`SteeringSectionTest.kt::plansOnlyWhatSaysSomethingNew`); a
  second sync that writes nothing though each write moved the time of its request
  (`LinkSyncTest.kt::writesTheSectionsOnce`); the sync of one link, of every link and of everything
  (`DryRunTest.kt::writesTheSectionsOfTheRequests`); held back while the work items are written, and written while these are held back, by the test of
  `dry-run.md` R7.
- R29: a text typed since the plan kept, a failure that stops no other (`LinkSyncTest.kt::writesTheSectionsOnce`); the
  notice, the history, the link without error (`DryRunTest.kt::writesTheSectionsOfTheRequests`); a delivery tracker that
  HERMES only reads (`DryRunTest.kt::holdsTheSectionsBack`).
- R15: a linked request registered, lifted once resolved, a resolved one not added
  (`SyncPageTest.kt::registersLinkedRequestsAsBlockers`).
- R24: the rows of the links, their count, nothing sent, nothing saved; the sync that follows writes as many work items,
  related marks and writes of the run as the preview listed, and the preview after it lists none; under a profile whose
  steering block has another title, one write per linked work item (`SyncPageTest.kt::previewsTheWritesOfTheLinks`); the
  sections of the requests counted and shown, in the preview and in what was held back
  (`DryRunTest.kt::holdsTheSectionsBack`). A change kept and read back, the links kept and read from both ends, a
  comment refused (`PlanningTrackerTest.kt::keepsAChangeAndReadsItsResult`,
  `PlanningTrackerTest.kt::keepsTheLinksAndReadsThem`, `PlanningTrackerTest.kt::refusesAComment`).

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part named here; each part has its issue
when it starts.

- **The sync report as a page shown once** (the rest of LNK-09): the notice says the counts and each failure stays
  on its row (R10, R14); the table by work item, the notices and the reminder are the view of R26, which stays
  after the sync (§ Decisions). The mark "solvable state added" is the fact of one sync: the history of the sync
  lists the label it added to each work item (`history.md` R2).
- **Deleting or synchronising a row in place, without reloading the page** (the scripts of LNK-16 and LNK-17): the
  forms reload the page, at the same filtered view. The chips that remove one active filter (LNK-25) are not kept:
  the form shows what is selected and "Show all links" clears it.

## 2. Technical solution

### Design

- **`core`** (commonMain, `links/Links.kt`): `RequestLink`, serialisable, and `workItemIds` (R2). `links/Sync.kt`:
  `withRequest`, what a link keeps of a request read (R8); `discoverSubRequests`, the links to add for the leaves
  of some links (R9); `syncLinks`, the discovery then the reads, each failure kept on its link (R8, R9).
  `links/Dashboard.kt`: `LinkRow` and its drift, `dashboardRows`, `groupRows` and `linkStats`, pure (R16 to R19);
  `LinkedWorkItem` and `linkedWorkItems`, pure (R25).
  `links/Writes.kt`: `statusIsSolvable` and `plannedLabels`, pure (R11, R12); `writeWorkItems`, the live reads,
  the label changes and the related marks through the delivery tracker, which is a `PlanningTracker` in the application
  (R13, R14); `sendWorkItems`, which sends what it left there (`dry-run.md` R6). `links/SteeringSection.kt`:
  `steeringSection` and `plannedSections`, pure (R27, R28), from the descriptions that `SyncResult` holds and no link
  keeps; `sendSections`, which gives the connector the section and lets it read the description again (R29).
- **`app`** (jvmMain, `LinksPage.kt`): `linksPage` adds `GET /links` and the three `POST` routes (R3 to R6), each
  `POST` after the check of `work-queues.md` R34. `LinkStore` reads and keeps the links of the project as one JSON
  text of the project's settings (`storage.md` R17), under the key `links`; a change reads the list, changes it and
  writes it back under a mutex. The cached work items give the titles and the states. `LinkQuery` reads the
  filters and the view from the address and writes them back as a query string, for the links of the counts and
  the field `back` of the forms (R17 to R19); its view is one of `LinkView`, and `workItemTable` is the table of
  R26. `LinkSync` holds the sync shared with `SyncPage.kt`: `POST /links/sync`
  and `POST /links/<request>/sync` run `syncLinks` then `writeWorkItems` outside that mutex, under their own
  (`plan`), then merge the result into the list as it stands (`keep`), then send the writes (`send`) unless they are
  held back (R8, R14, `dry-run.md` R6 to R9).
  `Token.kt` resolves and stores the key (R7); `Main.kt` builds the Redmine connector when the profile and the key
  allow it, and the demo serves a synthetic request tracker (`skeleton.md` R22).
- `ToDoView.kt`: `pagesNav` gains "Links".

### Data model and migrations

No table and no migration: the links are one setting of the project (`storage.md` R17), a JSON list of
`{"request": <number>, "workItems": [<number>, …]}`, each with the fields of the sync once it ran: `parent`,
`subject`, `status`, `batch`, `version`, `closedAt`, `updatedAt`, `followed`, `followedBefore`, `error`,
`syncedAt`. The profile gains `requestTracker.followedFields`, a list of names, optional, then
`requestTracker.solvableStatuses`, `requestTracker.versionLabelPrefix` and `requestTracker.relatedLinks`, then the
object `requestTracker.steeringSection` (`providers.md` R24).

### Interfaces

| Request | Answer |
|---|---|
| `GET /links` | 200, the page (R3). |
| `POST /links` | 303 to the page; 403; 404 without request tracker (R4). Fields: `request`, `workItems`. |
| `POST /links/<request>` | 303 to the page; 404; 403 (R5). Field: `workItems`. |
| `POST /links/<request>/delete` | 303 to the page; 404; 403 (R6). Field: `confirm`. |
| `POST /links/sync` | 303 to the page; 404 without the key; 403 (R8). |
| `POST /links/<request>/sync` | 303 to the page; 404 for an unknown request or without the key; 403 (R20). |

`GET /links` reads `batch`, `status`, `version` (each repeatable), `remaining`, `resolved`, `drift`, `unlinked` and
`view` (R18, R19); the three forms of a row send the same as the hidden field `back`, a query string that HERMES
reads as filters and writes again before redirecting, so that it never redirects elsewhere.

```kotlin
@Serializable
data class RequestLink(val request: Long, val workItems: List<Long> = emptyList(), /* then the fields of the sync */)

fun workItemIds(text: String): List<Long>
fun linkRow(link: RequestLink, closed: Set<Long>): LinkRow
fun dashboardRows(rows: List<LinkRow>, filters: LinkFilters = LinkFilters()): List<LinkRow>
fun groupRows(rows: List<LinkRow>, byVersion: Boolean): List<Pair<String?, List<LinkRow>>>
fun linkStats(rows: List<LinkRow>): LinkStats
fun linkedWorkItems(links: List<RequestLink>, listed: List<RequestLink>, triggerStatuses: List<String>): List<LinkedWorkItem>
fun RequestLink.withRequest(request: Request, followedFields: List<String>, now: String): RequestLink
suspend fun discoverSubRequests(links: List<RequestLink>, roots: List<RequestLink>, tracker: RequestTracker, failed: (String) -> Unit): List<RequestLink>
suspend fun syncLinks(links: List<RequestLink>, tracker: RequestTracker, followedFields: List<String>, now: String, failed: (String) -> Unit): SyncResult
fun statusIsSolvable(status: String, triggerStatuses: List<String>): Boolean
fun plannedLabels(item: WorkItem, links: List<RequestLink>, rules: LinkWrites): WorkItemChange
suspend fun writeWorkItems(links: List<RequestLink>, tracker: DeliveryTracker, rules: LinkWrites, failed: (String) -> Unit): WriteResult
fun steeringSection(link: RequestLink, stakeholders: List<Stakeholder>, settings: SteeringSectionSettings, syncedAt: String): String
fun plannedSections(read: SyncResult, stakeholders: List<Stakeholder>, settings: SteeringSectionSettings, now: String): List<PlannedSection>
suspend fun sendSections(planned: List<PlannedSection>, tracker: RequestTracker, settings: SteeringSectionSettings, failed: (request: Long, why: String) -> Unit): List<Long>
```

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `Links.kt`, `LinksPage.kt` | `LinksPageTest.kt` |
| R2 | `Links.kt` | `LinksTest.kt`, `ConformanceReplayTest.kt` |
| R3 to R6 | `LinksPage.kt`, `UnknownWords.kt`, `ToDoView.kt` | `LinksPageTest.kt`, `SimilarWorkPageTest.kt` |
| R7 | `Token.kt`, `Main.kt`, `LinksPage.kt` | `TokenTest.kt`, `LinksPageTest.kt` |
| R8, R9 | `Sync.kt`, `LinksPage.kt` | `LinksTest.kt`, `LinkSyncTest.kt`, `LinksPageTest.kt` |
| R10 | `LinksPage.kt` | `LinksPageTest.kt` |
| R11, R12 | `Writes.kt` | `LinksTest.kt`, `LinkSyncTest.kt`, `ConformanceReplayTest.kt` |
| R13, R14 | `Writes.kt`, `LinksPage.kt` | `LinkSyncTest.kt`, `LinksPageTest.kt` |
| R15 | `SyncPage.kt` | `SyncPageTest.kt` |
| R16, R17 | `Dashboard.kt`, `LinksPage.kt` | `LinksTest.kt`, `LinksPageTest.kt`, `ConformanceReplayTest.kt` |
| R18, R19 | `Dashboard.kt`, `LinksPage.kt` | `LinksTest.kt`, `LinksPageTest.kt`, `ConformanceReplayTest.kt` |
| R20 | `Sync.kt`, `Writes.kt`, `LinksPage.kt` | `LinksPageTest.kt` |
| R25, R26 | `Dashboard.kt`, `LinksPage.kt`, `messages.properties`, `messages_fr.properties` | `LinksTest.kt`, `LinksPageTest.kt` |
| R21 | `SteeringBlock.kt` | `LinksTest.kt` |
| R22, R23 | `Writes.kt`, `SteeringBlock.kt`, `LinksPage.kt` | `LinkSyncTest.kt`, `LinksPageTest.kt`, `ProfileTest.kt`, `ConformanceReplayTest.kt` |
| R27, R28 | `SteeringSection.kt`, `Sync.kt`, `LinksPage.kt` (`LinkSync.plan`), `Profile.kt` | `SteeringSectionTest.kt`, `LinkSyncTest.kt`, `DryRunTest.kt` |
| R29 | `SteeringSection.kt`, `RedmineTracker.kt`, `LinksPage.kt` (`LinkSync.send`), `SyncPage.kt` | `LinkSyncTest.kt`, `DryRunTest.kt` |
| R24 | `PlanningTracker.kt`, `LinksPage.kt` (`LinkSync.plan`), `SyncPage.kt` | `SyncPageTest.kt::previewsTheWritesOfTheLinks`, `PlanningTrackerTest.kt` |

### Decisions and pitfalls

- **The time of a block or a section is local** (accepted by the owner, 2026-12-26, #28): the reference writes it in UTC,
  which its readers take for their own time. Nothing is rewritten for it: a block whose times alone differ is left (R22).
- **The section of a request is the profile's choice, off by default** (2026-12-26, #280, the owner uses it): a write in
  the tracker of another team notifies people who did not ask. The demo turns it on, on its synthetic tracker;
  `profiles/example.json`, which people copy, does not.
- **The steering block goes into the live description too** (2026-12-26, #310): the guard refuses a write that loses a line
  of the team, but does not see a line that the write brings back, nor an edit inside the "blocked by" section. Rejected:
  leaving the item for the next sync, as the dependency run does (`dependencies.md` R22), since the block alone is
  HERMES's and can always be placed.
- **The section goes into the live description** (2026-12-26, #280): the reference puts it into the one that the sync
  read at its start. A synchronisation waits for a whole plan before it writes (`dry-run.md` R6), and for a person above
  50 writes: a line typed meanwhile would be refused by the guard, or lost inside the section.
- **The first sync after the cutover rewrites the sections whose comments hold an "="** (2026-12-26, #280): HERMES
  escapes it (`guards.md` R12) and the reference does not. The other sections, written with the same words, are left.
- **A section written makes one entry "The data of the request changed." at the next sync** (2026-12-26, #280): the
  write moved the time of the request. True, and once for each write.
- **Resolved, for the dashboard, is the closing date** (2026-12-19, #116), as in the reference and its fixtures; the
  solvable state (R11) looks at the status instead. A request in a resolved status without closing date counts as
  not resolved here.
- **A work item the cache does not know is not closed** (2026-12-19, #116): the reference keeps the state on the
  link at each sync; here the state is the cache's, and what is unknown stays to do.
- **The counts are those of every link** (2026-12-19, #116): they are the way into the filters, and would all read
  the same once one is applied.

- **The application starts without the key of the request tracker** (2026-12-19, #105): a profile may name a
  request tracker that its user does not reach; only the sync needs the key, and the page says how to give it.
- **The followed fields do not move the date of the last sync** (2026-12-19, #105), as in the reference: they are
  not part of the steering block that the next part writes, so they must not make it change.
- **A sync merges, it does not replace** (2026-12-19, #105): it runs outside the mutex of the list, as it waits for
  the tracker; what a form changed meanwhile wins for the work items, the ratings, the arbitration and the deletions.
- **The solvable state is the one of the work queues** (2026-12-19, #108): the profile names it once,
  `workQueues.solvableState`; the reference also had one setting for the queue and for the sync.
- **No label without every request known** (2026-12-19, #108): the reference removes the version labels of a work
  item whose request was never read, as that request has no version yet; here such an item waits for the read.
- **A refusal with 422 is silent** (2026-12-19, #108), as in the reference: GitLab refuses to relate a parent and
  its child, and saying so at each sync would hide the real failures.
- **The links are one setting, not a table** (2026-12-19, #102): the page lists them all and no query filters them
  in SQL, so the store needs no migration. The sync adds its fields to `RequestLink`; a table comes when a query
  needs one or when the list passes a few thousand links.
- **A second link for a request is refused with a sentence** (2026-12-19, #102): the reference lets the store's
  unique constraint fail with an unhandled error (LNK-13).
- **The confirmation of a deletion is a required box** (2026-12-19, #102), where the reference asks in a script
  dialog: the form works without a script, and the server checks the box.
- **The delivery project is not a field of the link** (2026-12-19, #102): the reference copies it from the settings
  into each link (LNK-15); the rewrite keeps the links under the project of the profile, so there is nothing to
  fill.
- **A stored list that cannot be read is an error** (2026-12-19, #102), unlike the settings of the "To do" page,
  which fall back to their defaults: links are the owner's data.
- **The preview keeps the writes in a planning tracker, not in the connector's plan** (2026-12-22, #189):
  `PlanningTracker` wraps the tracker, keeps every change of a work item and every link instead of sending it, and
  answers the reads that follow as these writes would leave the tracker, so the dependency run can be planned on the
  result, as the real operation runs it after the writes. The connector's plan (`providers.md` R15) keeps HTTP
  requests and answers a change with the work item as read: unreadable on a page, and the run would be planned on
  the state before. The price: the guards of a description write do not run in a preview. The class delegates
  nothing with `by`, so a write added to the tracker interface cannot reach the tracker through it unnoticed; a
  comment, the one write nothing plans, is refused. Since #201 every synchronisation goes through it, and the
  milestones and the labels are planned too (`dry-run.md`).
- **The preview reads the request tracker each time** (2026-12-22, #189): as slow as a sync of every link, and
  nothing of it is kept, the time of the last sync included.
- **The sync report is a view of the dashboard, not a page shown once** (owner, 2026-12-22, #117): the reference
  shows its report after a sync and never again. The view by work item is computed from the links and the cache
  each time it is asked, so it says the same after a sync, the next day and on the shared page.
- **"Shared" and "all resolved" count every link of the work item** (2026-12-23, #117): the filters choose the
  work items listed, not the requests of a row. A row that listed only the filtered requests would call a shared
  work item not shared.
- **"All resolved" is the condition of the solvable state** (2026-12-23, #117), R11's: the statuses of the profile,
  and every link read at least once. The reference's report uses the same statuses. It is not the "resolved" of the
  dashboard (R16), which is the closing date of one request.
- **No "solvable state added" mark** (2026-12-23, #117): the reference shows it in the report of the sync that
  added the label; a view that stays cannot tell which sync added a label. The history of the sync lists it.
- **The view by work item has no form** (2026-12-23, #117): a row is a work item and its forms are those of a link,
  which the two other views give.
- **The exports keep their two groupings** (2026-12-23, #117): asked from the view by work item, a file or the
  table to copy groups the links by batch, as from the view by batch (`exports-and-sharing.md`).
- **The page opens on the links** (2026-12-24, #204): the figures, the filters and the tables come first, and what
  changes the links, the new link, the workbook and the exports, follows in folded panels, as "Releases" does with
  its new milestone. Rejected: the three forms above the tables, as before, which pushed the first link under a
  screen of fields.
- **"To synchronise" counts the links never read** (2026-12-24, #204): a link just recorded, or imported from a
  workbook, has no status until a sync reads its request, and the figure says how many wait. It has no filter of its
  own: the rows say "not synchronised". Rejected: counting what a sync would write, which asks the trackers at each
  display of a page that reads the local store only.
- **A table leaves out the column of its caption** (2026-12-24, #204): by batch every row of a table has the same
  batch, by version the same version. The table had ten columns before the stakeholders; the final priority in one
  column (`collaborative-priorities.md` R6) and this one bring it to eight.
- **The sentence without a key names no command** (2026-12-27, #353): whoever reads it has a page under their eyes,
  which gives the key, and often no terminal. It named `hermes token set --request-tracker` and the environment
  variable, which serve as before.
- **Pitfall**: the mark of a sub-request is hidden from assistive technologies, as the line under the request says
  the same in words; it ends with a no-break space, so that the mark never stands alone at the end of a line.

### Open questions

None.

### Impacts on existing specs

- `backlog.md`: since 2026-12-23 its R18 reads the links, through `LinkStore`, to tell the type of a work item
  (#175).
- `storage.md`: R17 has a second user, the links of a project.
- `skeleton.md`: the command line gains `hermes token set --request-tracker` (R9, usage), and R22: the demo serves
  a synthetic request tracker.
- `providers.md`: R24, the profile's `requestTracker` gains `followedFields`, `solvableStatuses`,
  `versionLabelPrefix` and `relatedLinks`; the error of an unexpected HTTP status carries its status.
- `storage.md`: R18 has a second user, the work items written by the sync.
- `application-theme.md`: R8 names the two chips of the view by work item (R26).
