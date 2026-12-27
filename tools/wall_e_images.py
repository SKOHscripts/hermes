#!/usr/bin/env python3
"""Starts a built WALL-E in the images of pipelines (docs/spec/continuous-integration.md R10):
python3 tools/wall_e_images.py <binary>. Needs Docker, and the network for the images and the HTTPS request."""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
# The image of the job to copy (docs/spec/ci-robot.md): it has to reach a tracker over HTTPS as it is.
JOB_IMAGE = "buildpack-deps:trixie-curl"
# (image, what an HTTPS request gives there: True an answer of the server, False a refused certificate, None not asked,
# since the image does not start WALL-E). Tags name a major version: a digest would stay where nobody moves it.
IMAGES = (
    (JOB_IMAGE, True),
    ("debian:13-slim", False),
    ("ubuntu:26.04", False),
    ("fedora:45", True),
    ("archlinux:base", True),
    ("alpine:3", None),
)
# A public GitLab, asked with a token that is none: its refusal proves the certificates, and no secret is needed.
HTTPS = ["/wall-e", "--dry-run", "--profile", "/profile.json", "--api-url", "https://gitlab.com/api/v4",
         "--project", "gitlab-org/gitlab"]
# What WALL-E prints once a server has answered, and the two errors of libcurl that are about certificates: another
# failure of the connection says nothing of the image.
ANSWERED = re.compile(r"HTTP \d{3}|limit of requests|unexpected redirection|unexpected answer")
CERTIFICATE = re.compile(r"CURLE_PEER_FAILED_VERIFICATION|CURLE_SSL_CACERT")
TOO_MANY = re.compile(r"toomanyrequests|too many requests|\b429\b", re.IGNORECASE)


def run(command: list) -> tuple:
    """The exit code and the output of a command."""
    done = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
    return done.returncode, done.stdout


def pull(image: str, run) -> tuple:
    """(the name pulled, "") from Google's copy of Docker Hub, then from Docker Hub; else (None, what was said)."""
    said = ""
    for name in (f"mirror.gcr.io/library/{image}", image):
        code, out = run(["docker", "pull", "--quiet", name])
        if code == 0:
            return name, ""
        said += out
    return None, said


def check(binary: str, run=run, say=print) -> int:
    """The number of images that did not do what is expected of them."""
    failures = 0
    volumes = ["--volume", f"{pathlib.Path(binary).resolve()}:/wall-e:ro",
               "--volume", f"{ROOT / 'profiles' / 'example.json'}:/profile.json:ro"]
    for image, https in IMAGES:
        name, said = pull(image, run)
        if name is None:
            if TOO_MANY.search(said):
                say(f"::warning title={image}::Not checked: the registry answers too many requests.")
            else:
                say(f"::error title={image}::The image cannot be pulled: {said.strip()}")
                failures += 1
            continue
        docker = ["docker", "run", "--rm", *volumes]
        code, out = run([*docker, name, "/wall-e", "--version"])
        say(f"{image}: --version: exit {code}: {out.strip()}")
        if https is None:
            # The loader of glibc is not there: any other outcome means the specification is out of date.
            if code == 0 or "no such file or directory" not in out:
                say(f"::error title={image}::WALL-E is expected to be refused here, for the loader of glibc.")
                failures += 1
            continue
        if code != 0:
            say(f"::error title={image}::WALL-E does not start in this image.")
            failures += 1
            continue
        _, out = run([*docker, "--env", "GITLAB_TRIAGE_TOKEN=not-a-token", name, *HTTPS])
        say(f"{image}: HTTPS: {out.strip()}")
        if ANSWERED.search(out):
            got = True
        elif CERTIFICATE.search(out):
            got = False
        elif "cannot reach" in out:
            say(f"::warning title={image}::HTTPS not checked: gitlab.com cannot be reached.")
            continue
        else:
            got = None
        if got != https:
            expected = "an answer of the server" if https else "a refused certificate"
            say(f"::error title={image}::The HTTPS request should end with {expected}.")
            failures += 1
    return failures


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    sys.exit(1 if check(sys.argv[1]) else 0)
