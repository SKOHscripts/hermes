# Walking skeleton

_Role: the thinnest path through every layer, before any feature: the GitLab connector reads the work items of a
project, the application lists them on a page, and native WALL-E reads the same items in dry run and prints them,
against a real tracker or against a synthetic one that tests and the demo share. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/WorkItem.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/DeliveryTracker.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/profile/Profile.kt`,
`providers/src/commonMain/kotlin/com/skohscripts/hermes/providers/gitlab/GitLabTracker.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/FakeGitLab.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/FakeGitLabServer.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/DemoData.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Token.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/WorkItemsPage.kt`,
`wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt`, `profiles/profile.schema.json`,
`profiles/example.json`, `app/src/jvmMain/resources/simplelogger.properties`. Tests: `ProfileTest.kt`, `ProfileFilesTest.kt`, `GitLabTrackerTest.kt`, `FakeGitLabTest.kt`,
`LaunchTest.kt`, `TokenTest.kt`, `WorkItemsPageTest.kt`, `DemoTest.kt`, `WallETest.kt`, `PdfEarlyCheckTest.kt`._

Status: implemented on 2026-12-18; acceptance step A5 passed on 2026-12-18, steps A1 to A4 are the owner's, before
#27 closes. Ticket: #27.

## 1. Business need

### Problem and goal

Every domain of Phase 5 crosses the same layers: a profile, a connector, the core's neutral model, a page of the
application, and native WALL-E in a pipeline. If one of these layers does not work (a native binary that cannot reach
the tracker from the pipeline image, a packaged application that cannot open a TLS connection, a profile format that
leaks the token), the first slice discovers it late and pays for it. The skeleton proves every layer once, read-only,
on the smallest useful behaviour, and runs the early checks of [decision 0003](../decisions/0003-technical-stack.md).

This spec is **transient**: its requirements move to the domain specs of Phase 5 as they are written (§ Out of
scope), and the build it relies on is durable, in [`build.md`](build.md).

### Users and roles

- **The owner** runs the application on their machine against the reference tracker (read-only), WALL-E in a pipeline
  of the work tracker, and the demo.
- **Contributors and tests** run the demo and the synthetic tracker. No role, login or permission exists yet (CFG-06
  comes with the settings slice): whoever can reach the loopback port of the application reads the page.

### Requirements

#### Reading the work items of a project

- **R1.** When HERMES or WALL-E reads the work items of a project from a GitLab delivery tracker, it gets every work
  item of the project, open and closed, each with its number, its title, its state ("open" or "closed") and its web
  address, by following the tracker's pages until the last one; two items with the same number keep the one read last.
  The list is sorted by number, ascending (PRV-01, read of work items only).
- **R2.** When page 100 still names a next page (more than 10,000 work items), or when a next page is not greater
  than the current one, the read stops with an error, rather than return a truncated list or loop. Only `X-Next-Page`
  is read: GitLab leaves out its total counts above 10,000 items.
- **R3.** Every request carries the token in the `PRIVATE-TOKEN` header and goes only to the configured API address.
  When the tracker answers with a redirection (3xx), the read stops with an error naming the target address, and the
  token is not sent to it.
- **R4.** The skeleton never writes to a tracker: the connector has no write operation, and the request layer of
  `providers` refuses any method other than GET before it reaches the network, with the error "writes are not
  available in this version" (GRD-01: nothing is ever deleted). The role write lock and the list of writable
  repositories of decision 0010 come later, at that same place.
- **R5.** When the read fails, the error is one of these, and its message never contains the token:

  | Case | Message |
  |---|---|
  | Connection refused, DNS failure, TLS failure or no answer within 20 s | "cannot reach <host>: <cause>" |
  | HTTP 401 | "the token was refused (HTTP 401)" |
  | HTTP 403 | "access to <project> is denied (HTTP 403)" |
  | HTTP 404 | "project <project> was not found (HTTP 404)" |
  | HTTP 3xx | "unexpected redirection to <location>" |
  | Any other HTTP status outside 200 | "the tracker answered HTTP <status>" |
  | A body that is not a JSON list of work items, a missing number, title, state or web address, a state other than "opened" or "closed" | "unexpected answer from the tracker: <detail>" |
  | R2 | "more than 10,000 work items: not supported by this version" or "unexpected answer from the tracker: page <n> follows page <m>" |

#### Profile

- **R6.** When the application loads a profile, it validates it and stops at the first load with every problem
  listed, one per line, as `profile <path>: <key>: <problem>`: a missing required key, a key the schema does not know
  (a `token` key among them, so no token can be written in a profile), a value of the wrong type or outside its
  bounds, or a file that is not valid JSON.
- **R7.** HERMES commits the schema of a profile, `profiles/profile.schema.json`, and an example profile with invented
  values, `profiles/example.json`; the example is valid, and the schema and the application's validation accept and
  refuse the same keys ([decision 0006](../decisions/0006-instance-configuration.md)). The reference profile is never
  committed.

#### Token

- **R8.** When the application starts, it takes the delivery tracker's token from the environment variable
  `HERMES_DELIVERY_TRACKER_TOKEN` when it is set and not empty, otherwise from the system keyring (service "HERMES",
  account "<profile name>/delivery-tracker"). When neither holds one, or the keyring cannot be read, it stops with
  "no token for the delivery tracker of profile <name>: run `hermes token set` or set HERMES_DELIVERY_TRACKER_TOKEN"
  and, for an unreadable keyring, the keyring's error (CFG-03, keyring read only).
- **R9.** When the owner runs `hermes token set [--profile PATH]`, HERMES reads one line from the standard input
  without echoing it when it is a terminal, stores it in the keyring under the account of R8, replacing any previous
  one, and prints "Token stored in the keyring for profile <name>." An empty line stores nothing and stops with
  "empty token: nothing stored" (CFG-03, keyring write only).

#### The application

- **R10.** When the owner runs `hermes [--profile PATH] [--port N]`, HERMES loads the profile (default
  `$XDG_CONFIG_HOME/hermes/profile.json`, `~/.config/hermes/profile.json` when the variable is unset), resolves the
  token (R8), listens on 127.0.0.1 only, on port N, or else on the first free port from 8000 to 8019, and prints
  "HERMES <version> is running at http://127.0.0.1:<port>/work-items (profile <name>). Press Ctrl+C to stop." It
  reads nothing from the tracker until a page asks (DSK-02, loopback and port range only).
- **R11.** When `GET /work-items` is requested, HERMES reads the work items live (R1) and answers 200 with a page
  titled "Work items · HERMES" that shows the heading "Work items", the line "<project> on <host>", the count
  ("1 work item", "<n> work items"), and a table with the columns "#", "Title" and "State": one row per work item in
  the order of R1, "#<number>" linking to its web address, the title as text (markup in a title is shown, never
  interpreted), and the state "open" or "closed". `GET /` redirects (303) to `/work-items`; any other path or method
  answers 404.
- **R12.** When the project has no work item, the page answers 200 with the heading, the project line and "No work
  items in <project>.", without a count line or a table.
- **R13.** When the read fails (R5), the page answers 502 with the heading, the project line and "The delivery tracker
  could not be read: <message of R5>." HERMES keeps running, and writes the same line on its standard error, prefixed
  with "work items: ".
- **R14.** When the owner runs `hermes --demo [--port N]`, HERMES starts the synthetic tracker (R18) on a free
  loopback port, loads the example profile with its API address replaced by the synthetic tracker's and the token
  "demo-token", then starts as in R10, and also prints "Demo tracker at <api address>, project
  example-group/example-project, token demo-token."

#### WALL-E

- **R15.** When WALL-E runs as `wall-e --dry-run [--api-url URL] [--project ID_OR_PATH]`, it takes the API address
  from `--api-url` or else `CI_API_V4_URL`, the project from `--project` or else `CI_PROJECT_ID`, and the token from
  `GITLAB_TRIAGE_TOKEN` (never from an option), reads the work items (R1), prints on the standard output the line
  "Mode: dry run, nothing is written.", one line per work item, `#<number><TAB><state><TAB><title>`, with each run of
  control characters in the title replaced by one space, then "<n> work item(s) read from <project>.", and exits 0
  (BOT-01, BOT-06: the dry-run option only).
