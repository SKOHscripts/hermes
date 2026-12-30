# Machine learning across steering, on one pooled learning base

Status: accepted on 2026-12-24. Issue: #215.

**Amended on 2026-12-30** (#222): point 3 rejected "models learned on the machine's own data only". One is now used, beside the words and never alone: vectors trained on the project itself, from nothing, give 27.4 good themes for 100
work items against 19.4 by the words, +42 % [15; 103], on 19 public projects. It was tried after these projects had been opened for another measure, under a rule written before its figures were read. The package still ships no model:
[0017](0017-resemblance-of-texts.md) holds the details.

## Context

Decision [0008](0008-ml-forecasting.md) frames machine-learning **forecasts** (ML1 to ML6) for an advanced version,
after cutover: optional, local, explainable, shown next to the current figures and used only when they beat them.

On 2026-12-24 the owner asked for more. HERMES holds large bases (work items, their processing history, milestones,
dates), and they should be pooled and used by machine learning wherever steering can profit from it, first of all
for progress figures that are statistically sound. Three questions were put to the owner the same day, each with its
options; the answers are the decision below.

## Decision

1. **One learning base per installation, with every project it follows.** A small or young project learns from the
   history of the others. Nothing leaves the machine: principle 6 of decision 0008 stands. Rejected: exchanging the
   base between installations by file, which sends work item data out of the machine; exchanging trained models and
   aggregated statistics only.
2. **Machine learning serves every steering figure it can improve**, not forecasts alone: reliable progress,
   suggested categorisation, similar work items and probable duplicates, anomalies and data quality, load by person,
   and any other steering figure that learning can improve. Each use enters through the same base and the same rules
   (point 4).
3. **A small pre-trained text model may be shipped with HERMES**, offline, to compare the texts of work items.
   Rejected: models learned on the machine's own data only, as Kairos does, whose resemblance between texts stays
   lexical; an external language service, even off by default, which sends work item text out of the machine.
4. **The principles of decision 0008 hold for every use**: optional and additive, used only when it beats the
   current method on the installation's own history, explainable, always a range, no information from the future,
   reproducible and local, open items counted.
5. **The load by person is framed apart**, because it measures people: the owner chose the use on that condition.
   The frame the spec proposes (off by default, behind a right of its own, never a ranking and never a speed by
   person) is approved with the spec.

## Changes to earlier decisions

- [0008](0008-ml-forecasting.md) stays accepted. Its scope widens from forecasts to the uses of point 2; its order
  (ML1, ML2 and ML3 together, then ML4 and ML6, then ML5) is kept, and the new uses come after.
- 0008, "Library choice", named pure Kotlin for the similarity model. The pre-trained text model of point 3 is an
  addition next to it: the lexical resemblance stays, as the fallback and as the method the text model must beat.
- 0008, "Done when", named the spec `docs/spec/forecast-ml.md`. The spec is `docs/spec/machine-learning.md`, which
  holds the forecasts with the other uses, so that the learning base and the common rules are written once.

## Consequences

- The specification is [`docs/spec/machine-learning.md`](../spec/machine-learning.md), to approve before any code.
- The text model runs on the JVM, in the application. WALL-E, built with Kotlin/Native
  ([0003](0003-technical-stack.md)), gets no machine learning.
- The installer grows by the size of the text model; the spec bounds it.
- The roles gain a right for the load by person (`docs/spec/roles-permissions.md`, at implementation).
- #30 keeps the forecasts and the analysis of the code to share with Kairos ([0007](0007-kairos-integration.md),
  point 5); #215 carries the base, the common rules and the other uses.

## Deferred

- Exchanging what was learned between installations: not before a need shows, and only by reopening point 1.
- Machine learning in WALL-E.
