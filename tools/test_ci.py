"""Tests of the CI workflows (docs/spec/continuous-integration.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
ACTION = "./.github/actions/resolve-plugins"
JOB = re.compile(r"^  ([a-z][a-z-]*):\n((?:    .*\n|\n)+)", re.MULTILINE)


def jobs(workflow: str) -> dict:
    """The jobs of a workflow file, by name, as their text."""
    text = (ROOT / ".github" / "workflows" / workflow).read_text(encoding="utf-8")
    return dict(JOB.findall(text.split("\njobs:\n", 1)[1]))


class CiTest(unittest.TestCase):
    def test_gradle_jobs_resolve_the_plugins_first(self):
        """continuous-integration R9: a job that runs Gradle resolves the plugins first, in three tries with the info log."""
        gradle = {}
        for workflow in sorted(path.name for path in (ROOT / ".github" / "workflows").glob("*.yml")):
            for name, body in jobs(workflow).items():
                if "./gradlew" in body:
                    gradle[f"{workflow}:{name}"] = body
        self.assertEqual(sorted(gradle), ["checks.yml:jvm", "checks.yml:native", "release.yml:jvm", "release.yml:native"])
        for name, body in gradle.items():
            with self.subTest(job=name):
                self.assertEqual(body.count(f"- uses: {ACTION}\n"), 1)
                # After the Gradle setup and the caches, before the first command of the build.
                self.assertLess(body.index("gradle/actions/setup-gradle"), body.index(ACTION))
                self.assertLess(body.index(ACTION), body.index("./gradlew"))
                if "actions/cache" in body:
                    self.assertLess(body.index("actions/cache"), body.index(ACTION))
        action = (ROOT / ".github" / "actions" / "resolve-plugins" / "action.yml").read_text(encoding="utf-8")
        self.assertIn("using: composite", action)
        self.assertIn("for try in 1 2 3; do", action)
        self.assertIn("./gradlew --no-daemon --info $([ \"$try\" -gt 1 ] && echo --refresh-dependencies) help", action)
        self.assertIn("tail -n 300", action)
        self.assertIn("::warning title=", action)
        self.assertIn("issue 64", action)
        self.assertIn("sleep 30", action)
        self.assertTrue(action.rstrip().endswith("exit 1"))


if __name__ == "__main__":
    unittest.main()
