# Exports and read-only sharing (EXP)

Prefix: EXP. Issue: #22. Spec to write: `exports-and-sharing.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| EXP-01 | PDF prioritisation report by batch, on the filtered selection | `app/pdf.py`, `/export/pdf` | ? |
| EXP-02 | CSV export of the links, with one priority/comment column pair per stakeholder | `app/csv_export.py`, `/export/csv` | ? |
| EXP-03 | "Copy the table": the table as displayed, copied as inline-styled HTML plus plain text, with the applied filters recalled; fallback opens `/export/html` | `app/html_export.py`, `templates/export_table.html` | ? |
| EXP-04 | Followed custom fields as a column right after the version in the four exports (PDF, Excel, CSV, e-mail table) | `app/pdf.py`, `app/excel.py`, `app/csv_export.py`, `app/html_export.py` | ? |
| EXP-05 | Read-only share link with a token: links dashboard, backlog, weekly report, roadmap, themes, theme report; no write possible | `/shared/{token}/…` | ? |
| EXP-06 | Share base URL setting and a local diagnostic of network sharing | `scripts/diagnose-share.sh` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Sharing depends on the UI decision (#3).
