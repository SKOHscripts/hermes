# Traceability check

_Role: fail the checks when the chain inventory feature → spec requirement → test breaks, in either direction, domain
by domain as the specs are written. Files covered: `tools/traceability.py`, `.github/workflows/checks.yml` (one step of
the `tools` job). Tests: `tools/test_traceability.py`._

Status: implemented on 2026-12-18. Ticket: #26.

## 1. Business need

### Problem and goal

HERMES is rewritten feature by feature: every feature of the reference implementation has an ID in `docs/inventory/`,
every requirement of a domain spec cites the features it covers, and every test cites the requirement it proves (plan,
goal "Traceability"). The exit criterion of Phase 3 is that CI enforces this bijection. Today the documentation site
shows the gaps in its traceability matrix and fails on none of them, the code map check fails only on a spec that cites
missing code, and a test that cites a requirement which does not exist, or that its requirement does not name, goes
unnoticed. Almost no domain spec exists yet, so the check must pass on the repository as it is and become strict for
each domain when its spec is written.

### Users and roles

- **Contributors and coding agents** run the check before pushing and read its errors.
- **CI** runs it on every pull request and every push to `main`. Nobody needs a permission.

### Requirements

- **R1.** When the spec that an inventory names on its front line exists in `docs/spec/`, every feature ID of that
  inventory must be cited, in plain text, by a requirement of a spec of `docs/spec/` that is not withdrawn, or in the
  "Out of scope" section of the domain spec; otherwise the check fails with "<inventory>: <feature> is cited by no
  requirement, nor listed out of scope in <spec>". While that spec does not exist, the domain is pending and its
  features are not checked.
- **R2.** When an inventory of `docs/inventory/` has no front line naming its spec, "Spec to write: `<file>.md`" or
  "Spec: `<file>.md`", the check fails with "<inventory>: no line naming its spec (Spec to write: `<file>.md`)".
- **R3.** When a domain spec (one that an inventory names) is not marked "not implemented" in its status line, every
  requirement of it that is not withdrawn must name at least one test in its success criteria; otherwise the check
  fails with "<spec>: R<n> names no test in its success criteria".
- **R4.** When a success criterion of a spec not marked "not implemented" names a test that exists, the test's doc
  comment must cite that requirement; otherwise the check fails with "<spec>: R<n> names <test>, which does not cite
  <spec name> R<n>". A named test that does not exist is left to the code map check (`code-map.md` R3).
- **R5.** When a test of the repository (a Python test function or method in a test file, a Kotlin function marked
  `@Test` in a test source set) does not start its doc comment with a spec name and one or more IDs of that spec,
  requirements or acceptance steps, followed by a colon, the check fails with "<test>: its doc does not start with
  \"<spec> R<n>:\""; when an ID it cites does not exist in that spec, the check fails with "<test>: cites <spec name>
  <ID>, which does not exist".
- **R6.** When a test cites a requirement whose success criteria do not name it, or an acceptance step whose text does
  not name it, the check fails with "<test>: cites <spec name> <ID>, which does not name it".
- **R7.** When a production module of HERMES is cited by no spec, the check fails with "<module>: cited by no spec".
- **R8.** When `python3 tools/traceability.py check` runs from the repository root, it prints one line per error and
  exits 1, or prints "traceability: <d> of <n> domains specified, <f> features cited; <r> requirements of implemented
  domain specs name a test; <t> tests cite their requirement." and exits 0. Any other argument prints the usage on
  standard error and exits 2.
- **R9.** On every pull request and push, the `tools` job of "HERMES checks" runs `check`, which can fail the job.

### Business rules and data

- **Domains** are the inventory files of `docs/inventory/`; feature IDs are the IDs of their tables, as the
  documentation site reads them (wip `docs-site.md` R8). Each inventory names its spec on its front line, for example
  "Prefix: `GRD`. Issue: #9. Spec to write: `guards.md`.". A **domain spec** is a spec that an inventory names.
