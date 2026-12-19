# Connectors, cache, sync orchestration and history (PRV)

Prefix: PRV. Issue: #10. Spec: `providers.md`.

Part of #1. Specs: `docs/spec/providers.md`, and `docs/spec/sync.md` to write.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| PRV-01 | Delivery tracker client: paginated read of issues, labels, milestones, links; writes of description, labels, milestone, assignee, links | `app/clients/gitlab.py` | monthly |
| PRV-02 | Request tracker client: read subject, status, project (batch), target version, custom fields | `app/clients/redmine.py` | daily |
| PRV-03 | Backlog refresh into a local cache, GET only, with no notification | `app/gitlab_pilotage.py` | daily |
| PRV-04 | Transition tracking in the cache: milestone entry date, phase entry date, blocked-since date, phase durations, maintained at each refresh | `app/gitlab_pilotage.py` | daily |
| PRV-05 | Daily metric snapshots (open and closed counts, overall and per milestone with its due date; one per day, overwritten by later refreshes of the same day) feeding burn-up and scope growth | `app/models.py`, `app/gitlab_pilotage.py` | daily |
| PRV-06 | History backfill: read-only replay of milestone and label events to rebuild scope growth, phase durations and blocked durations; progress bar, "last backfill" indicator with a reminder when older than 30 days or never run, idempotent | `app/history_backfill.py`, `POST /gitlab/backfill` | weekly |
| PRV-07 | "Sync everything": request sync, then backlog refresh, then dependency engine, as one operation available from every tab to roles with the repository-management capability | `app/orchestrator.py::iter_full_sync`, `POST /sync`, `POST /gitlab/refresh` | daily |
| PRV-08 | Streamed progress page with a percentage, a step label per step, a cancel link that leaves the page, and an automatic return about one second after 100 % | `app/main.py::_stream_full_sync` | daily |
| PRV-09 | Remaining-time countdown: real run durations persisted per operation type, only for runs that complete, estimate = mean of the last 5 runs (also for backfill; none shown when no run is recorded) | `sync_duration` table, `estimated_run_seconds` | daily |
| PRV-10 | Sync history page: grouped by run, per-item detail of what changed and why, source column, clickable references | `/history`, `templates/history.html` | daily |
| PRV-11 | Outbound proxy, TLS settings (CA bundle, verification switch) and documented diagnostics for 401/403/404/TLS/connect errors | `app/config.py`, README | daily |
| PRV-12 | Log level setting; per-item sync error badge on the links dashboard (message on hover) | `app/logging_config.py`, `app/sync.py`, `templates/_ticket_row.html` | rare |
| PRV-13 | Mock server reproducing the used REST and GraphQL subset in memory, for tests and manual demo, plus a demo seed | `app/mock_server.py`, `scripts/run_mock.py`, `scripts/seed_demo.py` | rare |
| PRV-14 | One-off maintenance scripts: default priority pass, reassign the delivery project of existing links | `scripts/default_priority.py`, `scripts/set_gitlab_project.py` | never |
| PRV-15 | Pagination follows the tracker's next-page header, 100 per page, capped at 100 pages for items, 10 pages for labels and 20 pages per item for history events; milestones and members are read in a single call | `app/clients/gitlab.py::list_issues`, `list_labels`, `_paginate_events` | daily |
| PRV-16 | Transient connection errors are retried (default 3 attempts, setting) with backoff and each call times out after 20 s, for both trackers; the TLS setting is carried by the transport so it is not lost when retries are on | `app/clients/gitlab.py`, `app/clients/redmine.py`, `app/config.py` | daily |
| PRV-17 | Errors are described usably in the history and the per-request badge: HTTP status, URL and the first 300 characters of the body; network errors name the error type and URL; certificate errors add a hint to set a CA bundle (or disable verification) | `app/sync.py::describe_error` | daily |
| PRV-18 | Proxy settings (HTTP, HTTPS, hosts to bypass, default local addresses) are applied to the process environment at start-up and after each settings save, with no restart; a CA bundle takes precedence over the TLS-verification switch | `app/config.py::apply_proxy_env`, `Settings.tls_verify` | daily |
| PRV-19 | The backlog refresh removes from the cache the items that vanished from the tracker (deleted or moved) and reports the count as "pruned"; the milestone cache is updated and purged the same way | `app/gitlab_pilotage.py::refresh_gitlab_cache`, `_store_milestones` | daily |
| PRV-20 | A backlog refresh failure is isolated: an error entry in the history, a notice, the previous cache kept, and the request sync of the same run kept; on success an entry and a notice give the counts (items, open, closed, pruned) | `app/orchestrator.py::iter_full_sync` | daily |
| PRV-21 | Each refresh enriches the cache from the tracker's work-item API: parent of each item (kept only if the parent is itself cached), child tasks that are not in the backlog attached to their parent, and the last human comment (author, date, first 160 characters); best-effort and independent, a diagnostic (counts or error type) is stored and shown on the backlog page | `app/gitlab_pilotage.py::enrich_hierarchy_and_activity`, `app/clients/gitlab_graphql.py` | daily |
| PRV-22 | After each edit made from the application, the cache row of that item is updated at once from the tracker (milestone due date taken from the cached milestones, the tracker is asked only for an unknown milestone), including transition tracking | `app/gitlab_pilotage.py::refresh_single_issue` | daily |
| PRV-23 | Transition dates at first sight of an item are prudent bounds: milestone entry = creation date, phase entry and blocked-since = last-update date; afterwards they are set to the refresh day when a change is observed and cleared when the milestone, phase or blocked state disappears | `app/gitlab_pilotage.py::_track_transitions` | daily |
| PRV-24 | When an item leaves a workflow phase, the days spent in it are recorded as a sample; samples older than 550 days are deleted at each recording | `app/gitlab_pilotage.py::_record_dwells` | daily |
| PRV-25 | "Blocked" for tracking purposes is the presence of the configurable blocked state; when that setting is empty it falls back to having at least one declared blocker | `app/gitlab_pilotage.py::_track_transitions` | daily |
| PRV-26 | Backfill details: one item's unreadable history is skipped without stopping the run; phase durations of the project are deleted and rebuilt (hence idempotent); a milestone or phase entry date is overwritten only when the events give a conclusive date; blocked-since is cleared on items that no longer carry the blocked state; progress shows items done, milestone dates fixed and durations rebuilt; with an empty cache it says to refresh the backlog first | `app/history_backfill.py::iter_backfill_history` | daily |
| PRV-27 | With no request tracker configured, the request phase of "Sync everything" is skipped with a notice and the backlog refresh still runs; with no delivery project configured, the refresh is skipped with a notice; from the progress page, an unconfigured delivery tracker ends at 100 % with "nothing to do" | `app/orchestrator.py::iter_full_sync`, `app/main.py::_stream_full_sync` | daily |
| PRV-28 | History page: the 2,000 newest entries, grouped by run (date, number of entries, count of ok and of error entries, time range), the newest run open and the others folded, "expand all" and "collapse all"; entries without a run identifier are grouped in a legacy block | `/history`, `templates/history.html` | daily |
| PRV-29 | In history details, `!id` references become links to the work item (URL from the cache first, built URL otherwise) and `#id` references links to the request; text is escaped and unknown references stay plain | `app/main.py::_history_links` | daily |
| PRV-30 | Request-sync history entries: one per work item (what was pushed: steering block updated, labels added or removed, or "already up to date", or "read-only, no write") and one per request when something changed (request status, work item state, labels), with ok, info or error outcome | `app/sync.py::sync_all` | daily |
| PRV-31 | The local database is upgraded in place at start-up (missing columns added, the legacy single work-item column migrated to the multi-value column, the legacy single followed field migrated), with no data loss | `app/db.py::_ensure_columns` | rare |

## Decisions

- **PRV-14 is dropped at cutover** (owner, 2026-12-18): the one-off maintenance scripts are not rewritten; the
  default-priority pass hard-codes an instance's milestones, and the reassignment of the delivery project of existing
  links fixed a one-time migration. They disappear with the reference at cutover (#28)
  ([connector spec](../spec/providers.md)).

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [x] Spec issue opened (Phase 3)

## Genericity notes

- PRV-01 and PRV-02 become implementations of the provider interfaces; their capabilities are declared (Phase 0).
- PRV-13: the mock server becomes an in-memory connector, which is also the second implementation that keeps the abstraction honest. The walking skeleton chose a synthetic GitLab behind the real connector instead, for tests and the demo ([skeleton spec](../spec/skeleton.md), decision "The mock connector is a synthetic GitLab behind the real connector"); the in-memory connector stays the plan for the second implementation of Phase 5.
- PRV-14: dropped at cutover (§ Decisions). The default-priority pass hard-codes a milestone exception list: instance-specific, it would be configuration if kept.
