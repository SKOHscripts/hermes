# Specifications

HERMES is specified before it is coded, and every spec stays **bijective** with the code. Every behaviour of the code
is described here, and nothing here describes code that does not exist. The workflow is in `CLAUDE.md`, and step by step
in the shared `spec` skill (`.claude/skills/spec/SKILL.md`). The specs are published, with the decisions, the
plan and the traceability matrix, at https://skohscripts.github.io/hermes/.

## Index

One spec per functional domain. Add a row when you add a spec, and update the status when it ships.

| Spec | Scope | Status |
|------|-------|--------|
| [`code-map.md`](code-map.md) | Code map: index for contributors and coding agents, public page, and the spec/code bijectivity check. | implemented |
| [`conformance.md`](conformance.md) | Parity oracle: golden fixtures exported from the reference implementation, their format, checks and coverage. | implemented |
| [`continuous-integration.md`](continuous-integration.md) | GitHub Actions: checks on every PR and push, publication of the documentation site. | implemented |
| [`docs-site.md`](docs-site.md) | Documentation site: its publication, its configuration and its checks; the generator is wip's. | implemented |
| [`user-pages.md`](user-pages.md) | User pages of the documentation site: what HERMES does, its story, its roadmap and how to use it; the README points to them. | implemented |
| [`traceability.md`](traceability.md) | Traceability check: inventory feature, spec requirement and test, in both directions, strict domain by domain. | implemented |
| [`application-theme.md`](application-theme.md) | Application theme: the suite theme served by the application to every page, the header with the navigation and the session, the application's own stylesheet, and the scroll kept across a form. | implemented |
| [`build.md`](build.md) | Gradle project, modules and their dependency rule, versions, packaging of the application and of WALL-E, release workflow and gate. | implemented |
| [`guards.md`](guards.md) | Data safety guards: the description guard, the managed regions and their change detection, finished requests and the role write lock. | implemented |
| [`history.md`](history.md) | History: what each synchronisation read, changed and failed to change, kept by run in the local database, and the page that shows it. | implemented |
| [`providers.md`](providers.md) | Connectors: the delivery-tracker connector's reads and writes behind the tracker abstraction, decided by capabilities, guarded and locked by role; the GitLab connector and an in-memory test connector; the request-tracker connector's reads, with the Redmine connector. | implemented |
| [`dependencies.md`](dependencies.md) | Dependency engine: the blockers read from the blocked-by section and the native links, the derived states, the propagation of releases and priorities, the section HERMES writes back, and the run that plans and applies all of it through a connector, with its profile settings; in the application, "Synchronise everything", the preview of the run, and the panels of the work items and themes pages: blocked items, order of the themes, releases out of order. | implemented |
| [`dry-run.md`](dry-run.md) | Dry run: the mode of the application that holds back every write to the delivery tracker, whatever its connector, and shows what it would have been, and the confirmation of a synchronisation of more than 50 writes. | implemented on 2026-12-22 (#201); acceptance step A1 is the owner's |
| [`ci-robot.md`](ci-robot.md) | CI robot WALL-E: the native program a scheduled pipeline runs, reading a profile, running the dependency run in dry run or for real, capping its writes, then reminding the authors of the work items that miss categorisation criteria, with follow-ups, a marker label and a coverage summary, and exiting with a code the pipeline reads. | implemented |
| [`work-queues.md`](work-queues.md) | Work queues: the queue of each open work item, the order inside a queue by urgency and dependencies, the waiting list, the inconsistencies, the sharing of the queues between weighted initiatives, and the plan by release with its capacity panel, with the profile keys that map workflow states to queues. | implemented |
| [`backlog.md`](backlog.md) | Backlog steering: the inventory of the cached work items with its filters, counters, the type of each item, children under their parent, completeness, hygiene panel and CSV export. | the inventory, the type of an item, the hierarchy, the edits of one item, of several and of the blockers, and the milestones implemented |
| [`categorisation.md`](categorisation.md) | Categorisation: the criteria a profile asks of each open work item, the rule that says when one is missing, the view that counts and lists what is left to categorise, and the page that fixes one work item at a time. | implemented; the author reminders of WALL-E come with #120 |
| [`forecast.md`](forecast.md) | Forecasting: what is done for a projection, the team throughput, the weekly samples, the Monte Carlo forecast in weeks, the order of versions, the remaining effort of a work item, the working days, taken from the shared module of the suite, the readiness of each release: projected end, slip, cautious date, risk and overlaps, the dashboard of a version: figures, burn-up, go/no-go, the team flow: delivery time, bottlenecks, stuck work items, and the roadmap: placement, overlaps, gaps, overloads. | implemented |
| [`weekly-report.md`](weekly-report.md) | Weekly report: what was created, closed, blocked and entered in a release over a period, its statistics against the previous period, the work items to raise and the ongoing releases, on the page "Report". | implemented |
| [`release-notes.md`](release-notes.md) | Release notes: the drafts built from parent work items and their children, edited and kept locally, with their header table, resynced without losing the edits, and exported as a PDF with the images of the tracker embedded. | implemented |
| [`themes.md`](themes.md) | Themes: the tree of the theme labels, the figures and the weighted progress of each theme, the open work items without theme, and the report of one theme with the list to copy. | implemented |
| [`links.md`](links.md) | Request links: the link between a request of a stakeholder and the work items that answer it, the page that records, changes and deletes links, the sync that reads the linked requests and writes the solvable state, the version labels and the related marks, the steering block and the "to arbitrate" label, and the dashboard that counts, filters and groups the links. | implemented |
| [`collaborative-priorities.md`](collaborative-priorities.md) | Collaborative priorities: the stakeholders of a profile and their weights, the priority and the comment each gives to a request, the arbitration, the final priority that orders the links dashboard, and the workbook that exports and imports the ratings. | implemented; the stakeholder form comes with the settings |
| [`desktop.md`](desktop.md) | Desktop application: the launcher that opens HERMES in a window of its own, one instance per data folder, the button that quits it, its desktop entry, and what a failed start leaves. | implemented |
| [`exports-and-sharing.md`](exports-and-sharing.md) | Exports and sharing: the CSV file, the table to copy and the PDF report of the links dashboard; the read-only share link, its shared view and the network mode. | implemented |
| [`roles-permissions.md`](roles-permissions.md) | Roles and permissions: the ten rights, the roles and their passwords, signing in and out, the gate that every page passes, the roles page and the roles file. | implemented |
| [`settings.md`](settings.md) | Settings: the settings page, the form that changes the profile and checks it, the secrets kept in the keyring, and the keyring diagnostic. | implemented |
| [`storage.md`](storage.md) | Local store: the SQLite file, its schema versions and migrations, the description backups, the work-item and milestone cache, and the entry days of the work items. | implemented |
| [`skeleton.md`](skeleton.md) | Walking skeleton: the work items of a GitLab project read by the connector, listed by the application and read by native WALL-E, on a synthetic tracker shared by tests and the demo; early checks. Transient: moves to the domain specs of Phase 5. | implemented |
| [`cutover-import.md`](cutover-import.md) | Cutover import: the export file of the reference implementation, the command that reads it, the checks before it writes, what it takes (links and ratings, release-note drafts, entry days, description backups, history, the settings of the "To do" page and the share link), what it leaves, and its report | implemented on 2026-12-20; the import of the owner's data is its acceptance step |
| [`machine-learning.md`](machine-learning.md) | Machine learning: the learning base that pools the history of every project of an installation, its record from now on and its backups, the rules every learned figure obeys (learning off by default, shown only when it beats the current method, always a range with its measured reliability and its usual error), and the uses ML1 to ML17: forecasts and their fine statistics, reliable progress, stuck items, effort, scope growth, anomalies, suggested categorisation, similar work items, suggested links, load by person, suggested blockers, suggested release and priority, work items that look finished, suggested order, drift of the forecasts. | approved on 2026-12-24, not implemented (#215, #30; waves #218, #220 to #223) |

## Template

The template of the suite is a file of the shared `spec` skill:
[`.claude/skills/spec/template.md`](../../.claude/skills/spec/template.md), a copy of SKOHscripts/wip (decision 0004
of SKOHscripts/wip). Copy it into `docs/spec/<domain>.md`; "<the tool>" in its requirement pattern reads as HERMES.
