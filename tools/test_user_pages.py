"""Tests of the user pages (docs/spec/user-pages.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import json
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


class UserPagesTest(unittest.TestCase):
    def test_readme_points_to_about(self):
        """user-pages R3: the README links to the four About pages, and keeps "Follow the work" and the licence."""
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        for heading, url in (("What HERMES does", "about/"), ("Story", "about/story/"), ("Roadmap", "about/roadmap/"),
                             ("Using HERMES", "about/use/")):
            self.assertIn(f"\n## {heading}\n", readme)
            self.assertIn(f"(https://skohscripts.github.io/hermes/{url})", readme)
        self.assertIn("\n## Follow the work\n", readme)
        self.assertIn("\n## License\n", readme)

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


if __name__ == "__main__":
    unittest.main()
