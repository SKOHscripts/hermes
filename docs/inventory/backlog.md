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
| BKL-01 | Inventory: filterable list (state, milestone, label, type), "tracked request" vs "development" badge and split rate | `/gitlab`, `templates/gitlab_pilotage.html` | weekly |
| BKL-02 | Page built as one question per block: will we meet the deadline, which versions are at risk, what blocks, what do we really deliver, is the backlog healthy | `templates/gitlab_pilotage.html` | weekly |
| BKL-03 | Edit panel, shared by the backlog and the theme report: state, priority, milestone, assignee, labels, themes, dependencies (multi-select of existing items), without touching the rest of the description | `templates/_issue_edit.html`, `POST /gitlab/issues/{iid}/update` | weekly |
| BKL-04 | Theme field: multi-select of existing themes (checked = assigned) plus a free field to create one, ancestors completed | `plan_subject_changes` | weekly |
| BKL-05 | Bulk edit bar (backlog, theme page and categorisation page): the same change on every checked item (milestone or remove the milestone, add/remove labels, add/remove a theme), then cache refresh | `templates/_bulk_bar.html`, `POST /gitlab/issues/bulk` | weekly |
| BKL-06 | Milestones: create; edit title, start date, due date, description; open/close | `POST /gitlab/milestones`, `POST /gitlab/milestones/{id}/update` | weekly |
| BKL-07 | Theme labels: create, rename (cache updated), delete; the rules are SUB-12 to SUB-14 | `POST /gitlab/labels`, `/rename`, `/delete` | rare |
| BKL-08 | Label migration: preview, then rename the labels themselves, merging when the target exists, and, optionally (checked by default), update the settings | `/gitlab/labels/migration` | never |
| BKL-09 | Hygiene panel (collapsed): counts of open items without milestone, without assignee, without label, and stale (no update for N days, 30 by default); only the stale items are listed (at most the configured top size, 20 by default); computed on the filtered list | `app/gitlab_queries.py::backlog_health`, `templates/gitlab_pilotage.html` | monthly |
| BKL-10 | Workflow states setting: label prefix, ordered list, near-final states; case-insensitive; an item with several states counts as the most advanced | `app/config.py`, `app/gitlab_queries.py` | weekly |
| BKL-11 | CSV export of the filtered backlog, with blocked-by columns and weight | `app/gitlab_csv.py`, `/gitlab/export/csv` | rare |
| BKL-12 | Filters are query parameters: state (open or closed), milestone (exact title), label (exact label), type (development or tracked request); any other value is ignored; they combine; each active filter is a removable chip, plus "clear all"; the same parameters feed the CSV export and the return address after an edit | `app/main.py::_gitlab_filters`, `_gitlab_chips`, `app/gitlab_queries.py::load_cached_issues` | weekly |
| BKL-13 | Defect to decide: the label filter select is meant to list the backlog labels but the page passes it no list, so it is empty and the filter is only reachable through the query parameter | `templates/gitlab_pilotage.html`, `app/main.py::_render_gitlab_pilotage` | never |
| BKL-14 | Clickable counters on the filtered list: total, open, closed, development, tracked request with its share in percent (rounded); each one applies its filter | `app/gitlab_queries.py::gitlab_stats` | weekly |
| BKL-15 | Inventory order: by item number; a child item whose parent is in the list is placed right after it with a child marker and a "child of" caption, the parent shows its child count; child tasks are listed read-only under their parent; the last comment (author, date, excerpt) is shown under the title | `app/gitlab_queries.py::hierarchy_view`, `templates/_hierarchy.html` | weekly |
| BKL-16 | Inventory columns: item link to the tracker, type badge, title, state, milestone, assignees, labels, completeness, last update date | `templates/gitlab_pilotage.html` | weekly |
| BKL-17 | Completeness score 0 to 4 shown as dots with an accessible text: one point each for a workflow state, a theme, a milestone, an assignee (the page legend wrongly says "labels" for the first) | `app/gitlab_queries.py::completion_score` | weekly |
| BKL-18 | Page header: number of cached items, time of the last refresh ("never" if none), and history freshness: badge "never fetched", or "to refresh" when the last history fetch is older than 30 days | `app/main.py::_render_gitlab_pilotage`, `templates/gitlab_pilotage.html` | weekly |
| BKL-19 | Hierarchy diagnostic line under the inventory title (not in the shared view): status text of the last hierarchy enrichment, styled as a warning unless it starts with "OK" | `templates/gitlab_pilotage.html` | weekly |
| BKL-20 | Rights: the page needs the backlog read capability; the edit panel (open items only) needs the issue write capability; the bulk bar, milestone create/edit, label and migration routes need the repository management capability; the shared read-only view hides edit data, edit buttons and the CSV link; with the tracker not configured a banner is shown, save buttons are disabled and write routes answer an error | `app/main.py`, `templates/gitlab_pilotage.html` | weekly |
| BKL-21 | Edit, workflow state: the chosen state replaces the other configured states of the item (labels outside the configured list are untouched); "unchanged" by default | `app/main.py::gitlab_issue_update` | weekly |
| BKL-22 | Edit, quick priority: three fixed levels (high, normal, low) of a fixed priority label family; the chosen one replaces the other values of that family | `app/main.py::gitlab_issue_update`, `templates/_issue_edit.html` | weekly |
| BKL-23 | Edit, milestone: chosen by title among known milestones; empty means unchanged; a title unknown to the tracker silently changes nothing; the panel cannot remove a milestone (only the bulk bar can) | `app/main.py::gitlab_issue_update`, `app/clients/gitlab.py::find_milestone_id` | weekly |
| BKL-24 | Edit, assignee: a single select of project members; the chosen member replaces the whole assignee set; empty means unchanged | `app/main.py::gitlab_issue_update` | weekly |
| BKL-25 | Edit, "blocked by": the selection is the complete set (an item never blocks itself, closed items marked); when the set changes, native links are created or removed first, then the description section follows; nothing is written when unchanged; ignored unless the form manages dependencies | `app/main.py::gitlab_issue_update` | weekly |
| BKL-26 | Edit, free labels: comma-separated labels to add and to remove, applied together with the other fields | `app/main.py::gitlab_issue_update` | weekly |
| BKL-27 | After an edit only that item is refreshed in the cache; an error is logged and not shown to the user, who is redirected back to the originating page either way | `app/main.py::gitlab_issue_update`, `app/gitlab_pilotage.py::refresh_single_issue` | weekly |
| BKL-28 | Theme field rule: wanted set = checked themes plus the free field (comma or semicolon separated, optional prefix, double separator read as single); ancestors are added; a current theme not wanted is removed unless it is the ancestor of a kept one; other labels untouched | `app/gitlab_queries.py::plan_subject_changes` | weekly |
| BKL-29 | Bulk edit rules: add-theme also adds its ancestors; remove-theme removes only that label (neither sub-themes nor ancestors); "remove milestone" unassigns; an unknown milestone title changes nothing; nothing happens without a selection or any change; a failure on one item does not stop the others; the cache is refreshed once if at least one item succeeded; the count of successes is logged | `app/main.py::gitlab_issues_bulk_update` | weekly |
| BKL-30 | Bulk bar behaviour: a select-all checkbox, a live count of selected items, the bar shown only when at least one item is checked | `templates/_bulk_bar.html` | weekly |
| BKL-31 | Milestone creation: title required (a blank title is ignored), start date, due date and description optional; the milestone cache is refreshed afterwards | `app/main.py::gitlab_milestone_create`, `templates/_milestone_edit.html` | weekly |
| BKL-32 | Milestone edit: dates and description are always sent, so an empty value clears them; a blank title keeps the old one; the state option offered depends on the current state (close if active, reactivate if closed); afterwards the milestone cache and the whole backlog cache are refreshed | `app/main.py::gitlab_milestone_update` | weekly |
| BKL-33 | First visit with an empty milestone cache (tracker configured, not shared view): the cache is filled on the fly so milestone editing works without a manual refresh; a failure is only logged | `app/main.py::_render_gitlab_pilotage` | weekly |
| BKL-34 | Theme label creation: name and colour (default blue-grey `#6699cc`), then back to the themes page | `app/main.py::gitlab_label_create` | rare |
| BKL-35 | Theme label rename: sub-theme labels are renamed too, keeping their suffix; a failing label is logged and skipped; the local cache is rewritten afterwards whatever happened | `app/main.py::gitlab_label_rename` | rare |
| BKL-36 | Theme label deletion: sub-theme labels are deleted too; no item is ever deleted; the label is removed from the local cache | `app/main.py::gitlab_label_delete` | rare |
| BKL-37 | Migration families: default proposal is two fixed families plus the family of the version label prefix when it is of the exclusive form; input is comma or semicolon separated, trailing colons ignored, duplicates dropped | `app/main.py::_default_migration_families`, `app/gitlab_queries.py::migration_families` | never |
| BKL-38 | Migration plan, per label of a family: rename (new name free), merge (new name exists: new label added to the items, old one removed from them, the empty old label kept), group label (belongs to a parent group: to be renamed there, reported only); the new name keeps a single colon at every level | `app/gitlab_queries.py::plan_label_migration`, `migrated_label_name` | never |
| BKL-39 | Migration page lists (first 100) items carrying several values of one exclusive scope, which the migration keeps whole; applying asks for confirmation and gives a per-label report (renamed, merged with count, group, error); no label is ever deleted | `templates/gitlab_labels_migration.html`, `app/main.py::gitlab_labels_migration_apply` | never |
| BKL-40 | Migration settings update: criterion prefixes and the version label prefix of the migrated families are rewritten to the single-colon form and the changes listed; a reminder says to regenerate the robot files | `app/main.py::gitlab_labels_migration_apply`, `app/gitlab_queries.py::migrated_prefix` | never |
| BKL-41 | Themes page notice, for managers only: number of labels still in the exclusive form, with a link to the migration | `app/main.py::_legacy_label_count`, `templates/gitlab_sujets.html` | never |
| BKL-42 | The migration page needs the management capability; unreadable tracker labels give a bad-gateway error with the cause | `app/main.py::_label_migration_page` | never |
| BKL-43 | The configured blocked label is not a workflow state but replaces it: shown as the state, and an item carrying it is never counted as "without state" | `app/gitlab_queries.py::phase_display`, `is_flagged_blocked` | weekly |
| BKL-44 | Workflow settings parsing: comma or line separated, duplicates dropped, blanks ignored; a near-final name absent from the ordered list is ignored; an empty list switches the notion of state off; changes apply without restart; a space after the prefix is ignored when shortening a name | `app/gitlab_queries.py::configure_workflow`, `parse_label_list`, `stage_short` | rare |
| BKL-45 | CSV format: semicolon-separated, UTF-8 with a byte-order mark, fixed file name; columns are number, title, state, labels (space-joined), milestone, milestone due date, assignees, author, created, closed, updated, weight (empty if none), tracked-request yes or no, work-item blockers, request blockers, link | `app/gitlab_csv.py::export_gitlab_csv` | rare |

## Decisions

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18): the rewrite corrects BKL-13 and BKL-17. The corrected behaviour is written in the
  domain's spec, and the parity oracle does not pin the defect ([conformance spec](../spec/conformance.md)).
- **The label migration is deferred** (recommended, owner's delegation of 2026-12-19): BKL-08 and BKL-37 to BKL-42 are `never` used
  any more, they served one past change of label scheme (genericity notes). Defer to after cutover, as an improvement
  for the generic version (rename or merge any label family): it is costly, and the cutover (#28) only has to check
  that no label of the reference profile is still in the old form.
- **BKL-13 stays under the defect decision** (recommended, owner's delegation of 2026-12-19): `never` used, since the page cannot reach
  the filter; kept and corrected as decided above.

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- BKL-08 exists for a past label scheme change. Generic version: rename or merge any label family.
- "Exclusive" vs "multi-value" labels depend on the tracker edition (capability).
- The quick priority levels and their label family are fixed in the edit panel (BKL-22): the generic version reads them from the ordered priority scale of the profile.
