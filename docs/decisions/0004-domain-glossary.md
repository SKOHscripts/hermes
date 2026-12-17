# Domain glossary: a provider-neutral model

Status: accepted on 2026-12-17. Issue: #5.

## Context

Genericity depends on the words the core uses. Each instance-specific notion of the reference implementation is mapped
to a neutral notion. Connectors and profiles translate between the two. Planned location of the final glossary:
`docs/spec/glossary.md`.

## Mapping

| Reference implementation | Neutral notion | Note |
|---|---|---|
| GitLab issue | **Work item** in a *delivery tracker* | |
| Redmine ticket (requests from stakeholders) | **Request** in a *request tracker* | |
| Request ↔ issue correspondence | **Link** between request and work items | Many-to-many |
| Request project | **Batch** | |
| `workflow::…` labels | **Workflow state**, with an ordered list and "near-final" states | Mapped per connector: scoped labels, statuses, columns |
| Blocked / Solvable labels | **Derived states** set by the dependency engine | |
| `sujet:a:b` labels | **Theme**, hierarchical | |
| Priority `P1…P3` | **Priority**, an ordered scale | |
| Must-have / optional label | **Importance** | Ordered: must-have, none, optional |
| Milestone `vX.Y.Z - <suffix>` | **Release** with start date, due date and version | The naming convention is configuration |
| "Blocked by" section and dependency table | **Dependency representation** | Needed only when the tracker has no native typed links |
| Native "is blocked by" link | **Native dependency link** | A provider capability |
| Macro-subject | **Initiative** that groups themes, with rank and weight | |
| Stakeholder opinions | **Assessment**: priority and comment per stakeholder | |
| Escalation flag label | **Flag** to raise at the weekly meeting | |
| Delivery team response | **Theme report** | |
| CI robot (WALL-E) | **Scheduled automation** | |

## Decision

Owner's decision of 2026-12-17.

1. **The names of the mapping above are final.** The core says *work item*, not *issue*: an issue is what one tracker
   calls it. It says *initiative*, not *macro-subject*.
2. **The mapping of the work item to the Kairos task waits for Phase 8**: priority scale, points or weight, due date,
   dependencies and assignee are settled with the exchange contract ([0007](0007-kairos-integration.md)).

## Deferred

- Which notions are core and which are optional: a notion is optional when a capability of
  [0005](0005-provider-capabilities.md) can be absent for it. The list is fixed in the spec of the neutral model and
  the connectors (Phase 3), which also holds the final glossary.
