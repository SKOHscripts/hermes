# Build, packaging and release

_Role: build HERMES from one Gradle project, keep its modules and their dependencies within the rules of decision 0003,
package the application and the native WALL-E, and release both on a `vX.Y.Z` tag behind the release gate of the
suite. Files covered: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`,
`gradle/verification-metadata.xml`, `gradle/wrapper/gradle-wrapper.properties`, `gradlew`, `core/build.gradle.kts`,
`providers/build.gradle.kts`, `storage/build.gradle.kts`, `reports/build.gradle.kts`, `app/build.gradle.kts`,
`wall-e/build.gradle.kts`, `conformance/build.gradle.kts`, `.github/workflows/checks.yml` (jobs `jvm` and `native`),
`.github/workflows/release.yml`, `.github/workflows/release-please.yml`, `release-please-config.json`,
`.release-please-manifest.json`, `version.txt`, `CHANGELOG.md`, `conformance/fixtures/`. Tests: the Gradle task
`checkModuleDependencies`, the workflow runs, `ConformanceReplayTest.kt`, `tools/test_release.py`, and the tests of
`skeleton.md` that print the version._

Status: implemented on 2026-12-18; the release workflow (R10, R11) published `v0.1.0`, its first run, on 2026-12-22;
no run has been refused yet, by the gate or for a missing changelog section (§ Success criteria). The changelog and
the release pull request (R12 to R14, #208) are implemented on 2026-12-24, and the release of `0.2.0` proved them on
GitHub the same day. Ticket: #27.

## 1. Business need

### Problem and goal

HERMES is rewritten in Kotlin Multiplatform ([decision 0001](../decisions/0001-kotlin-multiplatform-rewrite.md)) with
the modules, libraries and targets of [decision 0003](../decisions/0003-technical-stack.md). Before any domain is
built, the build itself must exist, and it must keep three promises:

- the core stays usable by native WALL-E, so nothing JVM-only enters it, and no module reaches into another it must
  not know;
- HERMES uses the same Kotlin version and base libraries as Kairos, which leads the versions of the suite
  (SKOHscripts/wip#23);
- a release is two files a user can run, the application and WALL-E, built from one commit, and refused when the
  `wip` pin or `suite.json` breaks the rules of the suite (SKOHscripts/wip decision 0005).

This spec is durable: every later slice adds modules' content and libraries under these rules. The thin path that
first exercises it is in [`skeleton.md`](skeleton.md).

### Users and roles

- **Contributors and coding agents** build and test with `./gradlew` at the root.
- **The owner** starts a release from the Actions tab and runs the acceptance steps of `skeleton.md` that need a work
  machine.
- **Users** download the release files from GitHub Releases. Nobody needs a permission beyond the repository's own.

### Requirements

#### Project and modules

- **R1.** When a contributor runs `./gradlew check` at the root of a clone on Linux x86-64 with a JDK 21, HERMES
  compiles every module for each of its targets and runs every test of every target, then reports success or the
  failing tests. The wrapper downloads Gradle 9.8.0; the `wip` submodule is not needed to build. The JVM tests of a
  module write in a temporary folder of their own, emptied before each run and deleted after one that succeeds.
- **R2.** HERMES has exactly the seven modules of decision 0003, each in a top-level directory of the same name, with
  these targets: `core`, `providers` and `conformance` on the JVM and linuxX64; `storage`, `reports` and `app` on the
  JVM; `wall-e` on linuxX64.
- **R3.** When a module declares a dependency on another module that the table of § Business rules does not allow, or
  when `core` declares a library outside its allowlist, `./gradlew checkModuleDependencies` fails, naming the module,
  the configuration and the forbidden dependency. `check` runs it.
- **R4.** When a dependency's version is dynamic (`+`, a range, `latest.release`) or changing (a `SNAPSHOT`), the
  build fails, naming the dependency. When a downloaded dependency or plugin has a
  SHA-256 different from the one recorded in `gradle/verification-metadata.xml`, or is not recorded there, the build
  fails, naming the artefact.

#### Version

- **R5.** The version of HERMES is written once, as `hermes.version` in `gradle.properties` (`0.1.0` for the first
  release). `hermes --version` prints `HERMES <version>` and `wall-e --version` prints `wall-e <version>`, from that
  value, and both exit 0.

#### Packaging

- **R6.** When a contributor runs `./gradlew :app:packageAppImage`, HERMES writes a Linux application image to
  `app/build/jpackage/hermes/`: `bin/hermes` starts the application with the Java 21 runtime bundled in the image,
  never a Java of the host, so the host needs no JDK (DSK-01, as a directory instead of a single file: see
  § Decisions). The image has the native libraries of its window (`desktop.md` R1) beside its jars, and the example profile, that of the suite
  (`product.md` R59) and their schema in `profiles/`, next to `bin`: whoever writes a profile by hand has them in the
  archive, where the user page names them (`skeleton.md` R7).
- **R7.** When a contributor runs `./gradlew :wall-e:linkReleaseExecutableLinuxX64`, HERMES writes the native WALL-E
  to `wall-e/build/bin/linuxX64/releaseExecutable/wall-e.kexe`. It needs no JVM, no libcurl, no OpenSSL and no
  `libcrypt` on the host: `ldd` lists none of `libcurl`, `libssl`, `libcrypto` or `libcrypt`.

#### Continuous integration

- **R8.** On every pull request and every push to `main`, the "HERMES checks" workflow proves, in two jobs that run in
  parallel with the `tools` job:
  - `jvm`: every check of R1 except the linuxX64 tests, R3 included; then the application image of R6, whose
    `profiles/` is the repository's and which, started with `--demo`, answers `GET /work-items` with the work
    items of City Library (`demo.md`) within 60 s, the job printing how long it took, its launcher having printed no "pure virtual method called" (§ Decisions), and
    opens its window on a virtual screen, with a page shown and the window class of `desktop.md` R1;
    then, started again, none of its pages scrolls sideways in the browser of the runner (`application-theme.md`
    R17);
  - `native`: the linuxX64 tests of every module, then the release binary of R7, whose `--version` runs and whose
    `ldd` output names no libcurl, OpenSSL, libcrypto or libcrypt; the binary then runs in the images of pipelines
    (`continuous-integration.md` R10) and is kept as the run's artefact `wall-e-linux-x64` for 7 days.

  A failure in either job turns the pull request red.
- **R9.** The conformance replay runs in `check` on both targets: it lists the fixture files (`*.json`, at any depth)
  of `conformance/fixtures/`, whose format #25 defines; each file names its domain and its function, and a replay is
  registered for a domain and a function. A file without a replay is listed in the test with the reason it is left
  out: the spec that drops its feature, or the issue it waits for (`conformance.md`, § Business rules). A file with
  neither fails the test, naming the file; so does an entry of the list that has a replay or names no file. The test
  prints "conformance: <r> files replayed, <l> left out (dropped or deferred, each with its reason).".

#### Release

- **R10.** When the owner starts "HERMES release" from the Actions tab on `main` with a version `X.Y.Z`, the workflow
  first runs the release gate (R11); if it passes, it builds and tests both targets on the commit it checked (R8 minus
  the artefact retention, the browser check of the pages and the start of WALL-E in the images of pipelines), then
  publishes in one step the tag `vX.Y.Z` on that commit and a GitHub release named "HERMES X.Y.Z" with four files:
  `hermes-X.Y.Z-linux-x64.tar.gz` (the image of R6), `wall-e-X.Y.Z-linux-x64` (the binary of R7, executable),
  `wall-e-X.Y.Z-THIRD-PARTY-NOTICES.txt` (R15) and `SHA256SUMS`. Its notes are the version's section of
  `CHANGELOG.md` (R12).
- **R11.** The release gate refuses the release, before any build and with the reason in the run's log, when: the run
  is not on `main`; the version is not three numbers `X.Y.Z`; it differs from `hermes.version`; the tag `vX.Y.Z`
  already exists; `CHANGELOG.md` has no section for the version, that is when its release pull request is not merged;
  or `python3 wip/tools/versions.py release --tool hermes` fails, that is when the `wip` pin is not the
  latest wip release of its major, or when a range of `suite.json` holds no final Kairos release (`continuous-integration.md`
  R8, SKOHscripts/wip decision 0005). A refused or failed run creates no tag and no release.

- **R12.** After each push to `main`, while `hermes.version` is not released yet, the workflow "HERMES release PR"
  keeps one pull request open, named "chore(release): HERMES X.Y.Z" for that version. That pull request writes the
  section of `X.Y.Z` in `CHANGELOG.md`, one line per commit since the last release under the heading of its type (rules
  below), sets `version.txt` and `.release-please-manifest.json` to `X.Y.Z`, and writes `X.Y.Z` as the version that the job to
  copy of `ci-robot.md` § Interfaces downloads. The workflow tags nothing and
  publishes nothing: "HERMES release" (R10) stays the only way to release. When the tag of `hermes.version` exists, it
  opens nothing and its summary says why.

- **R13.** Release Please is given the version of `main`: `release-as` in `release-please-config.json` equals
  `hermes.version`. `version.txt`, `.release-please-manifest.json` and the first section of `CHANGELOG.md`, once the
  file exists, and the job to copy of `ci-robot.md`, name the same version, the last one released or about to be: a
  section written by hand fails the checks.

- **R14.** After "HERMES release" has published a version, it marks the merged release pull request as tagged (its
  label `autorelease: pending` becomes `autorelease: tagged`), so that the next release pull request can open.
- **R15.** The build writes the notices of what each release file ships of the works of others,
  `THIRD-PARTY-NOTICES.txt`: the list of these works, each library with the version the build resolved, and their
  licence; then the text of each licence and notice, once, with the works it stands for. The image of R6 holds its own
  at its root; that of WALL-E is a file of the release (R10). `./gradlew check` writes both, and fails when a library
  has no line in `gradle/third-party/works.txt`, "third-party: <library> is in <app or wall-e> and has no line in
  gradle/third-party/works.txt", or when a line stands for no library any more.

### Business rules and data

- **Layout.** One Gradle build at the root of the repository (decided on 2026-12-04, `continuous-integration.md`
  § Decisions). Each module has its own directory and `build.gradle.kts`, and its sources in
  `src/<source set>/kotlin/`. Non-Gradle content stays where it is: `docs/`, `tools/`, `assets/`, `wip/`. The example
  profile and its schema are in `profiles/` (`skeleton.md`).
- **Packages.** Every Kotlin file of module `m` is in the package `com.skohscripts.hermes.m` or one of its
  sub-packages; for `wall-e`, whose name is not a valid package segment, the package is `com.skohscripts.hermes.walle`.
  The Gradle group is `com.skohscripts.hermes`.
- **Allowed module dependencies** (main and test source sets; an edge not listed is forbidden; no module depends on
  `app` or `wall-e`):

  | Module | May depend on | Its tests may also depend on |
  |---|---|---|
  | `core` | nothing | `conformance` |
  | `providers` | `core` | `conformance` |
  | `conformance` | `core`, `providers` | |
  | `storage` | `core` | `conformance` |
  | `reports` | `core` | `conformance` |
  | `app` | `core`, `providers`, `storage`, `reports`, `conformance` | |
  | `wall-e` | `core`, `providers` | `conformance` |

  `app` depends on `conformance` for the demo, which serves the synthetic tracker (`skeleton.md`).
- **What `core` may import.** Its only libraries are the Kotlin standard library, kotlinx-coroutines,
  kotlinx-serialization and kotlinx-datetime (the allowlist of R3). Its code is in `commonMain` and is compiled for
  linuxX64, so a `java.*` import or a JVM-only library fails that compilation: the native build checks the rest of the
  rule. It never talks to the network, a database, a file or the clock directly.
- **The shared Kotlin modules of the suite.** `core` compiles the `commonMain` sources of two modules of the `wip`
  submodule with its own targets: `wip/kotlin/holidays`, the working days (`forecast.md` R9), and
  `wip/kotlin/forecast`, the calculations under the forecasts (`forecast.md` R4, R5; decision 0007 of SKOHscripts/wip,
  #277). It gives kotlinx-datetime to the modules that depend on it, as the signatures of the first hold its dates
  (decision 0011, #38); the second needs no library. Their build files, which apply the Android plugin for Kairos, are
  not used. When the folder of a module is missing, as in a submodule never filled or left at an older pin, the build
  stops at configuration and says "The wip submodule is empty or behind: run `git submodule update --init`.".
- **Versions.** `gradle/libs.versions.toml` holds every version: a module's build file names a dependency through
  the catalog only (a review rule; R4 catches what a build can). The keys HERMES shares with Kairos's
  `kmp/gradle/libs.versions.toml` have Kairos's names and values (SKOHscripts/Kairos at `aa9ffd6`, 2026-12-17):
  `kotlin` 2.4.20, `coroutines` 1.11.0, `serialization` 1.11.0, `sqldelight` 2.4.0 (with the library key
  `sqldelight-sqlite-driver` and the plugin key `sqldelight`), and `datetime` 0.8.0, the value of wip's catalog;
  the wrapper is Gradle 9.8.0 and every module compiles with `jvmToolchain(21)`. A key
  is added only with the first module that uses it. Kairos leads: HERMES moves a shared version only to Kairos's
  value, in a pull request of its own.
- **Libraries of the skeleton**, all free software on Maven Central, each with its licence in a comment of the
  catalog:

  | Library | Modules | Licence |
  |---|---|---|
  | Kotlin, kotlinx-coroutines, kotlinx-serialization | all | Apache-2.0 |
  | kotlinx-datetime 0.8.0 (the dates of the shared holidays module) | `core`, and through it all | Apache-2.0 |
  | Ktor 3.6.3: client core (`providers`), CIO client (`app`), Curl client (`wall-e`), CIO server (`app`, `conformance`), HTML builder with kotlinx.html (`app`), client mock and server test host (tests) | see column | Apache-2.0 |
  | java-keyring 1.0.4 (`app`), with secret-service, dbus-java and JNA | `app` | BSD-3-Clause; secret-service MIT; JNA LGPL-2.1-or-later or Apache-2.0; dbus-java listed by the implementing pull request |
  | kotlinx-io (tests of `conformance`; already a dependency of Ktor) | `conformance` | Apache-2.0 |
  | SLF4J simple binding (`app`, Ktor needs an SLF4J binding) | `app` | MIT |
  | JavaFX 21.0.13.1: base, graphics, controls, media and web, for Linux on x64 (the window, [decision 0023](../decisions/0023-a-window-of-its-own.md)), with WebKit and the libraries it embeds | `app` | GPL-2.0 with the Classpath Exception; WebKit LGPL-2.1-or-later and BSD; the others in `gradle/third-party/javafx-embeds.txt` |
  | OpenHTMLtoPDF 1.2.8 (`io.github.openhtmltopdf:openhtmltopdf-pdfbox`), with PDFBox 3, which the tests of `reports` also use to read a PDF | `reports` | LGPL-2.1-or-later; Apache-2.0 |
| jsoup 1.24.1 (reads HTML for OpenHTMLtoPDF, and the words of a Markdown text) | `reports` | MIT |
| commonmark 0.33.0 with its tables extension (`org.commonmark`: the Markdown of a release note and of a milestone) | `reports` | BSD-2-Clause |
| fastexcel 0.20.4, writer and reader (`org.dhatim`: the workbook of the priorities), with opczip, aalto-xml, stax2-api and Apache Commons Compress, IO, Codec, Lang and Logging | `reports` | Apache-2.0; stax2-api BSD-2-Clause |
| SQLDelight 2.4.0 (`app.cash.sqldelight`): its Gradle plugin, which generates the database code at build time, and its SQLite driver, with the SQLDelight runtime and JDBC driver; and sqlite-jdbc 3.53.4.0 of `io.github.willena`, which takes the place of the sqlite-jdbc of `org.xerial` that the driver asks for (the same classes, built with SQLite3 Multiple Ciphers 2.4.0, decision 0015) and bundles the SQLite library (`storage.md`, `encryption.md`) | `storage` | Apache-2.0; sqlite-jdbc of `io.github.willena` Apache-2.0 and BSD-2-Clause, with SQLite3 Multiple Ciphers (MIT); the bundled SQLite is in the public domain (the licence list below); the plugin's own build-time dependencies, not distributed: KotlinPoet, sql-psi, jheaps (Apache-2.0), apfloat (MIT), JGraphT (EPL-2.0 or LGPL-2.1-or-later), the JUnit BOM (EPL-2.0) |

- **Licences.** A dependency's licence must let HERMES be distributed under AGPL-3.0-or-later: Apache-2.0, MIT,
  BSD-2-Clause, BSD-3-Clause, LGPL-2.1-or-later, LGPL-3.0, the curl licence (an MIT variant, for the libcurl that the
  Curl engine links into WALL-E), the public domain (the SQLite library that sqlite-jdbc bundles, owner, 2026-12-18,
  `storage.md` § Decisions), GPL-2.0 with the Classpath Exception (JavaFX, as the Java runtime of the image: the exception
  lets HERMES use it under its own licence; owner, 2026-12-26), or a licence the owner adds to this list. EPL-1.0, CDDL and proprietary licences
  are refused. The rule applies to what HERMES distributes: the libraries in the application image and those linked
  into WALL-E; a test-only dependency is listed with its licence but not refused (§ Decisions). A pull request that
  adds a library adds its row above and its catalog comment, and one line in `gradle/third-party/works.txt` for each
  library it brings to a release file, which R15 asks for.
- **`gradle/third-party/works.txt`** gives one line per work: the release files that ship it (`app`, `wall-e`), the
  start of the libraries it stands for (`io.ktor:`) or, without a colon, the name of a work that is no library (a font,
  the Java runtime, what a library embeds), its licence, and the file of its text when no jar holds it. The texts that
  the jars hold are read from them.
- **Version numbers.** `X.Y.Z`, final releases only (the versions script of wip reads only `vX.Y.Z` tags). HERMES stays on `0.y.z`
  until it replaces the reference implementation: the walking skeleton is `0.1.0`, each slice of Phase 5 raises the
  minor, as does what Phase 6 releases before the cutover, and `1.0.0` is the cutover release (Phase 6). From `1.0.0`
  on, a release that asks something of an installation before it starts again (a key of the profile refused, data to
  convert by hand) raises the major; one that adds a feature raises the minor; the others raise the patch. `main`
  carries the next version to release: after a release, a pull request raises `hermes.version` and, to the same
  number, `release-as` in `release-please-config.json` (R13).
- **Changelog.** `CHANGELOG.md` is written by Release Please, in its release pull request, from the commit subjects:
  the subject of a commit is its line, and its type its heading. Listed: `feat` ("Features"), `fix` ("Bug fixes"),
  `perf` ("Performance"), `revert` ("Reverts"), `refactor` ("Refactoring"), `docs` ("Specs and documentation"),
  `build` ("Build"), `ci` ("CI"), `deps` ("Dependencies"); `chore`, `test` and `style` are not listed. Nobody edits
  the release pull request, `CHANGELOG.md`, `version.txt` or `.release-please-manifest.json` by hand. The routine of a
  release: merge the release pull request, then start "HERMES release" with its version. The file starts with
  `0.2.0`: the notes of `0.1.0` and `0.1.1` stay on their GitHub releases.
- **Release files.** `hermes-X.Y.Z-linux-x64.tar.gz` holds the directory `hermes/` of R6, run as
  `hermes/bin/hermes`; the user page says how to install it (`user-pages.md` R5). `wall-e-X.Y.Z-linux-x64` is the
  binary of R7, renamed. `SHA256SUMS` holds one line per file, in the format of `sha256sum`.

### Errors and edge cases

- **`wip/` empty** (a clone without submodules): the build works (R1); the release gate fails, since the versions
  script of `wip/tools/` is missing, and the run says to check out the submodule. The workflows check it out.
- **A Gradle module added outside the table**: R3 fails until this spec's table lists it, in the same pull request.
- **A dependency bumped without its verification entry**: R4 fails, naming the artefact; the contributor regenerates
  the file (§ Interfaces) and reviews the diff.
- **The wip pin behind the latest wip release of its major**: R11 refuses until a pull request moves the pin to that
  release.
- **A tag pushed by hand**: no workflow runs on it; the release workflow then refuses the version (tag exists), and the
  owner deletes the tag or releases the next version.
- **Two release runs at once**: the second waits for the first (one concurrency group, never cancelled).
- **"HERMES release" started before the release pull request is merged**: R11 refuses, and says to merge it.
- **The release pull request merged before it names `hermes.version`** (the version was raised after it was last
  updated): it writes the section of the older number, and R11 refuses the release. A pull request then renames the
  section and sets `version.txt` and the manifest, the one exception to "never by hand"; to avoid it, merge the
  release pull request only when its title names the version of `main`.
- **A push between the merge of the release pull request and "HERMES release"**: Release Please opens nothing while
  the merged pull request is marked pending, and the tag takes that commit without a line for it. Start the release
  right after the merge.
- **A commit missing from the release pull request**: seen in Kairos (2026-12-23) with commits written before the last
  release and merged after it. Before merging, compare its lines with `git log v<last release>..main`; a later commit
  carries a missing line at the bottom of its message, after an empty line and written as a subject.
- **Actions not allowed to open pull requests** (repository setting "Allow GitHub Actions to create and approve pull
  requests"): "HERMES release PR" fails and says so; nothing else is affected.
- **The application image without a display or browser**: it serves on loopback and prints its address
  (`skeleton.md`); nothing in the build depends on a display.

### Non-functional requirements

- **Build time.** On GitHub's `ubuntu-latest` runners, with warm caches, each of `jvm` and `native` finishes in
  10 min or less; with cold caches (first run, or a new Kotlin version), in 20 min or less. A run above the warm
  budget on `main` is reported in an issue, not ignored.
- **No network at test time.** No test opens a connection to a host other than 127.0.0.1: tests use the synthetic
  tracker of `skeleton.md`, in memory or on loopback. Network is used only to download Gradle, the Kotlin/Native
  toolchain and dependencies, and by the release gate to read tags.
- **Reproducibility.** The same commit resolves the same versions and the same verified artefacts (R4), with the same
  JDK major (21, Temurin in CI) and the same Gradle. Byte-identical release files are not required.
- **Security of the release.** Only the publishing job has `contents: write`; every other job has `contents: read`.
  The workflow never interpolates its inputs in a script: they pass through the environment.
- **Size.** The archive of the application image weighs about 140 MB, of which 55 MB for the engine of its window
  (decision 0023); the native binary weighs under 20 MB.

### Success criteria

- R1: `./gradlew check` succeeds in the `jvm` and `native` jobs together (each runs its part, § Design), and on the
  implementer's machine before the pull request. After it, a step of the `jvm` job finds none of the folders that Java
  makes for a test in `/tmp`.
- R2: `./gradlew projects` lists the seven modules; `checkModuleDependencies` (R3) reads the targets from the same
  table.
- R3: the Gradle task `checkModuleDependencies` passes in the `jvm` job; the implementing pull request shows it
  failing once on a forbidden edge added on purpose (`core` → `providers`), in its description.
- R4: the `jvm` and `native` jobs run with dependency verification and the resolution rules on; the implementing pull
  request shows, in its description, one failing run with a tampered checksum and one with a `+` version.
- R5: `LaunchTest.kt::versionPrintsHermesVersion` and `WallETest.kt::versionPrintsWallEVersion`, which compare with
  `hermes.version`.
- R6, R7, R8: the `jvm` and `native` jobs of "HERMES checks" are green on the implementing pull request, including the
  start of the packaged application and the `ldd` step.
- R8: the start of the packaged application refuses the launcher's message, in the checks and in the release
  (`tools/test_release.py::ReleaseTest.test_packaged_start_refuses_the_launcher_message`).
- R9: `ConformanceReplayTest.kt::replaysEveryFixture`, on the JVM and on linuxX64.
- R10, R11: the release `v0.1.0` is published by "HERMES release" with its three files, after a pull request that
  moves the `wip` pin; before it, one run started with a version other than `hermes.version` is refused by the gate
  and creates no tag. The notes of the release `v0.2.0` are its section of `CHANGELOG.md`, line for line (compared on
  2026-12-24); the refusal of a missing section has not been exercised by a run yet.
- R12: `tools/test_release.py::ReleaseTest.test_release_please_proposes_the_version_of_main` on the configuration, and
  the release pull request of `0.2.0`, opened by "HERMES release PR" (seen on GitHub on 2026-12-24, not by a unit
  test). For the job to copy, `tools/test_release.py::ReleaseTest.test_release_please_writes_the_version_in_the_job_to_copy`
  applies the updater of Release Please to the page; no release pull request has shown it yet.
- R13: `tools/test_release.py::ReleaseTest.test_release_files_name_the_last_release`,
  `tools/test_release.py::ReleaseTest.test_the_job_to_copy_names_the_last_release`.
- R15: `check` runs `thirdPartyNotices` in `app` and in `wall-e`; the implementing pull request shows it failing once on
  a line removed on purpose. The release holds the files, and each text the table names exists
  (`tools/test_release.py::ReleaseTest.test_release_files_carry_the_notices`).
- R14: the release pull request of `0.2.0` carries `autorelease: tagged` since its release (seen on GitHub on
  2026-12-24).

### Out of scope / deferred

- **Installers** (`.deb`, `.rpm`): the portable image is enough to run HERMES and closest to the single executable
  of the reference (DSK-01); its entry in the applications menu is written by the application, on request (`desktop.md` R5).
- **Windows and macOS**: not built until a user needs them (decision 0003).
- **The check that the shared catalog keys are equal.** `core` compiles the shared modules of wip from the
  submodule's sources ("Business rules and data", decision 0011); comparing the keys both catalogs share,
  `datetime` first, is not automated yet.
- **An automatic check of the Kairos versions.** Until the included build exists, equality with Kairos rests on the
  rule above, on review, and on the acceptance step of `skeleton.md` (A5). Reading Kairos's catalog over the network
  in CI was rejected (§ Decisions).
- **An automatic check of what a licence allows**: rejected for now (§ Decisions); review enforces the list. R15 checks
  that every library shipped has a licence written down, not that this licence is right.
- **What the libraries embed**, found by the build: the lines of curl, OpenSSL and nghttp2 (in the Curl engine) and of
  SQLite (in sqlite-jdbc) are written by hand, to read again when one of the two libraries changes.
- **Code signing** of the release files: no user needs it yet; `SHA256SUMS` lets a user check a download.

## 2. Technical solution

### Design

- **Root build.** `settings.gradle.kts`: `rootProject.name = "hermes"`, the plugin and dependency repositories
  (Maven Central and the Gradle plugin portal only; in CI, a mirror of Maven Central when it refuses,
  `continuous-integration.md` R9), the seven `include(...)` lines. `build.gradle.kts`: the plugins
  declared once with `apply false` (Kotlin Multiplatform, Kotlin serialization, SQLDelight) and `base`, which gives the root its
  `check`, the `testLogging` of Kairos (a failed test prints its message and full stack), on every test task, native
  ones included, the task `checkModuleDependencies` and its tables, and `check` depending on it. `gradle.properties`: `hermes.version`, `org.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8`,
  `org.gradle.caching=true`, `kotlin.code.style=official`. Every configuration of every module gets
  `resolutionStrategy { failOnDynamicVersions(); failOnChangingVersions() }` (R4), and `gradle/verification-metadata.xml`
  turns on SHA-256 verification.
- **`checkModuleDependencies`** walks every subproject's dependency configurations (`*Implementation`, `*Api`,
  `*CompileOnly`, `*RuntimeOnly`, main and test), compares each project dependency with the table of § Business
  rules, and, for `core` only, each external dependency's group and name with the allowlist. It fails with one line
  per violation: `checkModuleDependencies: <module> <configuration> -> <dependency>: not allowed (docs/spec/build.md)`.
  The same table, `moduleRules` in the root build file, gives each module's targets: a module outside the table fails
  with `checkModuleDependencies: <module>: not in the module table (docs/spec/build.md)`, and a module whose Kotlin
  targets differ from its row with `checkModuleDependencies: <module>: targets [...], the table says [...]
  (docs/spec/build.md)` (R2). A configuration is a test one when its name contains `Test`.
- **Version.** `core/build.gradle.kts` generates `HermesBuild.VERSION` into a generated `commonMain` source directory
  from `hermes.version`, as Kairos generates `KairosBuild`; `app` and `wall-e` print it.
- **Application image.** `app/build.gradle.kts` registers two `Exec` tasks that call the toolchain JDK's own tools:
  `jlinkRuntime` (`jlink --add-modules <list> --strip-debug --no-header-files --no-man-pages --compress zip-6`) and
  `packageAppImage` (`jpackage --type app-image --name hermes --app-version <hermes.version> --input <jar directory>
  --main-jar <app jar> --main-class com.skohscripts.hermes.app.MainKt --runtime-image <jlinkRuntime output> --dest
  app/build/jpackage --icon assets/logo.png`). The jar directory, `app/build/jpackage-input`, written by the `Sync` task
  `collectJars`, holds the `jvmJar` of `app` and its `jvmRuntimeClasspath`; the jars of JavaFX are there as one,
  `javafx.jar`, without its native libraries, which are beside it. The module list is what `jdeps --multi-release 21
  --ignore-missing-deps --print-module-deps --module-path <the jar directory>` reports for those jars, the module
  path letting it find the libraries that name their modules, plus `jdk.crypto.ec`, written in the build file
  with a comment.
- **Native binary.** `wall-e/build.gradle.kts`: `linuxX64 { binaries.executable { baseName = "wall-e"; entryPoint =
  "com.skohscripts.hermes.walle.main" } }`.
- **`checks.yml`**, after this spec ships (the `tools` job unchanged):
  - `jvm` ("Application (JVM)"), `ubuntu-latest`: checkout with `submodules: true`, `actions/setup-java` (Temurin 21),
    `gradle/actions/setup-gradle` (it validates the wrapper and caches the Gradle home, written on `main` only), then
    `./gradlew --no-daemon check -x linuxX64Test`, `./gradlew --no-daemon :app:packageAppImage`, the packaged start
    (`app/build/jpackage/hermes/bin/hermes --demo --port 8000` in the background, on the virtual screen of `Xvfb`,
    `curl` on `http://127.0.0.1:8000/work-items` every second for up to 60 s until the page holds "440 work items" and
    the output "The window is open.", then `xprop` reads the class of the window and the process is stopped), then the browser check of the pages (`application-theme.md` R17): `npm ci --prefix tools`,
    the packaged application started again on the demo, `node tools/film/film.mjs http://127.0.0.1:8000 --check`
    (`film.md` R7), `node tools/layout_check.mjs http://127.0.0.1:8000`, the process stopped, and the status of the
    checks for the step. The `hashFiles('settings.gradle.kts')` guards are
    removed.
  - `native` ("WALL-E (linuxX64)"), `ubuntu-latest`: the same first three steps, `actions/cache` on `~/.konan` (the
    Kotlin/Native toolchain, which `setup-gradle` does not cache) keyed on the runner's OS and the hash of
    `gradle/libs.versions.toml`, then `./gradlew --no-daemon linuxX64Test :wall-e:linkReleaseExecutableLinuxX64`,
    `wall-e.kexe --version`, `ldd wall-e.kexe` printed and failed on `libcurl|libssl|libcrypt`, and
    `actions/upload-artifact` of the binary as `wall-e-linux-x64`, 7 days.
