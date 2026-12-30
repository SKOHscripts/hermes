# Plan: a configurable steering application in Kotlin Multiplatform

Issue: #1.

## Vision

HERMES becomes a **complete, configurable steering application for IT products**. A neutral core talks to issue
trackers through connectors. The tool it comes from becomes **its first configuration**: a Python application, called
the *reference implementation* below. It was retired on 2026-12-27 (#28), and commit `e2eb1be` of the private dotfiles
repository is the last that holds it, in `hermes/`.

The rewrite targets Kotlin Multiplatform ([decision 0001](../decisions/0001-kotlin-multiplatform-rewrite.md)):

- **Desktop JVM** for the application;
- **Kotlin/Native** for the CI robot (WALL-E).

HERMES does more than answer: it **shows what the steering person does not see**, with the figures that prove it, and
suggests what to do, on one tracker or on several. Machine learning and Monte Carlo serve this goal wherever they were
measured better than a simple count (owner, 2026-12-26; how it is reached:
[decision 0020](../decisions/0020-show-what-the-person-does-not-see.md)).

In an advanced version, HERMES and Kairos work together: from HERMES, a member's work can be used in Kairos directly.
Each tool stays usable without the other ([decision 0007](../decisions/0007-kairos-integration.md)).

We start from clean foundations: no code is copied as is. Each feature is inventoried, then specified, then rewritten.

## Goals

- **Usage parity.** Every feature and every usage of the reference implementation works the same way at the end. The
  exact definition of "the same" is the set of [usage scenarios](scenarios.md) plus the parity fixtures (#25).
- **Genericity.** Nothing in the core assumes a given tracker, label scheme or workflow. Instance-specific behaviour
  becomes configuration. A second real tracker proves it (Phase 7): GitHub Issues, with HERMES steering the [wip]
  suite's own repositories ([decision 0010](../decisions/0010-second-provider-github-issues.md)).
- **Traceability.** Every feature has an ID (Phase 1). Every spec requirement cites the features it covers (Phase 3).
  Every test cites its requirement. CI enforces the bijection.

## Non-goals

- Changing behaviour during the rewrite. An improvement is a separate issue, specified on its own, after parity on its
  domain.
- Any coupling with Kairos before Phase 8. Kairos is a separate application and no longer reads the HERMES database.
  Phase 8 connects the two through a versioned contract, never through a shared database, and each tool keeps working
  alone.
- Committing instance data. The repository is public, so every fixture and example uses invented data
  ([decision 0006](../decisions/0006-instance-configuration.md)).

## Principles

1. **Spec first**, as the `spec` skill describes. Specs are written domain by domain: a domain is inventoried,
   specified, then built before the next one is fully specified.
2. **Parity is measured, not claimed.** Golden fixtures come from the reference implementation. A domain ships when its
   conformance tests pass and a shadow run against real data shows zero difference in planned writes.
3. **Nothing generic before a real profile uses it.** Configuration is extracted from what the reference profile
   needs, not imagined in advance.
4. **The reference implementation was the source of truth** until the cutover, on 2026-12-27. Since then, the specs are.

## Phases

Each phase is a GitHub milestone. The status column is updated when a phase starts or ends. Every open issue is in the
milestone of the phase that does it, and the phases are done in their order; what will not be done is closed, with its
reason in the issue (owner, 2026-12-22). The release 1.0.0 ends Phase 6.

| Phase | Deliverable | Exit criterion | Status |
|---|---|---|---|
| 0. Framing | Decisions, glossary, scenarios | Decisions recorded, especially the UI architecture | done |
| 1. Inventory | One inventory per domain, feature IDs | Every feature confirmed with its usage frequency | done |
| 2. Parity oracle | Golden fixtures exported from the reference implementation | Every computing or writing feature has fixtures | done, but for LNK-11 and RPT-14 (reasons in `docs/spec/conformance.md`); the writes were compared at the cutover (#28) |
| 3. Specifications | `docs/spec/<domain>.md`, requirement IDs | Inventory ↔ spec ↔ test bijection enforced in CI | done |
| 4. Walking skeleton | Gradle KMP project, CI, packaging | GitLab issues read and shown by the app and by native WALL-E | done; the checks on the owner's machine are in #28 |
| 5. Vertical slices | One domain at a time | Conformance tests green and shadow run with zero difference | done; the owner accepted the differences left (#28) |
| 6. Cutover | Data import, daily use, retirement of the Python version | All usage scenarios replayed on the new application | done: the Python version was retired and version 1.0.0 released on 2026-12-27; the owner's data is in the new application since 2026-12-29 (#28) |
| 7. Second provider | GitHub Issues connector and the profile of the [wip] suite | wip, HERMES and Kairos steered from HERMES without changing the core | done on 2026-12-28: the connector reads and writes, one profile holds several trackers, and what had to change in the core is listed in decision 0010; one check is left to the owner, the tips after four weeks of use (#339) |
| 8. Kairos integration and ML forecasting | Optional connector on both sides, versioned contract; ML forecasts on top of the baseline | Both tools work together and each still works alone; ML used only where it beats the baseline | started on 2026-12-29 with the corrected dates of a release (#220); the forecasting code shared with Kairos is there |

### Phase 0: Framing

- [Rewrite in Kotlin Multiplatform](../decisions/0001-kotlin-multiplatform-rewrite.md) (accepted)
- [UI architecture](../decisions/0002-ui-architecture.md) (accepted)
- [Technical stack and module layout](../decisions/0003-technical-stack.md) (accepted)
- [Domain glossary](../decisions/0004-domain-glossary.md) (accepted)
- [Provider capabilities](../decisions/0005-provider-capabilities.md) (accepted)
- [Instance configuration outside the repository](../decisions/0006-instance-configuration.md) (accepted)
- [Usage scenarios that define parity](scenarios.md)

### Phase 1: Inventory

One file per domain in `docs/inventory/`, each with stable feature IDs: [guards](../inventory/guards.md),
[providers](../inventory/providers.md), [request links](../inventory/links.md),
[dependencies](../inventory/dependencies.md), [backlog](../inventory/backlog.md),
[categorisation](../inventory/categorisation.md), [CI robot](../inventory/ci-robot.md),
[work queues](../inventory/work-queues.md), [themes](../inventory/themes.md), [forecasting](../inventory/forecast.md),
[weekly report](../inventory/weekly-report.md), [release notes](../inventory/release-notes.md),
[collaborative priorities](../inventory/collaborative-priorities.md),
[exports and sharing](../inventory/exports-and-sharing.md), [settings and roles](../inventory/settings.md),
[desktop](../inventory/desktop.md).

### Phase 2: Parity oracle

- Export golden fixtures from the reference implementation (#25). The recorder of the writes, for the shadow runs of
  Phase 6, was added to the reference repository on 2026-12-24.

### Phase 3: Specifications

- The documentation site (#31), first development: specs, decisions, plan and traceability on one site.
- The traceability check, inventory ↔ spec ↔ test, in CI (#26).
- One spec per domain, in this order: guards, neutral model and connectors, dependencies, work queues, CI robot and
  triage, links and sync, forecasting, reports and exports, release notes, collaborative priorities,
  settings/roles/sharing, desktop. Each spec is written when its inventory is done.

### Phase 4: Walking skeleton

- Gradle KMP project, CI and packaging (#27, done).

### Phase 5: Vertical slices

Each slice gets its own issue when it starts, and follows the same loop: spec approved, then conformance tests green,
then shadow run with zero difference, then done.

- Guards, GitLab connector, storage. The guards are in [`guards.md`](../spec/guards.md) (#62) and the delivery-tracker
  connector in [`providers.md`](../spec/providers.md) (#66): conformance tests green; the shadow run of the guards and
  of the connector's writes is its acceptance step A1, the owner's, on the reference tracker. The local store is in
  [`storage.md`](../spec/storage.md) (#67): its description backups and work-item cache are tested, with no fixture to
  replay; the application opens it at start-up and a refresh run fills the cache (#83), which the "To do" page is
  the first to read.
- Dependency engine and native WALL-E. This is the first real replacement: the generated Python script disappears.
  The engine's pure computations and the run that applies its plan through the connector are in
  [`dependencies.md`](../spec/dependencies.md) (#70, #73), with their conformance tests green; native WALL-E, which reads a profile and runs it in a scheduled pipeline, is in
  [`ci-robot.md`](../spec/ci-robot.md) (#73). What remains is the owner's: approving the specs, and the shadow run of
  the dependency run against the reference script (`ci-robot.md` A1), which is in #28.
- Work queues ("To do", planner, copies). The planner is in [`work-queues.md`](../spec/work-queues.md) (#80): the
  queues, their order, the waiting list, the inconsistencies and the sharing between initiatives, with their
  conformance tests green. The "To do" page shows that plan from the local cache, with the refresh, the queue limit,
  the initiatives and the two copies for the team (#86). Since 2026-12-27 the page reads from top to bottom
  ([`plan-order.md`](../spec/plan-order.md), #198).
- Backlog steering (inventory, edit, bulk, milestones, labels). The inventory is in
  [`backlog.md`](../spec/backlog.md) (#90): the page of work items reads the cache, with filters, counters, the
  completeness of each item, the hygiene panel and the CSV export; an open item is edited from its row (#94), the
  first write the application sends, and four parity fixtures of the domain are replayed; the same change is applied
  to several items at once (#96), and the blockers of an item are edited with its native links and its section
  (#98). The "Milestones" page creates and changes the milestones, with the connector's new writes (#100). The
  theme labels come with the page of themes: this slice is done.
- Redmine connector, links and sync. The request-tracker connector's reads are in
  [`providers.md`](../spec/providers.md) (#91): a request and the leaves of its tree of sub-requests, read from
  Redmine behind an abstraction, with a synthetic Redmine for the tests. The links between a request and its work
  items are in [`links.md`](../spec/links.md) (#102): kept in the local store, with the page that records, changes
  and deletes them, the sync that reads the linked requests and discovers their sub-requests (#105), and what it
  writes on the work items apart from their descriptions: the solvable state, the version labels and the related
  marks (#108). The steering section at the end of a request, which the reference writes when its option is on, came
  last (#280). The dependency run takes what is known of the requests (#110): it adds a linked request that is
  not resolved to the blockers of its work items, keeps the request rows up to date and writes the context table
  of a request entered by hand. "Synchronise everything" runs the three in the application, the request sync, the
  refresh and the run, and a preview shows what the run would write (#112). The page of the links is their dashboard
  (#116): the drift between a request and its work, the counts, the filters, the groups by batch or by version and
  the sync of one row. The slice is done; the steering block comes with the collaborative priorities, the progress
  page of the operation is decided in Phase 6, from the length of a real run (#113), and the sync report becomes a
  view by work item of the dashboard (#117).
- Categorisation and author reminders. The criteria of the profile, the view and the page "Categorise", which
  fixes one work item at a time, are in [`categorisation.md`](../spec/categorisation.md) (#119). The author
  reminders are in [`ci-robot.md`](../spec/ci-robot.md) (#120): after the dependency run, WALL-E reminds the author
  of each open work item that misses a criterion of the profile, suggests the themes of the related items, follows
  up a few times, then leaves a label, and lifts its marker once the item is complete; a run is capped and says
  what is left. The slice is done.
- Forecasting, roadmap, weekly report. The core of the forecast is in [`forecast.md`](../spec/forecast.md) (#103):
  the team throughput, the weekly samples, the Monte Carlo forecast in weeks, the order of versions and the remaining
  effort of an item. The working days come from the shared holidays module of the suite, which `core` compiles
  ([decision 0011](../decisions/0011-shared-kotlin-sources.md), #38); the readiness of each release, with its projected end, its slip, its risk
  and its overlaps, is on the page "Milestones" (#123), and the dashboard of a version, with its burn-up and its
  go/no-go, on the inventory filtered on it (#126), with the team flow: delivery time, bottlenecks and stuck work
  items (#129); the roadmap follows the releases on the page "Milestones" (#131); the weekly report is the page "Report", specified in [`weekly-report.md`](../spec/weekly-report.md) (#135), which ends the slice. The cache records the day a work item entered its release, its state and its blocked state, and the durations of the states left (#133); what the figures still wait for from the history is #127.
- Themes. The overview of the themes and the report of one theme are the pages "Themes", specified in
  [`themes.md`](../spec/themes.md) (#137), which also creates, renames and deletes the theme labels (#138). The slice is done.
- Release notes and exports. The drafts of release notes are the pages "Release notes", specified in
  [`release-notes.md`](../spec/release-notes.md) (#141), with their export as a PDF (#142). The exports of the
  links, a CSV file, a table to copy into an e-mail and a PDF report, are specified in
  [`exports-and-sharing.md`](../spec/exports-and-sharing.md) (#151), with the read-only share link and the
  network mode that lets another machine open it (#158).
- Collaborative priorities. The stakeholders of the profile, their ratings of a request, the arbitration and the
  final priority that orders the links dashboard are specified in
  [`collaborative-priorities.md`](../spec/collaborative-priorities.md) (#145), with the workbook that carries the
  ratings of the others (#147), and the steering block and the "to arbitrate" label that the sync writes on the
  work items (#149). The slice is done but for the stakeholder form, which comes with the settings.
- Settings, secrets, roles, sharing, history. The roles, their rights, the login and the gate that every page
  passes are specified in [`roles-permissions.md`](../spec/roles-permissions.md) (#153). The settings page, with the
  form of the profile, the secrets and the keyring diagnostic, is specified in
  [`settings.md`](../spec/settings.md) (#155). The history of the synchronisations is
  specified in [`history.md`](../spec/history.md) (#160). The home page is `skeleton.md` R11 (#162), which ends the slice.
- Desktop packaging.
- An in-memory test connector with capabilities different from GitLab's, to keep the abstraction honest from slice 1:
  in [`providers.md`](../spec/providers.md) (#66), R16.

### Phase 6: Cutover

- Import the reference data and retire the Python version (#28): retired on 2026-12-27, once the owner had run the whole
  synchronisation on their trackers, in dry run then for real, and read a real release note. One comparison of the two
  versions, on a copy of the data, took the place of the two shadow runs (2026-12-26); native WALL-E waits for the first
  pipeline that runs it ([decision 0016](../decisions/0016-pipeline-script-may-stay.md)). Since 2026-12-29 the owner has
  found their links and their drafts in the new application, and has synchronised with the dry run off.
- The dry run of the application, for the weeks when both versions ran side by side and only one of them wrote, is
  specified in [`dry-run.md`](../spec/dry-run.md) (#201).
- What the daily use of the new application asked for: a softer look, on the screen approved for the suite (#204), the
  exported documents and the copied lists in the same colours (#172), the message that the packaged application printed
  when it started or was stopped (#166), and the progress page of "Synchronise everything" (#113).
- The CI job that sometimes fails to resolve the Kotlin plugin (#64).
- The record of the history of the work items for learning, and its backups (#218): the owner asked on 2026-12-24
  that nothing be lost from now on ([decision 0013](../decisions/0013-learning-record-and-proposals.md)), so the
  record comes before the learned figures of Phase 8, as [`machine-learning.md`](../spec/machine-learning.md)
  specifies it (approved on 2026-12-24). The cutover does not wait for it.

### Phase 7: Second provider

- Done on 2026-12-27: the "To do" page as a plan read from top to bottom, asked by the owner for after 1.0.0
  ([`plan-order.md`](../spec/plan-order.md), #198).
- What a new user meets first (#345 to #356). Version 1.0.0 was played as a new user would, from the archive to the first
  useful figure, with eleven failures provoked. Done on 2026-12-27: HERMES does by itself what it can (the first reading
  #356, the restart #348, one press for all that was typed #346, the history #238), says what to do when the tracker
  cannot be read (#350), keeps the words of the example profile out of a real tracker (#345), gives "To do" to a
  project without the conventions of the profile (#349), says the version and the profile that run (#352), names the way
  out of a machine without a keyring (#351), and has corrected the sentences that sent the wrong way (#353). Done on
  2026-12-28: the words chosen among the labels of the project ([`label-words.md`](../spec/label-words.md), #354).
- The feature guide ([`feature-guide.md`](../spec/feature-guide.md), #336 to #339). Done on 2026-12-27: the page of
  everything that HERMES can do (#336), the same table on the site (#337), the tour (#338), the tips (#339), and the
  demo with its requests and their links, opened from the pages (#344). Done on 2026-12-28: the home page "Today", the
  page of a release, and one word for each thing in both languages (#246). Left to the owner: whether the tips served,
  after four weeks of use (#339).
- [The second provider is GitHub Issues](../decisions/0010-second-provider-github-issues.md) (accepted): steer wip,
  HERMES and Kairos from HERMES, write the suite profile, and list what had to change in the core (#46). The target
  is nothing. Done on 2026-12-28, the list in the decision.
- Autonomous agents exercise the application on this use case, within bounds specified first (#46). Done on 2026-12-27:
  the GitHub connector also writes, to a repository given the access `write` (#264), proven on a repository made for it.
  Done on 2026-12-28: an agent steered that repository through the pages, and the four defects it met are corrected; its
  report is in #264.
- The foundations of a product of several trackers, by
  [decision 0019](../decisions/0019-one-product-several-trackers.md) (#255): one profile that lists them, their
  access, their reading, and the links from one to another; lot 1 of [`product.md`](../spec/product.md) (#257). Done on
  2026-12-28: one refresh, one synchronisation, the dry run and "Sync log" for all of them; the links from one tracker to
  another; "To do", the weekly report and the release notes by tracker; the page "Product"; WALL-E, which finds its
  tracker among them; and the start with several trackers, opened the same day on the three repositories of the suite
  with `profiles/suite.json` (scenario S13).
- Each tracker of that product says which parts of the steering it takes part in, so that one may be planned and another
  only followed through its links ([decision 0022](../decisions/0022-each-tracker-chooses-its-parts.md)).
- Right after, the first insights, by
  [decision 0020](../decisions/0020-show-what-the-person-does-not-see.md) (#273): the facts that the links and the
  plan already hold; lot 1 of [`insights.md`](../spec/insights.md). Done on 2026-12-28.
- Done on 2026-12-27: the forecasting code to share with Kairos was chosen (SKOHscripts/wip#26), and HERMES compiles it
  from the shared material (#277), which the first wave of Phase 8 waited for.

### Phase 8: Kairos integration and ML forecasting

- Done on 2026-12-29: the dates of a release corrected by what past releases really took, the first slice of #220. They
  were the largest error HERMES showed, and they need neither training nor a second tracker (owner, 2026-12-29; before,
  the product came first). Done on 2026-12-30, of #220: the page of a release that starts with its answer, "By when,
  really?" and "What if" (#428), the projects that the dates learn from (#429), a better end of a release, learning on or
  off (#434); and, with learning on in one click, what will still be added to a release (#432) and the time that remains
  of a work item (#435). Measured and not built: the work item that a release waits for, and the suggested order of "To
  do" (#437). WALL-E behind a proxy and a company authority went beside it (#341): only a real pipeline of
  a company is left to say.
- Then the steering of a product over all its trackers, by
  [decision 0019](../decisions/0019-one-product-several-trackers.md) (#255): the linked subjects, the releases and the
  people of the product (#258), then the estimates over it with the waves below (#259); lots 2 and 3 of
  [`product.md`](../spec/product.md). The connectors that follow, Jira and Redmine as a delivery tracker, come after
  (#260). Done on 2026-12-29, of #258: one list in "To do" (#416), one weekly report (#417), the subjects that trackers
  share (#419), the releases that they deliver together, without an end date before #259 (#420), the same work opened in
  several of them, proposed and confirmed in HERMES (#422), one person for several accounts (#423), and the links that a
  person confirms, written in the trackers (#424). Done on 2026-12-30, of #259: the dates of these releases and the
  tracker that decides (#431), and dates that learn from the product first, or from the past of the tracker alone when the
  product harms them (#436), the past releases of a product made in one press (#448), and one form for its due dates (#465).
- Done on 2026-12-30: the trackers of a product added, tried, changed and taken out from the page "Settings", each with the
  uses that are chosen for it, by [decision 0024](../decisions/0024-a-tracker-is-added-from-the-settings.md) (#461): a
  Redmine that another team works in, read with its whole history (#467), its relations and links (#474), one of its work
  items put in "To do" (#469), the closest ones of every tracker (#476). No day of end holds for such a work item:
  HERMES says "probably not before six months", where its past shows that it holds (#470). Not yet tried on a real Redmine;
  Jira stays in #260.
- The insights that predict, with the corrected dates, by
  [decision 0020](../decisions/0020-show-what-the-person-does-not-see.md) (#256); lot 2 of
  [`insights.md`](../spec/insights.md). Done on 2026-12-30: the release that will probably miss its date, and what to do
  about it (#433), what grows, rises, slows or will not be done (#441), what to move out of a release (#449), what came of
  the suggestions (#453), and what moved since last time (#442).
- [HERMES and Kairos working together](../decisions/0007-kairos-integration.md) (#200): cut on 2026-12-30 in four slices
  (#482 to #485). The contract is in SKOHscripts/wip; the packs (#483) wait for "Share the time spent" in a published Kairos
  (SKOHscripts/Kairos#409).
- [Machine-learning forecasts](../decisions/0008-ml-forecasting.md) (#30), on the code shared with Kairos (#277).
- [Machine learning across steering](../decisions/0012-machine-learning-across-steering.md) (#215): one learning
  base for every project of an installation, and the uses beyond forecasts, specified in
  [`machine-learning.md`](../spec/machine-learning.md).
- [The learning base recorded from now on and backed up, and proposals from the
  texts](../decisions/0013-learning-record-and-proposals.md) (#215): the comments read, the proposals a person
  applies, the two drifts. The record and the backups come first, in Phase 6 (#218); then
  one wave by issue, in the order of
  [decision 0018](../decisions/0018-corrected-dates-and-origin-of-figures.md): the forecasts, with the corrected
  dates and the usual additions (#220), the proposals from the texts (#222), the flow and the pace that drops (#221),
  the load by person (#223). All are done on 2026-12-30, the values learned from the texts of the project last (#466). Closing
  and reopening a work item from HERMES, on its own, is done (#224).

## Risks

- **Premature genericity.** This is the main risk. It is countered by principle 3.
- **PDF rendering will not match pixel for pixel.** Parity is defined on content (sections, order, values, embedded
  images), not on layout.
- **Scope.** About 18,600 lines of application code and 11,300 lines of tests are being rewritten. Working domain by
  domain keeps something usable at each step.
