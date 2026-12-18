"""Tests of the traceability check (docs/spec/traceability.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import contextlib
import io
import pathlib
import shutil
import tempfile
import unittest

import traceability

REPO = pathlib.Path(__file__).resolve().parents[1]

INVENTORY = """# Demo (DEM)

Prefix: DEM. Issue: #1. Spec to write: `demo.md`.

## Features

| ID | Feature |
|---|---|
| DEM-01 | Adds |
| DEM-02 | Shows |
"""
SPEC = """# Demo

_Role: demo. Files covered: `tools/demo.py`. Tests: `tools/test_demo.py`._

Status: implemented on 2026-01-01. Ticket: none.

## 1. Business need

### Requirements

- **R1.** When asked, the tool adds (DEM-01).
- **R2.** When asked, the tool shows (DEM-02).
{requirements}
### Success criteria

- R1: adds (`tools/test_demo.py::DemoTest.test_adds`).
- R2: shows (`tools/test_demo.py::DemoTest.test_shows`).
{criteria}
### Out of scope / deferred

- Nothing.
{out}"""
TESTS = '''import unittest


class DemoTest(unittest.TestCase):
    def test_adds(self):
        """demo R1: adds."""

    def test_shows(self):
        """demo R2: shows."""
{more}'''
OTHER_INVENTORY = "# Other (OTH)\n\nPrefix: OTH. Issue: #2. Spec to write: `other.md`.\n\n| ID | Feature |\n|---|---|\n" \
                  "| OTH-01 | Saves |\n"
OTHER_SPEC = "# Other\n\nStatus: specified on 2026-01-01, not implemented. Ticket: none.\n\n### Requirements\n\n{req}\n" \
             "### Out of scope / deferred\n\n{out}\n"
SUMMARY = ("traceability: 1 of 1 domains specified, 2 features cited; 2 requirements of implemented domain specs name "
           "a test; 2 tests cite their requirement.")


class TraceabilityTest(unittest.TestCase):
    def setUp(self):
        self.root = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.root)
        self.write("docs/inventory/demo.md", INVENTORY)
        self.spec()
        self.write_tests()
        self.write("tools/demo.py", "def add(a, b):\n    return a + b\n")

    def write(self, rel, text):
        path = self.root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def spec(self, requirements="", criteria="", out="", status="implemented on 2026-01-01"):
        self.write("docs/spec/demo.md", SPEC.format(requirements=requirements, criteria=criteria, out=out)
                   .replace("implemented on 2026-01-01", status))

    def write_tests(self, more=""):
        self.write("tools/test_demo.py", TESTS.format(more=more))

    def errors(self):
        return traceability.check(self.root)[0]

    def test_features_of_a_specified_domain_need_a_requirement(self):
        """traceability R1: a feature cited by no requirement fails once its domain spec exists, and is pending before;
        a feature cited only in a code span or by a withdrawn requirement fails."""
        self.assertEqual(traceability.check(self.root), ([], SUMMARY))
        self.write("docs/inventory/other.md", OTHER_INVENTORY)
        errors, summary = traceability.check(self.root)
        self.assertEqual(errors, [])
        self.assertTrue(summary.startswith("traceability: 1 of 2 domains specified, 2 features cited;"))
        missing = ["docs/inventory/other.md: OTH-01 is cited by no requirement, nor listed out of scope in "
                   "docs/spec/other.md"]
        for req in ("- **R1.** When asked, the tool saves.",
                    "- **R1.** When asked, the tool saves (`OTH-01`).",
                    "- **R1.** (withdrawn on 2026-01-02: merged into R2.) When asked, the tool saves (OTH-01)."):
            self.write("docs/spec/other.md", OTHER_SPEC.format(req=req, out="- Nothing."))
            self.assertEqual(self.errors(), missing, req)
        self.write("docs/spec/other.md", OTHER_SPEC.format(req="- **R1.** When asked, the tool saves (OTH-01).",
                                                           out="- Nothing."))
        self.assertEqual(self.errors(), [])

    def test_out_of_scope_covers_a_feature(self):
        """traceability R1: a feature listed in plain text in the "Out of scope" section of its domain spec passes."""
        self.write("docs/inventory/other.md", OTHER_INVENTORY)
        self.write("docs/spec/other.md", OTHER_SPEC.format(req="- **R1.** When asked, the tool waits.",
                                                           out="- Saving (OTH-01): dropped, decision 0001."))
        self.assertEqual(self.errors(), [])

    def test_inventory_without_spec_line_fails(self):
        """traceability R2: an inventory whose front line names no spec fails."""
        self.write("docs/inventory/demo.md", INVENTORY.replace(" Spec to write: `demo.md`.", ""))
        self.assertIn("docs/inventory/demo.md: no line naming its spec (Spec to write: `<file>.md`)", self.errors())
        self.write("docs/inventory/demo.md", INVENTORY.replace("Spec to write:", "Spec:"))
        self.assertEqual(self.errors(), [])

    def test_requirements_of_implemented_domain_specs_need_a_test(self):
        """traceability R3: a requirement without test fails in an implemented domain spec, and passes in a domain
        spec not implemented, in a spec no inventory names, and when withdrawn."""
        third = "- **R3.** When asked, the tool waits.\n"
        self.spec(requirements=third)
        self.assertEqual(self.errors(), ["docs/spec/demo.md: R3 names no test in its success criteria"])
        self.spec(requirements=third, status="specified on 2026-01-01, not implemented")
        self.assertEqual(self.errors(), [])
        self.spec(requirements="- **R3.** (withdrawn on 2026-01-02: never needed.)\n")
        self.assertEqual(self.errors(), [])
        self.write("docs/spec/tooling.md", "# Tooling\n\nStatus: implemented on 2026-01-01.\n\n### Requirements\n\n"
                                           "- **R1.** When the workflow runs, it passes.\n")
        self.assertEqual(self.errors(), [])

    def test_named_test_must_cite_its_requirement(self):
        """traceability R4: a test named by a criterion whose doc cites another requirement fails; a named test that
        does not exist is not reported."""
        self.write("tools/test_demo.py", TESTS.format(more="").replace("demo R2: shows", "demo R1: shows"))
        self.assertIn("docs/spec/demo.md: R2 names tools/test_demo.py::DemoTest.test_shows, which does not cite "
                      "demo R2", self.errors())
        self.write_tests()
        self.spec(criteria="- R1: and more (`tools/test_demo.py::DemoTest.test_missing`).\n")
        self.assertEqual(self.errors(), [])

    def test_every_test_cites_an_existing_requirement(self):
        """traceability R5: a Python and a Kotlin test without citation fail, and so does a citation of a missing
        requirement or spec."""
        self.write_tests(more='\n    def test_bare(self):\n        pass\n\n    def test_unknown(self):\n'
                        '        """demo R9: nothing."""\n\n    def test_elsewhere(self):\n'
                        '        """nope R1: nothing."""\n')
        self.write("core/src/commonTest/kotlin/DemoTest.kt",
                   "import kotlin.test.Test\n\nclass DemoTest {\n    // demo R1: not a KDoc.\n    @Test\n"
                   "    fun bare() {}\n\n    /** demo R1: adds. */\n    @Test\n    fun `adds with spaces`() {}\n}\n")
        self.assertEqual(self.errors(), [
            "core/src/commonTest/kotlin/DemoTest.kt::bare: its doc does not start with \"<spec> R<n>:\"",
            "core/src/commonTest/kotlin/DemoTest.kt::`adds with spaces`: its doc does not start with \"<spec> R<n>:\"",
            "tools/test_demo.py::DemoTest.test_bare: its doc does not start with \"<spec> R<n>:\"",
            "tools/test_demo.py::DemoTest.test_unknown: cites demo R9, which does not exist",
            "tools/test_demo.py::DemoTest.test_elsewhere: cites nope R1, which does not exist",
        ])

    def test_cited_requirement_must_name_the_test(self):
        """traceability R6: a test cited by no criterion of its requirement fails; a test named by its acceptance step
        passes."""
        self.write_tests(more='\n    def test_extra(self):\n        """demo R1: adds again."""\n')
        self.assertEqual(self.errors(), ["tools/test_demo.py::DemoTest.test_extra: cites demo R1, which does not name it"])
        self.write_tests()
        self.write("core/src/commonTest/kotlin/DemoTest.kt",
                   "import kotlin.test.Test\n\nclass DemoTest {\n    /** demo A1: a manual check. */\n    @Test\n"
                   "    fun manual() {}\n}\n")
        self.assertEqual(self.errors(), ["core/src/commonTest/kotlin/DemoTest.kt::manual: cites demo A1, which does not "
                                         "exist"])
        self.spec(criteria="\n#### Acceptance steps\n\n- **A1. Manual.** The owner looks.\n")
        self.assertEqual(self.errors(), ["core/src/commonTest/kotlin/DemoTest.kt::manual: cites demo A1, which does not "
                                         "name it"])
        self.spec(criteria="\n#### Acceptance steps\n\n- **A1. Manual.** `DemoTest.kt::manual`, then the owner looks.\n")
        self.assertEqual(self.errors(), [])

    def test_module_without_spec_fails(self):
        """traceability R7: a production module that no spec cites fails."""
        self.write("tools/orphan.py", "def lost():\n    pass\n")
        self.assertEqual(self.errors(), ["tools/orphan.py: cited by no spec"])

    def test_main_output_and_exit_codes(self):
        """traceability R8: the summary and exit 0, the errors and exit 1, the usage and exit 2."""
        def run(*args):
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                code = traceability.main(["traceability.py", *args], self.root)
            return code, out.getvalue(), err.getvalue()

        self.assertEqual(run("check"), (0, SUMMARY + "\n", ""))
        self.write("tools/orphan.py", "def lost():\n    pass\n")
        self.assertEqual(run("check"), (1, "tools/orphan.py: cited by no spec\n", ""))
        code, out, err = run()
        self.assertEqual((code, out), (2, ""))
        self.assertIn("traceability.py check", err)

    def test_committed_repository_passes(self):
        """traceability R8: the repository as committed passes."""
        self.assertEqual(traceability.check(REPO)[0], [])


if __name__ == "__main__":
    unittest.main()
