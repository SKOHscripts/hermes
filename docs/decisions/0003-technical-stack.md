# Technical stack and module layout

Status: proposed on 2026-12-03. Issue: #4.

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

## Proposed modules

| Module | Source set | Content |
|---|---|---|
| `core` | commonMain | Neutral model, rules, guards, planner, dependency engine, provider interfaces |
| `providers` | commonMain | `gitlab/`, `redmine/` on Ktor client, usable by native WALL-E |
| `storage` | jvm | SQLDelight on SQLite |
| `reports` | jvm | PDF, Excel, CSV, inline-styled HTML |
| `app` | jvm | Server, pages, roles, sharing, settings, desktop launcher |
| `wall-e` | linuxX64 | Native CI robot |
| `conformance` | common | Golden fixtures and the harness that replays them |

## Proposed libraries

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

## Inputs needed from the owner

- [ ] Modules and libraries above: validate them, or name what to change.
- [ ] Work network: can Gradle reach Maven Central directly, or only through a company mirror or proxy? This decides
  whether the project builds on a work machine.
- [ ] CI image where WALL-E will run: base image, whether `libcurl` is present, company CA certificates, proxy
  variables. This decides between a dynamically and a statically linked binary.
- [ ] Desktop targets: Linux only, as today, or also Windows and macOS?
- [ ] jpackage bundles a Java runtime, about 50 to 80 MB per installer: is that acceptable?

## Points to check early (Phase 4)

- [ ] Native WALL-E inside the target CI image: `libcurl` present or a statically linked build, system CA bundle,
  proxy variables honoured.
- [ ] OpenHTMLtoPDF renders the current release-note PDF with embedded `data:` images.
- [ ] Same Kotlin version and same base libraries as Kairos.

## Decision

To be taken once the inputs above are given. Each choice is then recorded in the relevant spec.