- **R16.** WALL-E exits 2, with one line on the standard error starting with "wall-e: ", and writes nothing to a
  tracker, when:
  - it runs without `--dry-run`: "wall-e: this version only reads: run it with --dry-run. Nothing was written.";
  - the API address, the project or the token is missing: the message names the missing variables or options;
  - an option is unknown or lacks its value: the message names it, followed by the usage;
  - the read fails: the message of R5.
- **R17.** WALL-E verifies the tracker's certificate against the bundle at the path in `SSL_CERT_FILE` when that
  variable names a file, and against `/etc/ssl/certs/ca-certificates.crt` otherwise; it goes through the proxy given
  by `https_proxy` or `HTTPS_PROXY` (and `http_proxy` for an `http` address), except for the hosts of `no_proxy` or
  `NO_PROXY`. `wall-e --help` prints the usage and exits 0; `wall-e --version` is in `build.md` R5.

#### The synthetic tracker (mock connector)

- **R18.** HERMES has a synthetic GitLab tracker that answers the requests of R1 the way GitLab does
  (`GET <api>/projects/<project>/issues` with `state`, `per_page` from 1 to 100, 20 by default, `page`, and the
  headers `X-Page`, `X-Per-Page`, `X-Next-Page`, and `X-Total` and `X-Total-Pages` up to 10,000 items, left out
  above as GitLab does), only to the token it was given (401
  otherwise), with 404 for an unknown project, and 405 for any method other than GET, which it also counts as a write
  attempt. Tests use it in memory, without a socket; the demo (R14) and the native tests of WALL-E use it over HTTP on
  127.0.0.1. Tests can make it answer a given status, a malformed body, a redirection, or pages that never end
  (PRV-13, the subset the skeleton reads).
