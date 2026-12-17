"""Tests of the user pages (docs/spec/user-pages.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import pathlib
import unittest


class UserPagesTest(unittest.TestCase):
    def test_readme_points_to_about(self):
        """user-pages R3: the README links to the four About pages, and keeps "Follow the work" and the licence."""
        readme = (pathlib.Path(__file__).resolve().parents[1] / "README.md").read_text(encoding="utf-8")
        for heading, url in (("What HERMES does", "about/"), ("Story", "about/story/"), ("Roadmap", "about/roadmap/"),
                             ("Using HERMES", "about/use/")):
            self.assertIn(f"\n## {heading}\n", readme)
            self.assertIn(f"(https://skohscripts.github.io/hermes/{url})", readme)
        self.assertIn("\n## Follow the work\n", readme)
        self.assertIn("\n## License\n", readme)


if __name__ == "__main__":
    unittest.main()
