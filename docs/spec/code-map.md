# Code map

_Role: describe how the HERMES code is organised (packages, modules, declarations, imports, and the specs that cite
them) from a single source, and check that specs only describe code that exists. The generator is the suite's, in the
`wip` submodule (SKOHscripts/wip `docs/spec/code-map.md`); this spec covers how HERMES uses it. Files covered:
`code-map.json`, `.github/workflows/checks.yml`, `CLAUDE.md` (§ Code map). The public page is a page of the
documentation site (`docs-site.md`), built by the generator of wip. Tests: those of the generators, in wip._

Status: implemented on 2026-11-25; Kotlin sources and the page in the documentation site on 2026-12-04 (#31); the
generator moved to SKOHscripts/wip on 2026-12-14 (#35, SKOHscripts/wip#17), where it also serves Kairos; the page's
renderer followed with the site generator on 2026-12-17 (#35, SKOHscripts/wip#18).

## 1. Business need

### Problem and goal

- **Coding agents and contributors working in a clone**, whatever tool they use, must locate a feature without reading
  dozens of files. They need a short, always-correct summary: for each module, what it declares, what it imports, and
  which spec describes it.
- **Contributors** want to see how the repository is organised at a glance, without cloning it, on a public page that
  stays up to date.
- **Bijectivity** between specs and code must not rely on memory alone. A machine catches the direction it can: a spec
  that cites a file, a function or a test that does not exist.

### Users and roles

Contributors and coding agents read the index and the page. CI runs the check. Nobody needs a permission.

### Requirements

- **R1.** `python3 wip/tools/make_code_map.py --index [filter]`, run from the root, writes the Markdown index of the
  HERMES Python and Kotlin sources: one section per package, one line per module with its path, line count, public
  top-level declarations, project imports and the specs that cite it, or "no spec".
- **R2.** A spec cites a source file as the generator reads it: a backticked token ending in `.py`, `.kt` or `.kts`
  (full path, path tail or bare file name), with an optional `::name`. The HERMES skills and tests use
  `<Domain>Test.kt::<testName>` for Kotlin tests and `tools/test_<x>.py::<X>Test.test_<y>` for the Python tests of `tools/`.
- **R3.** `python3 wip/tools/make_code_map.py --check` fails when an implemented spec of `docs/spec/` cites code that
  does not exist; CI runs it on every pull request.
- **R4.** The documentation site publishes the code map at `/code/` (`docs-site.md` R7): one column per package, one
  box per module, one curve per import, and a list of the modules with their files, declarations, imports and specs.
- **R5.** For the same code, the graph, the list and the index are identical byte for byte.
- **R6.** On every push to `main` that touches code, specs, the generator's pin or the site generator, the page is
  published at `https://skohscripts.github.io/hermes/code/`, with the rest of the documentation site
  (`docs-site.md` R1).

### Business rules and data

- `code-map.json` gives the repository's URL and `"strip": "com.skohscripts.hermes."` (with its dot, as in Kairos), so
  that the index and the page name the Kotlin modules `core.…`, `app.…` rather than by their full package
  (`build.md`). The generator's other defaults fit HERMES (the whole repository, specs in `docs/spec`, one box per
  module), so its Gradle modules are mapped as soon as they appear. The `wip` submodule is never read.

### Errors and edge cases

- `wip/` empty (clone without submodules): the commands and the site build are not there to run; `git submodule
  update --init` fixes it.

### Non-functional requirements

- Standard library only, as the generator is.

### Success criteria

- R1, R2, R3, R5: the generator's tests in SKOHscripts/wip (its tools/test_make_code_map.py), and its parity check on
  this repository on 2026-12-14: index and check identical to the former HERMES generator.
- R3: the "HERMES checks" workflow runs the check.
- R4: the generator's tests in SKOHscripts/wip (its tools/test_make_site.py, the code map page).
- R6: the "Pages" workflow is green on `main` (checked on GitHub, not by a unit test).

### Out of scope / deferred

- A call graph between functions: unstable from one commit to the next and hard to read. Modules are enough.
- Failing on modules without a spec: deferred to the traceability check (#26).

## 2. Technical solution

### Design

- The generator is make_code_map in `wip/tools/`, at the commit the submodule pins. The site generator of wip
  (make_site in `wip/tools/`) imports it and renders the page with `data`, `svg` and `module_list`, with links to the
  site's spec pages (wip `docs-site.md` R7).
- `.github/workflows/checks.yml` checks out the submodule and runs `--check`.

### Data model and migrations

None.

### Interfaces

| Command | Effect |
|---|---|
| `python3 wip/tools/make_code_map.py --index [FILTER]` | Markdown index on standard output. |
| `python3 wip/tools/make_code_map.py --check` | Bijectivity check, exit 1 on error. |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R2, R3, R5 | `code-map.json` and the generator of wip | its tests, in wip |
| R3 | `.github/workflows/checks.yml` | the workflow run |
| R4 | the site generator of wip | its tests, in wip |
| R6 | `.github/workflows/pages.yml` | the workflow run |

### Decisions and pitfalls

- **One generator for the suite** (2026-12-14, #35): HERMES and Kairos kept diverging copies; the HERMES one became
  the base of the wip generator, so HERMES's index and check did not change.
- **In-house generator rather than a plugin** (decided for Kairos on 2026-11-15, kept): a page that updates itself
  must be produced by CI, and the same script gives the agents' index.
- **Modules, not packages, as graph nodes** (2026-11-25): HERMES has a few dozen modules; Kairos uses the generator's
  "package" graph instead.
- **"No spec" is a warning, not an error** (2026-11-25): coverage gaps become errors in the traceability check (#26),
  domain by domain.
- **The page lives in the documentation site** (2026-12-04, #31): one template, one navigation and one search for the
  whole documentation.

### Open questions

None.

### Impacts on existing specs

- `docs-site.md`: R14 is now met by the generator of wip, and the page by the site generator of wip.
