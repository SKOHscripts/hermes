# Work queues and planner, the "To do" page (QUE)

Prefix: QUE. Issue: #16. Spec: `work-queues.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| QUE-01 | One queue per step, from the most advanced to the least: acceptance validated (to close), acceptance in progress, acceptance to assign, other acceptance values (to launch), integrated, to integrate, control and monitoring, development, next to start (ready and solvable), to specify, to draft requirements, other states, to qualify (no state); empty queues are not shown | `app/gitlab_queries.py::work_queues`, `_PLAN_STEPS` | weekly |
| QUE-02 | Order inside a queue by readable rules: importance (optional always last), then due soon (overdue or within N days, 30 by default, 0 = off), then priority, then due date. A blocker inherits the strongest urgency of what it blocks, transitively. Ties: waits for nothing first (depth in the chain), unblocks most, oldest in state (state entry date, else creation), then number | `work_queues`, `plan_urgency` | weekly |
| QUE-03 | Each line says why it is there, in its dependencies cell: unblocks !y, priority for !x (inherited urgency), blocked by (work items or requests); the due date column turns bold when overdue | `templates/gitlab_plan.html::deps_cell` | weekly |
| QUE-04 | Waiting list (items in the blocked state) grouped by blocker (request or work item, a multi-blocked item appears under each), the group holding the most urgent item first, then the largest, then initiative rank; items waiting only for work items are not here but in "next to start" (QUE-13) | `work_queues`, `plan_by_macros` | weekly |
| QUE-05 | Inconsistencies listed apart: in progress without assignee, cites a blocker without being blocked (or the reverse), no state, no priority | `work_queues` | weekly |
| QUE-06 | Queue limit (10 by default, 0 = all), set at the top of the page and saved for everyone (capability), or in settings; a non-numeric input changes nothing; a one-off query parameter overrides it without saving (the page has no link for it) | `POST /gitlab/plan/limite`, `GET /gitlab/plan` | weekly |
| QUE-07 | Legacy view by milestone then theme, collapsed under the list | `templates/gitlab_plan.html` | rare |
| QUE-08 | Initiatives: ordered name, themes (sub-themes included) and weight, plus a weight for other themes; stored in the application settings, nothing written to the tracker | `POST /gitlab/plan/macros` | weekly |
| QUE-09 | Weighted smooth round-robin in each queue; weight 0 = after all others | `app/gitlab_queries.py::interleave` | weekly |
| QUE-10 | An item in several initiatives goes to the best ranked. A blocker is attached to the highest initiative of what it unblocks (transitively), appears once and never after what it blocks | `plan_by_macros`, `_blockers_first` | weekly |
| QUE-11 | Optional items stay in their queue, always after all the others (two passes), except those that unblock a more important item | `plan_by_macros` | weekly |
| QUE-12 | "Next to start" merges ready and solvable items, ranked together, with a "Solvable" column | `SOLVABLE_PHASE`, `solvable_column` | weekly |
| QUE-13 | An item blocked only by work items joins "Next to start" right after its last blocker (chains included). Only items waiting for requests stay in the waiting list | `DEFERRED_STEP`, `_after_blockers` | weekly |
| QUE-14 | Tables with one column per datum: initiative, item, title, (solvable), due date (red when overdue), dependencies (unblocks, priority for, blocked by). Waiting table: blocker → items held | `templates/gitlab_plan.html::plan_table` | weekly |
| QUE-15 | "Copy for the team": rich copy (HTML with inline styles, plus plain text) with the explanation (initiative order, share of places, construction rules) | `copy_block_script` | weekly |
| QUE-16 | "Copy next dev and analysis": the same explanation, with only "Next to start" and "To specify" | `copy_block_script(brief=true)` | weekly |
| QUE-17 | Summary line: total, count per step, optional count, waiting count | `templates/gitlab_plan.html` | weekly |
| QUE-18 | Step of an item: blocked label first (waiting list), then the acceptance label value (validated, in progress, to assign, any other value goes to "to launch"; prefix configurable, empty = off, case ignored), then its workflow state, no state = "to qualify", an unmapped state = "other states" | `app/gitlab_queries.py::plan_step` | weekly |
| QUE-19 | Mapping of states to queues is by state short name, case ignored: integrated; to integrate (several states); control and monitoring (two states); development; next to start (ready and solvable); to specify; to draft requirements | `_PLAN_STEPS` | weekly |
| QUE-20 | Only open items are planned; closed items never appear | `work_queues` | weekly |
| QUE-21 | Dependency graph used for ordering counts work-item links only; a blocker in a near-final state no longer blocks; cycles are tolerated (the cycle edge is ignored for depth) | `app/gitlab_queries.py::_dependency_graph` | weekly |
| QUE-22 | The limit applies only to the not-started queues (acceptance to assign and to launch, next to start, to specify, to draft, other, to qualify) and to the waiting groups, with a "+ N more, same order" line; queues in progress are always complete | `work_queues`, `plan_by_macros` | weekly |
| QUE-23 | An item is attached to the highest-ranked initiative among its own themes and those of items it unblocks (transitively), shown as "via !x" when inherited; sub-themes and case are matched; no match = "other themes" | `plan_by_macros`, `_macro_index` | weekly |
| QUE-24 | Each initiative shows its share of places: percent of the total of positive weights, rounded; weight 0 means "after the others" | `plan_by_macros` | weekly |
| QUE-25 | Initiatives form (management capability): rank number orders rows (invalid rank = position), a row without name or themes is dropped, themes comma or semicolon separated with optional prefix, weight a whole number at least 0 (invalid = 1), other-themes weight (empty = 0, invalid = 1), three blank rows to add; other roles see a read-only message | `POST /gitlab/plan/macros`, `normalize_macros` | weekly |
| QUE-26 | Copy mechanics: rich HTML plus plain text to the clipboard with a selection fallback, a confirmation text on the button, a message when impossible; styles are inline so mail clients keep them | `templates/_work_items.html::copy_block_script` | weekly |
| QUE-27 | Capacity panel: historic cadence with its period; per dated milestone: open items, due date, weeks left (one decimal), cumulative needed rate (items not done of this and earlier milestones, near-final excluded, divided by weeks left), "overdue" or "above cadence" badges | `app/gitlab_queries.py::work_plan` | weekly |
| QUE-28 | Legacy view detail: grouped by milestone then by the leaf themes of the item, ordered importance, milestone due date then version, priority, state, number, each line "item, priority and importance, title, state, assignees, blocked by"; has its own copy button; hidden without open items | `work_plan`, `work_order_key`, `templates/_work_items.html::work_item_line` | rare |
| QUE-29 | Empty states: no open item gives a message to refresh the backlog; the page needs the backlog read capability | `templates/gitlab_plan.html` | weekly |
| QUE-30 | Waiting group row: the blocker as a tracker link or request link (link only when the base address is configured), the retained items listed | `templates/gitlab_plan.html` | weekly |
| QUE-31 | Defects to decide: the "in state for n days" explanation and the state-entry age are computed but not displayed on the current page | `templates/_work_items.html::work_item_why` | weekly |

## Decisions

- **Reference defects are fixed, not reproduced** (owner, 2026-12-18). QUE-31 is settled by the owner on 2026-12-27:
  the days in the state are not shown ([work queues spec](../spec/work-queues.md), § Decisions).
- **QUE-01, QUE-04, QUE-13 and QUE-16 are changed** (owner, 2026-12-26, #198), so that the page reads from top to bottom
  ([the plan](../spec/plan-order.md)). "Almost finished" comes before the queues of QUE-01, and "after unblocking" after
  them. An item blocked only by work items is no longer in "next to start": it is after unblocking when each of them
  stands on a line above, and in the waiting list otherwise. The copy of QUE-16 also takes what its lines unblock.

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [x] Spec issue opened (Phase 3)

## Genericity notes

- The list of steps and their mapping to workflow states is profile configuration. Today it is partly hard-coded in `_PLAN_STEPS`.
- The planner is pure: it is the best candidate for exhaustive golden fixtures.
- The mapping of states and acceptance values to queues (QUE-18, QUE-19) is hard-coded by state names: in the native version it is part of the profile (ordered states with a queue each).
