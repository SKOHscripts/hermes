# Data safety guards (GRD)

Prefix: GRD. Issue: #9. Spec to write: `guards.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| GRD-01 | The application has no operation that deletes a work item or a request: it edits properties and its own marked regions only | `app/clients/gitlab.py` | ? |
| GRD-02 | Single write path for descriptions: the live item is re-read just before writing, so a stale cache never overwrites newer text | `app/clients/gitlab.py::update_issue` | ? |
| GRD-03 | A write that would empty a non-empty description is refused and logged; the item stays intact | `app/description_guard.py` | ? |
| GRD-04 | A write that would drop an attachment reference (`/uploads/…`) is refused | `app/description_guard.py` | ? |
| GRD-05 | A write that would remove a team-written line outside the managed regions is refused | `app/description_guard.py` | ? |
| GRD-06 | Managed regions between markers (steering block, dependency table, sync marker) are rewritten idempotently: no write, and so no notification, when the content is unchanged | `app/gitlab_block.py`, `app/dependencies.py` | ? |
| GRD-07 | Before each rewrite, the previous description is saved locally, keeping the last 20 versions per item | `gitlab_description_backup` table | ? |
| GRD-08 | Weight (effort) is read but never written | `app/clients/gitlab.py` | ? |
| GRD-09 | Role write lock at HTTP client level: a tracker write the current role lacks is refused even if the personal token allows it; the GraphQL read endpoint is allowlisted | `app/write_guard.py` | ? |
| GRD-10 | Request-tracker write is opt-in (off by default): a steering section in the tracker's markup language, idempotent, at the end of the description, with no link to delivery items | `app/redmine_block.py`, `app/redmine_guard.py` | ? |
| GRD-11 | Requests in a finished status (configurable list) are never modified or notified | `app/redmine_guard.py` | ? |
| GRD-12 | The application never writes comments. The only comments come from the CI robot's author reminders (BOT) | `app/clients/gitlab.py` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Guards are core invariants, not configuration: they apply to every connector.
- Marker syntax depends on the tracker's markup (Markdown, Textile…) and belongs to the connector.
