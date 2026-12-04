# Domain glossary: a provider-neutral model

Status: proposed on 2026-12-03. Issue: #5.

## Context

Genericity depends on the words the core uses. Each instance-specific notion of the reference implementation is mapped
to a neutral notion. Connectors and profiles translate between the two. Planned location of the final glossary:
`docs/spec/glossary.md`.

## Draft mapping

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

## To decide

- [ ] Final names, especially *work item* vs *issue* and *initiative* vs *macro-subject*.
- [ ] Which notions are core and which are optional capabilities ([0005](0005-provider-capabilities.md)).
- [ ] Mapping of the work item to the Kairos task: priority scale, points or weight, due date, dependencies, assignee
  ([0007](0007-kairos-integration.md)).
