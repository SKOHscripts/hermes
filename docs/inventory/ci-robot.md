# CI robot WALL-E (BOT)

Prefix: BOT. Issue: #15. Spec: `ci-robot.md`.

These are the features of this domain in the reference implementation (Python, `hermes/` in the private dotfiles repository; source paths below are relative to that folder). There is one row per observable behaviour. Each ID is stable: spec requirements will cite it.

**How to fill this inventory**
- Replace `?` in *Usage* with `daily`, `weekly`, `monthly`, `rare` or `never`.
- For each feature marked `never`, record a decision under "Decisions": keep, drop or defer. Nothing is dropped silently.
- Add a missing behaviour as a new row with the next free ID. Never renumber.

## Features

| ID | Feature | Reference source | Usage |
|---|---|---|---|
| BOT-01 | Standalone program run by a scheduled pipeline in the delivery tracker project, with no access to the request tracker | `app/triage_script.py` | weekly |
| BOT-02 | Runs the dependency-engine actions that only need the delivery tracker, with the same result as a local sync: ancestor labels, must-have milestone, priority and milestone propagation, mirror of native links, section normalisation, blocked state set or lifted | `app/triage_script.py::moteur` | weekly |
| BOT-03 | Keeps the request-version annotations written by the application, and never creates milestones | `app/triage_script.py` | weekly |
| BOT-04 | Author reminders: after N days, a comment mentions the author of an item that misses criteria, with suggested themes taken from related items; follow-ups every N days up to a maximum; marker label; start date | `commentaire`, `planifier`, `sujets_suggeres` | daily |
| BOT-05 | Per-run caps on reminders and engine writes; reminder selection order; coverage summary in the job log | `choisir`, `couverture` | daily |
| BOT-06 | Mode: the only source is the `TRIAGE_DRY_RUN` variable (1/true/yes/y/on or local equivalents = simulate; absent, empty, 0/false/no/off = write; any other value stops with exit code 2, nothing written); the dry-run flag always forces simulation; the first log line states the mode and its origin; `--force` processes everything in one pass, ignoring caps and the alert threshold. Outside the scheduled pipeline there is no automatic simulation | `app/triage_script.py::mode_simulation`, `main` | daily |
| BOT-07 | Output fits the host repository: no mention of the application, no return annotations, the host's code style, configurable header | `house_style`, `strip_return_annotations`, `_sans_mention` | rare |
| BOT-08 | Generated CI job definition (job `wall-e`) | `build_ci_job` | weekly |
| BOT-09 | Inputs: API address and project from the pipeline predefined variables (or flags), token from one dedicated variable (project token, api scope, Reporter role, masked); anything missing stops with exit code 2 | `app/triage_script.py::main` | weekly |
| BOT-10 | Exit codes: 0 done, 1 some writes failed (retried next run), 2 bad input or tracker unreadable, 3 volume alert (nothing written) | `app/triage_script.py::main` | daily |
| BOT-11 | Reads every item, open and closed, following pagination (100 per page) | `app/triage_script.py::ApiGitLab.issues` | weekly |
| BOT-12 | Native link mirror only considers links within the same project, is skipped when the setting is off, skips an item whose links are unreadable (warning), refuses a mutual block (warning), replaces a "relates to" link by "blocked by" (delete then create) | `app/triage_script.py::moteur`, `executer` | weekly |
| BOT-13 | Description rewrite safety: the item is re-read just before writing; if it changed since it was read, or the loss guard objects, the rewrite is postponed with an error and retried next run; the sync marker records the native links really present after linking | `app/triage_script.py::executer` | weekly |
| BOT-14 | A milestone that does not exist gives a warning and the action is skipped (applies to the must-have milestone and to propagated milestones) | `app/triage_script.py::moteur` | weekly |
| BOT-15 | Engine write cap: 50 per run by default, newest items first, the rest next run; above an alert threshold of 500 planned writes the run stops with exit code 3 (in simulation the full list is still shown); `--max-moteur` changes the cap | `app/triage_script.py::main` | weekly |
| BOT-16 | First reminder eligibility: open item, no marker label, created more than the delay ago (2 days by default), at least one criterion missing (including the precise-theme rule when on) | `app/triage_script.py::planifier`, `criteres_manquants` | daily |
| BOT-17 | Recipients: the author for items created since the start date; for older items the assignees, else the author; none is logged as "no recipient" | `app/triage_script.py::destinataires` | daily |
| BOT-18 | Suggested themes: leaf themes of the item blockers and related items that the item does not carry (nor a sub-theme of); at most 8, with the item numbers; never counted in completeness; unreadable links give none | `app/triage_script.py::sujets_suggeres` | daily |
| BOT-19 | Reminder text: mentions of recipients, list of missing criteria (name, rule "at least one" or "only one", prefix), suggestions, a request to check all themes, the notice that the marker is removed once complete, a hidden marker used for counting; the follow-up numbered n of max says so, the last one announces that no more will follow | `app/triage_script.py::commentaire` | daily |
| BOT-20 | Order of writes for a first reminder: marker label first, then the comment, so a failed comment never produces a duplicate | `app/triage_script.py::main` | daily |
| BOT-21 | Follow-up eligibility: marker present, still incomplete, follow-ups enabled (days and maximum above 0), no "no answer" label, last update at least the follow-up delay ago counted in whole days (oldest first); the number is read from the comments already posted (hidden marker or legacy sentence); a marker set by hand counts as no reminder yet | `app/triage_script.py::planifier`, `compter_relances`, `preparer_rappels` | daily |
| BOT-22 | Follow-up exhaustion: at the last allowed follow-up the "no answer" label (marker plus suffix) is added before the comment; beyond it the item only gets the label, with no notification | `app/triage_script.py::main` | daily |
| BOT-23 | Lift: an item with the marker that is now complete loses the marker and the "no answer" label | `app/triage_script.py::planifier`, `main` | daily |
| BOT-24 | Share per run: new items oldest first, then reminders, then older items from newest to oldest; one place in three (at least one) is reserved for older items so a flood of new items cannot starve them; reminders count in the cap of 30 | `app/triage_script.py::choisir` | daily |
| BOT-25 | Coverage summary lines: items left to remind (split new / older), reminders and engine writes postponed, estimated number of runs, "everything reviewed", and a warning when new items arrive faster than they are reminded | `app/triage_script.py::couverture` | daily |
| BOT-26 | Log: first a summary count line (items, engine writes, reminders, follow-ups, lifts, criteria, delay, start date), one line per action prefixed "simulation" in dry-run, errors on the error stream with a retry note, a "slice of the day" line when anything is postponed | `app/triage_script.py::main` | daily |
| BOT-27 | Generation embeds the settings as safe literals (delays and follow-up values floored at 0, start date defaulting to today), renders each criterion as (name, rule, prefix); the script needs only the standard library | `app/triage_script.py::build_script`, `_criteria_literal` | weekly |
| BOT-28 | Generation refuses when no criterion is configured or the marker label is empty; and when the exported text would still mention the application | `app/triage_script.py::build_script`, `_sans_mention` | rare |
| BOT-29 | The job runs only on a scheduled pipeline carrying a dedicated variable, in the always-present pre-stage, with no cache, on the project default image; its comments document the token and the schedule variables | `app/triage_script.py::build_ci_job` | weekly |
| BOT-30 | The robot never deletes anything and rewrites a description only inside its managed section | `app/triage_script.py` | daily |

## Decisions

- **The generation of a script disappears with native WALL-E** (owner, 2026-12-18): WALL-E is a binary that reads its
  settings from a profile at run time, so the features that only exist to generate or install the script leave
  parity: BOT-07, BOT-27, BOT-28 and BOT-29. The job definition (BOT-08) is given to copy instead of being generated
  ([CI robot spec](../spec/ci-robot.md)).

## Done when

- [x] Every row confirmed and its usage filled
- [x] A decision recorded for every row marked `never`
- [x] Golden fixtures planned for the rows that compute or write (#25)
- [x] Spec issue opened (Phase 3)

## Genericity notes

- With Kotlin/Native, BOT-07 disappears: the robot is a binary, not source code inserted into another repository. To decide: how the binary reaches the pipeline (release asset download, container image, cached artefact) and how its version follows the application's.
- BOT-02 parity comes for free when the engine module is shared, but the conformance fixtures must still be replayed on the native target.
- The reminder text names a fixed "ready to develop" state and is in one language (BOT-19): the native robot takes both from configuration and a message catalogue.