- **R19.** The synthetic tracker holds only invented data: the demo project `example-group/example-project` with 12
  work items numbered 1 to 12, 8 open and 4 closed, whose titles describe building HERMES itself; tests add their own
  generated projects. The same demo data feeds the demo, the tests of the page and the tests of WALL-E, so the
  application and WALL-E are shown to read the same items.
- **R20.** In every test of this spec, the synthetic tracker records zero write attempts.

### Business rules and data

- **Work item** (the skeleton's part of the neutral model, [decision 0004](../decisions/0004-domain-glossary.md)):
  a number, unique in its project (≥ 1); a title (any text, possibly empty); a state, open or closed (GitLab's
  "opened" and "closed"); a web address. Nothing else is read: labels, milestones, assignees, dates and descriptions
  come with the neutral model spec.
- **Reading GitLab**: `GET <api>/projects/<project, URL-encoded>/issues?state=all&order_by=created_at&sort=asc&per_page=100&page=<n>`,
  from page 1, while `X-Next-Page` is present and not empty; at most 100 pages. Oldest first, so that an item created
  during the read lands on a later page instead of shifting the pages already read. Timeout: 20 s per request,
  connection included. No retry.
- **Profile** (JSON, the keys the skeleton reads; every other key is refused):

  | Key | Type | Required | Rule |
  |---|---|---|---|
  | `$schema` | string | no | ignored; lets an editor find the schema |
  | `name` | string | yes | 1 to 64 characters, `[a-z0-9-]`, starting with a letter or a digit; names the keyring account |
  | `deliveryTracker.provider` | string | yes | `gitlab` |
  | `deliveryTracker.apiUrl` | string | yes | an absolute `http` or `https` address with a host, without query or fragment, such as `https://gitlab.example.org/api/v4`; a trailing `/` is removed |
  | `deliveryTracker.project` | string | yes | 1 to 255 characters: a numeric project ID or a path such as `group/project` |

- **Example profile**: `name` "example", `apiUrl` "https://gitlab.example.org/api/v4", `project`
  "example-group/example-project".
- **WALL-E's variables** keep the reference's names, so the pipeline needs no change at cutover: `CI_API_V4_URL` and
  `CI_PROJECT_ID`, set by GitLab CI, and `GITLAB_TRIAGE_TOKEN`, a masked variable of the project.
- **Exit codes**: 0 success; 2 usage, configuration or read error, for `hermes` and `wall-e`, as in the reference
  (`main` of its triage script).

### Errors and edge cases

- **No profile file** at the default path: `hermes` stops (exit 2) with "no profile at <path>: copy profiles/example.json
  there and edit it, or run hermes --demo".
- **All ports 8000 to 8019 busy**: exit 2, "no free port from 8000 to 8019: use --port". **`--port N` busy**: exit 2,
  "port N is in use". `--port` outside 1 to 65535: exit 2.
- **Profile valid but project unknown, token refused**: the application starts; the page shows the error of R13.
- **Keyring service absent** (no Secret Service, as in CI): R8 falls back on nothing; the environment variable is the
  way to run without a keyring.
- **A huge project**: 10,000 work items, 100 pages, are read and listed; one more is the error of R2. The page is not
  paginated.
- **Concurrent requests** to `/work-items`: each reads on its own; nothing is shared or cached.
- **Titles with control characters or markup**: shown as text on the page (R11), flattened on WALL-E's lines (R15).
- **A tracker that does not answer**: the page answers within 20 s per page read, with the error of R5.
- **`TRIAGE_DRY_RUN`** is not read by the skeleton: only `--dry-run` selects the dry run; the CI robot slice brings
  the variable back with its rules (BOT-06).

### Non-functional requirements

- **Token.** The token is never written to the standard output, the standard error, a log, a page, an error message or
  a file by HERMES; the profile cannot hold it (R6). Tests run with a recognisable token and search every output for
  it.
- **Logs.** The application logs at the WARN level and above, without the request log of the server, so no request
  header is ever logged.
- **Network.** The application listens on 127.0.0.1 only. Tests reach no host other than 127.0.0.1 (`build.md`).
- **Performance.** With the synthetic tracker on loopback, `/work-items` for the demo project answers in under 1 s,
  and WALL-E's dry run on the demo project finishes in under 2 s, process start included.
- **Accessibility.** The page is plain HTML with `lang="en"`, a `<caption>` on the table and header cells with
  `scope="col"`; no style beyond the browser's defaults and a viewport line. Its design follows the suite's theme
  later (SKOHscripts/wip#1).

### Success criteria

- R1: `GitLabTrackerTest.kt::readsAllPagesSortedByNumber`, `GitLabTrackerTest.kt::keepsTheLastOfTwoDuplicates`.
- R2: `GitLabTrackerTest.kt::stopsAfterOneHundredPages`, `GitLabTrackerTest.kt::stopsWhenNextPageGoesBack`.
- R3: `GitLabTrackerTest.kt::sendsTheTokenHeader`, `GitLabTrackerTest.kt::refusesRedirection`.
- R4: `GitLabTrackerTest.kt::refusesAnyMethodButGet`.
- R5: `GitLabTrackerTest.kt::mapsEveryErrorCase`, `GitLabTrackerTest.kt::errorsNeverContainTheToken`, and for the
  outputs that carry its messages, `WorkItemsPageTest.kt::pageNeverShowsTheToken` and
  `WallETest.kt::outputNeverShowsTheToken`.
- R6: `ProfileTest.kt::decodesAValidProfile`, `ProfileTest.kt::listsEveryProblem`,
  `ProfileTest.kt::refusesUnknownKeysAndToken`, and at start-up `LaunchTest.kt::stopsOnInvalidProfile`.
- R7: `ProfileFilesTest.kt::exampleProfileIsValid`, `ProfileFilesTest.kt::schemaMatchesValidation`.
- R8: `TokenTest.kt::environmentWinsOverKeyring`, `TokenTest.kt::stopsWithoutToken`.
- R9: `TokenTest.kt::setStoresWithoutEcho`, `TokenTest.kt::emptyLineStoresNothing`.
- R10: `LaunchTest.kt::listensOnLoopbackInPortRange`, `LaunchTest.kt::stopsOnInvalidProfile`,
  `LaunchTest.kt::refusesUnknownOptions`.
- R11: `WorkItemsPageTest.kt::listsWorkItems`, `WorkItemsPageTest.kt::escapesTitles`,
  `WorkItemsPageTest.kt::rootRedirectsAndOthersAreNotFound`.
- R12: `WorkItemsPageTest.kt::showsEmptyState`.
- R13: `WorkItemsPageTest.kt::showsErrorState`, `WorkItemsPageTest.kt::pageNeverShowsTheToken`.
- R14: `DemoTest.kt::demoServesTheDemoProjectOverHttp`.
- R15: `WallETest.kt::dryRunPrintsDemoItems`, `WallETest.kt::flattensControlCharacters`,
  `WallETest.kt::outputNeverShowsTheToken`.
- R16: `WallETest.kt::refusesToRunWithoutDryRun`, `WallETest.kt::namesMissingConfiguration`,
  `WallETest.kt::reportsReadErrors`, `WallETest.kt::outputNeverShowsTheToken`.
- R17: `WallETest.kt::readsOverHttpWithCurl`, `WallETest.kt::caBundleFollowsSslCertFile`, `WallETest.kt::helpPrintsUsage` (the Curl engine's CA
  bundle is the file of `SSL_CERT_FILE` when it names one, the default path otherwise: Ktor's CIO server serves no TLS
  on linuxX64, so a real handshake is proven by A1), and acceptance step A1.
- R18: `FakeGitLabTest.kt::paginatesLikeGitLab`, `FakeGitLabTest.kt::checksTheToken`,
  `FakeGitLabTest.kt::countsWriteAttempts`.
- R19: `DemoTest.kt::demoServesTheDemoProjectOverHttp`, `WallETest.kt::dryRunPrintsDemoItems`.
- R20: `GitLabTrackerTest.kt::readsAllPagesSortedByNumber`, `WorkItemsPageTest.kt::listsWorkItems`,
  `WallETest.kt::dryRunPrintsDemoItems`, each ending with zero write attempts.

#### Acceptance steps (early checks of decision 0003)

Each step is run once, after the implementation is merged and before #27 is closed. Only its verdict and the facts
that are not private (versions, pass or fail, which library was missing) are written in #27; logs, addresses, image
names and item titles of the work environment are never committed or posted.

- **A1. Native WALL-E in the target pipeline image.** The owner takes `wall-e-linux-x64` from a green run (the
  artefact of `build.md` R8, or the release file) into a scratch project of the work tracker, and runs one manual job
  in the image the CI robot will use, with `GITLAB_TRIAGE_TOKEN` set and the proxy variables the runners have:
  `ldd ./wall-e; ./wall-e --version; ./wall-e --dry-run`. **Pass**: `ldd` finds every library, `--version` prints the
  version, and the dry run exits 0 with a count equal to the number of issues of the project (the reference's triage
  dry run prints the same count, "<n> issue(s)"). If it fails on the certificate, the same job with `SSL_CERT_FILE`
  set to the image's bundle decides whether R17 is enough. **The owner provides**, at that time: the image, how the
  binary may reach the pipeline (copied by hand, or downloaded from GitHub if the network allows), the proxy
  variables, and the place of the company CA bundle. The verdict also ticks the native point of decision 0003 and
  records how WALL-E is linked.
- **A2. OpenHTMLtoPDF with an embedded `data:` image.** `PdfEarlyCheckTest.kt::rendersEmbeddedDataImage`, in the
  tests of `reports`, renders a synthetic release-note-like HTML page (headings, a table, a PNG in a `data:` URI) to
  PDF and checks with PDFBox that the PDF has one page or more and exactly one image of the PNG's size. Then the owner
  runs the same test locally with `HERMES_PDF_SAMPLE=<an HTML release note exported from the reference>`; the test
  writes `reports/build/pdf-sample.pdf`, which the owner compares with the reference's PDF on content (sections, order,
  images), not pixels ([plan](../plan/README.md), Risks). **Pass**: the test is green and the owner's comparison finds
  the same content.
- **A3. The Gradle build on a work machine.** The owner runs `./gradlew check` in a clone on a work machine.
  **Pass**: green. When Maven Central is reachable only through a proxy or a mirror, the setting goes into the owner's
  `~/.gradle/gradle.properties` or `~/.gradle/init.d/`, never into the repository, and #27 records which one was
  needed.
- **A4. The thin path on the real tracker.** On the owner's machine, `hermes token set` with a read-only token, then
  `hermes` on the reference profile's project (a profile holding only the keys above): the page lists the project's
  work items, and their count equals the reference implementation's for the same project. If the work network needs a
  proxy or a company CA for the application, A4 waits for the GitLab connector slice, which brings those settings
  (PRV-11); #27 says so instead of working around it.
- **A5. The versions of Kairos.** The keys of `gradle/libs.versions.toml` shared with Kairos's
  `kmp/gradle/libs.versions.toml`, the Gradle wrapper and the Java version are compared with Kairos's `main` on the day
  of the implementing pull request. **Pass**: equal, or the difference is a Kairos change of the same week, then
  followed in a pull request of its own (`build.md` § Business rules).

### Out of scope / deferred

Each part of this spec moves to the domain spec written for it in Phase 5; the requirement is then marked "(moved to
`<spec>` Rn on YYYY-MM-DD)" here, and its tests' KDoc cite the new spec. When nothing is left, this spec is marked
withdrawn in the index.

