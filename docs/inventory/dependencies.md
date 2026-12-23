# Dependency engine (DEP)

Prefix: DEP. Issue: #12. Spec: `dependencies.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| DEP-01 | A "Blocked by" section in the description declares blockers: requests by URL, work items by `#id`, `!id` or URL | `app/dependencies.py` | daily |
| DEP-02 | The section is normalised into a table between markers, one row per blocker (reference, source, version, status, lifted/blocking), with a help sentence; idempotent | `app/dependencies.py` | daily |
| DEP-03 | Lift rules: a work item blocker is lifted when closed or in a near-final state; a request blocker when resolved or closed. Lifted rows stay and become blocking again if the blocker goes back; only a manual removal deletes a row | `app/dependency_rules.py` | daily |
| DEP-04 | A request entered by hand (not tracked as a link) gets a context table (subject, status, version, batch) and its state is followed, with nothing written to the request tracker | `app/dependencies.py` | daily |
| DEP-05 | Native "is blocked by" links are the source of truth: the section mirrors them; a manual addition is imported as a native link; a removal from the section alone comes back; a removed native link disappears; failed operations are retried from the sync marker; "relates to" towards a blocker becomes "is blocked by"; open items of the same project only | `app/dependencies.py::merge_blockers` | daily |
| DEP-06 | Derived states: "Blocked" set on an open item waiting for an active blocker; when lifted it becomes "Solvable" unless another workflow state remains (the previous state is not restored); set again if a blocker regresses; closed items are never touched; both states are configurable labels (empty = off) | `app/dependency_rules.py::is_blocked`, `blocked_label_change`, `app/gitlab_pilotage.py::apply_blocked_labels` | daily |
| DEP-07 | Milestone propagation: a blocked item gets at least its blocker's milestone; a request blocker's version maps to the versioned milestone convention (forced `v` prefix); unprefixed milestones of that convention are harmonised; a milestone is never lowered (version comparison) | `app/dependency_rules.py` | daily |
| DEP-08 | A missing versioned milestone can be created automatically (setting, off by default), due N working days ahead (default 50); otherwise, or if creation fails, the milestone is not imposed and a warning is logged | `app/gitlab_pilotage.py::propagate_dependencies` | daily |
| DEP-09 | Priority propagation: a blocker is one level above what it blocks; a priority is never lowered; at the top level both stay there, with a notice; any open item in a dependency without priority first gets the lowest-level default priority (then the rule applies); only work-item blockers raise priority | `app/dependency_rules.py::compute_plan`, `_resolve_priorities` | daily |
| DEP-10 | Must-have items without a milestone get the configured mandatory milestone (empty = off); only if that milestone already exists in the tracker (it is never created) | `app/gitlab_pilotage.py::backfill_ancestor_labels` | daily |
| DEP-11 | Ancestor labels are completed (`theme:a:b` ⇒ `theme:a`), on every cached item, in one write with the mandatory milestone | `app/gitlab_pilotage.py::backfill_ancestor_labels` | daily |
| DEP-12 | Cycles are detected; the items involved are left as they are, with a notice in the history | `app/dependency_rules.py` | daily |
| DEP-13 | Every automatic change is journaled with its cause ("priority P1, one level above !42 that it blocks"), one history entry per item | `app/orchestrator.py::iter_full_sync`, `app/gitlab_pilotage.py` | daily |
| DEP-14 | Preview without writing: the plan is computed by a pure function and shown on a page | `/gitlab/dependencies/preview`, `compute_plan` | daily |
| DEP-15 | Dependencies panel shared by the backlog and theme pages, hidden when there is nothing to show: recommended topological order of themes (theme pages only; blockers first, larger blockers first), "blocks N" and "blocked ×N" badges, cycle detection between themes | `templates/_dependencies.html`, `app/gitlab_queries.py::subject_dependency_order` | weekly |
| DEP-16 | Blockages panel: open items with a declared blocker, what each waits for (open work-item blockers, lifted ones struck through, request blockers), since when (date the blocked state was set) and a "blocked" or "unblockable" status | `templates/_dependencies.html`, `app/gitlab_queries.py::blocked_issues_view` | weekly |
| DEP-17 | Version inversion alert (an open item blocked by an open item of a strictly later version), shown only when present, sorted by version then ID | `templates/_pilotage_panels.html`, `app/gitlab_queries.py::cross_version_blockers` | weekly |
| DEP-18 | Section recognition: a heading of any level 1 to 6 reading "Blocked by" (ignoring case and accents, optional trailing colon); the section runs to the next heading | `app/dependencies.py::_section_bounds` | daily |
| DEP-19 | Reference parsing: URLs of work items (issue or work-item paths) and of requests, short `#id` and `!id` references outside Markdown links, table rows read by their source column, free text in the section parsed too; duplicates removed keeping order; the help sentence is never parsed as a dependency | `app/dependencies.py::parse_blocked_by` | daily |
| DEP-20 | The older table format (one row per source, with version notes) is read and rewritten in the one-row-per-blocker format, keeping the versions | `app/dependencies.py::existing_rows` | daily |
| DEP-21 | Placement: the section is put just above the steering block when there is one, else replaced in place, else appended; no empty section is created when there is no dependency and no section | `app/dependencies.py::upsert_blocked_by`, `set_gitlab_dependencies` | daily |
| DEP-22 | Editing "blocked by" from the item edit form: the multi-selection is the complete list of work-item blockers, an item cannot block itself, native links are created and removed first, and the description is written only if it changes | `POST /gitlab/issues/{iid}/update`, `app/dependencies.py::set_gitlab_dependencies` | daily |
| DEP-23 | Request blockers are refreshed at each run from the link cache, else read from the request tracker (read-only, best-effort): an unreadable request keeps the version, status and context already written; the scheduled automation keeps them as written | `app/gitlab_pilotage.py::normalize_blocked_by` (and the request-info gathering before it) | daily |
| DEP-24 | Native link mirror details: only open items are processed, links to other projects are never touched, a mutual block is never created (warning), an item never blocks itself, and a link failure is retried at the next run; the mirror can be switched off by a setting (on by default) | `app/gitlab_pilotage.py::sync_native_blockers`, `apply_native_blockers` | daily |
| DEP-25 | Propagation scope: only between open items; closed items and cycle members are left out; a blocked item takes the highest milestone among its work-item blockers and the best version among its request blockers | `app/dependency_rules.py::compute_plan` | daily |
| DEP-26 | A work-item blocker's status in the table has only three values (open, development finished, closed), so a phase change of the blocker does not rewrite the description; "development finished" and "closed" are lifted; a blocker not read is treated as blocking | `app/dependency_rules.py::blocker_status` | daily |
| DEP-27 | Normalisation compares descriptions semantically (line endings, trailing spaces and edge blank lines ignored), so a round trip through the tracker never causes a write | `app/dependencies.py::descriptions_equivalent` | daily |
| DEP-28 | The dependency engine runs in a fixed order after the backlog refresh: request blockers of tracked links, ancestor labels and mandatory milestone, native link mirror, milestone and priority propagation, "Blocked by" normalisation, blocked and solvable state; a summary notice gives the count of each step | `app/orchestrator.py::iter_full_sync` | daily |
| DEP-29 | Preview content: for each item that would change, current and target priority and milestone with their reasons, plus the notices (cycles, impossible gap); reads the request tracker for versions (best-effort) and writes nothing | `/gitlab/dependencies/preview`, `templates/dependency_preview.html` | weekly |

## Decisions

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18): the rewrite corrects DEP-05 (non-positive numbers are re-appended when blockers are merged), DEP-15 (themes downstream of a cycle are listed as cycles), DEP-12 (items downstream of a cycle are reported as cycles), DEP-07 (the releases of closed items are harmonised) and, found on 2026-12-23 (#114), DEP-16 (an item that waits for a request alone reads as unblockable, and an item that names itself is listed among its own blockers; DEP-15 counts the second one too). The corrected behaviour is written in the
  domain's spec, and the parity oracle does not pin the defect ([conformance spec](../spec/conformance.md)).

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [x] Spec issue opened (Phase 3)

## Genericity notes

- DEP is the first `commonMain` module shared with native WALL-E: it must not depend on the JVM.
- DEP-01/02/05: the description representation is only needed when the tracker lacks native links (provider capability).
- DEP-07/08: the milestone naming convention and the version-to-milestone mapping are profile configuration.
- Hard-coded in the reference, to become configuration: the milestone suffix of the convention, the label prefix and ordering of the priority scale, the must-have label, and the lowest-level default priority (DEP-09).
