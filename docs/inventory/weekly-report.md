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
| RPT-01 | Always-current report over a 7, 14 or 30 day window: items created and closed, new blockages, milestone entries, ongoing milestones with risk and projection | `/gitlab/report`, `templates/gitlab_report.html`, `app/gitlab_queries.py::report_window` | weekly |
| RPT-02 | Items carrying the flag label (configurable) are highlighted: count at the top and a dedicated panel; an empty flag label switches the pill and the panel off | `templates/gitlab_report.html`, `app/gitlab_queries.py::flagged_issues` | weekly |
| RPT-03 | The current state (blockages, bottlenecks, stuck items) is deliberately not repeated: it lives on the backlog page | `templates/gitlab_report.html` | weekly |
| RPT-04 | Period choice: preset buttons for 7, 14 and 30 days (the active one highlighted), and a "from / to" form for a free calendar range (start required, end optional, neither after today); the `days` parameter accepts any whole number, clamped to 1..3650, 7 by default | `templates/gitlab_report.html`, `app/main.py::_render_gitlab_report` | weekly |
| RPT-05 | Window rules: a sliding window runs from today minus N days to today inclusive (so N + 1 calendar days are covered and shown as the length); in a free range the end defaults to today and is capped at today, the start is capped at today, reversed bounds are swapped, and an unreadable start date falls back to the sliding window | `app/main.py::_render_gitlab_report`, `_parse_report_date`, `report_window` | weekly |
| RPT-06 | The report is computed on the fly from the local cache, writes nothing, and states the period dates, its length in days, the project and the time of the last cache refresh ("never" if none) | `app/main.py::_render_gitlab_report`, `templates/gitlab_report.html` | weekly |
| RPT-07 | Period statistics, each compared with the previous period of the same length ending the day before: created, closed, net balance (created minus closed), new blockages, release entries, median lead time in days; arrow up, down or equal, signed difference and previous value, "n/a" when either side is missing; green or red according to the good direction (closed up, balance, blockages and lead time down), no colour for created and release entries | `app/gitlab_queries.py::report_period_stats` | weekly |
| RPT-08 | Lead-time line under the statistics: median, 85th percentile and sample size of the items closed in the period, and the average age in days of the new blockages when there are some | `report_period_stats`, `templates/gitlab_report.html` | weekly |
| RPT-09 | Throughput by 7-day slice from the start of the period (the last slice may be shorter): created and closed counts as paired bars scaled to the highest value of the period, slice label with its dates in a tooltip | `report_period_stats` | weekly |
| RPT-10 | Distribution of the active items (created or closed in the period, each counted once) by workflow state (closed items as "closed", stateless as "no state"), by release ("no release") and by assignee (an item counts for each of its assignees, "unassigned" otherwise): the 8 largest groups of each, with count and share | `report_period_stats`, `_share_rows` | weekly |
| RPT-11 | Essentials strip: counts of created, closed, new blockages and release entries; the delivery-time pill (FCS-25) when closed items are dated; the "to raise" pill linking to its panel when a flag label is set | `templates/gitlab_report.html` | weekly |
| RPT-12 | Created and closed lists of the period: newest first, 12 each with link, title, date and release, then "and N others"; "none" when empty | `templates/gitlab_report.html`, `report_window` | weekly |
| RPT-13 | New blockages: open items whose blocked-since date falls in the period, with that date; release entries: open items whose release-entry date falls in the period, with the target release and the date; "none" when empty | `report_window`, `templates/gitlab_report.html` | weekly |
| RPT-14 | Ongoing releases table: releases that are neither done nor empty, with due date and days remaining, projected end with slip badge or "on time", the cautious P85 date, remaining count (near-final items excluded), risk badge (overdue, at risk, ok), link filtering the backlog on that release; "no ongoing release" when empty; same projection inputs as the backlog page (FCS-01, FCS-06) | `app/main.py::_render_gitlab_report`, `templates/gitlab_report.html` | weekly |
| RPT-15 | Flagged panel: columns item, state, workflow state, release and last update date; open items first, then closed ones, each group by most recent update | `app/gitlab_queries.py::flagged_issues` | weekly |
| RPT-16 | Shared (read-only) copy of the report with the same content and the same period controls under the share prefix | `app/main.py::shared_gitlab_report` | weekly |

## Decisions

_None yet._

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- Read-only sharing of this page is in EXP.
- The flag label default is instance-specific: ship it empty (RPT-02).
