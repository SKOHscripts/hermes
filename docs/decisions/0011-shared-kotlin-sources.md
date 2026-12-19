# HERMES compiles the shared Kotlin sources of wip itself

Status: accepted on 2026-12-19. Issue: #38.

## Context

Decision [0009](0009-wip-suite.md), point 3, has HERMES build the shared Kotlin code of the suite "as a Gradle
included build" of its `wip` submodule. The first shared module, the public holidays and working days, is built by
wip for Kairos too, so its build file applies the Android Gradle plugin. Including that build in HERMES was tried
(#103): the build stops at the dependency verification (`docs/spec/build.md` R4), because that plugin and what it
brings are not recorded, and HERMES has no Android target.

Three ways were open: record the Android plugin and its dependencies in HERMES's verification file and install the
Android platform in its Gradle jobs, at each version; give the shared module a build without the Android target
when HERMES includes it, which a Gradle `plugins` block does not allow without resolving the plugin; publish the
module as an artefact, which decision 0009 excludes.

## Decision

Taken under the owner's delegation of 2026-12-19 for Phase 5, and put to them in the question register.

1. **HERMES compiles the sources of a shared Kotlin module with its own build**: `core` adds the module's
   `commonMain` folder of the `wip` submodule to its own sources. The module's build file is not used.
2. **The pin is unchanged**: the code is the submodule's, at the commit HERMES pins; nothing is copied into the
   repository.
3. **The library versions a shared module needs are HERMES's**, in its catalog, at the values of wip's catalog.
4. **wip stays the place where the module is tested**: its own tests run in wip's CI, on wip's targets. HERMES
   replays its conformance fixtures on the code it compiled.

## Changes to earlier decisions

- [0009](0009-wip-suite.md), point 3: "built as a Gradle included build" becomes "compiled by HERMES's build from
  the submodule's sources". The rest of the point holds.

## Consequences

- A build without the submodule fails at configuration, with the command that fills it.
- A shared module that gains a source set other than `commonMain`, or a library, needs a line in `core`'s build.
- The automatic check that the shared catalog keys are equal (`docs/spec/build.md` § Out of scope) is still to do.

## Deferred

- Going back to an included build, if wip gives its modules a build that HERMES can include without the Android
  plugin: the Kotlin code that calls the module would not change.
