"""Tests of the film (docs/spec/film.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import contextlib
import hashlib
import http.server
import json
import os
import pathlib
import re
import shutil
import struct
import subprocess
import tempfile
import threading
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
FILM, ABOUT = ROOT / "tools" / "film", ROOT / "docs" / "about"
SCRIPT = json.loads((FILM / "script.json").read_text(encoding="utf-8"))
SPEC = (ROOT / "docs" / "spec" / "film.md").read_text(encoding="utf-8")
DRIVER = """for (const name of ["playwright-core", "playwright"]) try { require(name); process.exit(0); } catch {} process.exit(1);"""


def second(bar: float) -> float:
    """The time of a bar of the film, in seconds."""
    return SCRIPT["music"]["first"] + bar * 240 / SCRIPT["music"]["beats"]


@contextlib.contextmanager
def server(page: str):
    """An application on this machine that answers [page] to every address."""
    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            self.wfile.write(page.encode())

        def log_message(self, *args):
            pass

    with http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler) as httpd:
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
        try:
            yield f"http://127.0.0.1:{httpd.server_port}"
        finally:
            httpd.shutdown()


@unittest.skipUnless(shutil.which("node"), "node is not installed")
class CommandTest(unittest.TestCase):
    def film(self, *args: str, folder: pathlib.Path = FILM) -> tuple:
        done = subprocess.run(["node", str(folder / "film.mjs"), *args], capture_output=True, text=True, timeout=60)
        return done.returncode, done.stderr.strip()

    def test_says_what_a_page_lacks(self):
        """film R7: on a page that lacks what the film shows, the command names the page and what it looked for; it says too when the address is not a demo or does not answer."""
        if subprocess.run(["node", "-e", DRIVER], cwd=ROOT / "tools").returncode and not os.environ.get("CI"):
            self.skipTest("the browser driver is not installed (npm ci --prefix tools)")
        with server('<main><span role="note">Demo</span><table id="work-items"></table></main>') as address:
            code, said = self.film(address, "--check")
            self.assertEqual(1, code)
            self.assertRegex(said, r'^film: /\S* lacks what the film shows as "\w+": /.+/ in \S.*$')
        with server("<main>Another application</main>") as address:
            self.assertEqual((1, f"film: {address} is not a HERMES started on its demo"), self.film(address, "--check"))
        self.assertEqual((1, f"film: {address} does not answer"), self.film(address, "--check"))

    def test_makes_nothing_without_its_music(self):
        """film R8: without the music that MUSIC.md describes, the command says so before it opens a page; a wrong use says how to use it."""
        with tempfile.TemporaryDirectory() as folder:
            copy = pathlib.Path(folder) / "tools" / "film"
            shutil.copytree(FILM, copy)
            shutil.copy(ROOT / "tools" / "browser.mjs", copy.parent)
            music = copy / "spring-on-the-horizon.mp3"
            music.write_bytes(b"another music")
            self.assertEqual((1, f"film: {music} is not the file of MUSIC.md"), self.film("http://127.0.0.1:9", folder=copy))
            music.unlink()
            self.assertEqual((1, f"film: {music} is absent"), self.film("http://127.0.0.1:9", folder=copy))
        for args in ((), ("127.0.0.1:8000",), ("http://127.0.0.1:8000", "--chek"), ("http://127.0.0.1:8000", "--check", "again")):
            with self.subTest(args=args):
                code, said = self.film(*args)
                self.assertEqual(2, code)
                self.assertRegex(said, r"^usage: node tools/film/film\.mjs ")


def boxes(data: bytes, start: int = 0, end: int = None):
    """The boxes of an MP4 file: their name, where their content starts and where it ends."""
    end = len(data) if end is None else end
    while start < end:
        size, name = struct.unpack(">I4s", data[start:start + 8])
        yield name.decode("latin-1"), start + 8, start + size
        start += size


def box(data: bytes, *path: str) -> list:
    """The contents of the boxes at [path] in an MP4 file."""
    found = [(0, len(data))]
    for name in path:
        found = [(first, last) for start, end in found for it, first, last in boxes(data, start, end) if it == name]
    return [data[start:end] for start, end in found]


class FilmTest(unittest.TestCase):
    def test_film(self):
        """film R1: the film lasts what its script says, in 1920 by 1080 at 30 images a second, in H.264 and AAC, weighs 9 MB at most, starts to play before its end is loaded, and carries no date and no tag; its pictures weigh 200 kB at most."""
        film = (ABOUT / "film.mp4").read_bytes()
        self.assertLessEqual(len(film), 9e6)
        order = [name for name, _, _ in boxes(film)]
        self.assertLess(order.index("moov"), order.index("mdat"))
        created, _, scale, length = struct.unpack(">4I", box(film, "moov", "mvhd")[0][4:20])
        self.assertEqual(0, created)
        self.assertAlmostEqual(second(SCRIPT["end"]), length / scale, delta=.1)
        width, height = struct.unpack(">2I", box(film, "moov", "trak", "tkhd")[0][-8:])
        self.assertEqual((1920, 1080), (width >> 16, height >> 16))
        formats = box(film, "moov", "trak", "mdia", "minf", "stbl", "stsd")
        self.assertEqual([b"avc1", b"mp4a"], [it[12:16] for it in formats])
        images = struct.unpack(">2I", box(film, "moov", "trak", "mdia", "minf", "stbl", "stsz")[0][4:12])[1]
        self.assertEqual(round(second(SCRIPT["end"]) * 30), images)
        for tag in (b"\xa9nam", b"\xa9day", b"\xa9ART", b"\xa9cmt"):
            self.assertNotIn(tag, film[:film.index(b"mdat")])
        for picture in ("film.jpg", "film-play.jpg"):
            self.assertLessEqual((ABOUT / picture).stat().st_size, 200_000)

    def test_music(self):
        """film R8: the repository keeps the music, with its title, author, address, licence, day and checksum; its second part comes with the main question."""
        notes = (FILM / "MUSIC.md").read_text(encoding="utf-8")
        for said in ('"Spring On The Horizon"', "HoliznaCC0", "https://freemusicarchive.org/music/holiznacc0/", "CC0 1.0", "2026-12-31"):
            self.assertIn(said, notes)
        self.assertEqual([hashlib.sha256((FILM / "spring-on-the-horizon.mp3").read_bytes()).hexdigest()], re.findall(r"`([0-9a-f]{64})`", notes))
        # Where the music is when the film asks "By when, really?": its bar 8, once the bars played again are counted.
        asked = next(shot["at"] for shot in SCRIPT["shots"] if shot["say"] == "By when, really?")
        self.assertEqual(8, asked - sum(until - back for until, back in SCRIPT["music"]["again"]))

    def test_script_says_what_the_spec_says(self):
        """film R2: the sentences of the film and their times are those of the table of the spec, and each part comes on a bar of the music."""
        rows = re.findall(r"^  \| ([\d.]+) s \| [^|]+ \| ([^|]+) \|", SPEC, re.MULTILINE)
        said = [(0, SCRIPT["opening"]["say"])] + [(shot["at"], shot["say"]) for shot in SCRIPT["shots"] if shot["say"]]
        said.append((SCRIPT["closing"]["at"], SCRIPT["closing"]["say"]))
        self.assertEqual(9, len(rows))
        self.assertEqual([(f"{second(at):.1f}" if at else "0", f'"{text}"'.replace("{count}", "five")) for at, text in said], rows)
        self.assertEqual(SCRIPT["opening"]["until"], SCRIPT["shots"][0]["at"])
        self.assertTrue(all(shot["at"] == int(shot["at"]) for shot in SCRIPT["shots"][1:]))
        for note in (SCRIPT["closing"]["note"], SCRIPT["closing"]["address"]):
            self.assertIn(note, SPEC)

    def test_length_and_sizes(self):
        """film R1, R3, R4: the film lasts 75 s at most, a sentence is 62 px high, a page is enlarged 1.9 times at least when a text is marked on it, and the end stays long enough to be read."""
        self.assertLessEqual(second(SCRIPT["end"]), 75)
        self.assertRegex((FILM / "stage.js").read_text(encoding="utf-8"), r"\nconst SENTENCE = 62;")
        for shot in SCRIPT["shots"]:
            for mark in shot.get("marks", []) + ([shot["ticks"]] if "ticks" in shot else []):
                with self.subTest(view=shot["view"], at=mark["at"]):
                    before = [it for it in shot["camera"] if it["at"] <= mark["at"]]
                    self.assertGreaterEqual(before[-1]["zoom"], 1.9)
        closing = SCRIPT["closing"]
        self.assertLessEqual(sum(len(closing[it]) for it in ("say", "address", "note")) / 17, second(SCRIPT["end"]) - second(closing["at"]))

    def test_ci_checks_the_scenes(self):
        """film R7: CI looks for what the film shows on the packaged application started on its demo, and fails when a page lacks it."""
        checks = (ROOT / ".github" / "workflows" / "checks.yml").read_text(encoding="utf-8")
        step = checks.split("      - name: No page scrolls sideways\n", 1)[1].split("\n\n", 1)[0]
        order = [step.index(piece) for piece in (
            "npm ci --prefix tools", "app/build/jpackage/hermes/bin/hermes --demo --port 8000", "status=0",
            "node tools/film/film.mjs http://127.0.0.1:8000 --check || status=$?", 'kill "$pid"', 'exit "$status"')]
        self.assertEqual(sorted(order), order)


if __name__ == "__main__":
    unittest.main()
