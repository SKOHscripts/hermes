# Backlog steering (BKL)

Prefix: BKL. Issue: #13. Spec to write: `backlog.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| BKL-01 | Inventory: filterable list (state, milestone, label, type), "tracked request" vs "development" badge and split rate | `/gitlab`, `templates/gitlab_pilotage.html` | ? |
| BKL-02 | Page built as one question per block: will we meet the deadline, which versions are at risk, what blocks, what do we really deliver, is the backlog healthy | `templates/gitlab_pilotage.html` | ? |
| BKL-03 | Edit panel, shared by the backlog and the theme report: state, priority, milestone, assignee, labels, themes, dependencies (multi-select of existing items), without touching the rest of the description | `templates/_issue_edit.html`, `POST /gitlab/issues/{iid}/update` | ? |
| BKL-04 | Theme field: multi-select of existing themes (checked = assigned) plus a free field to create one, ancestors completed | `plan_subject_changes` | ? |
| BKL-05 | Bulk edit bar (backlog and theme page): the same change on every checked item (milestone, add/remove labels, add/remove a theme), then cache refresh | `templates/_bulk_bar.html`, `POST /gitlab/issues/bulk` | ? |
| BKL-06 | Milestones: create; edit title, start date, due date, description; open/close | `POST /gitlab/milestones`, `POST /gitlab/milestones/{id}/update` | ? |
| BKL-07 | Labels: create, rename (cache updated), delete | `POST /gitlab/labels`, `/rename`, `/delete` | ? |
| BKL-08 | Label migration: preview, then rename the labels themselves, merging when the target exists, and update the settings | `/gitlab/labels/migration` | ? |
| BKL-09 | Hygiene panel (collapsed): stale items (N days), items without milestone, assignee or label | `app/gitlab_queries.py` | ? |
| BKL-10 | Workflow states setting: label prefix, ordered list, near-final states; case-insensitive; an item with several states counts as the most advanced | `app/config.py`, `app/gitlab_queries.py` | ? |
| BKL-11 | CSV export of the filtered backlog, with blocked-by columns and weight | `app/gitlab_csv.py`, `/gitlab/export/csv` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- BKL-08 exists for a past label scheme change. Generic version: rename or merge any label family.
- "Exclusive" vs "multi-value" labels depend on the tracker edition (capability).
