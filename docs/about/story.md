# Story

## A tool built for one team

HERMES began as a Python web application written to steer a team's IT products day to day: keeping requests and work
items in step, resolving dependencies, ordering the work and forecasting deliveries. It is used in production, and its
behaviour was shaped by that use, one need at a time. It is the *reference implementation* of everything on this site.

## Why rebuild it

That tool works, but it is tied to one team: its trackers, its labels, its workflow. Turning it into a configurable
steering application for any team called for clean foundations rather than generalising it in place. HERMES is
rebuilt in Kotlin Multiplatform: a desktop application, and the CI robot WALL-E as a native program
([decision 0001](../decisions/0001-kotlin-multiplatform-rewrite.md)). Its interface architecture
([decision 0002](../decisions/0002-ui-architecture.md)) and its technical stack
([decision 0003](../decisions/0003-technical-stack.md)) followed.

## How it is rebuilt

No code is copied. Each domain is inventoried, feature by feature, with stable IDs; then specified; then rewritten and
tested against fixtures exported from the reference implementation, until a shadow run on real data shows no
difference ([plan](../plan/README.md#principles)). Instance data never enters the repository: what is specific to a
team becomes configuration ([decision 0006](../decisions/0006-instance-configuration.md)).

## Joining a suite

The same author builds Kairos, which plans each person's day. The two tools work together without depending on each
other ([decision 0007](../decisions/0007-kairos-integration.md)), and share their forecasting ideas
([decision 0008](../decisions/0008-ml-forecasting.md)). In December 2026, they became the
[[wip]](https://skohscripts.github.io/wip/) suite, with a common repository for what both need
([decision 0009](../decisions/0009-wip-suite.md)).
