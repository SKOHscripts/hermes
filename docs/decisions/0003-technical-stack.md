# Technical stack and module layout

Status: accepted on 2026-12-09. Issue: #4.

Depends on [0001](0001-kotlin-multiplatform-rewrite.md) and [0002](0002-ui-architecture.md).

## Alignment with Kairos

Kairos pins these versions in its version catalogue. HERMES uses the same ones to start with, so that a shared
library stays cheap ([0007](0007-kairos-integration.md), [0008](0008-ml-forecasting.md)): Kotlin 2.4.20,
kotlinx-coroutines 1.11.0, kotlinx-datetime 0.8.0, kotlinx-serialization 1.11.0, SQLDelight 2.4.0, and Java 21
(Temurin) in CI. Versions are pinned, and every dependency must be free software published on Maven Central (a Kairos
rule, kept here).

## Constraint

WALL-E is built with Kotlin/Native. So the core (model, rules, dependency engine, guards, connectors) must not depend
on any JVM-only library.

## Modules

| Module | Source set | Content |
|---|---|---|
| `core` | commonMain | Neutral model, rules, guards, planner, dependency engine, provider interfaces |
| `providers` | commonMain | `gitlab/`, `redmine/` on Ktor client, usable by native WALL-E |
| `storage` | jvm | SQLDelight on SQLite |
| `reports` | jvm | PDF, Excel, CSV, inline-styled HTML |
| `app` | jvm | Server, pages, roles, sharing, settings, desktop launcher |
| `wall-e` | linuxX64 | Native CI robot |
| `conformance` | common | Golden fixtures and the harness that replays them |

## Libraries

| Need | Choice | Note |
|---|---|---|
| HTTP | Ktor client | CIO engine on the JVM. Curl engine on native, which needs `libcurl` and CA certificates in the CI image. |
| JSON | kotlinx.serialization | |
| Dates | kotlinx-datetime | Working days and holidays live in `core` |
| Database | SQLDelight + SQLite | Migrations are versioned |
| PDF | OpenHTMLtoPDF | Closest to the HTML and CSS rendering of the reference implementation |
| Excel | Apache POI | |
| Keyring | java-keyring | GNOME Keyring and KWallet through Secret Service |
| Server and templates | Ktor server + kotlinx.html | Option A of [0002](0002-ui-architecture.md) |
| Tests | kotlin.test + Kotest property tests | Conformance fixtures are replayed in `commonTest` |

## Owner's inputs

Answered on 2026-12-09:

- [x] Modules and libraries above: accepted as they are.
- [x] Desktop targets: Linux only, as today. Windows and macOS are not built until a user needs them.
- [x] jpackage bundles a Java runtime, about 50 to 80 MB per installer: accepted.
- [x] Work network (can Gradle reach Maven Central directly, or only through a company mirror or proxy?): not known
  yet. It becomes a check of the walking skeleton (#27), below.
- [x] CI image where WALL-E will run (base image, `libcurl`, company CA certificates, proxy variables): not known yet.
  It becomes a check of the walking skeleton (#27), below; it decides between a dynamically and a statically linked
  WALL-E.

## Points to check early (Phase 4)

- [ ] Native WALL-E inside the target CI image: `libcurl` present or a statically linked build, system CA bundle,
  proxy variables honoured. Until the image is known, WALL-E is built against `libcurl` (the Curl engine of Ktor), and
  a statically linked build is the fallback. Built on 2026-12-18 (#27): the Curl engine of Ktor 3.6.3 links libcurl
  and OpenSSL statically, so the fallback is the default; the binary still needs glibc, zlib and `libcrypt.so.1`
  ([`build.md`](../spec/build.md) § Decisions). Verdict in the image pending: acceptance step A1 of
  [`skeleton.md`](../spec/skeleton.md). Since [decision 0016](0016-pipeline-script-may-stay.md), the cutover does not
  wait for it: the first pipeline that runs the binary gives the verdict. Verdict in public images, 2026-12-27 (#330,
  [`continuous-integration.md`](../spec/continuous-integration.md) R10): the binary no longer needs `libcrypt.so.1`,
  it starts in Debian, Ubuntu, Fedora and Arch Linux images, not in Alpine, and verifies a public server's certificate
  against the image's bundle, once `ca-certificates` is installed where an image has none. Proxy and authority,
  2026-12-29 (#341, R11 there): in the image of the job, WALL-E goes by a test proxy and trusts a test authority given in
  `SSL_CERT_FILE`, and refuses it without. Still unproven: a company pipeline, its proxy and its company authority.
- [x] ~~The Gradle build on a work machine: Maven Central reached directly, or through a mirror or proxy set in the
  user's Gradle settings, never in the repository.~~ Replaced: the owner withdrew this check on 2026-12-27, as HERMES
  is installed from the archive of its release ([`skeleton.md`](../spec/skeleton.md), acceptance step A3).
- [x] OpenHTMLtoPDF renders the current release-note PDF with embedded `data:` images. A synthetic page with a `data:`
  PNG renders on 2026-12-18 (#27, `PdfEarlyCheckTest.kt`). The owner has compared a real release note with the
  reference's PDF (acceptance step A2, verdict in #28).
- [x] Same Kotlin version and same base libraries as Kairos. Checked on 2026-12-18 (#27, acceptance step A5) against
  Kairos `main` at `fbc9a48`: Kotlin 2.4.20, kotlinx-coroutines 1.11.0, kotlinx-serialization 1.11.0, Gradle 9.8.0
  and Java 21 are equal.

## Decision

The owner's decision of 2026-12-09: the modules and libraries above, the Kotlin version and base libraries of Kairos,
and a Linux-only desktop packaged with jpackage. The two points the owner could not answer yet (work network, CI
image) do not change the stack: they are checked early in the walking skeleton (#27), and only the way WALL-E is linked
may follow from them. Each choice is recorded in the relevant spec when its code arrives.
