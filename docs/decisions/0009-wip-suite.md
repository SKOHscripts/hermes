# HERMES joins the [wip] suite with Kairos

Status: accepted on 2026-12-04. Issue: #32.

## Context

HERMES and Kairos work together, each usable alone ([0007](0007-kairos-integration.md)). They also share needs beyond
the exchange formats: forecasting and machine learning ([0008](0008-ml-forecasting.md)), public holidays and working
days, design, documentation tooling. Both are, or will be, Kotlin Multiplatform applications
([0001](0001-kotlin-multiplatform-rewrite.md)).

The two tools now form a suite, **[wip]** (*work in progress*), with a common repository,
[SKOHscripts/wip](https://github.com/SKOHscripts/wip). The suite itself is founded in
[wip decision 0001](https://github.com/SKOHscripts/wip/blob/main/docs/decisions/0001-suite-and-common-repository.md),
which is authoritative. This file records what it changes for HERMES.

## Decision

1. **The HERMES site stays where it is**, at `skohscripts.github.io/hermes/`, built and deployed by this repository.
   The [wip] portal, at `skohscripts.github.io/wip/`, links both tools. Later, the HERMES site carries the suite bar
   and takes part in the search across the suite.
2. **Code shared with Kairos lives in `SKOHscripts/wip`**, and moves there when Kairos needs it, not before:
   - the exchange contract, pack and report formats ([0007](0007-kairos-integration.md), option C);
   - shared forecasting and machine-learning code ([0008](0008-ml-forecasting.md));
   - public holidays and working days;
   - design tokens and the suite theme;
   - the documentation-site generator, `tools/make_site.py`, once Kairos adopts it.
3. **How HERMES uses it**: Kotlin code as a Git submodule pinned to a commit, built as a Gradle included build; site
   assets as a copy at a pinned version, with a CI check that reports a copy behind. Nothing is loaded from another
   site at run time.
4. **HERMES stays usable alone.** The common code is a build dependency, never a service needed at run time.

## Changes to earlier decisions

- [0007](0007-kairos-integration.md), principle 2, "a versioned contract, not shared internals": still holds. Neither
  tool reads the other's data or internals. What changes is that shared library code now has a home, the common
  repository, starting with the contract module of option C.
- [0008](0008-ml-forecasting.md), shared code with Kairos: the analysis still comes before implementation; what it
  decides to share goes to the common repository.

## Deferred

- The suite theme, which may replace the HERMES charter: tracked in
  [wip#1](https://github.com/SKOHscripts/wip/issues/1).
- The suite bar and the search across the suite on the HERMES site: specified with the portal.