- **A requirement** is a list item of a spec that starts with `**R<n>.**`; it is **withdrawn** when its text contains
  "(withdrawn on". It **cites a feature** when the feature ID is in its first paragraph, outside code spans: an ID in a
  code span is an example (wip `docs-site.md` § Business rules).
- **Out of scope**: the section of a spec whose heading starts with "Out of scope". A feature dropped on purpose is
  listed there in plain text, with the decision that drops it.
- **A requirement's tests** are the backticked `<file>::<name>` citations of its success criteria line, which starts
  with the requirement IDs (`R1, R2:` or `R1 to R3:`), as the traceability matrix reads them.
- **An acceptance step** is a list item of a spec that starts with `**A<n>.**` (the early checks of `skeleton.md`); its
  text names the test that runs it.
- **A test cites** `<spec name> <IDs>` at the start of its docstring (Python) or KDoc (Kotlin), the spec name being the
  file name without `.md`: `"""conformance R4: …"""`, `/** skeleton R5, R13: … */`, `/** skeleton A2: … */`.
- **Tests** are: in a Python test file (`test_*.py`, as the code map reads them), every function or method whose name
  starts with `test`; in a Kotlin test source set (`commonTest`, `jvmTest`, `linuxX64Test`…), every function marked
  `@Test`. A test's name is `<file>::<Class>.<method>` in Python and `<file>::<function>` in Kotlin.
- **Production modules** are those of the code map (`code-map.md` R1): Python and Kotlin files outside tests and
  outside `wip/`.
- **Implemented** means the status line does not say "not implemented", as for the code map check; a spec with no
  status line counts as implemented.

### Errors and edge cases

- No inventory: 0 domains, nothing to check on features; the other rules still apply.
- A domain spec that is "not implemented": R1 applies (the spec is written whole, with its inventory), R3 does not.
- A test that cites two requirements must be named by both.
- A spec with no requirement: R3 has nothing to check.
- A Kotlin test with a backticked name (`` fun `reads pages`() ``) fails R5: the code map does not read such names,
  so its KDoc cannot be found. HERMES names its tests in camelCase.
- A file that is not valid UTF-8 or a document the site cannot read: left to the site check (wip `docs-site.md` R16),
  as are a requirement reference or a feature ID that does not exist and a requirement defined twice.

### Non-functional requirements

- Python 3.11 with the site's pinned dependencies (`wip/tools/requirements-site.txt`) and the `wip` submodule; no
  network.
- The check runs in under 5 s on the repository.

### Success criteria

- R1: a feature cited by no requirement fails once its domain spec exists, and is pending before; a feature listed in
  "Out of scope" passes; a feature cited only in a code span or by a withdrawn requirement fails
  (`tools/test_traceability.py::TraceabilityTest.test_features_of_a_specified_domain_need_a_requirement`,
  `tools/test_traceability.py::TraceabilityTest.test_out_of_scope_covers_a_feature`).
- R2: an inventory without its spec line fails
  (`tools/test_traceability.py::TraceabilityTest.test_inventory_without_spec_line_fails`).
- R3: a requirement without test fails in an implemented domain spec, and passes in a domain spec not implemented,
  in a spec no inventory names, and when withdrawn
  (`tools/test_traceability.py::TraceabilityTest.test_requirements_of_implemented_domain_specs_need_a_test`).
- R4: a test named by a criterion whose doc cites another requirement fails; a named test that does not exist is not
  reported (`tools/test_traceability.py::TraceabilityTest.test_named_test_must_cite_its_requirement`).
- R5: a Python and a Kotlin test without citation fail, and so does a citation of a missing requirement or spec
  (`tools/test_traceability.py::TraceabilityTest.test_every_test_cites_an_existing_requirement`).
- R6: a test cited by no criterion of its requirement fails; a test named by its acceptance step passes
  (`tools/test_traceability.py::TraceabilityTest.test_cited_requirement_must_name_the_test`).
- R7: a module that no spec cites fails
  (`tools/test_traceability.py::TraceabilityTest.test_module_without_spec_fails`).