- **Conformance replay**: `conformance/src/commonTest/kotlin/com/skohscripts/hermes/conformance/ConformanceReplayTest.kt`
  lists `conformance/fixtures/` with kotlinx-io, relative to the module directory, which both test tasks use as their
  working directory. The directory is declared as an input of both test tasks, so a changed fixture runs the
  replay again (#75). #25 defines the fixture format and the comparison rules; the test counts `*.json` files only, so
  the `README.md` of the directory is not a fixture. The fixtures of #25 arrived before their domains were rewritten
  (Phase 5) and were pending until then; since every domain is rewritten, none is (#156).
- **`release.yml`** ("HERMES release"), `workflow_dispatch` with the input `version`, concurrency group
  `hermes-release` without cancellation, `contents: read` by default:
  - `gate`: checkout of `main` with `fetch-depth: 0` and `submodules: true`; the checks of R11 in order (ref, format,
    `hermes.version`, `git ls-remote --tags origin "refs/tags/v$VERSION"` empty, the section of `CHANGELOG.md`,
    `versions.py release --tool hermes`); outputs the commit. The section is taken with `awk`, from the heading that
    holds `[X.Y.Z]` to the next version heading, and uploaded as the run artefact `release-notes` (one file,
    `release-notes.md`).
  - `jvm` and `native`, `needs: gate`, on that commit: the steps of `checks.yml` but the browser check of the
    pages and the virtual screen, which the checks of `main` have run on that commit, then `tar -C app/build/jpackage -czf
    hermes-$VERSION-linux-x64.tar.gz hermes` and the renamed binary, uploaded as run artefacts.
  - `publish`, `needs: [gate, jvm, native]`, `contents: write` and `pull-requests: write`: downloads the artefacts,
    writes `SHA256SUMS`, then `gh release create "v$VERSION" --target "$SHA" --title "HERMES $VERSION" --notes-file
    release-notes.md` with the four files. `gh release create` creates the tag, so a failure before this step leaves
    nothing behind. Then it creates the label `autorelease: tagged` when it is missing and moves each merged pull
    request from `autorelease: pending` to it (R14).
- **`release-please.yml`** ("HERMES release PR"), on a push to `main` and on demand, permissions `contents: write`,
  `pull-requests: write` and `actions: write`, concurrency group `hermes-release-please`: reads `hermes.version`; when
  `git ls-remote --tags origin "refs/tags/v<version>"` is not empty, it stops with a line in the run's summary.
  Otherwise `googleapis/release-please-action` (v5.0.4, pinned by its commit) opens or updates the release pull request
  (branch `release-please--branches--main`, label `autorelease: pending`), and the workflow starts `checks.yml` on
  that branch.
- **Release Please's files**, read on GitHub at the root of `main`: `release-please-config.json` (`release-type`
  `simple`, `include-component-in-tag` false, `skip-github-release` true, the title "chore(release): HERMES
  ${version}", the sections of § Business rules, and `packages["."]["release-as"]`); `.release-please-manifest.json`,
  the last released version, which the release pull request raises; `version.txt`, the same version, written by the
  `simple` release type and read by nothing but R13; `CHANGELOG.md`, created by the first release pull request.

### Data model and migrations

None.

### Interfaces

| Command | Effect |
|---|---|
| `./gradlew check` | Every compilation and test of every target, and `checkModuleDependencies` (R1, R3). |
| `./gradlew check -x linuxX64Test` | The `jvm` job's share of `check`. |
| `./gradlew linuxX64Test` | The `native` job's share of `check`. |
| `./gradlew checkModuleDependencies` | The module rule (R3). |
| `./gradlew :app:packageAppImage` | The application image in `app/build/jpackage/hermes/` (R6). |
| `./gradlew :wall-e:linkReleaseExecutableLinuxX64` | The native binary (R7). |
| `./gradlew --write-verification-metadata sha256 check :app:packageAppImage :wall-e:linkReleaseExecutableLinuxX64` | Regenerates `gradle/verification-metadata.xml` after a version change (R4); the diff is reviewed. Run it with an empty Gradle home (`GRADLE_USER_HOME=<new folder>`): a metadata file already in the local cache is not always recorded, and the build then fails on the first machine that downloads it (four BOM files were missing in the first run of the `jvm` and `native` jobs). |
| Merge the pull request "chore(release): HERMES X.Y.Z" | The section of `X.Y.Z` in `CHANGELOG.md` (R12). |
| Actions → "HERMES release" → Run workflow on `main`, `version: X.Y.Z` | A release (R10, R11). |

| Configuration | Type | Default | Bounds |
|---|---|---|---|
| `hermes.version` in `gradle.properties` | `X.Y.Z` | `0.1.0` | three non-negative integers |
| `packages["."]["release-as"]` in `release-please-config.json` | `X.Y.Z` | `hermes.version` | equal to `hermes.version` (R13) |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R2 | `settings.gradle.kts`, `build.gradle.kts` (`moduleRules`, the folder of the tests), the modules' `build.gradle.kts` | the `jvm` and `native` jobs, `./gradlew projects` |
| R3 | `build.gradle.kts` (`checkModuleDependencies`) | the `jvm` job; the failing run of the implementing pull request |
| R4 | `gradle/libs.versions.toml`, `gradle/verification-metadata.xml`, `build.gradle.kts` (resolution rules) | the `jvm` and `native` jobs; the failing runs of the implementing pull request |
| R5 | `gradle.properties`, `core/build.gradle.kts`, `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt`, `wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt` | `LaunchTest.kt::versionPrintsHermesVersion`, `WallETest.kt::versionPrintsWallEVersion` |
| R6 | `app/build.gradle.kts` | the `jvm` job |
| R7 | `wall-e/build.gradle.kts` | the `native` job |
| R8 | `.github/workflows/checks.yml` | the workflow runs; `tools/test_release.py::ReleaseTest.test_packaged_start_refuses_the_launcher_message` |
| R9 | `ConformanceReplayTest.kt` | `ConformanceReplayTest.kt::replaysEveryFixture` |
| R10, R11 | `.github/workflows/release.yml` | the release `v0.1.0` and one refused run |
| R12 | `.github/workflows/release-please.yml`, `release-please-config.json` | `tools/test_release.py::ReleaseTest.test_release_please_proposes_the_version_of_main`, `tools/test_release.py::ReleaseTest.test_release_please_writes_the_version_in_the_job_to_copy`, the release pull request of `0.2.0` |
| R13 | `release-please-config.json`, `.release-please-manifest.json`, `version.txt`, `CHANGELOG.md`, `docs/spec/ci-robot.md` | `tools/test_release.py::ReleaseTest.test_release_files_name_the_last_release`, `tools/test_release.py::ReleaseTest.test_the_job_to_copy_names_the_last_release` |
| R15 | `gradle/third-party-notices.gradle.kts`, `gradle/third-party/works.txt`, `app/build.gradle.kts`, `wall-e/build.gradle.kts`, `.github/workflows/release.yml` | the task `thirdPartyNotices` in `check`, `tools/test_release.py::ReleaseTest.test_release_files_carry_the_notices` |
| R14 | `.github/workflows/release.yml` | the label of the release pull request of `0.2.0` after its release |

### Decisions and pitfalls

- **Gradle at the repository root** (2026-12-04, `continuous-integration.md` § Decisions; confirmed 2026-12-17, #27).
  HERMES has no former code to live next to, and the proposal of SKOHscripts/wip#23 writes `includeBuild("wip/kotlin")`
  from a HERMES build at the root. Rejected: a `kmp/` subdirectory as in Kairos, where it serves a transition from
  the former application that HERMES does not have.
- **Module rule checked by a Gradle task, imports by the native compilation** (2026-12-17). The table is the
  contract; a task that reads the declared dependencies catches a forbidden edge at configuration time, and compiling
  `core` for linuxX64 catches any JVM-only import without a list of forbidden packages. Rejected: a test over the
  code map's import graph (it sees imports, not declared dependencies, and runs in Python outside Gradle); a
  third-party architecture-test library (one more dependency for a seven-row table).
- **`wall-e` packages under `walle`** (2026-12-17): a hyphen is not allowed in a package name.
- **`kotlin-test` in the tests of `core`** (2026-12-18, at implementation): the allowlist of R3 names the Kotlin
  standard library; its test library, `kotlin-test`, is allowed in the test configurations of `core` only, since every
  module's tests use it. Rejected: listing it as a fifth library of `core` (it would be allowed in main code too).
- **Gradle dependency verification with SHA-256** (2026-12-17): the `tools` job already installs its Python packages
  with `--require-hashes`; the same promise holds for Kotlin. Cost: the metadata is regenerated at each version
  change. The Kotlin/Native distribution (`kotlin-native-prebuilt`) is resolved by Gradle and covered (corrected on
  2026-12-18, at implementation: the first wording said it was not); the LLVM, sysroot and libffi archives it then
  downloads into `~/.konan/dependencies` come from JetBrains outside Gradle's resolution and are not covered.
- **Equality with Kairos is not checked over the network** (2026-12-17). Reading Kairos's catalog from GitHub in each
  run would turn HERMES's checks red, or noisy, at every Kairos change, which SKOHscripts/wip decision 0003 refuses for
  the pins. The check belongs where both catalogs are local: with the included build (SKOHscripts/wip decision 0006,
  point 2.5, under review).
- **jsoup in the early check of OpenHTMLtoPDF** (2026-12-18, at implementation): OpenHTMLtoPDF's own parser takes
  XHTML only, and the reference exports HTML (`<br>`, `<meta>` without end tag), so step A2 of `skeleton.md` could not
  render the owner's sample as first written. jsoup parses HTML as browsers do and hands OpenHTMLtoPDF a W3C document.
  Rejected: asking the owner to convert the sample to XHTML (A2 would then not test what the reports slice will
  render). The reports slice decides whether jsoup moves to its main code: it did, on 2026-12-19, with the PDF
  of a release note (#142), whose page is HTML too.
- **No HTML builder in `conformance`** (2026-12-18, at implementation): the synthetic tracker answers JSON only, so
  the HTML builder is a library of `app` alone. Rejected: declaring it in `conformance` as first listed (an unused
  dependency).
- **Ktor 3.6.3** (checked on Maven Central on 2026-12-17): the latest release; it depends on kotlinx-coroutines
  1.11.0, Kairos's version, and is compiled with Kotlin 2.3.21, which Kotlin 2.4.20 reads.
- **The Curl engine of Ktor 3.6.3 links libcurl 8.20.0, OpenSSL and nghttp2 statically** (read in the manifest of its
  `cinterop-libcurl` klib on 2026-12-17: `staticLibraries.linux=libcurl.a libnghttp2.a libssl.a libcrypto.a`, and
  `-lz` as the only dynamic library). So WALL-E needs no libcurl in the pipeline image: decision 0003 expected a
  dynamically linked build with a static fallback, and the library makes the fallback the default. What stays to check
  in the image is the C library (glibc, not musl), zlib, the CA bundle (the static libcurl looks for
  `/etc/ssl/certs/ca-certificates.crt`) and the proxy variables: acceptance step A1 of `skeleton.md`.
- **jpackage through `Exec` tasks** (2026-12-17). Two commands of the JDK, about forty lines of build script.
  Rejected: the Compose Desktop plugin that Kairos uses (it brings Compose into an application without Compose); a
  third-party runtime plugin (one more plugin to keep compatible with each Gradle version, for two commands).
- **A portable application image, not a single file** (2026-12-17). jpackage makes an installer or a directory, never
  one executable file; the `.tar.gz` of the directory is the closest to the reference's single executable (DSK-01),
  and runs on any Linux distribution, which a `.deb` does not. The size accepted in decision 0003 holds.
- **The example profile next to `bin`** (2026-12-22): it was only in the application's jar, for the demo, so the
  message that says to copy `profiles/example.json` named a file the archive did not have. The task copies the folder
  once jpackage is done. Rejected: jpackage's `--app-content`, which puts it in `lib/`, away from the path the message
  gives; a command that writes a first profile, one more behaviour for a copy (reopened by the owner on 2026-12-26, #295:
  a start without a profile now writes it, `skeleton.md` R24). That message now sends to the start (2026-12-27, #353);
  the user page names the file, for whoever writes a profile by hand.
- **The runtime compressed** (2026-12-18, at implementation): without `--compress zip-6`, the image weighs 108 MB, above
  the 80 MB of decision 0003; with it, 77 MB (54 MB as `.tar.gz`), measured with the JDK 21 of an Arch Linux machine.
  Rejected: dropping `java.desktop`, which `jdeps` reports for the libraries of the keyring (a class missing at run
  time would only show on that path).
- **The native libraries of JavaFX beside its jar** (2026-12-26, #303): inside the jars, as Maven Central has them, JavaFX
  copies them at the first start, 120 MB, to the data folder of each person. The archive weighs the same either way: 86 MB
  for 0.7.0, 141 MB with the window; the image, 110 MB then and 234 MB now. Rejected: leaving them in the jars.
- **Pitfall: "pure virtual method called", a defect of the launcher that jpackage writes** (cause found on
  2026-12-24, #166). An image built with the JDK 21 that Arch Linux packages prints "pure virtual method called"
  then "terminate called without an active exception" once at each start, and nothing more when it is stopped; the
  released image does not. The launcher starts a helper process that loads `lib/libapplauncher.so`, works out how to
  start the Java runtime and hands it over through a pipe. When that process exits, the library's unload function
  (`dcon`, in `LinuxLauncherLib.cpp` of the JDK) logs "unload" through a logger whose appender is already destroyed:
  the call lands on a pure virtual method and the helper is killed by SIGABRT, after the launcher has what it needs,
  which is why the application starts and its exit code is unaffected. Whether the call lands there depends on the
  compiler that built the JDK, not on the machine that runs the image: the library of Arch's JDK 21.0.13 (GCC 16)
  prints the message with the C++ library of GCC 14 and with that of GCC 16 alike, and the one of Temurin 21 (GCC
  11, its C++ runtime linked in, so that it loads none from the machine) and the one of Ubuntu's JDK 21 (GCC 13)
  print nothing with either. Releases are built with Temurin, so nothing changes in HERMES, and the start of the
  packaged application fails in the checks and in the release if a JDK brings the message to the image (R8). An
  image built on a machine whose JDK does it keeps the two lines, and leaves a crash report of 60 KB among those of the
  system at each start (2026-12-27, #348); HERMES itself, its port and its end are untouched, and a restart from a page
  does not go through the launcher (`desktop.md` R13). Rejected: a shell script in
  place of the native launchers, one more launcher to keep in step with jpackage for two lines that no release
  prints.
- **`jdk.crypto.ec` added to the runtime by hand** (2026-12-17): `jdeps` does not report it, and without it a TLS
  handshake with an elliptic-curve certificate fails at run time in the packaged application only.
- **Release by a dispatched workflow, not by a pushed tag** (2026-12-17). The issue says "a release workflow on a
  `vX.Y.Z` tag": the release is still tagged `vX.Y.Z`, but the tag is created by the last step, after the gate and the
  builds. A workflow triggered by a pushed tag runs its gate after the tag is public, and a refused release leaves a
  tag that the versions script and the portal of wip then read as a release. wip and Kairos check before tagging for the same
  reason (SKOHscripts/wip decision 0005, Pitfalls). Rejected also: two workflows as in Kairos ("tag" then "release"),
  needed there only because a tag pushed with the workflow's token starts no other workflow; one workflow does both
  here.
- **First version `0.1.0`** (2026-12-17). Nothing depends on HERMES before Phase 8, so its major carries no promise to
  another tool yet; `0.y` tells users it does not replace the reference implementation, and `1.0.0` marks the cutover,
  so that a future range of Kairos's `suite.json` starting at `>=1.0.0` means "a HERMES in daily use". Rejected:
  `1.0.0` now (wip chose it so that its majors mean breaking changes for the tools that pin it, a reason that does not
  apply to HERMES); reusing the reference implementation's internal number, which was never released.
- **BOT-07 disappears** (2026-12-17), as the inventory's note foresaw: WALL-E is a binary, not source inserted into the
  host repository, so there is no host style to fit. The inventory records it as dropped when the CI robot spec is
  written.
- **A conformance hook that fails on unreplayed fixtures, domain by domain** (2026-12-17, amended on 2026-12-18): a
  step that only says "nothing to replay" would stay green the day a domain is rewritten without replaying its
  fixtures. The fixtures of #25 are exported ahead of the rewrite, so failing on every file without a replay would
  turn the build red until Phase 5 ends: the test fails only for the domains it lists as started. Rejected: a
  workflow notice (it does not run on linuxX64, where decision 0003 wants the fixtures replayed too, and nothing
  replaces it by itself); failing on any unreplayed file (blocks #25).
- **The licence rule covers what is distributed** (2026-12-18, at implementation, to be confirmed by the owner):
  `kotlin-test` on the JVM brings JUnit 4.13.2 (EPL-1.0) and Hamcrest 1.3 into the tests, never into a release file,
  and the rule as first written refused EPL-1.0 without saying whether tests count. The curl licence is listed for the
  same reason: the static libcurl of the Curl engine, chosen above, ships in WALL-E. Rejected: `kotlin-test-testng`
  (Apache-2.0, but it changes the JVM test runner of every module); JUnit 5 (EPL-2.0, not on the list either).
- **The licences are written in a table, not read from Maven Central** (2026-12-26, #278): twenty of the libraries name
  their licence only in a parent file, and reading those files would add some fifty checksums to
  `gradle/verification-metadata.xml`, to renew at each version. One line stands for a whole family (`io.ktor:`), so a
  new version changes nothing in the table. Rejected: a licence-report plugin, as below.
- **No automatic licence check** (2026-12-17): about fifteen artefacts, each added by a reviewed pull request with its
  licence. Rejected: a licence-report plugin, one more build plugin whose Gradle 9 support must be followed. To reopen
  when the dependencies stop being reviewable by hand.
- **Two application jobs instead of one** (2026-12-17): Kotlin/Native compilation is the slowest part; in parallel,
  the JVM result arrives first. `check -x linuxX64Test` keeps any future check in the `jvm` job without listing it.
- **Pitfall: the `ldd` of a Kotlin/Native binary** lists the C library, the math library, the dynamic loader and
  zlib; a glibc older than Kotlin/Native's sysroot cannot run it, and a musl image (Alpine) cannot run it at all.
  Measured on the first build (2026-12-18): WALL-E also needs `libresolv.so.2`, `libpthread.so.0`, `libutil.so.1`,
  `libcrypt.so.1`, `librt.so.1`, `libdl.so.2` and `libgcc_s.so.1`, and weighs 12.7 MB.
- **The linker keeps only the libraries WALL-E calls** (2026-12-27, #330): `--as-needed`. `libcrypt.so.1` kept 1.0.0
  out of the images that ship only libxcrypt's `libcrypt.so.2`, such as Fedora and Arch Linux; WALL-E never calls it:
  the manifest of Kotlin's `posix` library asks the linker for it (`-lcrypt`). The option drops `libresolv.so.2` and
  `libutil.so.1` too. Rejected: asking those images to install `libxcrypt-compat`, a step for every user; changing
  `linkerKonanFlags` of the toolchain, which a new Kotlin would undo silently.
- **Release Please writes `CHANGELOG.md` and the release notes** (owner, 2026-12-24, #208). This reopens "A changelog
  file", left out of scope on 2026-12-17 until users other than the owner depend on HERMES: the owner wants one
  release routine in the suite, the one of Kairos, which SKOHscripts/wip takes too (SKOHscripts/wip#67). Rejected:
  GitHub's generated notes, which list the titles of pull requests and leave no file in the repository.
- **Release Please writes the version of the job to copy** (2026-12-27, #341): `ci-robot.md` is an `extra-files`
  entry, and its "generic" updater replaces the first version of each line between the two markers around the job,
  `x-release-please-start-version` and `x-release-please-end`. The markers are Markdown link definitions, which no
  page shows and the copied job does not hold; an HTML comment would be printed by the site. The number stands alone
  on its line: in `wall-e-1.0.0-linux-x64`, the updater reads `-linux` as part of the version and would drop it.
  Rejected: a check without the update, which would turn every release pull request red, and nobody edits that one.
- **`hermes.version` stays the one source, given to Release Please as `release-as`** (2026-12-24), as Kairos does: the
  build, `--version` and the gate read it, and `main` keeps carrying the next version (§ Business rules). Rejected:
  letting Release Please read the number from the commit types and write it in `gradle.properties`, which leaves the
  number to the types while the phases of the plan decide it here, and makes `main` carry the last release.
- **The types Kairos lists** (2026-12-24): `docs` and `ci` included, since a HERMES release ships its user pages and
  its specs. SKOHscripts/wip hides them, where they are the plan and the portal.
- **The gate takes the notes** (2026-12-24): it holds the checkout of the commit it checks, and `publish` holds none.
  The file travels as a run artefact and is not attached to the release. Rejected: `python3 wip/tools/versions.py
  notes`, which reads wip's own changelog.
- **No section for `0.1.0` and `0.1.1`** (2026-12-24): `CHANGELOG.md` starts with `0.2.0`, and their notes stay on
  their GitHub releases. Rejected: writing them by hand in Release Please's form, against R13's rule.
- **A temporary folder for the tests of each module** (2026-12-27, #365, R1): about 70 tests make a folder and none
  deletes it. One day of work had left 30,081 of them, 2.4 GB, on a machine whose `/tmp` is in memory. The folder stays
  under `/tmp`, where the many small databases of the tests are the fastest, and its name holds the path of the clone,
  so that two clones can run their tests at the same time. A run that fails leaves it, for whoever looks for the cause.
  Rejected: deleting in each test, which the next one written would forget.
- **Pitfall: a pull request opened with the workflow's own token starts no workflow.** "HERMES release PR" starts
  `checks.yml` on the branch itself, as Kairos does; the checks it runs are those a pull request gets.
- **Pitfall: `autorelease: pending`.** Release Please, which did not create the release, opens no other release pull
  request while a merged one keeps that label ("untagged, merged release PRs outstanding"): hence R14.

### Open questions

None.

### Impacts on existing specs

Applied on 2026-12-18 (#27), with the implementation.

- **`continuous-integration.md`**:
  - R2 becomes: "On every pull request and every push to `main`, the same workflow runs the application's checks,
    `build.md` R8 and R9." Its success criterion becomes the green `jvm` and `native` jobs. The 2026-12-04 decision
    about `hashFiles()` guards is replaced by a line saying they were removed when the Gradle project arrived.
  - R8 gains: "At a release, the gate of `build.md` R11 runs `python3 wip/tools/versions.py release --tool hermes`."
  - "Out of scope": the release workflow line is replaced by a pointer to `build.md`.
  - "Files covered" and "Design" add `.github/workflows/release.yml` and the two jobs.
- **`code-map.md`**: `code-map.json` gains `"strip": "com.skohscripts.hermes."` (with its dot), so that the index and
  the page name modules `core.…`, `app.…` rather than by their full package; the business rule that says
  `code-map.json` gives only the repository's URL changes with it. The `build.gradle.kts` files are cited by this
  spec, so they are not reported as "no spec".
- **`docs-site.md`**: none; the Gradle modules appear on the code map page as they are added.
- **`CLAUDE.md`**: "Checks before pushing" keeps `./gradlew check`, and "Versions of the suite" points to `build.md`
  R11 instead of "the future release workflow (#27)".
- **Decision 0003**: the four "Points to check early" are ticked with the verdicts of the acceptance steps of
  `skeleton.md`, and their consequence for the way WALL-E is linked is recorded there.
