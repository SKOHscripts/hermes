# Request links

_Role: the links between a request of a stakeholder and the work items that answer it: the link itself, kept in the
local store, the page that records, changes and deletes links, and the sync that reads the linked requests from the
request tracker and writes the solvable state, the version labels and the related marks on the work items. The
steering block and the dashboard are later parts. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Links.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Sync.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Writes.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LinksPage.kt`. Tests: `LinksTest.kt`, `LinkSyncTest.kt`, `LinksPageTest.kt`._

Status: the link and its page implemented on 2026-12-19 (#102), the sync of the requests on 2026-12-19 (#105), its
labels and related marks on 2026-12-19 (#108), the request blockers through the dependency run on 2026-12-19 (#112);
the steering block and the dashboard are not specified yet. Tickets: #11, #102, #105, #108, #112.

## 1. Business need

### Problem and goal

Stakeholders ask for changes in a request tracker; the team delivers them as work items in a delivery tracker. The
product owner needs to know, for each request, which work items answer it, and for each work item, who is waiting
for it. Neither tracker knows the other: the reference implementation keeps the pairs itself, and everything it does
between the two trackers (the sync of a request's data, the steering block of a work item, the dashboard of what is
resolved and what drifts) starts from these links.

The first part gives the rewrite the link and the page where the product owner records it; the second reads the
linked requests from the request tracker, so that the page says what each request is and where it stands. Nothing
is written to either tracker yet.

### Users and roles

- **Product owner**: records the link when a request is accepted, adds work items to it as the team splits the work,
  and deletes a link recorded by mistake.

Roles and capabilities come with the slice "Settings, secrets, roles, sharing, history": until then the one user of
the machine does everything.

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

- **R3.** When `GET /links` is requested, HERMES answers the page "Links · HERMES": the navigation, where "Links"
  follows "Milestones", the project line, the notice of the last change, shown once, and the links in a table, in
  the order of the request numbers: the request, "#<number>", linked to its address when the profile gives one
  (`dependencies.requestAddress`); its work items, each "#<number>" linked to the cached item's address and followed
  by its title, and by "(closed)" when it is closed, a number the cache does not hold shown alone, and "no work item"
  for none; and "Edit", which opens the two forms of that link (R5, R6). Above the table, "New link" is the form of
  R4, and a sentence names the project the work items belong to (LNK-01). Without a link, the page says "No link
  recorded.". When the profile names no request tracker, the page says "The profile names no request tracker: links
  need one." and shows no form (LNK-27, the part of the profile).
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
  keyring (service "HERMES", account "<profile name>/request-tracker"), and starts without one when neither holds
  it or the keyring cannot be read: the page of links then says "No key for the request tracker: run `hermes token
  set --request-tracker` or set HERMES_REQUEST_TRACKER_KEY." and offers no sync (LNK-27). When the owner runs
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
  and a link deleted during it stays deleted. Without the key the route gets 404, and a form sent from another
  origin 403.
- **R9.** When the request tracker has sub-requests (`providers.md` R21), HERMES discovers them: for a link that is
  not itself a discovered one and has at least one work item, the leaves of the request's tree (`providers.md`
  R18) that have no link yet are linked to the same work items and marked as sub-requests of that request. This
  happens at each sync, before the reads, which include the new links, when a link is recorded with work items,
  and when work items are given to a link that had none (LNK-12, LNK-15). A discovery that fails is written on the
  standard error after "sync: " and is tried again at the next sync; outside a sync it is not an error of the form.
  After a form, the notice goes on with "Sub-requests linked: #<a>, #<b>." when some were.
- **R10.** When the page lists links that were synchronised, each row also shows the subject after the request's
  number, "sub-request of #<parent>" for a discovered link, the status, the batch, the target version, the
  followed fields as "<name>: <value>", followed by "(was <old>)", or "(was empty)", when the value changed at the
  last sync, the time of the last sync in the machine's time zone, and "Error: <message>" for a link whose last
  read or write failed. When the key is known, "Synchronise the requests" is the button of R8.

#### What the sync writes on the work items

- **R11.** When a sync has read the requests (R8) and the profile names a solvable state
  (`workQueues.solvableState`), HERMES gives that state to each work item that a link targets, whose links were
  all read at least once and all have a status that starts with one of the profile's trigger statuses
  (`requestTracker.solvableStatuses`, "Resolved" and "Closed" by default), compared without case or accents, and
  that has no workflow state yet: none of its labels is a workflow state of the profile, its blocked label or the
  solvable state. The sync never removes the state (LNK-07, LNK-18).
- **R12.** When the profile gives a prefix for the version labels (`requestTracker.versionLabelPrefix`), the sync
  makes the version labels of each work item whose links were all read at least once follow its requests: it adds
  the label "<prefix><version>" of each target version of its links that the item lacks, and removes the item's
  labels that start with the prefix and name none of these versions (LNK-08, LNK-19). When a work item has several
  versions and the prefix ends with "::", the standard error says "sync: work item #<n>: <m> versions under the
  scoped prefix <prefix>: the tracker keeps one label per scope; use a prefix that ends with one separator.".
- **R13.** When the profile does not switch them off (`requestTracker.relatedLinks`, true by default), the sync
  marks the work items of each link that has several as related to each other, pair by pair: a pair that the
  tracker already links, whatever the type, is left, and a mark that the tracker refuses with HTTP 422 counts as
  there (LNK-06). Any other failure is written on the standard error as "sync: related #<a> and #<b>: <message>"
  and does not stop the others.
- **R14.** When the sync writes labels (R11, R12), it reads each work item live, sends its additions and removals
  in one change, only when there is one, and keeps in the cache what the tracker answers. A work item that cannot
  be read or written keeps "work item #<n>: <message>" as the error of the links that target it, written on the
  standard error after "sync: ", and does not stop the others (LNK-21). The time of the last sync of a link also
  moves when one of its work items was written. The notice of R8 goes on with "Work items: <w> changed, <e> failed;
  related marks added: <p>.". A link without work item writes nothing.

- **R15.** When the application plans the dependency run (`dependencies.md` R30, R31), it gives it the requests of
  the links of each work item, so that a linked request that is not resolved is registered as a blocker of its work
  items, is marked lifted once it is resolved, is not added when it is already resolved when first seen, and is
  never removed by HERMES (`dependencies.md` R26, R28, R29) (LNK-11).

### Business rules and data

- **Link.** A request number and an ordered list of work item numbers without duplicates. One link per request and
  per project. After a sync it also holds the request's data (R8), the request it is a sub-request of (R9), the
  time of its last sync and the error of its last read.
- **Followed fields.** Names given by the profile, in its order; none by default.
- **Parity.** The fixture `workItemIds` is replayed on `workItemIds`, and `solvableStatus` on `statusIsSolvable`
  (`conformance.md`).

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
  work item, the forms, the empty list, a profile without request tracker (`LinksPageTest.kt::listsTheLinks`).
- R4: a link recorded, a bad number, a request that has a link, 403, 404 without request tracker
  (`LinksPageTest.kt::recordsALink`).
- R5: work items replaced and emptied, an unknown request (`LinksPageTest.kt::changesALink`).
- R6: a deletion with the box, without it, an unknown request, and no request to either tracker
  (`LinksPageTest.kt::deletesALink`).

- R7: the environment, the keyring, neither, the command and its sentence (`TokenTest.kt::keepsTheRequestTrackerKey`);
  the page without the key (`LinksPageTest.kt::synchronisesTheRequests`).
- R8: the data kept, the followed fields and their previous values, an error and its clearing, the date of the
  last sync (`LinksTest.kt::keepsWhatARequestSays`, `LinkSyncTest.kt::synchronisesTheLinks`); the route, its notice, a
  link changed during the sync, 404 and 403 (`LinksPageTest.kt::synchronisesTheRequests`).
- R9: the leaves linked once, a link without work item, a discovered link, a failure, a tracker without
  sub-requests (`LinkSyncTest.kt::discoversSubRequests`); the discovery at a sync
  (`LinkSyncTest.kt::synchronisesTheLinks`); the discovery after the two forms
  (`LinksPageTest.kt::discoversAfterAForm`).
- R10: the cells of a synchronised link, of a sub-request and of a failed one
  (`LinksPageTest.kt::synchronisesTheRequests`).

- R11: a status that triggers, by prefix, without case or accents (`LinksTest.kt::tellsASolvableStatus`, and the
  replay of `conformance.md`); the state given, an item with a workflow state,
  a request not resolved, a link never read, no solvable state (`LinksTest.kt::plansTheLabels`).
- R12: the labels added and removed, no version, no prefix (`LinksTest.kt::plansTheLabels`); the warning of a
  scoped prefix (`LinkSyncTest.kt::writesTheWorkItems`).
- R13: the pairs marked once, a pair already linked, a refusal with 422, another failure, the marks switched off
  (`LinkSyncTest.kt::writesTheWorkItems`).
- R14: one change per work item, none when nothing changes, a work item that fails
  (`LinkSyncTest.kt::writesTheWorkItems`); the cache, the error on the links, the time of the last sync and the
  notice (`LinksPageTest.kt::writesAtSync`).

- R15: a linked request registered, lifted once resolved, a resolved one not added
  (`SyncPageTest.kt::registersLinkedRequestsAsBlockers`).

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part named here; each part has its issue
when it starts.

- **The steering block** (LNK-05): with the priorities of the stakeholders, which are most of its content, in the
  slice of the collaborative priorities; a block without them would replace the reference's and lose them.
- **The "to arbitrate" label** (LNK-20, and its half of LNK-08): with the priorities of the stakeholders, in the
  slice of the collaborative priorities.
- **The dashboard**: its KPIs, views, filters, order and drift (LNK-10, LNK-23, LNK-24, LNK-25), the sync report
  (LNK-09) and the sync of one row (LNK-17).
- **Deleting a row in place, without reloading the page** (the script of LNK-16): the form reloads the page; the
  return to a filtered view comes with the dashboard's filters.

## 2. Technical solution

### Design

- **`core`** (commonMain, `links/Links.kt`): `RequestLink`, serialisable, and `workItemIds` (R2). `links/Sync.kt`:
  `withRequest`, what a link keeps of a request read (R8); `discoverSubRequests`, the links to add for the leaves
  of some links (R9); `syncLinks`, the discovery then the reads, each failure kept on its link (R8, R9).
  `links/Writes.kt`: `statusIsSolvable` and `plannedLabels`, pure (R11, R12); `writeWorkItems`, the live reads,
  the label changes and the related marks through the delivery tracker (R13, R14).
- **`app`** (jvmMain, `LinksPage.kt`): `linksPage` adds `GET /links` and the three `POST` routes (R3 to R6), each
  `POST` after the check of `work-queues.md` R34. `LinkStore` reads and keeps the links of the project as one JSON
  text of the project's settings (`storage.md` R17), under the key `links`; a change reads the list, changes it and
  writes it back under a mutex. The cached work items give the titles and the states. `POST /links/sync` runs
  `syncLinks` then `writeWorkItems` outside that mutex, under their own, then merges the result into the list as
  it stands (R8, R14).
  `Token.kt` resolves and stores the key (R7); `Main.kt` builds the Redmine connector when the profile and the key
  allow it, and the demo serves a synthetic request tracker (`skeleton.md` R22).
- `ToDoView.kt`: `pagesNav` gains "Links".

### Data model and migrations

No table and no migration: the links are one setting of the project (`storage.md` R17), a JSON list of
`{"request": <number>, "workItems": [<number>, …]}`, each with the fields of the sync once it ran: `parent`,
`subject`, `status`, `batch`, `version`, `closedAt`, `updatedAt`, `followed`, `followedBefore`, `error`,
`syncedAt`. The profile gains `requestTracker.followedFields`, a list of names, optional, then
`requestTracker.solvableStatuses`, `requestTracker.versionLabelPrefix` and `requestTracker.relatedLinks`
(`providers.md` R24).

### Interfaces

| Request | Answer |
|---|---|
| `GET /links` | 200, the page (R3). |
| `POST /links` | 303 to the page; 403; 404 without request tracker (R4). Fields: `request`, `workItems`. |
| `POST /links/<request>` | 303 to the page; 404; 403 (R5). Field: `workItems`. |
| `POST /links/<request>/delete` | 303 to the page; 404; 403 (R6). Field: `confirm`. |
| `POST /links/sync` | 303 to the page; 404 without the key; 403 (R8). |

```kotlin
@Serializable
data class RequestLink(val request: Long, val workItems: List<Long> = emptyList(), /* then the fields of the sync */)

