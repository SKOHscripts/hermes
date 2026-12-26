# Each tracker says which parts of the steering it takes part in

Status: accepted on 2026-12-26. Issue: #257.

Supersedes [0021](0021-requests-are-followed-not-planned.md) and completes
[0019](0019-one-product-several-trackers.md). Specs: [`product.md`](../spec/product.md) R48,
[`machine-learning.md`](../spec/machine-learning.md) R71 and R72.

## Context

The owner described their installation on 2026-12-26: they steer one delivery tracker, and only follow the links with a
request tracker that another team develops. Decision 0021 turned this case into a rule for every installation: a request
tracker is never planned. The owner corrected it the same day. It was an example. HERMES is meant for any product and any
team: elsewhere, the tracker of the requests may be the one where the work is done, and a delivery tracker may be one that
is only followed.

## Decision

1. **The profile says, for each tracker, the parts of the steering it takes part in**: the lists of work items, "To do",
   the releases and their forecasts, the weekly report, the load by person, the links.
2. **The role gives the default only.** A tracker of the role "delivery" takes part in everything, one of the role
   "requests" in the links. Both can be changed, in both directions.
3. **A page never leaves a tracker out in silence**: it names those that the profile keeps out of it.
4. **What the work waits for is always shown**, whatever the parts of the tracker that holds the blocker.
5. **A need told from one installation is an example.** It becomes a setting with a default, not a rule of HERMES.

## Rejected

- **Deciding by the role or by the provider** (0021): it fits one installation, and shuts the others out.
- **A filter on each page**: the person would have to think of it each time, and every total would be wrong by default.
- **A free text or an expression by page**: nobody asked for a finer choice than the parts, and it could not be checked.

## Consequences

- A tracker that is to be planned needs a connector that lists its work items. The Redmine connector reads one request
  at a time today: until it can list them (#260), the profile refuses the parts it cannot feed, and says so.
- The owner's installation needs no change: the defaults are its case.
