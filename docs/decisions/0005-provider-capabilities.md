# Provider capabilities: what the core may assume from a tracker

Status: accepted on 2026-12-17. Issue: #6.

Depends on [0004](0004-domain-glossary.md).

## Context

Each connector declares what its tracker supports, and the core adapts to it. For example, the dependency engine uses
native links when they exist and the description-section representation otherwise.

## Capability list

| Capability | GitLab (reference) | Redmine (reference) | Behaviour when absent |
|---|---|---|---|
| Read work items, paginated | yes | yes | required |
| Write description | yes | yes, opt-in, marked section only | the tracker is read-only for descriptions |
| Labels | yes | no | no themes or labels on that tracker |
| Exclusive scoped labels (`x::`) | depends on the tracker edition | n/a | exclusivity is enforced by HERMES |
| Milestones / releases with dates | yes | target version | no release forecasting |
| Native "blocks" links | depends on the tracker edition | relations | description-section representation |
| "Relates to" links | yes | yes | skipped |
| Work-item hierarchy (children) | GraphQL | subtasks | related-items fallback |
| Structured history events | resource events | journals | no backfill |
| Due date, assignee, weight | yes | yes | column hidden |
| Comments (write) | yes | yes | no author reminders |
| Authenticated attachments | yes | yes | images left as links |

## Decision

Owner's decision of 2026-12-17.

1. **A connector declares its capabilities.** A capability is detected at run time only when the answer depends on the
   tracker's edition or settings, the rows above that say "depends on the tracker edition".
2. **A missing capability hides what needs it**: the column, the action or the page is not shown, rather than greyed.
   The connector's page explains what is absent and why, so nothing disappears without a reason the user can read.

## Deferred

- Capability names and granularity: the list above is the start; the spec of the neutral model and the connectors
  (Phase 3) fixes them, with the core and optional notions of [0004](0004-domain-glossary.md).
