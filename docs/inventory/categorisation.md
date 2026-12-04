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
| TRI-01 | Lists open items missing at least one categorisation criterion | `/gitlab/tri`, `templates/gitlab_triage.html` | ? |
| TRI-02 | Any number of criteria (name and label prefix) in settings; multi-value is deduced from the prefix (`x::` exclusive, `x:` multi-value) | `app/settings_sections.py`, `app/main.py` | ? |
| TRI-03 | A workflow criterion (at least one state label) is always added | `app/gitlab_queries.py` | ? |
| TRI-04 | Counters per criterion, clickable as filters; creation window 7/14/30 days or all; complete items hidden by default | `templates/gitlab_triage.html` | ? |
| TRI-05 | Row-by-row fixing through the standard edit route: a multi-value criterion adds a label, otherwise it replaces the value with the same prefix | `POST /gitlab/issues/{iid}/update` | ? |
| TRI-06 | State labels carried by items but missing from the configured workflow list are flagged, to be placed in settings | `templates/gitlab_triage.html` | ? |
| TRI-07 | "Automations" panel: download of the CI robot files (script and CI job) | `/gitlab/tri/fichiers/{name}` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- TRI-07 changes with native WALL-E: the panel distributes a binary and its CI job instead of a generated script (#15).
