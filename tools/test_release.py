"""Tests of the release files (docs/spec/build.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import json
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
VERSION = re.compile(r"\d+\.\d+\.\d+")
HEADING = re.compile(r"###? \[(\d+\.\d+\.\d+)\]")


def read(name: str) -> str:
    return (ROOT / name).read_text(encoding="utf-8")


class ReleaseTest(unittest.TestCase):
    def test_release_please_proposes_the_version_of_main(self):
        """build R12: Release Please is given hermes.version, tags nothing, and lists the types Kairos lists."""
        config = json.loads(read("release-please-config.json"))
        declared = re.search(r"^hermes\.version=(.+)$", read("gradle.properties"), re.MULTILINE)[1]
        self.assertEqual(config["packages"], {".": {"release-as": declared}})
        self.assertIs(config["skip-github-release"], True)
        self.assertIs(config["include-component-in-tag"], False)
        self.assertEqual(config["release-type"], "simple")
        self.assertEqual(config["pull-request-title-pattern"], "chore(release): HERMES ${version}")
        hidden = {section["type"] for section in config["changelog-sections"] if section.get("hidden")}
        listed = {section["type"] for section in config["changelog-sections"]} - hidden
        self.assertEqual(hidden, {"chore", "test", "style"})
        self.assertEqual(listed, {"feat", "fix", "perf", "revert", "refactor", "docs", "build", "ci", "deps"})

    def test_release_files_name_the_last_release(self):
        """build R13: version.txt, the manifest and the first section of CHANGELOG.md name the same released version."""
        manifest = json.loads(read(".release-please-manifest.json"))
        self.assertEqual(list(manifest), ["."])
        released = manifest["."]
        self.assertRegex(released, VERSION)
        self.assertEqual(read("version.txt").strip(), released)
        declared = re.search(r"^hermes\.version=(.+)$", read("gradle.properties"), re.MULTILINE)[1]
        self.assertGreaterEqual(tuple(map(int, declared.split("."))), tuple(map(int, released.split("."))))
        changelog = ROOT / "CHANGELOG.md"
        if changelog.exists():  # written by the first release pull request
            sections = [match[1] for line in changelog.read_text(encoding="utf-8").splitlines()
                        if (match := HEADING.match(line))]
            self.assertEqual(sections[:1], [released])

    def test_packaged_start_refuses_the_launcher_message(self):
        """build R8: the start of the packaged application fails, in the checks and the release, on the launcher's message."""
        for workflow in ("checks.yml", "release.yml"):
            with self.subTest(workflow=workflow):
                text = read(f".github/workflows/{workflow}")
                step = text.split("      - name: Start the packaged application\n", 1)[1].split("\n      - ", 1)[0]
                step = step.split("\n\n  ", 1)[0]  # the last step of a job ends at the next job
                served, refused = step.index('kill "$pid"'), step.index('grep -q "pure virtual method called"')
                self.assertIn('> "$RUNNER_TEMP/hermes.log" 2>&1 &', step)
                self.assertLess(served, refused)
                self.assertLess(refused, step.index("exit 1"))
                self.assertLess(step.index("exit 1"), step.index("exit 0"))

    def test_release_has_the_file_of_each_system(self):
        """systems R12: the release tries the installers of the commit it checked, and publishes them with their sums once they pass."""
        release = read(".github/workflows/release.yml")
        installers = release.split("\n  installers:\n", 1)[1].split("\n\n", 1)[0]
        self.assertIn("uses: ./.github/workflows/installers.yml", installers)
        self.assertIn("ref: ${{ needs.gate.outputs.sha }}", installers)
        self.assertIn("needs: [gate, jvm, native, installers]", release)
        self.assertIn('sha256sum "${files[@]}" > SHA256SUMS', release)
        self.assertIn('"${files[@]}" SHA256SUMS', release)
        published = re.search(r"files=\((.*?)\)", release, re.DOTALL)[1].split()
        build, tried = read("app/build.gradle.kts"), read(".github/workflows/installers.yml")
        for system, kind in (("windows-x64", "msi"), ("macos-arm64", "dmg"), ("macos-x64", "dmg")):
            with self.subTest(system=system):
                self.assertIn(f'"hermes-$VERSION-{system}.{kind}"', published)
                self.assertIn(f'"{system}.{kind}"', build)
                self.assertIn(f"system: {system},", tried)

    def test_release_files_carry_the_notices(self):
        """build R15: the image and the release hold the notices the build wrote, and each text the table names exists."""
        self.assertIn('resolve("THIRD-PARTY-NOTICES.txt")', read("app/build.gradle.kts"))
        release = read(".github/workflows/release.yml")
        self.assertIn(":wall-e:thirdPartyNotices", release)
        self.assertEqual(release.count('"wall-e-$VERSION-THIRD-PARTY-NOTICES.txt"'), 2)  # copied, published
        for line in read("gradle/third-party/works.txt").splitlines():
            if line and not line.startswith("#"):
                with self.subTest(work=line):
                    where, _, licence, text = (cell.strip() for cell in line.split("|"))
                    self.assertLessEqual(set(where.split(", ")), {"app", "wall-e"})
                    self.assertTrue(licence)
                    self.assertTrue(not text or (ROOT / text).is_file())


if __name__ == "__main__":
    unittest.main()
