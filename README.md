# HERMES

<img align="right" src="assets/logo.svg" width="140" alt="HERMES logo">

[![CI](https://img.shields.io/github/actions/workflow/status/SKOHscripts/hermes/checks.yml?label=CI&branch=main&logo=githubactions&logoColor=white)](https://github.com/SKOHscripts/hermes/actions/workflows/checks.yml)
[![Release](https://img.shields.io/github/v/release/SKOHscripts/hermes?label=release&logo=github&logoColor=white)](https://github.com/SKOHscripts/hermes/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/SKOHscripts/hermes/total?label=downloads)](https://github.com/SKOHscripts/hermes/releases)
[![Commit activity](https://img.shields.io/github/commit-activity/m/SKOHscripts/hermes?label=commits)](https://github.com/SKOHscripts/hermes/commits/main)
[![License: AGPL-3.0-or-later](https://img.shields.io/github/license/SKOHscripts/hermes?label=license)](LICENSE)

[![data: on your machine · encryption](https://img.shields.io/badge/data-on%20your%20machine%20%C2%B7%20encryption-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/use/#encrypt-your-data)
[![trackers: GitLab · GitHub · Redmine](https://img.shields.io/badge/trackers-GitLab%20%C2%B7%20GitHub%20%C2%B7%20Redmine-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/use/#steer-several-trackers)
[![writes: never deletes · says why](https://img.shields.io/badge/writes-never%20deletes%20%C2%B7%20says%20why-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/#features-by-domain)
[![suggestions: with their figures · you decide](https://img.shields.io/badge/suggestions-with%20their%20figures%20%C2%B7%20you%20decide-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/features/#what-hermes-sees)
[![forecasts: Monte Carlo](https://img.shields.io/badge/forecasts-Monte%20Carlo-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/features/#releases)
[![machine learning: on your machine](https://img.shields.io/badge/machine%20learning-on%20your%20machine-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/features/#learning)
[![platform: Linux x86-64](https://img.shields.io/badge/platform-Linux%20x86--64-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/use/#install)
[![pages: EN · FR](https://img.shields.io/badge/pages-EN%20%C2%B7%20FR-1E7E86?labelColor=3F4D5F)](https://skohscripts.github.io/hermes/about/features/#settings-of-the-profile)
[![Kotlin: Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-1E7E86?labelColor=3F4D5F&logo=kotlin&logoColor=white)](#development)
[![specs: first, kept in sync](https://img.shields.io/badge/specs-first%2C%20kept%20in%20sync-1E7E86?labelColor=3F4D5F)](docs/spec/README.md)

**Your trackers list the work. HERMES helps you steer it.** It answers the questions that a team lead or a product owner
asks every week: what comes next, what is blocked, will this version be on time? HERMES reads your trackers and keeps
them consistent, puts the work in order and says why, and forecasts each release with Monte Carlo and **machine
learning, trained on your past releases**. It also shows what nobody asked about, with the figures, and suggests what
to do. It never deletes anything in your trackers, every change it writes says why, and what it keeps stays on your
machine.

**Linux, on x86-64 machines.** One archive holds everything, and no administrator right is needed:
[install HERMES](https://skohscripts.github.io/hermes/about/use/#install). Then `hermes --demo` opens City
Library, a full invented project, with nothing to configure.

[![HERMES in 75 seconds: watch the film](docs/about/film-play.jpg)](https://skohscripts.github.io/hermes/about/)

> [!WARNING]
> **Under active development.** HERMES was rebuilt here, specification first, from a tool used in production
> elsewhere, which it replaced on 2026-12-27.

HERMES is part of [[wip]](https://github.com/SKOHscripts/wip), a suite with
[Kairos](https://github.com/SKOHscripts/Kairos), which plans each person's day. Each tool works on its own.

## What HERMES does

What HERMES is for, and its features, domain by domain: [What HERMES does](https://skohscripts.github.io/hermes/about/).

## Story

Where HERMES comes from and why it was rebuilt in the open: [Story](https://skohscripts.github.io/hermes/about/story/).

## Machine learning, trained on your past releases

What HERMES learns from your history once you turn it on, always on your machine, and how to see it or forget it:
[Learning](https://skohscripts.github.io/hermes/about/features/#learning).

## Install

One archive, the first start and the updates: [Install](https://skohscripts.github.io/hermes/about/use/#install).

## Features

Everything HERMES can do, page by page, with what each feature needs: [Features](https://skohscripts.github.io/hermes/about/features/).

## Using HERMES

What each page does, several trackers, the robot WALL-E, a company network: [Using HERMES](https://skohscripts.github.io/hermes/about/use/).

## Roadmap

The phases of the rebuild and where the work stands: [Roadmap](https://skohscripts.github.io/hermes/about/roadmap/).

## Development

HERMES is written in **Kotlin Multiplatform**: the application on the JVM, the robot WALL-E on Kotlin/Native. The build
needs a JDK 21, on Linux x86-64.

```bash
git submodule update --init                       # once: the shared modules and the theme of the [wip] suite
./gradlew check                                   # every module, every test
./gradlew :app:packageAppImage                    # the application, in app/build/jpackage/hermes/
./gradlew :wall-e:linkReleaseExecutableLinuxX64   # the robot WALL-E
```

- [Documentation site](https://skohscripts.github.io/hermes/): the plan, the decisions, the feature inventory, the
  specifications, the traceability matrix and the code map, with search, regenerated on every change.
- [Specifications](docs/spec/README.md): every behaviour is specified before it is coded, and specs stay in step with
  the code.
- [Code map](https://skohscripts.github.io/hermes/code/): how the code is organised.
- [Contribution rules](CLAUDE.md).

## License

Copyright (C) 2026 Corentin Michel.
HERMES is free software, released under the [GNU Affero General Public License v3.0 or later](LICENSE).