- R1 to R5 and R18 to R20: to the spec of the neutral model and the connectors (`providers.md`, with the GitLab
  connector slice): the rest of PRV-01, capabilities ([decision 0005](../decisions/0005-provider-capabilities.md)),
  cache, proxy and TLS settings (PRV-11), retries.
- R6 to R9: to the settings spec: the settings file (CFG-02), the keyring with its fallback and diagnostic (CFG-03,
  CFG-04), roles and login (CFG-06).
- R10 to R14: to the desktop spec and the specs of the pages: opening a window (DSK-03), reopening a running instance
  (DSK-02), quitting (DSK-05), the home page (CFG-12), the suite's theme.
- R15 to R17: to the spec of the CI robot: `TRIAGE_DRY_RUN` and write mode (BOT-06), the dependency engine (BOT-02),
  the reminders (BOT-04), the caps (BOT-05).
- **Capabilities**: the skeleton's connector does one thing, reading work items, which every connector must do
  (decision 0005), so it declares nothing yet; the declaration comes with the neutral model spec, which fixes the
  capability names (decision 0005, Deferred).
- **An in-memory connector with capabilities different from GitLab's**: Phase 5 ([plan](../plan/README.md)); the
  synthetic tracker of R18 is a fake tracker behind the real connector, not a second connector.