- R8: the summary and exit 0, the errors and exit 1, the usage and exit 2; the committed repository passes
  (`tools/test_traceability.py::TraceabilityTest.test_main_output_and_exit_codes`,
  `tools/test_traceability.py::TraceabilityTest.test_committed_repository_passes`).
- R9: the runs of "HERMES checks" on the implementing pull request.

### Out of scope / deferred

- **Requirements of specs that no inventory names** (build, continuous integration, code map, documentation site, user
  pages, skeleton, conformance, this spec): their requirements without a test are not failed. Most are proven by a
  workflow run or by the tests of wip, which no citation can name; the matrix of the site shows them as "no test".
- **"With the decision"** for a feature out of scope: the check finds the feature ID in the section; that the entry
  gives its decision is a review rule.
- **Fixtures that cite no feature**: already refused by the conformance check (`conformance.md` R1, R4: every case and
  every exclusion cites one feature or more, and each must exist).
- **The order of the success criteria, of the traceability table, and the code column of the matrix**: the code map
  check covers the code citations (`code-map.md` R3).

## 2. Technical solution

### Design

- `tools/traceability.py`, one command, `check`. It puts `wip/tools` on the import path and reuses the site
  generator's model instead of parsing the documents again: `make_site.collect` and `make_site.parse` on a `Site`
  restricted to the "Inventory" and "Specifications" sections (requirements, features, status, tokens),
  `make_site.criteria` (the tests of each requirement), `make_site.test_state` (does a named test exist and cite its
  requirement) and `make_site.test_doc` (a test's docstring or KDoc); from the code map, `make_code_map.build`,
  `make_code_map.check` (its "cited by no spec" warnings become errors, R7), `make_code_map.is_test` and
  `make_code_map.source_files`.
- `check(root)` returns the errors and the four counts of R8; `main` prints them.
- `.github/workflows/checks.yml`: the step "Traceability" runs `python3 tools/traceability.py check`, in place of the
  notice of `build.md` R9.

### Data model and migrations

None.

### Interfaces

| Command | Effect |
|---|---|
| `python3 tools/traceability.py check` | R1 to R8 on the repository; exit 0, 1 on any error, 2 on a wrong argument. |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R2 | `tools/traceability.py::feature_errors` | `tools/test_traceability.py::TraceabilityTest.test_features_of_a_specified_domain_need_a_requirement`, `tools/test_traceability.py::TraceabilityTest.test_out_of_scope_covers_a_feature`, `tools/test_traceability.py::TraceabilityTest.test_inventory_without_spec_line_fails` |
| R3, R4 | `tools/traceability.py::requirement_errors` | `tools/test_traceability.py::TraceabilityTest.test_requirements_of_implemented_domain_specs_need_a_test`, `tools/test_traceability.py::TraceabilityTest.test_named_test_must_cite_its_requirement` |
| R5, R6 | `tools/traceability.py::tests_of`, `tools/traceability.py::test_errors` | `tools/test_traceability.py::TraceabilityTest.test_every_test_cites_an_existing_requirement`, `tools/test_traceability.py::TraceabilityTest.test_cited_requirement_must_name_the_test` |
| R7 | `tools/traceability.py::check` | `tools/test_traceability.py::TraceabilityTest.test_module_without_spec_fails` |
| R8 | `tools/traceability.py::check`, `tools/traceability.py::main` | `tools/test_traceability.py::TraceabilityTest.test_main_output_and_exit_codes`, `tools/test_traceability.py::TraceabilityTest.test_committed_repository_passes` |
| R9 | `.github/workflows/checks.yml` | the workflow runs |

### Decisions and pitfalls

- **The site generator's model, not a second parser** (2026-12-18): the matrix of the site and this check read
  requirements, features, success criteria and test comments through the same functions, so they never disagree on
  what a citation is. The cost is that the check needs the site's pinned dependencies, which the `tools` job installs
  before the unit tests anyway. Rejected: a standard-library parser in `tools/`, like `tools/conformance.py` (a second
  definition of a requirement and a criterion, which would drift from the matrix); making the gaps errors inside the
  site generator of wip (the domain rule rests on the HERMES inventories, which Kairos and wip do not have).
- **A domain becomes strict when its spec exists, and its tests when that spec is implemented** (2026-12-18): Phase 3
  writes each spec whole once its inventory is done, so its features are checked from the pull request that adds it,
  and Phase 5 implements it, so its tests are checked from the pull request that marks it implemented. The switch is
  the spec file and its status line, which the code map and the site already read; nothing new to maintain. Rejected:
  the list of started domains of the conformance replay (`build.md` R9; it says when a rewrite starts, in Phase 5, too
  late for Phase 3, and it lives in a Kotlin test); "the inventory is closed", that is no `?` left in its usage column
  (closing an inventory before its spec exists would turn the checks red); a list of strict domains in a new file (a
  second switch to keep in step with the specs).
- **Requirements without a test fail in domain specs only** (2026-12-18): 45 requirements of the implemented
  infrastructure specs are proven by workflow runs or by the tests of wip. Rejected: failing every implemented spec
  (red today, and nothing to fix but the wording); a list of exempted requirements (one more file to maintain).
- **The tests are bijective with the success criteria** (2026-12-18): a test cites its requirement (R5) and the
  requirement names the test (R6), as the requirement names its tests and they cite it (R4). Four tests cited a
  requirement that did not name them (skeleton R6, skeleton R13, skeleton R15, skeleton R16): their names were added
  to `skeleton.md`. Rejected: checking only that the cited requirement exists (a test could
  prove a requirement that its spec does not know it proves).
- **Acceptance steps are citable** (2026-12-18): `PdfEarlyCheckTest.kt` runs step A2 of `skeleton.md`, an early
  check of decision 0003 that no requirement states. Rejected: rewriting its KDoc to cite a requirement it does not
  prove, or exempting it by name.
- **The inventories stay the feature list** (2026-12-18, issue #26 "To decide"): the site, the conformance check and
  this check read their tables. Rejected: a `docs/spec/features.md` generated from the inventory issues and then kept
  by hand (a second list of the same IDs, which drifts).
- **Kotlin tests cite in their KDoc** (2026-12-18, issue #26 "To decide"): `CLAUDE.md` and the walking skeleton
  already do, and the site reads the KDoc. Rejected: the requirement in the test's name (long names, and a test that
  proves two requirements).
- **One check per gap** (2026-12-18): a named test that does not exist is reported by the code map check, a fixture
  without feature by the conformance check, an unknown feature or requirement reference by the site check; this check
  does not report them again. A module without spec was a warning of the code map, kept for this check
  (`code-map.md` § Decisions): it is an error here, for every module, since no module lacks a spec today.
- **One command, `check`** (2026-12-18), the shape of `tools/conformance.py check`. Rejected: no argument (the sibling
  tools differ for no reason).
- **Pitfall: feature IDs in this spec are written in code spans**: in plain text they would count as citations in the
  matrix, and an invented one would fail the site check.

### Open questions

None.

### Impacts on existing specs (applied)

- `build.md` R9 loses its notice sentence, and `build.md` loses its "`tools` job" entry of § Design and the notice in
  its success criteria.
- `continuous-integration.md` R1 and its § Design add the step of R9; the notice entry of its § Design goes.
- `code-map.md`: "Failing on modules without a spec" leaves "Out of scope"; its decision "'No spec' is a warning"
  points to R7.
- `skeleton.md`: the success criteria of skeleton R6, skeleton R13, skeleton R15 and skeleton R16 name the tests
  that cite them (`LaunchTest.kt::stopsOnInvalidProfile`, `WorkItemsPageTest.kt::pageNeverShowsTheToken`, since withdrawn,
  `WallETest.kt::outputNeverShowsTheToken`).
- `README.md` of `docs/spec/`: a row for this spec. `CLAUDE.md`: the check in "Checks before pushing", and acceptance
  steps in "Tests and how they cite their requirement".