fun workItemIds(text: String): List<Long>
fun RequestLink.withRequest(request: Request, followedFields: List<String>, now: String): RequestLink
suspend fun discoverSubRequests(links: List<RequestLink>, roots: List<RequestLink>, tracker: RequestTracker, failed: (String) -> Unit): List<RequestLink>
suspend fun syncLinks(links: List<RequestLink>, tracker: RequestTracker, followedFields: List<String>, now: String, failed: (String) -> Unit): SyncResult
fun statusIsSolvable(status: String, triggerStatuses: List<String>): Boolean
fun plannedLabels(item: WorkItem, links: List<RequestLink>, rules: LinkWrites): WorkItemChange
suspend fun writeWorkItems(links: List<RequestLink>, tracker: DeliveryTracker, rules: LinkWrites, failed: (String) -> Unit): WriteResult
```

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `Links.kt`, `LinksPage.kt` | `LinksPageTest.kt` |
| R2 | `Links.kt` | `LinksTest.kt`, `ConformanceReplayTest.kt` |
| R3 to R6 | `LinksPage.kt`, `ToDoView.kt` | `LinksPageTest.kt` |
| R7 | `Token.kt`, `Main.kt`, `LinksPage.kt` | `TokenTest.kt`, `LinksPageTest.kt` |
| R8, R9 | `Sync.kt`, `LinksPage.kt` | `LinksTest.kt`, `LinkSyncTest.kt`, `LinksPageTest.kt` |
| R10 | `LinksPage.kt` | `LinksPageTest.kt` |
| R11, R12 | `Writes.kt` | `LinksTest.kt`, `LinkSyncTest.kt`, `ConformanceReplayTest.kt` |
| R13, R14 | `Writes.kt`, `LinksPage.kt` | `LinkSyncTest.kt`, `LinksPageTest.kt` |
| R15 | `SyncPage.kt` | `SyncPageTest.kt` |

### Decisions and pitfalls

- **The application starts without the key of the request tracker** (2026-12-19, #105): a profile may name a
  request tracker that its user does not reach; only the sync needs the key, and the page says how to give it.
- **The followed fields do not move the date of the last sync** (2026-12-19, #105), as in the reference: they are
  not part of the steering block that the next part writes, so they must not make it change.
- **A sync merges, it does not replace** (2026-12-19, #105): it runs outside the mutex of the list, as it waits for
  the tracker; what a form changed meanwhile wins for the work items and the deletions.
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

### Open questions

None.

### Impacts on existing specs

- `backlog.md`: in the navigation of R15, "Links" follows "Milestones".
- `storage.md`: R17 has a second user, the links of a project.
- `skeleton.md`: the command line gains `hermes token set --request-tracker` (R9, usage), and R22: the demo serves
  a synthetic request tracker.
- `providers.md`: R24, the profile's `requestTracker` gains `followedFields`, `solvableStatuses`,
  `versionLabelPrefix` and `relatedLinks`; the error of an unexpected HTTP status carries its status.
- `storage.md`: R18 has a second user, the work items written by the sync.
