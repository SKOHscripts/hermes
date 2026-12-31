# Walking skeleton

_Role: the thinnest path through every layer, before any feature: the GitLab connector reads the work items of a
project, the application lists them on a page, and native WALL-E reads the same items (its command line is now
`ci-robot.md`'s), against a real tracker or against a synthetic one that tests and the demo share. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/WorkItem.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/DeliveryTracker.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/profile/Profile.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/profile/ExampleWords.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/gitlab/GitLabTracker.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/FakeGitLab.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/FakeGitLabServer.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/DemoData.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/HomePage.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Today.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Moved.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Token.kt`,
`profiles/profile.schema.json`,
`profiles/example.json`, `app/src/jvmMain/resources/simplelogger.properties`. Tests: `ProfileTest.kt`,
`ProfileFilesTest.kt`, `ExampleWordsTest.kt`, `GitLabTrackerTest.kt`, `FakeGitLabTest.kt`, `LaunchTest.kt`,
`TokenTest.kt`, `DemoTest.kt`, `WallETest.kt`, `PdfEarlyCheckTest.kt`._

Status: implemented on 2026-12-18; acceptance step A5 passed on 2026-12-18, and steps A2 and A4 passed with the owner
(#28); step A3 withdrawn; step A1 waits for a pipeline that runs WALL-E
([decision 0016](../decisions/0016-pipeline-script-may-stay.md)). The words of the example (R25) implemented on
2026-12-27 (#345). The first profile in French (a part of R24) and `--help` (R26) implemented on 2026-12-27 (#353).
The home page "Today" (R11, R35 to R38) implemented on 2026-12-28 (#246).
Tickets: #27, #246, #345, #353.

## 1. Business need

### Problem and goal

Every domain of Phase 5 crosses the same layers: a profile, a connector, the core's neutral model, a page of the
application, and native WALL-E in a pipeline. If one of these layers does not work (a native binary that cannot reach
the tracker from the pipeline image, a packaged application that cannot open a TLS connection, a profile format that
leaks the token), the first slice discovers it late and pays for it. The skeleton proves every layer once, read-only,
on the smallest useful behaviour, and runs the early checks of [decision 0003](../decisions/0003-technical-stack.md).

This spec is **transient**: its requirements move to the domain specs of Phase 5 as they are written (§ Out of
scope), and the build it relies on is durable, in [`build.md`](build.md).

### Users and roles

- **The owner** runs the application on their machine against the reference tracker (read-only), WALL-E in a pipeline
  of the work tracker, and the demo.
- **Contributors and tests** run the demo and the synthetic tracker. Roles, their rights and the login are in
  `roles-permissions.md`: until an administrator has a password, whoever can reach the loopback port of the
  application reads the page.

### Requirements

#### Reading the work items of a project

- **R1.** (moved to `providers.md` R1 on 2026-12-18)
- **R2.** (moved to `providers.md` R2 on 2026-12-18)
- **R3.** (moved to `providers.md` R3 on 2026-12-18)
- **R4.** (moved to `providers.md` R4 on 2026-12-18, where the connector's writes replace the refusal of every
  write)
- **R5.** (moved to `providers.md` R5 on 2026-12-18)

#### Profile

- **R6.** When the application loads a profile, it validates it and stops at the first load with every problem
  listed, one per line, as `profile <path>: <key>: <problem>`: a missing required key, a key the schema does not know
  (a `token` key among them, so no token can be written in a profile), a value of the wrong type or outside its
  bounds, or a file that is not valid JSON. The problem of a text that is not written as its key asks says how to
  write it, with an example: `forecast.extraHolidays[0]: expected a day, as 2027-05-15`; no problem shows a regular
  expression. A key that HERMES no longer uses is no problem, whatever its value: the profile loads, and the error
  output says `profile <path>: <key>: no longer used, it can stay`. There is one, `dependencies.requestLink` (`dependencies.md` R45).
- **R7.** HERMES commits the schema of a profile, `profiles/profile.schema.json`, and an example profile with invented
  values, `profiles/example.json`; the example is valid, and the schema and the application's validation accept and
  refuse the same keys ([decision 0006](../decisions/0006-instance-configuration.md)), but for a key no longer used
  (R6), which the schema does not have. The reference profile is never committed.
- **R25.** A word of the example is a value that `profiles/example.json` invents and that a profile still holds as the
  example writes it. When HERMES starts with a profile, one function of the core gives these words, each with its key,
  and the pages where they count say them: "Synchronise" (`dry-run.md` R4), "Links" (`links.md` R3) and those of the
  projected ends (`forecast.md` R16, R17, `weekly-report.md` R10). The demo runs on a profile of its own, and says
  none.
  - **The labels** of `dependencies.priorityScale`, `dependencies.blockedLabel`, `dependencies.fallbackState`,
    `requestTracker.versionLabelPrefix` and `priorities.arbitrateLabel`. Once a cached work item bears a label of one of
    these keys, or one that starts with the prefix, the key holds words of the project, and none of the example.
  - **The people and the days**: each stakeholder of `priorities.stakeholders`, by the name; each day of
    `forecast.extraHolidays`, and `forecast.holidayCountry` as long as one of these days stands beside it.
  - **The two addresses** of `dependencies`, which HERMES and WALL-E replace by themselves, whatever the file and the
    page "Settings" show, and which no page says: `workItemAddress` counts as absent, so that a description holds the
    number alone, which the tracker turns into a link; `requestAddress` is taken at the address of `requestTracker`.
    Without one it stays, since a number alone would lead to a work item.
  The page of the labels also names, by group, the words of the example in the steps and the themes that no work item
  bears, and its "Save" takes them out (`label-words.md` R9).

#### Token

- **R8.** When the application starts, it takes the delivery tracker's token from the environment variable
  `HERMES_DELIVERY_TRACKER_TOKEN` when it is set and not empty, otherwise from the system keyring (service "HERMES",
  account "<profile name>/delivery-tracker"). The white space around a token, line breaks included, is not part of it:
  HERMES leaves it out, and a value of white space only is no token. When neither holds one, or the keyring cannot be
  read, it says on its
  error output "no token for the delivery tracker of profile <name>: give it on the page "Settings", run `hermes token
  set` or set HERMES_DELIVERY_TRACKER_TOKEN" and, for an unreadable keyring, the keyring's error (CFG-03, keyring read
  only), then starts. Without a token, it asks nothing of the tracker (`providers.md` R5), and the home page says to
  whoever has "own settings" "The delivery tracker has no token, so HERMES reads nothing. On the page "Settings", check
  its address and its project and give its token.", with a link to that page: a token given there serves at once, or
  once HERMES restarts (`settings.md` R9). A token of the keyring that was given for another address than that of the
  profile is sent nowhere, and the start says so instead (`settings.md` R17). `hermes shadow` stops instead (`providers.md` R33). With a token, HERMES
  reads the project by itself once its pages answer (`storage.md` R28), and the home page says when the first refresh is
  still to be made (`feature-guide.md` R8). The guided tour waits for the token (`feature-guide.md` R15). The same
  service keeps, under the
  account "passphrase/<data directory>", the copy of the passphrase of an encrypted installation (`encryption.md`
  R10), which no start reads to open anything.
- **R9.** When the owner runs `hermes token set [--tracker NAME] [--profile PATH]`, HERMES reads one line from the
  standard input without echoing it when it is a terminal, stores it, without the white space around it, in the keyring
  under the account of R8, replacing any previous one, keeps the address of the tracker beside it (`settings.md` R18), and
  prints "Token stored in the keyring for profile <name>."
  `--tracker` names a tracker of a product that lists several (`product.md` R6). A line that is empty, or of white space
  only, stores nothing and stops with "empty token: nothing
  stored" (CFG-03, keyring write only).

#### The application

- **R10.** When the owner runs `hermes [--profile PATH] [--port N]`, HERMES loads the profile (default
  `$XDG_CONFIG_HOME/hermes/profile.json`, `~/.config/hermes/profile.json` when the variable is unset), resolves the
  token (R8), listens on 127.0.0.1 only (unless the network mode of `exports-and-sharing.md` R13 is asked), on
  port N, or else on the first free port from 8000 to 8019 (a restart keeps its port, `desktop.md` R13), and prints
  "HERMES <version> is running at http://127.0.0.1:<port>/work-items (profile <name>). Press Ctrl+C to stop." It
  reads nothing from the tracker before its pages answer (`storage.md` R28; DSK-02, loopback and port range only).
  Before it listens, it opens its local store (`storage.md` R14). While the dry run is on, by the choice kept or by `--dry-run`, a second line
  says so (`dry-run.md` R2, R3). A second launch on the same data folder starts nothing (`desktop.md` R3). An
  installation that is encrypted, or that has not said how it is protected, listens before it opens its store, and
  prints the line of `encryption.md` R1 or R9 in place of this one, which it prints when its store opens.
- **R11.** When `GET /` is requested, HERMES answers the home page "Today": the cards that say what waits (R35), then,
  in a folded panel "All the pages", one tile per page of the navigation, in
  its order and under the headings of the navigation (`application-theme.md` R4), with the name of the page, which
  links to it, one sentence that says what the page is for, and the first features of the page that the role can use
  as the installation stands, or why there is none (`feature-guide.md` R5); then a link
  "Documentation" to the documentation site. The panel is open when the page has no card, and opens without script. The
  tile of a page that the role
  may not read is not a link and names the right it needs (`roles-permissions.md` R11); a shared view has the tiles
  of its pages only (`exports-and-sharing.md` R11). Under the title, who may read the work items reads the project, its
  tracker and the last refresh (`application-theme.md` R10), or how far its first reading is (`storage.md` R38), then how far that of its history is (`storage.md` R26), one line for each tracker of a product, then those read long
  before the others (`product.md` R10). Beside the title stands a link to the table of all the features
  (`feature-guide.md` R1), and above the cards what moved (R35), then the banner of `desktop.md` R5, when it applies, then
  the card of the guided tour, when it is offered or waits, or a tip (`feature-guide.md` R15).
  The navigation of every page starts with "Today". Any path or
  method that no page answers gets 404 (CFG-12, CFG-33). The version stands at the foot of the page (R28).
- **R35.** The home page starts, under its title and before anything it offers, with what moved since last time
  (`machine-learning.md` R50): "What moved since <day of the week> <day>", then its lines. Last time is the last day on which
  HERMES recorded a forecast before the last one; under the lines, two links ask for another day, "last Friday" (`/?since=friday`) and "a week ago" (`/?since=week`),
  whose address can be kept. Anything else in `since` is last time.
  The home page then has a card for each heading of the navigation that has something to say, in the order of the
  navigation and named as it is, with the figures of R36, four at most. Each figure is a link to the place that shows the
  items it counts, and that place counts as many. A figure of zero is said in words under the figures of its card: "Nothing
  is overdue or at risk.". What the profile or the project cannot tell is neither a figure nor a sentence, and a heading that
  has neither has no card: "Report" and "Set up" have none.
- **R36.** The figures are, by card:

  | Card | Figure | It is there when | It leads to |
  |---|---|---|---|
  | Steer | "to start" | the profile says which states feed the queue "Next to start", or that an item without state is ready, and an open work item bears a state of the profile | that queue of "To do" (`work-queues.md` R40) |
  | | "open work items" | in place of "to start", when it is not there | "Work items" |
  | | "blocked" | the profile has `dependencies`, or it counts an item | the block of "To do" that holds them, the waiting list or the queue "After unblocking" (`work-queues.md` R17); "To do" when both do |
  | | "to categorise" | the profile has criteria (`categorisation.md` R10) | "Categorise" |
  | | "without a state" | in place of "to categorise", when the profile names states and asks for one, and an open work item bears one | the queue "To qualify" of "To do" |
  | | "not updated for <n> days" | in place of the two before, when neither is there | the panel "Backlog hygiene" of "Work items" (`backlog.md` R6) |
  | | "seen by HERMES" | the work items were read | "What HERMES sees" (`insights.md` R1) |
  | Deliver | "overdue" and "at risk" | an open release that has work left has a due date | the page of the release (`forecast.md` R17) when it is alone, else "Releases" |
  | | the next due date, with the name of its release | an open release that has work left is due today or later | the page of that release |
  | Connect | "writes held back" | an operation of this start was held back or waits to be confirmed, and no synchronisation started since | the page of what was held back (`dry-run.md` R8) |
  | | "requests without my rating" | a request of "Links" has a rating of the owner | "Links", on the requests that remain and that the owner did not rate |
  | | "last synchronisation" | the project was synchronised | "Sync log" |

  - "blocked" counts the items of the waiting list and those of the queue "After unblocking", which the queue limit
    cuts and does not uncount: "No work item marked as blocked is waiting." says that both are empty. An item that
    waits for another without the blocked state is in neither: "To do" says what blocks it, on its own line.
  - Under the figures of "Steer", the fact of the first insight is said in one sentence, as "What HERMES sees" says
    it, one that counts over many work items only when there is no other (`insights.md` R3). Who may not read the work
    items has neither this figure nor this fact (`insights.md` R14).
  - "overdue" and "at risk", the words of the risk on every page (`forecast.md` R13), say the names of their releases, three at most, and leave out a closed release. The risk is the
    one that the page of the release says: read on the corrected dates when there are any, never on a shared view
    (`forecast.md` R13).
  - The next due date says what the page of the release reads first (`forecast.md` R17): the corrected cautious date with
    its slip and the corrected chance, under the names that they have there (`machine-learning.md` R64, R65). Without
    corrected dates, and on a shared view, it says the projected end, with its slip, and the chance of the trials to be
    done by the due date; without a pace, that the end is not determined, and without a trial, no chance.
  - "last synchronisation" says when the last one started and, in red, how many of its lines failed.
- **R37.** A figure whose page the viewer may not read, or that a shared view does not have, is not there, nor is its
  sentence; so is what moved, whose pages one right opens, and which a shared view does not have. In a product of several
  trackers, a figure adds up those of the trackers that its page covers (`product.md` R43, R48), and those of "To do" are the counts of its one list (R45 there): "to start" when the profile of one of
  these trackers says what is ready, "blocked" when one has conventions of dependencies or something is blocked,
  "without a state" for the work items of the trackers that ask for a state and have a work item that bears one, on the
  list of these trackers alone when there are others. A figure of "To do" leads to the part of the list that it counts
  when it is in one part only, and to the page otherwise. When no open work item bears a state of the profile and
  nothing else on the page asks for something (the sentence of a missing token or of a project never read, a failure,
  the banner of the applications menu, the tour, a tip), the sentence of "To do" that says so stands above the cards,
  with its link to the page of the labels (`label-words.md` R2).
- **R38.** The home page reads no tracker. What its figures count in the work items is kept in memory until the cache,
  the past of the releases (`machine-learning.md` R64), the settings of "To do" (`work-queues.md` R17: what waits, and
  what is after unblocking, depend on its limit) or the day changes, and is counted again in the background within 10
  seconds of a change, as the insights are (`insights.md` R6). A card that cannot be counted is left out, the reason goes to the error output, and the rest of
  the page is there.
- **R28.** Every page ends with "HERMES <version>", the version in the monospace (`application-theme.md` R12), and
  a link "All releases" to the releases of HERMES on GitHub, which only a press follows. It is the same in a demo and
  in a shared view, and names neither a profile nor a folder.
- **R12.** (moved to `backlog.md` R1 on 2026-12-19, where the page reads the cache)
- **R13.** (withdrawn on 2026-12-19: the page reads the cache, and a tracker that cannot be read is the notice of a
  failed refresh, `work-queues.md` R25)
- **R14.** When the owner runs `hermes --demo [--port N]`, HERMES starts the synthetic trackers of City Library, its
  invented project (`demo.md` R1), each on a free loopback port, loads the profile of the demo with their addresses and the token
  "demo-token", then starts as in R10, after a line for each tracker (`demo.md` R11). Its local store is in a temporary folder
  (`desktop.md` R19), refreshed once
  (`storage.md` R15). Its dry run starts off, unless `--dry-run` is given (`dry-run.md` R2, R3).

- **R34.** Every page of a demo that has the header says so there, by the chip "Demo" and its sentence "This is the
  demo: its project is invented, and what you change here is gone when it stops."
- **R24.** When the owner runs `hermes` without `--profile` and the default path of R10 holds no file, HERMES writes the
  example profile (R7) there, creates its folders, prints "No profile yet: the example is copied to <path>. Change it on
  the page "Settings"." and starts with it. On a system in French, this copy has `"language": "fr"` (`work-queues.md`
  R35): the first of the variables `LC_ALL`, `LC_MESSAGES` and `LANG` that is not empty names it. It never replaces a
  file, nor changes the language of one. When the file cannot be written, it stops (exit 2)
  with "profile <path>: cannot be written: <cause>". No other command creates a profile.
- **R26.** When the command line of `hermes` holds `--help`, whatever else it holds, HERMES prints the usage, the
  commands of § Interfaces, on the standard output, does nothing else and exits 0.

#### WALL-E

- **R15.** (moved to `ci-robot.md` R1, R3 and R6 on 2026-12-18, where WALL-E runs the dependency run)
- **R16.** (moved to `ci-robot.md` R2 and R6 on 2026-12-18, where WALL-E writes)
- **R17.** (moved to `ci-robot.md` R7 on 2026-12-18)

#### The synthetic tracker (mock connector)

- **R18.** HERMES has a synthetic GitLab tracker that answers the requests of `providers.md` R1 the way GitLab does
  (`GET <api>/projects/<project>/issues` with `state`, `per_page` from 1 to 100, 20 by default, `page`, and the
  headers `X-Page`, `X-Per-Page`, `X-Next-Page`, and `X-Total` and `X-Total-Pages` up to 10,000 items, left out
  above as GitLab does, each work item with its description, labels, milestone, assignees, author, creation date, last update and due
  date), the members of a project (`GET .../members/all`), the writes of a milestone (`POST .../milestones` and
  `PUT .../milestones/<id>`, `providers.md` R25), and those of the dependency run (`dependencies.md` R15 to
  R22): one work item (`GET` and `PUT` of `.../issues/<n>`, the PUT applying `description`, `add_labels`,
  `remove_labels`, `milestone_id`, 0 removing the milestone, `assignee_ids`, the IDs of members, and
  `state_event`, "close", dated at the time of the request, or "reopen", which takes that date away; a test can
  give it exclusive scoped labels, the PUT then leaving the labels of `dependencies.md` R40, and without them every
  label added stays beside the others), the
  name of a project, the rights of the token and the number of work items, which the test of a tracker reads
  (`settings.md` R20), its links (`GET` and `POST` of `.../issues/<n>/links`, a new link answered from both sides, and `DELETE` of
  `.../links/<link ID>`), the milestones (`GET .../milestones`, paged as the items), the labels of a project,
  those its work items bear and those created (`GET .../labels`, paged as the items; `POST` of a `name` and a
  `color`, 409 for a name taken; `PUT .../labels/<name>` of a `new_name` and `DELETE .../labels/<name>`, the work
  items following, 400 for a new name taken; `providers.md` R27), the query endpoint (`POST /api/graphql`, `providers.md` R28: the family a work item
  was given, else the work item alone, else no node, and no project when it is unknown; the two paged reads of
  `providers.md` R31 and R32, by the name of their query, "Hierarchy" or "LastComments": the work items of the
  project and the tasks it was given, each with its parent, or its issues with their 20 last notes, by pages of 100
  whose cursor is the count already given, and an error for a query that a test sets to fail; a query there is no
  write attempt, and another document is answered with an error), the uploads of a project
  (`GET .../uploads/<32 hexadecimal digits>/<file>`, answered as bytes, `providers.md` R29), and the comments of a work
  item that the reminders read and add (`providers.md` R26: `GET .../issues/<n>/notes`, paged as the items, each
  with its `body` and whether it is a `system` one, and `POST` of a `body`, answered 201), and the history of a
  work item (`providers.md` R8: `GET .../issues/<n>/resource_label_events` and `.../resource_milestone_events`,
  paged as the items, each event with its `id`, its `action`, `add` or `remove`, its `created_at` and its label
  or milestone; empty until a test gives some). It answers only to the token
  it was given (401 otherwise), with 404 for an unknown project, work item or link, and 405 for a method a path does
  not take; it counts every request with a method other than GET as a write attempt, and records each write it
  applies (method, path, body), as the connector's plan mode does (`providers.md` R15). Tests use it in memory, without a socket; the demo (R14) and the native tests of WALL-E use it over HTTP on
  127.0.0.1. Tests can make it answer a given status, a malformed body, a redirection, or pages that never end
  (PRV-13, the subset the skeleton reads).
- **R19.** For the tests and WALL-E, the synthetic tracker holds the small project `example-group/example-project`, invented too, which
  `hermes --demo` served until 2026-12-31 (`demo.md` R3), with 12
  work items numbered 1 to 12, 8 open and 4 closed, whose titles describe building HERMES itself, and whose open
  items carry the labels of the example profile, assignees, dates and blockers, so that the "To do" page
  shows several queues, one item almost finished and one after unblocking among them, a waiting group and
  inconsistencies (`work-queues.md` R22), and "What HERMES sees" one insight, a work item that holds three others
  (`insights.md` R1); ten of the items
  have one of two milestones and every item its last update day, so that the page of work items has filters to try
  and a hygiene panel to read (`backlog.md` R2, R6); one open item bears the flag label of the example profile, so
  that the report has an item to raise (`weekly-report.md` R9); work item 1 has a comment, an image among the uploads of the project and two child tasks that are
  not in the backlog, so that a release note has sections to edit and an image to embed (`release-notes.md` R6, R14),
  and work item 3 is a child of work item 2, so that the inventory has a child, two tasks and a last comment to list
  (`backlog.md` R20); the project has those two milestones and three members, so that
  an item can be edited (`backlog.md` R8); the application starts on it with seven links of its requests already recorded, as a
  synchronisation would have left them, so that the page of links has figures, filters and groups to show
  (`links.md` R17 to R19): one waits for an arbitration, its ratings far apart (`links.md` R23), one was arbitrated and
  has no work item yet, one targets the work item that is past its due date, one is to close, one reopened and one done
  (`links.md` R16); the ratings are those of the three invented stakeholders of the example profile, the requests those
  of two invented teams; the blocker of one work item is one of these requests, which "To do" then names; tests add their
  own generated projects. The same data feeds the tests of the application and those of WALL-E, so the
  application and WALL-E are shown to read the same items.
- **R20.** In every test of this spec, the synthetic tracker records zero write attempts, WALL-E's dry run on the demo
  project included.
- **R22.** When the application starts on the project of R19, it also has a synthetic request tracker (`providers.md` R23) on 127.0.0.1, with
  the key "demo-key", holding invented requests: 4021, with the sub-requests 4022 and 4023, and 4024, resolved, each
  with the followed field of the example profile, and 4025 to 4031, one for each link of R19; 4021 to 4024 are
  left unlinked, to be linked by hand. The profile of those tests names it, with the steering section on
  (`links.md` R27), which the example profile leaves off, so that
  a link can be recorded and synchronised (`links.md` R8, R9). The requests of the demo are those of `demo.md`.
- **R21.** When a request reaches the application with a `Host` header that names neither `127.0.0.1` nor
  `localhost`, whatever the route, HERMES answers 403 and does nothing: a page of another site whose name is made to
  resolve to the loopback address (DNS rebinding) reads no page and sends no form. The network mode adds the
  names of the machine (`exports-and-sharing.md` R13).
- **R23.** Every answer of the application, whatever the route and the answer, forbids a page of another site to
  show it in a frame (`Content-Security-Policy: frame-ancestors 'none'` and `X-Frame-Options: DENY`): a click meant
  for that other page would otherwise press a button of HERMES laid over it. HERMES shows none of its own pages in
  a frame.

### Business rules and data

- **Work item** and **reading GitLab**: moved to `providers.md` with R1 to R5 on 2026-12-18.
- **Profile** (JSON, the keys the skeleton reads; every other key is refused):

  | Key | Type | Required | Rule |
  |---|---|---|---|
  | `$schema` | string | no | ignored; lets an editor find the schema |
  | `name` | string | yes | 1 to 64 characters, `[a-z0-9-]`, starting with a letter or a digit; names the keyring account |
  | `language` | string | no | `en` (the default) or `fr`: the language of the pages (`work-queues.md` R35) |
  | `deliveryTracker.provider` | string | yes | `gitlab`, or `github`, which HERMES only reads when it is named here: `product.md` R1 gives it the right to write |
  | `deliveryTracker.apiUrl` | string | yes | an absolute `http` or `https` address with a host, without query or fragment, such as `https://gitlab.example.org/api/v4`; a trailing `/` is removed |
  | `deliveryTracker.project` | string | yes | 1 to 255 characters: a numeric project ID or a path such as `group/project`; `owner/repository` for `github` |
  | `deliveryTracker.refreshAfterHours` | whole number | no | 0 or more: the age, in hours, from which HERMES refreshes the data of this tracker by itself; 24 without it, never with 0 (`storage.md` R28) |
  | `product` | object | no | the trackers of a product, in place of `deliveryTracker` and `requestTracker`, whose keys and rules are in `product.md` § Interfaces (R1) |
  | `notDelivered` | list of strings | no | the labels of a closed work item that was not done (`product.md` R12), each of 1 character at least; none by default |
  | `dependencies` | object | no | the settings of the dependency run, whose keys and rules are in `dependencies.md` § Interfaces (R25) |
  | `workQueues` | object | no | the steps of the workflow as the work queues read them, whose keys and rules are in `work-queues.md` § Interfaces (R21) |
  | `requestTracker` | object | no | the request tracker, whose keys and rules are in `providers.md` § Interfaces (R24) |
  | `forecast` | object | no | the holidays the projections skip, whose keys and rules are in `forecast.md` § Business rules and data (R15) |
  | `backlog` | object | no | what the page of work items watches, whose keys and bounds are in `settings.md` R8 |
  | `weeklyReport` | object | no | the label of the work items to raise, whose key and rule are in `weekly-report.md` § Business rules and data (R9) |
  | `learning` | object | no | the record of the history of the work items, on without it, whose keys and rules are in `machine-learning.md` § Settings (R36) |
  | `priorities` | object | no | the stakeholders who rate the requests, their owner, the steering block and the label to arbitrate, whose keys and rules are in `collaborative-priorities.md` § Business rules and data (R1) |

- **How a text is written**: a rule that has a pattern has what it expects in words and an example, and the problem of a
  text that it refuses says these two, never the regular expression (R6). A required list whose rule sets no minimum may
  be `[]`.
- **Example profile**: `name` "example", `apiUrl` "https://gitlab.example.org/api/v4", `project`
  "example-group/example-project".
- **WALL-E's variables** keep the reference's names, so the pipeline needs no change at cutover: `CI_API_V4_URL` and
  `CI_PROJECT_ID`, set by GitLab CI, and `GITLAB_TRIAGE_TOKEN`, a masked variable of the project.
- **Exit codes**: 0 success; 2 usage, configuration or read error, for `hermes` and `wall-e`, as in the reference
  (`main` of its triage script).

### Errors and edge cases

- **No profile file** at the path that `--profile` names, or at the default path for a command that is not a start
  (`token set`, `import`, `shadow`, `--check-keyring`): HERMES stops (exit 2) with "no profile at <path>: start
  HERMES once without --profile, which writes a first one, or run hermes --demo" (R24).
- **All ports 8000 to 8019 busy**: exit 2, "no free port from 8000 to 8019: use --port". **`--port N` busy**: exit 2,
  "port N is in use". `--port` outside 1 to 65535: exit 2.
- **Profile valid but project unknown, token refused**: the application starts; a refresh says why it failed
  (`work-queues.md` R25).
- **Keyring service absent** (no Secret Service, as in CI): R8 falls back on nothing; the environment variable is the
  way to run without a keyring.
- **A huge project**: 10,000 work items, 100 pages, are read and listed; one more is the error of R2. The page is not
  paginated.
- **Titles with control characters or markup**: shown as text on the page (`backlog.md` R4); WALL-E prints no title any more
  (`ci-robot.md`).
- **A tracker that does not answer**: the page answers within 20 s per page read, with the error of R5.
- **`TRIAGE_DRY_RUN`**: read again by WALL-E since the CI robot slice (`ci-robot.md` R2, BOT-06).

### Non-functional requirements

- **Token.** The token is never written to the standard output, the standard error, a log, a page, an error message or
  a file by HERMES; the profile cannot hold it (R6). Tests run with a recognisable token and search every output for
  it.
- **Logs.** The application logs at the WARN level and above, without the request log of the server, so no request
  header is ever logged.
- **Network.** The application listens on 127.0.0.1 only. Tests reach no host other than 127.0.0.1 (`build.md`).
- **Performance.** With the synthetic trackers on loopback, `/work-items` for the demo answers in under 1 s,
  and WALL-E's dry run on the project of R19 finishes in under 2 s, process start included. With 10,000 work items in the
  cache, the home page answers in under 3 s when nothing has counted its figures yet, and in under 200 ms afterwards.
  Measured on 2026-12-28: 1.0 s in a program that has just started, 0.4 s in one that has run, then 8 ms.
- **Accessibility.** The page is plain HTML with `lang="en"`, a `<caption>` on the table and header cells with
  `scope="col"`, and a viewport line. Its look is the suite's theme (`application-theme.md`).

### Success criteria

- R6: `ProfileTest.kt::decodesAValidProfile`, `ProfileTest.kt::listsEveryProblem`,
  `ProfileTest.kt::refusesUnknownKeysAndToken`, `ProfileTest.kt::saysHowToWriteEachText`,
  `ProfileTest.kt::acceptsAKeyNoLongerUsed`, `ProductProfileTest.kt::acceptsAKeyNoLongerUsed`, and at start-up
  `LaunchTest.kt::stopsOnInvalidProfile` and `LaunchTest.kt::saysThatAKeyIsNoLongerUsed`.
- R7: `ProfileFilesTest.kt::exampleProfileIsValid`, `ProfileFilesTest.kt::schemaMatchesValidation`.
- R25: every word of the committed example, by key (`ProfileFilesTest.kt::exampleWordsAreThoseOfTheFile`); a value
  replaced, a part of a list, a label that a work item bears, the country without its day, a profile that was not
  compared (`ExampleWordsTest.kt::givesTheWordsStillHeld`); the two addresses, with and without a request tracker, and
  those that somebody wrote (`ProfileTest.kt::replacesTheAddressesOfTheExample`), then in what a first start writes to
  its tracker (`LaunchTest.kt::writesNoAddressOfTheExample`) and in what WALL-E writes
  (`WallETest.kt::writesNoAddressOfTheExample`); the silence of the demo (`DemoTest.kt::saysNoWordOfTheExample`).
- R8: `TokenTest.kt::environmentWinsOverKeyring`, `TokenTest.kt::saysThatTheTokenIsMissing`,
  `HomePageTest.kt::saysThatTheTokenIsMissing`, `LaunchTest.kt::startsWithoutProfileNorToken`; the white space around a
  token (`TokenTest.kt::leavesOutTheWhiteSpaceAroundAToken`).
- R24: the example copied, its pages open, a token typed there taken at once and by the next start, which leaves the
  profile as it is (`LaunchTest.kt::startsWithoutProfileNorToken`); the system in French, its three variables, and a
  profile in English that stays so (`LaunchTest.kt::writesTheFirstProfileInFrench`);
  nothing created by the other commands nor for a `--profile` that names
  no file, and a folder that cannot be written (`LaunchTest.kt::stopsOnInvalidProfile`).
- R26: alone, after a command and beside an unknown option (`LaunchTest.kt::printsTheUsage`).
- R9: `TokenTest.kt::setStoresWithoutEcho`, `TokenTest.kt::emptyLineStoresNothing`,
  `TokenTest.kt::leavesOutTheWhiteSpaceAroundAToken`.
- R10: `LaunchTest.kt::listensOnLoopbackInPortRange`, `LaunchTest.kt::stopsOnInvalidProfile`,
  `LaunchTest.kt::refusesUnknownOptions`.
- R28: the foot of a page with its header, of one without, and of a shared view, in both languages
  (`HomePageTest.kt::saysTheVersionAtTheFootOfEveryPage`).
- R11: the tiles in the order of the navigation, under its headings, with the first features of their page, the tile
  of a page that a role may not read, the tiles of a shared view, the links to the features and to the documentation,
  in a panel that is open without a card
  (`HomePageTest.kt::showsTheHomePage`) and closed under the cards, with the line under the title
  (`TodayTest.kt::everyFigureIsTheOneOfItsPage`); the unknown paths
  (`BacklogPageTest.kt::othersAreNotFound`).
- R35: what moved, above the cards, by the day that the address asks, neither for a role that may not read the releases nor
  on a shared view (`MovedTest.kt::theHomePageStartsWithWhatMoved`); a product of two trackers
  (`MovedTest.kt::namesTheTrackersOfWhatMoved`); a first day, and a base that counted otherwise
  (`MovedTest.kt::saysWhyNothingIsCompared`).
- R35, R36: the link of every figure is followed, and the place it names counts as many: on a profile that says
  everything (`TodayTest.kt::everyFigureIsTheOneOfItsPage`) and on one of a name and a tracker
  (`TodayTest.kt::aShortProfileHasItsFigures`); zero in words, and what is not said without a due date or before the
  first refresh (`TodayTest.kt::saysInWordsThatNothingWaits`); several releases overdue or at risk, a closed one aside
  (`TodayTest.kt::severalReleasesLeadToTheirList`).
- R36: what waits after unblocking counted as blocked, in its own block or with the waiting list
  (`TodayTest.kt::countsWhatIsAfterUnblockingAsBlocked`, `TodayTest.kt::followsTheSettingsOfToDo`); the next due date with
  the corrected date and chance of the page of the release, once its past is read, and never on a shared view, and the
  releases at risk by the same dates (`CorrectedDatesPageTest.kt::theHomePageSaysWhatThePageOfTheReleaseReadsFirst`).
- R37: the same for a product of two trackers (`TodayTest.kt::severalTrackersAreAddedUp`), one of which has
  no work item that bears a state (`TodayTest.kt::countsWhatLacksAStateWhereOneIsBorne`), and for a role of each right
  and a shared view, which has nothing of what HERMES sees (`TodayTest.kt::aViewerHasTheFiguresOfTheirPages`); the
  sentence about the labels, for who may change them (`TodayTest.kt::asksForTheLabelsWhenNothingElseIsAsked`) and after
  each other thing that asks (`TodayTest.kt::theLabelsWaitForWhatElseIsAsked`).
- R38: a change of the cache and of the links, and links that cannot be read
  (`TodayTest.kt::followsTheCacheAndLeavesOutWhatFails`); a setting of "To do" (`TodayTest.kt::followsTheSettingsOfToDo`);
  the past of the releases (`CorrectedDatesPageTest.kt::theHomePageSaysWhatThePageOfTheReleaseReadsFirst`); the time on
  10,000 work items (`TodayTest.kt::opensWithinItsBudgetOnTenThousandWorkItems`).
- R14: `DemoTest.kt::demoServesTheDemoProjectOverHttp`.
- R15 to R17: moved to `ci-robot.md`; Ktor's CIO server serves no TLS on linuxX64, so a real handshake is still
  proven by acceptance step A1.
- R18: `FakeGitLabTest.kt::paginatesLikeGitLab`, `FakeGitLabTest.kt::checksTheToken`, `FakeGitLabTest.kt::writesMilestones`,
  `FakeGitLabTest.kt::writesLabels`, `FakeGitLabTest.kt::answersTheQueryEndpoint`, `FakeGitLabTest.kt::answersThePagedQueries`,
  `FakeGitLabTest.kt::servesTheUploadsOfAProject`,
  `FakeGitLabTest.kt::countsWriteAttempts`, `FakeGitLabTest.kt::appliesTheWritesOfTheRun`,
  `FakeGitLabTest.kt::closesAndReopensAWorkItem`,
  `FakeGitLabTest.kt::keepsTheCommentsOfAWorkItem`, `FakeGitLabTest.kt::keepsTheHistoryOfAWorkItem`,
  `FakeGitLabTest.kt::replacesTheLabelsOfAScope`.
- R34: `DemoTest.kt::demoShowsItsLinks`.
- R19: `DemoTest.kt::demoServesTheDemoProjectOverHttp`, `DemoTest.kt::demoShowsItsLinks`, `WallETest.kt::dryRunReadsTheDemoItems`.
- R22: `DemoTest.kt::demoSynchronisesALink`.
- R20: `DemoTest.kt::demoServesTheDemoProjectOverHttp`,
  `WallETest.kt::dryRunReadsTheDemoItems`, each ending with zero write attempts.
- R21: on the running application, a request whose `Host` is another name answers 403 on a page, on a form and on
  an unknown path, and `127.0.0.1` and `localhost` are served (`LaunchTest.kt::refusesAHostThatIsNotLoopback`).
- R23: a page, a form, a file of the theme, an unknown path and a refused host all carry the two headers
  (`LaunchTest.kt::noAnswerIsShownInAFrame`).

#### Acceptance steps (early checks of decision 0003)

Each step is run once, after the implementation is merged and before the cutover (#28). Only its verdict and the facts
that are not private (versions, pass or fail, which library was missing) are written in #28; logs, addresses, image
names and item titles of the work environment are never committed or posted.

- **A1. Native WALL-E in the target pipeline image.** The owner takes `wall-e-linux-x64` from a green run (the
  artefact of `build.md` R8, or the release file) into a scratch project of the work tracker, and runs one manual job
  in the image the CI robot will use, with `GITLAB_TRIAGE_TOKEN` set and the proxy variables the runners have:
  `ldd ./wall-e; ./wall-e --version; ./wall-e --dry-run --profile <profile>`. **Pass**: `ldd` finds every library,
  `--version` prints the version, and the dry run exits 0 or 1 with a count equal to the number of issues of the project
  (the reference's triage dry run prints the same count, "<n> issue(s)"). If it fails on the certificate, the same job
  with `SSL_CERT_FILE` set to the image's bundle decides whether `ci-robot.md` R7 is enough. **The owner provides**, at that time: the image, how the
  binary may reach the pipeline (copied by hand, or downloaded from GitHub if the network allows), the proxy
  variables, and the place of the company CA bundle. The verdict also ticks the native point of decision 0003 and
  records how WALL-E is linked. Each change proves the public part of this step: WALL-E starts in the images of
  pipelines and verifies a public server's certificate (`continuous-integration.md` R10, 2026-12-27); the step itself,
  on a real project, behind the runners' proxy and with the company authority, is not run. CI also proves, in the image of
  the job, that WALL-E goes by a proxy that asks for a password and trusts an authority given in `SSL_CERT_FILE`, both
  made for the run (`continuous-integration.md` R11, 2026-12-29, #341): the proxy and the authority of a company stay
  for this step. Since [decision 0016](../decisions/0016-pipeline-script-may-stay.md) the cutover does
  not wait for this step: the owner's project keeps its script, and the first pipeline that runs the binary runs it.
- **A2. OpenHTMLtoPDF with an embedded `data:` image.** `PdfEarlyCheckTest.kt::rendersEmbeddedDataImage`, in the
  tests of `reports`, renders a synthetic release-note-like HTML page (headings, a table, a PNG in a `data:` URI) to
  PDF and checks with PDFBox that the PDF has one page or more and exactly one image of the PNG's size. Then the owner
  runs the same test locally with `HERMES_PDF_SAMPLE=<an HTML release note exported from the reference>`; the test
  writes `reports/build/pdf-sample.pdf`, which the owner compares with the reference's PDF on content (sections, order,
  images), not pixels ([plan](../plan/README.md), Risks). **Pass**: the test is green and the owner's comparison finds
  the same content.
- **A3. The Gradle build on a work machine.** Withdrawn by the owner on 2026-12-27: HERMES is installed from the
  archive of its release, and nobody builds it on a work machine.
- **A4. The thin path on the real tracker.** On the owner's machine, `hermes token set` with a read-only token, then
  `hermes` on the reference profile's project (a profile holding only the keys above): the page lists the project's
  work items, and their count equals the reference implementation's for the same project. If the work network needs a
  proxy or a company CA for the application, the variables of `providers.md` R30 give them.
- **A5. The versions of Kairos.** The keys of `gradle/libs.versions.toml` shared with Kairos's
  `kmp/gradle/libs.versions.toml`, the Gradle wrapper and the Java version are compared with Kairos's `main` on the day
  of the implementing pull request. **Pass**: equal, or the difference is a Kairos change of the same week, then
  followed in a pull request of its own (`build.md` § Business rules).

### Out of scope / deferred

Each part of this spec moves to the domain spec written for it in Phase 5; the requirement is then marked "(moved to
`<spec>` Rn on YYYY-MM-DD)" here, and its tests' KDoc cite the new spec. When nothing is left, this spec is marked
withdrawn in the index.

- R1 to R5: moved to `providers.md` on 2026-12-18, with the rest of PRV-01, capabilities
  ([decision 0005](../decisions/0005-provider-capabilities.md)) and retries; the cache and the proxy and TLS settings
  (PRV-11) are slices of their own there. R18 to R20 stay here: the synthetic tracker serves the reads of
  `providers.md` R1 and the requests of the dependency run; they move to `providers.md` with the slice that makes it
  serve the rest of PRV-13.
- R6 to R9: the settings page, the secrets and the keyring diagnostic are in `settings.md` (CFG-02, CFG-03,
  CFG-04), and the roles and the login in `roles-permissions.md` (CFG-06).
- R10 to R14: opening a window (DSK-03), reopening a running instance (DSK-02) and quitting (DSK-05) are in
  `desktop.md`; the suite's theme is in `application-theme.md`.
- R15 to R17: moved to `ci-robot.md` on 2026-12-18, with `TRIAGE_DRY_RUN` and write mode (BOT-06), the dependency
  run (BOT-02) and the caps (BOT-05); the reminders (BOT-04) are its R8 to R17.
- **Capabilities**: the skeleton's connector does one thing, reading work items, which every connector must do
  (decision 0005), so it declared nothing; the declaration is `providers.md` R9.
- **An in-memory connector with capabilities different from GitLab's**: `providers.md` R16; the synthetic tracker of R18
  is a fake tracker behind the real connector, not a second connector.
- **The network sharing mode** (DSK-07), which the host rule of R21 allows: `exports-and-sharing.md` R13.

## 2. Technical solution

### Design

- **`core`** (commonMain): `WorkItem`, `DeliveryTracker` and `TrackerException` are in `providers.md`; `Profile`,
  `DeliveryTrackerSettings`, `PROFILE_RULES` (the profile table as data: key path, type, required, pattern with its
  words and an example, minimum and maximum length, allowed values, and for a whole number its minimum and its maximum)
  and `parseProfile(text: String): Profile`, which checks the parsed JSON against `PROFILE_RULES` (unknown keys refused,
  `$schema` allowed), collects every problem into a `ProfileException`, then decodes with kotlinx.serialization; `Profile.retired` names the keys of `RETIRED_KEYS` that the file holds, which the
  application and WALL-E say as they load it. `ProfileFilesTest.kt::schemaMatchesValidation` compares `PROFILE_RULES`
  with the schema's `properties`, `required`, `type`, `pattern`, `minLength`, `maxLength`, `enum`,
  `additionalProperties`, and for the `dependencies` and `workQueues` objects `items`, `minItems` and `maxItems`, and
  for the whole numbers of `categorisation.reminders` `minimum`.
- **`providers`** (commonMain): `GitLabTracker`, in `providers.md`. The page builds it with the `HttpClient` of CIO,
  without a logging plugin and without managed regions: it only reads. WALL-E's is in `ci-robot.md`.
- **`conformance`** (commonMain): `FakeGitLab(token: String)`, a pure request handler over an in-memory state
  (projects, work items, milestones, links, counters of the requests and of the write attempts, writes applied, fault
  switches), whose
  `handle(method, path, query, privateToken, body)` the server calls with the body of a write; `FakeGitLabServer.start(fake, port = 0)` serves it with
  Ktor's CIO server on 127.0.0.1 and returns its address; `DemoData` fills the project of R19, `CityLibrary` that of the demo (`demo.md` § Design). Tests in memory wrap
  the handler in Ktor's `MockEngine`.
- **`app`** (jvmMain): `Main.kt` parses the command line (R9, R10, R14, `--version`) in `launch(args, env, keyring,
  out, err, readToken)`, which returns an exit code or the running server, so tests call it without a process, and
  starts the Ktor CIO server; `main` reads the token line with `System.console().readPassword` on a terminal and as a
  plain line otherwise. `Token.kt` resolves and stores the token through a `Keyring` interface (get, set), implemented
  with java-keyring (`SystemKeyring`) in the application and in memory in `TokenTest.kt`, since CI has no Secret
  Service (R8, R9); `HomePage.kt` holds the home page, and `HEADINGS` of `ToDoView.kt` the headings and the pages
  of the navigation (R11). `Today.kt` counts the figures of its cards with the functions of the pages that they lead to
  (R35 to R38): `toDoModel`, `toCategorise`, `backlogHygiene`, `releases`, `heldBack` and `Insights.seen`; the loop
  that computes the insights again counts them too (`followInsights`). The first profile and that of `--demo` are read from the image's resources, copied from
  `profiles/example.json` and `profiles/city-library.json` at build time (`demo.md` § Design). SLF4J
  simple, configured at WARN in `simplelogger.properties`. A free port is found by binding a socket to it first.
  `KnownHosts`, a Ktor plugin of `Main.kt` installed before the pages, refuses the other hosts (R21) and adds to
  every answer the two headers that forbid frames (R23).
- **`wall-e`**: moved to `ci-robot.md` § Design.
- **`reports`**: the PDF of a release note (`release-notes.md` § Design), the workbook of the priorities
  (`collaborative-priorities.md` § Design) and the test of A2, which parses the HTML
  with jsoup before OpenHTMLtoPDF (`build.md` § Decisions); its test task declares `HERMES_PDF_SAMPLE` as an input,
  so a new sample reruns it.

### Data model and migrations

None: nothing is stored.

### Interfaces

| Command | Effect |
|---|---|
| `hermes [--profile PATH] [--port N] [--network] [--no-window] [--dry-run]` | Serves the pages (R10), for other machines too (`exports-and-sharing.md` R13), in a window unless told not to (`desktop.md` R1), writing nothing to the tracker (`dry-run.md` R3). |
| `hermes --demo [--port N] [--network] [--no-window] [--dry-run]` | The demo, on its synthetic trackers (R14). |
| `hermes --check-keyring [--profile PATH]` | The keyring diagnostic (`settings.md` R6). |
| `hermes token set [--tracker NAME \| --request-tracker] [--profile PATH]` | Stores the token (R9), or the key of the request tracker (`links.md` R7). |
| `hermes import FILE [--profile PATH] [--write]` | Imports the export of the reference implementation (`cutover-import.md` R3). |
| `hermes shadow FILE [--profile PATH]` | Plans the shadow run of the connector's writes, and sends none (`providers.md` R33). |
| `hermes --help` | The usage (R26). |
| `hermes --version` | `HERMES <version>` (`build.md` R5). |
| `wall-e ...` | In `ci-robot.md` § Interfaces. |

| Route | Answer |
|---|---|
| `GET /work-items` | The page of work items (`backlog.md` R1). |
| `GET /` | The home page (R11, R35 to R38); `since`, `friday` or `week`: the day that what moved is told from (R35). |
| Anything else | 404. |
| Any route, `Host` not loopback | 403 (R21). |

| Environment variable | Read by | Use |
|---|---|---|
| `HERMES_DELIVERY_TRACKER_TOKEN` | `hermes` | Token, before the keyring (R8). |
| `XDG_CONFIG_HOME` | `hermes` | Default profile path (R10). |
| `LC_ALL`, `LC_MESSAGES`, `LANG` | `hermes` | The language of the first profile (R24). |
| `CI_API_V4_URL`, `CI_PROJECT_ID`, `CI_PROJECT_PATH`, `GITHUB_API_URL`, `GITHUB_REPOSITORY`, `GITLAB_TRIAGE_TOKEN`, `TRIAGE_DRY_RUN`, `SSL_CERT_FILE`, proxies | `wall-e` | In `ci-robot.md` § Interfaces. |
| `HERMES_PDF_SAMPLE` | `PdfEarlyCheckTest.kt` | Local sample of A2. |

Files: `profiles/profile.schema.json` (JSON Schema 2020-12, `additionalProperties: false` at every level),
`profiles/example.json`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R5 | moved to `providers.md` | |
| R6, R7 | `Profile.kt`, `profiles/profile.schema.json`, `profiles/example.json` | `ProfileTest.kt`, `ProductProfileTest.kt`, `ProfileFilesTest.kt`, `LaunchTest.kt` |
| R25 | `ExampleWords.kt`, `Profile.kt` (`decodeProfile`), `Main.kt` (`loaded`), `UnknownWords.kt` | `ExampleWordsTest.kt`, `ProfileTest.kt`, `ProfileFilesTest.kt`, `LaunchTest.kt`, `DemoTest.kt`, `WallETest.kt` |
| R8, R9 | `Token.kt`, `HomePage.kt`, `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt` (`token set`) | `TokenTest.kt`, `HomePageTest.kt`, `LaunchTest.kt` |
| R10, R14, R24, R26 | `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt` | `LaunchTest.kt`, `DemoTest.kt` |
| R28 | `Theme.kt` (`versionFoot`), `app.css`, `messages.properties`, `messages_fr.properties` | `HomePageTest.kt` |
| R11 | `HomePage.kt`, `ToDoView.kt`, `Features.kt` | `HomePageTest.kt`, `TodayTest.kt`, `BacklogPageTest.kt` |
| R35 (what moved) | `Moved.kt`, `HomePage.kt` | `MovedTest.kt` |
| R35, R36 | `Today.kt`, `ToDoPage.kt`, `ToDoView.kt`, `CategorisationPage.kt`, `ReleasePages.kt`, `InsightsPage.kt`, `LinksPage.kt` | `TodayTest.kt` |
| R37 | `Today.kt`, `HomePage.kt`, `Moved.kt` | `TodayTest.kt`, `MovedTest.kt` |
| R38 | `Today.kt`, `Insights.kt` (`followInsights`) | `TodayTest.kt` |
| R21, R23 | `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt` (`KnownHosts`) | `LaunchTest.kt` |
| R15 to R17 | moved to `ci-robot.md` | |
| R18 to R20 | `FakeGitLab.kt`, `FakeGitLabServer.kt`, `DemoData.kt` | `FakeGitLabTest.kt`, `DemoTest.kt`, `WallETest.kt` |
| R22 | `FakeGitLabServer.kt` (`FakeRedmineServer`), `DemoData.kt`, `Main.kt` | `DemoTest.kt` |
| R34 | `ToDoView.kt` (`pagesNav`), `RoleGate.kt`, `Main.kt` | `DemoTest.kt` |

### Decisions and pitfalls

- **"blocked" is what waits, planned or not** (2026-12-28, #264, R36): the queue "After unblocking" holds blocked
  work items too.
- **The `Host` is checked, not only the listening address** (2026-12-19, #88): listening on 127.0.0.1 keeps other
  machines out, not the user's own browser, which a hostile page can point at the loopback address under its own name.
  The names are fixed: the application has no other address until the sharing slice gives it one, which reopens this.
- **Two specs, one durable and one transient** (2026-12-17). HERMES has one spec per functional domain: the build
  outlives the skeleton and every slice adds to it, so it has its own spec (`build.md`); the thin path belongs to
  four domains that have no spec yet, so it stays here until each moves (§ Out of scope). Rejected: one spec for #27
  (half of it would be withdrawn within weeks, the other half would live on under a temporary name); a spec per
  domain now (it would specify those domains before their inventories are done).
- **The mock connector is a synthetic GitLab behind the real connector** (2026-12-17), not an in-memory connector.
  Only a fake at the HTTP level exercises pagination, the token header and the JSON decoding, and only one served over
  HTTP lets the native binary and the packaged application be tested end to end through their real HTTP engines.
  The same handler runs in memory for unit tests, so they open no socket. It lives in `conformance`, which holds the
  synthetic fixtures (decision 0006: they are "built from the mock server and the demo seed"). Rejected: an in-memory
  `DeliveryTracker` (it would skip the connector, and native WALL-E could not reach it); the reference's way of
  accepting any token (the skeleton must prove the header is sent). The inventory's note on PRV-13, which pictured an
  in-memory connector, is kept for Phase 5's second connector.
- **The fake answers like GitLab, not like the reference's mock**: `per_page` is bounded at 100 with 20 by default,
  as GitLab does; the reference's mock had no bound.
- **The synthetic tracker's details** (2026-12-18, at implementation): it checks a request in this order: method (405,
  counted), token (401), fault, path (404 for anything but `…/projects/<project>/issues`, then for an unknown
  project); `per_page` below 1 or not a number is 20 and above 100 is 100, `page` below 1 or not a number is 1;
  `state` `opened` or `closed` filters, any other value lists all; errors carry GitLab's `{"message": …}` body. Each
  item also carries a `confidential` field, so the connector is shown to ignore unknown fields (a `labels` field until
  2026-12-18, when the connector started reading labels). The faults are a status, a
  body answered with 200, a redirection (302 to a given address) and pages that never end. `writeAttempts` is not
  atomic: no test writes concurrently.
- **Strict pagination bound, not silent truncation** (2026-12-17). The reference application stops after 100 pages
  without a word, and its triage script follows pages without bound. A truncated list would be a wrong answer shown
  as right; an unbounded loop hangs on a broken server. 10,000 items is above any project the reference has met.
- **Redirections not followed** (2026-12-17): the token is a custom header, which an HTTP client forwards to the new
  host; GitLab's API does not redirect in normal use, so a redirection means a wrong address. The connector sets it on its own client (2026-12-18, at implementation), rather than trusting each caller to
  configure it as first written. Rejected: a shared client factory in `providers` (one more public function for two
  callers).
- **WALL-E refuses to run without `--dry-run`** (2026-12-17; superseded on 2026-12-18 by `ci-robot.md` § Decisions,
  "WALL-E writes"). In the reference, write mode is the default when
  `TRIAGE_DRY_RUN` is absent. A skeleton that silently simulated without the option would invert that default at the
  first slice that writes; refusing keeps the meaning of "no option" for the CI robot spec.
- **WALL-E keeps the reference's variable names** (2026-12-17): existing pipeline variables and schedules keep
  working at cutover. `TRIAGE_DRY_RUN` is read again since `ci-robot.md` R2.
- **`SSL_CERT_FILE` for WALL-E** (2026-12-17): the static libcurl of Ktor looks only at
  `/etc/ssl/certs/ca-certificates.crt` (`build.md` § Decisions), which images of the Red Hat family do not have under
  that name; `SSL_CERT_FILE` is the variable OpenSSL tools already use for that. Proxies need no code: libcurl reads
  the variables when no proxy is configured. CI checks both with a test proxy and a test authority
  (`continuous-integration.md` R11); A1 checks them on the runners of a company.
- **The profile is JSON, validated by its Kotlin class, with a committed JSON Schema kept equal by a test**
  (2026-12-17). Decision 0006 asks that CI validate the example and the application validate every profile "against
  the same schema". The validation is `parseProfile` in `core`, common code that WALL-E will also use when it reads a
  profile; the schema file serves editors and readers, and `ProfileFilesTest.kt::schemaMatchesValidation` fails when
  their keys, types, required keys or rules differ. Rejected: a JSON Schema validator library at run time (the ones on
  Maven Central are JVM-only, so WALL-E could not use them, and they bring Jackson); YAML or TOML (one more library,
  and the reference's settings are JSON).
- **The wording of a profile's problems** (2026-12-18, at implementation): `<key>` is the dotted path of the key
  (`deliveryTracker.apiUrl`), and `$` the whole file. The problems are "required key missing", "unknown key",
  "expected a string", "expected an object", "must be from <min> to <max> characters", "must be one of: <values>",
  "expected <what the pattern of the key asks>, as <an example>" and "not valid JSON: <first line of the parser's
  message>"; the `dependencies` object (`dependencies.md` R25) adds "must have at least <min> character(s)", "expected
  a list of strings", "must hold at least <min> item(s)", "must hold from <min> to <max> items" and "expected true or false", an item of a list named
  `<key>[<index>]`; the reminders (`ci-robot.md` R8) add
  "expected a whole number of <min> or more", and the copies of the learning base (`machine-learning.md` R36)
  "expected a whole number from <min> to <max>". Unknown keys of an object are listed
  before its rules, in the order of the file, then the rules in the order of `PROFILE_RULES`. The pattern of `apiUrl`
  is `^https?://[^/?#\s]+(/[^?#\s]*)?$`. `ProfileFilesTest.kt` reads files of the repository, so it runs on the JVM
  only (`core/src/jvmTest`); `ProfileTest.kt` runs on both targets.
- **A pattern has its words and an example beside it** (2026-12-27, #347): sixteen keys answered with a regular
  expression, "must match ^[a-z0-9][a-z0-9-]*$" for the first field that a new user changes. `TextPattern` holds the
  three, so a key cannot get a pattern without them, and a test checks that each example matches its own. The words are
  in English like every problem (`work-queues.md` § Out of scope / deferred), and in the code only: the schema, whose
  editors show its pattern, would be a second copy to keep equal.
- **No `schemaVersion` key yet** (2026-12-17): unknown and missing keys are refused, so a future format change is
  detected; the settings spec decides how profiles migrate (CFG-05 is replaced by an import at cutover, #28).
- **A key that goes is accepted and said to be of no use** (2026-12-27, #288, R6): an update never refuses a profile
  that worked. `RETIRED_KEYS` names it, and a mistyped key is still refused. The line says that the key can stay, since
  a WALL-E of 1.0.0 that reads the same file asks for it. The settings page says so too, and leaves the key out at its
  next save (`settings.md` R2, R3): that WALL-E then stops before any write, "required key missing", until it is
  updated. Rejected: taking the key out of the file at start, which belongs to the person; keeping it in the schema as
  deprecated, since an editor would go on proposing it.
- **A start asks for no file and no command first** (the owner's request, 2026-12-26, #295; reopens R8, which stopped
  without a token, and the choice of `build.md` to leave the copy of the example to the person). Whoever opens HERMES from
  their desktop reads no terminal: the pages open, and say what is left to give. A `--profile` that names no file is
  still refused, since a mistyped path must not create a profile. Rejected: a shorter first profile, with a tracker only,
  since every page would then say what the profile lacks; asking for the tracker in the terminal, which a window does
  not have.
- **A start reads the project, once its pages answer** (the owner's request, 2026-12-27, #356; reopens R8 and R10, by
  which HERMES read nothing until a page asked). The start still waits for no tracker. The reasons and what was set aside
  are in `storage.md` § Decisions and pitfalls.
- **What a word of the example is** (2026-12-27, #345, R25): a first start copies the example, and nothing said
  afterwards that nobody had chosen its words: measured with 1.0.0 on a project of four labels, the first
  synchronisation created seven others and named three people who do not exist in four descriptions. The words are the
  values that HERMES writes to a tracker, names on a page as people of the team, or counts in a date. Left out: the
  texts of the sections, the markers and the numbers, which suit any project; the labels and the fields that HERMES only
  looks for (`workflowStates`, `nearFinalStates`, `themes`, `mustHave`, the queues, the criteria, `flagLabel`,
  `followedFields`), since the pages show that they find nothing; and `releaseSuffix`, which names a milestone only with
  `createMissingReleases`, off in the example. Rejected: a mark in the file, one more key to keep, that a copy made by
  hand would lose; every value equal to the example's, which would never fall silent.
- **A label that a work item bears is the project's** (2026-12-27, #345, R25): "priority::1" is a common label, and
  whoever uses it would confirm for ever. The price: once a synchronisation has written the words, HERMES takes them for
  the project's, so it says them before, never after. The cache is asked, not the tracker: "Synchronise" opens without
  reading it.
- **The addresses of the example are replaced, not said** (2026-12-27, #345, R25): what HERMES can do by itself, it
  does, and no project wants a link to `gitlab.example.org`. They are replaced where a profile is decoded, once for the
  application and for WALL-E, whose pipeline may name the project in its variables and leave the example's in the
  profile. A description that a synchronisation wrote with them is put right by the next one. Rejected: the address of a
  work item built from that of the tracker, since a project may be given by its number, and GitLab makes a link of
  "#12" by itself.
- **Without a token, the connector refuses before it sends** (2026-12-26, #295): the tracker would answer 401, and the
  page would say that a token nobody gave was refused.
- **Token from the environment before the keyring** (2026-12-17): CI and headless runs have no Secret Service; the
  variable is the documented way there. `hermes token set` exists because the keyring has no other entry point until
  the settings page (CFG-10), and the account names java-keyring writes are not something to type by hand with
  `secret-tool`.
- **The white space around a token or a key is left out, each time one is read** (2026-12-27): a copy and a file often
  add a space or a line break at the end, and no tracker gives a secret that has one. When it is read and not only when
  it is stored, since a variable is never stored and a keyring may hold one already. The keyring itself gives and takes
  a text as it is: it also keeps the passphrase of an encrypted installation, where a space may count. Rejected:
  refusing such a token, which asks the person for what HERMES can do.
- **The writable-repository list of decision 0010 is not a key yet**: the skeleton writes nothing; the key arrives
  in Phase 7 (`providers.md` § Out of scope), with its guard in the connector's request layer.
- **Texts the spec left open** (2026-12-18, at implementation), all on the standard error with exit 2 unless said:
  `hermes` prints "unknown option <option>" or "option <option> needs a value" followed by its usage (the lines
  of § Interfaces, after "usage: "), "--port must be a number from 1 to 65535", "--demo has a profile of its own:
  leave out --profile", "profile <path>: cannot be read: <cause>", and "cannot store the token in the keyring:
  <cause>"; `hermes token set` prompts "Token: " on a terminal. The table's caption is "Work items of <project>". The
  demo prints the lines of its trackers before the line of R10.
- **WALL-E's texts the spec left open** (2026-12-18, at implementation; replaced on 2026-12-18 by `ci-robot.md`
  R2 to R6, which keeps the option messages and the empty variable counting as missing): a missing setting gives "wall-e: missing
  <list>", the list joined by ", " from "--api-url or CI_API_V4_URL", "--project or CI_PROJECT_ID" and
  "GITLAB_TRIAGE_TOKEN", an empty variable counting as missing; an option gives "wall-e: unknown option <option>" or
  "wall-e: option <option> needs a value", then the usage. The usage is "usage: wall-e --dry-run [--api-url URL]
  [--project ID_OR_PATH]", "wall-e --help | --version", and a sentence saying where the token, the address and the
  project come from. The line "Mode: dry run, nothing is written." is printed before the read, so a failed run shows
  it too. Control characters are U+0000 to U+001F and U+007F to U+009F. `SSL_CERT_FILE` "names a file" when it is a
  regular file (`stat`); a trailing `/` of the API address is removed, as in a profile.
- **The keyring's message in both cases** (2026-12-18, at implementation): java-keyring answers a missing secret and
  an unreadable keyring with the same exception, so R8 prints the message of R8 then "keyring: <the keyring's
  message>" in both cases. Rejected: telling them apart by the text of the message, which the library does not
  promise.
- **Only a web address becomes a link** (2026-12-18, at implementation): a work item's address that does not start with
  `http://` or `https://` is shown as "#<number>" without a link, so a tracker cannot put a `javascript:` link on the
  page.
- **The language of the system serves the first profile only** (2026-12-27, #353): the pages speak the language of the
  profile, which serves one team (`work-queues.md` § Decisions). Read at each start, the system would change it for
  everybody the day HERMES moves to another machine. A profile without `language` stays in English.
- **A command that finds no profile writes none** (2026-12-27, #353): `hermes token set` stores the token under the name
  of the profile, and a name taken from the example would lose it at the first change of that name in the file. The
  sentence sends to the start, which writes the profile and opens the page that changes it; it sent to
  `profiles/example.json`, which is in the folder of HERMES.
- **The plain command opens the window** (2026-12-26, #303; from 2026-12-17 it only printed its address, and
  `--window` asked for the window): `desktop.md` R1 and § Decisions (DSK-03).
- **Page read live, no cache** (2026-12-17): storage is the next slice; a cache now would be specified twice.
- **CIO for the application's HTTP client** (decision 0003). Pitfall: CIO ignores the JVM's
  proxy system properties, so `providers.md` R30 configures its proxy and its certificates explicitly.

- **The home page links to the documentation site**, where the reference rendered the README of the project in a
  folded section with its table of contents (CFG-34): the users of the suite read the sites (decision 0002 of
  SKOHscripts/wip), and the README keeps one sentence and a link per section, so there is nothing to render.
- **One tile per page of the navigation**, thirteen where the reference had eight: a page that the navigation shows
  and the home page forgets would be a page nobody explains.
- **The home page says what waits, and keeps its tiles folded** (owner, 2026-12-25 and 2026-12-28, #246): it opens after
  each unlock, and fourteen tiles said every day what one reads once. Rejected: a page "Today" beside the home page,
  one more address for the same moment.
- **A figure is the one of the page it leads to**, computed by the function of that page: two counts of the same thing
  would differ one day. The next due date did, from the day the page of a release read the corrected dates first: "on
  time, 34 %" here, 24 % there (2026-12-30). So "without a priority" has no figure of its own: no place shows those
  items alone, unless the priority is a criterion of the profile, which "to categorise" counts.
- **What moved comes first** (2026-12-30, #221): the cards say how things are, which one knows already; what changed is why one
  comes back. It is a card of its own and no figure of "Deliver": it holds blocked work items too.
- **Zero is said in words, and what the profile cannot tell is not said**: a card of zeros says nothing, and "no states
  in your profile" every morning is a reproach. "Nothing is overdue" asks for a release that has work left and a due date.
- **The sentence about the labels gives way to a tip**: a tip is answered once, the sentence stays until the labels are
  dealt with. It is one of the things of which only one is asked at a time.
- **The figures of the links are counted at each opening**: a link, a rating, a synchronisation and what was held back
  do not change the cache, whose count of changes tells when to count again.
- **Pitfall**: a class of the application must not have the name of a private class of its tests in the same package,
  `Line` for example: both compile, and the tests fail on a constructor that does not exist.

### Open questions

None.

### Impacts on existing specs

Applied on 2026-12-18 (#27), with the implementation.

- **`docs/inventory/providers.md`**: PRV-13's genericity note points to this spec's decision on the mock connector.
- **`docs/plan/README.md`**: Phase 4 gets the status "in progress" when the implementation starts, and "done" when
  #27 closes with the five acceptance steps.
- The specs that absorb this one (§ Out of scope) cite the requirement they take over.
