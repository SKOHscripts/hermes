# Themes and theme report (SUB)

Prefix: SUB. Issue: #17. Spec to write: `themes.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| SUB-01 | Themes overview: counts and progress per theme; create, rename and delete a theme label | `/gitlab/sujets`, `templates/gitlab_sujets.html`, `app/gitlab_queries.py::subjects_view`, `POST /gitlab/labels` (`/rename`, `/delete`) | rare |
| SUB-02 | Open items without a theme, with a form to assign one | `templates/gitlab_sujets.html`, `app/gitlab_queries.py::orphan_issues` | rare |
| SUB-03 | Theme report: progress by state, copyable prioritised list of open items (same order as the legacy milestone-then-theme plan view, not the queues: importance, milestone, priority, blockers first), blocked items flagged with their blockers, closed items | `/gitlab/sujets/{name}`, `templates/gitlab_sujet_detail.html`, `app/gitlab_queries.py::subject_detail` | rare |
| SUB-04 | The edit panel (with its dependencies selector) and the bulk edit bar are also available on the open-items table of the theme report; the dependencies panel is on the themes overview, not on the theme report | `templates/gitlab_sujet_detail.html`, `templates/gitlab_sujets.html` | rare |
| SUB-05 | Theme naming convention: a theme is a tracker label made of a prefix and a hierarchical path with a single-colon separator (`prefix:Parent:Child`); an item can carry several themes; labels in the old double-colon (exclusive scoped) format are ignored, so an item carrying only those counts as having no theme until migrated | `app/gitlab_queries.py::SUJET_PREFIX`, `SUJET_SEP`, `label_has_prefix` | weekly |
| SUB-06 | Banner on the themes overview when labels still use the old exclusive format: number of distinct labels to migrate (themes, management labels, and the version label family when its prefix ends with a double colon), link to the migration page; shown only with the repository-management capability and never in the shared view | `app/main.py::_legacy_label_count`, `_default_migration_families` | never |
| SUB-07 | Overview header: number of themes, project, time of the last cache refresh; theme counts come from the local cache, never from a live read of the items | `templates/gitlab_sujets.html` | rare |
| SUB-08 | Overview row figures: total, closed, open (badge), open must-have, open optional, weighted progress bar (tooltip also gives the closed percentage), per-state counts with the near-final states highlighted, "N without state" warning; each row links to the theme report | `app/gitlab_queries.py::subjects_view`, `templates/gitlab_sujets.html` | rare |
| SUB-09 | Weighted progress: a closed item counts 1, an open item with a workflow state counts (rank + 1) / (number of states + 1), an open item without state counts 0; the theme figure is the rounded mean ×100, and the plain closed percentage is given next to it | `app/gitlab_queries.py::workflow_progress`, `_issue_progress_weight` | rare |
| SUB-10 | Theme tree: rows sorted by full name, indented by depth, short name shown with the full label; a toggle on each parent and "expand all" / "collapse all" buttons are meant to hide and show descendants (client side only). Reference defect to settle: the script splits paths on the old double-colon separator, so descendants are never hidden | `templates/gitlab_sujets.html` (script), `subjects_view` (`depth`, `parent`, `has_children`) | rare |
| SUB-11 | Empty themes: tracker labels of the theme family carried by no cached item are read live from the tracker (not in the shared view) and listed greyed, with zero counts, "no item assigned" and no report link; they also feed the theme selectors and the children detection; if the tracker call fails they are silently missing (a warning is logged) | `app/main.py::_render_gitlab_sujets` | rare |
| SUB-12 | Create a theme: the name must start with the theme prefix and a single colon (form pattern), the label is created in the tracker with a fixed default colour; a tracker error is logged and the user is redirected back without a message; needs the repository-management capability and a configured tracker (button disabled otherwise) | `POST /gitlab/labels`, `templates/gitlab_sujets.html` | rare |
| SUB-13 | Rename a theme: inline form after a confirmation prompt; every tracker label equal to the theme or under it (sub-themes keep their suffix) is renamed, then the local cache is rewritten so the items show the new name at once; empty or unchanged name does nothing; a label that fails to rename is logged and skipped without a message | `POST /gitlab/labels/rename` | rare |
| SUB-14 | Delete a theme label: inline confirmation stating that items are kept and sub-themes are deleted too; every tracker label equal to the theme or under it is deleted, then removed from the cached labels of all items; a failing label is logged and skipped without a message | `POST /gitlab/labels/delete` | rare |
| SUB-15 | Theme report summary strip: total, closed, open, must-have count (tooltip), optional count, weighted progress with the closed percentage, count of open items without state (blocked-flagged items are not counted as stateless) | `templates/gitlab_sujet_detail.html`, `subject_detail` | rare |
| SUB-16 | Progress by state: one step per workflow state present among the open items, in workflow order, with its count and a "development done" tag on near-final states; an extra "no state" step; a collapsible list of the stateless items (link, title, assignees or "unassigned") | `subject_detail`, `workflow_breakdown`, `templates/gitlab_sujet_detail.html` | rare |
| SUB-17 | Copyable response block: title line (theme, number of items, weighted progress); bullets for closed (count and percentage) and open (count, of which must-have with the configured mandatory milestone in brackets when set, of which optional); warning bullets for blocked items and stateless items; per-state counts, near-final marked "development done, integration pending"; then one numbered list of the open items in processing order | `templates/gitlab_sujet_detail.html` (`moe-copy`) | rare |
| SUB-18 | Each line of the numbered list: item link, [priority · importance], title, state (or "no state"), release label with due day/month (or "no due date", or "no release"), assignees (or "unassigned"), "blocked by" with the open item links and the waiting request numbers (linked when a request tracker URL is set); same line layout as the work queues | `templates/_work_items.html::work_item_line`, `app/gitlab_queries.py::work_item` | rare |
| SUB-19 | "Copy" button: copies the block as rich text (HTML with inline styles) plus plain text, short confirmation on the button; falls back to a selection copy, then to a message asking to select the text by hand; closed items are not part of the copied block | `templates/_work_items.html::copy_block_script('copy-moe-btn', 'moe-copy')` | rare |
| SUB-20 | Open-items table of the theme report: position, link, title, priority and importance badges (optional items dimmed), state badge (near-final in another colour; "blocked" badge for a blocked-flagged item; "no state" badge otherwise), release, assignees, blockers, edit panel; selection checkboxes for the bulk bar | `templates/gitlab_sujet_detail.html` | rare |
| SUB-21 | Blockers column: an open work-item blocker as a red badge with link; a lifted one (closed or near-final) struck through with a check; a waiting request as a badge with link (when a request tracker URL is set); a resolved request struck through; "-" when none | `templates/gitlab_sujet_detail.html`, `app/gitlab_queries.py::issue_blockers` | rare |
| SUB-22 | Processing order of a theme: computed over the whole backlog, so a blocker outside the theme still lends its urgency to the theme items it blocks, but only theme items are listed; order = importance (must-have, none, optional), release (nearest due date, then version number, no release last), priority, then depth in the blocking chain, then most advanced state first (finish what is started), then number | `app/gitlab_queries.py::dependency_order_keys`, `work_order_key`, `phase_order_rank` | rare |
| SUB-23 | Closed items of a theme: list with a "closed" badge, link, title, assignees or "unassigned"; not paginated | `templates/gitlab_sujet_detail.html` | rare |
| SUB-24 | Scope of a theme report: items carrying exactly the theme label; a parent theme includes its sub-themes' items only because ancestor labels are added when a theme is assigned; the theme name is read from the URL (encoded), and an unknown name gives an empty report, not an error | `subject_detail`, `app/main.py::_render_gitlab_sujet_detail` | rare |
| SUB-25 | Shared (read-only) themes pages: no create form, rename or delete buttons, no items-without-theme section, no edit panels, no bulk bar, no live tracker reads, no migration banner; the same figures and the copy button remain | `app/main.py::shared_gitlab_sujets`, `shared_gitlab_sujet_detail` | never |
| SUB-26 | The theme report is reachable from the overview (theme name or "Report" button), from the themes order of the dependencies panel, and has back links to the overview and the backlog | `templates/gitlab_sujets.html`, `templates/_dependencies.html`, `templates/gitlab_sujet_detail.html` | rare |

## Decisions

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18): the rewrite corrects SUB-10. The corrected behaviour is written in the
  domain's spec, and the parity oracle does not pin the defect ([conformance spec](../spec/conformance.md)).
- **SUB-25 is kept** (recommended, owner's delegation of 2026-12-19): `never` used so far, as the share link (S10); kept with it
  ([exports and sharing](exports-and-sharing.md), § Decisions).
- **SUB-06 is deferred** (recommended, owner's delegation of 2026-12-19): `never` shown any more, the change of label scheme it announces
  is past; deferred with the label migration ([backlog](backlog.md), § Decisions).

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [x] Spec issue opened (Phase 3)

## Genericity notes

- The report title ("delivery team response") is wording for the instance: make it configurable or neutral.
- The theme prefix and separator are fixed in the reference implementation (SUB-05): make both configuration, with the importance labels and the mandatory milestone shown in SUB-17.
