# CI robot WALL-E

_Role: native WALL-E, the program a scheduled pipeline of the delivery tracker runs in place of the script the
reference generated: it reads a profile and the pipeline's variables, runs the dependency run (`dependencies.md` R15
to R24) in dry run or for real, caps and orders its writes, prints what it does and exits with a code the pipeline can
read. Files covered: `wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/robot/DryRunMode.kt`. Tests: `WallETest.kt`, and the replay
of `conformance/fixtures/ci-robot/dryRunMode.json` in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18, for the dependency run; the author reminders come with their slice (§ Out of
scope). Ticket: #73.

## 1. Business need

### Problem and goal

The reference keeps the dependencies of a delivery tracker's project in order with a generated Python script that a
scheduled pipeline of that project runs: it embeds a copy of the engine's code, is regenerated whenever a setting
changes, and must be copied into the project by hand. Native WALL-E replaces it (plan, Phase 5, "Dependency engine and
native WALL-E"): one binary, released with the application, that runs the same dependency run as the application,
with its settings read from a profile at run time. Nothing is generated any more (owner's decision of 2026-12-18).

### Users and roles

- **The team's pipeline** runs WALL-E on a schedule, with a project token in a masked variable.
- **A maintainer** of the project configures the job, the profile and the token, and reads the job's log.
- **The owner** runs the shadow run (A1) against the reference tracker.

No role is checked: WALL-E runs outside any interactive request, where the connector's write lock lets writes pass
(`providers.md` R14); what it may write is what the token allows.

### Requirements

- **R1.** When WALL-E runs as `wall-e --profile PATH [--dry-run] [--force] [--max-writes N] [--api-url URL]
  [--project ID_OR_PATH]`, it loads the profile at `PATH` (validated as `skeleton.md` R6 says, the `dependencies`
  object required), takes the token from `GITLAB_TRIAGE_TOKEN` only, the API address from `--api-url`, else
  `CI_API_V4_URL`, else the profile's, and the project from `--project`, else `CI_PROJECT_ID`, else the profile's, an
  empty variable counting as absent; it builds the GitLab connector with the Curl engine and the profile's managed
  regions, and runs the dependency run with no request version (`dependencies.md` R24), so it never reads the request
  tracker and never creates a milestone (BOT-01, BOT-02, BOT-03, BOT-09).
- **R2.** When WALL-E starts, it decides its mode from the `TRIAGE_DRY_RUN` variable alone (BOT-06): its value, trimmed
  and in any case, `1`, `true`, `yes`, `y` or `on` simulates; absent, empty, `0`, `false`, `no`, `n` or `off` writes;
  any other value stops WALL-E with exit 2 and "wall-e: TRIAGE_DRY_RUN="<value>" is not recognised: 1, true, yes, y or
  on simulate; 0, false, no, n, off, empty or absent write. Nothing was written.", even with `--dry-run`. Otherwise
  `--dry-run` forces the dry run. Its first line is "Mode: dry run, nothing is written (<origin>)." or "Mode: write
  (<origin>).", the origin being "--dry-run", "TRIAGE_DRY_RUN absent" or `TRIAGE_DRY_RUN="<value>"`.
- **R3.** When the run has planned, WALL-E prints each note of the run as "Note: <note>", then "<n> work item(s) read
  from <project>: <w> write(s) planned (<a> ancestor labels and must-have milestone, <b> native links, <c> propagation,
  <d> blocked-by sections, <e> derived states)." (DEP-28's summary, the engine's part of BOT-26).
- **R4.** When more than 500 writes are planned and `--force` is not given, WALL-E stops before any write, with exit 3
  (BOT-15): on the standard error, "wall-e: <w> writes planned, above the alert threshold of 500: the settings are
  probably wrong. Run again with --force if this is intended.", the first 20 writes as "  #<n>: <text>", and "Nothing
  was written."; in a dry run it prints instead "Dry run: in write mode, this run would stop here." and goes on.
  Otherwise it sorts the writes by item, the highest number first, keeping the run's order within an item, and keeps
  the first `N` of `--max-writes` (50 by default, 0 or more), the rest left to the next run; when some are left, it
  prints "Slice of this run: <k> write(s), <p> postponed to the next run." `--force` keeps them all and skips the
  alert (BOT-05 and BOT-26 for the engine's writes, BOT-06).
- **R5.** When WALL-E applies the writes kept (`dependencies.md` R22: each description re-read, deferred when changed,
  guarded, its sync marker read live; BOT-13, GRD-24), it prints each one before sending it, as "#<n>: <text>", or
  "dry run: #<n>: <text>" followed by one line per request the connector recorded instead of sending it, "  <method>
  <path> <JSON body>" (the body left out when there is none). Each write that fails prints "wall-e: #<n>: <error>" on
  the standard error, and the others go on; at the end, when some failed, "wall-e: <f> write(s) failed: they are tried
  again at the next run." on the standard error and exit 1, otherwise exit 0 (BOT-10). It sends nothing but the run's
  writes: labels and milestones changed, "is blocked by" links created, the "relates to" links they replace removed,
  and descriptions rewritten in their blocked-by section, which the guard holds to that section; it never deletes a
  work item or a comment (BOT-30).
- **R6.** WALL-E exits 2 with lines on the standard error starting with "wall-e: ", and writes nothing, when (BOT-09,
  BOT-10):
  - an option is unknown or lacks its value: "wall-e: unknown option <option>" or "wall-e: option <option> needs a
    value", then the usage; `--max-writes` that is not a whole number of 0 or more: "wall-e: --max-writes must be a
    whole number of 0 or more";
  - the profile or the token is missing: "wall-e: missing --profile, GITLAB_TRIAGE_TOKEN", naming only what is
    missing;
  - the profile cannot be read, "wall-e: profile <path>: cannot be read", is not valid, one line per problem,
    "wall-e: profile <path>: <key>: <problem>", or has no `dependencies` object, "wall-e: profile <path>: no
    dependencies settings";
  - the project or its milestones cannot be read: "wall-e: <message>", the message of `providers.md` R5.
- **R7.** WALL-E verifies the tracker's certificate against the bundle at the path in `SSL_CERT_FILE` when that
  variable names a file, and against `/etc/ssl/certs/ca-certificates.crt` otherwise; it goes through the proxy given by
  `https_proxy` or `HTTPS_PROXY` (and `http_proxy` for an `http` address), except for the hosts of `no_proxy` or
  `NO_PROXY`. `wall-e --help` prints the usage and exits 0; `wall-e --version` is in `build.md` R5.

### Business rules and data

- **Variables** keep the reference's names, so the pipeline and its schedules need no change at cutover:
  `CI_API_V4_URL` and `CI_PROJECT_ID`, set by GitLab CI; `GITLAB_TRIAGE_TOKEN`, a masked variable holding a project
  access token with the `api` scope and a role that may edit issues; `TRIAGE_DRY_RUN`, set on a schedule to try it.
- **The profile** is a file of the project's repository, or of the job's image, holding the keys of `skeleton.md` R6
  and the `dependencies` object of `dependencies.md` § Interfaces; it never holds the token.
- **Defaults and bounds**: 50 writes per run (`--max-writes`, from 0, 0 sending none); an alert above 500 planned
  writes; a read gives up after 20 s and is tried 4 times in all when it cannot connect (`providers.md` R7).
- **Exit codes** (BOT-10): 0 done; 1 some writes failed, tried again at the next run; 2 bad input or tracker
  unreadable, nothing written; 3 alert threshold passed, nothing written.
- **No backup**: WALL-E has no local store, so it gives the connector a backup that keeps nothing, as the reference's
  script took none; the guard still refuses any loss (`providers.md` R12).

### Errors and edge cases

- A dry run: the connector's plan mode (`providers.md` R15) reads, re-reads and guards as the real run does and sends
  nothing; a write it refuses is a failed write, exit 1, so a dry run shows what a real run would refuse.
- An item whose links cannot be read, a missing milestone, a mutual block: a note, and the run goes on
  (`dependencies.md` R16 to R18).
- A description changed by a person while WALL-E runs: that rewrite fails, exit 1, and is planned again at the next
  run (`dependencies.md` R22).
- Two pipelines at once: each reads and guards on its own; the last write wins, as in the reference.
- `--max-writes 0`: nothing is sent; every write is postponed and listed in the slice line.
- A title or a note with control characters: printed as it is; WALL-E prints no title.

### Non-functional requirements

- **Token.** Never printed, on success or failure; tests run with a recognisable token and search every output for it.
- **Network.** Only the tracker of the profile or the variables; tests reach 127.0.0.1 only.
- **Parity.** WALL-E plans with the same common code as the application (`dependencies.md`), compiled for linuxX64.

### Success criteria

- R1: the address and project from the options, the variables or the profile; a real run against the synthetic
  tracker sends the run's writes (`WallETest.kt::takesItsSettingsFromThePipeline`,
  `WallETest.kt::runsTheDependencyRunForReal`).
- R2: every mode and origin, an unknown value stopping (`WallETest.kt::takesTheModeFromTheVariable`); the fixture
  `ci-robot/dryRunMode.json` replays.
- R3: the notes and the summary (`WallETest.kt::runsTheDependencyRunForReal`).
- R4: the alert in write mode and in dry run, the slice, `--force` (`WallETest.kt::capsAndOrdersTheWrites`).
- R5: each write printed and sent in order (`WallETest.kt::runsTheDependencyRunForReal`); the dry run prints the
  requests it would send and sends nothing, then the real run sends those requests; a failed write gives exit 1
  (`WallETest.kt::dryRunPlansWhatTheRealRunSends`, `WallETest.kt::reportsFailedWrites`).
- R6: `WallETest.kt::namesMissingConfiguration`, `WallETest.kt::reportsProfileProblems`,
  `WallETest.kt::reportsReadErrors`, `WallETest.kt::outputNeverShowsTheToken`.
- R7: `WallETest.kt::readsOverHttpWithCurl`, `WallETest.kt::caBundleFollowsSslCertFile`,
  `WallETest.kt::helpPrintsUsage` (the Curl engine's CA bundle is the file of `SSL_CERT_FILE` when it names one, the
  default path otherwise; a real handshake is `skeleton.md` A1's).

#### Acceptance step (the owner's)

- **A1. Shadow run of the dependency run.** On the owner's side, against the reference tracker and one project of the
  reference profile, from one live state that nobody changes meanwhile: the reference's script runs in write mode with
  `--force`, its transport replaced by a recorder that answers the reads from the tracker and records each write
  instead of sending it (the write recorder of the journal kind, deferred in `conformance.md`); then `wall-e --dry-run
  --force --profile <the reference profile, translated>` runs on the same project. **What is compared**: the writes,
  as method, path and body, in the comparison of the journal kind (in order within a path, as a multiset across
  paths), and the exit codes, with question 6 of `dependencies.md` as the one difference known beforehand. **Pass**:
  zero difference; only that verdict and the number of writes compared are written in #73, never the tracker's data
  (decision 0006). **The owner provides**, at that time: the reference tracker and a token, the reference profile's
  `dependencies` settings, the recorder in the reference repository, and a place to run the binary (a pipeline of a
  scratch project, or a machine that reaches the tracker). What this repository proves with invented data is
  `WallETest.kt::dryRunPlansWhatTheRealRunSends`: on the synthetic tracker, the dry run's requests are the ones the
  real run sends.

### Out of scope / deferred

Each feature of the inventory that this slice does not cover goes to the slice of the [plan](../plan/README.md),
Phase 5, named here, or leaves parity.

- **Leaves parity, owner's decision of 2026-12-18**: the generation of a script disappears with native WALL-E, and
  with it BOT-07 (the script fitted to the host repository), BOT-27 (the settings embedded in the script), BOT-28 (the
  generation's refusals) and BOT-29 (the job's generated rules and comments). WALL-E reads its settings from the
  profile at run time instead, validated when it starts (R6).
- **The job definition**, BOT-08: no longer generated; § Interfaces gives the job to copy, with the same shape as the
  reference's (a schedule carrying a variable of its own, the first stage, no cache).
- **The author reminders**: their part of the caps and the log, BOT-05 and BOT-26 (the reminder cap of 30, the
  reminder order, the coverage summary), and BOT-04, BOT-16, BOT-17, BOT-18, BOT-19, BOT-20, BOT-21, BOT-22, BOT-23,
  BOT-24, BOT-25: the slice "Categorisation and author
  reminders", which adds them to WALL-E's run after the dependency run, as the reference does.
- **How the binary reaches the pipeline** (the inventory's genericity note): a release file of `build.md` R10, copied
  or downloaded by the job; the choice belongs to the owner's environment (`skeleton.md` A1).

## 2. Technical solution

### Design

- `wall-e` (linuxX64Main), `Main.kt`: `main` reads the variables of § Interfaces and calls `run(args, env, out, err)`,
  which returns the exit code, so the tests call it in process. `run` parses the options, decides the mode with
  `dryRunMode` (R2), loads the profile with `parseProfile` (a POSIX read of the file), builds `GitLabTracker` with the
  Curl client, the profile's `DescriptionWrites` (a backup that keeps nothing) and, in a dry run, a plan list; then
  `DependencyRun(tracker, settings, GitLabTracker.WORK_ITEM_LINK).plan()`, the summary (R3), the alert and the slice
  (R4), and `apply` write by write, printing the requests the plan list gained (R5).
- `core`, `robot/DryRunMode.kt`: `dryRunMode(flag, variable)` (R2), pure, in `core` so that the conformance replay,
  which cannot depend on `wall-e`, reaches it.

### Data model and migrations

None: WALL-E stores nothing.

### Interfaces

| Command | Effect |
|---|---|
| `wall-e --profile PATH [--dry-run] [--force] [--max-writes N] [--api-url URL] [--project ID_OR_PATH]` | The dependency run (R1 to R6). |
| `wall-e --help`, `wall-e --version` | Usage (R7), version (`build.md` R5). |

| Variable | Use |
|---|---|
| `GITLAB_TRIAGE_TOKEN` | The token (R1), never an option. |
| `CI_API_V4_URL`, `CI_PROJECT_ID` | The API address and the project, after the options and before the profile (R1). |
| `TRIAGE_DRY_RUN` | The mode (R2). |
| `SSL_CERT_FILE`, `https_proxy`, `HTTPS_PROXY`, `http_proxy`, `no_proxy`, `NO_PROXY` | Certificates and proxy (R7). |

The usage: "usage: wall-e --profile PATH [--dry-run] [--force] [--max-writes N] [--api-url URL] [--project
ID_OR_PATH]", "wall-e --help | --version", and a sentence saying where the token, the mode, the address and the
project come from.

`dryRunMode(flag: Boolean, variable: String?)` answers `DryRunMode(simulate, origin)`, the origin `FLAG`, `VARIABLE` or
`VARIABLE_ABSENT`, or `null` for a value it does not recognise; the fixture's `dryRunFlag` and `variable` are its
parameters.

The job, to copy into the project's `.gitlab-ci.yml` (the release, the image and the variable `WALL_E_RUN` of the
schedule are the project's choice):

```yaml
wall-e:
  stage: .pre
  rules:
    - if: '$CI_PIPELINE_SOURCE == "schedule" && $WALL_E_RUN == "1"'
  cache: []
  script:
    - ./wall-e --profile .hermes/profile.json
```

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R3 to R7 | `wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt` | `WallETest.kt` |
| R2 | `DryRunMode.kt`, `Main.kt` | `WallETest.kt`, `ConformanceReplayTest.kt` |

### Decisions and pitfalls

- **WALL-E writes** (2026-12-18, #73): the skeleton's refusal to run without `--dry-run` (`skeleton.md` § Decisions)
  ends with the dependency run; the mode follows the reference's variable again (R2), so a schedule tried in dry run
  is switched to writing by its variable alone.
- **The dry run is the connector's plan mode** (2026-12-18, #73): the reference's simulation only listed what it
  planned; WALL-E sends each write to a connector that records it instead, so the dry run prints the exact requests
  (R5), which the shadow run compares. It also re-reads and guards, so a refused rewrite fails a dry run too.
- **The profile is a file the job names** (2026-12-18, #73): the generated script embedded the settings; WALL-E reads
  them at run time, so a setting changes without regenerating anything. The address and the project still default to
  the pipeline's variables, so one profile serves the job and the application. Rejected: settings in variables, which
  cannot hold lists and markers readably.
- **The writes are sorted and capped by WALL-E, not by the run** (2026-12-18, #73): the application will send every
  write of its run; the cap is the robot's, as in the reference (BOT-15). The sort is stable, so an item's link writes
  come before its rewrite, whose sync marker then sees them.
- **The dry run is capped like the real run** (2026-12-18, #73): the reference's script says that its simulation
  shows the full list above the alert threshold, but then caps it as in write mode; WALL-E does what the script does.
  Question 1.
- **`dryRunMode` is in `core`** (2026-12-18, #73): the replay of `conformance` cannot reach `wall-e` (`build.md`
  § Business rules); the function is a pure rule of a few lines. The reference's words in its own language are left
  out, as the fixture excludes them.

### Open questions

The reference's doubtful behaviours found while writing this slice, recorded rather than chosen, as in
`dependencies.md`.

1. **The dry run above the alert threshold is capped** (R4): the reference's message promises the full list, its code
   caps it. Recommendation: keep the cap, and change the message rather than the behaviour, as WALL-E does.
