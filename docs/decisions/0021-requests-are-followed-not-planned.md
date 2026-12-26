# The requests are followed, never planned

Status: superseded by 0022 on 2026-12-26. Issue: #257.

It made a rule of what is one installation's choice. [0022](0022-each-tracker-chooses-its-parts.md) makes it a setting
of each tracker, whose default is the case described here.

Completes [0019](0019-one-product-several-trackers.md), which gives a tracker of a product the role "delivery" or
"requests". Specs: [`product.md`](../spec/product.md) R48, [`links.md`](../spec/links.md),
[`machine-learning.md`](../spec/machine-learning.md) R71 and R72.

## Context

The first installation of HERMES steers the work of one delivery tracker, and ties it to a request tracker. The owner
said on 2026-12-26 what that second tracker is: another team schedules and develops what it holds. The person who
steers with HERMES is in charge of the links only: which work item answers which request, and which one waits for it.

A product of several trackers (0019) reads as if everything it lists were work to do. Merged queues, counts, paces and
forecasts over "every tracker of the product" would then hold the work of a team that HERMES does not steer.

## Decision

1. **The role says who does the work.** A tracker of the role "delivery" holds the work to steer. A tracker of the role
   "requests" is followed: its requests are in no queue, no count of work, no release, no pace, no capacity, no forecast
   and no load.
2. **A request shows where the work meets it**: on the links, as what a work item waits for, and with the priorities of
   its stakeholders.
3. **HERMES may write one thing there**: the steering section at the end of a request's description, which says the
   final priority and the opinions of the stakeholders. It is off until the profile asks for it.
4. **Learning and the trials serve the following, not the order.** They may say which work item and which request go
   together, and when a blocked work item becomes workable. They never move a line of "To do".

## Rejected

- **Requests in the queues, marked as another team's**: a list to follow line after line would hold lines that its
  reader cannot take.
- **Leaving it to a filter**: the person would have to think of it on each page, and every total would be wrong by
  default.

## Consequences

- The pages of a product of several trackers cover its delivery trackers only.
- What the request tracker must give for point 4 (the day of a request, the days of its states, the open requests of a
  project) is new to its connector (#282).
