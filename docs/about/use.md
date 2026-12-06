# Using HERMES

## Today

There is nothing to install yet: HERMES is being specified and rebuilt (see the [roadmap](roadmap.md)). What you can
use today is this site, which shows the work as it happens.

## Follow the work

- The [plan](../plan/README.md) gives the phases, their deliverables and their exit criteria.
- The [inventory](../inventory/guards.md) lists every feature the new HERMES must keep, domain by domain.
- The [specifications](../spec/README.md) say what each part does, before it is built.
- The [decisions](../decisions/0001-kotlin-multiplatform-rewrite.md) record each choice and the options it set aside.
- [Issues](https://github.com/SKOHscripts/hermes/issues) on GitHub are where questions and ideas go.

## The first usable version

The walking skeleton (phase 4) is the first version you can run: a desktop application that connects to a delivery
tracker, reads its issues and shows them, and the CI robot WALL-E running in the tracker's pipeline. Each following
slice adds a domain from [what HERMES does](index.md): backlog, dependencies, queues, forecasts and the rest. A user
guide will come with that version.
