# Code map

_Role: describe how the HERMES code is organised (packages, modules, declarations, imports, and the specs that cite
them) from a single source, and check that specs only describe code that exists. Files covered:
`tools/make_code_map.py`, `.github/workflows/checks.yml`, `CLAUDE.md` (§ Code map). The public page is a page of the
documentation site (`docs-site.md`). Tests: `tools/test_make_code_map.py`._

Status: implemented on 2026-11-25; Kotlin sources and the page in the documentation site on 2026-12-04 (#31). Ported
from the Kairos code map (Kotlin, regular expressions) and rewritten for Python with `ast`. Ticket: none.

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

- **R1.** When `python3 tools/make_code_map.py --index [filter]` runs, HERMES writes Markdown to standard output, one
  section per package, for the Python and the Kotlin sources. Each module line gives its path, line count, public top-level declarations, project imports,
  and the specs that cite it, or "no spec". The filter keeps the modules whose dotted name or path contains it.
- **R2.** A spec cites a source file with a backticked token ending in `.py`, `.kt` or `.kts`: a full path, a path
  tail, or a bare file name. A path abbreviated with "..." or "…" is read from after the last ellipsis. A `::name`
  suffix points to a top-level function or class, or to a `Class.method`; in Kotlin, to any declaration of the file,
  nested ones included (a test method in its class). A glob such as `test_*.py` or the bare extension `.py` is not a
  citation. A module is linked to every spec that cites it.
- **R3.** When `--check` runs, HERMES exits with status 1 if an implemented spec cites a `.py`, `.kt` or `.kts` file
  that matches no file in the repository, or a `::name` that the matched files do not declare. It lists each error. A spec whose status line
  starts with "Status:" and says "not implemented" is skipped. Production modules that no spec cites are listed as
  warnings and do not fail the run.
- **R4.** HERMES renders the code map as a graph with one column per package, one box per module and one curve per
  import, and a list that shows each module's file, declarations, imports and specs. The documentation site publishes
  them at `/code/` (`docs-site.md` R7): selecting a module highlights what it imports and what imports it, the list is
  searchable, files link to GitHub and specs to their site page.
- **R5.** For the same code, the graph, the list and the index are identical byte for byte.
- **R6.** On every push to `main` that touches code, specs or the generator, the page is published at
  `https://skohscripts.github.io/hermes/code/`, with the rest of the documentation site (`docs-site.md` R1).

### Business rules and data

- Source directories: `app`, `tools` and every Gradle module (a top-level directory with a build.gradle.kts file) by
  default (`--src`), relative to `--root` (the repository by default). Missing directories are skipped, so the map works
  before the application code is written.
- Production module: any `.py` or `.kt` file in a source directory. Excluded: files named conftest.py, test_*.py or
  *_test.py, anything under a `tests` directory, Kotlin files in a test source set (a directory named `test` or ending
  in `Test`, such as `commonTest`), and the directories `.git`, `.venv`, `venv`, `__pycache__`, `node_modules`,
  `build`, `dist`, `_site`, `.gradle`, `.kotlin`, `.idea`. Gradle scripts (`.kts`) are not modules, but they can be
  cited.
- Python public declaration: a top-level `class`, `def` or `async def` whose name does not start with `_`.
- Kotlin module: one per file, named after its package and file name (`org.hermes.core.Sync`), in the column of its
  package. When two source sets hold the same file (`expect` and `actual`), each name ends with `@<source set>`.
- Kotlin declaration: a top-level `class`, `interface`, `object`, `fun`, `val`, `var` or `typealias` that is not
  `private`, shown with its `data`, `sealed`, `enum`, `abstract` or `value` modifier.
- Kotlin project import: `import a.b.C` (or `a.b.C.member`) points to the files of the longest project package `a.b`
  that declare `C`; `import a.b.*` points to every file of `a.b`.
- Project import: an `import` or `from … import` anywhere in the module, including inside functions, that resolves to
  another project module. Relative imports are resolved against the module's package. `from pkg import name` points to
  the module `pkg.name` if it exists, otherwise to `pkg`. A script's own directory is on its import path, so a bare
  `import make_code_map` in `tools/make_site.py` points to its sibling `tools.make_code_map`.
- A package's __init__.py without declarations only re-exports, so it never raises the "no spec" warning.

### Errors and edge cases

- An empty source tree gives an empty index, an empty page and a passing check.
- A file that does not parse makes the script fail with Python's `SyntaxError`. The CI must not publish a map of
  broken code.

### Non-functional requirements

- Standard library only, Python ≥ 3.11. The Python code migrated at first (44 modules) was mapped in about 0.2 s.
- The page follows the documentation site's rules (`docs-site.md`): no third party, light or dark theme, readable at
  360 px (the graph scrolls horizontally, the list does not).

### Success criteria

- R1: modules, declarations, filter and "no spec" (`tools/test_make_code_map.py::CodeMapTest.test_reads_modules_and_public_declarations`,
  `tools/test_make_code_map.py::CodeMapTest.test_index_filter_and_unlinked_modules`).
- R1: relative, absolute and function-level imports resolve, and external ones are ignored
  (`tools/test_make_code_map.py::CodeMapTest.test_relative_absolute_and_nested_imports_resolve`).
- R1, R2: Kotlin packages, declarations, imports and spec links
  (`tools/test_make_code_map.py::KotlinTest.test_reads_kotlin_declarations_and_imports`).
- R2: full path, abbreviated path and bare name link files to specs
  (`tools/test_make_code_map.py::CodeMapTest.test_links_files_to_specs`).
- R3: a consistent tree passes, dead references are reported, unimplemented specs are skipped, and the exit code
  follows (`tools/test_make_code_map.py::CodeMapTest.test_check_passes_on_a_consistent_tree`,
  `tools/test_make_code_map.py::CodeMapTest.test_check_reports_code_the_spec_describes_but_does_not_exist`,
  `tools/test_make_code_map.py::CodeMapTest.test_check_skips_specs_not_implemented_yet`,
  `tools/test_make_code_map.py::CodeMapTest.test_main_check_exit_code`,
  `tools/test_make_code_map.py::KotlinTest.test_check_kotlin_citations`).
- R4: one curve per import, and spec and file links set by the caller
  (`tools/test_make_code_map.py::CodeMapTest.test_graph_and_list`); in the site:
  `tools/test_make_site.py::SiteTest.test_code_map_links_to_spec_pages`.
- R5: same input, same graph and list (`tools/test_make_code_map.py::CodeMapTest.test_output_is_deterministic`).
- R6: the "Pages" workflow is green on `main` (checked on GitHub, not by a unit test).

### Out of scope / deferred

- A call graph between functions: unstable from one commit to the next and hard to read. Modules are enough.
- Jinja templates, static assets and scripts outside the source directories.
- An index file committed to the repository. It would go stale between commits; generating it on demand is always
  correct.
- Failing on modules without a spec. Deferred to the traceability check (#26), see § Decisions.

## 2. Technical solution

### Design

`tools/make_code_map.py` works in four passes:

1. `read_sources` walks the source directories (`default_src`, `source_files`, `is_test`). `read_python` parses each
   Python file with `ast`: `declarations` keeps the public top-level declarations, and `raw_imports` collects
   `(name, fallback)` pairs, resolved to the longest known module that prefixes them. `read_kotlin_sources` reads each
   Kotlin file line by line (`read_kotlin`, regular expressions `KT_PACKAGE_RE`, `KT_IMPORT_RE`, `KT_DECL_RE`) and
   resolves imports through the declarations of each package.
2. `read_specs` reads `docs/spec/*.md`: the title (the first `# ` line), the tokens (`spec_tokens`, regular expression
   `SPEC_TOKEN_RE`), and whether the spec is implemented (`NOT_IMPLEMENTED_RE`).
3. `link_specs` links modules to specs with `matches`. That function also serves `check`, so the index and the check
   agree on what a citation is.
4. Outputs: `index` (Markdown), `check` (errors and warnings, using `names_in` for `::name`: `top_level_names` in
   Python, `kotlin_names` in Kotlin), `data` (JSON model), `svg` (the graph, laid out in Python) and `module_list` (the
   list, with spec and file links given by the caller). `tools/make_site.py` puts the last two in its page.

### Interfaces

| Option | Effect |
|--------|--------|
| `--root DIR` | Repository root (default: the parent of `tools/`). |
| `--src DIR…` | Source directories relative to the root (default `app`, `tools` and every Gradle module). |
| `--index [FILTER]` | Markdown index on standard output. |
| `--check` | Bijectivity check: errors and warnings on standard error, exit 1 on error. |
| `--json FILE` | Writes the model (sorted keys). |
| `--stamp TEXT` | Commit recorded in the model. |

Publication is described in `docs-site.md` and `continuous-integration.md`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `tools/make_code_map.py::read_sources`, `tools/make_code_map.py::read_python`, `tools/make_code_map.py::raw_imports`, `tools/make_code_map.py::read_kotlin_sources`, `tools/make_code_map.py::read_kotlin`, `tools/make_code_map.py::index` | `tools/test_make_code_map.py::CodeMapTest.test_index_filter_and_unlinked_modules`, `tools/test_make_code_map.py::KotlinTest.test_reads_kotlin_declarations_and_imports` |
| R2 | `tools/make_code_map.py::spec_tokens`, `tools/make_code_map.py::matches`, `tools/make_code_map.py::link_specs` | `tools/test_make_code_map.py::CodeMapTest.test_links_files_to_specs` |
| R3 | `tools/make_code_map.py::check`, `tools/make_code_map.py::names_in`, `tools/make_code_map.py::kotlin_names`, `tools/make_code_map.py::main` | `tools/test_make_code_map.py::CodeMapTest.test_main_check_exit_code`, `tools/test_make_code_map.py::KotlinTest.test_check_kotlin_citations` |
| R4 | `tools/make_code_map.py::svg`, `tools/make_code_map.py::module_list`, `tools/make_site.py::code_page` | `tools/test_make_code_map.py::CodeMapTest.test_graph_and_list` |
| R5 | `tools/make_code_map.py::build` (everything sorted) | `tools/test_make_code_map.py::CodeMapTest.test_output_is_deterministic` |
| R6 | `.github/workflows/pages.yml` | the workflow run |

### Decisions and pitfalls

- **In-house generator rather than a plugin** (decided for Kairos on 2026-11-15, kept here). A page that updates itself
  must be produced by CI, without any assistant. The same script also produces the local index, so there is one source.
- **Tool-neutral** (2026-12-04). The index is plain Markdown on standard output and the page is plain HTML: neither
  depends on a given coding assistant. `CLAUDE.md` points to the index as one of its readers, nothing more.
- **Kotlin read with regular expressions** (2026-12-04, #31), as in Kairos. Python has no Kotlin parser, and the
  Kotlin PSI would need a JVM in the tools job for a few dozen lines of work. Limits, accepted: a declaration must start
  on one line (annotations on the same line are skipped), and a nested declaration is told apart by its indentation.
- **Kotlin modules are files, columns are packages** (2026-12-04). Files keep the graph at the same grain as Python
  modules; Kotlin imports name declarations, not files, so they are resolved through what each file declares.
- **`::name` reaches nested Kotlin declarations** (2026-12-04): test methods live in their class, and the
  `hermes-spec` skill cites them as `<Domain>Test.kt::<testName>`.
- **`ast` rather than regular expressions for Python** (2026-11-25). Kairos reads Kotlin with regular expressions because there is
  no parser in the standard library. Python ships one, so declarations and imports are exact: decorators, multi-line
  signatures and function-level imports are all handled.
- **Modules, not packages, as graph nodes** (2026-11-25). Kairos groups hundreds of files into packages. HERMES is a
  flat `app` package with about 40 modules, so a package-level graph would show two boxes.
- **`from pkg import name` resolution**. Without the `(name, fallback)` pair, `from . import redmine` would count both
  `app.clients` and `app.clients.redmine` as dependencies.
- **"No spec" is a warning, not an error** (2026-11-25). The code migrated from dotfiles had 30 modules out of 44 cited
  by no spec. Failing on them would block the migration. Switch them to errors once the migrated code is fully
  specified (the `shortcut:` comment in `main`). Written when the Python code was to be migrated; with the Kotlin
  rewrite (#2), every module is specified before it is written. Reconsidered with the documentation site on 2026-12-04:
  kept as a warning, because the traceability check (#26) is where coverage gaps become errors, domain by domain.
- **Only `.py`, `.kt` and `.kts` citations are checked**. Workflow, template and configuration files are cited too,
  but stay unchecked until a spec cites one by mistake.
- **The page lives in the documentation site** (2026-12-04, #31): one template, one navigation and one search for the
  whole documentation; the standalone `--html` page is removed rather than kept in step.
- **The page embeds only the links between modules as JSON**. Files, declarations and specs are already in the HTML.
- **Edges between modules of the same package** are arcs on the right of the column, bounded by the gap between two
  columns so they never cross the next one.
