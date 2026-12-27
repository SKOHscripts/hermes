# Conformance fixtures

_Role: the parity oracle: golden fixtures exported from the reference implementation, their format, their checks and
their coverage of the inventory. Files covered: `tools/conformance.py`, `conformance/fixture.schema.json`,
`conformance/features.json`, `conformance/fixtures/` (one JSON file per exported function, and a `README.md`),
`.github/workflows/checks.yml` (two steps of the `tools` job). Tests: `tools/test_conformance.py`._

Status: implemented on 2026-12-18, with the fixtures of the dependencies, forecast, work-queues, categorisation,
ci-robot, collaborative-priorities, release-notes, guards, providers, links, weekly-report, exports-and-sharing,
settings, desktop, backlog and themes domains; the write recorder was added to the reference repository on 2026-12-24
(R12, R13), with the shadow run of the connector (R14, #214), and no case of the journal kind is exported. The reference
was retired on 2026-12-27 (#28): its exporter and its recorder run from commit `e2eb1be` of that repository, the last
that holds them. Ticket: #25.

## 1. Business need

### Problem and goal

HERMES is rewritten from a reference implementation, the source of truth until the cutover (plan, principle 4).
"Same behaviour" has to be checked by a machine, not claimed: the reference produces input → output pairs as JSON,
with a frozen "today", and the Kotlin tests replay them and must find the same output. The pairs must be readable
without knowing the reference's code or language, must contain nothing of the instance the reference runs for, and
must say which features of the inventory they prove, so that the missing ones are visible.

### Users and roles

- **Owner**: runs the exporter in the reference repository, copies its output here, reviews the fixtures; runs the
  shadow runs before the cutover (R13, R14).
- **Contributor or coding agent writing a Kotlin domain**: reads the fixtures of the domain and writes the replay.
- **CI**: validates the fixtures on every pull request and prints the coverage.

### Requirements

- **R1.** When a fixture file is added under `conformance/fixtures/`, it is the file of one exported function, at
  `conformance/fixtures/<domain>/<function>.json`, and follows `conformance/fixture.schema.json`: a format number, the
  domain, the neutral function name, the reference function it comes from, the kind (`function` or `journal`), and one
  or more cases. Each case has an ID, the feature IDs it covers, a frozen "today", a one-line description, an input
  and an expected output; a case may add tolerances. A file may add the list of its unordered outputs and the list of
  the reference behaviours it excludes, each with its features and its reason.
- **R2.** When the exporter writes a fixture, its keys and values speak the neutral model of decision 0004, in
  camelCase English: no identifier, label value, message or name of the reference or of its instance appears, except
  the reference function's path in the `reference` field (a function whose path names the instance itself, as a
  tool name, is not exported). A label or state a function needs is an invented value
  passed in the input. A message of the reference becomes a structured cause (a kind and the item IDs it names). A
  value that the reference hard-codes for its instance (a label, a heading, a tool name, a table of states) is
  translated: while it computes a case, the exporter replaces the reference's module constant or setting by an
  invented neutral value, never editing a reference file, and the case carries that value in its input. Each
  translated value is named in § Business rules ("Exported functions"), as a value the rewrite makes configurable.
  Only a value that cannot be replaced without editing the reference leaves its behaviour excluded, with the reason
  "hard-coded instance value".
- **R3.** When a fixture file is checked, it must be in canonical form: UTF-8, keys sorted, two-space indent, one
  trailing newline, exactly as the standard JSON serialiser writes it; every string in Unicode NFC with no carriage
  return; every non-integer number with at most 9 decimals, no NaN nor infinity; every list named in `unordered`
  made of numbers or strings only, sorted ascending. A file that differs is reported with the first rule it breaks.
- **R4.** When `python3 tools/conformance.py check` runs, it validates every `*.json` file under
  `conformance/fixtures/` (any depth; `README.md` files are skipped) against the schema and the rules of R3, and also
  checks that the file's path is `<domain>/<function>.json` with the file's own domain and function, that the domain
  is the name of an inventory file of `docs/inventory/`, that every feature ID exists in the inventories, and that case
  IDs are unique within the file. It prints "conformance: <n> fixture files, <m> cases, valid." and exits 0, or prints
  one line per error, `<path>: <message>`, and exits 1. With no fixture file, it prints "conformance: 0 fixture files,
  0 cases, valid." and exits 0.
- **R5.** When the validator reads `conformance/fixture.schema.json`, it enforces the schema itself, through the subset
  of JSON Schema listed in § Interfaces; a keyword outside that subset fails the check with "unsupported schema
  keyword <keyword>", so the committed schema is never only partly enforced.
- **R6.** When a case compares a Monte Carlo result, which the Kotlin random generator cannot reproduce draw for draw,
  its `tolerance` gives, for each statistic, the absolute gap allowed; the check fails when a tolerance names a field
  that the expected object does not have or that is not a number. Results that do not depend on the draws (nothing
  remaining, no usable sample, constant samples) are exact cases, without tolerance.
- **R7.** When a case is of kind `journal` (an end-to-end scenario against the synthetic tracker), its input is the
  initial tracker state and the operation, and its expected output is the list of writes the operation sends (method,
  path, normalised body) and the final tracker state; the check validates this shape like the function kind.
- **R8.** When `python3 tools/conformance.py coverage` runs, it prints, for each domain classified in
  `conformance/features.json`, how many of its features that compute or write are cited by at least one case, the IDs
  of class `computes` that are not ("without a case"), the IDs of class `writes` or `scenario` that are not ("left
  for end-to-end scenarios"), and the IDs of class `dropped` ("dropped"), which it does not count, then the number of domains and features not classified yet; it always exits 0. `check`
  fails when `conformance/features.json` names a feature that does not exist or gives it a class other than
  `computes`, `writes`, `scenario`, `none` or `dropped`.
- **R9.** When the owner runs the exporter in the reference repository, it writes the whole fixture tree into the
  output folder given on its command line, in the canonical form of R3, from synthetic models written in the
  exporter; two runs write identical bytes. The owner copies the tree into `conformance/fixtures/` and runs `check`.
  Since the cutover, the exporter runs from the last commit that holds the reference (Status).
- **R10.** When a string of a fixture contains a URL whose host is not `example.org`, `example.com`, `example.net` or
  one of their subdomains (the names reserved for documentation), the check fails with "host <host> is not a
  reserved example domain".
- **R11.** On every pull request and push, the `tools` job of "HERMES checks" runs `check`, which can fail the job, and
  `coverage`, which only reports.

- **R12.** When the recorder of the reference repository is given a journal, it records each write, which is any
  request but a GET, a HEAD, an OPTIONS and the POST to the GraphQL endpoint (a read), as its method, its path
  without host or query, and its JSON body, in the order they are sent. It plugs in three ways: on the synthetic
  tracker, which applies the write and records it, accepted or refused; in place of the transport of the reference's
  client; and in place of the transport of the reference's CI script. In the last two nothing but reads reaches the
  tracker, and a write is answered instead of sent: a PUT with the resource as it reads at that instant, a POST with
  its body and an invented negative ID, anything else with no content. An ID that the tracker creates, the `id` of
  the answer to a POST, is written `{{created:<n>}}` where it comes back: the segment after its collection in a path
  ("/milestones/<id>"), or the key `<singular>_id` of a body.
- **R13.** When the owner runs the shadow run of the CI robot (`ci-robot.md` A1) in the reference repository,
  `python -m oracle.shadow ci-robot --script <the deployed script> --out <file> -- <the script's options>` runs the
  script in write mode whatever `TRIAGE_DRY_RUN` says, with the recorder as its transport, while a second lock
  refuses any request that is not a read. Each write is recorded with the part of the run that sends it, the
  dependency run or the reminders, and the journal is written with the exit code to a file that only its owner can
  read. `python -m oracle.shadow compare <file> <the output of wall-e --dry-run> [--exit-code N]` then keeps the
  dependency run on both sides (in the output of WALL-E, the requests printed under an action that is not one of
  `ci-robot.md` R16), cuts each path after its project, and compares the writes in order within a path and as a
  multiset across paths, and the exit codes when N is given. It prints one line per path that differs, then "<d>
  écart(s), <n> écriture(s) du moteur comparée(s)", the reference's tools being in French, and exits 1 when anything
  differs. Both files hold tracker data: they stay on the owner's machine (decision 0006).
- **R14.** When the owner runs the shadow run of the connector (`providers.md` A1) in the reference repository,
  `python -m oracle.shadow connector --out <file>` reads every issue of the project that the reference's settings
  name, with the reference's client as the application builds it, its transport replaced by the recorder, and plans
  for each, in the order of their numbers, the change of `providers.md` R33, with the reference's own writer of the
  steering block and its own update, while a second lock on that client refuses any request that is not a read. It
  writes the records of that requirement, in the same format, to a file that only its owner can read, and prints the
  number of issues planned, written and refused; while it runs, it says on the error output that it reads the project,
  how many issues it plans, then where it is every 50 issues, as it reads each one twice; without a tracker, a token
  or a project in the settings, it says so and exits 2. `python -m oracle.shadow compare-connector <reference file>
  <rewrite file>` then compares the two files work item by work item: an item that one file lacks, the description
  read (`live`), the verdict, the kinds of problems, and the writes, each path cut after its project. It prints one
  line per work item that differs, naming what differs without copying a description, then "<d> écart(s), <n> fiche(s)
  comparée(s)", and exits 1 when anything differs, 2 when a file cannot be read.

### Business rules and data

- **Domains** are the inventory files: `dependencies`, `forecast`, … Feature IDs are those of their tables.
- **Function names** are neutral camelCase names chosen when a function is first exported and never renamed:
  `propagationPlan`, not the reference's name. A Kotlin replay is keyed by the domain and this name.
- **Frozen today**: every case carries `today` as `YYYY-MM-DD`; the exporter uses 2026-03-18 (a Wednesday) unless a
  case needs another day, and never the clock.
- **Dates and times**: a date is `YYYY-MM-DD`; a date-time is `YYYY-MM-DDTHH:MM:SSZ`, in UTC. The exporter converts
  any other zone or format before writing.
- **Empty-string sentinels become `null`; absent is not `null`.** The reference's empty-string sentinels ("no due date", "no milestone") are written `null`;
  an absent key means the neutral model has no such field, which differs from `null`.
- **Item IDs** in function cases are small invented integers (work items from 1, requests from 101). In journal cases,
  an ID the tracker creates during the operation is written `"{{created:<n>}}"`, numbered in order of first
  appearance, because the rewrite's tracker may number differently.
- **Lists** keep the reference's order when order is part of the behaviour. A set (holidays, cycle members) is written
  sorted ascending (numbers by value, strings by code point) and its path listed in `unordered`, with `*` for every
  element of a list (`changes/*/blocked`) and the empty path for the expected value itself. An unordered list holds
  numbers or strings only: per-item results that the reference keeps in a map (the changes of a propagation plan)
  are written as a list of objects sorted by item ID and compared in that order.
- **Numbers**: integers are exact. Non-integers are written rounded to 9 decimals and match within 1e-9.
- **Text**: NFC, `\n` line endings. A message of the reference is never compared as text (R2): the Kotlin wording is
  the domain spec's, and parity is on the cause.
- **Comparison by a replay** (the contract of the Kotlin replay, #27): the actual output, written in the same neutral
  shape, equals the expected one after sorting the `unordered` paths, with numbers compared as above and each
  `tolerance` field within its gap; every key of the expected output must be present, and no other key.
- **Monte Carlo**: the expected statistics are the reference's percentiles p50, p85 and p95 in weeks, at 10,000
  trials and its default seed, with a tolerance of 1 week each; the number of trials is exact. The exporter fails
  rather than write a random case for which the reference with one of 20 other seeds (1 to 20) leaves that
  tolerance, so the gap absorbs the generators' noise; the rules themselves are pinned by exact cases with constant
  samples.
- **Journal kind**: `input` is `{"tracker": <state>, "operation": {"name": <string>, "parameters": <object>}}`;
  `expected` is `{"writes": [{"method", "path", "body"}], "finalState": <state>}`. Method is `POST`, `PUT`, `PATCH` or
  `DELETE`; path starts with `/`, without host, its query parameters sorted; body is a JSON object (a form body is
  converted to one) or `null`. Writes compare in order within one path, and as a multiset across paths, because the
  rewrite may send independent writes in another order. The tracker state is the synthetic tracker's own JSON form.
- **Coverage classes** (`conformance/features.json`): `computes` (calculates a value or decides a change), `writes`
  (sends a write to a tracker or to the local store), `scenario` (computes, but only inside a whole operation of the
  application, such as a page built from the store or a run, with no pure function to export), `none` (displays,
  navigates or configures only), `dropped` (the reference has it and the rewrite does not, by a decision that the
  spec of its domain records: it needs no case, and the report counts it apart). A feature that computes or writes
  needs at least one case: a function case for
  `computes`, a journal case for `writes` and `scenario`, which the report lists apart as left for end-to-end
  scenarios. A function case may also cite a `writes` feature for the pure decision inside it (which native links to
  keep). Features are classified domain by domain, when the domain is exported; an unclassified feature is counted,
  not required.
- **Fixtures left out**: every fixture file is replayed, or listed in the replay test with its reason, one line
  each (`build.md` R9): "dropped" with the spec that says so, or "deferred" with its issue. A file left out stays in
  the tree: the exporter writes the whole tree (R9), and a deferred feature is replayed with its issue. On
  2026-12-25, 15 files are left out, all dropped by a spec: the label migration (three files), the proxy
  settings written to the environment, the legacy settings (five files), the environment of the reference's
  packager, the criteria of the reference when none is saved (three files), the list of states typed in a field, and the stakeholder form.
- **Exclusions**: a reference defect recorded by the inventory audit is never a fixture; it is listed in the file's
  `excluded` with its features and reason. So is a behaviour blocked by a hard-coded instance value that cannot be
  translated (R2).
- **Defects found while exporting**: the rewrite fixes the reference's defects (owner's decision), so no case demands
  one. When a defect is found after its case was exported, the case's input is changed so that it no longer reaches
  the defect, or, when the defect is all the case shows, the case is removed: the only way a case ID leaves a file,
  as case IDs are otherwise never renamed nor reused. Either way the defect is listed in the file's `excluded`, with
  the reason "reference defect: not reproduced". A fixture never states the corrected behaviour: the domain's spec
  does, with its slice.
- **An answer that a later spec changed**: the fixture stays as it is, since it says what the reference did. The spec of
  the domain names the cases whose answer it changes, and what changes in them; the replay compares the answer of the
  reference with that change applied, so that any other difference still fails (`work-queues.md` and `forecast.md`,
  § Decisions).
- **Exported functions**, per domain. The first slice took two domains, chosen because they need no instance
  configuration and feed the first Kotlin slices (the dependency engine shared with native WALL-E, and the forecast):
  - `dependencies`: `propagationPlan`, `blockerStatus`, `isBlocked`, `blockedLabelChange`, `applyLabelChange`,
    `mergeBlockers`, `descriptionsEquivalent`, `themeDependencyOrder`, `blockedItems`, `versionInversions`,
    `blockedBySection`, `blockedBySectionBounds`, `blockedByRows`. Translated values (R2): the suffix of the versioned
    release convention, ` - maintenance` (input `releaseSuffix`), which a request blocker's version and the
    harmonisation of an unprefixed release write; the section heading, `Blocked by`, matched with the reference's
    tolerance (heading level 1 to 6, any case, optional colon); the source column's names, `Request` and `Tracker`;
    the word that marks a request lifted, `lifted` (the last three in the input `section`); the markers around a
    request's context table, `<!-- BLOCKERS:CONTEXT <id> -->` and `<!-- BLOCKERS:CONTEXT:END -->` (input
    `contextMarkers`, `{id}` standing for the request number). Section bounds are
    character offsets, and the cases are ASCII. Not exported: carriage-return line endings in
    `descriptionsEquivalent` (a fixture string never holds one, R3, so they are listed in its `excluded`), and the
    reference defects the owner ruled out, listed in the `excluded` of `mergeBlockers` and `propagationPlan` (the
    items downstream of a cycle reported as cycles, the releases of closed items harmonised).
  - `forecast`: `isWorkingDay`, `addWorkingDays`, `workingDaysBetween`, `easterSunday`, `holidayCalendar`,
    `teamThroughput`, `weeklyThroughputSamples`, `monteCarloForecast`, `remainingEffort`, `releaseReadiness`,
    `versionOrder`, `versionOverlaps`, `releaseRoadmap`, `burnReconstruction`, `burnupChart`, `goNoGo`,
    `serviceLevelExpectation`, `stateBottlenecks`, `agingWork`. The must-have label that `goNoGo` reads is hard-coded
    in the reference: the cases carry a `mustHave` flag instead, and its six checks are keyed by neutral names in
    their order.
  - Not exported from `forecast`: the reference's state costs (read from its store; the cases give costs directly),
    the measurement period in words (display text in another language), the mapping of a request's version to a
    release and the harmonisation of unprefixed releases (hard-coded instance value, listed in `propagationPlan`'s
    `excluded`), two working-day helpers that no inventory row cites and the reference does not use, the burn-up
    snapshots that replace the reconstruction (read from the store, listed in `burnReconstruction`'s `excluded`), and
    the projections computed over the whole backlog whatever the filters (class `scenario`).
  - `work-queues`: `workQueues`, `interleave`, `normalizeInitiatives`, `initiativePlan`, `workPlan`. The priority,
    importance and theme labels that these functions read are hard-coded in the reference: the cases carry a
    `priority` number, an `importance` (`mustHave`, `optional`) and `themes` instead. Translated values (R2), given in
    every case's input: the states of each queue (`stateQueues`: `delivered` integrated; `integration`,
    `to-integrate` and `integration-check` to integrate; `review` and `monitoring` control and monitoring;
    `in-progress` development; `ready` and the solvable state `solvable` next to start; `analysis` to specify;
    `requirements` to draft requirements), the acceptance label values of the acceptance queues (`acceptanceValues`:
    `validated`, `in progress`, `to assign`), and the theme label prefix removed from a theme typed in an initiative
    (`themePrefix`, `theme:`). Not exported: the cadence in words (display text in another language, in `workPlan`).
  - `categorisation`: `triageView`, `normalizeCriteria`, `labelScope`, `scopedLabelChange`, `unknownStateLabels`,
    `effectiveCriteria`, `savedCriteria`. The precise-theme rule applies to the theme label family, whose prefix the
    reference hard-codes: the cases write the invented family `theme:` and give it as `themePrefix`. Translated values
    (R2): the default criteria used while no list is saved (`defaultCriteria`: Priority `priority::`, Theme `theme:`,
    Importance `importance::`, Coverage `coverage:`), and the retired prefix of an old state family whose saved
    criteria are dropped (`retiredPrefix`, `legacy::`). The saved list comes from the case (`saved`, `null` when
    never saved), never from a settings file.
  - `ci-robot`: `missingCriteria`, `reminderRecipients`, `reminderPlan`, `reminderShare`, `reminderCoverage`,
    `suggestedThemes`, `dryRunMode`. The reference keeps these rules in the robot script it generates: the exporter
    generates it from invented settings and calls its functions without any tracker access. The "no answer" label is
    the marker plus a hard-coded suffix in the reference's language: the cases carry a `noAnswer` flag instead; the
    coverage summary lines become counts and flags. The script reads the item's blockers from its "Blocked by"
    section with the reference's parser: its heading, sources and lifted word are translated as for `dependencies`
    (input `section`). Not exported: the true and false words of the reference's language for the dry-run variable
    (listed in its file's `excluded`), the reminder text (display text in another
    language, class `writes` with the comment it posts), and everything that reads or writes the tracker.
  - `collaborative-priorities`: `finalPriority`, `stakeholders`, `stakeholderForm`, `requestOrder`, `excelImport`.
    The import merge runs on an in-memory store built from the case: its input is the stored requests and the sheet,
    its output the import report and the requests after the import. The technical keys of the sheet's first row are
    written with neutral names (`requestId`, `priority:<id>`, `comment:<id>`, `arbitration`, `followed:<key>`): the
    reference's request ID key carries the name of an instance tool. Errors and divergences become kinds and fields.
    Not exported: the identifiers and names of the default stakeholders (display text in another language: the cases
    name them by role), the refusal message for a file that starts with the labels row (recognised by labels in
    another language), and the import date (written to the store with the clock); all three are listed in their
    file's `excluded`. The workbook export, the import report page and the staleness indicator are pages built from
    the store, class `scenario`.
  - `release-notes`: `parentNumbers`, `defaultTitle`, `draftSections`, `componentTable`, `fallbackSource`,
    `resyncMerge`, `imageSources`. The tracker is replaced by a stub that only answers the reads of the case (the
    hierarchy, an item, its related items; `"error"` stands for a failed request), and the draft lives in an
    in-memory store built from the case. The heading of the comments part of a section is written in the
    reference's language: the cases carry `## Comments` in its place. Not exported: the author falling back to the
    username, read from the tracker's answers by the client (listed in its file's `excluded`), the PDF rendering and
    the image embedding, which run inside the export of a page (class `scenario`).
  - `guards`: `descriptionGuard`, `requestDescriptionGuard`, `steeringBlockSame`, `requestBlockSame`,
    `steeringBlockUpsert`, `requestBlockUpsert`, `requestCellText`, `writeLock`, `finishedRequestStatus`. A refusal
    becomes a list of problems (`erased`; `lostAttachments` with the file names; `lostLines` with at most three lines
    cut at 60 characters and the count of the others). Translated values (R2): the markers of the steering block,
    `<!-- STEERING:START -->` and `<!-- STEERING:END -->`, and of the request tracker's steering section,
    `<!-- STEERING-REQUEST:START -->` and `<!-- STEERING-REQUEST:END -->` (input `steeringMarkers`); the timestamp
    lines that change detection ignores, a line starting with `_Last synchronised:` and a table row labelled
    `Modified in the request tracker` (input `timestampLines`); the blocked-by section as for `dependencies`. The
    capabilities of `writeLock` are invented names given in the case, the finished statuses of
    `finishedRequestStatus` a list given in the case. Not exported: carriage-return line endings in change detection
    (listed in `excluded`, R3), which capabilities each tracker's writes require (set where the reference builds its
    clients: class `writes`, with the re-read, the local backup and the absence of delete and comment writes), the
    text of the blocks written (display text in another language), and the isolation of a refused write in a sync or
    a robot run (class `scenario`).
  - `providers`: `transitionDates`, `runEstimate`, `errorDescription`, `proxyEnvironment`. Almost every feature of
    this domain reads or writes a tracker or the local store and waits for end-to-end scenarios. The run estimate is
    computed on an in-memory store built from the case; an error description becomes its fields (`http` with status,
    URL and body, `network` with a neutral error kind, URL, detail and whether the certificate hint is added). Not
    exported: the removal of state samples older than 550 days (a write to the store), the precedence of a CA bundle
    over the TLS-verification switch (set in the clients' transport), and the links put in history
    details (display, class `none`: the reference's web module writes a settings file as soon as it is imported).
  - `links`: `workItemIds`, `linkDrift`, `solvableStatus`, `opinionsDiverge`, `linkFilters`, `linkGroups`,
    `linkStats` (LNK-11 has no case: the reference function computing it is named after the instance's request
    tracker). The functions that read links run on an in-memory store built from the
    case. The group of links without batch or without version is `null` (a label in another language in the
    reference), and the dashboard counts give the links without version apart from the named versions, whose list
    is sorted by name. The trigger statuses and the divergence threshold are given in the case. Everything that reads
    a request or writes a work item (the sync, the steering block, the related marks, the solvable state, the version
    and arbitration labels, sub-request discovery, the blocker lines written) is left for end-to-end scenarios.
  - `weekly-report`: `reportWindow`, `reportPeriodStats`, `flaggedItems`. Item lists become item numbers; the
    distributions give `closed` for closed items and `null` for no state, no release or no assignee (labels in
    another language in the reference), and the indicators their key without label. The cases avoid equal counts in a
    distribution: the order of ties is not a requirement. The flag label is given in the case. Not exported: the
    period read from the page (whole days clamped to 1–3,650, a free range capped at today) and the filter of the
    ongoing releases table (RPT-14, releases neither done nor empty, whose figures are those of `releaseReadiness`),
    both in the reference's web module, which writes a settings file as soon as it is imported; RPT-14 stays without
    a case.
  - `exports-and-sharing`: `csvCellSafe`, `csvExport`, `filterRecall`, `shareBase`. The CSV export runs on an
    in-memory store built from the case; its columns become neutral keys (`request`, `parentRequest`, `batch`,
    `subject`, `status`, `version`, `followed:<field>`, `workItems`, `workItemState`, `finalPriority`,
    `weightedMean`, `priority:<stakeholder>`, `comment:<stakeholder>`: the reference's titles are in another
    language), its numeric cells are numbers or `null` when blank (their text form is the reference language's own),
    and every other cell is the text written. The filters recalled under the e-mail table become a list of
    `{kind, values}`, `null` standing for "unrated". Not exported: the PDF, e-mail table and clipboard renderings,
    the share link composed by the page, and the network-sharing diagnostic script (scenarios), a leading carriage
    return in a CSV cell (listed in `excluded`, R3); EXP-20 is a defect and has no case.
  - `settings`: `capabilityMigration`, `roleCapabilities`, `rolesFileValidation`, `adminConfigured`,
    `retiredLabels`, `renamedSettings`, `legacyEnvLines`, `legacyStakeholders`, `legacyValue`. Capability names are
    those the reference writes in its settings and roles files, legacy names included: a file format, exported as
    is. The stored roles are the case's. Translated values (R2): the retired blocked and solvable labels,
    `legacy::blocked` and `legacy::solvable` (input `retiredLabels`), their default replacements
    `workflow::blocked` and `workflow::solvable` (input `defaultLabels`), and the renamed setting `old_setting` →
    `new_setting` (input `renamed`). Not exported: the insertion of the solvable state before the ready state, whose
    name is written in the reference's function body (hard-coded instance value), the word for true in the
    reference's language, and everything that reads or writes the data directory, the keyring, the session or the
    pages (scenarios).
  - `desktop`: `externalProcessEnvironment`, `appBrowser`, `desktopEntry`. The installed commands are the case's,
    the system is not read; the browser found is given by its command name. Not exported: the port choice and the
    instance lock (in the reference's launcher, which imports the web module), a forced browser path naming an
    executable file (listed in `excluded`), and the processes, packaging, service and release workflow (scenarios,
    or class `none` for the reference's own build and service files).
  - `backlog`: `backlogCounters`, `inventoryOrder`, `backlogHealth`, `completenessScore`, `workflowStates`,
    `labelList`, `themeChanges`, `backlogCsv`, `migrationFamilies`, `labelMigrationPlan`, `migratedPrefix`. Item
    lists become item numbers; an item linked to a request is `tracked`. The CSV columns become neutral keys (`id`,
    `title`, `state`, `labels`, `release`, `releaseDue`, `assignees`, `author`, `createdAt`, `closedAt`,
    `updatedAt`, `weight`, `tracked`, `blockedBy`, `requestBlockers`, `url`), the tracked column a boolean and the
    number and weight numbers; the migration actions are `rename`, `merge` and `group`. The health check runs at
    the case's `now`. Translated value (R2): the theme prefix `theme:` (input `themePrefix`); the workflow states,
    their prefix and the blocked state are the case's. Not exported: every write of the edit panel, the bulk bar,
    milestones and labels (class `writes`), and the page's filters, header and migration page (scenarios); BKL-13
    is a defect and has no case, and the BKL-17 cases pin only the score, not the legend's wording.
  - `themes`: `themesOverview`, `orphanItems`, `themeReport`. Items carry an abstract importance (`mustHave`,
    `optional` or `null`) and priority (a number); the reference's labels for them are set inside the exporter and
    never appear in a case. Translated value (R2): the theme prefix `theme:`. A blocked item is kept out of the
    overview cases: the reference counts it as without state there, against BKL-43 and SUB-15 (listed in
    `excluded`; `themes.md` § Decisions). Not exported: the copyable answer block and the report's wording
    (text in the reference's language, class `none`), the theme label writes (class `writes`), the collapsible
    tree (SUB-10, a defect) and the live read of empty themes (scenario).

### Errors and edge cases

- Malformed JSON: "<path>: not valid JSON: <parser message>".
- A fixture file in the wrong folder or with a name that differs from its `function`: "<path>: expected at
  <domain>/<function>.json".
- An empty `cases` list fails the schema (one case at least).
- A `tolerance` on a non-object expected output fails R6.
- `conformance/fixtures/` missing: `check` passes with 0 files; `coverage` reports every classified feature as
  without fixture.
- A domain folder without an inventory file: "<path>: unknown domain <domain>".

### Non-functional requirements

- Standard library only (Python 3.11), like the rest of `tools/`.
- Privacy: fixtures come only from synthetic models written in the exporter, never from the reference's database,
  settings, demo seed or any real export (`CLAUDE.md`, public repository); R10 catches a stray host.
- `check` on 1,000 cases runs in under 2 s.

### Success criteria

- R1: a valid tree passes, and a case without `expected` fails naming the field
  (`tools/test_conformance.py::ConformanceTest.test_valid_tree_passes`,
  `tools/test_conformance.py::ConformanceTest.test_schema_violation_reported`).
- R2: the committed fixtures pass the check, and a reviewer's grep for reference names is listed in the pull request
  (`tools/test_conformance.py::ConformanceTest.test_committed_tree_is_valid`).
- R3: a non-canonical file, a string not in NFC or with a carriage return, a float with 10 decimals and an unsorted
  unordered list each fail (`tools/test_conformance.py::ConformanceTest.test_non_canonical_file_fails`,
  `tools/test_conformance.py::ConformanceTest.test_text_normalisation`,
  `tools/test_conformance.py::ConformanceTest.test_float_precision`,
  `tools/test_conformance.py::ConformanceTest.test_unordered_list_must_be_sorted`).
- R4: unknown feature, unknown domain, wrong path and duplicate case ID each fail with their message; an empty tree
  passes (`tools/test_conformance.py::ConformanceTest.test_unknown_feature_and_domain`,
  `tools/test_conformance.py::ConformanceTest.test_path_matches_domain_and_function`,
  `tools/test_conformance.py::ConformanceTest.test_duplicate_case_id`,
  `tools/test_conformance.py::ConformanceTest.test_empty_tree_passes`).
- R5: a schema with an unsupported keyword fails
  (`tools/test_conformance.py::ConformanceTest.test_unsupported_schema_keyword_fails`).
- R6: a tolerance on a missing or non-numeric field fails
  (`tools/test_conformance.py::ConformanceTest.test_tolerance_names_numeric_expected_fields`).
- R7: a synthetic journal case passes, and one with a host in its path fails
  (`tools/test_conformance.py::ConformanceTest.test_journal_case`).
- R8: the report counts covered and uncovered features per classified domain and the unclassified ones; a bad class
  fails the check (`tools/test_conformance.py::ConformanceTest.test_coverage_report`,
  `tools/test_conformance.py::ConformanceTest.test_features_file_checked`).
- R9: two runs of the exporter write identical trees (the exporter's own test, in the reference repository).
- R10: a fixture with a URL on another host fails
  (`tools/test_conformance.py::ConformanceTest.test_foreign_host_rejected`).
- R11: the runs of "HERMES checks" on the implementing pull request.
- R12: a write applied and recorded on the synthetic tracker, a read and a GraphQL request left out, a created ID
  numbered, and the reference's client that reads, guards and sends no write (the recorder's own tests, in the
  reference repository).
- R13: the shadow run of the script on the synthetic tracker records the writes of the real run and sends none, the
  second lock refuses a write, and the comparison keeps the dependency run, in order within a path (the same tests).
- R14: the command on the synthetic tracker plans every issue, a refusal with its kinds, and sends no write; the
  comparison reports an item that is missing, read differently, judged differently or written differently, and
  nothing for two equal files (the same tests). The file of `hermes shadow` on the same state is `providers.md` R33's.

### Out of scope / deferred

- **Cases of the journal kind**: the format is settled (R7) and checked, and the recorder can write them (R12), but
  none is exported. What is left of #25 is the recorder for the shadow runs (owner, 2026-12-22): the writes are
  compared on the real state by the two shadow runs (`providers.md` A1, `ci-robot.md` A1), and each write is proven
  on the synthetic tracker by the tests of its domain. `coverage` goes on listing the features of class `writes` or
  `scenario` as left for end-to-end scenarios.
- **The other domains**: exported and classified one by one, in the order of the specs (plan, Phase 3).
- **The Kotlin replay**: written by the walking skeleton (#27) and by each slice of Phase 5.
- **Failing CI on coverage**: the report becomes a failure once every domain is classified and exported (Phase 2 exit
  criterion), by a change of this spec.

## 2. Technical solution

### Design

- `tools/conformance.py`, standard library only, two commands: `check` (R3 to R7, R10, and the check of
  `conformance/features.json` of R8) and `coverage` (R8). It reads the inventories' tables for feature IDs and the
  inventory file names for domains.
- `conformance/fixture.schema.json`: the schema of a fixture file, in the subset of § Interfaces.
- `conformance/features.json`: `{"<feature ID>": "computes" | "writes" | "scenario" | "none"}`, classified domain by
  domain.
- `conformance/fixtures/<domain>/<function>.json`: copied from the exporter's output, never edited by hand.
- The exporter (reference repository, `hermes/oracle/`): one module per domain, a shared module for the frozen today,
  the canonical writing and the neutral mapping; run as `python -m oracle <output folder>` with the reference's
  interpreter.

### Data model and migrations

None: files only.

### Interfaces

- `python3 tools/conformance.py check` and `python3 tools/conformance.py coverage`, from the repository root.
- Schema subset enforced by the validator: `$schema`, `$id`, `$defs`, `$ref` (local `#/$defs/<name>` only), `title`,
  `description`, `type` (`object`, `array`, `string`, `integer`, `number`, `boolean`, `null`, or a list of them),
  `properties`, `required`, `additionalProperties` (boolean or schema), `items`, `minItems`, `enum`, `const`,
  `pattern`, `minimum`, `oneOf`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R5 | `tools/conformance.py`, `conformance/fixture.schema.json` | `tools/test_conformance.py::ConformanceTest.test_valid_tree_passes`, `tools/test_conformance.py::ConformanceTest.test_schema_violation_reported`, `tools/test_conformance.py::ConformanceTest.test_unsupported_schema_keyword_fails` |
| R2 | `conformance/fixtures/` | `tools/test_conformance.py::ConformanceTest.test_committed_tree_is_valid` |
| R3, R4 | `tools/conformance.py` | `tools/test_conformance.py::ConformanceTest.test_non_canonical_file_fails`, `tools/test_conformance.py::ConformanceTest.test_text_normalisation`, `tools/test_conformance.py::ConformanceTest.test_float_precision`, `tools/test_conformance.py::ConformanceTest.test_unordered_list_must_be_sorted`, `tools/test_conformance.py::ConformanceTest.test_unknown_feature_and_domain`, `tools/test_conformance.py::ConformanceTest.test_path_matches_domain_and_function`, `tools/test_conformance.py::ConformanceTest.test_duplicate_case_id`, `tools/test_conformance.py::ConformanceTest.test_empty_tree_passes` |
| R6, R7 | `tools/conformance.py`, `conformance/fixture.schema.json` | `tools/test_conformance.py::ConformanceTest.test_tolerance_names_numeric_expected_fields`, `tools/test_conformance.py::ConformanceTest.test_journal_case` |
| R8 | `tools/conformance.py`, `conformance/features.json` | `tools/test_conformance.py::ConformanceTest.test_coverage_report`, `tools/test_conformance.py::ConformanceTest.test_features_file_checked` |
| R9 | the exporter, in the reference repository | its own test there |
| R12, R13, R14 | the recorder and the two shadow runs, in the exporter of the reference repository | their own tests there |
| R10 | `tools/conformance.py` | `tools/test_conformance.py::ConformanceTest.test_foreign_host_rejected` |
| R11 | `.github/workflows/checks.yml` | the workflow runs |

### Decisions and pitfalls

- **One file per function, cases inside** (2026-12-18): one replay per file, keyed by domain and function, and a
  review reads a function's rules in one place. Rejected: one file per case (hundreds of files, the function's
  exclusions have no home) and one file per domain (a merge conflict on every export, no unit for "a replay exists").
- **Neutral vocabulary in the fixtures, the mapping in the exporter** (2026-12-18): the Kotlin tests read the
  fixtures without knowing any Python name, and the public repository holds no instance vocabulary. Rejected: the
  reference's names and labels with a mapping table committed here (it would publish the instance's vocabulary and
  tie the Kotlin model to Python names).
- **Structured causes, not messages** (2026-12-18): the reference's messages are in another language and some name the
  instance's tools; the rewrite writes its own wording. Rejected: comparing messages verbatim, or dropping causes (the
  history's "why" is a feature, DEP-13).
- **The schema is enforced by a small interpreter** (2026-12-18): `tools/` uses the standard library only, and a
  schema that is only documentation drifts. Rejected: a JSON Schema library (a dependency for one check) and a
  hand-written validator beside an unchecked schema.
- **Canonical bytes** (2026-12-18): one comparison (file bytes against their re-serialisation) checks key order,
  indentation and trailing newline at once, and keeps exporter diffs minimal. Rejected: normalising on read, which
  lets two spellings of one fixture coexist.
- **Classification in one file, not a column of the 16 inventories** (2026-12-18): it leaves the inventories' 449
  rows untouched, and each domain is classified when it is exported, by the person who read its code. Rejected: a
  "computes or writes" column added to every inventory (449 rows to edit before any fixture exists) and requiring a
  fixture for every feature (most display features have nothing to compare).
- **End-to-end features are a class, and the report lists them apart** (2026-12-18): some features compute only inside
  a page or a run (the forecast computed over the whole backlog whatever the filters), and every `writes` feature
  waits for the write recorder; mixed with the `computes` gaps, they hid the gaps a function case can close. Class
  `scenario` keeps them required, so the Phase 2 failure on coverage still catches them. Rejected: classing them
  `none` (they would never be proven) and a free-text note per feature (the report could not count it).
- **Instance values are translated** (2026-12-18, owner's decision): a feature whose behaviour rests on a value the
  reference hard-codes for its instance is still exported, with an invented neutral value put in place of the
  constant while the exporter computes, and passed in the case's input. Accepted cost: such a fixture no longer
  mirrors the reference to the letter (the reference never ran with these values), and a mistake in the exporter's
  replacement would go unseen by the reference's own tests; in return the behaviour is pinned, and the rewrite gets
  the list of values it must make configurable. Rejected: leaving these features without a case (about twenty of the
  rules most specific to the reference) and publishing the instance values (forbidden in a public repository).
- **Monte Carlo: percentiles within 1 week, the rules pinned exactly** (2026-12-18): the generators differ, so draws
  cannot match. The percentiles are integer weeks, and with 10,000 trials two generators agree except near a step of
  the distribution; the reference's rank `int(n × p)` also differs from nearest rank by one index out of 10,000. The
  20-seed check proves the tolerance absorbs that noise; the constant-sample cases make a rule error (an extra week,
  a wrong rank) fail exactly. Rejected: the mean and standard deviation (the reference does not return them), and a
  tolerance of 0 (a correct rewrite could fail on a seed).
- **Frozen today per case** (2026-12-18): a case states the day it was computed for, so a replay never reads the
  clock. Rejected: one date per file (some cases need a weekend or a year boundary).
- **Pitfall: inventory feature IDs are not cited in this spec's requirements**: the traceability matrix reads them
  there, and this spec proves no feature by itself; the fixtures cite them.
- **Pitfall: the reference's paths are never written with their extension in a spec code span**: the code map check
  would look for them in this repository.

- **Fixtures arrive before their replays** (2026-12-18). The fixtures of the first slice belong to domains rewritten in
  Phase 5, after the walking skeleton (#27). The replay test of #27 (`build.md R9`, in its pull request) therefore
  fails only for a fixture of a domain whose rewrite has started, and counts the others as pending; it lists the
  `*.json` files at any depth under `conformance/fixtures/` (the schema lives outside it), keys its replays by domain
  and function, and compares as § Business rules says. Rejected: failing on any file without a replay, which would
  keep the build red from this export to the end of Phase 5.
- **No fixture is pending without a reason** (2026-12-20, #156). The list of started domains let a file of any
  other domain wait for ever, and "domains not rewritten yet" was no longer true of any. The test now names each
  file it does not replay. Rejected: removing the files of dropped features, which the next export would write
  again; a `status` key in each file, which the exporter of the reference would have to know.
- **The recorder answers a write it does not send** (2026-12-24, #25): the reference's code reads the answer of a
  write, so a PUT gets the resource as it reads at that instant, unchanged, which is what the connector's plan
  answers (`providers.md` R15). A run that sends nothing therefore reads the sync marker of a description without
  the link that the same run would have created just before; WALL-E's dry run has the same limit
  (`WallETest.kt::dryRunPlansWhatTheRealRunSends` seeds the link for that reason), so the two compare without
  difference.
- **The comparison reads WALL-E's output, not a second journal** (2026-12-24, #25): the dry run already prints each
  request under its action (`ci-robot.md` R5), so WALL-E needs no option for the shadow run. The reminders are left
  out by the text of their action; their requests carry texts in another language than the reference's. Rejected: a
  JSON output of WALL-E, one more format for one use before the cutover.
- **`dropped` is a class** (2026-12-20, #156): a feature that the rewrite leaves out by decision is neither
  "without a case" nor display-only; the coverage report counts it apart.

### Open questions

None. The themes overview of the reference counts a blocked item as without state, while BKL-43 and SUB-15 never
do: `themes.md` § Decisions settles it as a defect the rewrite fixes, as the `themesOverview` fixture assumed.

### Impacts on existing specs (applied)

- `continuous-integration.md`: R1 and § Design add the two steps of R11.
- `README.md` of `docs/spec/`: a row for this spec.
