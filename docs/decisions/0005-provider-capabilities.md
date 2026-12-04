# Provider capabilities: what the core may assume from a tracker

Status: proposed on 2026-12-03. Issue: #6.

Depends on [0004](0004-domain-glossary.md).

## Context

Each connector declares what its tracker supports, and the core adapts to it. For example, the dependency engine uses
native links when they exist and the description-section representation otherwise.

## Draft capability list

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

## To decide

- [ ] Capability names and granularity.
- [ ] Discovery: declared by the connector, or detected at runtime (for example the tracker edition).
- [ ] What the UI shows when a capability is missing: hidden, greyed, or explained.