- **A guard against DNS rebinding** (checking the `Host` header of requests to the loopback server): with the
  desktop spec, which also defines the network sharing mode (DSK-07) it must allow.

## 2. Technical solution

### Design

- **`core`** (commonMain): `WorkItem(number: Long, title: String, state: WorkItemState, webUrl: String)`,
  `enum class WorkItemState { OPEN, CLOSED }`; `interface DeliveryTracker { suspend fun workItems(): List<WorkItem> }`;
  `class TrackerException(val reason: TrackerError)` with one `TrackerError` case per row of R5; `Profile`,
  `DeliveryTrackerSettings`, `PROFILE_RULES` (the profile table as data: key path, type, required, pattern, minimum
  and maximum length, allowed values) and `parseProfile(text: String): Profile`, which checks the parsed JSON against
  `PROFILE_RULES` (unknown keys refused, `$schema` allowed), collects every problem into a `ProfileException`, then
  decodes with kotlinx.serialization. `ProfileFilesTest.kt::schemaMatchesValidation` compares `PROFILE_RULES` with the
  schema's `properties`, `required`, `type`, `pattern`, `minLength`, `maxLength`, `enum` and `additionalProperties`.
- **`providers`** (commonMain): `GitLabTracker(apiUrl, project, token, client: HttpClient) : DeliveryTracker`. The
  caller passes the `HttpClient`, built on CIO by `app` and on Curl by `wall-e`, without a logging plugin; the
  connector derives its own client from it (`HttpClient.config`) with `followRedirects = false` and a 20 s request
  timeout, so no caller can forget them. Every request goes through one function, `request`, that refuses any method
  but GET (R4) and adds the `PRIVATE-TOKEN` header; the JSON body is decoded into the four fields with
  kotlinx.serialization, unknown fields ignored. This function is where the write guards will go. A body that does not
  decode gives the first line of the decoder's message as the detail of R5; an exception of the engine gives its
  message as the cause.
