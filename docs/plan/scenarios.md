# Usage scenarios that define parity

Issue: #8.

"The same usage" is defined by these scenarios. Each one is replayed on the new application at cutover (#28), and each
step cites the feature IDs it exercises.

**To complete and correct.** Add the scenarios that are missing and the real frequency of each.

## Scenarios

| # | Scenario | Frequency |
|---|---|---|
| S1 | Morning: "Sync everything", then check the history for surprising propagations (each change shows its cause) | ? |
| S2 | Weekly meeting: weekly report (7 days), flagged items, then the categorisation page on the 7-day window, fixing rows inline | ? |
| S3 | Prioritisation e-mail: "To do" page, adjust initiatives and queue limit, "Copy next dev and analysis", paste in an e-mail | ? |
| S4 | Release readiness: filter a milestone, read burn-up, risk, P85 date and go/no-go | ? |
| S5 | Roadmap balancing: spot an overloaded milestone, then move items to the next one with the bulk edit bar | ? |
| S6 | Collaborative prioritisation campaign: Excel export, stakeholders fill it, import, check applied divergences, sync | ? |
| S7 | New dependency: declare "blocked by" in the tracker, preview the propagation, sync; WALL-E applies the same rules daily in CI | ? |
| S8 | Release notes: parent issue, draft, edit sections, resync, PDF | ? |
| S9 | Theme report: open a theme, copy the delivery team response | ? |
| S10 | Read-only share link sent to reviewers | ? |
| S11 | Onboarding a colleague: give a role password, they enter their own token in "My connections" | ? |
| S12 | Author reminders: WALL-E comments on incomplete issues after N days, with follow-ups | ? |

## Beyond parity

Replayed at the end of Phase 7, not at cutover: the reference implementation cannot play it
([decision 0010](../decisions/0010-second-provider-github-issues.md), #46).

| # | Scenario | Frequency |
|---|---|---|
| S13 | Steering the [wip] suite: sync the issues of wip, HERMES and Kairos from GitHub, follow the epics, their sub-issues and the "blocked by" links across the three repositories, read the progress of each step; autonomous agents replay it through the interface, within their bounds | ? |

## Done when

- [ ] Every scenario confirmed or removed, and its frequency filled.
- [ ] Each step mapped to feature IDs once the inventory is done.
