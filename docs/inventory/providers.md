# Connectors, cache, sync orchestration and history (PRV)

Prefix: PRV. Issue: #10. Spec to write: `providers.md`.

Part of #1. Spec to write: `docs/spec/providers.md` and `docs/spec/sync.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| PRV-01 | Delivery tracker client: paginated read of issues, labels, milestones, links; writes of description, labels, milestone, assignee, links | `app/clients/gitlab.py` | ? |
| PRV-02 | Request tracker client: read subject, status, project (batch), target version, custom fields | `app/clients/redmine.py` | ? |
| PRV-03 | Backlog refresh into a local cache, GET only, with no notification | `app/gitlab_pilotage.py` | ? |
| PRV-04 | Transition tracking in the cache: milestone entry date, phase entry date, blocked-since date, phase durations, maintained at each refresh | `app/gitlab_pilotage.py` | ? |
| PRV-05 | Daily metric snapshots (scope and done per milestone) feeding burn-up and scope growth | `app/models.py`, `app/gitlab_pilotage.py` | ? |
| PRV-06 | History backfill: read-only replay of milestone and label events to rebuild scope growth, phase durations and blocked durations; progress bar, "last backfill" indicator with reminder, idempotent | `app/history_backfill.py`, `POST /gitlab/backfill` | ? |
| PRV-07 | "Sync everything": request sync, then backlog refresh, then dependency engine, as one operation available from every tab | `app/orchestrator.py`, `POST /sync`, `POST /gitlab/refresh` | ? |
| PRV-08 | Streamed progress page with steps, cancel link and automatic return | `app/main.py::_stream_full_sync` | ? |
| PRV-09 | Remaining-time countdown: real run durations persisted per operation type, estimate = mean of the last 5 runs (also for backfill) | `sync_duration` table, `estimated_run_seconds` | ? |
| PRV-10 | Sync history page: grouped by run, per-item detail of what changed and why, source column, clickable references | `/history`, `templates/history.html` | ? |
| PRV-11 | Outbound proxy, TLS settings (CA bundle, verification switch) and documented diagnostics for 401/403/404/TLS/connect errors | `app/config.py`, README | ? |
| PRV-12 | Log level setting; per-item sync error badge on the links dashboard (message on hover) | `app/logging_config.py` | ? |
| PRV-13 | Mock server reproducing the used REST and GraphQL subset in memory, for tests and manual demo, plus a demo seed | `app/mock_server.py`, `scripts/run_mock.py`, `scripts/seed_demo.py` | ? |
| PRV-14 | One-off maintenance scripts: default priority pass, reassign the delivery project of existing links | `scripts/default_priority.py`, `scripts/set_gitlab_project.py` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- PRV-01 and PRV-02 become implementations of the provider interfaces; their capabilities are declared (Phase 0).
- PRV-13: the mock server becomes an in-memory connector, which is also the second implementation that keeps the abstraction honest.
- PRV-14: probably dropped (one-off migrations). Decide explicitly.
