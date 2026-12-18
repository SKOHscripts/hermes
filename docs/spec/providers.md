# Connectors

_Role: what HERMES reads from a delivery tracker and the writes it sends there, behind the tracker abstraction of
`core`, decided by the tracker's capabilities, every description write guarded and every request locked by role: the
GitLab connector and an in-memory test connector. The rest of the domain (the request tracker, the cache, the sync and
its history) comes with later slices (§ Out of scope). Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/DeliveryTracker.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/WorkItem.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/gitlab/GitLabTracker.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/InMemoryTracker.kt`. Tests:
`GitLabTrackerTest.kt`, `TrackerContractTest.kt`, and the replay of `conformance/fixtures/providers/errorDescription.json`
in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18, for the delivery-tracker connector; the rest of the domain comes with its slices
(§ Out of scope), and acceptance step A1 is the owner's. Ticket: #66.

## 1. Business need

### Problem and goal

Every slice after the guards reads a delivery tracker or writes to it: the dependency engine and WALL-E rewrite
descriptions and labels, the backlog edits milestones, labels and assignees, the sync pushes the steering block, the
forecast reads histories. The walking skeleton reads only the number, title, state and address of the work items of
one project, and refuses every write. This slice gives the later slices one connector that reads everything they need,
and the only writes they may send, with the guards of [`guards.md`](guards.md) applied where the reference applies
them: in the client, just before the network, so that no caller can forget them. What a tracker supports is declared by
its connector ([decision 0005](../decisions/0005-provider-capabilities.md)); what belongs to an instance (the managed
regions' markers, the accepted spellings of the blocked-by heading, the backup store, the current role) is given by the caller
([decision 0006](../decisions/0006-instance-configuration.md)). An in-memory connector with other capabilities runs
the same tests, so the abstraction does not quietly become GitLab's.

### Users and roles

- **The later slices** (sync, dependency engine and WALL-E, backlog, forecast): the connector's callers. They give the
  managed regions and the backup function, and say, for an interactive request, the current role's capabilities.
- **Team members** who write in the tracker: their descriptions are protected by the guards, and nothing they made is
  ever deleted.
- **Roles** of the application (settings slice): a write needs the capability `issues.write` or `repository.manage`.
- **The owner** runs the shadow run (A1) against the reference tracker.

### Requirements

#### Reading

- **R1.** When HERMES reads the work items of a project, it gets every work item of the project, open and closed, by
  following the tracker's pages until the last one; two items with the same number keep the one read last, and the list
  is sorted by number, ascending. Each work item has its number, title, state ("open" or "closed") and web address, and
  also its description, labels, milestone title and milestone due date, assignees' usernames, author's username,
  creation, update and closing dates, due date, weight, number of comments and the ID of its project (which its links
  name, `dependencies.md` R17); a field the tracker leaves out is empty (no description, no label, no assignee, no
  comment) or absent (the others) (PRV-01, reads of work items; GRD-08: the weight is read).
- **R2.** When a read is paginated, it asks for 100 entries per page and follows only the tracker's next-page header;
  it stops with an error, rather than return a truncated list or loop, when the tracker still names a next page at the
  bound, or names a next page that is not greater than the current one. The bounds are 100 pages of work items
  (10,000), 10 pages of labels (1,000) and 20 pages of each history of a work item (2,000 events); milestones and
  members are read in one page of 100 (PRV-15).
- **R3.** Every request carries the token in the `PRIVATE-TOKEN` header and goes only to the configured API address.
  When the tracker answers with a redirection (3xx), the request fails with an error naming the target address, and
  the token is not sent to it.
- **R4.** When a later slice needs to change a tracker, the connector offers only the writes of R10 and R11: no
  operation deletes a work item, writes a comment, or writes the weight, and removing a link leaves both work items
  as they are (GRD-01, GRD-08, GRD-12).
- **R5.** When a request fails, the error is one of these, and its message never contains the token:

  | Case | Message |
  |---|---|
  | Connection refused, DNS failure, TLS failure or no answer within 20 s, after the retries of R7 | "cannot reach <host>: <cause>" |
  | HTTP 401 | "the token was refused (HTTP 401)" |
  | HTTP 403 | "access to <project> is denied (HTTP 403)" |
  | HTTP 404 to a request about one work item (R8, R10, R11) | "work item #<n> was not found (HTTP 404)" |
  | HTTP 404 to any other request | "project <project> was not found (HTTP 404)" |
  | HTTP 3xx | "unexpected redirection to <location>" |
  | Any other HTTP status outside 200 to 299 | "the tracker answered HTTP <status>" |
  | A body that does not decode: not the expected JSON, a required field missing, a work item state other than "opened" or "closed" | "unexpected answer from the tracker: <detail>" |
  | R2 | "more than <bound>: not supported by this version", the bound being "10,000 work items", "1,000 labels", "100 milestones", "100 members", "2,000 label events of work item #<n>" or "2,000 milestone events of work item #<n>"; or "unexpected answer from the tracker: page <n> follows page <m>" |

- **R6.** When a request fails with an HTTP status or before any answer, the error also carries its description, which
  the history and the per-request badge of later slices show: for an HTTP status, the status, the URL, and the body
  with its surrounding whitespace removed and each line break replaced by a space, cut at 300 characters followed by
  "…" when longer; for a failure before any answer, its kind ("timeout" for the 20 s time-out or the engine's own
  connect or socket time-out, "connect" otherwise),
  the URL, the detail (the HTTP engine's message), and a certificate hint, set when the detail contains "CERTIFICATE"
  or "SSL" in any case, so that the text shown can tell the user to give the tracker's CA bundle (PRV-17).
- **R7.** When a read fails before any answer, other than by a time-out (R6), the connector tries it again, up to 3 more
  times by default (a parameter of the connector, 0 or more, until the settings slice makes it a setting), waiting
  0.5 s, then 1 s, then 2 s; every attempt gives up after 20 s, connection included. A write, an HTTP status and a
  time-out are never retried, so a write is never sent twice (PRV-16).
- **R8.** When HERMES reads one work item, the project's labels, milestones or members, or a work item's links or
  histories, the connector answers with (PRV-01, reads of labels, milestones and links):
  - one work item: the fields of R1;
  - labels: ID, name, colour, and whether the label is the project's own (false for a label inherited from a group);
    a label without a name is left out;
  - milestones, open and closed: ID, title, open or closed, start date, due date, description, web address;
  - members, inherited members included: ID, username, name; a member without a username is left out;
  - the links of a work item: the link's ID, the linked work item's number and project ID, and the link type
    ("relates to" when the tracker gives none, "blocks", "is blocked by"); an entry without a number is left out;
  - the label history and the milestone history of a work item: each event's ID, whether it added or removed, its
    date, and the label's or milestone's name (empty when the tracker no longer has it), sorted by date, ascending.

#### Capabilities

- **R9.** When a caller asks a connector what it supports, it gets its capabilities, among "description writes",
  "labels", "milestones", "assignees", "links" and "history"; reading work items, one by one or all of them, needs
  none. The GitLab connector declares all six. When a caller asks for an operation whose capability the connector
  does not declare, the connector fails with "the tracker does not support <capability>" before it reads or writes
  anything: reading labels or a label history, or a change that adds or removes labels, needs "labels"; reading
  milestones or a milestone history, or a change of milestone, needs "milestones" (a history needs "history" too);
  reading members or a change of assignees needs "assignees"; reading, adding or removing links needs "links"; a
  change of description needs "description writes" ([decision 0005](../decisions/0005-provider-capabilities.md)).

#### Writing

- **R10.** When HERMES changes a work item, the connector sends one request holding only the parts the change gives:
  the new description; the labels to add and the labels to remove, the work item's other labels staying; the milestone,
  by its ID, 0 removing it; the assignees, by their IDs, the list replacing the current one and an empty list removing
  them all. It answers with the work item as the tracker returns it (R1's fields). A change has no weight (PRV-01,
  writes of description, labels, milestone and assignee).
- **R11.** When HERMES links two work items of the project, the connector sends the link with its type ("relates to",
  "blocks" or "is blocked by"); when HERMES removes a link, it names the link by its ID and only the link goes (PRV-01,
  writes of links; GRD-01).
- **R12.** When a change holds a description, the connector first re-reads the work item live, then checks the change
  with the description guard (`guards.md` R1 to R5) against that live text, with its own attachment references (the
  upload path of `guards.md` § Business rules for GitLab) and the managed regions its caller gives (the steering
  markers and the accepted spellings of the blocked-by heading, from the profile). A refused change fails with the guard's sentence and nothing is
  written, not even the labels, milestone or assignees of the same change (GRD-02, GRD-03, GRD-04, GRD-05, GRD-16). A
  change of description sent to a connector built without managed regions fails with "description writes need the
  managed regions of the profile" before any request.
- **R13.** When the guard passes and the new description differs from the live one, the connector hands the work
  item's number, in decimal, and the live description to the backup function its caller gives, before it sends the
  write; an unchanged description is not backed up, and a backup that fails is ignored and the write is sent (GRD-07,
  the caller's side; GRD-15).
- **R14.** When the connector is about to send a request, it asks the role write lock (`guards.md` R11) with the
  request's method and path, the capabilities a write to the delivery tracker requires (`issues.write` or
  `repository.manage`), and the current role's capabilities, which the caller sets for the length of an interactive
  request and which are absent anywhere else (start-up, WALL-E, tests, batch runs). A refused request is not sent and
  fails with "the current role may not write to the delivery tracker: it has none of the capabilities issues.write,
  repository.manage. The personal token does not change this: the role is at fault." The GitLab connector declares no
  read-only path: every request it sends with a method other than GET, HEAD or OPTIONS is a write for the lock,
  including one sent to the query endpoint (GRD-09, GRD-17).
- **R15.** When the connector is built with a plan, for the shadow run (A1), it reads, re-reads, guards and asks the
  lock as it otherwise would, but records each write in the plan instead of sending it, as its method, its path
  without host, and its JSON body; it takes no backup, as nothing is rewritten, and a change answers with the work
  item as read live. Nothing but reads reaches the tracker.

#### The in-memory connector

- **R16.** HERMES has an in-memory delivery-tracker connector, seeded with work items, milestones and members, whose
  capabilities differ from GitLab's: description writes, milestones and assignees, without labels, links or history.
  It follows R1 (order and duplicates), R8 (one work item, milestones, members), R9, R10 for what it supports, and R12
  to R14, and the same abstraction tests run on it and on the GitLab connector (plan, Phase 5; PRV-13: the in-memory
  connector of its genericity note).

### Business rules and data

- **Work item**, the neutral model ([decision 0004](../decisions/0004-domain-glossary.md)): a number, unique in its
  project (≥ 1); a title (any text, possibly empty); a state, open or closed (GitLab's "opened" and "closed"); a web
  address; a description (empty when none); labels (names, in the tracker's order); a milestone title and its due date
  (both absent without a milestone); assignees' and author's usernames; creation, update and closing dates and a due
  date, as the tracker writes them (ISO 8601), absent when the tracker gives none; a weight (an integer, absent on a
  tracker edition without weights); a number of comments (0 or more).
- **Capabilities** (decision 0005, the names this slice fixes): "description writes", "labels", "milestones",
  "assignees", "links", "history". The capabilities that depend on the tracker's edition, and are detected at run time
  (native "blocks" links, exclusive scoped labels), are not declared yet (§ Out of scope).
- **Pagination**: `per_page=100`, from page 1, while the next-page header is present and not empty. Work items are
  read oldest first (`order_by=created_at&sort=asc`), so that an item created during the read lands on a later page
  instead of shifting the pages already read.
- **Retries**: 3 by default, 0 or more; the wait before retry k (from 1) is 0.5 s × 2^(k−1).
- **Time-out**: 20 s per attempt, connection included.
- **What a write requires**: the capability `issues.write` or `repository.manage` (at least one); the names are the
  fixture's (`guards/writeLock.json`), which the roles of the settings slice define.
- **Managed regions**: the steering markers and the accepted spellings of the blocked-by heading, values of the profile (`guards.md` § Business
  rules), given by the caller when it builds the connector; the profile keys come with the slice that reads them first.
- **Backup**: a function of the caller, given the work item's number in decimal and the previous description; keeping
  the last 20 versions per item is the storage slice's.
- **Current role**: the capabilities of the role of the interactive request being served, carried by the caller's
  coroutine context; no role means no interactive request, and the lock lets writes pass (`guards.md` R11).
- **Plan**: a list of planned writes, each a method, a path without host whose query parameters are sorted, and a JSON
  body or none, the shape of the conformance journal (`conformance.md` § Business rules, "Journal kind").

### Errors and edge cases

- A tracker that does not answer: one attempt, which gives up after 20 s, or sooner when the engine's own connect
  time-out fires; a time-out is not retried. A refused connection: a read is tried up to 4 times in all, with 3.5 s of
  waits (R7).
- A work item with no description, labels, milestone, assignees, dates or weight: empty or absent fields (R1), never an
  error; a missing number, title, state or web address is an error (R5).
- A 2xx status other than 200 to a read (204 with an empty body): the body does not decode, "unexpected answer" (R5).
- A link of type "blocks" sent to a tracker edition without it: the tracker's refusal, as an error of R5; detecting
  that capability is the dependency engine slice's.
- A change that holds nothing: one request with the body `{}`, as the reference sends.
- A change whose description is refused: the error of R12, and nothing of the change is sent; the caller isolates the
  item (GRD-23, a later slice).
- A role lacking every required capability: R14, even when the token would allow the write; an empty set of
  capabilities is a role lacking them all; no role at all lets the write pass.
- A write refused by the lock after the guard passed: the backup of R13 was already handed over (the reference's
  order), so the store may hold a copy of a description that was not rewritten; nothing is lost.
- A backup function that throws: ignored (R13); one that is cancelled: the cancellation stops the write.
- Concurrent writes to the same work item: each re-reads and guards on its own (R12); the last one sent wins, as in the
  reference.

### Non-functional requirements

- **Token**: never in a message, a description of R6, a planned write or a log (R5); only in the `PRIVATE-TOKEN` header
  of requests to the configured address (R3).
- **No network in tests**: the tests answer through Ktor's mock engine or the in-memory connector; nothing reaches a
  host.
- **Common code**: `core`, `providers` and the in-memory connector are common Kotlin, compiled for the JVM and
  linuxX64, so native WALL-E has the same connector and the same guards.

### Success criteria

- R1: every page, sorted, duplicates, every field (`GitLabTrackerTest.kt::readsAllPagesSortedByNumber`,
  `GitLabTrackerTest.kt::keepsTheLastOfTwoDuplicates`, `GitLabTrackerTest.kt::readsEveryFieldOfAWorkItem`,
  `TrackerContractTest.kt::readsWorkItemsSortedByNumber`).
- R2: 10,000 items read and one more refused, a next page going back, and the bounds of labels, histories, milestones
  and members (`GitLabTrackerTest.kt::stopsAfterOneHundredPages`, `GitLabTrackerTest.kt::stopsWhenNextPageGoesBack`,
  `GitLabTrackerTest.kt::boundsEveryPaginatedRead`).
- R3: `GitLabTrackerTest.kt::sendsTheTokenHeader`, `GitLabTrackerTest.kt::refusesRedirection`.
- R4: every write the connector can send is one of R10 and R11, none holds a weight, none deletes a work item or
  writes a comment (`GitLabTrackerTest.kt::sendsOnlyTheWritesOfThisSpec`).
- R5: `GitLabTrackerTest.kt::mapsEveryErrorCase`, `GitLabTrackerTest.kt::errorsNeverContainTheToken`.
- R6: HTTP and network failures carry their description (`GitLabTrackerTest.kt::describesEveryFailure`); the fixture
  `providers/errorDescription.json` replays.
- R7: a read is retried after failed connections and not after a time-out, a write never
  (`GitLabTrackerTest.kt::retriesOnlyReadsThatCannotConnect`).
- R8: `GitLabTrackerTest.kt::readsLabelsMilestonesMembersLinksAndHistories`,
  `TrackerContractTest.kt::readsWhatItsCapabilitiesAllow`.
- R9: `TrackerContractTest.kt::refusesWhatItsCapabilitiesLack`.
- R10: `GitLabTrackerTest.kt::sendsAChangeInOneRequest`, `TrackerContractTest.kt::appliesAChange`.
- R11: `GitLabTrackerTest.kt::addsAndRemovesLinks`.
- R12: the live text is re-read and guarded, an attachment kept, nothing sent on refusal, no regions no write
  (`GitLabTrackerTest.kt::guardsADescriptionAgainstTheLiveText`,
  `TrackerContractTest.kt::refusesADescriptionThatLosesContent`).
- R13: `TrackerContractTest.kt::backsUpThePreviousDescription`.
- R14: `TrackerContractTest.kt::locksWritesTheRoleLacks`, `GitLabTrackerTest.kt::locksEveryWriteItSends`.
- R15: `GitLabTrackerTest.kt::plansWritesWithoutSendingThem`.
- R16: `TrackerContractTest.kt::readsWorkItemsSortedByNumber`, `TrackerContractTest.kt::readsWhatItsCapabilitiesAllow`,
  `TrackerContractTest.kt::refusesWhatItsCapabilitiesLack`, `TrackerContractTest.kt::appliesAChange`,
  `TrackerContractTest.kt::refusesADescriptionThatLosesContent`,
  `TrackerContractTest.kt::backsUpThePreviousDescription`, `TrackerContractTest.kt::locksWritesTheRoleLacks`.

#### Acceptance step (the owner's)

- **A1. Shadow run of the guards and of the writes.** On the owner's machine, against the reference tracker, with a
  read-only role nowhere involved (no role: the lock lets writes pass, and the plan sends none). For each work item of
  the reference profile's project, one change is planned twice, from the same live state: by the reference's client,
  with a recorder in place of its transport that records each write instead of sending it (the write recorder of the
  journal kind, deferred in `conformance.md`), and by the GitLab connector built with a plan (R15) and the profile's
  managed regions. The change is the one the next caller will make: the steering block of the item rewritten with a
  fixed neutral block (`guards.md` R7), and one label added and one removed. **What is compared**, item by item: the
  guard's verdict (written or refused, and the kinds of problems of `guards.md` R5), and the planned writes (method,
  path, body), in the comparison of the journal kind. **Pass**: zero difference on every item; only that verdict and
  the number of items compared are written in #66, never the tracker's data (decision 0006). **The owner provides**,
  at that time: the reference tracker, a token, the reference profile's managed regions, and the recorder in the
  reference repository. What this repository proves with invented data is R15 and the guards' fixtures.

### Out of scope / deferred

Each feature of the inventory that this slice does not cover goes to the slice of the [plan](../plan/README.md),
Phase 5, named here.

- **The request-tracker connector**, PRV-02: the slice "Redmine connector, links and sync", with the request side of
  the guards (GRD-10, GRD-14).
- **The cache and what maintains it**: the backlog refresh into a local cache, GET only, PRV-03; transition tracking,
  PRV-04, with its first-sight bounds PRV-23, its phase durations PRV-24 and its blocked state PRV-25 (fixture
  `providers/transitionDates.json`); pruning vanished items and milestones, PRV-19; enriching the cache from the
  work-item API, PRV-21; updating an item's cache row after an edit, PRV-22: the slice "Backlog steering", on the store
  of the storage slice. PRV-21 is deferred rather than taken here because it writes only to the cache, and it needs the
  query endpoint client, which this slice does not have (R14).
- **The history of the forecast**: the daily metric snapshots, PRV-05, and the history backfill, PRV-06 and PRV-26: the
  slice "Forecasting, roadmap, weekly report", which reads the histories of R8.
- **The sync orchestration**: "Sync everything", PRV-07; its progress page, PRV-08; its remaining-time estimate, PRV-09
  (fixture `providers/runEstimate.json`); an isolated refresh failure, PRV-20; unconfigured trackers, PRV-27; the
  request-sync history entries, PRV-30; the per-item sync error badge, the second half of PRV-12: the slice "Redmine
  connector, links and sync".
- **The history pages**: the sync history page, PRV-10, its grouping by run, PRV-28, and its links, PRV-29: the slice
  "Settings, secrets, roles, sharing, history".
- **Settings**: the log level, the first half of PRV-12; the proxy, the TLS settings and their diagnostics, PRV-11; the
  proxy settings applied without restart, PRV-18 (fixture `providers/proxyEnvironment.json`); the retry count as a
  setting (R7): the slice "Settings, secrets, roles, sharing, history". PRV-11 and PRV-18 are deferred rather than taken
  here because the connector does not build its HTTP engine: the caller does (CIO in the application, Curl in WALL-E),
  and the proxy and the trust store are that engine's configuration; WALL-E already follows the proxy variables and
  its CA bundle (`ci-robot.md` R7), and the application's JVM honours `javax.net.ssl.trustStore`. The reference sets
  the process environment after each settings save, which a JVM cannot do: the settings slice rebuilds the engine
  instead, with the settings file and page it brings.
- **The synthetic tracker beyond the reads of work items**, the rest of PRV-13: the synthetic GitLab of `skeleton.md`
  R18 serves the reads of R1 only, and grows with the slice whose pages the demo shows next ("Backlog steering"); the
  demo seed stays the skeleton's.
- **The one-off maintenance scripts**, PRV-14: dropped at cutover (Phase 6, #28), question 3 of the owner's answers
  (§ Decisions).
- **The reference database's upgrade in place**, PRV-31: the rewrite imports the reference's data at cutover (#28)
  instead of upgrading its database; the migrations of the rewrite's own store are the storage slice's.
- **Writes this slice does not offer**: creating, renaming and deleting labels, and creating and editing milestones,
  are the slice "Backlog steering" (BKL-06, BKL-07); downloading authenticated attachments, the slice "Release notes
  and exports"; incremental reads of the items updated after a date, the slice "Backlog steering". The project's ID is
  read with each work item (R1), for the dependency run.
- **Capabilities detected at run time** (decision 0005): exclusive scoped labels, with "Backlog steering". Native
  "blocks" links are not detected: the dependency run's mirror has a profile switch instead (`dependencies.md`
  § Decisions, question 7).
- **Setting and releasing the current role per HTTP request**, the scoping part of GRD-18: the slice "Settings,
  secrets, roles, sharing, history"; this slice only reads the current role (R14).
- **Keeping the last 20 descriptions**, the store's part of GRD-07: the storage slice; this slice hands each one over
  (R13).
- **The list of repositories that may be written** ([decision 0010](../decisions/0010-second-provider-github-issues.md),
  point 4): Phase 7.

## 2. Technical solution

### Design

- **`core`**, `DeliveryTracker.kt`: the interface `DeliveryTracker` (`capabilities`, `workItems`, `workItem`, `labels`,
  `milestones`, `members`, `links`, `labelEvents`, `milestoneEvents`, `update`, `addLink`, `removeLink`); the enum
  `Capability`; `WorkItemChange`; `DescriptionWrites` (the managed regions and the backup); `CurrentRole`, a coroutine
  context element; `PlannedWrite`; `ErrorDescription` (R6) with its two cases and their normalisation;
  `TrackerError` and `TrackerException`, which carries an optional `ErrorDescription`; `DELIVERY_TRACKER_WRITE`, the
  capabilities of R14. Two functions shared by both connectors: `checkWriteLock(method, path, required,
  readOnlyPaths)` (R14) and `guardDescription(number, live, new, rules, backup)` (R12, R13).
- **`core`**, `WorkItem.kt`: `WorkItem` with R1's fields, the new ones with defaults so that the skeleton's callers
  build it as before; `Label`, `Milestone`, `Member`, `Link`, `LinkType`, `HistoryEvent`.
- **`providers`**, `GitLabTracker.kt`: `GitLabTracker(apiUrl, project, token, client, descriptionWrites = null,
  retries = 3, plan = null)`. It derives its own client from the caller's (`HttpClient.config`): no redirection
  followed, 20 s per attempt, and Ktor's `HttpRequestRetry` restricted to GET requests that fail before an answer other
  than by a time-out (R7): Ktor's `HttpRequestTimeoutException`, `ConnectTimeoutException` or
  `SocketTimeoutException`. Every request goes through `send`, which asks the lock (R14), records a write in the plan
  or sends it with the token, and maps the answer to R5 and R6; the paginated reads share `pages`, which enforces the
  bounds of R2. A body that does not decode gives the first line of the decoder's message as the detail of R5, and an
  exception of the engine gives its message as the cause and the detail of R6. `ATTACHMENTS`, the upload path, is the connector's declaration for the guard (R12), which the
  conformance replay of `guards/descriptionGuard.json` uses too; `WORK_ITEM_LINK`, an issue's or a work item's path,
  its declaration of a work-item link for the dependency run (`dependencies.md` § Business rules), which the replay of
  `conformance/fixtures/dependencies/` uses too.
- **`conformance`**, `InMemoryTracker.kt`: `InMemoryTracker(items, milestones, members, descriptionWrites = null)`
  (R16), over a mutable map of work items; for a change it checks the labels capability, re-reads the item, uses
  `guardDescription`, then asks `checkWriteLock` with `PUT /work-items/<number>`, so its guarded path is the GitLab
  connector's, in the same order.
- **Tests**: `TrackerContractTest.kt` (`providers` commonTest) runs each abstraction test on both connectors, the GitLab
  one answered by a stateful stub of the GitLab API behind Ktor's mock engine (`GitLabStub.kt`, a test file), seeded
  from the same data; `GitLabTrackerTest.kt` covers what is GitLab's own. `ConformanceReplayTest.kt` replays
  `providers/errorDescription.json` against `ErrorDescription`.

### Data model and migrations

None: nothing is stored.

### Interfaces

| Function of `DeliveryTracker` | Result | Capability |
|---|---|---|
| `workItems()` | every work item, sorted by number (R1) | none |
| `workItem(number)` | one work item (R8) | none |
| `labels()`, `labelEvents(number)` | labels; label events (R8) | labels; labels and history |
| `milestones()`, `milestoneEvents(number)` | milestones; milestone events (R8) | milestones; milestones and history |
| `members()` | members (R8) | assignees |
| `links(number)`, `addLink(number, target, type)`, `removeLink(number, linkId)` | links; nothing (R11) | links |
| `update(number, change)` | the work item after the change (R10) | per part of the change (R9) |

`WorkItemChange(description: String? = null, addLabels: List<String> = [], removeLabels: List<String> = [],
milestoneId: Long? = null, assigneeIds: List<Long>? = null)`: `null` and an empty list leave that part out.
`DescriptionWrites(steering: Markers, blockedByHeadings: List<String>, backup: suspend (itemId: String, previous:
String) -> Unit)`, an empty list for no section. `CurrentRole(capabilities: Set<String>)`, set by the caller with `withContext`.

GitLab requests, under the API address, `<project>` URL-encoded:

| Operation | Request |
|---|---|
| `workItems` | `GET /projects/<project>/issues?state=all&order_by=created_at&sort=asc&per_page=100&page=<n>` |
| `workItem`, `update` | `GET` and `PUT /projects/<project>/issues/<number>` |
| `labels` | `GET /projects/<project>/labels?per_page=100&page=<n>` |
| `milestones` | `GET /projects/<project>/milestones?per_page=100&page=1` |
| `members` | `GET /projects/<project>/members/all?per_page=100&page=1` |
| `links`, `addLink`, `removeLink` | `GET` and `POST /projects/<project>/issues/<number>/links`, `DELETE …/links/<link ID>` |
| `labelEvents`, `milestoneEvents` | `GET /projects/<project>/issues/<number>/resource_label_events` and `…/resource_milestone_events`, `?per_page=100&page=<n>` |

The body of `update` holds `description`, `add_labels` and `remove_labels` (names joined by ","), `milestone_id` and
`assignee_ids`, each only when the change gives it; the body of `addLink` is `{"target_project_id": "<project>",
"target_issue_iid": <target>, "link_type": "relates_to" | "blocks" | "is_blocked_by"}`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R8, R10, R11, R15 | `GitLabTracker.kt`, `WorkItem.kt`, `DeliveryTracker.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt`, `ConformanceReplayTest.kt` |
| R9, R12 to R14 | `DeliveryTracker.kt::checkWriteLock`, `DeliveryTracker.kt::guardDescription`, `GitLabTracker.kt`, `InMemoryTracker.kt` | `TrackerContractTest.kt`, `GitLabTrackerTest.kt` |
| R16 | `InMemoryTracker.kt` | `TrackerContractTest.kt` |

### Decisions and pitfalls

- **One spec for the domain, `providers.md`** (2026-12-18): the inventory names it, so the traceability check holds
  every PRV feature to a requirement or to § Out of scope from this slice on. The skeleton's requirements on reading
  GitLab (R1 to R5) move here, as `skeleton.md` planned; its synthetic tracker (R18 to R20) stays there, as it still
  serves the reads of R1 only. Rejected: a `delivery-tracker.md` (the domain would stay pending, and its gaps
  unchecked).
- **The guards run in the connector, just before the network** (2026-12-18), as in the reference: the live re-read,
  the guard and the backup are in `update`, and the lock in the request layer, so no caller can write around them.
  Rejected: a guarded-write function beside the connector (a caller could call the raw write).
- **The lock is asked once, in the request layer, after the guard and the backup** (2026-12-18), the reference's
  order: a write refused by the role may have handed a backup of the live text, which loses nothing. Rejected: asking
  the lock a second time before the re-read (two places that must agree).
- **The current role is a coroutine context element** (2026-12-18): Kotlin's way of carrying a value for the length of
  a request, as the reference's per-request context variable does; absent outside an interactive request. Rejected: a
  role parameter of the connector (it cannot know which request it serves), a global (shared by concurrent requests).
- **No read-only path for the GitLab connector** (2026-12-18, `guards.md` question 7): the connector sends nothing to
  the query endpoint, so it declares no such path, and a POST there is a write for the lock
  (`GitLabTrackerTest.kt::locksEveryWriteItSends`). The slice that adds the query endpoint client (PRV-21, "Backlog
  steering") declares the path and proves, by a test, that its client builds queries only. Rejected: asking the lock
  per operation (a change of `guards.md` R11 and of its fixture, for a path no request uses yet).
- **Strict bounds on every paginated read** (2026-12-18), as the skeleton decided for work items: the reference stops
  silently after 10 pages of labels and 20 pages of events, and a truncated list would be a wrong answer shown as
  right. Milestones and members are one page of 100, an error above; the reference reads milestones in one page of
  the tracker's default size (20 on GitLab), see question 1 of the owner's answers, below.
- **Only reads are retried** (2026-12-18): the reference retries failed connections for every method. Common Kotlin
  cannot tell a connection that failed before the request was sent from one that failed after (the engines throw
  different exceptions), and a link sent twice is a duplicate; a read is safe to repeat. Rejected: Ktor's default
  retry (it also retries 5xx answers and time-outs, so a write could be sent twice). The count is the number of
  retries after the first attempt, as the reference's setting counts them.
- **Any 2xx is a success** (2026-12-18): GitLab answers 201 to a new link and 204 to a removed one; a read answered
  with an empty body fails to decode instead (R5).
- **Dates stay the tracker's text** (2026-12-18): ISO 8601 strings, compared and converted by the slices that compute
  with them (forecast, backlog), which bring kotlinx-datetime. Rejected: parsing them here for nobody.
- **Errors keep the skeleton's messages; R6's description is a separate value** (2026-12-18): the page and WALL-E keep
  their short messages, and the history and the badge of later slices build their text from the description's fields,
  which are what the fixture compares (`conformance.md`: a message of the reference is never compared as text).
- **The backup function takes the number as text** (2026-12-18): `suspend (itemId: String, previous: String) -> Unit`,
  so the request tracker's connector can share the shape; the caller built the connector for one project and knows it.
  No type is shared with the storage slice, which runs in parallel.
- **Managed regions are given when the connector is built** (2026-12-18): one connector serves one project of one
  profile; the read-only callers of the skeleton (the page, WALL-E) give none and are unchanged.
- **The plan answers a change with the live work item** (2026-12-18): nothing was written, so the tracker's state is
  the true answer; a caller that reads the result in a shadow run sees the item unchanged.
- **The in-memory connector lives in `conformance`** (2026-12-18), beside the synthetic tracker, so the tests of later
  slices can use it; it declares no attachment syntax, as it holds no attachments. Its capabilities are those of a
  tracker without labels or links, the shape of a request tracker (decision 0005's table).
- **The in-memory connector's details** (2026-12-18): a milestone ID that it does not hold removes the milestone, as
  0 does, and an assignee ID that it does not hold is left out; a change of a work item it does not hold fails with
  R5's "work item #<n> was not found (HTTP 404)".
- **The `providers` domain is not listed as started in the replay** (2026-12-18): its fixtures of later slices
  (`runEstimate`, `transitionDates`, `proxyEnvironment`) would fail the test; the replay of `errorDescription` is
  registered, so it runs anyway, and the domain joins the list with its last slice (`build.md` R9).
- **Pitfall: Ktor's `HttpRequestRetry` retries on 5xx by default**: the connector sets `retryIf { false }` for
  answers, and its own condition for exceptions.
- **Pitfall: an engine's connect time-out fires before the 20 s one** (CIO has its own): its exception is a time-out
  too, neither retried nor described as "connect", so a silent host never takes 4 attempts.

- **The owner's answers to the questions of this slice** (owner, 2026-12-18: every recommendation taken). The
  questions were recorded while writing the slice, each keeping the smallest option until answered:
  1. *Milestones in one page of 100*: the reference reads one page of the tracker's default size, 20 on GitLab, and
     loses the others without a word. Answer: keep one page of 100 with the error above, and follow pages the day a
     project has more.
  2. *Writes are never retried* (R7), where the reference retries a write whose connection failed. Answer: keep; the
     caller reports the failure, and the user or the next run tries again.
  3. *The one-off maintenance scripts, PRV-14*. Answer: dropped at cutover (#28), and recorded in the inventory's
     decisions; the default-priority pass hard-codes an instance's milestones, and the project reassignment fixed a
     one-time migration.
  4. *The proxy for acceptance step A4 of `skeleton.md`*: with PRV-11 deferred to the settings slice, A4 on a network
     that needs a proxy for the application waits for that slice. Answer: wait; reading the standard proxy variables
     into the application's engine is a few lines if A4 is needed sooner.

### Open questions

None.

### Impacts on existing specs (applied)

Applied on 2026-12-18 (#66), with the implementation:

- **`skeleton.md`**: R1 to R5 marked "(moved to `providers.md` R1 to R5 on 2026-12-18)", their success criteria,
  business rules on reading GitLab and design entry for `providers` pointing here; R20 no longer names
  `GitLabTrackerTest.kt::readsAllPagesSortedByNumber`; A4 waits for the settings slice for a proxy; the pitfall on CIO
  and the proxy names the settings slice; the decision on the synthetic tracker names the field the connector ignores.
- **`guards.md`**: the delivery-tracker parts of § Out of scope (GRD-01, GRD-02, GRD-07, GRD-08, GRD-12, GRD-15, the
  message of GRD-17) point to this spec; the attachment pattern of the delivery tracker is the GitLab connector's
  declaration; question 7 is answered by R14.
- **`build.md`** R9: a domain rewritten over several slices joins the list of started domains with its last slice.
- **`docs/inventory/providers.md`**: its front line names this spec.
