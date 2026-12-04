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
| SUB-01 | Themes overview: counts and progress per theme; create, rename and delete a theme label | `/gitlab/sujets`, `templates/gitlab_sujets.html` | ? |
| SUB-02 | Open items without a theme, with a form to assign one | `templates/gitlab_sujets.html` | ? |
| SUB-03 | Theme report: progress by state, copyable prioritised list of open items (same order as the queues), blocked items flagged with their blockers, closed items | `/gitlab/sujets/{name}`, `templates/gitlab_sujet_detail.html` | ? |
| SUB-04 | The edit panel, the bulk edit bar and the dependencies panel are also available on the theme page | `templates/gitlab_sujet_detail.html` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- The report title ("delivery team response") is wording for the instance: make it configurable or neutral.
