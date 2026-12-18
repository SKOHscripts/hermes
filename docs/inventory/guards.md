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
| GRD-01 | The application has no operation that deletes a work item or a request: it edits properties and its own marked regions, and manages labels, milestones and links (removing a link or deleting a label never deletes an item); the only write to a request is its description | `app/clients/gitlab.py`, `app/clients/redmine.py` | daily |
| GRD-02 | Single write path for descriptions: the live item is re-read just before writing, so a stale cache never overwrites newer text | `app/clients/gitlab.py::update_issue` | daily |
| GRD-03 | A write that would empty a non-empty description is refused and logged; the item stays intact | `app/description_guard.py` | daily |
| GRD-04 | A write that would drop an attachment reference (`/uploads/…`) is refused | `app/description_guard.py` | daily |
| GRD-05 | A write that would remove a team-written line outside the managed regions (steering block, "Blocked by" section) is refused; every non-empty line, compared trimmed, must still appear somewhere in the new text, so moving a line is allowed | `app/description_guard.py::check_description_change` | daily |
| GRD-06 | Managed regions between markers (steering block, dependency table, sync marker) are rewritten idempotently: no write, and so no notification, when the content is unchanged | `app/gitlab_block.py`, `app/dependencies.py` | daily |
| GRD-07 | Before each rewrite, the previous description is saved locally, keeping the last 20 versions per item | `gitlab_description_backup` table | daily |
| GRD-08 | Weight (effort) is read but never written | `app/clients/gitlab.py` | daily |
| GRD-09 | Role write lock at HTTP client level: a tracker write the current role lacks is refused even if the personal token allows it; the GraphQL read endpoint is allowlisted | `app/write_guard.py` | daily |
| GRD-10 | Request-tracker write is opt-in (off by default): a steering section in the tracker's markup language, idempotent, at the end of the description, with no link to delivery items | `app/redmine_block.py`, `app/redmine_guard.py` | daily |
| GRD-11 | Requests in a finished status (configurable list, default: resolved, rejected, closed; compared by prefix, ignoring case and accents) are never modified or notified: their steering section is neither written nor refreshed | `app/sync.py::status_is_terminal`, `app/config.py` | daily |
| GRD-12 | The application never writes comments. The only comments come from the CI robot's author reminders (BOT) | `app/clients/gitlab.py` | daily |
| GRD-13 | The same three refusal rules (total erasure, lost attachment reference, lost team-written line) protect a request's description in the request tracker; attachment references are the tracker's attachment links and inline images (matched by file name), and the only managed region is the steering section | `app/redmine_guard.py::check_description_change` | daily |
| GRD-14 | Before a request's description is rewritten, the live request is re-read and its previous description is saved locally, keeping the last 20 versions per request | `app/clients/redmine.py::update_issue_description`, `app/main.py::_save_redmine_description_backup` | daily |
| GRD-15 | The local backup is taken only when the new text differs from the live text, and a failing backup never blocks the write | `app/clients/gitlab.py::update_issue`, `app/clients/redmine.py::update_issue_description` | daily |
| GRD-16 | A refusal states every broken rule in one readable message: total erasure (the other rules are then not reported), names of the lost attachments, and up to 3 lost team lines (first 60 characters each) followed by a count of the others | `app/description_guard.py::DescriptionLossError`, `app/redmine_guard.py` | daily |
| GRD-17 | Role write lock: read methods (GET, HEAD, OPTIONS) always pass; a delivery-tracker write needs the issue-write or the repository-management capability, a request-tracker write needs the repository-management capability; the refusal says the role is at fault, not the token | `app/write_guard.py::_check`, `app/clients/gitlab.py`, `app/clients/redmine.py` | daily |
| GRD-18 | The role lock applies to interactive requests only: the current role's capabilities are set per HTTP request and released at its end, and outside a request (start-up, scripts, tests, batch) there is no role and writes pass | `app/write_guard.py`, `app/main.py` (middleware) | daily |
| GRD-19 | Change detection ignores timestamp-only lines (the "last synchronised" line, the request's "modified" line) and line-ending differences, so a timestamp alone never causes a write; the "modified" line is excluded for the request tracker because writing bumps it | `app/gitlab_block.py::same_content`, `app/redmine_block.py::same_content` | daily |
| GRD-20 | Free text (stakeholder names and comments) put in the request tracker's steering section is made inert for its markup: line breaks flattened, column separator escaped, markup characters neutralised, empty value shown as a dash | `app/redmine_block.py::_cell` | daily |
| GRD-21 | The request-tracker steering section is replaced wherever it is and re-appended at the end, so it stays the last lines even when team text was added after it; a description without it simply receives it at the end | `app/redmine_block.py::upsert_block` | daily |
| GRD-22 | A failed request-tracker section write does not fail the sync: a notice is shown, an info entry goes to the history, and the request is not marked in error | `app/sync.py::sync_all` | daily |
| GRD-23 | A write refused by the guard is isolated to its item: during a sync it becomes an error entry in the history and the per-request error badge; in the dependency engine the item is skipped (warning in the console) and the other items continue | `app/sync.py::sync_all`, `app/gitlab_pilotage.py` | daily |
| GRD-24 | The scheduled automation applies the same description guard: it re-reads the live description before each rewrite, defers the rewrite if the description changed since it was read, and refuses any rewrite the guard rejects | `app/triage_script.py::executer` | daily |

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
- The finished-status list (GRD-11) and its prefix matching are configuration of the request-tracker connector; the reference's default list is instance-specific.
