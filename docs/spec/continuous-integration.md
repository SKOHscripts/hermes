# Continuous integration

_Role: run the checks that keep HERMES releasable and its specs bijective, and publish the documentation site. Files
covered:
`.github/workflows/checks.yml`, `.github/workflows/pages.yml`, `.github/pull_request_template.md`. Tests: the
workflow runs themselves._

Status: implemented on 2026-11-25; application job switched from `pytest` to Gradle on 2026-12-04 (#2); Pages
publishes the documentation site since 2026-12-04 (#31). Ported from
the Kairos workflows ("Kairos checks", "Pages") and from the HERMES CI in dotfiles. Ticket: none.

## 1. Business need

### Problem and goal

A change must not reach `main` with failing tests, or with a spec that describes code that does not exist. Checking
this by hand is forgotten, so GitHub runs it on every PR and every push.

### Requirements

- **R1.** On every PR and every push to `main`, with no path filter, the "HERMES checks" workflow runs the unit tests
  of `tools/`, the code map check (`code-map.md` R3), the build check of the documentation site (`docs-site.md`
  R2) and the check of the conformance fixtures (`conformance.md` R4). A failure turns the PR red. The coverage report
  of the fixtures (`conformance.md` R8) runs too and never fails.
- **R2.** In the same workflow, the application's checks (`./gradlew check`, every target's tests included) run when
  the Gradle settings file (settings.gradle.kts) exists at the repository root. Before the Gradle project exists, the job succeeds without
  doing anything.
- **R3.** A new commit on a PR cancels the PR's previous run. Runs on `main` and manual runs are never cancelled.
- **R4.** On every push to `main`, the "Pages" workflow publishes the documentation site (`docs-site.md` R1) at
  `https://skohscripts.github.io/hermes/`, with the code map at `/code/`.
- **R5.** The PR template, the suite's, asks for the spec, bijectivity and commit checks, and for the checks of
  `CLAUDE.md`, in English.
- **R6.** The checks fail when a copy of a shared file of the suite (skills, suite rules, PR template, issue forms)
  differs from the `wip` submodule, and print a notice when the pin is behind wip `main`.
- **R7.** Every week and on demand, "HERMES labels" applies the common labels of the suite to the repository without
  deleting any label.
- **R8.** The checks fail when `suite.json`, at the root, is missing or is not `{"compatible": {"kairos": "<range>"}}`
  with a valid range (SKOHscripts/wip decision 0005). It declares the Kairos versions HERMES works with: `*` while no
  dependency exists; the pull request that creates the first dependency sets a range of final releases and adds a
  contract test. The portal of wip derives the compatibility table of the suite from it.

### Success criteria

- R1 to R3: "HERMES checks" is green on the first commit of `main`, and its two jobs run in parallel.
- R6, R7, R8: the workflows' runs; the scripts are tested in wip (SKOHscripts/wip `docs/spec/shared-skills.md`,
  `docs/spec/templates.md`, `docs/spec/labels.md`, `docs/spec/versions.md`).
- R4: `https://skohscripts.github.io/hermes/` shows the site of the latest commit of `main`, and its footer names that
  commit.

### Out of scope / deferred

- Release workflow (jpackage application and native WALL-E on a `vX.Y.Z` tag): it comes with the walking skeleton
  (#27), with the release gate of the suite (`python3 wip/tools/versions.py release --tool hermes`: the pin is the
  latest wip release of its major, and the range of `suite.json` holds a final Kairos release).
- Linting and formatting: no tool is chosen yet.

## 2. Technical solution

### Design

- `checks.yml`, job `tools`: checkout with the `wip` submodule, Python 3.11 (the minimum HERMES supports),
  `pip install --require-hashes -r wip/tools/requirements-site.txt`, `python3 -m unittest discover -s tools -p 'test_*.py'`,
  then `python3 wip/tools/make_code_map.py --check`, `python3 wip/tools/make_site.py --check`,
  `python3 tools/conformance.py check` and `python3 tools/conformance.py coverage` (`conformance.md` R11),
  `python3 wip/tools/sync_claude.py --check --into .` (the shared skills, suite rules and templates match wip at the
  pin, R6), `python3 wip/tools/versions.py suite --tool hermes` (R8), and a notice, never a failure, when the `wip`
  pin is behind wip `main` (decision 0003 of SKOHscripts/wip).
- `labels.yml` ("HERMES labels"), every Monday and on demand: `python3 wip/tools/apply_labels.py --repo
  "$GITHUB_REPOSITORY"` with the repository's `GITHUB_TOKEN` (`issues: write`), which creates or updates the common
  labels of the suite and never deletes one (R7).
- `checks.yml`, job `app`: every step carries `if: hashFiles('settings.gradle.kts') != ''`. Java 21 (Temurin) and the
  Gradle cache (`gradle/actions/setup-gradle`), then `./gradlew --no-daemon check`.
- `pages.yml`: checkout with the `wip` submodule, the same pinned installation, `python3 wip/tools/make_site.py --out "$RUNNER_TEMP/site" --stamp "$GITHUB_SHA"`, then
  `actions/upload-pages-artifact` and `actions/deploy-pages`.

### Decisions and pitfalls

- **Gradle replaces `pytest`** (2026-12-04, #2). The application is rewritten in Kotlin Multiplatform; `tools/` stays in
  Python and keeps its own job. Java 21 and the Gradle actions are the ones Kairos uses. The Gradle project lives at
  the repository root.
- **`hashFiles()` in step conditions, not in the job condition** (2026-11-25). GitHub does not offer `hashFiles()` in
  `jobs.<id>.if`. Without a guard, the job would fail before the Gradle
  project exists.
- **Concurrency group per PR branch, unique per run otherwise**, copied from Kairos. A superseded PR run is useless,
  but a run on `main` must finish.
- **Checks without a path filter** (as in Kairos): they take seconds, and a filter is the usual way a check gets
  skipped by mistake.
- **Pages from GitHub Actions**, not from a `gh-pages` branch. Generated files never enter the history.
- **Pages without a path filter** (2026-12-04, #31). The site covers the docs, the guide, the specs and the code, whose
  Gradle module folders are not named yet; a filter would be the usual way a page goes stale. A publication takes
  under a minute.
- **The `tools` job installs the site's pinned dependencies** (2026-12-04, #31; the file moved to
  `wip/tools/requirements-site.txt` on 2026-12-17, #35): the site generator needs `markdown-it-py`. `--require-hashes` makes a tampered package fail the job. The code map itself stays standard library
  only.
