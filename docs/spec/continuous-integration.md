# Continuous integration

_Role: run the checks that keep HERMES releasable and its specs bijective, and publish the documentation site. Files
covered:
`.github/workflows/checks.yml`, `.github/workflows/release.yml`, `.github/workflows/release-please.yml`,
`.github/workflows/pages.yml`, `.github/actions/resolve-plugins/action.yml`,
`.github/actions/resolve-plugins/central-mirror.init.gradle`, `.github/pull_request_template.md`.
Tests: the workflow runs themselves, and `tools/test_ci.py`._

Status: implemented on 2026-11-25; application job switched from `pytest` to Gradle on 2026-12-04 (#2); Pages
publishes the documentation site since 2026-12-04 (#31); the `jvm` and `native` jobs and the release workflow of
`build.md` since 2026-12-18 (#27); the Gradle jobs resolve the plugins first since 2026-12-24 (#64); the proxy and the authority of WALL-E since 2026-12-29 (#341). Ported from
the Kairos workflows ("Kairos checks", "Pages") and from the HERMES CI in dotfiles. Ticket: #341.

## 1. Business need

### Problem and goal

A change must not reach `main` with failing tests, or with a spec that describes code that does not exist. Checking
this by hand is forgotten, so GitHub runs it on every PR and every push.

### Requirements

- **R1.** On every PR and every push to `main`, with no path filter, the "HERMES checks" workflow runs the unit tests
  of `tools/`, the code map check (`code-map.md` R3), the build check of the documentation site (`docs-site.md`
  R2), the check of the conformance fixtures (`conformance.md` R4) and the traceability check (`traceability.md` R9).
  A failure turns the PR red. The coverage report
  of the fixtures (`conformance.md` R8) runs too and never fails.
- **R2.** On every pull request and every push to `main`, the same workflow runs the application's checks, `build.md`
  R8 and R9.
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
  contract test. The portal of wip derives the compatibility table of the suite from it. At a release, the gate of
  `build.md` R11 runs `python3 wip/tools/versions.py release --tool hermes`.

- **R9.** When a job runs the Gradle build, in "HERMES checks" and in "HERMES release", the build asks a mirror of Maven
  Central first, and Maven Central only for a file that the mirror lacks. The job first resolves the build's plugins, by
  configuring the build with the info log and running no task of the application. When that fails, the job prints the end
  of that log and raises a warning that names #64; it waits 30 seconds and tries again, and the third failure fails it.
  The build checks the files of the mirror as it checks any other, against `gradle/verification-metadata.xml`
  (`build.md` R4).

- **R10.** On every pull request and every push to `main`, "HERMES checks" starts the WALL-E it built, `--version`,
  in `buildpack-deps:trixie-curl` (the image of the job of `ci-robot.md`), `debian:13-slim`, `ubuntu:26.04`,
  `fedora:45`, `archlinux:base` and `alpine:3`, and fails when one of the first five does not print it, or when
  Alpine does anything but refuse the program for want of glibc's loader. In the five, WALL-E then asks
  `https://gitlab.com` over HTTPS with a token that is none: an answer of the server proves the certificates of the
  image. It is expected from the image of the job, Fedora and Arch Linux, and a refused certificate from the slim
  Debian and Ubuntu, which have none. A registry that answers "too many requests", or a server out of reach, raises a
  warning and fails nothing.

- **R11.** When R10's step has started the images, it proves in the image of the job that WALL-E goes by a proxy and
  trusts an authority of its own (`ci-robot.md` R7, R21, R22), with a tracker, a proxy that asks for a password and an
  authority that the run makes itself: nothing is asked outside the machine. The proxy alone knows the name of the
  tracker. With the proxy and `SSL_CERT_FILE`, the tracker answers, the proxy saw the request for a tunnel and the
  tracker no password of the proxy; without `SSL_CERT_FILE`, the certificate is refused; without the proxy, the name of
  the tracker is not known; with a wrong password, the run does not get through. The last three name their variable,
  and no output holds the password. Any other outcome fails the step, except a registry that answers "too many requests"
  for the image, which raises a warning as in R10.

### Success criteria

- R1, R3: "HERMES checks" is green on the first commit of `main`, and its three jobs run in parallel.
- R2: the `jvm` and `native` jobs are green (`build.md` R8).
- R6, R7, R8: the workflows' runs; the scripts are tested in wip (SKOHscripts/wip `docs/spec/shared-skills.md`,
  `docs/spec/templates.md`, `docs/spec/labels.md`, `docs/spec/versions.md`).
- R4: `https://skohscripts.github.io/hermes/` shows the site of the latest commit of `main`, and its footer names that
  commit.
- R9: every job that runs the Gradle build puts the mirror in front of Maven Central and resolves the plugins before its
  first Gradle command, in three tries with the info log
  (`tools/test_ci.py::CiTest.test_gradle_jobs_resolve_the_plugins_first`); the step is green on the implementing pull
  request, which says what a build from an empty cache asked, and of whom.
- R10: `tools/test_wall_e_images.py::WallEImagesTest.test_every_image_is_started_and_asked`,
  `tools/test_wall_e_images.py::WallEImagesTest.test_an_image_that_behaves_otherwise_fails`,
  `tools/test_wall_e_images.py::WallEImagesTest.test_a_busy_registry_or_server_only_warns`,
  `tools/test_wall_e_images.py::WallEImagesTest.test_any_answer_of_the_server_proves_the_certificates`,
  `tools/test_wall_e_images.py::WallEImagesTest.test_the_job_to_copy_and_the_workflow_use_what_is_checked`; the step
  "WALL-E in the images of pipelines" is green on the implementing pull request.
- R11: `tools/test_wall_e_images.py::WallEImagesTest.test_the_way_through_a_proxy_is_proven`,
  `tools/test_wall_e_images.py::WallEImagesTest.test_a_wrong_way_fails`; the step of R10 is green on the implementing
  pull request.

### Out of scope / deferred

- The release workflow, its gate and the release pull request are specified in `build.md` (R10 to R14).
- Linting and formatting: no tool is chosen yet.

## 2. Technical solution

### Design

- `checks.yml`, job `tools`: checkout with the `wip` submodule, Python 3.11 (the minimum HERMES supports),
  `pip install --require-hashes -r wip/tools/requirements-site.txt`, `npm ci --prefix tools` (the browser driver, for
  the test of `film.md` R7), `python3 -m unittest discover -s tools -p 'test_*.py'`,
  then `python3 wip/tools/make_code_map.py --check`, `python3 tools/traceability.py check`,
  `python3 wip/tools/make_site.py --check`,
  `python3 tools/conformance.py check` and `python3 tools/conformance.py coverage` (`conformance.md` R11),
  `python3 wip/tools/sync_claude.py --check --into .` (the shared skills, suite rules and templates match wip at the
  pin, R6), `python3 wip/tools/versions.py suite --tool hermes` (R8), and a notice, never a failure, when the `wip`
  pin is behind wip `main` (decision 0003 of SKOHscripts/wip).
- `labels.yml` ("HERMES labels"), every Monday and on demand: `python3 wip/tools/apply_labels.py --repo
  "$GITHUB_REPOSITORY"` with the repository's `GITHUB_TOKEN` (`issues: write`), which creates or updates the common
  labels of the suite and never deletes one (R7).
- `checks.yml`, jobs `jvm` ("Application (JVM)") and `native` ("WALL-E (linuxX64)"): the application's checks, its
  packaged start, the browser check of its pages and the native binary, as `build.md` § Design describes them.
- `.github/actions/resolve-plugins/action.yml`, a local action that the four Gradle jobs of `checks.yml` and
  `release.yml` use after `setup-gradle` and the caches: `central-mirror.init.gradle` copied to the `init.d` folder of
  Gradle, then `./gradlew --no-daemon --info help`, its output kept in a file of the runner; on a failure, the last 300
  lines in a folded group, a warning, 30 seconds, and the same command, three tries in all (R9). This init script
  declares the mirror before the settings of the build declare their own repositories, so Gradle asks it first, for the
  plugins and for the libraries, in every command of the job.
- `tools/wall_e_images.py`, run with the path of the binary by a step of `native` before the artefact is kept (R10, R11).
  Each image is pulled from Google's copy of Docker Hub, then from Docker Hub; WALL-E and `profiles/example.json` are
  mounted read-only.
- `release.yml` ("HERMES release"): the gate, the builds and the publication of `build.md` R10 and R11.
- `release-please.yml` ("HERMES release PR"): the release pull request of `build.md` R12, which writes `CHANGELOG.md`.
  It starts `checks.yml` on that pull request's branch, since a pull request opened with the workflow's own token
  starts no workflow.
- `pages.yml`: checkout with the `wip` submodule, the same pinned installation, `python3 wip/tools/make_site.py --out "$RUNNER_TEMP/site" --stamp "$GITHUB_SHA"`, then
  `actions/upload-pages-artifact` and `actions/deploy-pages`.

### Decisions and pitfalls

- **The images are named by major version** (2026-12-27, #330), so that they get their fixes without anyone moving a
  digest; Arch Linux has no version, and Alpine only has to keep refusing. A tag that disappears fails the check: the
  list is then updated. The registry is the only thing forgiven, and only for "too many requests", which says nothing
  of the change under test; a release is built from a commit of `main`, so it does not run the check again.

- **Gradle replaces `pytest`** (2026-12-04, #2). The application is rewritten in Kotlin Multiplatform; `tools/` stays in
  Python and keeps its own job. Java 21 and the Gradle actions are the ones Kairos uses. The Gradle project lives at
  the repository root.
- **Actions on Node.js 24** (2026-12-25, #232). The runners force onto Node.js 24 the actions that target
  Node.js 20, and say so in every run. Each action is on the first major that declares `node24`, the ones wip and
  Kairos run: `actions/checkout@v5`, `actions/cache@v5`, `actions/setup-python@v6`,
  `actions/upload-pages-artifact@v5`, `actions/deploy-pages@v5`, and `googleapis/release-please-action` 5.0.4, still
  pinned by its commit, whose inputs are those of 4.4.1. Rejected: the latest major of each, a larger step than the
  warning asks for and other versions than the rest of the suite.
- **The `hashFiles()` guards were removed** (2026-12-18, #27) when the Gradle project arrived: they let the
  application job succeed while `settings.gradle.kts` did not exist.
- **A mirror of Maven Central is asked first** (2026-12-27, #324). The info log of a failed run gave the cause (#64):
  "HTTP 429", too many requests, for the file that names the Kotlin plugin, three times in 75 seconds; the job had
  restored its caches, but not what Gradle knew of that file. The mirror is Google's copy of Maven Central. It adds no
  trust to give: every file, those that describe the libraries included, must have the checksum the repository holds.
  Maven Central stays behind it, for a version too recent for the copy. Rejected: the mirror after a first refusal only,
  the choice of 2026-12-26: the first release run of 1.0.0 had its plugins, then failed a minute later on the description
  of a library, and Gradle gives a repository up for the whole build at the first refusal; waiting longer, since nothing
  says how long a runner is refused; `--offline` first, as Gradle would not have asked for a file it knew;
  `--refresh-dependencies`, which asks for every file again.
- **The plugins are resolved first, and again when that fails** (2026-12-24, #64). Six times in a week a Gradle job
  failed in about 9 seconds with "Plugin [id: 'org.jetbrains.kotlin.multiplatform'] was not found", at line 4 of the
  root build file, and passed when run again. The failed try and the one that passed restored the same cache
  entries, so the cache is not what differs between them; Gradle reports any failure to resolve a plugin's marker as
  "not found" and gives the cause in the info log only, which no failed run had. The step keeps that log for the
  next occurrence and tries again, so a job fails only when three tries in a row do. A retry asks the repositories
  anew (`--refresh-dependencies`), in case the lookup that failed was kept as "missing". Rejected: running every
  Gradle command with `--info`, thousands of lines on every run for a failure of one run in twenty; and a rerun by
  hand, which left the cause unknown each time.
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
