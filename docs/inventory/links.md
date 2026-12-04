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
| LNK-01 | Record a link: request ID and optional work item ID(s); the delivery project comes from settings; request-only tracking is allowed | `POST /tickets` | ? |
| LNK-02 | Many-to-many: one request can target several work items, and one work item can be targeted by several requests | `app/models.py::Ticket` | ? |
| LNK-03 | Edit the linked work item ID(s) at any time, or delete a link | `POST /tickets/{id}`, `POST /tickets/{id}/delete` | ? |
| LNK-04 | Sync request data: subject, status, batch, version, followed custom fields (highlighted when changed) | `app/sync.py` | ? |
| LNK-05 | Steering block in the work item description: request data, final priority, detail per stakeholder; several requests one after another | `app/gitlab_block.py` | ? |
| LNK-06 | Work items targeted by the same request are marked related to each other (idempotent, setting on by default) | `app/sync.py` | ? |
| LNK-07 | "Solvable" state set on a work item whose requests are all resolved, only if it has no workflow state yet | `app/sync.py` | ? |
| LNK-08 | Optional labels: version label with configurable prefix; "to arbitrate" label when opinions diverge beyond a threshold | `app/sync.py` | ? |
| LNK-09 | Sync report: list of associations, contradictory statuses on a shared work item, reminder to check other links when a request closes | `/sync/report/{token}`, `templates/sync_report.html` | ? |
| LNK-10 | Links dashboard: KPI header (resolved, remaining, drifts, per version), view by batch or by version, filters (batch, status, version, remaining), inconsistency filter, drift and conflict badges, per-row refresh | `/liaisons`, `templates/dashboard.html` | ? |
| LNK-11 | A linked, unresolved request is registered automatically as a blocker of the work item, then marked lifted once resolved (see DEP) | `app/dependencies.py` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- The "request tracker → delivery tracker" pair is a configuration of two connectors. The core must not assume Redmine on one side and GitLab on the other.
- The content of the steering block (which fields, which order) is profile configuration.
