"""Tests of tools/wall_e_images.py (docs/spec/continuous-integration.md R10), with a Docker that answers from a table."""
import pathlib
import re
import unittest

import wall_e_images as images

ROOT = pathlib.Path(__file__).resolve().parents[1]
REFUSED = "wall-e: the token was refused (HTTP 401)"
NO_CERTIFICATE = "wall-e: cannot reach gitlab.com: Problem with the SSL CA cert (CURLE_SSL_CACERT_BADFILE)"


class Docker:
    """Answers like runners that see what is expected, but for what [changes] replaces: (image, step) -> (code, out)."""

    def __init__(self, changes=None):
        self.changes = changes or {}
        self.commands = []

    def __call__(self, command):
        self.commands.append(command)
        step = "pull" if command[1] == "pull" else "version" if command[-1] == "--version" else "https"
        image, https = next((i, h) for i, h in images.IMAGES if any(word.endswith(i) for word in command))
        if (image, step) in self.changes:
            return self.changes[image, step]
        if step == "pull":
            return 0, ""
        if step == "version":
            return (255, "exec /wall-e: no such file or directory") if https is None else (0, "wall-e 1.0.0")
        return 2, REFUSED if https else NO_CERTIFICATE


class WallEImagesTest(unittest.TestCase):
    def check(self, changes=None):
        self.said = []
        self.docker = Docker(changes)
        return images.check("wall-e.kexe", run=self.docker, say=self.said.append)

    def test_every_image_is_started_and_asked(self):
        """continuous-integration R10: WALL-E is started in each image, and asks over HTTPS where it starts."""
        self.assertEqual(0, self.check())
        started = [c for c in self.docker.commands if c[-1] == "--version"]
        self.assertEqual(len(images.IMAGES), len(started))
        self.assertEqual(sum(h is not None for _, h in images.IMAGES),
                         sum("GITLAB_TRIAGE_TOKEN=not-a-token" in c for c in self.docker.commands))

    def test_an_image_that_behaves_otherwise_fails(self):
        """continuous-integration R10: an image that stops running WALL-E, an Alpine that runs it, a certificate the job's image refuses fail."""
        job = images.JOB_IMAGE
        for changes in ({("fedora:45", "version"): (127, "libcrypt.so.1: cannot open shared object file")},
                        {("alpine:3", "version"): (0, "wall-e 1.0.0")},
                        {(job, "https"): (2, NO_CERTIFICATE)},
                        {("debian:13-slim", "https"): (2, REFUSED)},
                        {(job, "https"): (2, "wall-e: profile /profile.json: cannot be read")},
                        {("alpine:3", "pull"): (1, "manifest unknown")}):
            with self.subTest(changes=changes):
                self.assertEqual(1, self.check(changes))

    def test_a_busy_registry_or_server_only_warns(self):
        """continuous-integration R10: too many requests to the registry, or a server out of reach, warns and fails nothing."""
        for changes in ({("fedora:45", "pull"): (1, "toomanyrequests: You have reached your pull rate limit")},
                        {(images.JOB_IMAGE, "https"): (2, "wall-e: cannot reach gitlab.com: SSL connect error (CURLE_SSL_CONNECT_ERROR)")}):
            with self.subTest(changes=changes):
                self.assertEqual(0, self.check(changes))
                self.assertTrue(any(line.startswith("::warning") for line in self.said))

    def test_any_answer_of_the_server_proves_the_certificates(self):
        """continuous-integration R10: a redirection or a page that is no API answer comes from the server, so passes."""
        for said in ("wall-e: unexpected redirection to https://example.org", "wall-e: unexpected answer from the tracker: x"):
            with self.subTest(said=said):
                self.assertEqual(0, self.check({(images.JOB_IMAGE, "https"): (2, said)}))

    def test_the_job_to_copy_and_the_workflow_use_what_is_checked(self):
        """continuous-integration R10: the job of ci-robot names the image checked, and the job that builds WALL-E runs the check before it keeps it."""
        spec = (ROOT / "docs" / "spec" / "ci-robot.md").read_text(encoding="utf-8")
        job = re.search(r"```yaml\nwall-e:\n(.*?)```", spec, re.DOTALL).group(1)
        self.assertIn(f"  image: {images.JOB_IMAGE}\n", job)
        native = (ROOT / ".github" / "workflows" / "checks.yml").read_text(encoding="utf-8").split("\n  native:\n", 1)[1]
        self.assertLess(native.index("linkReleaseExecutableLinuxX64"), native.index("python3 tools/wall_e_images.py"))
        self.assertLess(native.index("python3 tools/wall_e_images.py"), native.index("actions/upload-artifact"))


if __name__ == "__main__":
    unittest.main()
