# Dependency engine (DEP)

Prefix: DEP. Issue: #12. Spec to write: `dependencies.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| DEP-01 | A "Blocked by" section in the description declares blockers: requests by URL, work items by `#id`, `!id` or URL | `app/dependencies.py` | ? |
| DEP-02 | The section is normalised into a table between markers, one row per blocker (reference, source, version, status, lifted/blocking), with a help sentence; idempotent | `app/dependencies.py` | ? |
| DEP-03 | Lift rules: a work item blocker is lifted when closed or in a near-final state; a request blocker when resolved or closed. Lifted rows stay and become blocking again if the blocker goes back; only a manual removal deletes a row | `app/dependency_rules.py` | ? |
| DEP-04 | A request entered by hand (not tracked as a link) gets a context table (subject, status, version, batch) and its state is followed, with nothing written to the request tracker | `app/dependencies.py` | ? |
| DEP-05 | Native "is blocked by" links are the source of truth: the section mirrors them; a manual addition is imported as a native link; a removal from the section alone comes back; a removed native link disappears; failed operations are retried from the sync marker; "relates to" towards a blocker becomes "is blocked by"; open items of the same project only | `app/dependencies.py::merge_blockers` | ? |
| DEP-06 | Derived states: "Blocked" set on an open item waiting for an active blocker; when lifted it becomes "Solvable" (the previous state is not restored); set again if a blocker regresses | `app/dependency_rules.py` | ? |
| DEP-07 | Milestone propagation: a blocked item gets at least its blocker's milestone; a request blocker's version maps to the versioned milestone convention (forced `v` prefix); unprefixed milestones of that convention are harmonised; a milestone is never lowered (version comparison) | `app/dependency_rules.py` | ? |
| DEP-08 | A missing versioned milestone can be created automatically (setting), due N working days ahead | `app/dependency_rules.py` | ? |
| DEP-09 | Priority propagation: a blocker is one level above what it blocks; a priority is never lowered; at the top level both stay there, with a notice; any item in a dependency gets a default priority | `app/dependency_rules.py` | ? |
| DEP-10 | Must-have items without a milestone get the configured mandatory milestone (empty = off) | `app/dependency_rules.py` | ? |
| DEP-11 | Ancestor labels are completed (`theme:a:b` ⇒ `theme:a`) | `app/dependency_rules.py` | ? |
| DEP-12 | Cycles are detected; the items involved are left as they are, with a notice in the history | `app/dependency_rules.py` | ? |
| DEP-13 | Every automatic change is journaled with its cause ("priority P1, one level above !42 that it blocks") | `app/orchestrator.py` | ? |
| DEP-14 | Preview without writing: the plan is computed by a pure function and shown on a page | `/gitlab/dependencies/preview`, `compute_plan` | ? |
| DEP-15 | Dependencies panel shared by the backlog and theme pages: recommended topological order of themes, "blocks N" and "blocked ×N" badges, cycle detection, blocked vs unblockable items | `templates/_dependencies.html` | ? |
| DEP-16 | Blockages panel: what each blocked item waits for and since when | `templates/gitlab_pilotage.html` | ? |
| DEP-17 | Version inversion alert (an item blocked by an item of a later version), shown only when present | `templates/_pilotage_panels.html` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- DEP is the first `commonMain` module shared with native WALL-E: it must not depend on the JVM.
- DEP-01/02/05: the description representation is only needed when the tracker lacks native links (provider capability).
- DEP-07/08: the milestone naming convention and the version-to-milestone mapping are profile configuration.
