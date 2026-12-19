# Categorisation page (TRI)

Prefix: TRI. Issue: #14. Spec to write: `categorisation.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| TRI-01 | Lists open items missing at least one categorisation criterion | `/gitlab/tri`, `templates/gitlab_triage.html` | weekly |
| TRI-02 | Any number of criteria (name and label prefix) in settings; multi-value is deduced from the prefix (`x::` exclusive, `x:` multi-value) | `app/settings_sections.py`, `app/main.py` | weekly |
| TRI-03 | When no criteria list has ever been saved, a workflow criterion (prefix of the configured workflow states, only if states are configured and no criterion has that prefix) is added to the defaults; a saved list is used as is, so removing it holds | `app/gitlab_queries.py` | weekly |
| TRI-04 | Counters per criterion, clickable as filters; creation window 7/14/30 days or all; complete items hidden by default | `templates/gitlab_triage.html` | weekly |
| TRI-05 | Row-by-row fixing through the standard edit route: a multi-value criterion adds a label, otherwise it replaces the value with the same prefix | `POST /gitlab/issues/{iid}/update` | weekly |
| TRI-06 | State labels carried by items but missing from the configured workflow list are flagged, to be placed in settings | `templates/gitlab_triage.html` | weekly |
| TRI-07 | "Automations" panel: download of the CI robot files (script and CI job) | `/gitlab/tri/fichiers/{name}` | rare |
| TRI-08 | A criterion is missing when the item has no label of its prefix; a single-colon prefix does not match the old exclusive form of the same family | `app/gitlab_queries.py::triage_values`, `label_has_prefix` | weekly |
| TRI-09 | Precise-theme rule (setting, on by default): the theme criterion counts as missing while an item has a theme that has known sub-themes in the backlog and none of its own sub-themes; the cell shows a "to specify" badge; the robot applies the same rule | `app/gitlab_queries.py::imprecise_subjects`, `triage_view` | weekly |
| TRI-10 | Counters are computed on the creation window before the "missing" and "show complete" filters: "to complete / total", one per criterion, and the percentage of complete items (100 when there is no item) | `app/gitlab_queries.py::triage_view` | weekly |
| TRI-11 | Parameters: window in days (0 = all, clamped to 0..365 though the page offers 7, 14, 30, all), "missing" criterion index (out of range ignored), show complete, sort (most recent first by creation date, or least filled first, stable); they are kept in the return address of every fix | `app/main.py::gitlab_triage`, `triage_view` | weekly |
| TRI-12 | Row: title, author ("unknown" if none), creation date, the labels held per criterion as badges, a "missing" badge, a score of filled criteria out of all; closed items never appear | `templates/gitlab_triage.html`, `app/gitlab_queries.py::triage_view` | weekly |
| TRI-13 | Choices offered per criterion are the labels of its prefix known in the backlog, minus those the item already holds; a multi-value criterion offers "add", an exclusive one a plain choice; a criterion with no label yet is listed in a hint (the first one is typed in the bulk bar) | `app/gitlab_queries.py::triage_view`, `templates/gitlab_triage.html` | weekly |
| TRI-14 | Exclusive criterion fix: the same scope rule as the edit route removes the held values of the same configured prefix (or natural scope); a label already held is neither added nor removed | `app/gitlab_queries.py::plan_scoped_labels`, `label_scope` | weekly |
| TRI-15 | The bulk edit bar is available on this page to the management capability; per-row save needs the issue write capability; the criteria link needs the settings administration capability | `templates/gitlab_triage.html` | weekly |
| TRI-16 | Criteria validation on save: a row needs both a name and a prefix, two criteria cannot share a prefix, blank rows are ignored, a prefix without trailing colon gets the exclusive double colon; errors block the save | `app/gitlab_queries.py::normalize_triage_criteria` | weekly |
| TRI-17 | A saved criterion on the retired scope of an old state family is dropped when the list is read | `app/settings_store.py::triage_criteria` | weekly |
| TRI-18 | Banners: tracker not configured; no criterion configured (link to settings) | `templates/gitlab_triage.html` | weekly |
| TRI-19 | Automations panel (collapsed, absent when the files cannot be generated): lists the engine actions and, from the settings, the reminder delay, follow-up rule and caps, the per-run caps, the setup steps (project token, files, daily schedule in simulation first), and shows each generated file in a read-only box; a warning appears when the start date is not set (today is then used) | `templates/gitlab_triage.html`, `app/main.py::_triage_files` | rare |
| TRI-20 | Generation: refused without any criterion or without marker label (the panel hides, the download answers not found); a missing embedded source only hides the panel; download file names are the script file and a job file | `app/main.py::_triage_files`, `gitlab_triage_file`, `app/triage_script.py::build_script` | rare |

## Decisions

_None yet._

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [x] Spec issue opened (Phase 3)

## Genericity notes

- TRI-07 changes with native WALL-E: the panel distributes a binary and its CI job instead of a generated script (#15).
- The criteria are generic, but the workflow-state criterion and the precise-theme rule assume the theme and state families of the reference profile: both must come from profile configuration (TRI-03, TRI-09).
