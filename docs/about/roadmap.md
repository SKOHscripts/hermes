# Roadmap

HERMES is rebuilt in phases. Each phase is a milestone on GitHub. The new HERMES replaced the Python version on
2026-12-27, and can be [used](use.md) every day; version 1.0.0 ends the cutover.

## The phases in plain words

- **0. Framing**: the big choices (language, interface, stack, vocabulary) are made and recorded.
- **1. Inventory**: every feature of the reference implementation is listed, with how often it is used.
- **2. Parity oracle**: the reference implementation exports test data, so the new HERMES can prove it behaves the
  same.
- **3. Specifications**: each domain is specified, and CI checks that every feature, requirement and test match.
- **4. Walking skeleton**: the first build you can run: it reads issues from a tracker and shows them, and WALL-E runs
  in CI.
- **5. Vertical slices**: the domains arrive one at a time, each one tested against the reference.
- **6. Cutover**: the new HERMES replaces the reference implementation in daily use.
- **7. Second provider**: a second tracker, GitHub Issues, works without changing the core: HERMES steers the three
  repositories of the [wip] suite, its own included, proving it is generic.
- **8. Kairos integration and ML forecasting**: HERMES and Kairos work together, and machine-learning forecasts join
  the statistical ones where they do better.

## Where the work stands

The status of each phase, from the [plan](../plan/README.md#phases):

<!-- phases -->

The issues of each phase, their order and the progress across the [wip] suite are on the
[[wip] progress page](https://skohscripts.github.io/wip/progress/).
