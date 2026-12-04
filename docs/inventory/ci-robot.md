# CI robot WALL-E (BOT)

Prefix: BOT. Issue: #15. Spec to write: `ci-robot.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| BOT-01 | Standalone program run by a scheduled pipeline in the delivery tracker project, with no access to the request tracker | `app/triage_script.py` | ? |
| BOT-02 | Runs the dependency-engine actions that only need the delivery tracker, with the same result as a local sync: ancestor labels, must-have milestone, priority and milestone propagation, mirror of native links, section normalisation, blocked state set or lifted | `app/triage_script.py::moteur` | ? |
| BOT-03 | Keeps the request-version annotations written by the application, and never creates milestones | `app/triage_script.py` | ? |
| BOT-04 | Author reminders: after N days, a comment mentions the author of an item that misses criteria, with suggested themes taken from related items; follow-ups every N days up to a maximum; marker label; start date | `commentaire`, `planifier`, `sujets_suggeres` | ? |
| BOT-05 | Per-run caps on reminders and engine writes; reminder selection order; coverage summary in the job log | `choisir`, `couverture` | ? |
| BOT-06 | Dry-run (flag, or automatic simulation mode outside the scheduled pipeline) and `--force` | `mode_simulation`, `main` | ? |
| BOT-07 | Output fits the host repository: no mention of the application, no return annotations, the host's code style, configurable header | `house_style`, `strip_return_annotations`, `_sans_mention` | ? |
| BOT-08 | Generated CI job definition (job `wall-e`) | `build_ci_job` | ? |

## Decisions

_None yet._

## Done when

- [ ] Every row confirmed and its usage filled
- [ ] A decision recorded for every row marked `never`
- [ ] Golden fixtures planned for the rows that compute or write (#25)
- [ ] Spec issue opened (Phase 3)

## Genericity notes

- With Kotlin/Native, BOT-07 disappears: the robot is a binary, not source code inserted into another repository. To decide: how the binary reaches the pipeline (release asset download, container image, cached artefact) and how its version follows the application's.
- BOT-02 parity comes for free when the engine module is shared, but the conformance fixtures must still be replayed on the native target.