- **`conformance`** (commonMain): `FakeGitLab(token: String)`, a pure request handler over an in-memory state
  (projects, work items, write-attempt counter, fault switches); `FakeGitLabServer.start(fake, port = 0)` serves it with
  Ktor's CIO server on 127.0.0.1 and returns its address; `DemoData` fills the demo project (R19). Tests in memory wrap
  the handler in Ktor's `MockEngine`.
- **`app`** (jvmMain): `Main.kt` parses the command line (R9, R10, R14, `--version`) in `launch(args, env, keyring,
  out, err, readToken)`, which returns an exit code or the running server, so tests call it without a process, and
  starts the Ktor CIO server; `main` reads the token line with `System.console().readPassword` on a terminal and as a
  plain line otherwise. `Token.kt` resolves and stores the token through a `Keyring` interface (get, set), implemented
  with java-keyring (`SystemKeyring`) in the application and in memory in `TokenTest.kt`, since CI has no Secret
  Service (R8, R9); `WorkItemsPage.kt` holds the routes and renders the page with kotlinx.html (R11 to R13). `--demo`
  reads the example profile from the image's resources, copied from `profiles/example.json` at build time. SLF4J
  simple, configured at WARN in `simplelogger.properties`. A free port is found by binding a socket to it first.
- **`wall-e`** (linuxX64Main): `Main.kt` parses arguments and environment into a run, builds the Curl client (its
  `caInfo` from R17; libcurl reads the proxy variables itself), and prints. `run(args, env, out, err): Int` holds the
  logic so tests call it without a process.
- **`reports`**: no main code; the test of A2 only. It parses the HTML with jsoup before OpenHTMLtoPDF (`build.md`
  § Decisions), and its test task declares `HERMES_PDF_SAMPLE` as an input, so a new sample reruns it.

### Data model and migrations

None: nothing is stored.

### Interfaces

| Command | Effect |
|---|---|
| `hermes [--profile PATH] [--port N]` | Serves the page (R10). |
| `hermes --demo [--port N]` | Demo on the synthetic tracker (R14). |
| `hermes token set [--profile PATH]` | Stores the token (R9). |
| `hermes --version` | `HERMES <version>` (`build.md` R5). |
| `wall-e --dry-run [--api-url URL] [--project ID_OR_PATH]` | Prints the work items (R15). |
| `wall-e --help`, `wall-e --version` | Usage (R17), version (`build.md` R5). |

| Route | Answer |
|---|---|
| `GET /work-items` | 200 list or empty state, 502 error state (R11 to R13). |
| `GET /` | 303 to `/work-items`. |
| Anything else | 404. |

| Environment variable | Read by | Use |
|---|---|---|
| `HERMES_DELIVERY_TRACKER_TOKEN` | `hermes` | Token, before the keyring (R8). |
| `XDG_CONFIG_HOME` | `hermes` | Default profile path (R10). |
| `CI_API_V4_URL`, `CI_PROJECT_ID`, `GITLAB_TRIAGE_TOKEN` | `wall-e` | API address, project, token (R15). |
| `SSL_CERT_FILE`, `https_proxy`, `HTTPS_PROXY`, `http_proxy`, `no_proxy`, `NO_PROXY` | `wall-e` | Certificates and proxy (R17). |
| `HERMES_PDF_SAMPLE` | `PdfEarlyCheckTest.kt` | Local sample of A2. |

