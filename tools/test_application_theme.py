"""Tests of the application's stylesheet (docs/spec/application-theme.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import json
import pathlib
import re
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "wip" / "tools"))
import make_theme  # noqa: E402

SHEET = ROOT / "app" / "src" / "jvmMain" / "resources" / "assets" / "app.css"


class ApplicationThemeTest(unittest.TestCase):
    def test_stylesheet_reads_only_tokens(self):
        """application-theme R5: the application's stylesheet writes no colour, length or font, and every token it reads is one of the suite."""
        text = SHEET.read_text(encoding="utf-8")
        self.assertEqual([], make_theme.literals(text))
        tokens = json.loads((ROOT / "wip" / "theme" / "tokens.json").read_text(encoding="utf-8"))
        known = set(tokens["color"]) | set(tokens["value"])
        read = set(re.findall(r"var\(--([a-z0-9-]+)", text))
        self.assertEqual(set(), read - known)
        self.assertGreater(len(read), 20)
        # A value written in the sheet is found, with its line.
        self.assertEqual([(1, "color: #123456")], make_theme.literals("p { color: #123456; }"))


if __name__ == "__main__":
    unittest.main()
