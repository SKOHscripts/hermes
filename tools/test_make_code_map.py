"""Tests of the code map (docs/spec/code-map.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import pathlib
import tempfile
import unittest

import make_code_map as cm


class CodeMapTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.tmp.name)
        self.write("app/__init__.py", "")
        self.write("app/models.py", """class Task:
    def total(self):
        return 0


def _hidden():
    pass


async def fetch():
    pass
""")
        self.write("app/config.py", "def get_settings():\n    return {}\n")
        self.write("app/clients/__init__.py", "from .gitlab import GitLabClient\n")
        self.write("app/clients/gitlab.py", """import httpx

from ..models import Task
from . import redmine


class GitLabClient:
    def update(self):
        from app.config import get_settings  # function-level import still counts
        return get_settings()
""")
        self.write("app/clients/redmine.py", "class RedmineClient:\n    pass\n")
        # Tests are not production modules, but specs may cite them.
        self.write("tests/test_models.py", "def test_task():\n    pass\n")
        self.write(".venv/lib/site.py", "x = 1\n")
        self.write("docs/spec/sync.md", "# Sync\n\nStatus: implemented.\n\nFiles: `app/clients/gitlab.py`, "
                   "`app/.../clients/redmine.py`. Tests: `tests/test_models.py::test_task`.\n")
        self.write("docs/spec/models.md", "# Models\n\nThe model lives in `models.py` (`models.py::Task.total`). "
                   "Globs and extensions are not citations: `test_*.py`, `.py`.\n")

    def tearDown(self):
        self.tmp.cleanup()

    def write(self, path, text):
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def modules(self):
        return {m.name: m for m in cm.build(self.root)[0]}

    def test_reads_modules_and_public_declarations(self):
        """code-map R1: modules, public declarations, line counts and packages; tests and .venv are skipped."""
        modules = self.modules()
        self.assertEqual(["app", "app.clients", "app.clients.gitlab", "app.clients.redmine", "app.config", "app.models"],
                         sorted(modules))  # neither tests/ nor .venv/
        self.assertEqual(["class Task", "async def fetch"], modules["app.models"].decls)  # _hidden is private
        self.assertEqual(11, modules["app.models"].lines)
        self.assertEqual("app.clients", modules["app.clients.gitlab"].package)
        self.assertEqual("app.clients", modules["app.clients"].package)  # a package's __init__ sits in its own column

    def test_relative_absolute_and_nested_imports_resolve(self):
        """code-map R1: relative, absolute, function-level and sibling-script imports resolve; external ones are
        ignored."""
        modules = self.modules()
        # `from ..models`, `from . import redmine`, the function-level `from app.config`; httpx is external.
        self.assertEqual(["app.clients.redmine", "app.config", "app.models"], modules["app.clients.gitlab"].imports)
        self.assertEqual(["app.clients.gitlab"], modules["app.clients"].imports)  # `from .gitlab` inside __init__
        self.assertEqual([], modules["app.models"].imports)
        self.write("tools/make_report.py", "import make_index\nimport json\n")
        self.write("tools/make_index.py", "X = 1\n")
        self.assertEqual(["tools.make_index"], self.modules()["tools.make_report"].imports)  # sibling script

    def test_links_files_to_specs(self):
        """code-map R2: a full path, an abbreviated path and a bare file name link a module to its spec."""
        modules = self.modules()
        self.assertEqual(["sync.md"], modules["app.clients.gitlab"].specs)
        self.assertEqual(["sync.md"], modules["app.clients.redmine"].specs)  # path abbreviated with "..."
        self.assertEqual(["models.md"], modules["app.models"].specs)  # bare file name
        self.assertEqual("Sync", cm.read_specs(self.root)["sync.md"]["title"])

    def test_index_filter_and_unlinked_modules(self):
        """code-map R1: the index filters on name or path and marks modules with no spec."""
        modules = cm.build(self.root)[0]
        text = cm.index(modules, "clients/")
        self.assertIn("## app.clients · 3 modules", text)
        self.assertNotIn("app/models.py", text)
        self.assertIn("imports app.clients.redmine, app.config, app.models · specs sync.md", text)
        whole = cm.index(modules)
        self.assertIn("(2 packages, 6 modules)", whole)
        self.assertIn("`app/config.py` (2) def get_settings · no spec", whole)

    def test_check_passes_on_a_consistent_tree(self):
        """code-map R3: a consistent tree has no error; an uncited module is a warning."""
        modules, specs = cm.build(self.root)
        errors, warnings = cm.check(self.root, modules, specs)
        self.assertEqual([], errors)
        self.assertIn("app/config.py: cited by no spec", warnings)

    def test_check_reports_code_the_spec_describes_but_does_not_exist(self):
        """code-map R3: a missing file or `::name` is an error."""
        self.write("docs/spec/ghost.md", "# Ghost\n\n`app/ghost.py`, `tests/test_models.py::test_gone`, "
                   "`models.py::Task.missing`.\n")
        errors = cm.check(self.root, *cm.build(self.root))[0]
        self.assertEqual([
            "docs/spec/ghost.md: `app/ghost.py` matches no file",
            "docs/spec/ghost.md: `tests/test_models.py::test_gone` not found in tests/test_models.py",
            "docs/spec/ghost.md: `models.py::Task.missing` not found in app/models.py",
        ], errors)

    def test_check_skips_specs_not_implemented_yet(self):
        """code-map R3: a spec not implemented yet is not checked."""
        self.write("docs/spec/next.md", "# Next\n\nStatus: specified on 2026-11-25, not implemented.\n\n`app/next.py`.\n")
        self.assertEqual([], cm.check(self.root, *cm.build(self.root))[0])

    def test_main_check_exit_code(self):
        """code-map R3: --check exits 1 on an error, 0 otherwise."""
        self.assertEqual(0, cm.main(["--root", str(self.root), "--check"]))
        self.write("docs/spec/ghost.md", "# Ghost\n\n`app/ghost.py`.\n")
        self.assertEqual(1, cm.main(["--root", str(self.root), "--check"]))

    def test_output_is_deterministic(self):
        """code-map R5: the same code gives the same graph and list, byte for byte."""
        model = cm.data(*cm.build(self.root), None)
        again = cm.data(*cm.build(self.root), None)
        self.assertEqual((cm.svg(model), cm.module_list(model)), (cm.svg(again), cm.module_list(again)))

    def test_graph_and_list(self):
        """code-map R4: one curve per import, and the list links each module to its file and its specs."""
        model = cm.data(*cm.build(self.root), None)
        self.assertIn('data-from="app.clients.gitlab" data-to="app.models"', cm.svg(model))
        default = cm.module_list(model)
        self.assertIn("https://github.com/SKOHscripts/hermes/blob/main/docs/spec/sync.md", default)
        site = cm.module_list(model, spec_href=lambda s: f"../spec/{s[:-3]}/", file_href=lambda p: f"src:{p}")
        self.assertIn('<a href="../spec/sync/">Sync</a>', site)
        self.assertIn('<a href="src:app/clients/gitlab.py">', site)


class KotlinTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.tmp.name)
        self.write("core/build.gradle.kts", "plugins { kotlin(\"multiplatform\") }\n")
        self.write("core/src/commonMain/kotlin/org/hermes/core/Sync.kt", """package org.hermes.core

