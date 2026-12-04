# Weekly report (RPT)

Prefix: RPT. Issue: #19. Spec to write: `weekly-report.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| RPT-01 | Always-current report over a 7, 14 or 30 day window: items created and closed, new blockages, milestone entries, ongoing milestones with risk and projection | `/gitlab/report`, `templates/gitlab_report.html` | ? |
| RPT-02 | Items carrying the flag label (configurable) are highlighted: count at the top and a dedicated panel | `templates/gitlab_report.html` | ? |
| RPT-03 | The current state (blockages, bottlenecks, stuck items) is deliberately not repeated: it lives on the backlog page | `templates/gitlab_report.html` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Read-only sharing of this page is in EXP.
