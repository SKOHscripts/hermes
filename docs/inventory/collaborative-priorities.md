# Collaborative prioritisation (PRI)

Prefix: PRI. Issue: #21. Spec to write: `collaborative-priorities.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| PRI-01 | Dynamic stakeholders in settings: stable ID, display name, weight (1.0 by default); an owner selected by radio button | `app/participants.py` | ? |
| PRI-02 | Per request: a priority and a comment per stakeholder; final priority = weighted mean of the filled priorities, or an arbitration value that overrides it | `app/models.py`, `app/queries.py` | ? |
| PRI-03 | Inline entry on the links dashboard: own priority, comment, arbitration | `POST /tickets/{id}`, `templates/_ticket_row.html` | ? |
| PRI-04 | Excel export respecting the filters: one priority/comment column pair per stakeholder, plus a visible greyed technical header row with stable keys | `app/excel.py`, `/export/excel` | ? |
| PRI-05 | Excel import with streamed progress (read, merge, sync). It is additive (an empty cell never erases), creates the missing requests (without syncing them), flags undeclared stakeholders and diagnoses a file that starts with the labels row | `POST /import/excel`, `app/excel.py` | ? |
| PRI-06 | Import report: updates, created requests, applied divergences (old → new), errors. Concerned work items are resynced automatically when the import contains only updates | `/import/report/{token}` | ? |
| PRI-07 | Staleness indicator: date of the last import, plus a "to re-import" badge after N days (5 by default) | `templates/dashboard.html` | ? |
| PRI-08 | Followed custom fields of the request tracker come only from sync: the import never reads them | `app/excel.py` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- The priority scale and the arbitration rule are configuration.
