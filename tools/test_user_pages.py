"""Tests of the user pages (docs/spec/user-pages.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import hashlib
import io
import json
import pathlib
import re
import shutil
import subprocess
import tarfile
import tempfile
import textwrap
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SITE = "https://skohscripts.github.io/hermes/"

# The latest release of GitHub, from a folder: the last argument is the address of the file.
DOWNLOAD = """#!/bin/sh
for url; do :; done
case "$url" in
  https://github.com/SKOHscripts/hermes/releases/latest/download/*) cp "$RELEASE/${url##*/}" . ;;
  *) exit 22 ;;
esac
"""
# HERMES runs while the file "runs" is there.
PGREP = """#!/bin/sh
[ -e "$HOME/runs" ] && echo "42 hermes"
"""


def section(title: str) -> str:
    page = (ROOT / "docs/about/use.md").read_text(encoding="utf-8")
    return re.search(rf"^## {title}\n(.*?)(?=^## )", page, re.DOTALL | re.MULTILINE)[1]


def lines_to_paste(title: str) -> list:
    return [textwrap.dedent(block) for block in re.findall(r"```bash\n(.*?)```", section(title), re.DOTALL)]


class UserPagesTest(unittest.TestCase):
    def test_readme_points_to_about(self):
        """user-pages R3: the README has its sections in the order of the spec, each user section leads to its About page, and "Development" to the site, the specs and the rules."""
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        parts = re.split(r"^## (.+)\n", readme, flags=re.MULTILINE)
        sections = dict(zip(parts[1::2], parts[2::2]))
        pages = {"What HERMES does": "", "Story": "story/", "Machine learning, trained on your past releases": "features/#learning",
                 "Install": "use/#install", "Features": "features/", "Using HERMES": "use/", "Roadmap": "roadmap/"}
        self.assertEqual([*pages, "Development", "License"], list(sections))
        for heading, url in pages.items():
            self.assertIn(f"({SITE}about/{url})", sections[heading])
        for link in (SITE, "docs/spec/README.md", f"{SITE}code/", "CLAUDE.md"):
            self.assertIn(f"({link})", sections["Development"])
        self.assertIn("(LICENSE)", sections["License"])

    def test_readme_starts_like_that_of_kairos(self):
        """user-pages R3: the logo, the state of the project, what HERMES is, the introduction, how to install it, then the film; what a link of the README leads to exists, in this repository and on the site."""
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        title, logo, state, what, introduction, install, film = readme.split("\n\n")[:7]
        self.assertEqual("# HERMES", title)
        self.assertRegex(logo, r'^<img align="right" src="assets/logo\.svg" width="\d+" alt="HERMES logo">$')
        badge = re.compile(r"\[!\[([^\]]+)\]\(https://img\.shields\.io/([^)]+)\)\]\(([^)]+)\)")
        for row, count in ((state, 5), (what, 10)):
            self.assertEqual(count, len(badge.findall(row)))
            self.assertEqual("", badge.sub("", row).strip())
        self.assertTrue(all(url.startswith("badge/") and url.count("-1E7E86?labelColor=3F4D5F") == 1 for _, url, _ in badge.findall(what)))
        self.assertTrue(introduction.startswith("**") and "use/#install" in install and "film-play.jpg" in film)
        for link in re.findall(r"\]\(([^)]+)\)", readme):
            page, _, anchor = link.partition("#")
            if page.startswith(f"{SITE}about/"):
                page = f"docs/about/{page.removeprefix(f'{SITE}about/').rstrip('/') or 'index'}.md"
            elif page.startswith("http"):
                continue
            target = ROOT / (page or "README.md")
            self.assertTrue(target.is_file(), link)
            if anchor:
                headings = re.findall(r"^#+ (.+)$", target.read_text(encoding="utf-8"), re.MULTILINE)
                self.assertIn(anchor, [re.sub(r"[^\w -]", "", it.lower()).replace(" ", "-") for it in headings], link)

    def test_film_is_shown(self):
        """film R9, R10: "What HERMES does" shows the film under its first paragraph, with every sentence of it in text and its music; the README shows its picture between the way to install HERMES and its warning, and it leads to that page."""
        page = (ROOT / "docs/about/index.md").read_text(encoding="utf-8")
        title, first, film, text = page.split("\n\n")[:4]
        self.assertTrue(title.startswith("# ") and first.startswith("HERMES helps"))
        self.assertRegex(film, r"^!\[HERMES in 75 seconds: [^\]]+\]\(film\.mp4\)$")
        self.assertIn("(#what-the-film-shows)", text)
        script = json.loads((ROOT / "tools/film/script.json").read_text(encoding="utf-8"))
        said = [it["say"].replace("{count}", "five") for it in (script["opening"], *script["shots"], script["closing"]) if it["say"]]
        shown = page.split("\n## What the film shows\n", 1)[1]
        self.assertEqual(said, re.findall(r'^\d\. "([^"]+)":', shown, re.MULTILINE))
        self.assertIn("CC0 1.0", shown)
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        picture = re.search(r"^\[!\[[^\]]+\]\(docs/about/film-play\.jpg\)\]\(https://skohscripts\.github\.io/hermes/about/\)$", readme, re.MULTILINE)
        self.assertLess(readme.index("`hermes --demo`"), picture.start())
        self.assertLess(picture.end(), readme.index("> [!WARNING]"))

    def test_use_says_how_to_install(self):
        """user-pages R5: the page names the released files, and its first profile is the shortest the schema takes."""
        page = (ROOT / "docs/about/use.md").read_text(encoding="utf-8")
        release = (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        for name in ("hermes-X.Y.Z-linux-x64.tar.gz", "wall-e-X.Y.Z-linux-x64", "SHA256SUMS"):
            self.assertIn(name, page)
            self.assertIn(name.replace("X.Y.Z", "$VERSION"), release)
        profile = json.loads(re.search(r"```json\n(.*?)```", page, re.DOTALL).group(1))
        schema = json.loads((ROOT / "profiles/profile.schema.json").read_text(encoding="utf-8"))
        # Of the two forms of a profile, the first, which names its one tracker, is the shortest.
        self.assertEqual({*schema["required"], *schema["oneOf"][0]["required"]}, set(profile))
        tracker = schema["properties"]["deliveryTracker"]
        self.assertEqual(set(tracker["required"]), set(profile["deliveryTracker"]))

    def test_use_lines_run_as_written(self):
        """user-pages R5: the lines of the page, run as they are written, install HERMES, update it and remove it."""
        install, link = lines_to_paste("Install")
        [remove] = lines_to_paste("Leave HERMES")
        with tempfile.TemporaryDirectory() as folder:
            home, release, tools = (pathlib.Path(folder, name) for name in ("home", "release", "tools"))
            for made in (home, release, tools):
                made.mkdir()
            for name in ("bash", "cp", "grep", "gzip", "ln", "mkdir", "mktemp", "rm", "sha256sum", "tar"):
                (tools / name).symlink_to(shutil.which(name))
            for name, text in (("curl", DOWNLOAD), ("pgrep", PGREP)):
                (tools / name).write_text(text)
                (tools / name).chmod(0o755)

            def publish(version):
                name = f"hermes-{version}-linux-x64.tar.gz"
                with tarfile.open(release / name, "w:gz") as archive:
                    program = f"#!/bin/sh\necho HERMES {version}\n".encode()
                    for path, data in (("bin/hermes", program), (f"lib/{version}.jar", b"")):
                        file = tarfile.TarInfo(f"hermes/{path}")
                        file.size, file.mode = len(data), 0o755
                        archive.addfile(file, io.BytesIO(data))
                digest = hashlib.sha256((release / name).read_bytes()).hexdigest()
                (release / "SHA256SUMS").write_text(f"{digest}  {name}\n{'0' * 64}  wall-e-{version}-linux-x64\n")
                return release / name

            def paste(lines):
                env = {"HOME": home, "USER": "someone", "PATH": tools, "TMPDIR": folder, "RELEASE": release}
                done = subprocess.run(["/bin/sh", "-c", lines], env=env, capture_output=True, text=True)
                return done.returncode, done.stdout.split("\n")[-2:-1]

            def files():
                return {str(path.relative_to(home)): path.read_text() for path in home.rglob("*") if path.is_file()}

            publish("1.0.0")
            self.assertEqual(paste(install), (0, ["HERMES 1.0.0"]))
            self.assertEqual(paste(link), (0, []))
            menu = ".local/share/applications/hermes.desktop"
            for kept in (".config/hermes/profile.json", ".local/share/hermes/hermes.db", menu):
                (home / kept).parent.mkdir(parents=True, exist_ok=True)
                (home / kept).write_text(f"mine: {kept}")
            before = files()

            archive = publish("1.1.0")
            (home / "runs").touch()
            self.assertEqual(paste(install), (1, ["42 hermes"]))
            (home / "runs").unlink()
            archive.write_bytes(archive.read_bytes()[:-1])
            self.assertEqual(paste(install)[0], 1)
            self.assertEqual(files(), before, "a running HERMES or a wrong archive changes nothing")

            publish("1.1.0")
            self.assertEqual(paste(install), (0, ["HERMES 1.1.0"]))
            program = {".local/opt/hermes/lib/1.1.0.jar", ".local/opt/hermes/bin/hermes", ".local/bin/hermes"}
            after = files()
            self.assertEqual({path for path in after if after[path] != before.get(path)}, program)
            self.assertEqual({path for path in before if path not in after}, {".local/opt/hermes/lib/1.0.0.jar"})

            (tools / "curl").rename(tools / "wget")
            self.assertEqual(paste(install), (0, ["HERMES 1.1.0"]))

            self.assertEqual(paste(remove), (0, []))
            # The entry of the menu goes with "Remove", on the settings page.
            self.assertEqual(set(files()), {menu})
            self.assertEqual(list((home / ".local/bin").iterdir()), [])

    def test_use_says_how_to_leave(self):
        """user-pages R5: the steps to leave HERMES, in order, under the names that its buttons have."""
        messages = (ROOT / "app/src/jvmMain/resources/messages.properties").read_text(encoding="utf-8")
        words = dict(line.split("=", 1) for line in messages.split("\n") if "=" in line)
        buttons = "settings.secret.clear menuEntry.remove menuEntry.heading quit.button"
        steps = [f'"{words[button]}"' for button in buttons.split()]
        steps += ["nowhere else", "rm -rf", "delete every entry", '"passphrase/"', "Revoke the tokens"]
        text = section("Leave HERMES")
        for step in steps:
            self.assertIn(step, text)
        self.assertEqual(sorted(steps, key=text.index), steps)


if __name__ == "__main__":
    unittest.main()
