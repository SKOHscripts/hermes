# Work queues and planner, the "To do" page (QUE)

Prefix: QUE. Issue: #16. Spec to write: `work-queues.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| QUE-01 | One queue per step, from the most advanced to the least: acceptance (configurable prefix), integrated, to integrate, control and monitoring, development, next to start (ready and solvable), to specify, to draft requirements, to qualify (no state) | `app/gitlab_queries.py::work_queues` | ? |
| QUE-02 | Order inside a queue by readable rules: importance (optional always last), then due soon (overdue or within N days), then priority. A blocker inherits urgency transitively and goes first. Ties: unblocks most, then oldest in state, then number | `work_queues`, `order_key` | ? |
| QUE-03 | Each line says why it is there: priority for !x, due date, unblocks !y, in state for n days | `templates/_work_items.html::work_item_why` | ? |
| QUE-04 | Waiting list grouped by blocker (request or work item), the most penalising first | `plan_by_macros` | ? |
| QUE-05 | Inconsistencies listed apart: in progress without assignee, cites a blocker without being blocked (or the reverse), no state, no priority | `work_queues` | ? |
| QUE-06 | Queue limit (10 by default, 0 = all) set at the top of the page and saved for everyone (capability), or in settings; a link shows everything | `POST /gitlab/plan/limite` | ? |
| QUE-07 | Legacy view by milestone then theme, collapsed under the list | `templates/gitlab_plan.html` | ? |
| QUE-08 | Initiatives: ordered name, themes (sub-themes included) and weight, plus a weight for other themes; stored in the application settings, nothing written to the tracker | `POST /gitlab/plan/macros` | ? |
| QUE-09 | Weighted smooth round-robin in each queue; weight 0 = after all others | `app/gitlab_queries.py::interleave` | ? |
| QUE-10 | An item in several initiatives goes to the best ranked. A blocker is attached to the highest initiative of what it unblocks (transitively), appears once and never after what it blocks | `plan_by_macros`, `_blockers_first` | ? |
| QUE-11 | Optional items stay in their queue, always after all the others (two passes), except those that unblock a more important item | `plan_by_macros` | ? |
| QUE-12 | "Next to start" merges ready and solvable items, ranked together, with a "Solvable" column | `SOLVABLE_PHASE`, `solvable_column` | ? |
| QUE-13 | An item blocked only by work items joins "Next to start" right after its last blocker (chains included). Only items waiting for requests stay in the waiting list | `DEFERRED_STEP`, `_after_blockers` | ? |
| QUE-14 | Tables with one column per datum: initiative, item, title, (solvable), due date (red when overdue), dependencies (unblocks, priority for, blocked by). Waiting table: blocker → items held | `templates/gitlab_plan.html::plan_table` | ? |
| QUE-15 | "Copy for the team": rich copy (HTML with inline styles, plus plain text) with the explanation (initiative order, share of places, construction rules) | `copy_block_script` | ? |
| QUE-16 | "Copy next dev and analysis": the same explanation, with only "Next to start" and "To specify" | `copy_block_script(brief=true)` | ? |
| QUE-17 | Summary line: total, count per step, optional count, waiting count | `templates/gitlab_plan.html` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- The list of steps and their mapping to workflow states is profile configuration. Today it is partly hard-coded in `_PLAN_STEPS`.
- The planner is pure: it is the best candidate for exhaustive golden fixtures.
