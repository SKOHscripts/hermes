# What HERMES does

HERMES helps a team steer its IT products. Work lives in issue trackers: a *request tracker*, where clients and
stakeholders ask for changes, and a *delivery tracker*, where the team plans and builds. HERMES reads both, keeps them
consistent, and answers the questions a team lead or a product owner asks every week: what comes next, what is
blocked, will this version be on time?

It is for teams that steer several products or versions at once, with stakeholders who need a say in priorities. It
works alongside the trackers: they stay the source of the work, HERMES never deletes anything in them, and every
change it writes says why. One HERMES can steer several of them together, on GitLab and on GitHub
([how](use.md#steer-several-trackers)).

HERMES was rebuilt in the open from an earlier tool, which it replaced on 2026-12-27 (see the [story](story.md)). The
features below are those of that tool, the *reference implementation*: each domain links to its inventory, where every
feature has a stable ID. The [table of the features](features.md) gives those of HERMES today, page by page, with what
each one needs.

## Features by domain

- **Data safety** ([guards](../inventory/guards.md)): HERMES never deletes a work item or a request, re-reads an item
  before writing it, refuses a write that would lose text or an attachment, and keeps the last versions of each
  description.
- **Connectors and sync** ([providers](../inventory/providers.md)): one "sync everything" operation reads the trackers
  into a local cache, with progress, history and daily snapshots that feed the forecasts.
- **Requests and work items** ([links](../inventory/links.md)): a request can target several work items and the
  reverse; HERMES copies the request's status, version and priorities into the work item, and flags contradictions.
- **Dependencies** ([dependencies](../inventory/dependencies.md)): "blocked by" links become a readable table; a
  blocked item gets its blocker's milestone and a lower priority never wins over what it unblocks. A panel lists
  what each blocked item waits for, and the order to treat the themes in.
- **Backlog** ([backlog](../inventory/backlog.md)): a filterable backlog with an edit panel, bulk edits, milestones,
  labels and a hygiene panel for stale or incomplete items.
- **Categorisation** ([categorisation](../inventory/categorisation.md)): one page lists the items that miss a
  criterion (type, state, any label family you define) and fixes them row by row.
- **CI robot WALL-E** ([CI robot](../inventory/ci-robot.md)): a small program run by the tracker's own pipeline
  applies the dependency rules every day and reminds authors of what their items miss.
- **Work queues** ([work queues](../inventory/work-queues.md)): a list to follow from top to bottom: what is almost
  finished, one queue per step of the workflow, then what becomes possible once the lines above are done. The rules of
  the order are readable, each line says what it is tied to, and the waiting list is grouped by blocker.
- **Themes** ([themes](../inventory/themes.md)): group items by theme, see progress per theme and a prioritised list
  for each.
- **Forecasts** ([forecasting](../inventory/forecast.md)): throughput, projected end per milestone, a cautious
  Monte Carlo date, burn-up, team flow and a roadmap timeline, counted in working days.
- **Weekly report** ([weekly report](../inventory/weekly-report.md)): what was created, closed, blocked and moved over
  7, 14 or 30 days.
- **Release notes** ([release notes](../inventory/release-notes.md)): a draft built from a parent item's tasks,
  edited and exported as a PDF.
- **Collaborative prioritisation** ([collaborative priorities](../inventory/collaborative-priorities.md)): each
  stakeholder gives a priority and a comment, HERMES computes a weighted priority, through the interface or a
  spreadsheet round trip.
- **Exports and sharing** ([exports and sharing](../inventory/exports-and-sharing.md)): PDF, spreadsheet, CSV and
  copyable tables, and read-only share links.
- **Settings and roles** ([settings](../inventory/settings.md)): settings by section, secrets in the system keyring,
  roles with a capability matrix.
- **Desktop application** ([desktop](../inventory/desktop.md)): one executable that opens in its own window, or runs
  as a service.

The rebuilt HERMES keeps these features, made generic: nothing in its core assumes a given tracker, label scheme or
workflow ([plan](../plan/README.md#goals)).
