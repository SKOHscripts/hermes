#!/usr/bin/env python3
"""Starts a built WALL-E in the images of pipelines (docs/spec/continuous-integration.md R10), then proves in the job's
image that it goes by a proxy and trusts an authority of its own (R11): python3 tools/wall_e_images.py <binary>. Needs
Docker, openssl, and the network for the images and the HTTPS request of R10."""
import base64
import contextlib
import http.server
import pathlib
import re
import select
import socket
import socketserver
import ssl
import subprocess
import sys
import tempfile
import threading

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


# R11: a name that only the fake proxy knows, and a password that no output may show.
TRACKER = "tracker.test"
PASSWORD = "not-a-password"


class Server(socketserver.ThreadingTCPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        pass  # WALL-E drops a connection when it refuses a certificate: nothing to trace.


@contextlib.contextmanager
def serving(server):
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        yield server.server_address[1]
    finally:
        server.shutdown()
        server.server_close()


def certificates(folder: pathlib.Path) -> None:
    """An authority made for the run (ca.crt), and the certificate it signs for the tracker (tracker.crt, tracker.key)."""
    def openssl(*arguments):
        subprocess.run(["openssl", *arguments], cwd=folder, check=True, capture_output=True)
    openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj", "/CN=Test Authority",
            "-addext", "keyUsage=critical,keyCertSign,cRLSign",
            "-keyout", "ca.key", "-out", "ca.crt")
    openssl("req", "-newkey", "rsa:2048", "-nodes", "-subj", f"/CN={TRACKER}", "-keyout", "tracker.key", "-out", "tracker.csr")
    (folder / "tracker.ext").write_text(f"subjectAltName=DNS:{TRACKER}\nbasicConstraints=CA:FALSE\nauthorityKeyIdentifier=keyid\n")
    openssl("x509", "-req", "-days", "2", "-in", "tracker.csr", "-CA", "ca.crt", "-CAkey", "ca.key", "-CAcreateserial",
            "-extfile", "tracker.ext", "-out", "tracker.crt")


def tracker(folder: pathlib.Path, seen: list) -> Server:
    """An HTTPS tracker that refuses every token, and keeps the headers it receives."""
    class Refusing(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            seen.append(dict(self.headers))
            self.send_response(401)
            self.send_header("Content-Length", "0")
            self.end_headers()

        def log_message(self, *arguments):
            pass

    server = Server(("127.0.0.1", 0), Refusing)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(folder / "tracker.crt", folder / "tracker.key")
    server.socket = context.wrap_socket(server.socket, server_side=True)
    return server


def proxy(tracker_port: int, tunnels: list) -> Server:
    """A CONNECT proxy that asks for the password, and alone leads to the tracker's name."""
    wanted = b"Proxy-Authorization: Basic " + base64.b64encode(f"someone:{PASSWORD}".encode())

    class Tunnel(socketserver.BaseRequestHandler):
        def handle(self):
            head = b""
            while b"\r\n\r\n" not in head:
                data = self.request.recv(4096)
                if not data:
                    return
                head += data
            line = head.split(b"\r\n")[0].decode(errors="replace")
            if wanted not in head or not line.startswith(f"CONNECT {TRACKER}:443 "):
                self.request.sendall(b'HTTP/1.1 407 No\r\nProxy-Authenticate: Basic realm="test"\r\n'
                                     b"Content-Length: 0\r\nConnection: close\r\n\r\n")
                return
            tunnels.append(line)
            with socket.create_connection(("127.0.0.1", tracker_port)) as upstream:
                self.request.sendall(b"HTTP/1.1 200 Connection established\r\n\r\n")
                ends = {self.request: upstream, upstream: self.request}
                while ready := select.select(list(ends), [], [], 30)[0]:
                    for end in ready:
                        data = end.recv(65536)
                        if not data:
                            return
                        ends[end].sendall(data)

    return Server(("127.0.0.1", 0), Tunnel)


def check_way(binary: str, run=run, say=print) -> int:
    """The number of ways through a proxy and an authority that did not end as expected (R11)."""
    name, said = pull(JOB_IMAGE, run)
    if name is None:
        if TOO_MANY.search(said):
            say(f"::warning title={JOB_IMAGE}::Proxy and authority not checked: the registry answers too many requests.")
            return 0
        say(f"::error title={JOB_IMAGE}::The image cannot be pulled: {said.strip()}")
        return 1
    failures, tunnels, headers = 0, [], []
    with tempfile.TemporaryDirectory() as temporary:
        folder = pathlib.Path(temporary)
        certificates(folder)
        with serving(tracker(folder, headers)) as tracker_port, serving(proxy(tracker_port, tunnels)) as port:
            through = f"https_proxy=http://someone:{PASSWORD}@127.0.0.1:{port}"
            trusted = "SSL_CERT_FILE=/authority.crt"
            refused = f"https_proxy=http://someone:{PASSWORD}-wrong@127.0.0.1:{port}"
            # (what is tried, the variables, what the output must hold)
            for way, variables, expected in (
                ("proxy and authority", (through, trusted), ("the token was refused (HTTP 401)",)),
                ("without the authority", (through,), ("is not trusted", "give its file in SSL_CERT_FILE")),
                ("without the proxy", (trusted,), ("no machine has this name", "set https_proxy")),
                ("refused by the proxy", (refused, trusted), ("check the address in https_proxy",)),
            ):
                command = ["docker", "run", "--rm", "--network", "host",
                           "--volume", f"{pathlib.Path(binary).resolve()}:/wall-e:ro",
                           "--volume", f"{ROOT / 'profiles' / 'example.json'}:/profile.json:ro",
                           "--volume", f"{folder / 'ca.crt'}:/authority.crt:ro"]
                for variable in ("GITLAB_TRIAGE_TOKEN=not-a-token", *variables):
                    command += ["--env", variable]
                before = len(tunnels)
                code, out = run([*command, name, "/wall-e", "--dry-run", "--profile", "/profile.json",
                                 "--api-url", f"https://{TRACKER}/api/v4", "--project", "group/project"])
                say(f"{JOB_IMAGE}: {way}: exit {code}: {out.strip()}")
                wrong = [f"the output should say: {text}" for text in expected if text not in out]
                if code != 2:
                    wrong.append("the exit code should be 2")
                if PASSWORD in out:
                    wrong.append("the output shows the password of the proxy")
                if way == "proxy and authority" and len(tunnels) == before:
                    wrong.append("the proxy was asked for no tunnel")
                if wrong:
                    say(f"::error title={way}::{'; '.join(wrong)}.")
                    failures += 1
        if any("Proxy-Authorization" in received for received in headers):
            say("::error title=proxy and authority::The tracker received the password of the proxy.")
            failures += 1
    return failures


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    sys.exit(1 if check(sys.argv[1]) + check_way(sys.argv[1]) else 0)
