# Request ↔ work item links (LNK)

Prefix: LNK. Issue: #11. Spec to write: `links.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| LNK-01 | Record a link: request ID and optional work item ID(s); the delivery project comes from settings; request-only tracking is allowed; the form is a collapsible card that shows the configured project | `POST /tickets` | weekly |
| LNK-02 | Many-to-many: one request can target several work items, and one work item can be targeted by several requests | `app/models.py::Ticket` | weekly |
| LNK-03 | Edit the linked work item ID(s) at any time, or delete a link | `POST /tickets/{id}`, `POST /tickets/{id}/delete` | weekly |
| LNK-04 | Sync request data: subject, status, batch, version, closed date, last-update date, followed custom fields (name matched ignoring case and accents; highlighted when changed since the previous sync) | `app/sync.py` | daily |
| LNK-05 | Steering block in the work item description: request data, final priority, detail per stakeholder; several requests one after another | `app/gitlab_block.py` | daily |
| LNK-06 | Work items targeted by the same request are marked related to each other (idempotent, setting on by default) | `app/sync.py` | daily |
| LNK-07 | "Solvable" state set on a work item whose requests are all resolved, only if it has no workflow state yet | `app/sync.py` | daily |
| LNK-08 | Optional labels: version label with configurable prefix; "to arbitrate" label when opinions diverge beyond a threshold | `app/sync.py` | daily |
| LNK-09 | Sync report shown after a full sync: counts (ok, failed, sub-requests discovered), failure details, a table of work items with the requests that target them and their statuses (badges: shared, all resolved, solvable state added), a notice for each work item shared by several requests, and a reminder to check for other links when a request reaches a resolved status; shown once (a reload goes to the history) | `/sync/report/{token}`, `templates/sync_report.html`, `app/sync.py` | daily |
| LNK-10 | Links dashboard: KPI header (resolved, remaining, drifts, per version), view by batch or by version, filters (batch, status, version, remaining), inconsistency filter, drift and conflict badges, per-row refresh | `/liaisons`, `templates/dashboard.html` | weekly |
| LNK-11 | A linked, unresolved request is registered automatically as a blocker of the work item, then marked lifted once resolved; a request already resolved when first seen is not added; a line is never removed automatically (see DEP) | `app/gitlab_pilotage.py` (tracked request blockers) | daily |
| LNK-12 | Sub-request discovery: for a root request linked to at least one work item, its leaf sub-requests (tree read down to 5 levels) are added as links to the same work items, marked as children of the root; done on creation, on the first time a work item is linked, and at each sync; sub-requests are not themselves expanded; skipped when the request tracker is not configured | `app/main.py::_autodiscover_subtickets`, `app/sync.py::_discover_subtickets`, `app/clients/redmine.py::get_leaf_children_ids` | daily |
| LNK-13 | A request has at most one link (its ID is unique): a second link with the same request ID is refused by the store, with no friendly message (unhandled error) | `app/models.py::Ticket` (unique constraint), `POST /tickets` | rare |
| LNK-14 | The work item ID list accepts commas or semicolons, ignores blanks, non-numeric and non-positive values, and removes duplicates keeping the order | `app/models.py::Ticket.iid_list` | weekly |
| LNK-15 | When the work item IDs of a link change, the cached work item URL is cleared, the delivery project is filled from the settings if the link has none, and sub-request discovery runs if work items were added to a link that had none | `POST /tickets/{id}` | weekly |
| LNK-16 | Deleting a link asks for confirmation, removes only the local link (neither tracker is touched), removes the row in place without reload, and, without JavaScript, returns to the same filtered view (only a same-host referer on the links page is honoured) | `POST /tickets/{id}/delete`, `app/main.py::_liaisons_return_url` | monthly |
| LNK-17 | Per-row sync syncs only that request (other requests sharing its work items are still used to compose the block and the solvable test), replaces the row in place, and shows errors, notices and "sub-requests discovered, reload" in a banner under the row; the button is disabled when a tracker is not configured | `POST /sync` with a request, `app/main.py::_sync_ticket_in_place` | weekly |
| LNK-18 | The trigger statuses of the solvable state are a configurable list (default: resolved, closed), compared by prefix ignoring case and accents; the solvable state itself is a configurable label (empty = off) | `app/sync.py::status_is_solvable`, `app/config.py` | daily |
| LNK-19 | A work item's version labels follow its requests' target versions: labels of versions that no longer apply are removed (prefix configurable, empty = off); with a scoped prefix and several versions on one work item a warning recommends a single-separator prefix | `app/sync.py::sync_all` | daily |
| LNK-20 | The "to arbitrate" label is removed as soon as opinions converge, and opinions diverge only when at least two stakeholders rated, no manual final priority is set, and the spread max minus min reaches the threshold (default 2) | `app/sync.py::_divergent` | daily |
| LNK-21 | Errors are isolated per request and per work item: the failure is counted and listed in the report and stored on the request, shown as a badge with the message on hover, and cleared by the next successful sync | `app/sync.py::sync_all`, `templates/_ticket_row.html` | daily |
| LNK-22 | The last-synchronised date of a link, and its "synchronised" history entry, change only when something changed (request data, work item state or labels, or a write) or at its first sync; the cached work item state is "opened" if any linked work item is opened, and the cached labels are the union of the linked work items' labels | `app/sync.py::sync_all` | daily |
| LNK-23 | Drift: a request finished while its work item is still open is "actionable" (row highlighted, counted as remaining), and a work item closed while its request is still open is "reopened" (badge); a link without work item has no drift | `app/models.py::Ticket.drift`, `actionable` | weekly |
| LNK-24 | Links dashboard order: groups by batch (or by version, sorted by name with "no version" last), inside a group by final priority ascending with unrated last, then request ID; each sub-request directly follows its parent, and a sub-request whose parent is filtered out goes at the end | `app/queries.py::filter_tickets`, `group_by_lot`, `group_by_version` | weekly |
| LNK-25 | Dashboard filters: several values per field (batch, status, version, "my priority" including "not rated by me") are alternatives, different filters combine with AND; flags remaining only, resolved only, drift only, without work item; clickable KPI pills apply the same filters; active filters show as removable chips | `app/queries.py::TicketFilters`, `templates/dashboard.html` | weekly |
| LNK-26 | A link without work item is read only: sync reads the request, writes nothing to the delivery tracker, and (when enabled) writes the request section | `app/sync.py::sync_all` | daily |
| LNK-27 | The links page shows an "incomplete configuration" banner when a tracker URL or token is missing, and disables the sync buttons | `templates/dashboard.html` | rare |

## Decisions

_None yet._

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- The "request tracker → delivery tracker" pair is a configuration of two connectors. The core must not assume Redmine on one side and GitLab on the other.
- The content of the steering block (which fields, which order) is profile configuration.
- Sub-request discovery (LNK-12) needs a request tracker with a hierarchy of requests: a provider capability. The followed custom fields (LNK-04), the version label prefix (LNK-19) and the arbitration threshold and label (LNK-20) are configuration, defaulting to off or empty.
