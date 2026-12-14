# Forecasting, release readiness and roadmap (FCS)

Prefix: FCS. Issue: #18. Spec to write: `forecast.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| FCS-01 | Team throughput: items done per week (closed or near-final), all versions together, over a window (12 weeks by default) with fallback to the whole history when the window is empty; the measurement period is shown | `app/gitlab_queries.py` | ? |
| FCS-02 | Effort-weighted remaining work, from observed phase durations (median per phase), with proxy then uniform fallback | `app/gitlab_queries.py` | ? |
| FCS-03 | Per milestone: progress, due date, projected end (remaining ÷ throughput, from the milestone start date), slip in days and risk (ok, at risk, late, done, empty) derived from that slip | `app/gitlab_queries.py` | ? |
| FCS-04 | Working days: weekends, French public holidays (on by default, can be switched off), extra team holidays | `app/workdays.py` | ? |
| FCS-05 | Overlap alert when a version's projected end passes the next version's start | `app/gitlab_queries.py` | ? |
| FCS-06 | Monte Carlo forecast: cautious P85 date from weekly throughput samples (26 weeks by default) and N trials (10,000 by default, 0 = off) | `weekly_throughput_samples`, `monte_carlo_forecast` | ? |
| FCS-07 | Version dashboard when a milestone is filtered: state, open/closed, dates, risk, split by state, burn-up (scope vs done, daily snapshots), go/no-go (closed, must-have, blockages, final state, deadline, slip) | `templates/gitlab_pilotage.html` | ? |
| FCS-08 | Team flow: cadence, SLE ("X % delivered in ≤ N days"), bottlenecks per state (median age), stuck in-progress items (age beyond the median or p85 lead time); charts without JavaScript | `templates/_pilotage_panels.html` | ? |
| FCS-09 | Roadmap timeline: milestones side by side on a shared axis; overlaps, gaps, overloads (remaining > throughput × working days of the window) with a suggested carry-over to the next milestone; each milestone links to the filtered inventory | `/gitlab/roadmap`, `templates/gitlab_roadmap.html` | ? |
| FCS-10 | Scope growth from milestone entry dates | `app/gitlab_queries.py` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Recorded divergence to settle at the migration: the percentile rank used by `monte_carlo_forecast` (see the `monte-carlo` skill and `CLAUDE.md` § Repository skills).
- The holiday calendar becomes a configurable calendar (country plus extra days).
