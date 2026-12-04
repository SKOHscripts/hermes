# Rewrite in Kotlin Multiplatform instead of migrating the Python code

Status: accepted on 2026-12-03. Issue: #2.

## Context

The first foundations of this repository assumed that the Python code of the reference implementation would move here
module by module: `CLAUDE.md` said so, the continuous integration ran `pytest` when a `pyproject.toml` existed, the code
map read Python sources only, and the `hermes-monte-carlo` skill described "pure, reproducible Python". This decision
reopened that choice explicitly, as `CLAUDE.md` requires.

## Decision

Rewrite HERMES in **Kotlin Multiplatform**:

- the application on **Desktop JVM**;
- the CI robot (WALL-E) on **Kotlin/Native (linuxX64)**, so it runs as a single binary with no interpreter in the
  pipeline image.

The Python implementation stays in the dotfiles repository as the reference until cutover. It is never copied here.

## Why

- **A clean start.** The rewrite goes through inventory, then spec, then code, instead of carrying the current
  structure over. For example, the reference `app/main.py` alone holds about 3,000 lines of routes and helpers.
- **One codebase for the application and WALL-E.** Today WALL-E embeds code extracted from the Python sources at
  generation time. With Kotlin Multiplatform, the dependency engine is a `commonMain` module compiled to both targets,
  so both run the same code.
- **A typed neutral model**, the basis of genericity ([glossary](0004-domain-glossary.md),
  [provider capabilities](0005-provider-capabilities.md)).

## Consequences

Reported on 2026-12-04 in commits 71ed3b6, b7b515f, 9b8a2d8, 7c2356d and dc8c938:

- `CLAUDE.md`: the workflow is unchanged; the code "is rewritten here"; the test command is Gradle.
- `continuous-integration.md`: R2 is a Gradle job (`./gradlew check`, which runs every target's tests).
- `code-map.md`: Kotlin sources and `.kt` citations, deferred to the documentation site (`docs-site.md` R14).
- The `hermes-monte-carlo` skill is rewritten for Kotlin: `kotlin.random.Random(seed)` is deterministic and identical
  on every target, floating-point summation order still matters, and `hashCode()` must not derive seeds.
- A test cites its requirement in its **KDoc** (`/** sync R3: … */`) rather than in its name, because function names
  with spaces are not supported on every Kotlin target.
