"""Tests of the CI workflows (docs/spec/continuous-integration.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import json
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
        """continuous-integration R9: a job that runs Gradle asks the mirror first and resolves the plugins, in three tries with the info log."""
        gradle = {}
        for workflow in sorted(path.name for path in (ROOT / ".github" / "workflows").glob("*.yml")):
            for name, body in jobs(workflow).items():
                if "./gradlew" in body:
                    gradle[f"{workflow}:{name}"] = body
        self.assertEqual(sorted(gradle), ["checks.yml:jvm", "checks.yml:native", "installers.yml:installer", "release.yml:jvm", "release.yml:native"])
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
        self.assertIn("./gradlew --no-daemon --info help", action)
        self.assertNotIn("--refresh-dependencies", action)  # it asks for every file again, where the requests are refused
        # The mirror is in place before the first request, in front of Maven Central, and the build checks the files it gives.
        self.assertLess(action.index('cp "$GITHUB_ACTION_PATH/central-mirror.init.gradle"'), action.index("--info help"))
        mirror = (ROOT / ".github" / "actions" / "resolve-plugins" / "central-mirror.init.gradle").read_text(encoding="utf-8")
        self.assertIn("'https://maven-central.storage-download.googleapis.com/maven2/'", mirror)
        self.assertIn("beforeSettings", mirror)
        self.assertNotIn("repo.maven.apache.org", mirror)  # it stays behind the mirror, for what the mirror lacks
        verification = (ROOT / "gradle" / "verification-metadata.xml").read_text(encoding="utf-8")
        self.assertIn("<verify-metadata>true</verify-metadata>", verification)
        self.assertIn("tail -n 300", action)
        self.assertIn("::warning title=", action)
        self.assertIn("issue 64", action)
        self.assertIn("sleep 30", action)
        self.assertTrue(action.rstrip().endswith("exit 1"))

    def test_installers_are_tried_on_their_system(self):
        """systems R12: the installed application is started, updated and removed on a machine of each system, on main, on the pull requests that change the packaging and in a release."""
        text = (ROOT / ".github" / "workflows" / "installers.yml").read_text(encoding="utf-8")
        triggers = text.split("\non:\n", 1)[1].split("\npermissions:", 1)[0]
        for trigger in ("  push:\n    branches: [main]\n    paths-ignore: [\"docs/**\"]\n", "  pull_request:\n    paths:\n", "  workflow_dispatch:\n", "  workflow_call:\n"):
            self.assertIn(trigger, triggers)
        # A path that names nothing any more would never start the workflow.
        for path in re.findall(r'^      - "(.+)"$', triggers, re.MULTILINE):
            self.assertTrue(list(ROOT.glob(path.removesuffix("/**"))), path)
        job = jobs("installers.yml")["installer"]
        order = [job.index(piece) for piece in (
            "./gradlew --no-daemon jvmTest", "./gradlew --no-daemon :app:packageInstaller", "msiexec /i", "codesign --verify --deep --strict",
            '"$HERMES" --demo', '"$HERMES" --check-keyring', "msi /i", "sha256sum --check kept.txt", "msi /x")]
        self.assertEqual(sorted(order), order)
        self.assertEqual(job.count("sha256sum --check kept.txt"), 2)  # after the update, and after the removal
        self.assertNotIn("continue-on-error", job)

    def test_layout_check_runs_on_the_packaged_application(self):
        """application-theme R17: the jvm job of the checks measures the pages of the packaged application in a browser, with the driver of the lockfile, and stops the application whatever the check says."""
        job = jobs("checks.yml")["jvm"]
        step = job.split("      - name: No page scrolls sideways\n", 1)[1]
        self.assertLess(job.index("- name: Start the packaged application"), job.index("- name: No page scrolls sideways"))
        order = [step.index(piece) for piece in (
            "npm ci --prefix tools", "app/build/jpackage/hermes/bin/hermes --demo --port 8000", 'grep -q "12 work items"',
            "node tools/layout_check.mjs http://127.0.0.1:8000 || status=$?", 'kill "$pid"', 'exit "$status"')]
        self.assertEqual(sorted(order), order)
        # The release builds the commit that the checks of main have measured, and waits for no package registry.
        self.assertNotIn("layout_check", (ROOT / ".github" / "workflows" / "release.yml").read_text(encoding="utf-8"))
        # One dependency, at an exact version, with its checksum.
        package = json.loads((ROOT / "tools" / "package.json").read_text(encoding="utf-8"))
        lock = json.loads((ROOT / "tools" / "package-lock.json").read_text(encoding="utf-8"))
        self.assertEqual(["playwright-core"], list(package["dependencies"]))
        version = package["dependencies"]["playwright-core"]
        self.assertRegex(version, r"^\d+\.\d+\.\d+$")
        locked = lock["packages"]["node_modules/playwright-core"]
        self.assertEqual(["", "node_modules/playwright-core"], sorted(lock["packages"]))
        self.assertEqual(version, locked["version"])
        self.assertRegex(locked["integrity"], r"^sha512-")
        self.assertIn("tools/node_modules/", (ROOT / ".gitignore").read_text(encoding="utf-8").splitlines())


if __name__ == "__main__":
    unittest.main()
