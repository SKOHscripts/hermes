# The second provider is GitHub Issues: HERMES steers the [wip] suite

Status: accepted on 2026-12-17. Issue: #46.

## Context

Genericity is a goal of the rewrite, and a second real tracker proves it ([plan](../plan/README.md), Phase 7). The plan
left the tracker open, "Jira or GitHub Issues".

The [wip] suite ([0009](0009-wip-suite.md)) is itself planned in GitHub: issues, milestones and labels in three
repositories, SKOHscripts/wip, SKOHscripts/hermes and SKOHscripts/Kairos, with epics in wip whose sub-issues live in
the three repositories, and "blocked by" links within and across them.

## Decision

Owner's decision of 2026-12-17.

1. **The second provider is GitHub Issues**, and its real instance is the suite itself: the final usage exercise of
   the rewrite is to steer wip, HERMES and Kairos from the new application.
2. **Two configurations test the application**: the tailored one of today's production, the reference profile
   ([0006](0006-instance-configuration.md)), and a more classic one, several repositories whose planning links to
   each other.
3. **Autonomous agents exercise the application on this use case**, through its interface, **within bounds** that keep
   them from breaking the real planning of the suite. The bounds are enforced by the application, not left to the
   agent, and are specified before any agent run.
4. **The bounds** (owner, 2026-12-17): on the three real repositories of the suite the agents only read; they write
   for real only in a sandbox repository, created for that purpose when the time comes. The repositories that may be
   written are listed in the profile, and the write guard of the application enforces the list.

## Consequences

- Phase 7 of the plan no longer chooses a tracker: it builds the GitHub Issues connector and the suite profile, and
  lists what had to change in the core. The target stays nothing.
- The suite's repositories are public, so the suite profile holds no private data and can be committed, unlike the
  reference profile ([0006](0006-instance-configuration.md)).
- The connector declares its capabilities ([0005](0005-provider-capabilities.md)); sub-issues and native "blocked by"
  links across repositories are the ones this instance relies on.
- A usage scenario, S13, joins the [scenarios](../plan/scenarios.md). It is replayed at the end of Phase 7, not at
  cutover: the reference implementation cannot play it, so it does not define parity.

## What had to change in the core

Counted on 2026-12-28, once HERMES had steered the three repositories (`docs/spec/product.md` A1). The target was
nothing; the core changed in these places, none of which names GitHub:

- **Four capabilities**: "start dates" and "related links", which GitHub lacks; "writes", as a tracker may be only read;
  "moved items", which GitLab alone tells.
- **Two reads for all the work items at once**: their native parent and blockers, in the project or elsewhere, and what
  each moved one became.
- **Three facts of a tracker**: a work item closed without being done, one that is closed or reopened by a write, and
  what is left of the limit of requests.
- **Words of the profile that may be left out**: every word of `dependencies` (#349), and the queue of a work item
  without state (`workQueues.withoutState`).

A product of several trackers (0019) is an addition of its own, that one tracker of GitHub does not need.

## Deferred

- What an agent may write inside the sandbox, and how its runs are reported: in the spec of #46.
- A Jira profile: Phase 7 no longer waits for it; it can come later as a third provider.
