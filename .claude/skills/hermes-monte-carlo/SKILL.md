---
name: hermes-monte-carlo
description: Method to write, test and display the probabilistic simulations of HERMES (Monte Carlo delivery forecasts from weekly throughput or effort, percentiles, probability of meeting a date, what-if scenarios) in pure, reproducible Kotlin Multiplatform code. Use for any forecasting code, its statistical tests, its performance, or any other random computation added to HERMES.
---

# Monte Carlo simulations in HERMES

Spec: the forecasting spec (`docs/spec/forecast.md`, written with the forecasting domain; follow the `hermes-spec`
skill). The reference implementation lives in the dotfiles repository, in `hermes/app/gitlab_queries.py`:
`weekly_throughput_samples`, `monte_carlo_forecast` (10,000 trials and a 26-week window by default, in
`hermes/app/config.py`). Kairos solves the same problems in Kotlin (`kmp/core/.../team/forecast/`,
`docs/spec/equipe-simulation.md`): read it before designing, and record what is reused or not (issue #29).

## Non-negotiable principles

1. **Pure functions in `commonMain`.** The simulation never reads the clock, the database, the network or the
   settings. It receives samples, the remaining work, the trial count, the seed and "today". The caller picks the
   seed, passes it in, and **shows it** next to the result. Being in `commonMain`, it runs on the JVM and on native.
2. **Reproducible to the bit, on every target.** Use one `kotlin.random.Random(seed)` instance passed along: its
   algorithm is the same on the JVM and on native. Never use `Random.Default`, `java.util.Random`, `Math.random()` or
   `SecureRandom`.
3. **No hidden order.** Never derive a seed or an order from `hashCode()`. Never let the iteration order of a
   `HashMap` or `HashSet` reach an output: use sorted collections or sort before producing output. Sum floating-point
   values in a fixed order.
4. **Common random numbers.** For a what-if scenario to be comparable with reality, trial `i`, and each item or week
   inside it, gets its own generator **derived from a stable identity** (seed, `i`, item ID), never from processing
   order. Derive it with SplitMix64 applied to those values, written in `commonMain` (no platform hash). Then reality
   and scenarios see the same random draws.
5. **One scheduling engine.** A simulation that needs an order replays the existing deterministic planner (queues,
   dependency engine) with drawn values. Never write a second scheduler "for the simulation". With no randomness, the
   simulation must equal the deterministic plan exactly.
6. **Honesty.** Every output carries the trial count, the seed, the data source ("history of n weeks" or "default
   assumption"), and "unreliable" below the minimum sample size. Never give a single date: give P50 · P85 (· P95).
   P85 is the cautious commitment.

## Statistics

- **Throughput model**: sample past weeks with replacement, **zero weeks included** (they are real variability), and
  accumulate them until the remaining work is covered.
- **Percentiles**: nearest rank. The value is the `ceil(p × n)`-th of the sorted results, with the rank clamped to
  [1, n]. Never interpolate between dates.
- **Divergence of the reference implementation, to settle in the forecast spec**: `monte_carlo_forecast` takes
  `results[int(n × p)]`, one rank above nearest rank when `n × p` is an integer. Record the choice in "Decisions and
  pitfalls". The parity fixtures (#25) show which one the rewrite reproduces; don't change it silently, because
  displayed forecasts would move.
- **Parity with different generators**: the Python and Kotlin generators differ, so the same seed gives different
  draws. Parity fixtures compare percentiles within a tolerance justified by their standard error, never draw by draw.
- **Guards**: an all-zero history is "beyond horizon", not an infinite loop. Bound every trial, for example at
  520 weeks (10 years), and report how many trials hit the bound.
- **Incremental aggregation**: when trials run in chunks, the result must not depend on the chunking.

## Tests to write (kotlin.test in `commonTest`)

Fixed seed everywhere. No test may depend on luck.

- **Reproducibility**: same input and same seed give equal results (`assertEquals` on the whole structure). One chunk
  and twenty chunks give equal results. The same test runs on the JVM and on linuxX64 and gives the same output.
- **Exact degenerate cases**: a constant throughput of 5 per week with 20 items gives exactly 4 weeks at every
  percentile. With no randomness, the result equals the deterministic plan. Zero remaining work gives 0.
- **Convergence** against a known law: for a single draw from a known distribution with 20,000 trials, P50 and P85
  land within a tolerance of the analytic values. **Justify the tolerance in a comment**, with the standard error of
  the empirical quantile, √(p(1−p)/n) / f(xₚ), times 4.
- **Properties with common random numbers**: more remaining work never brings an end date earlier, a lower
  throughput never brings it earlier, and a scenario that changes nothing gives the same result as reality.
- **Poor data**: an empty history gives the default law and "unreliable". All-zero throughput gives "beyond horizon"
  within the bound, with no hang.
- **KDoc**: each test's KDoc starts with the requirement it proves (`/** forecast R3: … */`).

## Performance and execution

- Budget: write one in the spec, for example 10,000 trials × 500 items < 1 s on the JVM. **Measure before
  optimising**, in a test kept out of the default run if it is slow.
- Hot loop: primitive arrays (`IntArray`, `DoubleArray`) rather than boxed collections, no object per item per trial.
  Precompute orders, capacities and the dependency graph **once**.
- Server: a simulation is CPU-bound and must never block a request thread. Run it on `Dispatchers.Default`, cancel it
  when the page goes away, and cache it by a fingerprint of its inputs; recompute only when the data changes.

## Display

- Use the HERMES design charter (the `hermes-design` skill, still in dotfiles until migrated): figures in IBM Plex
  Mono with tabular digits. Colour states something, never decorates.
- Histogram with the value written on each bar, and percentiles as labelled lines. Provide a full text description
  for screen readers.
- Show probabilities as whole percentages. "At risk" is shown with an outline and an icon, never by hue alone.
- When the fingerprint of the data changes, mark the result "stale" (text and icon).

## Trace

Every numeric decision goes into "Decisions and pitfalls" of the forecast spec, with its justification: bound, law,
minimum sample, tolerance, chunk size, window.