Files: `profiles/profile.schema.json` (JSON Schema 2020-12, `additionalProperties: false` at every level),
`profiles/example.json`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R5 | `GitLabTracker.kt`, `WorkItem.kt`, `DeliveryTracker.kt` | `GitLabTrackerTest.kt` |
| R6, R7 | `Profile.kt`, `profiles/profile.schema.json`, `profiles/example.json` | `ProfileTest.kt`, `ProfileFilesTest.kt`, `LaunchTest.kt` |
| R8, R9 | `Token.kt`, `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt` (`token set`) | `TokenTest.kt` |
| R10, R14 | `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Main.kt` | `LaunchTest.kt`, `DemoTest.kt` |
| R11 to R13 | `WorkItemsPage.kt` | `WorkItemsPageTest.kt` |
| R15 to R17 | `wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt` | `WallETest.kt` |
| R18 to R20 | `FakeGitLab.kt`, `FakeGitLabServer.kt`, `DemoData.kt` | `FakeGitLabTest.kt`, `DemoTest.kt`, `WallETest.kt` |

### Decisions and pitfalls

- **Two specs, one durable and one transient** (2026-12-17). HERMES has one spec per functional domain: the build
  outlives the skeleton and every slice adds to it, so it has its own spec (`build.md`); the thin path belongs to
  four domains that have no spec yet, so it stays here until each moves (§ Out of scope). Rejected: one spec for #27
  (half of it would be withdrawn within weeks, the other half would live on under a temporary name); a spec per
  domain now (it would specify those domains before their inventories are done).
- **The mock connector is a synthetic GitLab behind the real connector** (2026-12-17), not an in-memory connector.
  Only a fake at the HTTP level exercises pagination, the token header and the JSON decoding, and only one served over
  HTTP lets the native binary and the packaged application be tested end to end through their real HTTP engines.
  The same handler runs in memory for unit tests, so they open no socket. It lives in `conformance`, which holds the
  synthetic fixtures (decision 0006: they are "built from the mock server and the demo seed"). Rejected: an in-memory
  `DeliveryTracker` (it would skip the connector, and native WALL-E could not reach it); the reference's way of
  accepting any token (the skeleton must prove the header is sent). The inventory's note on PRV-13, which pictured an
  in-memory connector, is kept for Phase 5's second connector.
- **The fake answers like GitLab, not like the reference's mock**: `per_page` is bounded at 100 with 20 by default,
  as GitLab does; the reference's mock had no bound.
- **The synthetic tracker's details** (2026-12-18, at implementation): it checks a request in this order: method (405,
  counted), token (401), fault, path (404 for anything but `…/projects/<project>/issues`, then for an unknown
  project); `per_page` below 1 or not a number is 20 and above 100 is 100, `page` below 1 or not a number is 1;
  `state` `opened` or `closed` filters, any other value lists all; errors carry GitLab's `{"message": …}` body. Each
  item also carries a `labels` field, so the connector is shown to ignore unknown fields. The faults are a status, a
  body answered with 200, a redirection (302 to a given address) and pages that never end. `writeAttempts` is not
  atomic: no test writes concurrently.
- **Strict pagination bound, not silent truncation** (2026-12-17). The reference application stops after 100 pages
  without a word, and its triage script follows pages without bound. A truncated list would be a wrong answer shown
  as right; an unbounded loop hangs on a broken server. 10,000 items is above any project the reference has met.
- **Redirections not followed** (2026-12-17): the token is a custom header, which an HTTP client forwards to the new
  host; GitLab's API does not redirect in normal use, so a redirection means a wrong address. The connector sets it on its own client (2026-12-18, at implementation), rather than trusting each caller to
  configure it as first written. Rejected: a shared client factory in `providers` (one more public function for two
  callers).
- **WALL-E refuses to run without `--dry-run`** (2026-12-17). In the reference, write mode is the default when
  `TRIAGE_DRY_RUN` is absent. A skeleton that silently simulated without the option would invert that default at the
  first slice that writes; refusing keeps the meaning of "no option" for the CI robot spec.
- **WALL-E keeps the reference's variable names** (2026-12-17): existing pipeline variables and schedules keep
  working at cutover. `TRIAGE_DRY_RUN` is not read yet (§ Errors and edge cases).
- **`SSL_CERT_FILE` for WALL-E** (2026-12-17): the static libcurl of Ktor looks only at
  `/etc/ssl/certs/ca-certificates.crt` (`build.md` § Decisions), which images of the Red Hat family do not have under
  that name; `SSL_CERT_FILE` is the variable OpenSSL tools already use for that. Proxies need no code: libcurl reads
  the variables when no proxy is configured. A1 checks both.
