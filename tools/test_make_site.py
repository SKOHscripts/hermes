"""Tests of the documentation site (docs/spec/docs-site.md): python3 -m unittest discover -s tools -p 'test_*.py'.

Needs the pinned dependencies: pip install --require-hashes -r tools/requirements-site.txt."""
import contextlib
import io
import json
import pathlib
import re
import tempfile
import unittest

import make_site as ms

STAMP = "0123456789abcdef0123456789abcdef01234567"
DATE = "2026-12-04"

SYNC_SPEC = """# Sync

_Role: keep work items in step. Files covered: `app/sync.py`. Tests: `tests/test_sync.py`._

Status: implemented on 2026-12-01. Ticket: #12.

## 1. Business need

### Problem and goal

Items drift. See the [plan](../plan/README.md) and the [guards](../inventory/guards.md#features).

### Requirements

- **R1.** When a sync runs, HERMES writes every changed item once (GRD-01).
- **R2.** HERMES never deletes an item. It follows R1 and `next.md` R1.
- **R3.** HERMES logs each run.

### Success criteria

- R1: `tests/test_sync.py::test_writes_once`.
- R2: `tests/test_sync.py::test_never_deletes`.

## 2. Technical solution

### Design

`app/sync.py::sync` calls `app/models.py`. Code blocks are never rewritten:

```
sync R1 GRD-01 #12 `app/sync.py`
```

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `app/sync.py::sync` | `tests/test_sync.py::test_writes_once` |

### Decisions and pitfalls

- **Writes are batched** (2026-11-20). One call per item would hit the rate limit.
- **No delete endpoint** (2026-12-02, #3). Recorded in decision 0001.
- **Undated rule**. Kept for history.
"""


class SiteTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.tmp.name)
        self.write("README.md", '<p align="center"><img src="assets/logo.svg" alt=""></p>\n\n# HERMES\n\n'
                   "> [!WARNING]\n> **Early.** Nothing to install.\n\nHERMES steers IT products.\n\n"
                   "## Follow the work\n\n- [Specifications](docs/spec/README.md)\n")
        self.write("assets/logo.svg", '<svg xmlns="http://www.w3.org/2000/svg"/>\n')
        self.write("docs/about/index.md", "# What HERMES does\n\nSee the [guards](../inventory/guards.md).\n")
        self.write("docs/about/story.md", "# Story\n\nSee [decision 0001](../decisions/0001-no-delete.md).\n")
        self.write("docs/about/roadmap.md", "# Roadmap\n\n## Where the work stands\n\n<!-- phases -->\n")
        self.write("docs/about/use.md", "# Using HERMES\n\nNothing to install yet.\n")
        self.write("docs/plan/README.md", "# Plan\n\nIssue: #1.\n\n## Phases\n\n| Phase | Status |\n|---|---|\n"
                   "| 0. Framing | in progress |\n\n### Phase 0\n\n- [Decision 0001](../decisions/0001-no-delete.md)\n")
        self.write("docs/inventory/guards.md", "# Guards (GRD)\n\nPrefix: GRD. Issue: #9.\n\n## Features\n\n"
                   "| ID | Feature | Reference source | Usage |\n|---|---|---|---|\n"
                   "| GRD-01 | Writes once | `app/clients/gitlab.py::update_issue` | ? |\n"
                   "| GRD-02 | Never deletes | `app/clients/gitlab.py` | ? |\n")
        self.write("docs/spec/README.md", "# Specifications\n\n## Index\n\n| Spec | Scope | Status |\n|---|---|---|\n"
                   "| [`sync.md`](sync.md) | Sync | implemented |\n")
        self.write("docs/spec/sync.md", SYNC_SPEC)
        self.write("docs/spec/next.md", "# Next\n\nStatus: specified on 2026-12-03, not implemented.\n\n"
                   "## 1. Business need\n\n### Requirements\n\n- **R1.** HERMES deletes nothing (GRD-02).\n\n"
                   "### Success criteria\n\n- R1: `tests/test_next.py::test_gone`.\n")
        self.write("docs/decisions/0001-no-delete.md", "# No delete\n\nStatus: accepted on 2026-12-03. Issue: #3.\n\n"
                   "## Context\n\nItems are precious.\n")
        self.write("CLAUDE.md", "# Workflow\n\n## Steps\n\nRead `sync.md` first.\n")
        self.write(".claude/skills/hermes-spec/SKILL.md", "---\nname: hermes-spec\ndescription: How to write a spec.\n"
                   "---\n\n# Writing specs\n\nNo level-2 heading here.\n")
        self.write("app/sync.py", "def sync():\n    return 0\n")
        self.write("app/models.py", "class Item:\n    pass\n")
        self.write("tests/test_sync.py", 'def test_writes_once():\n    """sync R1: one write per item."""\n\n\n'
                   "def test_never_deletes():\n    pass\n")

    def tearDown(self):
        self.tmp.cleanup()

    def write(self, path, text):
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def build(self):
        files, site = ms.build(self.root, STAMP, DATE)
        return {k: v.decode("utf-8") if not k.endswith(".woff2") else v for k, v in files.items()}, site

    def test_sections_order_and_home_counts(self):
        """docs-site R3, R4: sections in order, every source published, home with description, phases and counts."""
        files, site = self.build()
        self.assertEqual([], site.errors)
        nav = re.findall(r"<summary>([^<]+)</summary>|class=\"single\"><a [^>]*>([^<]+)</a>", files["index.html"])
        self.assertEqual(["Overview", "About", "Plan", "Inventory", "Specifications", "Decisions", "Traceability",
                          "Code map", "Contributor guide"], [a or b for a, b in nav])
        for page in ["plan/", "inventory/guards/", "spec/", "spec/sync/", "spec/next/", "decisions/",
                     "decisions/0001-no-delete/", "traceability/", "code/", "guide/", "guide/hermes-spec/"]:
            self.assertIn(page + "index.html", files)
        home = files["index.html"]
        self.assertIn("HERMES steers IT products.", home)
        self.assertIn('class="callout warning"', home)
        self.assertNotIn("Follow the work", home)
        self.assertIn("<td>0. Framing</td>", home)
        self.assertIn("2 specifications: <strong>1</strong> implemented, <strong>1</strong> specified", home)
        # A spec missing from the index is published last, with a warning.
        self.assertEqual(["docs/spec/next.md: missing from the index of docs/spec/README.md"], site.warnings)
        self.assertLess(files["index.html"].index("spec/sync/"), files["index.html"].index("spec/next/"))
        skill = files["guide/hermes-spec/index.html"]
        self.assertIn("<h1>hermes-spec</h1>", skill)
        self.assertIn('<p class="lead">How to write a spec.</p>', skill)
        self.assertNotIn("name: hermes-spec", skill)

    def test_about_section(self):
        """user-pages R1, R2: four About pages after Overview, in order, the roadmap with the phases, home links."""
        files, site = self.build()
        self.assertEqual([], site.errors)
        about = re.search(r"<summary>About</summary><ul>(.*?)</ul>", files["index.html"]).group(1)
        self.assertEqual([("about/", "What HERMES does"), ("about/story/", "Story"), ("about/roadmap/", "Roadmap"),
                          ("about/use/", "Using HERMES")], re.findall(r'<a href="([^"]+)"[^>]*>([^<]+)</a>', about))
        self.assertIn("<h1>What HERMES does</h1>", files["about/index.html"])
        self.assertIn('<a href="../inventory/guards/">guards</a>', files["about/index.html"])
        self.assertIn('<a href="../../decisions/0001-no-delete/">decision 0001</a>', files["about/story/index.html"])
        self.assertIn("<td>0. Framing</td>", files["about/roadmap/index.html"])
        self.assertNotIn("phases --", files["about/roadmap/index.html"])
        # The home page: the About pages right under the description, before the phases.
        home = files["index.html"]
        main = home[home.index('id="content"'):]
        for href in ("about/", "about/story/", "about/roadmap/", "about/use/"):
            self.assertIn(f'<a href="{href}">', main)
        self.assertLess(main.index("HERMES steers IT products."), main.index('<a href="about/">'))
        self.assertLess(main.index('<a href="about/use/">'), main.index('id="phases"'))

    def test_about_broken_link(self):
        """user-pages R4, R1: a broken link in an About page, or a missing About page, fails the build with its path."""
        self.write("docs/about/use.md", "# Using HERMES\n\nSee [gone](gone.md).\n")
        (self.root / "docs/about/story.md").unlink()
        _, site = self.build()
        self.assertIn("docs/about/use.md:3: link to gone.md: docs/about/gone.md does not exist", site.errors)
        self.assertIn("docs/about/story.md:1: missing: the About section needs it (user-pages.md R1)", site.errors)

    def test_readme_points_to_about(self):
        """user-pages R3: the README links to the four About pages, and keeps "Follow the work" and the licence."""
        readme = (pathlib.Path(ms.__file__).resolve().parents[1] / "README.md").read_text(encoding="utf-8")
        for heading, url in (("What HERMES does", "about/"), ("Story", "about/story/"), ("Roadmap", "about/roadmap/"),
                             ("Using HERMES", "about/use/")):
            self.assertIn(f"\n## {heading}\n", readme)
            self.assertIn(f"(https://skohscripts.github.io/hermes/{url})", readme)
        self.assertIn("\n## Follow the work\n", readme)
        self.assertIn("\n## License\n", readme)

    def test_decision_status_badge(self):
        """docs-site R5: the status line becomes a badge on the decision page and in the register."""
        files, _ = self.build()
        page = files["decisions/0001-no-delete/index.html"]
        self.assertIn('<h1>No delete<span class="badge ok">accepted</span></h1>', page)
        self.assertNotIn("Status: accepted", page)
        self.assertIn('<span class="badge ok">accepted</span>', files["decisions/index.html"])
        self.assertIn('<span class="badge ok">implemented</span>', files["spec/sync/index.html"])
        self.assertIn('<span class="badge info">specified</span>', files["spec/next/index.html"])

    def test_page_layout_sidebar_toc_footer(self):
        """docs-site R6: top bar, sidebar with the current page, "On this page", footer with edit link and stamp."""
        files, _ = self.build()
        page = files["spec/sync/index.html"]
        self.assertIn('<a class="skip" href="#content">Skip to content</a>', page)
        self.assertIn('<a class="brand" href="../../">', page)
        self.assertIn('id="search"', page)
        self.assertIn('<a class="repo" href="https://github.com/SKOHscripts/hermes">', page)
        self.assertIn('<details open><summary>Specifications</summary>', page)
        self.assertIn('<a href="../../spec/sync/" aria-current="page">Sync</a>', page)
        self.assertEqual(1, page.count('aria-current="page"'))
        self.assertIn('<li class="l2"><a href="#1-business-need">1. Business need</a></li>', page)
        self.assertIn('<li class="l3"><a href="#requirements">Requirements</a></li>', page)
        self.assertIn('<a href="https://github.com/SKOHscripts/hermes/edit/main/docs/spec/sync.md">Edit this page</a>',
                      page)
        self.assertIn('Generated from <a href="https://github.com/SKOHscripts/hermes/commit/' + STAMP
                      + '"><code>0123456</code></a> on 2026-12-04.', page)
        self.assertNotIn('class="toc"', files["guide/hermes-spec/index.html"])  # no level-2 heading
        self.assertIn('aria-controls="sidebar"', page)  # menu button at phone width

    def test_anchors_for_headings_requirements_and_features(self):
        """docs-site R8: heading anchors with a link, `rn` for requirements, one anchor per feature."""
        files, _ = self.build()
        page = files["spec/sync/index.html"]
        self.assertIn('<h3 id="problem-and-goal">Problem and goal<a class="anchor" href="#problem-and-goal" '
                      'aria-label="Link to this section"></a></h3>', page)
        for n in (1, 2, 3):
            self.assertIn(f'<li id="r{n}">', page)
        self.assertIn('<tr id="grd-01">', files["inventory/guards/index.html"])
        self.assertIn('<li id="decision-writes-are-batched">', page)

    def test_code_map_links_to_spec_pages(self):
        """docs-site R7: the code map is a page of the site and its spec links go to the site pages."""
        files, _ = self.build()
        page = files["code/index.html"]
        self.assertIn('<svg id="graph"', page)
        self.assertIn('<a href="../spec/sync/">Sync</a>', page)
        self.assertNotIn("blob/main/docs/spec/", page)
        self.assertIn(f'<a href="https://github.com/SKOHscripts/hermes/blob/{STAMP}/app/sync.py">', page)
        self.assertIn('<script type="application/json" id="code-data">', page)
        self.assertIn('<details open><summary>Specifications</summary>', files["spec/sync/index.html"])

    def test_decision_register_rows_and_order(self):
        """docs-site R9: decision files and "Decisions and pitfalls" entries, newest first, undated last."""
        files, _ = self.build()
        rows = re.findall(r'<tr data-text="[^"]*"><td class="num">([^<]+)</td><td><a href="([^"]+)">([^<]+)</a>',
                          files["decisions/index.html"])
        self.assertEqual([
            ("2026-12-03", "../decisions/0001-no-delete/", "0001 No delete"),
            ("2026-12-02", "../spec/sync/#decision-no-delete-endpoint", "No delete endpoint"),
            ("2026-11-20", "../spec/sync/#decision-writes-are-batched", "Writes are batched"),
            ("undated", "../spec/sync/#decision-undated-rule", "Undated rule"),
        ], rows)
        self.assertIn('data-filter="register"', files["decisions/index.html"])
        # An empty decisions folder still gives the section.
        (self.root / "docs/decisions/0001-no-delete.md").unlink()
        (self.root / "docs/plan/README.md").write_text("# Plan\n\n## Phases\n\nNone.\n", encoding="utf-8")
        files, _ = self.build()
        self.assertIn("<p>No decision yet.</p>", files["decisions/index.html"])

    def test_traceability_gaps(self):
        """docs-site R10: feature → requirement → test → code, gaps in words."""
        files, _ = self.build()
        page = files["traceability/index.html"]
        row = re.search(r'<tr><td class="num"><a href="../inventory/guards/#grd-01">GRD-01</a>.*?</tr>', page).group(0)
        self.assertIn('<a href="../spec/sync/#r1">sync R1</a>', row)
        self.assertIn("tests/test_sync.py::test_writes_once", row)
        self.assertIn(f"blob/{STAMP}/app/sync.py#L1", row)
        self.assertIn('<td class="ok">none</td>', row)
        row = re.search(r'<tr><td class="num"><a href="../inventory/guards/#grd-02">GRD-02</a>.*?</tr>', page).group(0)
        self.assertIn("next R1", row)
        self.assertIn("test not found", row)
        requirements = page[page.index('id="requirements"'):]
        r2 = re.search(r'sync R2</a>.*?</tr>', requirements).group(0)
        self.assertIn("test does not cite its requirement", r2)
        r3 = re.search(r'sync R3</a>.*?</tr>', requirements).group(0)
        self.assertIn("no test", r3)
        self.assertIn("not implemented yet", re.search(r'next R1</a>.*?</tr>', requirements).group(0))
        self.assertIn("<p>2 of 2 features are cited by a requirement.</p>", page)

    def test_links_documents_code_requirements_features_issues(self):
        """docs-site R11: documents, code citations, requirement references, feature IDs and issues become links."""
        files, _ = self.build()
        page = files["spec/sync/index.html"]
        self.assertIn('<a href="../../plan/">plan</a>', page)
        self.assertIn('<a href="../../inventory/guards/#features">guards</a>', page)
        self.assertIn(f'<a class="cite" href="https://github.com/SKOHscripts/hermes/blob/{STAMP}/app/sync.py#L1">'
                      "<code>app/sync.py::sync</code></a> "
                      '<a class="map" href="../../code/#app.sync" title="app.sync in the code map">map</a>', page)
        self.assertIn('<a href="../../inventory/guards/#grd-01">GRD-01</a>', page)
        self.assertIn('<a href="https://github.com/SKOHscripts/hermes/issues/12">#12</a>', page)
        self.assertIn('It follows <a href="#r1">R1</a> and <a href="../../spec/next/"><code>next.md</code></a> '
                      '<a href="../../spec/next/#r1">R1</a>.', page)
        self.assertIn("<pre><code>sync R1 GRD-01 #12 `app/sync.py`\n</code></pre>", page)  # code blocks untouched
        self.assertIn('Read <a href="../spec/sync/"><code>sync.md</code></a> first.', files["guide/index.html"])
        self.assertIn('<a href="../decisions/0001-no-delete/">Decision 0001</a>', files["plan/index.html"])
        # Inventories cite the reference implementation: shown as code, never linked.
        self.assertIn("<code>app/clients/gitlab.py::update_issue</code>", files["inventory/guards/index.html"])

    def test_search_index_content_and_size(self):
        """docs-site R12, R13: full-text index with IDs and file names, under budget, fetched from the site."""
        files, _ = self.build()
        index = json.loads(files["search-index.json"])
        by_url = {e["u"]: e for e in index}
        self.assertEqual(["R1", "sync R1"], by_url["spec/sync/#r1"]["i"])
        self.assertEqual(["GRD-01"], by_url["inventory/guards/#grd-01"]["i"])
        self.assertIn("sync.py", by_url["spec/sync/#design"]["i"])
        self.assertIn("Items drift.", by_url["spec/sync/#problem-and-goal"]["x"])
        self.assertEqual("Specifications", by_url["spec/sync/#r1"]["s"])
        self.assertIn('fetch(root + "search-index.json")', files["site.js"])
        # On the real repository: the index and every page stay under budget.
        real, _ = ms.build(pathlib.Path(__file__).resolve().parents[1], STAMP, DATE)
        self.assertLess(len(real["search-index.json"]), 1_500_000)
        for name, content in real.items():
            if name.endswith(".html"):
                self.assertLess(len(content), 200_000, name)

    def test_output_is_deterministic(self):
        """docs-site R15: same content and stamp, same bytes."""
        first, _ = ms.build(self.root, STAMP, DATE)
        again, _ = ms.build(self.root, STAMP, DATE)
        self.assertEqual(first, again)

    def test_build_errors_with_file_and_line(self):
        """docs-site R16: broken links, unknown references, duplicates and bad decision files, with file and line."""
        self.write("docs/spec/bad.md", "# Bad\n\nStatus: implemented.\n\n### Requirements\n\n"
                   "- **R1.** See [gone](gone.md) and [anchor](sync.md#nowhere).\n"
                   "- **R1.** Twice. sync R9 and GRD-99.\n\n"
                   "`app/ghost.py` and `app/sync.py::missing`.\n")
        self.write("docs/decisions/12-short.md", "# Short\n\nStatus: accepted on 2026-12-03. Issue: #3.\n")
        self.write("docs/decisions/0002-bad-status.md", "# Bad status\n\nStatus: maybe.\n")
        (self.root / "docs/plan/binary.md").write_bytes(b"\xff\xfe# not utf-8\n")
        _, site = self.build()
        self.assertEqual(sorted([
            "docs/plan/binary.md:1: not valid UTF-8",
            "docs/spec/bad.md:7: link to gone.md: docs/spec/gone.md does not exist",
            "docs/spec/bad.md:7: link to sync.md#nowhere: no anchor #nowhere in docs/spec/sync.md",
            "docs/spec/bad.md:8: R1 defined twice (first on line 7)",
            "docs/spec/bad.md:8: sync R9 does not exist",
            "docs/spec/bad.md:8: feature GRD-99 does not exist",
            "docs/spec/bad.md:10: `app/ghost.py` matches no file",
            "docs/spec/bad.md:10: `app/sync.py::missing` not found in app/sync.py",
            "docs/decisions/12-short.md:1: decision file name must be NNNN-<slug>.md",
            "docs/decisions/0002-bad-status.md:3: the first line under the title must be `Status: <proposed | accepted"
            " | rejected | superseded by NNNN> on YYYY-MM-DD. Issue: #<n>.`",
        ]), sorted(site.errors))

    def test_check_mode_writes_nothing(self):
        """docs-site R17: --check writes nothing, --out writes the site, an error writes nothing and exits 1."""
        out = self.root / "_out"
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(0, ms.main(["--root", str(self.root), "--check"]))
            self.assertFalse(out.exists())
            self.assertEqual(0, ms.main(["--root", str(self.root), "--out", str(out), "--stamp", STAMP]))
            self.assertTrue((out / "spec/sync/index.html").is_file())
            self.assertTrue((out / "fonts/LICENSE.txt").is_file())
            self.assertIn("0123456", (out / "index.html").read_text(encoding="utf-8"))
            self.write("docs/spec/broken.md", "# Broken\n\n[x](nowhere.md)\n")
            other = self.root / "_other"
            self.assertEqual(1, ms.main(["--root", str(self.root), "--out", str(other)]))
            self.assertFalse(other.exists())

    def test_no_third_party_resource(self):
        """docs-site, non-functional: no script, stylesheet, font or image from another origin."""
        files, _ = self.build()
        for name, content in files.items():
            if not name.endswith((".html", ".css", ".js")):
                continue
            for pattern in (r'<script[^>]+src="(https?:)?//', r'<link[^>]+href="(https?:)?//', r'<img[^>]+src="(https?:)?//',
                            r"url\(\s*[\"']?(https?:)?//", r"@import", r"fetch\(\s*[\"']https?:"):
                self.assertIsNone(re.search(pattern, content), f"{name}: {pattern}")
        self.assertIn("woff2", files["style.css"])
        self.assertIn("fonts/IBMPlexSans-Regular-Latin1.woff2", files)


if __name__ == "__main__":
    unittest.main()
