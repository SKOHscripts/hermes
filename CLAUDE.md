# HERMES development workflow

HERMES is an open-source steering tool for IT products, under development. It is being **rewritten in Kotlin
Multiplatform** (issue #2): the application on Desktop JVM, the CI robot WALL-E on Kotlin/Native. Until cutover, the
working application is the *reference implementation*, in the `hermes/` directory of the SKOHscripts/dotfiles
repository (Python, FastAPI, SQLAlchemy, Jinja). Its behaviour is inventoried, specified, then rewritten here, domain by
domain; its code is never copied. The plan is in `docs/plan/README.md` (issue #1). The tooling in `tools/` stays in
Python (standard library, plus the pinned dependencies of the documentation site).

**Everything is in English**: code, comments, docstrings, logs, specs, README, commits, PRs, issues. This is a
deliberate break with the French of the dotfiles version. Translate what you take from the reference implementation.

**Public repository**: never commit customer, employer or instance-specific data. That means no server names,
internal URLs, ticket contents, tokens or real exports. Examples use invented data.

**Part of the [wip] suite** with Kairos ([decision 0009](docs/decisions/0009-wip-suite.md)). The suite plan, the
labels shared by the three repositories and the common tooling live in
[SKOHscripts/wip](https://github.com/SKOHscripts/wip).

## The four steps

Every contribution follows these steps, in this order (skill `hermes-spec`):

1. **Specify first.** Before implementing, write the spec: a few lines added to an existing domain spec for a small
   change, a new domain spec for a project. Get it approved before writing code.
2. **Implement.** Write the tests named by the spec's success criteria first, then the code.
3. **Trace in the spec.** The spec stays **exhaustive and bijective** with the code. Every behaviour of the code is
   described, and nothing in the spec describes code that does not exist. Small decisions that don't deserve a document
   but must not be re-decided go to "Decisions and pitfalls". The code comment carries the local "why"; the spec is the
   consolidated registry.
4. **Document on the site if, and only if, it is user-facing.** Users read the site, not GitHub (owner's decision of
   2026-12-06, [wip decision 0002](https://github.com/SKOHscripts/wip/blob/main/docs/decisions/0002-sites-first.md)):
   what HERMES does, its story, roadmap and usage go on the documentation site first, and the README keeps only a
   heading, one sentence and a link per user section (`docs/spec/user-pages.md`). A fix, a refactor or an internal
   decision is traced in the spec only.

## Where specs live

- `docs/spec/`: **one spec per functional domain**, with the index and the template in `docs/spec/README.md`.
- `docs/decisions/`: one file per project decision, `NNNN-<slug>.md`, whose first line under the title is
  `Status: <proposed | accepted | rejected | superseded by NNNN> on YYYY-MM-DD. Issue: #<n>.` Smaller decisions stay in
  the "Decisions and pitfalls" of their spec.
- `docs/plan/`: vision, phases and usage scenarios. `docs/inventory/`: one file per domain, with the stable feature IDs
  (`GRD-01`) that requirements cite in plain text.
- Everything above is published at https://skohscripts.github.io/hermes/ (`docs/spec/docs-site.md`), with search, the
  decision register, the traceability matrix and the code map.
- Each spec has two parts, in this order. **Part 1, business need**: problem, users, numbered requirements `R1…`,
  rules, errors, non-functional requirements, success criteria naming their tests, out of scope. **Part 2, technical
  solution**: real files and functions, interfaces, traceability table, decisions and pitfalls.
- A spec that is not implemented yet says so in its status line and does not modify the other specs; it lists its
  impacts on them instead.

## Code map

Before browsing the code to locate a feature, run `python3 wip/tools/make_code_map.py --index <filter>` (the
generator of the suite, in the `wip` submodule: `git submodule update --init` when `wip/` is empty). The filter is a
piece of a module name or path, for example `sync` or `clients/`. The output lists modules, public declarations,
project imports and the specs that cite each one, for Python and Kotlin sources. The same source feeds the code map
page of the documentation site (`docs/spec/code-map.md`). A module marked "no spec" is a bijectivity gap.

## Traceability rules

- **Bijectivity**: every behaviour of the code has a spec trace, and every spec statement matches real code. Fix a gap
  you notice in the same change. `python3 wip/tools/make_code_map.py --check` fails when a spec cites a file, function
  or test that does not exist.
- **Never re-decide** a recorded decision without reopening it explicitly. Search `docs/spec/` and the code comments
  before redesigning anything.
- Requirement IDs are stable. Each test's KDoc starts with the requirement it proves (`/** sync R3: … */`); the Python
  tests of `tools/` keep the docstring form (`"""code-map R3: …"""`).

## Repository skills (`.claude/skills/`)

- `hermes-spec`: the workflow above, step by step: framing questions, template, self-review, bijectivity checklist.
- `hermes-monte-carlo`: reproducible probabilistic forecasts in Kotlin, and their statistical tests.
- `commit`: English conventional commits, `type(scope): description [#ticket]`, atomic, with partial staging that
  doesn't need `git add -p`.

## Checks before pushing

```bash
pip install --require-hashes -r tools/requirements-site.txt   # once, in a virtual environment
python3 -m unittest discover -s tools -p 'test_*.py'
python3 wip/tools/make_code_map.py --check
python3 tools/make_site.py --check   # broken links, unknown requirements or features, bad decision files
./gradlew check   # once the Gradle project exists
```

Preview the site: `python3 tools/make_site.py --out _site && python3 -m http.server -d _site`.

CI runs the same commands on every PR (`docs/spec/continuous-integration.md`).

## Planning and questions

- **Every action is an issue.** A choice to make is an issue labelled `decision`; work or a choice postponed on purpose
  also carries `deferred`, so nothing is left implicit. Milestones are the phases of `docs/plan/README.md`. Work of the
  suite plan also carries its `suite: N` label and is a sub-issue of the step epic in SKOHscripts/wip
  (`docs/plan/README.md` there). The common label families come from SKOHscripts/wip `.github/labels.json`; the
  `domain: …` and `inventory` labels are local.
- **Questions to the owner** go to the owner's private register,
  <https://github.com/SKOHscripts/dotfiles/issues/76>. Read it before asking: the answer may be there. Add a question
  that the conversation does not answer; once answered, record the answer where it belongs (decision, issue, spec)
  and mark the row as applied. A session that cannot reach the register asks the owner directly.

## Pull requests and commits

**Every change reaches `main` through a pull request**, never a direct push: a rule shared with Kairos (only
SKOHscripts/wip takes direct pushes). Open the pull request as a draft, close its issue with `Closes #<n>`, and merge
once the checks are green.

Titles, descriptions and review answers are in English, and fill every section of `.github/pull_request_template.md`.
Commits follow the `commit` skill.
