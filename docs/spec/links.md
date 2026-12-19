# Request links

_Role: the links between a request of a stakeholder and the work items that answer it: the link itself, kept in the
local store, and the page that records, changes and deletes links. The sync of the requests, what it writes on the
work items and the dashboard are the next parts of the slice. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/links/Links.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LinksPage.kt`. Tests: `LinksTest.kt`, `LinksPageTest.kt`._

Status: the link and its page implemented on 2026-12-19 (#102); the sync, its writes and the dashboard are not
specified yet. Tickets: #11, #102.

## 1. Business need

### Problem and goal

Stakeholders ask for changes in a request tracker; the team delivers them as work items in a delivery tracker. The
product owner needs to know, for each request, which work items answer it, and for each work item, who is waiting
for it. Neither tracker knows the other: the reference implementation keeps the pairs itself, and everything it does
between the two trackers (the sync of a request's data, the steering block of a work item, the dashboard of what is
resolved and what drifts) starts from these links.

This part gives the rewrite the link and the page where the product owner records it. Nothing is read from or
written to either tracker yet.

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

### Business rules and data

- **Link.** A request number and an ordered list of work item numbers without duplicates. One link per request and
  per project.
- **What a link does not hold yet.** The data of the request (subject, status, batch, version, dates), the parent of
  a sub-request and the state of the last sync come with the sync (§ Out of scope).
- **Parity.** The fixture `workItemIds` is replayed on `workItemIds` (`conformance.md`).

### Errors and edge cases

- A work item number that the project does not have, or does not have yet in the cache: recorded as given and shown
  alone; the sync will say what the tracker answers.
- A profile whose request tracker changes: the links recorded for the project stay, with the numbers of the former
  tracker. The owner deletes them; nothing tells one tracker's numbers from another's.
- Two forms sent at once: the changes are applied one after the other, each on the list the other left.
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

### Out of scope / deferred

Each feature of the inventory that this part does not cover goes to the part named here; each part has its issue
when it starts.

- **The sync of the requests**: the data read from the request tracker and what changed since the last sync
  (LNK-04), the sub-requests discovered and linked (LNK-12), the errors kept per request (LNK-21), the date of the
  last sync (LNK-22), a link without work item (LNK-26), and the page's notice of an incomplete configuration, for
  the key of the request tracker (the rest of LNK-27). The discovery that LNK-15 starts when work items are added
  to a link that had none comes with it.
- **What the sync writes on the work items**: the steering block (LNK-05), the "related" links between the work
  items of one request (LNK-06), the "solvable" state and its trigger statuses (LNK-07, LNK-18), the version labels
  (LNK-08, LNK-19), the "to arbitrate" label (LNK-20), and the request registered as a blocker (LNK-11).
- **The dashboard**: its KPIs, views, filters, order and drift (LNK-10, LNK-23, LNK-24, LNK-25), the sync report
  (LNK-09) and the sync of one row (LNK-17).
- **Deleting a row in place, without reloading the page** (the script of LNK-16): the form reloads the page; the
  return to a filtered view comes with the dashboard's filters.

## 2. Technical solution

### Design

- **`core`** (commonMain, `links/Links.kt`): `RequestLink`, serialisable, and `workItemIds` (R2).
- **`app`** (jvmMain, `LinksPage.kt`): `linksPage` adds `GET /links` and the three `POST` routes (R3 to R6), each
  `POST` after the check of `work-queues.md` R34. `LinkStore` reads and keeps the links of the project as one JSON
  text of the project's settings (`storage.md` R17), under the key `links`; a change reads the list, changes it and
  writes it back under a mutex. The cached work items give the titles and the states.
- `ToDoView.kt`: `pagesNav` gains "Links".

### Data model and migrations

No table and no migration: the links are one setting of the project (`storage.md` R17), a JSON list of
`{"request": <number>, "workItems": [<number>, …]}`.

### Interfaces

| Request | Answer |
|---|---|
| `GET /links` | 200, the page (R3). |
| `POST /links` | 303 to the page; 403; 404 without request tracker (R4). Fields: `request`, `workItems`. |
| `POST /links/<request>` | 303 to the page; 404; 403 (R5). Field: `workItems`. |
| `POST /links/<request>/delete` | 303 to the page; 404; 403 (R6). Field: `confirm`. |

```kotlin
@Serializable
data class RequestLink(val request: Long, val workItems: List<Long> = emptyList())

fun workItemIds(text: String): List<Long>
```

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 | `Links.kt`, `LinksPage.kt` | `LinksPageTest.kt` |
| R2 | `Links.kt` | `LinksTest.kt`, `ConformanceReplayTest.kt` |
| R3 to R6 | `LinksPage.kt`, `ToDoView.kt` | `LinksPageTest.kt` |

### Decisions and pitfalls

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
