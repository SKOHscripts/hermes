# Usage scenarios that define parity

Issue: #8.

"The same usage" is defined by these scenarios. S1 to S12 were replayed on the new application at cutover, on
2026-12-27 (#28, with the limits it names), and each step cites the feature IDs it exercises.

The scenarios and their frequencies are confirmed by the owner (2026-12-22); a missing one is added here.

## Scenarios

| # | Scenario | Frequency |
|---|---|---|
| S1 | Morning: "Sync everything", then check the history for surprising propagations (each change shows its cause) | every day |
| S2 | Weekly meeting: weekly report (7 days), flagged items, then the categorisation page on the 7-day window, fixing rows inline | twice a week |
| S3 | Prioritisation e-mail: "To do" page, adjust initiatives and queue limit, "Copy next dev and analysis", paste in an e-mail | every week |
| S4 | Release readiness: filter a milestone, read burn-up, risk, P85 date and go/no-go | twice a week |
| S5 | Roadmap balancing: spot an overloaded milestone, then move items to the next one with the bulk edit bar | every week |
| S6 | Collaborative prioritisation campaign: Excel export, stakeholders fill it, import, check applied divergences, sync | every 2 weeks |
| S7 | New dependency: declare "blocked by" in the tracker, preview the propagation, sync; WALL-E applies the same rules daily in CI | every week |
| S8 | Release notes: parent issue, draft, edit sections, resync, PDF | every 2 weeks |
| S9 | Theme report: open a theme, copy the delivery team response | less than once a month |
| S10 | Read-only share link sent to reviewers | never yet: not usable |
| S11 | Onboarding a colleague: give a role password, they enter their own token in "My connections" | never yet: not usable |
| S12 | Author reminders: WALL-E comments on incomplete issues after N days, with follow-ups | every day |

Frequencies given by the owner on 2026-12-18 (#8). Those of S9, S10 and S11 were recommended on 2026-12-19 under the
owner's delegation, and confirmed on 2026-12-22 with the usages of the inventories. S9 is done on request, less often
than the weekly e-mail of S3, which took over most of its use. S10 and S11 were never played in the reference
implementation, where they were not usable. The three were kept and replayed at cutover (S11 as far as the settings
page, which the demo lacks): [decision 0002](../decisions/0002-ui-architecture.md) chose the architecture that keeps
share links and roles. S8 is to be made more fluid and easier to use than in the reference implementation: the
release-notes spec takes it up.

The *Usage* column of each inventory takes, for a feature, the most frequent scenario that exercises it in the table
below: `daily` for "every day", `weekly` for "every week" and "twice a week", `monthly` for "every 2 weeks" (the
column has no value between weekly and monthly), and `rare` for S9. A feature exercised only on a condition ("when
the report is exported"), only by S10 or S11, or by no scenario has no frequency to take: its usage was recommended
row by row on 2026-12-19, under the same delegation, from the reference implementation, its documentation and its
history. A feature that only S10 or S11 exercises is `never`, with a decision in its inventory, unless the owner
already uses it alone (the owner's own login, setting up the roles).

## Beyond parity

Replayed at the end of Phase 7, not at cutover: the reference implementation cannot play it
([decision 0010](../decisions/0010-second-provider-github-issues.md), #46).

| # | Scenario | Frequency |
|---|---|---|
| S13 | Steering the [wip] suite: sync the issues of wip, HERMES and Kairos from GitHub, follow the epics, their sub-issues and the "blocked by" links across the three repositories, read the progress of each step; autonomous agents replay it through the interface, within their bounds | ? |

## Features each scenario exercises

Mapped by the audit of the inventories against the reference code (#9 to #24). Starting the application and logging in
come before every scenario and are not repeated: DSK-02, DSK-03, DSK-08, DSK-09, and CFG-06, CFG-16 to CFG-19 once
roles exist. The mapping of S13 is a forecast: the reference cannot play it.

| # | Step | Feature IDs |
|---|---|---|
| S1 | Sync everything | PRV-02 to PRV-05, PRV-07 to PRV-09, PRV-15 to PRV-27, PRV-30; LNK-04 to LNK-08, LNK-11, LNK-12, LNK-18 to LNK-22, LNK-26; DEP-01 to DEP-14, DEP-18 to DEP-28; GRD-01 to GRD-11, GRD-13 to GRD-23 |
| S1 | Check the history | PRV-10, PRV-28 to PRV-30; DEP-13; LNK-09 |
| S2 | Weekly report on 7 days | RPT-01, RPT-04 to RPT-16; FCS-03, FCS-06, FCS-15 (ongoing releases); PRV-03 to PRV-06, PRV-26; EXP-08, EXP-10 when the report is exported |
| S2 | Flagged items | RPT-02, RPT-11, RPT-15 |
| S2 | Categorisation page on the 7-day window | TRI-01 to TRI-06, TRI-08 to TRI-18 |
| S2 | Fix rows inline | BKL-03 to BKL-05, BKL-21 to BKL-30; PRV-22; GRD-02 to GRD-07, GRD-09, GRD-17 |
| S3 | "To do" page | QUE-01 to QUE-05, QUE-09 to QUE-15, QUE-17 to QUE-21, QUE-23, QUE-24, QUE-29 to QUE-31; PRV-03; DEP-15, DEP-16 |
| S3 | Adjust initiatives and queue limit | QUE-06, QUE-08, QUE-22, QUE-25 |
| S3 | Copy and paste in an e-mail | QUE-16, QUE-26; EXP-03, EXP-13, EXP-14 when the links table is pasted |
| S4 | Filter a milestone, read the dashboard | BKL-01, BKL-06, BKL-12, BKL-31 to BKL-33; FCS-07, FCS-16, FCS-17, FCS-19, FCS-20, FCS-24; PRV-04 to PRV-06, PRV-23, PRV-24, PRV-26 |
| S4 | Burn-up | FCS-21, FCS-22 |
| S4 | Risk and P85 date | FCS-01 to FCS-06, FCS-11 to FCS-15, FCS-18, FCS-33, FCS-34; DEP-16, DEP-17 |
| S4 | Go/no-go | FCS-23 |
| S5 | Spot an overloaded milestone | FCS-09, FCS-28 to FCS-32 |
| S5 | Move items with the bulk edit bar | BKL-05, BKL-12, BKL-15, BKL-29, BKL-30; PRV-22; GRD-02 to GRD-07, GRD-09, GRD-17; DEP-07, DEP-09, DEP-17, DEP-25 |
| S6 | Excel export | PRI-04, PRI-08, PRI-15 to PRI-20; EXP-04 |
| S6 | Stakeholders fill it | PRI-09 to PRI-14 |
| S6 | Import | PRI-05, PRI-07, PRI-21 to PRI-28 |
| S6 | Check applied divergences | PRI-06, PRI-24 |
| S6 | Sync | PRI-06; LNK-05, LNK-08, LNK-09, LNK-20; PRV-07; GRD-10, GRD-11, GRD-13, GRD-14, GRD-19 to GRD-22 |
| S6 | Arbitrate inline | PRI-02, PRI-03, PRI-29 to PRI-31 |
| S7 | Declare "blocked by" | BKL-25; DEP-18 to DEP-24 |
| S7 | Preview the propagation, sync | DEP-01 to DEP-14, DEP-25 to DEP-29; GRD-02 to GRD-07; PRV-07, PRV-08, PRV-10, PRV-28 to PRV-30 |
| S7 | WALL-E applies the same rules daily | BOT-01 to BOT-03, BOT-08 to BOT-15, BOT-27, BOT-29; GRD-24 |
| S8 | Parent issue and creation | REL-01, REL-07, REL-08, REL-10, REL-11; PRV-01; REL-06, REL-18; GRD-09, GRD-17 |
| S8 | Draft and edit sections | REL-02, REL-09, REL-12 to REL-15, REL-17 |
| S8 | Resync | REL-03, REL-16 |
| S8 | PDF | REL-04, REL-05, REL-19 to REL-24 |
| S9 | Open a theme | SUB-01, SUB-03, SUB-09, SUB-15, SUB-16, SUB-20 to SUB-24, SUB-26; DEP-15, DEP-16; PRV-21 |
| S9 | Fix an item from the report | SUB-04; BKL-03 to BKL-05, BKL-21 to BKL-30 |
| S9 | Copy the delivery team response | SUB-17 to SUB-19 |
| S10 | Create and send the link | EXP-05 to EXP-07, EXP-17 to EXP-19; DSK-07, DSK-16 to DSK-18 |
| S10 | What the reviewer sees | EXP-08, EXP-15, EXP-16; BKL-01, BKL-02, BKL-20; LNK-10, LNK-23 to LNK-25; DEP-15 to DEP-17; SUB-25; RPT-16; FCS-32, FCS-36; CFG-16, CFG-19 |
| S11 | Give a role password | CFG-13 to CFG-20, CFG-24; GRD-09, GRD-17, GRD-18 |
| S11 | Distribute the roles file and the executable | CFG-11, CFG-21 to CFG-23; DSK-01 to DSK-05, DSK-08 to DSK-16, DSK-19, DSK-20, DSK-22 |
| S11 | They enter their own token | CFG-03, CFG-04, CFG-10, CFG-25, CFG-27 |
| S11 | Greyed navigation | CFG-07 to CFG-09 |
| S12 | Reminders and follow-ups | BOT-04 to BOT-06, BOT-10, BOT-16 to BOT-26; GRD-12, GRD-24 |
| S13 | Sync from the second provider | PRV-01 to PRV-04, PRV-07, PRV-10, PRV-21, PRV-22; LNK-01 to LNK-03, LNK-12; GRD-01 to GRD-09, GRD-17 |
| S13 | Follow epics, sub-issues and "blocked by" links | DEP-03, DEP-05 to DEP-07, DEP-09 |
| S13 | Read the progress of each step | FCS-03, FCS-07, FCS-09, FCS-17 |
| S13 | Agents within their bounds | CFG-07, CFG-13, CFG-14, CFG-20; GRD-09 |

## Features no scenario exercises

Each needs a scenario, or a `rare` or `never` usage in its inventory (a `never` asks for a decision). Each has its
usage since 2026-12-19.

| Domain | Feature IDs | What they have in common |
|---|---|---|
| LNK | LNK-01 to LNK-03, LNK-13 to LNK-17, LNK-27 | Creating and maintaining links by hand |
| BKL | BKL-07, BKL-08, BKL-34 to BKL-42 | Label administration and migration |
| BKL | BKL-09 to BKL-11, BKL-13, BKL-14, BKL-16 to BKL-19, BKL-43 to BKL-45 | Hygiene, workflow settings, CSV, counters and columns |
| TRI, BOT | TRI-07, TRI-16, TRI-17, TRI-19, TRI-20; BOT-07, BOT-28, BOT-30 | Setting up the robot and its criteria |
| QUE | QUE-07, QUE-27, QUE-28 | Legacy view and capacity panel |
| SUB | SUB-02, SUB-05 to SUB-08, SUB-10 to SUB-14 | Themes overview and theme administration |
| FCS | FCS-08, FCS-10, FCS-25 to FCS-27, FCS-35, FCS-37 | Team flow panel, scope growth, forecast settings |
| RPT | RPT-03 | |
| PRV | PRV-11 to PRV-14, PRV-31 | Network settings, mock server, maintenance scripts, database upgrade |
| DEP | DEP-20 | Migration of the older section format |
| EXP | EXP-01, EXP-02, EXP-09 to EXP-12, EXP-20 | PDF and CSV exports of the links |
| PRI | PRI-01 | Declaring the stakeholders |
| CFG | CFG-01, CFG-02, CFG-05, CFG-12, CFG-26, CFG-28 to CFG-35 | Settings panel, migrations, home page |
| DSK | DSK-06, DSK-21, DSK-23 | Service mode, packaging, console command |

## Done when

- [x] Every scenario confirmed or removed, and its frequency filled.
- [x] Each step mapped to feature IDs once the inventory is done.
