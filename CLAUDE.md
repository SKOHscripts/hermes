# HERMES development workflow

The rules shared by the three repositories of the [wip] suite come first, from `.claude/suite.md` (a checked copy of
SKOHscripts/wip); the rules below are HERMES's own, and win where they differ.

@.claude/suite.md

## What HERMES is

HERMES is an open-source steering tool for IT products, under development, written in **Kotlin Multiplatform** (issue
#2): the application on Desktop JVM, the CI robot WALL-E on Kotlin/Native. It replaced the *reference implementation*
on 2026-12-27 (issue #28), a Python application (FastAPI, SQLAlchemy, Jinja) whose behaviour was inventoried,
specified, then rewritten here, domain by domain; its code is never copied. Commit `e2eb1be` of SKOHscripts/dotfiles,
a private repository, is the last that holds it, in `hermes/`: read it there (`git show e2eb1be:hermes/<path>`), never
on `main`. The plan is in `docs/plan/README.md` (issue #1). The tooling of `tools/` stays in Python (standard library;
`tools/traceability.py` also needs the site's pinned dependencies, as it reads the documents through the site
generator); the documentation site is built by the generator of the `wip` submodule, configured by `docs-site.json`.
Two scripts are in Node, as they drive a browser: `tools/layout_check.mjs`, which measures the pages
(`docs/spec/application-theme.md` R17), and `tools/film/film.mjs`, which makes the film (`docs/spec/film.md`). HERMES and Kairos form the suite:
[decision 0009](docs/decisions/0009-wip-suite.md).

**What it is for** (owner, 2026-12-26): HERMES makes the steering finer. It **shows what the steering person does not
see**, with the figures that prove it, and suggests what to do, on one tracker or on several. Keep it in mind for every
page, figure and spec: which insight would this data allow, how often would it be right, what would it change? Machine
learning and Monte Carlo are used wherever a replay shows that they beat a simple count, and only there. A suggestion
always says where it comes from, and never writes by itself. How:
[decision 0020](docs/decisions/0020-show-what-the-person-does-not-see.md) and `docs/spec/insights.md`.

**Everything is in English**: code, comments, docstrings, logs, specs, README, commits, PRs, issues, site. This is a
deliberate break with the French of the dotfiles version. Translate what you take from the reference implementation.

## The four steps, the HERMES way

The steps are the suite's (skill `spec`, template `.claude/skills/spec/template.md`). What is HERMES's own:

- **Approval**: every new spec is approved by the owner before code, as in the suite rules.
- **Locate code** with the code map (§ Code map), and the reference implementation at its last commit (§ What HERMES
  is) for what a spec cites of it: its behaviour is described in `docs/inventory/`, with feature IDs (`GRD-01`) that
  requirements cite in plain text.
- **User documentation** goes on the documentation site, in `docs/about/` (`docs/spec/user-pages.md`); the README
  keeps a heading, one sentence and a link per user section.

## Where specs live

- `docs/spec/`: **one spec per functional domain**, in the format of the suite, with the index in
  `docs/spec/README.md`. A spec not implemented yet says so in its status line and does not modify the other specs; it
  lists its impacts on them instead.
- `docs/decisions/`: one file per project decision, `NNNN-<slug>.md`, whose first line under the title is
  `Status: <proposed | accepted | rejected | superseded by NNNN> on YYYY-MM-DD. Issue: #<n>.` Smaller decisions stay in
  the "Decisions and pitfalls" of their spec.
- `docs/plan/`: vision, phases and usage scenarios. `docs/inventory/`: one file per domain of the reference
  implementation.
- Everything above is published at https://skohscripts.github.io/hermes/ (`docs/spec/docs-site.md`), with search, the
  decision register, the traceability matrix and the code map.

## Code map

Before browsing the code to locate a feature, run `python3 wip/tools/make_code_map.py --index <filter>` (the
generator of the suite, in the `wip` submodule: `git submodule update --init` when `wip/` is empty). The filter is a
piece of a module name or path, for example `sync` or `clients/`. The output lists modules, public declarations,
project imports and the specs that cite each one, for Python and Kotlin sources. The same source feeds the code map
page of the documentation site (`docs/spec/code-map.md`). A module marked "no spec" is a bijectivity gap, and
`python3 wip/tools/make_code_map.py --check` fails when a spec cites a file, function or test that does not exist.

## Tests and how they cite their requirement

- Kotlin tests live in each module's test source sets (`commonTest` first); each test's KDoc starts with the
  requirement it proves (`/** sync R3: … */`), and specs cite them as `<Domain>Test.kt::<testName>`.
- The Python tests of `tools/` are `tools/test_*.py`; each docstring starts with the requirement
  (`"""docs-site R3: …"""`), and specs cite them as `tools/test_<x>.py::<X>Test.test_<y>`.
- A test that runs an acceptance step of a spec, `**A<n>.**`, cites it the same way (`/** skeleton A2: … */`), and the
  step names the test. `python3 tools/traceability.py check` fails when a test cites nothing, or cites a requirement
  that does not name it (`docs/spec/traceability.md`).

## Repository skills (`.claude/skills/`)

- **Shared by the suite**, copies of the `wip` submodule checked in CI, never edited here (refresh with
  `python3 wip/tools/sync_claude.py --into .` when the pin moves): `spec`, `commit`, `monte-carlo`. The PR template and
  the issue forms of `.github/` follow the same rule.
- **HERMES simulations** (for `monte-carlo`): the forecasting spec is `docs/spec/forecast.md`, written with the
  forecasting domain. The reference implementation is `hermes/app/gitlab_queries.py` at its last commit
  (`weekly_throughput_samples`, `monte_carlo_forecast`: 10,000 trials and a 26-week window by default, in
  `hermes/app/config.py`); its percentile rank, `results[int(n × p)]`, differs from nearest rank, a divergence to
  settle in the forecast spec with the parity fixtures (#25). Kairos solves the same problems (`kmp/core/.../team/forecast/`,
  `docs/spec/equipe-simulation.md` there): read it before designing, and record what is reused (#29). Budget to start
  from: 10,000 trials × 500 items < 1 s on the JVM; on the server, run on `Dispatchers.Default`, cancelled with the page.
  Display: the suite theme (`docs/spec/application-theme.md`), figures in the monospace of the tokens.

## Commits

- **Scopes**: `spec`, `decisions`, `plan`, `inventory`, `codemap`, `site`, `pages`, `readme`, `workflow`, `ci`,
  `build`, `app`, `forecast`, `license`, `claude`, `templates`, `labels`, and the domain names as they come
  (`sync`, `queues`…).
- Specs, inventory and site pages ship in the same commit as the code they describe.
- **The subject is the changelog's line**: Release Please writes `CHANGELOG.md` from the commit subjects, in a release
  pull request (`docs/spec/build.md` R12). Say what is added, fixed or removed for whoever uses HERMES; the type
  chooses the section (`feat`, `fix`, `perf`, `revert`, `refactor`, `docs`, `build`, `ci`, `deps` listed; `chore`,
  `test`, `style` not listed).
- `.claude/settings.json` turns off the AI attribution that Claude Code adds to commits, as the `commit` skill asks.

## Checks before pushing

```bash
git submodule update --init   # once: the generators and the shared files come from wip/
pip install --require-hashes -r wip/tools/requirements-site.txt   # once, in a virtual environment
python3 -m unittest discover -s tools -p 'test_*.py'
python3 wip/tools/make_code_map.py --check
python3 tools/traceability.py check   # inventory feature -> requirement -> test, both ways, domain by domain
python3 wip/tools/make_site.py --check   # broken links, unknown requirements or features, bad decision files
python3 wip/tools/sync_claude.py --check --into .   # the shared skills, suite rules and templates match wip
python3 wip/tools/versions.py suite --tool hermes   # suite.json: the Kairos versions HERMES works with
./gradlew check   # every module on every target (docs/spec/build.md R1)
```

Preview the site: `python3 wip/tools/make_site.py --out _site && python3 -m http.server -d _site`.

CI runs the same commands on every PR (`docs/spec/continuous-integration.md`).

## Planning

- Milestones are the phases of `docs/plan/README.md`, in the order of the work. Every open issue has one; there is no
  "Backlog": what will not be done is closed, with its reason in the issue. The `domain: …` and `inventory` labels are
  local; the common families come from SKOHscripts/wip and are applied every week by "HERMES labels"
  (`.github/workflows/labels.yml`).

## Releases

`main` carries the next version to release, in `hermes.version` of `gradle.properties` and, to the same number, in
`release-as` of `release-please-config.json` (a test compares them). A release takes two steps (`docs/spec/build.md`
R10 to R14): merge the pull request "chore(release): HERMES X.Y.Z" that "HERMES release PR" keeps open, once its title
names the version of `main`; then start "HERMES release" from the Actions tab with that version. Never edit that pull
request, `CHANGELOG.md`, `version.txt` or `.release-please-manifest.json` by hand. After a release, a pull request
raises the two numbers.

## Versions of the suite

`suite.json` declares the Kairos versions HERMES works with (`*`: no dependency yet), and the release workflow refuses
a release whose `wip` pin is not the latest wip release of its major (decision 0005 of SKOHscripts/wip,
`docs/spec/build.md` R11, `docs/spec/continuous-integration.md` R8).

## Pull requests

Open the pull request as a draft, close its issue with `Closes #<n>`, and merge once the checks are green. Its
description fills every section of `.github/pull_request_template.md`, the suite's template.