import org.hermes.core.model.Task
import org.hermes.core.model.*
import kotlinx.datetime.LocalDate

/** The result of a sync. */
data class SyncResult(val count: Int)

private fun helper() = 1

@Suppress("unused") fun sync(tasks: List<Task>): SyncResult = SyncResult(tasks.size)

fun <T> List<T>.second(): T = this[1]

val VERSION = "1"
""")
        self.write("core/src/commonMain/kotlin/org/hermes/core/model/Task.kt", """package org.hermes.core.model

sealed interface Item

data class Task(val id: Int) : Item {
    fun total(): Int = 0
}

typealias Tasks = List<Task>

internal object Registry
""")
        self.write("core/src/commonMain/kotlin/org/hermes/core/Platform.kt",
                   "package org.hermes.core\n\nexpect fun platform(): String\n")
        self.write("core/src/jvmMain/kotlin/org/hermes/core/Platform.kt",
                   "package org.hermes.core\n\nactual fun platform(): String = \"jvm\"\n")
        self.write("core/src/commonTest/kotlin/org/hermes/core/SyncTest.kt", """package org.hermes.core

import kotlin.test.Test

class SyncTest {
    /** sync R1: counts the tasks. */
    @Test
    fun countsTasks() {}
}
""")
        self.write("docs/spec/sync.md", "# Sync\n\nStatus: implemented.\n\n`core/src/commonMain/kotlin/.../Sync.kt`, "
                   "`Task.kt::Task.total`, `core/build.gradle.kts`, `core/.../SyncTest.kt::SyncTest.countsTasks`, "
                   "`SyncTest.kt::countsTasks`.\n")

    def tearDown(self):
        self.tmp.cleanup()

    def write(self, path, text):
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def test_reads_kotlin_declarations_and_imports(self):
        """docs-site R14: package, non-private top-level declarations and project imports of Kotlin files; test source
        sets are skipped and expect/actual files are told apart by their source set."""
        modules = {m.name: m for m in cm.build(self.root)[0]}
        self.assertEqual(["org.hermes.core.Platform@commonMain", "org.hermes.core.Platform@jvmMain",
                          "org.hermes.core.Sync", "org.hermes.core.model.Task"], sorted(modules))
        sync = modules["org.hermes.core.Sync"]
        self.assertEqual("org.hermes.core", sync.package)
        self.assertEqual(["data class SyncResult", "fun sync", "fun second", "val VERSION"], sync.decls)
        self.assertEqual(["org.hermes.core.model.Task"], sync.imports)  # kotlinx is external
        self.assertEqual(["sealed interface Item", "data class Task", "typealias Tasks", "object Registry"],
                         modules["org.hermes.core.model.Task"].decls)
        self.assertEqual(["sync.md"], sync.specs)
        self.assertIn("core", cm.default_src(self.root))

    def test_check_kotlin_citations(self):
        """docs-site R14: `.kt` and `.kts` citations are checked like `.py` ones, members and test methods included."""
        self.assertEqual([], cm.check(self.root, *cm.build(self.root))[0])
        self.write("docs/spec/ghost.md", "# Ghost\n\n`core/.../Ghost.kt`, `Sync.kt::missing`, `Task.kt::Task.gone`.\n")
        self.assertEqual([
            "docs/spec/ghost.md: `Ghost.kt` matches no file",
            "docs/spec/ghost.md: `Sync.kt::missing` not found in core/src/commonMain/kotlin/org/hermes/core/Sync.kt",
            "docs/spec/ghost.md: `Task.kt::Task.gone` not found in core/src/commonMain/kotlin/org/hermes/core/model/Task.kt",
        ], cm.check(self.root, *cm.build(self.root))[0])
        self.assertEqual(8, cm.names_in(self.root / "core/src/commonTest/kotlin/org/hermes/core/SyncTest.kt")["countsTasks"])


if __name__ == "__main__":
    unittest.main()
