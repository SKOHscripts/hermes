"""Tests of tools/wall_e_images.py (docs/spec/continuous-integration.md R10), with a Docker that answers from a table."""
import base64
import http.client
import pathlib
import re
import ssl
import unittest
import urllib.parse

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


class Way:
    """Stands for WALL-E in its container: it really goes by the fake proxy with the fake authority, then says what
    WALL-E would; [changes] replaces the output of a way, named by its variables."""

    def __init__(self, changes=None):
        self.changes = changes or {}

    def __call__(self, command):
        if command[1] == "pull":
            return 0, ""
        env = dict(command[i + 1].split("=", 1) for i, word in enumerate(command) if word == "--env")
        way = tuple(sorted(set(env) - {"GITLAB_TRIAGE_TOKEN"}))
        if way in self.changes:
            return self.changes[way]
        if "https_proxy" not in env:
            return 2, "no machine has this name\nset https_proxy"
        address = urllib.parse.urlsplit(env["https_proxy"])
        if address.password != images.PASSWORD:
            return 2, "check the address in https_proxy"
        if "SSL_CERT_FILE" not in env:
            return 2, "its certificate is not trusted\ngive its file in SSL_CERT_FILE"
        authority = next(word for word in command if word.endswith(":/authority.crt:ro")).split(":")[0]
        connection = http.client.HTTPSConnection("127.0.0.1", address.port, context=ssl.create_default_context(cafile=authority))
        token = base64.b64encode(f"{address.username}:{address.password}".encode()).decode()
        connection.set_tunnel(images.TRACKER, 443, headers={"Proxy-Authorization": f"Basic {token}"})
        connection.request("GET", "/api/v4")
        status = connection.getresponse().status
        connection.close()
        return 2, f"wall-e: the token was refused (HTTP {status})"


class WallEImagesTest(unittest.TestCase):
    def test_the_way_through_a_proxy_is_proven(self):
        """continuous-integration R11: the four ways end as expected with a real tunnel and authority, and a busy registry only warns."""
        said = []
        self.assertEqual(0, images.check_way("wall-e.kexe", run=Way(), say=said.append), said)
        self.assertEqual(0, images.check_way("wall-e.kexe", run=lambda c: (1, "toomanyrequests"), say=said.append))

    def test_a_wrong_way_fails(self):
        """continuous-integration R11: a refusal where an answer is due, a password shown and an answer without tunnel fail."""
        for changes in ({("SSL_CERT_FILE", "https_proxy"): (2, "the connection failed")},
                        {("https_proxy",): (2, f"is not trusted, give its file in SSL_CERT_FILE, {images.PASSWORD}")},
                        {("SSL_CERT_FILE",): (0, "no machine has this name, set https_proxy")}):
            self.assertGreater(images.check_way("wall-e.kexe", run=Way(changes), say=lambda line: None), 0, changes)
        answered = Way({("SSL_CERT_FILE", "https_proxy"): (2, "the token was refused (HTTP 401)")})
        said = []
        images.check_way("wall-e.kexe", run=answered, say=said.append)
        self.assertIn("no tunnel", "".join(said))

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