- **The profile is JSON, validated by its Kotlin class, with a committed JSON Schema kept equal by a test**
  (2026-12-17). Decision 0006 asks that CI validate the example and the application validate every profile "against
  the same schema". The validation is `parseProfile` in `core`, common code that WALL-E will also use when it reads a
  profile; the schema file serves editors and readers, and `ProfileFilesTest.kt::schemaMatchesValidation` fails when
  their keys, types, required keys or rules differ. Rejected: a JSON Schema validator library at run time (the ones on
  Maven Central are JVM-only, so WALL-E could not use them, and they bring Jackson); YAML or TOML (one more library,
  and the reference's settings are JSON).
- **The wording of a profile's problems** (2026-12-18, at implementation): `<key>` is the dotted path of the key
  (`deliveryTracker.apiUrl`), and `$` the whole file. The problems are "required key missing", "unknown key",
  "expected a string", "expected an object", "must be from <min> to <max> characters", "must match <pattern>", "must
  be one of: <values>" and "not valid JSON: <first line of the parser's message>". Unknown keys of an object are listed
  before its rules, in the order of the file, then the rules in the order of `PROFILE_RULES`. The pattern of `apiUrl`
  is `^https?://[^/?#\s]+(/[^?#\s]*)?$`. `ProfileFilesTest.kt` reads files of the repository, so it runs on the JVM
  only (`core/src/jvmTest`); `ProfileTest.kt` runs on both targets.
- **No `schemaVersion` key yet** (2026-12-17): unknown and missing keys are refused, so a future format change is
  detected; the settings spec decides how profiles migrate (CFG-05 is replaced by an import at cutover, #28).
- **Token from the environment before the keyring** (2026-12-17): CI and headless runs have no Secret Service; the
  variable is the documented way there. `hermes token set` exists because the keyring has no other entry point until
  the settings page (CFG-10), and the account names java-keyring writes are not something to type by hand with
  `secret-tool`.
- **The writable-repository list of decision 0010 is not a key yet**: the skeleton writes nothing; the key arrives
  with the first write, with its guard at the place of R4.
- **Texts the spec left open** (2026-12-18, at implementation), all on the standard error with exit 2 unless said:
  `hermes` prints "unknown option <option>" or "option <option> needs a value" followed by its usage (the four lines
  of § Interfaces, after "usage: "), "--port must be a number from 1 to 65535", "--demo reads the example profile:
  leave out --profile", "profile <path>: cannot be read: <cause>", and "cannot store the token in the keyring:
  <cause>"; `hermes token set` prompts "Token: " on a terminal. The table's caption is "Work items of <project>". The
  demo prints its tracker line before the line of R10.
- **WALL-E's texts the spec left open** (2026-12-18, at implementation): a missing setting gives "wall-e: missing
  <list>", the list joined by ", " from "--api-url or CI_API_V4_URL", "--project or CI_PROJECT_ID" and
  "GITLAB_TRIAGE_TOKEN", an empty variable counting as missing; an option gives "wall-e: unknown option <option>" or
  "wall-e: option <option> needs a value", then the usage. The usage is "usage: wall-e --dry-run [--api-url URL]
  [--project ID_OR_PATH]", "wall-e --help | --version", and a sentence saying where the token, the address and the
  project come from. The line "Mode: dry run, nothing is written." is printed before the read, so a failed run shows
  it too. Control characters are U+0000 to U+001F and U+007F to U+009F. `SSL_CERT_FILE` "names a file" when it is a
  regular file (`stat`); a trailing `/` of the API address is removed, as in a profile.
- **The keyring's message in both cases** (2026-12-18, at implementation): java-keyring answers a missing secret and
  an unreadable keyring with the same exception, so R8 prints the message of R8 then "keyring: <the keyring's
  message>" in both cases. Rejected: telling them apart by the text of the message, which the library does not
  promise.
- **Only a web address becomes a link** (2026-12-18, at implementation): a work item's address that does not start with
  `http://` or `https://` is shown as "#<number>" without a link, so a tracker cannot put a `javascript:` link on the
  page.
- **No browser window** (2026-12-17): the skeleton prints its address; opening a window in app mode is DSK-03, with
  the desktop slice.
- **Page read live, no cache** (2026-12-17): storage is the next slice; a cache now would be specified twice.
- **CIO for the application's HTTP client** (decision 0003). Pitfall for the connector slice: CIO ignores the JVM's
  proxy system properties, so the proxy setting of PRV-11 must configure it explicitly; the JVM's trust store
  properties (`javax.net.ssl.trustStore`) do apply.

### Open questions

None.

### Impacts on existing specs

Applied on 2026-12-18 (#27), with the implementation.

- **`docs/inventory/providers.md`**: PRV-13's genericity note points to this spec's decision on the mock connector.
- **`docs/plan/README.md`**: Phase 4 gets the status "in progress" when the implementation starts, and "done" when
  #27 closes with the five acceptance steps.
- The specs that absorb this one (§ Out of scope) cite the requirement they take over.
