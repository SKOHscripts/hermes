# Connectors

_Role: what HERMES reads from a delivery tracker and the writes it sends there, behind the tracker abstraction of
`core`, decided by the tracker's capabilities, every description write guarded and every request locked by role: the
GitLab connector, the GitHub connector and an in-memory test connector; and what HERMES reads from a request tracker,
behind its own abstraction: the Redmine connector, an in-memory test connector and a synthetic Redmine.
The rest of the domain (the section written in a request, the cache, the sync and its history) is in the specs that
§ Out of scope names. Files covered: `core/src/commonMain/kotlin/com/skohscripts/hermes/core/DeliveryTracker.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/WorkItem.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/gitlab/GitLabTracker.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/github/GitHubTracker.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/Connectors.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/Json.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/FakeGitHub.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/InMemoryTracker.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/RequestTracker.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/Http.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/redmine/RedmineTracker.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/redmine/RedmineProject.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/redmine/RedmineApi.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/FakeRedmine.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/InMemoryRequestTracker.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Advice.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Network.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ShadowCommand.kt`. Tests: `GitLabTrackerTest.kt`,
`GitHubTrackerTest.kt`, `TrackerContractTest.kt`, `RedmineTrackerTest.kt`, `RedmineProjectTest.kt`, `RequestTrackerContractTest.kt`,
`FakeRedmineTest.kt`, `NetworkTest.kt`, `ShadowCommandTest.kt`, `WallETest.kt`, and the replay of
`conformance/fixtures/providers/errorDescription.json` in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18, for the delivery-tracker connector (#66), and on 2026-12-19 for the reads of the
request-tracker connector (#91) and the comments of a work item (#120), on 2026-12-23 for the hierarchy and the last
comments of a project (#176), on 2026-12-24 for the command of the shadow run (#214), on 2026-12-26 for the reads of the
GitHub connector (#46), on 2026-12-27 for its writes (#264) and for what is left of the limit of a tracker (#238), on
2026-12-30 for the work items of a Redmine project (R58 to R62, #461), which no real Redmine has answered yet; the
rest of the domain is in the specs that § Out of scope names, and acceptance step A1, the shadow run, was replaced on
2026-12-26 by a comparison of both versions on a copy of the data (#28). Tickets: #66, #46, #264, #238, #461.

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

The requests of the stakeholders live in another tracker, which HERMES only reads in this slice (#91): the links
between requests and work items, their sync and the links dashboard all start from a request read by its ID, and from
the leaves of its tree of sub-requests. That tracker gets its own abstraction, a request tracker, with the Redmine
connector behind it, the same rules for time-outs, retries and errors, and a key that goes nowhere but to the
configured address.

### Users and roles

- **The later slices** (sync, dependency engine and WALL-E, backlog, forecast): the connector's callers. They give the
  managed regions and the backup function, and say, for an interactive request, the current role's capabilities. The
  links and their sync are the callers of the request-tracker connector.
- **Team members** who write in the tracker: their descriptions are protected by the guards, and nothing they made is
  ever deleted.
- **Roles** of the application (settings slice): a write needs the capability `workItems.write` or `project.manage`.
- **The owner** runs the shadow run (A1) against the reference tracker.

### Requirements

#### Reading

- **R1.** When HERMES reads the work items of a project, it gets every work item of the project, open and closed, by
  following the tracker's pages until the last one; two items with the same number keep the one read last, and the list
  is sorted by number, ascending. Each work item has its number, title, state ("open" or "closed") and web address, and
  also its description, labels, milestone title and milestone due date, assignees' usernames, with the displayed name of
  each when the tracker gives one, author's username,
  creation, update and closing dates, due date, weight, number of comments and the ID of its project (which its links
  name, `dependencies.md` R17); a field the tracker leaves out is empty (no description, no label, no assignee, no
  comment) or absent (the others) (PRV-01, reads of work items; GRD-08: the weight is read). HERMES neither asks for the
  e-mail address of a person nor reads one that comes with an answer: a displayed name that holds "@" is left out
  (`product.md` R32).
- **R2.** When a read is paginated, it asks for 100 entries per page and follows only the tracker's next-page header;
  it stops with an error, rather than return a truncated list or loop, when the tracker still names a next page at the
  bound, or names a next page that is not greater than the current one. The bounds are 100 pages of work items
  (10,000), 10 pages of labels (1,000) and 20 pages of each history of a work item (2,000 events) and of its comments
  (2,000); milestones and members are read in one page of 100 (PRV-15).
- **R3.** Every request carries the token in the `PRIVATE-TOKEN` header and goes only to the configured API address. The
  connector asks for the token at each request, so that one given while the application runs serves (`settings.md` R9).
  When the tracker answers with a redirection (3xx), the request fails with an error naming the target address, and
  the token is not sent to it.
- **R4.** When a later slice needs to change a tracker, the connector offers only the writes of R10, R11, R25, R26
  and R27, the query of R28 being a read: no operation deletes a work item, changes or deletes a comment, or writes the weight, removing a link
  leaves both work items as they are, and deleting a label leaves every work item, without it; the one comment it can add is the reminder of WALL-E (R26), which the
  application never sends (GRD-01, GRD-08, GRD-12).
- **R5.** When a request fails, the error is one of these, and its message never contains the token:

  | Case | Message |
  |---|---|
  | Connection refused, DNS failure, TLS failure or no answer within 20 s, after the retries of R7 | "cannot reach <host>: <cause>", the cause being "no machine has this name", "its certificate is not trusted on this machine", "its certificate is out of date or made for another name", "it did not answer in time" or, for anything else, "the connection failed"; when a proxy leads to the tracker (R30), "cannot reach <host> through the proxy <host>:<port> (<variable>): <cause>" |
  | No token was given to HERMES (`skeleton.md` R8): nothing is sent | "the tracker has no token, give it on the page "Settings"" |
  | A token was stored since the application started, and serves once it restarts (`settings.md` R9): nothing is sent | "the token is stored, restart HERMES to use it" |
  | The token was given for another address than that of the tracker (`settings.md` R17): nothing is sent | "the token was given for another address, give it again on the page "Settings"" |
  | The token holds a control character, such as a line break, that the header of a request cannot carry: nothing is sent | "the token holds a line break or another character that a request cannot carry, copy it again" |
  | HTTP 401 | "the token was refused (HTTP 401)" |
  | HTTP 403 | "access to <project> is denied (HTTP 403)" |
  | HTTP 404 to a request about one work item (R8, R10, R11) | "work item #<n> was not found (HTTP 404)" |
  | HTTP 404 to any other request | "project <project> was not found (HTTP 404)" |
  | HTTP 3xx | "unexpected redirection to <location>" |
  | HTTP 429 | "the tracker's limit of requests is reached: ", then the end that R35 gives, from the `Retry-After` header |
  | Any other HTTP status outside 200 to 299 | "the tracker answered HTTP <status>" |
  | A body that starts with "<", a web page: the sign-in page of a proxy or of a public network, for example | "unexpected answer from the tracker: a web page" |
  | A body that does not decode: not the expected JSON, a required field missing | "unexpected answer from the tracker: it cannot be read" |
  | A body that decodes and does not say what HERMES needs, such as a work item state other than "opened" or "closed" | "unexpected answer from the tracker: <what is wrong>" |
  | R2 | "more than <bound>: not supported by this version", the bound being "10,000 work items", "1,000 labels", "100 milestones", "100 members", "2,000 label events of work item #<n>", "2,000 milestone events of work item #<n>" or "2,000 comments of work item #<n>"; or "unexpected answer from the tracker: page <n> follows page <m>" |

  No message holds the words of the HTTP engine nor those of the decoder, which name classes: no page shows them. When a
  request fails before any answer, or gets one that does not decode, the standard error has them on a line of their
  own, "tracker: cannot reach <host>: <words>" or "tracker: unexpected answer from the tracker: <first line of the
  words>", which starts with "wall-e: " in place of "tracker: " for WALL-E.
- **R6.** When a request fails with an HTTP status or before any answer, the error also carries its description, which
  the history and the per-request badge of later slices show: for an HTTP status, the status, the URL, and the body
  with its surrounding whitespace removed and each line break replaced by a space, cut at 300 characters followed by
  "…" when longer; for a failure before any answer, its kind ("timeout" for the 20 s time-out or the engine's own
  connect or socket time-out, "connect" otherwise),
  the URL, the detail (the HTTP engine's message), and a certificate hint, set when the detail contains "CERTIFICATE",
  "SSL" or "PKIX", the word of Java, in any case (PRV-17).
- **R7.** When a read fails before any answer, other than by a time-out (R6), the connector tries it again, up to 3 more
  times by default (a parameter of the connector, 0 or more), waiting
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
- **R48.** When the answer to a request says what is left of the tracker's limit of requests, whether the request
  succeeded or not, the connector keeps it until another answer says it: the limit, how many requests are left of it,
  and when the tracker counts again from nothing, which it finds from the `Date` of the answer as R35 says. An answer
  that lacks one of the three changes nothing, and a tracker that never says them has no known limit. HERMES uses it to
  leave requests to the other tools of the person (`storage.md` R32, `machine-learning.md` R57).

  | Tracker | The limit | What is left | The end |
  |---|---|---|---|
  | GitHub, in the answers to its queries: its writes have another limit (R42) | `x-ratelimit-limit` | `x-ratelimit-remaining` | `x-ratelimit-reset` |
  | GitLab, in the answers of its own address (R29) | `RateLimit-Observed` and `RateLimit-Remaining` added up | `RateLimit-Remaining` | `RateLimit-Reset` |

#### Capabilities

- **R9.** When a caller asks a connector what it supports, it gets its capabilities, among "description writes",
  "labels", "milestones", "start dates", "assignees", "links", "related links", "history", "comments", "hierarchy",
  "attachments", "moved items", "link writes" and "writes"; reading work items, one by one or all of them, needs none; reading a file needs
  "attachments" (R29); any write needs "writes" too, which a tracker that HERMES only reads does not offer
  (`product.md` R7), or "link writes" alone where HERMES writes only links and descriptions (R62). The GitLab connector declares all fourteen. When a caller asks for an operation whose capability the
  connector does not declare, the connector fails with "the tracker does not support <capability>" before it reads or
  writes anything: reading labels or a label history, or a change that adds or removes labels, needs "labels"; reading
  milestones or a milestone history, or a change of milestone, needs "milestones" (a history needs "history" too), and
  giving one a start date needs "start dates"; reading members or a change of assignees needs "assignees"; reading,
  adding or removing links needs "links", and adding a link "relates to" needs "related links", which a caller also asks
  for before it removes one; reading or adding comments needs "comments"; a change of description needs "description
  writes"; closing or reopening a work item needs "writes" alone
  ([decision 0005](../decisions/0005-provider-capabilities.md)).

#### Writing

- **R10.** When HERMES changes a work item, the connector sends one request holding only the parts the change gives:
  the new description; the labels to add and the labels to remove, the work item's other labels staying; the milestone,
  by its ID, 0 removing it; the assignees, by their IDs, the list replacing the current one and an empty list removing
  them all; and its closing or its reopening, which leaves every other part as it is (`backlog.md` R22). It answers
  with the work item as the tracker returns it (R1's fields), so that the closing date is the tracker's. A change has no
  weight (PRV-01, writes of description, labels, milestone and assignee).
- **R11.** When HERMES links two work items of the project, the connector sends the link with its type ("relates to",
  "blocks" or "is blocked by"); when HERMES removes a link, it names the link by its ID and only the link goes (PRV-01,
  writes of links; GRD-01). When it links one to a work item of another project of the same address (`product.md` R24),
  the connector sends the link from its own project, with the name of the other one: "is blocked by" or "relates to". It
  writes under the address of its own project only.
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
  request's method and path, the capabilities a write to the delivery tracker requires (`workItems.write` or
  `project.manage`), and the current role's capabilities, which the caller sets for the length of an interactive
  request and which are absent anywhere else (start-up, WALL-E, tests, batch runs). A refused request is not sent and
  fails with "the current role may not write to the tracker: it has none of the capabilities project.manage,
  workItems.write. The personal token does not change this: the role is at fault." The GitLab connector declares
  one read-only path, `/api/graphql`, the query endpoint, where it sends queries only (R28): every other request it
  sends with a method other than GET, HEAD or OPTIONS is a write for the lock (GRD-09, GRD-17). While the dry run of
  the application is on, a write does not reach the connector, whichever it is: the lock of `dry-run.md` R1 stands in
  front of it.
- **R15.** When the connector is built with a plan, for the shadow run (A1), it reads, re-reads, guards and asks the
  lock as it otherwise would, but records each write in the plan instead of sending it, as its method, its path
  without host, and its JSON body; it takes no backup, as nothing is rewritten, and a change answers with the work
  item as read live. Nothing but reads reaches the tracker.
- **R33.** When the owner runs `hermes shadow <file> [--profile PATH]`, for the shadow run (A1), HERMES reads every
  work item of the profile's project and plans one change for each, in the order of their numbers, with the GitLab
  connector built with a plan (R15) and the profile's managed regions. The change is the steering block of the
  description replaced, or appended (`guards.md` R7), by the profile's markers around the line "Shadow run: a
  neutral block in place of the steering block.", the label "hermes-shadow-added" added and the label
  "hermes-shadow-removed" removed. HERMES writes to `<file>`, which only its owner can read, a JSON object:
  `format`, 1, and `items`, one record per work item with its `number`, `live`, the SHA-256 in hexadecimal of the
  description the change was planned from, its `verdict`, "written" or "refused", `problems`, the kinds of a refusal
  in the order of `guards.md` R5 ("erased", "lostAttachments", "lostLines"), and `writes`, the writes planned for it
  (`method`, `path` without host, `body`). It prints "shadow run: <n> work item(s), <w> written, <r> refused;
  nothing was sent to the tracker" and the path of the file. While it runs, it says on the error output that it
  reads the work items, open and closed, then "shadow run: <n> work item(s) to plan; nothing is sent to the
  tracker", then "shadow run: <done> / <n> work item(s)" every 50 work items: it reads each one again, and a large
  project takes minutes. It sends no write, whatever the dry run and the role,
  and reads neither the store nor the lock of a running HERMES. Exit code 0 when the file is written; else 2, with
  the reason and no file: an unknown option or no file named, a profile that cannot be read or that names no managed
  region, no token, or one that was given for another address (`settings.md` R17), a way to the tracker refused (R30), a
  tracker that fails to answer, or a file that cannot be written.

- **R25.** When HERMES creates a milestone, the connector sends its title and, when they are not empty, its start
  date, its due date and its description; when HERMES changes a milestone, named by its ID, the connector sends one
  request holding only the parts the change gives: the title, the start date, the due date and the description, an
  empty one clearing it, and its closing or its reopening. Both answer with the milestone as the tracker returns
  it, and a change of a milestone the tracker does not have fails with "milestone <id> was not found (HTTP 404)".
  The in-memory connector does the same on its own milestones, a new one taking the ID after the highest, and the
  work items that carry a changed milestone follow its title and its due date. With a plan (R15), both writes are
  recorded instead of sent: a creation answers the milestone it would send, with the ID 0, and a change the
  milestone as read (BKL-06, BKL-31, BKL-32).
- **R27.** When HERMES creates a label, the connector sends its name and its colour, `#rrggbb`, and answers the
  label as the tracker returns it; when HERMES renames a label, named by its name, the connector sends the new
  name, and when it deletes one, the connector asks the tracker to delete it: the tracker itself gives the new
  name to the work items that bore the label, or takes the label from them, and no work item is deleted. A label
  the tracker does not have fails with "label <name> was not found (HTTP 404)"; a name the tracker refuses, as one
  already taken, fails with its status (R5). The three are writes for the role lock (R14); with a plan (R15) they
  are recorded instead of sent, a creation answering the label it would send, with the ID 0. The in-memory
  connector, which has no labels (R16), refuses the three with "the tracker does not support labels" (BKL-07).
- **R28.** When HERMES reads the family of a work item, the connector asks the tracker's query endpoint, in one
  request, for the work item of that number, its comments, and its child work items with theirs, 100 children at
  most. It answers the work item and each child with its number, title, description, empty when there is none,
  whether it is closed, and the comments people wrote, in order of arrival, those of the first 100 discussions:
  each with its author's name, else username, else empty, its text and its time; a comment the tracker wrote
  itself is left out. More than 100 children fail with "more than 100 children of work item #<n>: not supported by
  this version"; no work item of that number, with "work item #<n> was not found (HTTP 404)"; an answer that
  carries errors, with "unexpected answer from the tracker: the query endpoint answered: <first error>". The
  request is a read: it passes the role lock on its path (R14), it is sent even with a plan (R15), and the
  connector refuses, before sending, a document that is not a query. The in-memory connector, which has no
  hierarchy, refuses with "the tracker does not support hierarchy" (PRV-13).
- **R31.** When HERMES reads the hierarchy of the project, the connector asks the tracker's query endpoint for every
  work item of the project, by pages of 100, and answers each with its number, its title, whether it is closed, its
  web address and the number of its parent (PRV-21). The list holds the work items that the read of R1 leaves out,
  the tasks. A parent is answered only when it is a work item of the project: when the web address of the parent
  and that of the item differ before their "/-/", the parent belongs to another project or to a group, where its
  number says nothing, and the item is answered without parent; when either address is missing, the parent is kept.
  A node whose number is not a number is left out. More than 100 pages fail with "more than 10,000 work items: not
  supported by this version"; an answer that carries errors fails as in R28; a project that the endpoint does not
  know answers an empty list. Each request is a read, as in R28. The in-memory connector refuses with "the tracker
  does not support hierarchy".
- **R32.** When HERMES reads the recent comments of the project, the connector asks the query endpoint for every issue
  of the project with its 20 last notes, by pages of 100, and answers, for each issue, the comments people wrote among
  them, oldest first and those of equal times as the tracker lists them, each with its author's name, else username,
  else empty, its text and its time, and the time these notes start at: the earliest time among the 20, or none when the
  issue has fewer notes, which are then all its notes (`machine-learning.md` R39). A note the tracker wrote itself is
  left out. The last comment of a work item (PRV-21) is the last of these: the one with the latest time, the one listed
  last among equal times; a work item whose 20 last notes are all the tracker's has none. The bounds, the errors and the
  nature of the request are those of R31. The in-memory connector refuses with "the tracker does not support comments".
- **R50.** When HERMES reads the native links of the project (`product.md` R18), the connector answers, for each work item
  that has some, its parent, the work items that block it and those that it blocks, each with its web address, its title
  and whether it is closed, whatever the project that holds them. It asks for them in one query by pages of 100 work
  items: a GitLab, for the parent and the links of each, with the word of their kind; a GitHub, for `parent`, `blockedBy`
  and `blocking`. A GitLab gives the links "relates to" too, in the same answer; a GitHub is not asked for them. An end that the answer leaves empty, as GitHub does for an issue that
  the token may not see, is a link without address, title nor state; GitLab does not list such a link. More than 100
  links of a work item fail with "more than 100 links of work item #<n>: not supported by this version". The bounds, the
  errors and the nature of the request are those of R31. The in-memory connector refuses with "the tracker does not
  support links".
- **R54.** When HERMES reads the work items that moved (`product.md` R11), the connector of a GitLab answers, by number,
  the web address of the work item that each one became: one query of its own by pages of 100 issues, for `movedTo`, so
  that a tracker that does not know the field refuses this read alone. A work item that did not move, or whose
  destination the token may not see, is not in the answer. The bounds, the errors and the nature of the request are
  those of R31. The connectors of GitHub and in memory do not declare "moved items" and refuse with "the tracker does
  not support moved items": an issue transferred on GitHub leaves its repository, and the next reading of the work items
  no longer has it.
- **R29.** When HERMES reads a file by its web address, an image of a release note, the connector asks for it with
  GET and answers its bytes. It sends the token only when the address has the scheme, the host and the port of the
  tracker's API address: any other address is asked without it (R3). An answer outside 2xx fails as in R5, a
  redirection included, which is not followed; at an address that got no token, 401 and 403 fail with "the tracker
  answered HTTP <status>", as they say nothing of the token. The in-memory connector refuses with "the tracker
  does not support attachments" (REL-05, REL-23).
- **R26.** When WALL-E's reminders read the comments of a work item (`ci-robot.md` R14), the connector answers each
  comment with its text, empty when the tracker gives none, and whether the tracker wrote it itself, as it does to
  record a change of label or of state; it reads every page (R2), in the order the tracker gives. When they add a
  comment (`ci-robot.md` R16), the connector sends its text in one request, locked as any write (R14), and answers
  nothing; with a plan (R15) the comment is recorded instead of sent. A work item the tracker does not have fails
  with "work item #<n> was not found (HTTP 404)" (R5). Nothing else writes a comment: the application never calls
  it (GRD-12).

#### The in-memory connector

- **R16.** HERMES has an in-memory delivery-tracker connector, seeded with work items, milestones and members, whose
  capabilities differ from GitLab's: writes, description writes, milestones, start dates and assignees, without labels,
  links, related links, history, comments, hierarchy or attachments. It follows R1 (order and duplicates), R8 (one work
  item, milestones, members), R9, R10 for what it supports, and R12 to R14, and the same abstraction tests run on it and
  on the connectors of GitLab and GitHub (plan, Phase 5; PRV-13: the in-memory connector of its genericity note).

#### The GitHub connector (reads)

- **R34.** When the provider of the delivery tracker is "github", HERMES reads the issues of one repository, written
  `owner/repository` in the profile, open and closed, through the query endpoint of GitHub, 100 at a time, up to 10,000.
  It gives each one the fields of R1, except the due date and the weight, which GitHub does not have, and sorts them by
  number. An issue closed as "not planned" or as a duplicate is closed without being done (`product.md` R12). The due
  date of a milestone is its day. A pull request is not a work item: it is neither listed nor read by its number. In a
  text, only the link to an issue of the repository names a work item; for the mentions of the learning base
  (`machine-learning.md` R40), so does the link to an issue of a repository the base follows. A project that is not
  written `owner/repository` makes the profile refused: "deliveryTracker.project: a GitHub project is written
  owner/repository".
- **R35.** Every request of the GitHub connector is a query, sent with the token to the query endpoint of the configured
  address and nowhere else, and tried again as a read (R7); a redirection is an error, as in R3. Its failures are those
  of R5, whether GitHub says them by its status or in its answer: a repository that the token does not show is "project
  <project> was not found (HTTP 404)", an issue that does not exist, or that is a pull request, "work item #<n> was not
  found (HTTP 404)". When the limit of requests is reached, the error is "the tracker's limit of requests is reached: it
  answers again in <n> min", the minutes being rounded up, 1 at least, or "the tracker's limit of requests is reached:
  try again later" when GitHub does not say when; GitHub counts the end of its limit on its own clock, so HERMES counts
  those minutes from the `Date` of the same answer, whatever the clock of this machine says. What the token may not see
  around a work item, such as a linked issue of a private repository, is left out, and the rest is kept; a list of the
  repository that is not whole fails instead, with "access to <project> is denied (HTTP 403)" when GitHub says so, as a
  refresh would take what it hides for deleted.
- **R36.** When HERMES reads the labels, the milestones, the members, the links or the histories, the GitHub connector
  answers as R8 says, within the bounds of R2, with these differences: the members are the users to whom an issue may be
  assigned; a label and an event of a history have no number, and their ID is 0; a milestone's ID is its number in the
  repository, and it has no start date; a link's ID is GitHub's own identifier of the linked issue, and a work item has
  at most 100 links of each type.
- **R37.** When HERMES reads the hierarchy, the recent comments, the comments or the family of a work item, the GitHub
  connector answers as R31, R32, R26 and R28 say: a sub-issue stands under its parent when both are in the repository,
  and a parent or a sub-issue of another repository is left out. GitHub writes no comment itself to record a change; a
  comment that a bot wrote is not one that a person wrote.
- **R38.** (replaced by R41 on 2026-12-27: the GitHub connector wrote nothing until then)
- **R39.** When the profile names another delivery tracker than GitLab, WALL-E and `hermes shadow`, which only know
  GitLab, start nothing, say "the tracker of the profile is <provider>: this command knows GitLab only", and exit 2: no
  token and no request leaves for the tracker. For `hermes shadow` this is final; for WALL-E it holds until it runs in
  the scheduled jobs of GitHub (§ Out of scope). When the profile lists several delivery trackers, WALL-E says it of that
  of its pipeline (`ci-robot.md` R18), "the tracker <name> of the profile is <provider>: this command knows GitLab only".

- **R55.** When HERMES reads the history of several work items at once (`storage.md` R35), the connector of a GitHub
  asks one query for 50 of them at most, each named by an alias on `issue(number:)`, with their two lists of events (R8),
  100 of each at most, and, when asked, their first 100 comments, which are those of R36 without the sub-issues. A work
  item with more than 100 events of a kind gets the rest by the pages of R8, within the same bound of 2,000: it gives
  the events that R8 gives, in the same order. By the formula of GitHub, such a query names 15,000 nodes of the 500,000
  allowed and costs 1 to 2 points of the hourly limit (measured on 2026-12-28: § Non-functional requirements). The
  connectors of GitLab and in memory give nothing this way.
- **R56.** When GitHub refuses such a query as too heavy (no answer in time, HTTP 502 or 504, or an error in its answer
  other than a work item that is missing or forbidden and than the limit of requests), the connector asks for half as
  many, down to one, and keeps that number until HERMES stops. When a query for one work item is refused so too, the
  size is not the cause (an outage, say): it asks nothing more in this call, leaves what is left to be read alone, and
  asks for 50 again at the next one. The limit of requests is the error of R35, as for any
  query.
- **R57.** When GitHub does not give a work item of such a query whole (one that it refuses or no longer has, a list
  with an empty place, more than 2,000 events, or one that is refused at a later page), the connector leaves it out of
  its answer and gives the others: GitHub answers data and errors together. `storage.md` R35 then reads it alone.

#### The GitHub connector (writes)

- **R41.** The GitHub connector offers the writes of R4 and declares every capability of R9 but four: "related links",
  as GitHub gives its links "relates to" to read (R36) and takes them by no request of R42; "start dates", as its
  milestones have none; and "attachments", as the addresses of its files are those of the site (§ Out of scope); and "moved items" (R54). The
  callers do without them: no link "relates to" is added, nor removed to make room for a blocker, since GitHub holds
  both (`links.md` R13, `dependencies.md` R17, `backlog.md` R14), and the form of a milestone has no start date
  (`backlog.md` R15); an empty one asks for nothing. Whether a repository is written to at all is its access, "read"
  unless the profile says otherwise (`product.md` R1, R7).
- **R42.** When the GitHub connector writes, it sends one request to GitHub's REST address, always under `<API
  address>/repos/<owner>/<repository>/`: the address alone tells which repository is written to. The query endpoint
  receives queries only (R35), and never a mutation, which names no repository. A write carries the token as a query
  does, goes to no other address, is never sent twice (R7), and fails with the errors of R35, HTTP 404 being the missing
  work item, milestone or label of R5, R25 and R27. The role write lock is asked before each one (R14): no address of
  the connector is a read-only path, so every request that is not a query is a write for it.
- **R43.** When HERMES changes a work item of GitHub, the connector first reads the issue live, whatever the change: a
  pull request, which the same address would change, is "work item #<n> was not found (HTTP 404)". It guards a new
  description against that live text and backs it up, as R12 and R13 say. It then sends one request with the parts that
  the change gives (R10): the labels as a whole list, the live ones without those removed and with those added, as
  GitHub takes no other; the milestone by its number; the assignees by their usernames, an ID that none of the members
  has (R36) sending nothing. The work item answered is the live one with what GitHub's answer says, without another
  read. GitHub leaves the labels, the milestone or the assignees as they were, without a word, when the token may not
  set them: the change then fails with "unexpected answer from the tracker: GitHub did not set the <parts> of work item
  #<n>, which the token may not do", the parts being those of "labels", "milestone" and "assignees" that its answer
  lacks.
- **R44.** When HERMES links two work items of GitHub, the connector reads GitHub's own identifier of the one that
  blocks, and asks for the link from the one that is blocked, whichever side HERMES names. When it removes a link, it is
  the one by which the work item is blocked: the ID of a link names the other issue (R36) and not the type, and HERMES
  removes no other type of link there. The one that blocks may be in another repository (R11): its identifier is read there, and
  the link is still asked under the repository of the connector. The due date of a milestone is sent as noon of that day in UTC, which GitHub
  gives back as the same day; a label is sent with its colour without "#". The rest is as in R25 to R27.
- **R45.** When GitHub answers a write with its limit of requests (R35), the connector sends no other write until the
  end that GitHub gave, one minute when it gave none: each one fails at once, before the read it needs, with the same
  error and the time that is left. A run of many writes would otherwise go on asking while it is refused, for which
  GitHub may ban a token.

#### The request tracker

- **R17.** When HERMES reads a request, by its ID, the request-tracker connector answers with its ID, its subject, its
  status (the name of the status), its batch (the name of its project in the request tracker), its target version (the
  name of the version), its closing date and its last-update date as the tracker writes them, its description, and its
  custom fields, each a name and a value as text, the values of a field that holds several joined by ", ". What the
  tracker leaves out is empty (subject, status, batch, description, the value of a custom field) or absent (the target
  version, the two dates); a custom field without a name is left out, and of two fields with the same name the last
  one is kept (PRV-02; the reads of LNK-04).
- **R18.** When HERMES reads the sub-requests of a request, the connector answers with the IDs of the leaves of its
  tree, depth first, in the tracker's order: it reads the request with its children, then each child the same way; a
  request without children is a leaf, and a request five levels below the first is a leaf that is not read. The first
  request is never in the answer: a request without sub-requests has none. A child without an ID is left out (the read
  of LNK-12).
- **R19.** Every request the Redmine connector sends is a `GET`, or the `PUT` of R40, carries the key in the
  `X-Redmine-API-Key` header and goes only to the configured address. The connector asks for the key at each request, as
  R3 says of the token. When the tracker answers with a redirection (3xx), the request fails with an error naming the
  target address, and the key is not sent to it.
- **R20.** When a read of the request tracker fails, the error is one of these, its message never contains the key,
  it carries the description of R6, and the read was tried again as R7 says, every attempt giving up after 20 s
  (PRV-16 and PRV-17, for the request tracker):

  | Case | Message |
  |---|---|
  | The key was cleared since the application started (`settings.md` R9): nothing is sent | "the tracker has no token, give it on the page "Settings"" |
  | The key was given for another address than that of the tracker (`settings.md` R17): nothing is sent | "the token was given for another address, give it again on the page "Settings"" |
  | Connection refused, DNS failure, TLS failure or no answer within 20 s, after the retries of R7 | "cannot reach <host>: <cause>", or "cannot reach <host> through the proxy <host>:<port> (<variable>): <cause>", as in R5 |
  | The key holds a control character that the header of a request cannot carry: nothing is sent, and there is nothing to describe | "the token holds a line break or another character that a request cannot carry, copy it again" |
  | HTTP 401 | "the token was refused (HTTP 401)" |
  | HTTP 403 | "access to request #<id> is denied (HTTP 403)" |
  | HTTP 404 | "request #<id> was not found (HTTP 404)" |
  | HTTP 3xx | "unexpected redirection to <location>" |
  | Any other HTTP status outside 200 to 299 | "the tracker answered HTTP <status>" |
  | A body that starts with "<", a web page | "unexpected answer from the tracker: a web page" |
  | A body that is not JSON | "unexpected answer from the tracker: it cannot be read" |
  | No `issue` object, or a request without a numeric ID | "unexpected answer from the tracker: <what is wrong>" |

  The ID named is the one of the request being read, a sub-request included. The words of the HTTP engine and of the
  decoder are told as in R5.
- **R21.** When a caller asks a request-tracker connector what it supports, it gets its capabilities, among
  "sub-requests" and "description writes"; reading a request needs none. The Redmine connector declares the first, and
  the second when it is given what R40 needs. When a caller asks for the sub-requests of a connector that does not
  declare it, the connector fails with "the tracker does not support sub-requests" before it reads anything, and for a
  description with "the tracker does not support description writes"
  ([decision 0005](../decisions/0005-provider-capabilities.md)).
- **R22.** HERMES has an in-memory request-tracker connector, seeded with requests, that declares no capability: it
  follows R17 for the requests it holds, answers "request #<id> was not found (HTTP 404)" for another, and R21. The
  same abstraction tests run on it and on the Redmine connector.
- **R23.** HERMES has a synthetic Redmine for the tests and the demo: a handler that answers the requests of R17, R18
  and R40 the way Redmine does, over invented requests and their trees, only to its key. It answers 401 to another key
  or none, 404 to a request it does not hold and to any other path but those of the test of a tracker (`settings.md`
  R20): the number of its requests, and a project, known by the name of its batch. A `PUT` of the description alone answers 204 without
  a body and moves the time of the last update; any other content answers 422, and any other method 405; each is counted
  as a write attempt. A request's children are in its answer only when the read asks for them and it has some;
  a test can make it fail as the synthetic GitLab does (`skeleton.md` R18: a status, a body, a redirection) (PRV-13,
  the request tracker's side).
- **R24.** When a profile has a `requestTracker` object, HERMES validates it with the rest of the profile (`skeleton.md`
  R6): its `provider`, "redmine", and its `apiUrl`, the address of the tracker, whose trailing "/" is removed; and its
  optional `followedFields`, the names of the custom fields that the sync of the links keeps (`links.md` R8),
  `solvableStatuses`, at least one status, `versionLabelPrefix` and `relatedLinks`, which steer what that sync writes
  (`links.md` R11 to R13), and `steeringSection`, the section it writes in a request (`links.md` R27), with its two
  `markers` and its `finishedStatuses`, at least one. Any other key is refused, a key or a token first of all. A profile
  without the object is valid: it has no request tracker.
- **R40.** When HERMES changes the description of a request, the only thing it ever writes there (GRD-01), the connector
  reads the request again and gives its description, as it is now, to the caller, which answers the new text, or
  nothing: nothing is sent then. Otherwise the description guard compares the two (`guards.md` R4), with the attachment
  references that the connector declares, and refuses as in R12; the description before is handed to the backup of the
  caller, which the store keeps under the address of the tracker and no project (GRD-14, `storage.md` R5), and a backup
  that fails never blocks the write (GRD-15); then one `PUT` sends the description alone. It is not tried again (R7).
  The role of the interactive request must have "project.manage" (R14, `guards.md` R11), or nothing is read, saved or
  sent. The errors are those of R20.

#### The Redmine connector (work items)

- **R58.** When HERMES reads a request tracker whole (`product.md` R77), the Redmine connector gives each issue of the
  project as a work item (R1), through the interface of the delivery trackers:
  - the issues of the projects under it are read with its own, each with the number of its project;
  - an issue is closed when its status is one of those that `GET /issue_statuses.json` says closed. Its closing date is
    given only then: Redmine keeps it once the issue is opened again;
  - its status, its priority, its tracker and its category are labels: "status:In progress", "priority:High", "type:Bug",
    "category:Paper". The profile names them as any label: in `dependencies.workflowStates`, in `notDelivered` ("status:Rejected")…;
  - its version is its milestone, with the due date of the version, and open unless the version is "closed". The versions of
    the projects under it come with those of the project;
  - its author and its assignee are the names that Redmine shows, as it gives no username there. One that holds "@" is
    replaced by "user <id>";
  - its parent is that of the hierarchy (R31).
  The connector declares the capabilities milestones, history, hierarchy, links, "relates to" links and link writes (R9), and description writes
  when the profile gives it the rules of R12. It does not declare the writes of a work item, whose other fields it never sends (R62): what hides
  without a capability is hidden (decision 0005). Its key and its errors are those of R19 and R20, with "project <name> was not found" and its like
  for what is not one issue.
- **R59.** When HERMES asks for the work items of such a project, the connector gives them page after page, in the order of
  their last change, from a place: the start, or the one that the page before gave. A page holds 100 issues at most, the
  parent of each, how many are left, and the next place, a time and, when many issues have it, a rank. An issue that changes
  while the pages are read comes again at the end, so that nothing is lost; the reader keeps the last one it got. The place
  that the last page gives is one hour before the last change, and what comes from there later is what changed since. An
  answer whose issues are not in that order fails: "unexpected answer from the tracker: the issues of <project> are not in
  the order of their last change". The number of issues of the project is asked apart: an issue deleted in Redmine says nothing.
- **R60.** HERMES sends one request at a time to a Redmine, whatever it reads there. When the Redmine answers 429, or 503
  with a `Retry-After`, the error is the limit of R35 with this time, and whoever reads waits for it. When a page does not
  come within 20 s, the connector asks for half as many issues, down to 10, until HERMES stops.
- **R61.** When HERMES reads the history of an issue (R8), the connector reads its journals, one request for one issue, and
  gives the changes of its status, its priority, its tracker and its version as events. What the issue held at first, which
  no journal says, is an event of the day it was created. A change of its category is not read.
- **R62.** When HERMES reads or writes the links of such a project, the connector uses the **relations** of Redmine:
  - a relation is a link of R50 on both issues, each other end by its web address: "blocks" one that blocks, and any other kind ("relates",
    "duplicates", "precedes"…) one that relates. They come with each page of R59
    (`include=relations`), in the same request; those of one issue come with that issue.
  - adding a link sends one relation, "relates" from the issue asked or "blocks" from the one that blocks. An error of Redmine, such as the 422 of a pair that
    has a relation already, is told with its reason (R20).
  - a change of an issue is refused unless it is that of its **description** alone, which goes through the guard (R13), the copy of R12, then `PUT`
    with this field alone. Nothing else of an issue is ever sent, no link is removed, no issue is created nor closed: "writes" is the capability named by the error (R9).

#### The network of the application

- **R30.** When the application starts on a profile, it reaches each tracker, the delivery tracker and the request
  tracker, by the variables of its environment, those that WALL-E reads too (`ci-robot.md` R7, which follows libcurl):
  - through the proxy given by `https_proxy`, else `HTTPS_PROXY`, for an `https` address, and by `http_proxy` for
    an `http` address, a blank variable being none. A proxy is `http://host:port`, the scheme being optional. No
    proxy is used for a tracker on this machine (`localhost`, `127.0.0.1`, `::1`), nor when its host is one of
    `no_proxy`, else `NO_PROXY`: a list separated by commas, where an entry names a host and its subdomains, a
    leading `.` or `*.` being left out, and `*` every host;
  - verifying the certificate of the tracker against the PEM certificates of the file at the path in
    `SSL_CERT_FILE` when that variable names a file, else against those of
    `/etc/ssl/certs/ca-certificates.crt` when the machine has that file and it holds certificates, else against
    those of its Java runtime. The verification is never switched off.
  When a proxy variable that applies holds anything else, or a user name, or when the file of `SSL_CERT_FILE`
  holds no certificate that can be read, HERMES starts nothing, prints "<variable>: the address of a proxy is
  expected, as http://host:port", "<variable>: a proxy that asks for a user name and a password is not supported"
  or "SSL_CERT_FILE: no certificate can be read from <path>", never the value of a proxy variable, and exits 2.
  Once started it prints "<host of the tracker> is reached through the proxy <host>:<port> (<variable>)." for
  each tracker that has one, and "The certificates of the trackers are those of <path> (SSL_CERT_FILE)." when
  that variable gave them. The demo reaches its synthetic trackers directly (PRV-11).

#### What to do about a failure

- **R46.** When a page says that a refresh (`work-queues.md` R25, `product.md` R8), that of HERMES itself (`storage.md`
  R29) or of a synchronisation (`dependencies.md` R30) included, or a reading of the history (`storage.md` R26) failed,
  it says next, on a line of its own, what happened and the one thing to do, in the language of the profile, by the
  first of these lines that holds. A link follows, to the place that does it: the token, the address or the project on
  the page "Settings", for who may open that place, or the variables in the user pages, § On a company network. The
  standard error and the history of HERMES have the message alone.

  | Failure (R5) | What the page adds | Link |
  |---|---|---|
  | No token was given | "HERMES has no token for the tracker. Give it one." | the token |
  | A token that waits for the next start (`settings.md` R9) | "The token of the delivery tracker is stored, and HERMES uses it once it restarts." | the page "Settings" |
  | A token that was given for another address (`settings.md` R17) | "The token was given for another address, and HERMES sends it nowhere else. Check the address of the tracker, then give the token again." | the token |
  | HTTP 401, or a token that the header of a request cannot carry | "The tracker does not accept this token: it may have expired, or lost a character when it was copied. Give another one." | the token |
  | The certificate is not trusted | "This computer does not know the authority that signed the certificate of <host>. On the network of a company, give the file of that authority in the variable SSL_CERT_FILE, then quit HERMES and start it again." | the variables |
  | The certificate is out of date or made for another name | "<host> shows a certificate that is out of date, or made for another name. Check the address, then the date of this computer." | the address |
  | Any other failure before an answer, through a proxy | "HERMES did not reach the tracker through the proxy <host>:<port>. Check the variable <variable>, then quit HERMES and start it again." | the variables |
  | No machine has this name | "No machine named <host> was found. Check that this computer is on the network, then that the name is right." | the address |
  | No answer in time | "<host> did not answer in time. Try again; if it lasts, check the network of this computer." | none |
  | The connection failed | "<host> refused the connection, or cut it. Check the network of this computer, then the address." | the address |
  | HTTP 429 | "The tracker asks HERMES to wait. Try again later." | none |
  | An HTTP status from 500 | "The tracker has a problem of its own. Try again later." | none |
  | Any other answer, from an address that is that of web pages (R47) | "The address of the tracker is that of its web pages, not of its API. Write <the address of R47> in its place." | the address |
  | HTTP 403 on a tracker whose tokens have scopes, GitLab | "The token may not read this project. Create one with the scope <api> in the tracker, then give it to HERMES." | the token |
  | HTTP 403 on another, GitHub | "The token may not read this project. Create one that may read it in the tracker, then give it to HERMES." | the token |
  | HTTP 404 on the project | "The tracker has no project <project>, or hides it from this token. Write the project as in its web address, such as group/project, or give a token that sees it." | the project |
  | HTTP 3xx | "The tracker sends HERMES elsewhere: its address or the project has changed. Check both." | the address |
  | A web page | "A web page came in place of the answer of the tracker: this network probably asks to sign in. Open a browser, sign in, then try again." | none |
  | Any other status, or an answer that HERMES cannot read | "HERMES does not understand what this address answers. Check that it is that of the API of the tracker." | the address |

  In a product of several trackers, the sentence starts with the name of its tracker. In a profile that lists its
  trackers, the link of an address or of a project leads to its field on the page of this tracker (`settings.md` R10, R22). The test of a
  tracker says the same sentences (`settings.md` R20). The other
  failures have nothing after their message: a work item, a milestone, a label or a request that
  was not found, a bound of R2, what the connector does not support, and what HERMES itself refuses to write.
- **R47.** When the address of the delivery tracker is that of web pages, HERMES knows it from its text alone, asks
  nothing, and gives the address to write in its place (R46, `settings.md` R3). For GitHub, it is
  `https://api.github.com` when the host is `github.com` or `www.github.com`. For GitLab, when the address does not hold
  `/api/`, it is the address followed by `/api/v4`. A path is cut before the group of the project, before `-` or `api`
  and before a page of GitLab's own, such as `dashboard`; what is left is that of a GitLab under a path when it has one
  segment, and is dropped when it has more. Any other address may be that of an API: the one of a GitHub server of one's
  own, or of `github.com` under the provider "gitlab", whose fault is the provider.

### Business rules and data

- **Work item**, the neutral model ([decision 0004](../decisions/0004-domain-glossary.md)): a number, unique in its
  project (≥ 1); a title (any text, possibly empty); a state, open or closed (GitLab's "opened" and "closed"); a web
  address; a description (empty when none); labels (names, in the tracker's order); a milestone title and its due date
  (both absent without a milestone); assignees' and author's usernames; the displayed names of the assignees by
  username, which the cache does not keep with the work item (`storage.md` R34); creation, update and closing dates and a
  due date, as the tracker writes them (ISO 8601), absent when the tracker gives none; a weight (an integer, absent on a
  tracker edition without weights); a number of comments (0 or more).
- **Request**, the neutral model (decision 0004: a request of a stakeholder, in a request tracker; its project there
  is its **batch**): an ID (≥ 1); a subject, a status, a batch and a description, as text, empty when the tracker gives
  none; a target version, absent without one; a closing date and a last-update date, as the tracker writes them (ISO
  8601), absent when it gives none; custom fields, a value as text per name. Redmine names them `subject`, `status`,
  `project`, `description`, `fixed_version`, `closed_on`, `updated_on` and `custom_fields`; a status, a project or a
  version is read by its `name`, or as it stands when the tracker gives a plain text.
- **Sub-requests**: Redmine gives the children of a request under `children` when the read asks `include=children`;
  the connector also reads them under `subtasks`, as the reference does. The depth is 5: the first request is level 0,
  the requests of levels 0 to 4 are read, and a request of level 5 is a leaf as it stands.
- **Request-tracker capabilities** (decision 0005): "sub-requests". The writes come with their slice (§ Out of scope).
- **Capabilities** (decision 0005, the names this slice fixes): "writes", "description writes", "labels", "milestones",
  "assignees", "links", "history", "comments", "hierarchy", "attachments", "moved items". The two capabilities that depend on the
  tracker's edition are not declared, as nothing needs to know them: native "blocks" links have a profile switch (§ Out
  of scope), and for exclusive scoped labels HERMES removes itself what such a tracker would (`dependencies.md` R20,
  R40), so a change gives the same labels with and without them (§ Decisions).
- **Pagination**: `per_page=100`, from page 1, while the next-page header is present and not empty. Work items are
  read oldest first (`order_by=created_at&sort=asc`), so that an item created during the read lands on a later page
  instead of shifting the pages already read.
- **Retries**: 3 by default, 0 or more; the wait before retry k (from 1) is 0.5 s × 2^(k−1).
- **Time-out**: 20 s per attempt, connection included.
- **What a write requires**: the capability `workItems.write` or `project.manage` (at least one); the names are the
  rights of the application (`roles-permissions.md` R1); the fixture `guards/writeLock.json` keeps those of the reference.
- **Managed regions**: the steering markers and the accepted spellings of the blocked-by heading, values of the profile (`guards.md` § Business
  rules), given by the caller when it builds the connector; the profile keys come with the slice that reads them first.
- **Backup**: a function of the caller, given the work item's number in decimal and the previous description; keeping
  the last 20 versions per item is the storage slice's.
- **Current role**: the capabilities of the role of the interactive request being served, carried by the caller's
  coroutine context; no role means no interactive request, and the lock lets writes pass (`guards.md` R11).
- **Plan**: a list of planned writes, each a method, a path without host whose query parameters are sorted, and a JSON
  body or none, the shape of the conformance journal (`conformance.md` § Business rules, "Journal kind").

### Errors and edge cases

- A request whose custom field holds no value, or `null`: an empty value (R17); a value that is a number or a boolean:
  its text.
- A request tree deeper than 5 levels: the requests of the fifth level are answered as leaves, their own children
  unread (R18). A sub-request that cannot be read: the whole read of the tree fails with its error, naming that
  sub-request (R20); the caller isolates the request (a later part of the slice).
- A request tracker that answers 200 with a web page (a sign-in page behind a proxy): "unexpected answer from the
  tracker: a web page" (R20).

- A tracker that does not answer: one attempt, which gives up after 20 s, or sooner when the engine's own connect
  time-out fires; a time-out is not retried. A refused connection: a read is tried up to 4 times in all, with 3.5 s of
  waits (R7).
- A work item with no description, labels, milestone, assignees, dates or weight: empty or absent fields (R1), never an
  error; a missing number, title, state or web address is an error (R5).
- A 2xx status other than 200 to a read (204 with an empty body): the body does not decode, "unexpected answer" (R5).
- A web page that comes with an HTTP status of failure, such as the 502 of a proxy: the row of the status (R5).
- A certificate that WALL-E's engine refuses: it gives one reason for an unknown authority, a date and a name, and R5
  says "its certificate is not trusted on this machine".
- A link of type "blocks" sent to a tracker edition without it: the tracker's refusal, as an error of R5; detecting
  that capability is the dependency engine slice's.
- A change that holds nothing: one request with the body `{}`, as the reference sends.
- A change whose description is refused: the error of R12, and nothing of the change is sent, a closing included; the
  caller isolates the item (GRD-23, a later slice).
- A closing of a work item already closed, or a reopening of an open one: the tracker changes nothing and answers the
  work item as it is (R10).
- A role lacking every required capability: R14, even when the token would allow the write; an empty set of
  capabilities is a role lacking them all; no role at all lets the write pass.
- A write refused by the lock after the guard passed: the backup of R13 was already handed over (the reference's
  order), so the store may hold a copy of a description that was not rewritten; nothing is lost.
- A backup function that throws: ignored (R13); one that is cancelled: the cancellation stops the write.
- Concurrent writes to the same work item: each re-reads and guards on its own (R12); the last one sent wins, as in the
  reference.

- An issue whose status, priority or category was renamed: the label changes for all of them when they are read again, and an
  issue that nothing else changed keeps the old one until the next whole reading (`storage.md` R38).
- A version that several projects share comes once. Two versions of the same name, in the project and under it, are one
  release on the pages, which know a milestone by its title.
- An issue that the key may not see is not in the list: neither its number nor its count says that it is there.

### Non-functional requirements

- **Token**: never in a message, a description of R6, a planned write or a log (R5); only in the `PRIVATE-TOKEN` header
  of requests to the configured address (R3). The key of the request tracker likewise (R19, R20), in its own header,
  and never in a profile (R24).
- **No network in tests**: the tests answer through Ktor's mock engine or the in-memory connector; nothing reaches a
  host.
- **Common code**: `core`, `providers` and the in-memory connector are common Kotlin, compiled for the JVM and
  linuxX64, so native WALL-E has the same connector and the same guards.
- **A first reading of a history on GitHub** (measured on 2026-12-28 on SKOHscripts/Kairos, 136 work items, the record
  of the base on): one request for each list and one for the older comments made 408 requests, 408 points of the
  hourly limit and 236 s; 50 work items a query (R55) made 3 requests, 5 points and 10 s, and kept the same events.
  Extrapolated, not measured: 1,000 work items take 20 queries, about 40 points and a minute; 10,000 take 200 queries,
  about 400 points and 11 minutes of requests, plus the writes of the store (`storage.md` R25).

### Success criteria

- R1: the displayed names of the assignees, and no e-mail address (`GitLabTrackerTest.kt::readsTheNamesOfTheAssignees`,
  `GitHubTrackerTest.kt::readsTheNamesOfTheAssignees`); every page, sorted, duplicates, every field
  (`GitLabTrackerTest.kt::readsAllPagesSortedByNumber`,
  `GitLabTrackerTest.kt::keepsTheLastOfTwoDuplicates`, `GitLabTrackerTest.kt::readsEveryFieldOfAWorkItem`,
  `TrackerContractTest.kt::readsWorkItemsSortedByNumber`).
- R2: 10,000 items read and one more refused, a next page going back, and the bounds of labels, histories, milestones
  and members (`GitLabTrackerTest.kt::stopsAfterOneHundredPages`, `GitLabTrackerTest.kt::stopsWhenNextPageGoesBack`,
  `GitLabTrackerTest.kt::boundsEveryPaginatedRead`).
- R3: `GitLabTrackerTest.kt::sendsTheTokenHeader`, `GitLabTrackerTest.kt::refusesRedirection`.
- R3, R5: a token that changes, and the two refusals without one
  (`TrackerContractTest.kt::asksForItsTokenAtEachRequest`).
- R4: a change and the links send only the writes of R10 and R11, none holds a weight, none deletes a work item or
  touches a comment (`GitLabTrackerTest.kt::sendsOnlyTheWritesOfThisSpec`).
- R26: the comments read over two pages, the system ones told apart, a comment added, planned and locked, the
  missing work item (`GitLabTrackerTest.kt::readsAndAddsComments`); the in-memory connector refuses both
  (`TrackerContractTest.kt::refusesWhatItsCapabilitiesLack`).
- R5: `TrackerContractTest.kt::asksNothingWithoutToken`,
  `TrackerContractTest.kt::sendsNoTokenThatARequestCannotCarry`, `GitLabTrackerTest.kt::mapsEveryErrorCase`,
  `GitLabTrackerTest.kt::errorsNeverContainTheToken`; each cause by the words of Java or of libcurl, which go to the
  standard error alone (`GitLabTrackerTest.kt::namesTheCauseOfNoAnswer`); a proxy that is off, one that refuses and one
  that no machine is, each with its variable, and what the Java of the machine says of a certificate
  (`NetworkTest.kt::saysWhatLeadsToATrackerOutOfReach`); an application started with such secrets shows and keeps
  nothing of them (`LaunchTest.kt::keepsNothingOfASecretItCannotSend`).
- R6: HTTP and network failures carry their description (`GitLabTrackerTest.kt::describesEveryFailure`); the hint, for
  what the Java of the machine says (`NetworkTest.kt::saysWhatLeadsToATrackerOutOfReach`); the fixture
  `providers/errorDescription.json` replays.
- R7: a read is retried after failed connections and not after a time-out, a write never
  (`GitLabTrackerTest.kt::retriesOnlyReadsThatCannotConnect`).
- R8: `GitLabTrackerTest.kt::readsLabelsMilestonesMembersLinksAndHistories`,
  `TrackerContractTest.kt::readsWhatItsCapabilitiesAllow`.
- R48: what the answer to a query says, one that lacks a part of it, one without a date, and a write
  (`GitHubTrackerTest.kt::knowsWhatIsLeftOfTheLimit`); the limit of GitLab added up, and a file of another address
  (`GitLabTrackerTest.kt::knowsWhatIsLeftOfTheLimit`); through the lock of the dry run and a plan, and a tracker without
  a limit (`TrackerContractTest.kt::saysWhatIsLeftThroughItsFronts`).
- R9: `TrackerContractTest.kt::refusesWhatItsCapabilitiesLack`.
- R10: `GitLabTrackerTest.kt::sendsAChangeInOneRequest`, `TrackerContractTest.kt::appliesAChange`; a closing alone
  and with a description, a reopening (`GitLabTrackerTest.kt::closesAndReopensAWorkItem`), and both connectors giving
  back a work item closed then reopened as it was (`TrackerContractTest.kt::appliesAChange`).
- R11: `GitLabTrackerTest.kt::addsAndRemovesLinks`; between two projects, by each connector, on the two synthetic
  trackers, which say it from both sides, with a work item that is not there, a link already there and what a provider
  lacks (`TrackerContractTest.kt::linksToAnotherProject`).
- R25: `GitLabTrackerTest.kt::writesMilestones` (the requests and their bodies, the missing milestone),
  `TrackerContractTest.kt::createsAndChangesAMilestone` (both connectors).
- R28: the request, its document and its variables, the comments kept and left out, the author's fallbacks, a
  role without capability and a plan, a missing work item, a missing project, more children than a page, an answer
  of errors, a document that is not a query, and the same read against the synthetic tracker
  (`GitLabTrackerTest.kt::readsAFamilyThroughTheQueryEndpoint`); the in-memory connector's refusal is one of R9's.
- R31: two pages and their variables, a parent of the project, one of a group, one without address, a node
  without number, a role without capability and a plan, a tracker that never ends its pages, an answer of errors, a
  missing project, and the same read against the synthetic tracker with a task
  (`GitLabTrackerTest.kt::readsTheHierarchyThroughTheQueryEndpoint`); the in-memory connector's refusal is one of
  R9's.
- R32: the comments of people among notes out of order and their latest one, the tracker's notes left out, an item with
  none, two comments of the same time, the author's fallbacks, the time the notes start at for a work item with more
  notes than asked, the request, and the same read against the synthetic tracker over three pages, with the query
  refused (`GitLabTrackerTest.kt::readsTheLastCommentsThroughTheQueryEndpoint`);
  the in-memory connector's refusal is one of R9's.
- R29: an upload read with the token, a missing one, and three addresses that are not the tracker's, by host,
  port and scheme, asked without it (`GitLabTrackerTest.kt::readsAnAttachment`).
- R27: the three requests and their bodies, a name with a reserved character, the work items following, a name
  taken, a missing label, and a plan that sends nothing (`GitLabTrackerTest.kt::writesLabels`).
- R12: the live text is re-read and guarded, an attachment kept, nothing sent on refusal, no regions no write
  (`GitLabTrackerTest.kt::guardsADescriptionAgainstTheLiveText`,
  `TrackerContractTest.kt::refusesADescriptionThatLosesContent`).
- R13: `TrackerContractTest.kt::backsUpThePreviousDescription`.
- R14: `TrackerContractTest.kt::locksWritesTheRoleLacks`, `GitLabTrackerTest.kt::locksEveryWriteItSends`.
- R15: `GitLabTrackerTest.kt::plansWritesWithoutSendingThem`.
- R34: two pages, every field, an issue without any, a project written otherwise
  (`GitHubTrackerTest.kt::readsTheIssuesOfARepository`, `TrackerContractTest.kt::readsWorkItemsSortedByNumber`,
  `ProfileTest.kt::readsAGitHubTracker`); the links of a text (`GitHubTrackerTest.kt::readsTheLinksOfItsRepository`);
  the application on such a profile (`StoreTest.kt::refreshesFromGitHub`).
- R35: the address of github.com and of a server of one's own, the token, a query tried again, a redirection
  (`GitHubTrackerTest.kt::sendsQueriesOnly`); every failure, by status and in the answer, the end of a limit on the
  clock of GitHub, and what is left out (`GitHubTrackerTest.kt::mapsEveryError`).
- R36: `GitHubTrackerTest.kt::readsWhatSurroundsAnIssue`, `TrackerContractTest.kt::readsWhatItsCapabilitiesAllow`.
- R55: the events and the comments of 50 work items against those each gives alone, more than 100 events, one query
  (`GitHubTrackerTest.kt::readsManyHistoriesInOneQuery`); the connectors behind the lock and in a plan
  (`TrackerContractTest.kt::readsWhatItsCapabilitiesAllow`).
- R56: queries refused until 12 work items are named, the number kept, a query without answer in time, 502 and 504
  down to one then 50 again, the limit of requests
  (`GitHubTrackerTest.kt::asksForFewerWhenTheQueryIsTooHeavy`).
- R57: a work item that GitHub no longer has and one with more than 2,000 events, the others given
  (`GitHubTrackerTest.kt::readsManyHistoriesInOneQuery`).
- R37: `GitHubTrackerTest.kt::readsTheHierarchyAndTheComments`, `StoreTest.kt::refreshesFromGitHub`.
- R50: a parent of a group, both sides, an end that the token may not read, a link "relates to", a work item without
  number, a role without capability and a plan, more than 100 links, and the same read against the synthetic tracker over
  three pages, with the query refused (`GitLabTrackerTest.kt::readsTheNativeLinksThroughTheQueryEndpoint`); two
  repositories, one that the token may not see and more than 100 links of each side
  (`GitHubTrackerTest.kt::readsTheNativeLinks`); the refusal of the in-memory connector is one of R9's.
- R54: two pages, an issue that did not move, a refusal and its sentence (`GitLabTrackerTest.kt::readsTheMovedWorkItems`); the
  capability that GitHub and the in-memory connector lack (`GitHubTrackerTest.kt::offersWhatGitHubHolds`,
  `TrackerContractTest.kt::refusesWhatItsCapabilitiesLack`).
- R39: `WallETest.kt::knowsGitLabOnly`, `ShadowCommandTest.kt::refusesWhatItCannotRun`.
- R38: replaced by R41, with its test (`GitHubTrackerTest.kt::offersWhatGitHubHolds`).
- R41: what the connector declares, and what it refuses before any request
  (`GitHubTrackerTest.kt::offersWhatGitHubHolds`, `TrackerContractTest.kt::refusesWhatItsCapabilitiesLack`); a
  repository written to from the pages only when the profile gives it the access "write", with a blocker beside a link
  "relates to", a milestone without a start date and a second synchronisation that writes nothing
  (`GitHubPagesTest.kt::writesToARepositoryGivenAsWritable`).
- R42: the address, the header and the one attempt of each write, on github.com and on a server of one's own, a
  redirection (`GitHubTrackerTest.kt::writesUnderTheAddressOfItsRepository`); the role lock, whatever a label is called
  (`GitHubTrackerTest.kt::locksEveryWriteItSends`, `TrackerContractTest.kt::locksWritesTheRoleLacks`); every failure
  (`GitHubTrackerTest.kt::mapsEveryError`).
- R43: one request for a change, the labels as a whole list, the milestone and the assignees set and removed, a closing
  and a reopening, a pull request, an unknown member (`GitHubTrackerTest.kt::sendsAChangeInOneRequest`,
  `TrackerContractTest.kt::appliesAChange`); what GitHub leaves without a word
  (`GitHubTrackerTest.kt::saysWhatGitHubLeavesOut`); the live text guarded, its files included, and backed up
  (`GitHubTrackerTest.kt::guardsADescriptionAgainstTheLiveText`,
  `TrackerContractTest.kt::refusesADescriptionThatLosesContent`,
  `TrackerContractTest.kt::backsUpThePreviousDescription`).
- R44: `GitHubTrackerTest.kt::writesLinksMilestonesLabelsAndComments`,
  `TrackerContractTest.kt::createsAndChangesAMilestone`.
- R45: `GitHubTrackerTest.kt::sendsNothingUntilTheEndOfTheLimit`.
- R33: every work item of the synthetic tracker planned once, in order, with its fingerprint, a refusal with its
  kinds, the file its owner alone reads, the progress said on the error output and a tracker that received no write
  (`ShadowCommandTest.kt::plansTheChangeOfEveryWorkItem`); each refusal of the command, which leaves no file
  (`ShadowCommandTest.kt::refusesWhatItCannotRun`).
- R16: `TrackerContractTest.kt::readsWorkItemsSortedByNumber`, `TrackerContractTest.kt::readsWhatItsCapabilitiesAllow`,
  `TrackerContractTest.kt::refusesWhatItsCapabilitiesLack`, `TrackerContractTest.kt::appliesAChange`,
  `TrackerContractTest.kt::refusesADescriptionThatLosesContent`,
  `TrackerContractTest.kt::backsUpThePreviousDescription`, `TrackerContractTest.kt::locksWritesTheRoleLacks`.
- R17: every field, what is left out, a field with several values, a nameless field, a plain-text status
  (`RedmineTrackerTest.kt::readsEveryFieldOfARequest`, `RequestTrackerContractTest.kt::readsARequest`).
- R18: a tree of three levels in the tracker's order, a request without children, a tree deeper than 5 levels, children
  under `subtasks`, a child without an ID (`RedmineTrackerTest.kt::readsTheLeavesOfTheSubRequestTree`).
- R19: `RedmineTrackerTest.kt::sendsOnlyReadsWithTheKey`.
- R19, R20: a key that changes, then is cleared (`RequestTrackerContractTest.kt::asksForItsKeyAtEachRequest`).
- R40: the live text, what is sent, the fields that do not move, nothing to change, the three refusals of the guard, the
  role, the capability, an unknown request, a backup that fails, a write not tried again
  (`RedmineTrackerTest.kt::writesADescription`).
- R20: every case of the table, none holding the key nor the words of the engine or of the decoder, which go to the
  standard error alone, the description of an HTTP status and of a failed connection, a
  read retried after failed connections and not after a time-out or a status
  (`RedmineTrackerTest.kt::mapsEveryErrorOfARead`).
- R21: `RequestTrackerContractTest.kt::refusesSubRequestsWithoutTheCapability`.
- R22: `RequestTrackerContractTest.kt::readsARequest`,
  `RequestTrackerContractTest.kt::refusesSubRequestsWithoutTheCapability`.
- R23: `FakeRedmineTest.kt::answersTheReadsTheWayRedmineDoes`.
- R30: the proxy by scheme and variable, the hosts left out, the addresses refused without their value
  (`NetworkTest.kt::choosesTheProxy`); the certificates of the variable, of the machine and of the runtime, a
  bundle with comments, a file without certificate, the lines of the start
  (`NetworkTest.kt::choosesTheCertificates`); a request sent to a proxy as it is, another through a tunnel, one
  without proxy, and a start refused (`NetworkTest.kt::reachesATrackerThroughTheProxy`).
- R46: every line of the table, in both languages, after the message of a refresh and with its link
  (`AdviceTest.kt::saysWhatToDoForEachFailure`); a tracker among several, and the failures without a line
  (`AdviceTest.kt::namesTheTrackerAmongSeveral`); the links by the rights of who reads the page
  (`AdviceTest.kt::linksForWhoMayOpenThePlace`); after a reading of the history and after a refresh of HERMES itself, by
  the tests of `storage.md` R26 and R29.
- R47: a host alone, a project, a page of a project, one of GitLab's own, a GitLab under a path, a project typed without
  its group, github.com, and the addresses that are left alone (`ConnectorsTest.kt::knowsTheAddressOfWebPages`); the
  notice of a save, by the test of `settings.md` R3.
- R24: a valid object, its trailing "/" removed, an unknown provider, an address that is not one, a `token` key
  (`ProfileTest.kt::validatesTheRequestTrackerSettings`); the example profile holds one, and the schema says the same
  rules, which the two tests of `skeleton.md` R7 prove.

- R58: an issue with everything, one opened again, one rejected, one of a project under it, one of another project, and
  what is not given (`RedmineProjectTest.kt::isAWorkItem`); the capabilities, and everything refused but a link and a description
  (`RedmineProjectTest.kt::writesNothingElse`).
- R59: 250 issues, those of one second included (`RedmineProjectTest.kt::readsPageAfterPage`); one changed, one added and
  one deleted between two pages (`RedmineProjectTest.kt::losesNothingMeanwhile`); an order that is not the one asked for
  (`RedmineProjectTest.kt::refusesAnotherOrder`).
- R60: ten reads at once, and what a busy server answers (`RedmineProjectTest.kt::asksOneThingAtATime`); a page that does
  not come in time (`RedmineProjectTest.kt::asksASlowServerForLess`).
- R61: a status, a version and what the issue held at first (`RedmineProjectTest.kt::readsTheHistory`).
- R62: the relations of a page and of one issue, both ends, another kind included (`RedmineProjectTest.kt::readsTheRelations`); a "relates" and a "blocks"
  asked from the blocked one, one that is there already, a description with its copy, and one that the guard refuses
  (`RedmineProjectTest.kt::writesTheLinks`); nothing else (`RedmineProjectTest.kt::writesNothingElse`).

#### Acceptance step (the owner's)

- **A1. Shadow run of the guards and of the writes.** On the owner's machine, against the reference tracker, with a
  read-only role nowhere involved (no role: the lock lets writes pass, and the plan sends none). For each work item
  of the reference profile's project, one change is planned twice, from the same live state: by the reference's
  client, with a recorder in place of its transport that records each write instead of sending it (`conformance.md`
  R12), and by the GitLab connector built with a plan (R15) and the profile's managed regions. The change is the one
  the next caller will make: the steering block of the item rewritten with a fixed neutral block (`guards.md` R7),
  and one label added and one removed. **How it is run**, the three commands one after the other: in the reference
  repository, `python -m oracle.shadow connector --out <reference file>` plans the change with the reference's
  client and prints the number of issues planned, written and refused (`conformance.md` R14); here, `hermes shadow
  <rewrite file>` plans it with the connector and prints the same three numbers (R33); in the reference repository
  again, `python -m oracle.shadow compare-connector <reference file> <rewrite file>` prints one line per work item
  that differs, then the number of differences and of work items compared. **What is compared**, item by item: the
  description each side read, by its SHA-256, so that an item somebody edited between the two commands shows as
  such; the guard's verdict (written or refused, and the kinds of problems of `guards.md` R5); and the planned
  writes (method, path cut after its project, body). **Pass**: zero difference on every item; only that verdict and
  the number of items compared are written in #28, never the tracker's data (decision 0006): both files hold
  descriptions and stay on the owner's machine. **The owner provides**, at that time: the reference tracker, a
  token, and the reference profile, whose steering markers are the reference's. What this repository proves with
  invented data is R15, R33 and the guards' fixtures.

### Out of scope / deferred

Each feature of the inventory that this spec does not cover is in the spec named here.

- **What the request-tracker connector feeds**: the section written in a request (GRD-10, GRD-14) is `links.md` R27 to
  R29; the followed custom fields chosen by their names, case and accents ignored (the rest of LNK-04), and the links
  made from the leaves (the rest of LNK-12), are `links.md` R8 and R9.
- **The request tracker in the application**: its key from the environment or the keyring, and the connector built from
  the profile, are `links.md` R8; the synthetic Redmine served over HTTP to the demo is `skeleton.md` R22.
- **The cache and what maintains it** is in `storage.md`: the backlog refresh, GET only (PRV-03), and the pruning of
  vanished items and milestones (PRV-19); the transition tracking (PRV-04), with its first-sight bounds (PRV-23), its
  phase durations (PRV-24) and its blocked state (PRV-25, fixture `providers/transitionDates.json`), in its R19 and R20;
  an item's cache row updated after an edit (PRV-22), in its R18. The two reads that enrich the cache from the work-item
  API (PRV-21) are R31 and R32 (2026-12-23, #176); what a refresh makes of them is `backlog.md` R19.
- **The history of the forecast**: the daily snapshots (PRV-05) are `storage.md` R23; the reading of the history
  (PRV-06, PRV-26), which uses the histories of R8, is its R24 to R26.
- **The sync orchestration**: "Sync everything", PRV-07, is `dependencies.md` R30, which also isolates a failed
  refresh, PRV-20, and leaves out the phase of a tracker that is not configured, PRV-27; the per-item sync error, the
  second half of PRV-12, is `links.md` R10 and R14. Its progress page, PRV-08, and its remaining-time estimate, PRV-09
  (fixture `providers/runEstimate.json`): `dependencies.md` R41 to R43. The request-sync history entries, PRV-30:
  `history.md` R2.
- **The history pages**: the sync history page, PRV-10, its grouping by run, PRV-28, and its links, PRV-29:
  `history.md` R5.
- **Settings**: the log level, the first half of PRV-12, is fixed (`settings.md` § Out of scope); the retry count (R7)
  stays a parameter of the connector. The proxy and the certificates are R30; the switch that turns the verification off
  and the proxy settings applied without a restart (PRV-11, PRV-18, fixture `providers/proxyEnvironment.json`) are
  dropped (§ Decisions).
- **A proxy that asks for a user name and a password**, a proxy reached by TLS or SOCKS, and an entry of
  `no_proxy` that is a range of addresses: refused or not matched (R30), until an instance needs one.
- **The synthetic GitLab** (the rest of PRV-13): `skeleton.md` R18, with the seed of the demo in its R19.
- **The one-off maintenance scripts**, PRV-14: dropped at cutover (Phase 6, #28), question 3 of the owner's answers
  (§ Decisions).
- **The reference database's upgrade in place**, PRV-31: the rewrite imports the reference's data at cutover (#28)
  instead of upgrading its database; the migrations of the rewrite's own store are the storage slice's.
- **Incremental reads**, only the items updated after a date: none. A refresh reads the whole project, which is what
  lets it prune (`storage.md`).
- **Capabilities detected at run time** (decision 0005): none. Native "blocks" links are not detected: the
  dependency run's mirror has a profile switch instead (`dependencies.md` § Decisions, question 7). Exclusive scoped
  labels are not detected either (§ Decisions).
- **Setting and releasing the current role per HTTP request**, the scoping part of GRD-18: `roles-permissions.md` R10;
  the connector only reads the current role (R14).
- **Keeping the last 20 descriptions**, the store's part of GRD-07: `storage.md` R5; the connector hands each one over
  (R13).
- **The links "relates to" of GitHub**: read, not written (R41); a REST request that writes them would bring them.
- **WALL-E beside GitHub** (R39): its schedule, its variables and its token are those of a GitLab pipeline. In a job of
  GitHub it only recognises the repository, to say what stops it (`ci-robot.md` R18). Until it runs there, "Synchronise
  everything" sends the same run from the application. Not planned.
- **The files of a GitHub issue**: their addresses are those of the site, not of the API, so the token does not open
  them; a release note says that an image could not be read.
- **Several repositories at once, a link to another repository, an issue moved to another one, the reason of a closing,
  waiting when the limit of requests is reached**: `product.md`, lot 1 (#257).

## 2. Technical solution

### Design

- **`providers`**, `Connectors.kt`: `deliveryTracker(settings, token, client, project, descriptionWrites)` builds the
  connector of the provider the profile names, and `DeliveryTrackerSettings.workItemLink`, of its project or of several,
  gives its pattern of a work-item link (`dependencies.md` § Business rules): no page names a provider.
  `DeliveryTrackerSettings.addressToWrite` is R47, and `tokenScope` the scope that R46 names, `null` for GitHub.
  `Profile.requestLink` gives the pattern of a link to a request, from the path that the Redmine connector declares
  (`RedmineTracker.REQUEST_PATH`) and the addresses of the profile (`dependencies.md` R45).
- **`providers`**, `GitHubTracker.kt`: `GitHubTracker(apiUrl, project, token, client, descriptionWrites, retries = 3)`.
  Every read is one query of the query endpoint, `<API address>/graphql`, or `<host>/api/graphql` when the address ends
  in `/api/v3` (a server of one's own), sent by `query`; the lists share `nodes`, which follows the cursor of each page
  and enforces the bounds. Every write goes through `send`, which asks the role lock, holds back after a limit (R45),
  and sends one REST request under the address of the repository with a client of its own, that tries nothing again.
  Both share `answer`, which maps the errors (R35).
- **`conformance`**, `FakeGitHub.kt`: the synthetic GitHub, a pure handler that answers those queries by their name, as
  `FakeGitLab` does, over issues, pull requests, links, parents, comments and events that a test gives it, and applies
  the writes of R43 and R44 as GitHub was seen to (§ Decisions): it keeps them in `writes`.
- **`core`**, `DeliveryTracker.kt`: the interface `DeliveryTracker` (`capabilities`, `allowance`, `workItems`,
  `workItem`, `labels`, `milestones`, `members`, `links`, `labelEvents`, `milestoneEvents`, `update`, `addLink`,
  `removeLink`, `createMilestone`, `updateMilestone`, `createLabel`, `renameLabel`, `deleteLabel`, `family`,
  `attachment`); the enum `Capability`; `WorkItemChange`; `DescriptionWrites` (the managed regions and the backup);
  `CurrentRole`, a coroutine context element; `PlannedWrite`; `ErrorDescription` (R6) with its two cases and their
  normalisation; `TrackerError` and `TrackerException`, which carries an optional `ErrorDescription`; what R46 needs of
  an error is in its class (`Unreachable` has its host, its `NoAnswer` and its `TrackerProxy`);
  `DELIVERY_TRACKER_WRITE`, the capabilities of R14. Two functions shared by both connectors:
  `checkWriteLock(method, path, required, readOnlyPaths)` (R14) and `guardDescription(number, live, new, rules, backup)`
  (R12, R13).
- **`core`**, `WorkItem.kt`: `WorkItem` with R1's fields, the new ones with defaults so that the skeleton's callers
  build it as before; `Label`, `Milestone`, `Member`, `Link`, `LinkType`, `HistoryEvent`.
- **`providers`**, `GitLabTracker.kt`: `GitLabTracker(apiUrl, project, token, client, descriptionWrites = null,
  retries = 3, plan = null)`. It derives its own client from the caller's (`HttpClient.config`, in `Http.kt`, which the
  Redmine connector shares): no redirection followed, 20 s per attempt, and Ktor's `HttpRequestRetry` restricted to
  GET requests that fail before an answer other than by a time-out (R7): Ktor's `HttpRequestTimeoutException`,
  `ConnectTimeoutException` or
  `SocketTimeoutException`. Every request goes through `send`, which asks the lock (R14), records a write in the plan
  or sends it with the token, and maps the answer to R5 and R6; the paginated reads share `pages`, which enforces the
  bounds of R2. `ATTACHMENTS`, the upload path, is the connector's declaration for the guard (R12), which the
  conformance replay of `guards/descriptionGuard.json` uses too; `WORK_ITEM_LINK`, an issue's or a work item's path,
  its declaration of a work-item link for the dependency run (`dependencies.md` § Business rules), which the replay of
  `conformance/fixtures/dependencies/` uses too.
- **`core`**, `RequestTracker.kt`: the interface `RequestTracker` (`capabilities`, `request`, `leafSubRequests`,
  `updateDescription`), its extension `writes`, the
  enum `RequestCapability` and `Request` (R17). `TrackerError` gains `RequestNotFound`, and `NotSupported` also takes
  the name of a request-tracker capability.
- **`providers`**, `Http.kt`: what both connectors share of R5 to R7, taken out of `GitLabTracker.kt`:
  `HttpClient.forTracker(retries)`, the derived client (no redirection followed, 20 s per attempt, reads retried), and
  `HttpClient.sendOrUnreachable(host, url, build)`, which builds one request, sends it, and turns a failure before any
  answer into the "cannot reach" error with its description: the class of the exception or the words of the engine give
  the cause, and the message of the engine is the detail of R6. A request that cannot be built is the error of R5 on the
  token, the only header that is not HERMES's own. `HttpResponse.secondsUntil(epoch)` counts on the clock of the tracker
  (R35), and `HttpResponse.allowance()` reads the headers of R48, which both connectors keep.
  `HttpClient.decoded(body, read)` turns a web page, and a body that `read` cannot decode, into their errors. Whoever
  builds a client says with two of its attributes what a connector cannot know: `PROXY`, the proxy that the message
  names, and `ERROR_OUTPUT`, where the words of the engine and of the decoder go. They are set in the configuration of
  the client (`install`), which the derived client applies again.
- **`app`**, `Advice.kt`: `Reached.whatToDo(error)` is R46, a branch for each line of its table; `Said.advice` carries
  the sentences to `lastNotice` (`application-theme.md` R27), which writes a link for a viewer who has its right.
  `Network.kt` sets the two attributes of the application's clients, and `Main.kt` of WALL-E the second.
- **`providers`**, `redmine/RedmineTracker.kt`: `RedmineTracker(apiUrl, apiKey, client, retries = 3, descriptionWrites =
  null)`. Every request goes through `send`, which adds the key and maps the status to R20, and every read through
  `issue(id, children)`, which decodes the `issue` object as JSON elements, since a custom field's value is a text, a
  list or nothing. `leafSubRequests` walks the tree with one read per request, as the reference does.
- **`providers`**, `redmine/RedmineProject.kt`: `RedmineProject(apiUrl, project, apiKey, client, retries = 3, descriptionWrites = null)` (R58 to R62),
  a `DeliveryTracker` whose `pages` is itself. `redmine/RedmineApi.kt` is what both Redmine connectors send through: the
  key, the errors of R20, and the turn of R60, one for each address in the process.
- **`conformance`**, `FakeRedmine.kt`: `FakeRedmine(apiKey)` (R23), a pure handler like `FakeGitLab`, seeded with
  `addRequest(request, parent = null)`; it counts the requests that it receives, and shares `FakeResponse` and `Fault`.
  `addProject`, `put`, `delete` and `versions` give it projects whose issues it lists, as the documentation of Redmine says (R58, R59), and
  `relations` holds what ties them (R62). `InMemoryRequestTracker.kt`:
  `InMemoryRequestTracker(requests)` (R22).
- **`core`**, `Profile.kt`: `Profile.requestTracker: RequestTrackerSettings?` (`provider`, `apiUrl`), its rules in
  `PROFILE_RULES` and in `profiles/profile.schema.json` (R24).
- **`conformance`**, `InMemoryTracker.kt`: `InMemoryTracker(items, milestones, members, descriptionWrites = null)`
  (R16), over a mutable map of work items; for a change it checks the labels capability, re-reads the item, uses
  `guardDescription`, then asks `checkWriteLock` with `PUT /work-items/<number>`, so its guarded path is the GitLab
  connector's, in the same order.
- **Tests**: `TrackerContractTest.kt` (`providers` commonTest) runs each abstraction test on both connectors, the GitLab
  one answered by a stateful stub of the GitLab API behind Ktor's mock engine (`GitLabStub.kt`, a test file), seeded
  from the same data; `GitLabTrackerTest.kt` covers what is GitLab's own. `ConformanceReplayTest.kt` replays
  `providers/errorDescription.json` against `ErrorDescription`. `RequestTrackerContractTest.kt` runs the request
  tracker's abstraction tests on the in-memory connector and on the Redmine connector answered by the synthetic Redmine
  behind Ktor's mock engine; `RedmineTrackerTest.kt` covers what is Redmine's own, with raw answers where the synthetic
  Redmine cannot give the shape (a list of values, `subtasks`); `FakeRedmineTest.kt` (`conformance` commonTest) reads
  the handler directly.

### Data model and migrations

None: nothing is stored.

### Interfaces

| Function of `DeliveryTracker` | Result | Capability |
|---|---|---|
| `allowance`, with `Allowance(limit, left, until)` | what the last answer that says it leaves of the limit, `null` before one (R48); asks nothing | none |
| `workItems()` | every work item, sorted by number (R1) | none |
| `workItem(number)` | one work item (R8) | none |
| `labels()`, `labelEvents(number)` | labels; label events (R8) | labels; labels and history |
| `milestones()`, `milestoneEvents(number)` | milestones; milestone events (R8) | milestones; milestones and history |
| `members()` | members (R8) | assignees |
| `links(number)`, `addLink(number, target, type)`, `removeLink(number, linkId)` | links; nothing (R11) | links |
| `linkTo(number, project, target, blocks)` | nothing: `number` linked to `target` of another `project`, which blocks it or is related to it (R11) | links; related links unless it blocks |
| `createMilestone(change)`, `updateMilestone(id, change)`, with `MilestoneChange(title, startDate, dueDate, description, open)`, `null` leaving a part out | the milestone (R25) | milestones |
| `createLabel(name, color)`, `renameLabel(name, newName)`, `deleteLabel(name)` | the label created; nothing (R27) | labels |
| `family(number)`, with `WorkItemFamily(parent, children)`, `FamilyItem(number, title, description, state, comments)` and `HumanComment(author, body, createdAt)` | the work item and its children (R28) | hierarchy |
| `hierarchy()`, with `HierarchyItem(number, parent, title, state, webUrl)` | every work item of the project with its parent (R31) | hierarchy |
| `nativeLinks()`, with `NativeLinks(number, parent, blockedBy, blocks, relatesTo)` and `LinkedItem(url, title, state)` | the parent and the blocking links of each work item that has some (R50) | links |
| `histories(numbers, comments)`, by number, with `ReadHistory(milestoneEvents, labelEvents, comments)` | the history of several work items in one call, their comments when asked; one not given is read alone, as all are by a connector that gives none this way (R55, R57) | history |
| `pages`, with `ItemPages.page(place)`, `count()`, `milestones(projects)` and `ItemPage(items, parents, next, left)` | the work items page after page, by the time of their last change, for a project too large to be listed at each refresh; `null` for a connector that lists them at once (R59) | none |
| `movedItems()`, by number | the web address of what each moved work item became (R54) | moved items |
| `recentComments()` | the comments people wrote among the last notes of each work item, and the time these notes start at, by work item (R32) | comments |
| `attachment(url)` | the bytes of the file (R29) | attachments |
| `update(number, change)` | the work item after the change (R10) | per part of the change (R9) |
| `comments(number)`, `addComment(number, body)`, with `Comment(body, system)` | the comments; nothing (R26) | comments |

`WorkItemChange(description: String? = null, addLabels: List<String> = [], removeLabels: List<String> = [],
milestoneId: Long? = null, assigneeIds: List<Long>? = null, open: Boolean? = null)`: `null` and an empty list leave
that part out; `open` closes the work item, `false`, or reopens it, `true`.
`DescriptionWrites(steering: Markers, blockedByHeadings: List<String>, backup: suspend (itemId: String, previous:
String) -> Unit)`, an empty list for no section. `CurrentRole(capabilities: Set<String>)`, set by the caller with `withContext`.

| Function of `RequestTracker` | Result | Capability |
|---|---|---|
| `request(id)` | one request (R17) | none |
| `leafSubRequests(id)` | the IDs of the leaves below the request, none when it has no sub-request (R18) | sub-requests |
| `updateDescription(id, change)` | whether the description was written, `change` giving the new text from the live one (R40) | description writes |

`Request(id: Long, subject: String = "", status: String = "", batch: String = "", targetVersion: String? = null,
closedAt: String? = null, updatedAt: String? = null, description: String = "", customFields: Map<String, String> = {})`.

Redmine requests, under the address of the profile:

| Operation | Request |
|---|---|
| `request` | `GET /issues/<id>.json` |
| `leafSubRequests` | `GET /issues/<id>.json?include=children`, for the request and for each sub-request down to level 4 |
| `updateDescription` | `GET`, then `PUT /issues/<id>.json` with `{"issue": {"description": "<text>"}}` |
| the project (R58) | `GET /projects/<name>.json`, once, for its number: the list of the issues wants a number |
| `page(place)` | `GET /issues.json?project_id=<n>&subproject_id=*&status_id=*&sort=updated_on,id&include=relations&offset=<rank>&limit=100`, with `updated_on=>=<time>` from the second place on |
| `count()` | the same list with `limit=1`, for its `total_count` |
| `links(number)` (R62) | `GET /issues/<id>.json?include=relations` |
| `addLink(number, target, type)` (R62) | `POST /issues/<id>/relations.json` with `{"relation": {"issue_to_id": <n>, "relation_type": "relates"}}`, or `"blocks"` under the issue that blocks |
| `update(number, change)` (R62) | `GET`, then `PUT /issues/<id>.json` with `{"issue": {"description": "<text>"}}` |
| `milestones(projects)` | `GET /projects/<n>/versions.json` for each project that has an issue with a version |
| `histories`, `labelEvents`, `milestoneEvents` | `GET /issues/<id>.json?include=journals`; once, `GET /issue_statuses.json`, `/enumerations/issue_priorities.json` and `/trackers.json` |

**Profile keys** (R24), in the optional `requestTracker` object of a profile:

| Key | Type | Required | Rule |
|---|---|---|---|
| `requestTracker.provider` | string | yes | `redmine` |
| `requestTracker.apiUrl` | string | yes | an absolute `http` or `https` address with a host, without query or fragment, such as `https://requests.example.org`; a trailing `/` is removed |
| `requestTracker.followedFields` | list of strings | no | the custom fields kept by the sync (`links.md` R8); none by default |
| `requestTracker.solvableStatuses` | list of strings, at least one | no | the statuses of a resolved request (`links.md` R11); "Resolved" and "Closed" by default |
| `requestTracker.versionLabelPrefix` | string | no | the prefix of the version labels (`links.md` R12); none written without it |
| `requestTracker.relatedLinks` | boolean | no | the related marks (`links.md` R13); `true` by default |
| `requestTracker.steeringSection` | object | no | the section written in the requests (`links.md` R27, R28); none written without it |
| `requestTracker.steeringSection.markers` | object | yes | the two lines around the section, `start` and `end`, such as `<!-- STEERING-REQUEST:START -->` |
| `requestTracker.steeringSection.finishedStatuses` | list of strings, at least one | yes | how the statuses of a request that is no longer written to start (`guards.md` R10); no default, as each instance has its own |
| `requestTracker.steeringSection.<text>` | string | no | `title`, `field`, `value`, `finalPriority`, `modified`, `stakeholder`, `priority`, `comment` and `syncLine`: the words of the section; "Priorities (synchronised - do not edit by hand)", "Field", "Value", "Final priority", "Modified in the request tracker", "Stakeholder", "Priority", "Comment" and "Last synchronised:" by default |

GitLab requests, under the API address, `<project>` URL-encoded:

| Operation | Request |
|---|---|
| `workItems` | `GET /projects/<project>/issues?state=all&order_by=created_at&sort=asc&per_page=100&page=<n>` |
| `workItem`, `update` | `GET` and `PUT /projects/<project>/issues/<number>` |
| `labels` | `GET /projects/<project>/labels?per_page=100&page=<n>` |
| `milestones` | `GET /projects/<project>/milestones?per_page=100&page=1` |
| `members` | `GET /projects/<project>/members/all?per_page=100&page=1` |
| `links`, `addLink`, `removeLink` | `GET` and `POST /projects/<project>/issues/<number>/links`, `DELETE …/links/<link ID>` |
| `createMilestone`, `updateMilestone` | `POST /projects/<project>/milestones`, `PUT …/milestones/<ID>` with `state_event`, "close" or "activate" |
| `createLabel`, `renameLabel`, `deleteLabel` | `POST /projects/<project>/labels` with `{"name", "color"}`, `PUT …/labels/<encoded name>` with `{"new_name"}`, `DELETE …/labels/<encoded name>` |
| `family` | `POST <API address without its last segment "v4">/graphql` with `{"query", "variables": {"fullPath", "iid"}}`: `project.workItems(iid)` with the description, notes and hierarchy widgets |
| `hierarchy` | `POST …/graphql` with `{"query", "variables": {"fullPath", "after"}}`: `project.workItems(first: 100, after)` with `iid`, `title`, `state`, `webUrl` and the parent of the hierarchy widget, `iid` and `webUrl`, until `pageInfo.hasNextPage` is false |
| `recentComments` | `POST …/graphql`, the same variables: `project.issues(first: 100, after)` with `iid` and `notes(last: 20)`, each note with `system`, `body`, `createdAt` and its author |
| `attachment` | `GET <address>`, an upload being `…/projects/<project>/uploads/<32 hexadecimal digits>/<file>` |
| `labelEvents`, `milestoneEvents` | `GET /projects/<project>/issues/<number>/resource_label_events` and `…/resource_milestone_events`, `?per_page=100&page=<n>` |
| `comments`, `addComment` | `GET /projects/<project>/issues/<number>/notes?per_page=100&page=<n>` and `POST …/notes` with `{"body": "<text>"}` |

The body of `update` holds `description`, `add_labels` and `remove_labels` (names joined by ","), `milestone_id`,
`assignee_ids` and `state_event`, "close" or "reopen", each only when the change gives it; the body of `addLink` is
`{"target_project_id": "<project>", "target_issue_iid": <target>, "link_type": "relates_to" | "blocks" |
"is_blocked_by"}`.

GitHub requests: `POST <query endpoint>` with `{"query", "variables": {"owner", "name"}}`, and `number` or `after`; all
read `repository(owner, name)`:

| Operation | Query | What it reads |
|---|---|---|
| `workItems`, `workItem` | `Items`, `Item` | `issues(first: 100, after)` or `issue(number)`: number, title, state, address, body, the three dates, author, 20 assignees with their names, 100 labels, milestone, number of comments |
| `labels`, `milestones`, `members` | `Labels`, `Milestones`, `Members` | `labels`, `milestones`, `assignableUsers`, 100 at a time |
| `links` | `Links` | `blockedBy`, `blocking` and `relatesTo` of the issue, 100 each |
| `labelEvents`, `milestoneEvents` | `LabelEvents`, `MilestoneEvents` | `timelineItems` of the issue, of the two types asked, 100 at a time |
| `histories` | `Histories` | by an alias on `issue(number)` for each of 50 work items at most: both `timelineItems`, the first 100 of each, and, when asked, `comments(first: 100)` (R55) |
| `hierarchy` | `Hierarchy` | `issues`: number, title, state, address and parent |
| `recentComments` | `LastComments` | `issues`: number and `comments(last: 20)` |
| `comments` | `Comments` | `comments` of the issue, 100 at a time |
| `family` | `Family` | the issue, its first 100 comments, and 100 sub-issues with theirs |
| `addLink` | `Identifier` | the identifier of the issue that blocks |

GitHub writes, under `<API address>/repos/<owner>/<repository>`, a label being URL-encoded:

| Operation | Request |
|---|---|
| `update` | `PATCH /issues/<number>` with `body`, `labels`, `milestone` (a number or `null`), `assignees` (usernames) and `state` ("open" or "closed"), each only when the change gives it |
| `addLink` | `POST /issues/<blocked>/dependencies/blocked_by` with `{"issue_id": <identifier of the issue that blocks>}` |
| `removeLink` | `DELETE /issues/<blocked>/dependencies/blocked_by/<identifier of the issue that blocks>` |
| `createMilestone`, `updateMilestone` | `POST /milestones`, `PATCH /milestones/<number>` with `title`, `due_on` (`<day>T12:00:00Z` or `null`), `description` and `state` |
| `createLabel`, `renameLabel`, `deleteLabel` | `POST /labels` with `{"name", "color"}`, `PATCH /labels/<name>` with `{"new_name"}`, `DELETE /labels/<name>` |
| `addComment` | `POST /issues/<number>/comments` with `{"body"}` |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R55 to R57 | `DeliveryTracker.kt`, `GitHubTracker.kt`, `HeldTracker.kt`, `PlanningTracker.kt`, `FakeGitHub.kt` | `GitHubTrackerTest.kt`, `TrackerContractTest.kt` |
| R34 to R37 | `GitHubTracker.kt`, `Connectors.kt`, `Http.kt`, `FakeGitHub.kt`, `Profile.kt` | `GitHubTrackerTest.kt`, `TrackerContractTest.kt`, `ProfileTest.kt`, `StoreTest.kt` |
| R41 to R45 | `GitHubTracker.kt`, `DeliveryTracker.kt`, `Connectors.kt`, `FakeGitHub.kt` | `GitHubTrackerTest.kt`, `TrackerContractTest.kt`, `GitHubPagesTest.kt` |
| R39 | `ShadowCommand.kt`, `wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt` | `WallETest.kt`, `ShadowCommandTest.kt` |
| R1 to R8, R10, R11, R15 | `GitLabTracker.kt`, `WorkItem.kt`, `DeliveryTracker.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt`, `ConformanceReplayTest.kt` |
| R9, R12 to R14 | `DeliveryTracker.kt::checkWriteLock`, `DeliveryTracker.kt::guardDescription`, `GitLabTracker.kt`, `InMemoryTracker.kt` | `TrackerContractTest.kt`, `GitLabTrackerTest.kt` |
| R16 | `InMemoryTracker.kt` | `TrackerContractTest.kt` |
| R17 to R21, R40 | `RequestTracker.kt`, `RedmineTracker.kt`, `Http.kt` | `RedmineTrackerTest.kt`, `RequestTrackerContractTest.kt` |
| R22 | `InMemoryRequestTracker.kt` | `RequestTrackerContractTest.kt` |
| R25 | `GitLabTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt` |
| R26 | `GitLabTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt`, `WorkItem.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt` |
| R27 | `GitLabTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt` |
| R28 | `GitLabTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt`, `WorkItem.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt` |
| R29 | `GitLabTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt` |
| R31, R32 | `GitLabTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt`, `WorkItem.kt` | `GitLabTrackerTest.kt`, `TrackerContractTest.kt` |
| R50 | `GitLabTracker.kt`, `GitHubTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt`, `WorkItem.kt` | `GitLabTrackerTest.kt`, `GitHubTrackerTest.kt`, `TrackerContractTest.kt` |
| R54 | `GitLabTracker.kt`, `GitHubTracker.kt`, `InMemoryTracker.kt`, `DeliveryTracker.kt` | `GitLabTrackerTest.kt`, `GitHubTrackerTest.kt`, `TrackerContractTest.kt` |
| R33 | `ShadowCommand.kt`, `Main.kt` | `ShadowCommandTest.kt` |
| R23 | `FakeRedmine.kt` | `FakeRedmineTest.kt` |
| R58 to R62 | `RedmineProject.kt`, `RedmineApi.kt`, `DeliveryTracker.kt` (`ItemPages`), `WorkItem.kt` (`dated`), `Connectors.kt`, `FakeRedmine.kt` | `RedmineProjectTest.kt` |
| R24 | `Profile.kt`, `profiles/profile.schema.json`, `profiles/example.json` | `ProfileTest.kt`, `ProfileFilesTest.kt` |
| R30 | `Network.kt`, `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt` | `NetworkTest.kt` |
| R46 | `Advice.kt`, `ProductReader.kt`, `AutoRefresh.kt`, `Theme.kt` | `AdviceTest.kt`, `MilestonesPageTest.kt`, `AutoRefreshTest.kt` |
| R47 | `Connectors.kt`, `Advice.kt`, `SettingsPage.kt` | `ConnectorsTest.kt`, `SettingsPageTest.kt` |
| R48 | `Http.kt`, `DeliveryTracker.kt`, `GitHubTracker.kt`, `GitLabTracker.kt`, `HeldTracker.kt`, `PlanningTracker.kt` | `GitHubTrackerTest.kt`, `GitLabTrackerTest.kt`, `TrackerContractTest.kt` |

### Decisions and pitfalls

- **The issues of a Redmine are read by the time of their last change** (2026-12-30, #461, R59). Pages by rank alone lose an
  issue when another one is deleted before it. By identifier, nothing is lost, but one reading cannot serve both the whole
  project and what changed since. By the time of the last change, the same request does both, and an issue that changes
  meanwhile comes back. The hour of overlap covers a change that is written after its time and a clock put back.
- **The issues of the projects under it are read too** (2026-12-30, #461, R58): it is what Redmine shows on the page of a
  project, unless its administrator changed it, and a team that cuts its project in parts still follows one. The page "Product" says so.
- **Not proven on a real Redmine** (2026-12-30, #461): the connector follows the documentation of its API and a synthetic
  one. What to check first: that the list is sorted by `updated_on` then `id`; that `updated_on=>=` takes a time and not only a day; that
  `subproject_id=*` gives the projects under it; the time that a page of 100 takes; that the key may read `/issue_statuses.json` and the versions; that the
  list gives the relations; whether a new relation moves the `updated_on` of both issues, since one that moves neither is read again at the next
  whole reading only; which code answers a relation that is there already.
- **A relation that disappears** (2026-12-30, #461, R62): an issue that comes again brings all its relations, so those that HERMES had of it go first, at both ends.
- **The section in a request keeps its heading in Markdown** (2026-12-30, #461, R62, `product.md` R73): `## Blocked by` is what HERMES looks for in any text. A Redmine set to
  Textile shows the "##" as it is; the address below it is a link in both. To be opened again with a team that writes Textile.
- **Persons by the name that Redmine shows** (2026-12-30, #461, R58): their username is given to an administrator only. Two
  persons of the same name are one account for HERMES.
- **The histories of GitHub are asked by number, 50 by query** (2026-12-28, #238, R55): aliases on `issue(number:)`, as
  HERMES keeps numbers. Set aside: `nodes(ids:)`, which needs identifiers that the store does not hold (a migration);
  a default of the port that calls `labelEvents`, as a connector would not know it was bypassed. The older comments
  come in the same query: without them the record of the base asked one request for each work item, and the gain was
  three at most. A work item left out is read alone, so that `storage.md` R25 says what is wrong with it.
- **The number of work items of a query grows back only from one** (R56): a smaller one stays until HERMES restarts,
  which costs more queries and loses nothing; refused at one work item, the size was not the cause.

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
- **One read-only path, the query endpoint** (2026-12-19, #141, `guards.md` question 7): until the release notes the
  connector sent nothing there and declared no such path. It now declares `/api/graphql`, and proves that it builds
  queries only: one function sends there, it refuses a document that does not start with `query`, and the one
  document is a constant (`GitLabTrackerTest.kt::readsAFamilyThroughTheQueryEndpoint`). Rejected: asking the lock
  per operation (a change of `guards.md` R11 and of its fixture). The two reads of PRV-21 reuse the same function
  (R31, R32), each with its own constant document.
- **The links of a GitLab come in one list, with their word** (2026-12-27, #257, R50): the argument `filter` of that list
  would split the two kinds, but the free edition knows one value of it and refuses the whole query for the others, its
  parents with it; the source also loads two filtered lists of one work item as one, which would give both sides the same
  answer. The word is that of the REST API, which `links` reads already (R11). All this comes from GitLab's public source
  and documentation: the query was not sent to a GitLab. The state is asked of the work item, not of the link, which has
  none in GitLab 16.11.
- **The parent of another project is told by its address** (2026-12-23, #176): the reference keeps the number of
  the parent and compares it with the numbers of the cache, so that an item under a group's item number 5 shows as
  a child of the project's own #5. The query asks the web address of the parent, a field the reference already
  reads for each item, and the connector keeps the parent only when both addresses are of the same project.
  Rejected: asking the namespace of the parent, a field that older trackers do not have, when a query with one
  unknown field fails whole.
- **The last comments are read from the issues, not from the work items** (2026-12-23, #176), as in the reference:
  the notes of an issue are answered by older trackers that do not have the notes widget, and the inventory shows a
  comment only for a cached item. A task has no last comment for that reason.
- **The read of the comments answers every recent comment, not the last one alone** (2026-12-25, #218): the learning
  base keeps the comments people wrote (`machine-learning.md` R39), and the request already asked for the 20 last notes
  of each issue. `recentComments()` replaces `lastComments()` in the interface, the request unchanged; `latestComments`
  of the neutral model gives the backlog its last comment (`backlog.md` R19). The time the notes start at tells a reader
  whether it holds every note of a work item or its last 20. Rejected: a second operation beside the first, which would
  ask the tracker twice for the same notes at each refresh.
- **GitHub is read by queries, not by its REST pages** (2026-12-26, #46). Measured on the three repositories of the
  suite that day: 322 issues in 5 queries, blocking links and parents included, for 20 points of the 5,000 of an hour.
  The REST list gives the pull requests among the issues, 394 of its 716 lines, so 8 pages instead of 5, and one more
  request for each issue that has a link. Rejected: REST with `ETag`, whose "not modified" answers are free but still
  make 8 requests, for a second way to read, to keep and to test.
- **Closing a work item is a part of its change** (2026-12-27, #224), as for a milestone (R25): the workflow state
  chosen with it is in the same request, and the role lock, the lock of the dry run, the plan and the refusal of a
  description hold it back as they do the rest. It has no capability: a tracker that takes writes closes its work items.
  Rejected: a `close(number)` of its own, a second write that could fail after the first.
- **"writes" is a capability** (2026-12-26, #46, completes decision 0005): a connector that only reads says so once,
  instead of a refusal for each kind of write; the access of a tracker (`product.md` R7) uses the same word.
- **GitHub is written to by REST requests, though it is read by queries** (2026-12-27, #264): the address of a REST
  request names its repository, where a mutation names an issue by an identifier that says nothing of where it is. A
  lock, a journal or a proxy can therefore hold HERMES to one repository without trusting it. Rejected: the mutations,
  one language for reads and writes, which would also bring the links "relates to".
- **What GitHub does with a write was seen, not only read** (2026-12-27, #264), in the sandbox repository: a due date
  sent at noon in UTC is kept as that day, while one sent at 00:00 is the day before in a milestone that is created, and
  that day in one that is changed; `null` clears it, an empty text is HTTP 500; a pair of issues holds a link "relates
  to" and a link "is blocked by" together; adding a link that is there is HTTP 422, removing one that is not is HTTP
  200; two issues that block each other are refused with HTTP 422; a label that does not exist is created, in grey; a
  label is found whatever its case; a taken title or name is HTTP 422; and 8 queries sent right after a write gave what
  had just been written. What a token without the right to write gets is taken from GitHub's documentation.
- **The labels of an issue are sent as a whole list** (2026-12-27, #264): one request holds the whole change, as R10
  asks, so that it is written or refused in one piece. A label that somebody adds in the instant between the live read
  and the write is lost. Rejected: one request for the labels to add and one for each label to remove, which lose
  nothing but can stop half-way, and make two or three writes of each change of state.
- **The issue is read before every change** (2026-12-27, #264), a closing included: one query more, for a write that is
  rare. It is what tells an issue from a pull request, which GitHub's REST address changes alike, what gives the labels
  to send, and what the guard needs.
- **A removed link is not read first** (2026-12-27, #264): the callers remove "is blocked by" links only on a tracker
  without "related links". shortcut: read the links of the work item and look at the type, when a caller removes a link
  "blocks".
- **The end of a limit is counted on the clock of the tracker** (2026-12-27, #238): `x-ratelimit-reset` is a time of
  GitHub, and the first version counted from the clock of this machine. Five minutes ahead, with four to wait, it found
  a wait that was already over: HERMES asked again every second for a minute, which GitHub answers with refusals and may
  punish ("may result in the banning of your integration"), and the page named a time in the past. The answer has its
  `Date`, so the difference holds on any machine. `Retry-After` is a duration and needs no clock.
- **What is left is read from the answers, and the limit of GitLab is a sum** (2026-12-27, #238). GitLab documents its
  `RateLimit-Limit` as brought back to one minute: 7,200 requests an hour show 120, and 1,400 left of them would look
  like more than the whole. `RateLimit-Observed` and `RateLimit-Remaining` count over the real period
  (`lib/gitlab/rack_attack/request_throttle_data.rb` of GitLab). Rejected: `GET /rate_limit` of GitHub, one request
  more, which GitHub itself advises against ("you should use the rate limit response headers instead"), and which GitLab
  does not have; a limit written in the profile, which the person would have to know and keep right. An older GitLab
  gives these headers with its refusals only: it is read as a tracker that says nothing.
- **`allowance` has no default** (2026-12-27, #238): a tracker put in front of another one, such as the lock of the dry
  run, would otherwise hide what it says, and the readings would take all of the limit without a word.
- **A label and an event of GitHub have the ID 0** (2026-12-26, #46): its query endpoint gives them no number, and
  nothing in HERMES reads these two. Rejected: a second read by REST for a number nobody uses.
- **Two reads, not one** (2026-12-23, #176): the hierarchy and the comments are separate operations so that a
  tracker that refuses the second leaves the first (`backlog.md` R19).
- **The family is read in one page** (2026-12-19, #141): 100 children at most, an error beyond, and the comments
  of the first 100 discussions, silently: a parent of a release has a handful of tasks, and a missing remark is
  seen in the draft, which is edited by hand anyway.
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
- **The shadow command builds its own connector, outside the lock of the dry run** (2026-12-24, #214): a connector
  built with a plan sends no write (R15), so the lock of `dry-run.md` R1, which would refuse every planned write
  while the mode is on, has nothing to hold back. The connector of the server stays the only one that can write, and
  the command touches neither the store nor the lock of a running HERMES: it can run beside it.
- **The record keeps the kinds of a refusal and the fingerprint of the description read** (2026-12-24, #214): the
  kinds are what A1 compares, as a message of the reference is never compared as text. The SHA-256 says, without a
  second copy of the text, whether both sides planned from the same description: an item edited between the two
  commands, or read differently, is reported as such and not as a difference of the guard. The planned bodies hold
  the descriptions: the file is its owner's alone and stays on the machine (decision 0006).
- **Two fixed labels that no project has** (2026-12-24, #214): the planned body is the same whether or not an item
  carries them, so the comparison does not depend on the project's labels. Rejected: options to name them, or the
  neutral line, one more way for the two commands to differ.
- **The plan answers a change with the live work item** (2026-12-18): nothing was written, so the tracker's state is
  the true answer; a caller that reads the result in a shadow run sees the item unchanged.
- **The in-memory connector lives in `conformance`** (2026-12-18), beside the synthetic tracker, so the tests of later
  slices can use it; it declares no attachment syntax, as it holds no attachments. Its capabilities are those of a
  tracker without labels or links, the shape of a request tracker (decision 0005's table).
- **The in-memory connector's details** (2026-12-18): a milestone ID that it does not hold removes the milestone, as
  0 does, and an assignee ID that it does not hold is left out; a change of a work item it does not hold fails with
  R5's "work item #<n> was not found (HTTP 404)".
- **The proxy and the certificates come from the environment, not from the profile** (2026-12-20, #179). WALL-E
  already follows these variables (`ci-robot.md` R7), a company machine already sets them for every other tool,
  and one rule for both binaries needs no key, no page and no diagnostic of its own. They are read at the start:
  the reference's "applied without a restart" (PRV-18) is dropped with its settings page, and the fixture
  `providers/proxyEnvironment.json`, which checks the environment the reference writes, is not replayed. Rejected:
  keys of the profile, which would hold the address of a company's proxy in a file meant to be shared.
- **No switch turns the verification of certificates off** (2026-12-20, #179): the reference has one (PRV-11); a
  company authority goes into `SSL_CERT_FILE` or the certificates of the machine instead.
- **A proxy that asks for a password is refused, not half supported** (2026-12-20, #179): the engine sends the
  `Proxy-Authorization` header to the proxy when it opens the tunnel, then again to the tracker inside it, which
  would hand the password of the proxy to the tracker. A `shortcut:` comment in `Network.kt` says what to change:
  the engine. A local relay that holds the password is the way meanwhile.
- **Pitfall: the image carries its own Java runtime**, whose certificates know no company authority: this is why
  the certificates of the machine come before those of the runtime.
- **The `providers` domain is not listed as started in the replay** (2026-12-18): its fixtures of later slices
  (`runEstimate`, `transitionDates`, `proxyEnvironment`) would fail the test; the replay of `errorDescription` is
  registered, so it runs anyway, and the domain joins the list with its last slice (`build.md` R9).
- **A request tracker is its own abstraction, not a delivery tracker with fewer capabilities** (2026-12-19, #91): a
  request is read by its ID, has a status in the tracker's words and a batch, and has no state, labels or milestone;
  folding it into `DeliveryTracker` would leave eleven functions that fail and a `WorkItem` half empty. Decision 0005's
  table keeps one row per notion for both kinds of tracker; each kind declares the capabilities that apply to it.
- **One capability, "sub-requests"** (2026-12-19, #91): the only read a request tracker may lack, and what its absence
  hides is the discovery of sub-requests (LNK-12). Custom fields need none: a tracker without them answers none. The
  in-memory connector declares nothing, so the refusal is exercised by a test and not only written.
- **One read per request of the tree** (2026-12-19, #91), as the reference: Redmine may nest the whole tree in one
  answer, but nothing in its documentation promises it, and the reads are bounded by the depth. The width has no
  bound, as in the reference: a tree of hundreds of sub-requests would mean as many reads.
- **`leafSubRequests` never answers the request itself** (2026-12-19, #91): the reference's client answers the request
  alone when it has no children, and its only caller then drops it. The rule lives in one place here.
- **The key's refusal keeps the delivery tracker's sentence** (2026-12-19, #91), "the token was refused (HTTP 401)":
  the user stores both secrets the same way, and one sentence serves both.
- **A token that a request cannot carry is refused before anything is sent** (2026-12-27, R5, R20), by one sentence for
  both secrets that says what to do. It does not name the page "Settings", since WALL-E prints it too. Rejected: taking
  the character out, which would send a token that nobody gave; HERMES only leaves out the white space around it
  (`skeleton.md` R8).
- **The shared HTTP rules are taken out of the GitLab connector** (2026-12-19, #91), into `Http.kt`: the derived
  client and the failure before any answer, so that R6 and R7 are written once. The mapping of a status to a message
  stays in each connector, since the messages name different things.
- **Nothing asks the role write lock yet** (2026-12-19, #91): the Redmine connector sends only `GET`, which the lock
  always lets pass (`guards.md` R11); the lock comes with its first write.
- **The profile names the tracker, the application resolves the key later** (2026-12-19, #91): the `requestTracker`
  object exists now so that the next parts of the slice read it; nothing in the application reads it yet.
- **Pitfall: Ktor's `HttpRequestRetry` retries on 5xx by default**: the connector sets `retryIf { false }` for
  answers, and its own condition for exceptions.
- **Pitfall: an engine's connect time-out fires before the 20 s one** (CIO has its own): its exception is a time-out
  too, neither retried nor described as "connect", so a silent host never takes 4 attempts.

- **Exclusive scoped labels are not a capability of the connector** (2026-12-23, #180): decision 0005 lists them
  among the capabilities that depend on the tracker's edition, with "exclusivity is enforced by HERMES" where they
  are absent. HERMES enforces it on every tracker instead of detecting them: the dependency run removes the labels
  of the scope of a label it adds (`dependencies.md` R20), which a tracker that has the rule would have removed
  anyway. No request tells the edition in a way that every version of the tracker answers, and a capability that
  nothing reads would describe no code. The synthetic tracker has the two editions (`skeleton.md` R18), so that the
  tests prove the same labels on both.

- **The message stays in English, and HERMES adds a sentence of its own** (2026-12-27, #350). The message of R5 is one
  line that a page, the history, the standard error and WALL-E share, in English by decision (`work-queues.md` R35);
  what to do about it (R46) is a text of the catalogue, which stands alone in the language of the profile. Rejected:
  translating the messages of R5 (the page and the standard error would no longer say the same, and the decision
  stands).
- **The words of the engine and of the decoder leave the message at its source** (2026-12-27, #350): a page showed
  "UnresolvedAddressException", the path of a class of Java, or 170 characters of an address after a time-out. They go
  to the standard error from the one place where a request fails, so every connector, read and write is covered, WALL-E
  included, and no text that reaches a page holds them. Rejected: a detail in the error, which each of the fifteen
  places that write a failure would have to add (one forgotten loses it).
- **R47 reads the text of the address, and never asks the tracker** (2026-12-27, #350): a save would wait for a network
  that is not there, with a token that is not typed yet. An address that it does not recognise is left alone, and one
  that it does is saved all the same: HERMES warns, the person decides. Rejected: refusing the save.
- **The writes have no line of R46** (2026-12-27, #350): the reading before them says what the network, the address and
  the token have, and a write that the tracker refuses is most often the role of the person there, which HERMES does not
  know.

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
     into the application's engine is a few lines if A4 is needed sooner. Done on 2026-12-20: R30 (#179).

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

Applied on 2026-12-19 (#91), with the request tracker's reads:

- **`skeleton.md`**: the profile table gains the `requestTracker` row, pointing here (R24).

Applied on 2026-12-27 (#264), with the writes of the GitHub connector:

- **`product.md`** R1 and R7: a GitHub repository is read-only until the product gives it the access "write"; the bounds
  of the agents, in its § Decisions.
- **`links.md`** R13, **`dependencies.md`** R17 and **`backlog.md`** R14: the links "relates to" are left alone on a
  tracker without "related links"; **`backlog.md`** R15: no start date on a tracker without "start dates".
- **`guards.md`**: the attachment references of GitHub, and where the list of the trackers that may be written is.
- **`skeleton.md`**: the row `deliveryTracker.provider`; **`feature-guide.md`** R3: the reason of a tracker that is only
  read.
