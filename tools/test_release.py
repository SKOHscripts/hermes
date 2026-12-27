"""Tests of the release files (docs/spec/build.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import json
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
VERSION = re.compile(r"\d+\.\d+\.\d+")
HEADING = re.compile(r"###? \[(\d+\.\d+\.\d+)\]")


JOB_PAGE = "docs/spec/ci-robot.md"


def read(name: str) -> str:
    return (ROOT / name).read_text(encoding="utf-8")


def job_to_copy(page: str) -> str:
    return re.search(r"```yaml\nwall-e:\n.*?```", page, re.DOTALL)[0]


def release_please(lines: list, version: str) -> list:
    """The "generic" updater of release-please on [lines], with its own expressions (its src/updaters/generic.ts): the
    first version of each line marked, or between a start and an end marker, becomes [version]."""
    number = re.compile(r"\d+\.\d+\.\d+(-[\w.]+)?(\+[-\w.]+)?")
    out, block = [], False
    for line in lines:
        if block or re.search(r"x-release-please-(major|minor|patch|version-date|version|date)", line):
            out.append(number.sub(version, line, count=1))
            block = block and "x-release-please-end" not in line
        else:
            block = "x-release-please-start-version" in line
            out.append(line)
    return out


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

    def test_release_please_writes_the_version_in_the_job_to_copy(self):
        """build R12: the release pull request writes its version in the job to copy, and nothing else of the page."""
        config = json.loads(read("release-please-config.json"))
        self.assertIn(JOB_PAGE, config["extra-files"])
        before = read(JOB_PAGE).split("\n")
        after = release_please(before, "12.34.56")
        changed = [(old, new) for old, new in zip(before, after) if old != new]
        self.assertEqual([new for _, new in changed], ['    WALL_E_VERSION: "12.34.56"'])
        # The markers stay out of the job that is copied.
        self.assertNotIn("x-release-please", job_to_copy("\n".join(before)))

    def test_the_job_to_copy_names_the_last_release(self):
        """build R13: the job to copy downloads the version of the manifest; the note on what 1.0.0 lacks goes after it."""
        released = json.loads(read(".release-please-manifest.json"))["."]
        job = job_to_copy(read(JOB_PAGE))
        self.assertIn(f'WALL_E_VERSION: "{released}"\n', job)
        self.assertNotRegex(job, r"\d+\.\d+\.\d+-linux", "release-please reads the suffix of a file name as a pre-release")
        # Fails in the pull request that raises the version after a later release, never in a release pull request.
        declared = re.search(r"^hermes\.version=(.+)$", read("gradle.properties"), re.MULTILINE)[1]
        if released != "1.0.0" and declared != released:
            for page in (JOB_PAGE, "docs/about/use.md"):
                self.assertNotIn("libxcrypt-compat", read(page), f"{page}: 1.0.0 is no longer the release to speak of")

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

    def test_release_files_carry_the_notices(self):
        """build R15: the image and the release hold the notices the build wrote, and each text the table names exists."""
        self.assertIn('resolve("hermes/THIRD-PARTY-NOTICES.txt")', read("app/build.gradle.kts"))
        release = read(".github/workflows/release.yml")
        self.assertIn(":wall-e:thirdPartyNotices", release)
        self.assertEqual(release.count('"wall-e-$VERSION-THIRD-PARTY-NOTICES.txt"'), 3)  # copied, summed, published
        for line in read("gradle/third-party/works.txt").splitlines():
            if line and not line.startswith("#"):
                with self.subTest(work=line):
                    where, _, licence, text = (cell.strip() for cell in line.split("|"))
                    self.assertLessEqual(set(where.split(", ")), {"app", "wall-e"})
                    self.assertTrue(licence)
                    self.assertTrue(not text or (ROOT / text).is_file())


if __name__ == "__main__":
    unittest.main()
