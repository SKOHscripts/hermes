"""Traceability check: inventory feature -> spec requirement -> test, in both directions (docs/spec/traceability.md).

    python3 tools/traceability.py check   # exit 1 on any error

Needs the wip submodule and the site's pinned dependencies (wip/tools/requirements-site.txt): it reads the documents
through the site generator's model, so the check and the traceability matrix agree on what a citation is.
"""
from __future__ import annotations

import ast
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "wip" / "tools"))
import make_code_map as cm  # noqa: E402
import make_site as ms  # noqa: E402

SPEC_LINE_RE = re.compile(r"^Prefix: .*\bSpec(?: to write)?: `([\w-]+)\.md`", re.MULTILINE)  # R2
CITE_RE = re.compile(r"^([a-z][a-z0-9]*(?:-[a-z0-9]+)*) ([RA]\d+(?:,\s*[RA]\d+)*)\s*:")  # R5
STEP_RE = re.compile(r"^A(\d+)\.")  # an acceptance step, `**A2. …**`
# A backticked name is kept with its backticks: no KDoc is found for it, so it fails R5 instead of being skipped.
TEST_FUN_RE = re.compile(r"@Test\s+(?:@\S+\s+)*(?:[a-z]+\s+)*fun\s+(\w+|`[^`]+`)")
WITHDRAWN = "(withdrawn on"


def load(root: pathlib.Path) -> ms.Site:
    """The site model of the inventories and specs only: requirements, features, status, tokens."""
    site = ms.Site(root=root, ref="main", config={**ms.DEFAULTS, "name": "", "sections": ["Inventory", "Specifications"]})
    site.files = {p.relative_to(root).as_posix(): p for p in cm.source_files(root)}
    ms.collect(site)
    ms.parse(site, ms.markdown())  # its errors are the site check's (docs-site R16), not reported here
    return site


def plain(inline) -> str:
    """Text outside code spans: a feature ID in a code span is an example."""
    return " ".join(c.content for c in inline.children or [] if c.type == "text")


def requirements(spec: ms.Doc) -> dict:
    """Requirement number -> the inline token of its first paragraph; withdrawn requirements left out."""
    found = {}
    for i, t in enumerate(spec.tokens):
        anchor = (t.attrGet("id") or "") if t.type == "list_item_open" else ""
        if anchor[:1] == "r" and anchor[1:].isdigit() and WITHDRAWN not in spec.tokens[i + 2].content:
            found[anchor[1:]] = spec.tokens[i + 2]
    return found


def steps(spec: ms.Doc) -> dict[str, list[str]]:
    """Acceptance step number -> the tests its text names."""
    found = {}
    for i, t in enumerate(spec.tokens):
        kids = [k for k in t.children or [] if k.type != "text" or k.content]
        if t.type == "inline" and len(kids) > 1 and kids[0].type == "strong_open" \
                and spec.tokens[i - 2].type == "list_item_open" and (m := STEP_RE.match(kids[1].content)):
            found[m.group(1)] = [c for c in re.findall(r"`([^`]+)`", t.content)
                                 if ms.CITATION_RE.fullmatch(c) and "::" in c]
    return found


def feature_errors(site: ms.Site) -> tuple[list[str], set[str], int]:
    """R1, R2: (errors, sources of the domain specs that exist, features cited in those domains)."""
    cited = set()
    for spec in (d for d in site.docs if d.kind == "spec"):
        for inline in requirements(spec).values():
            cited |= {"-".join(f) for f in ms.FEATURE_RE.findall(plain(inline))}
    errors, domains, covered = [], set(), 0
    for inv in (d for d in site.docs if d.kind == "inventory"):
        if not (m := SPEC_LINE_RE.search(inv.text)):
            errors.append(f"{inv.source}: no line naming its spec (Spec to write: `<file>.md`)")
            continue
        if (spec := site.spec(m.group(1))) is None:
            continue  # pending: the domain is not specified yet
        domains.add(spec.source)
        dropped = {"-".join(f) for i, t in enumerate(spec.tokens) if t.type == "inline"
                   and ms.section_of(spec.tokens, i).startswith("Out of scope") for f in ms.FEATURE_RE.findall(plain(t))}
        for fid in inv.features:
            if fid in cited or fid in dropped:
                covered += 1
            else:
                errors.append(f"{inv.source}: {fid} is cited by no requirement, nor listed out of scope in {spec.source}")
    return errors, domains, covered


def requirement_errors(site: ms.Site, domains: set[str]) -> tuple[list[str], int]:
    """R3, R4: (errors, requirements of implemented domain specs that name a test)."""
    errors, named = [], 0
    for spec in (d for d in site.docs if d.kind == "spec" and d.implemented is not False):
        stem = pathlib.PurePosixPath(spec.source).stem
        tests = ms.criteria(spec)[0]
        for n in requirements(spec):
            citations = tests.get(n, [])
            if spec.source in domains:
                if citations:
                    named += 1
                else:
                    errors.append(f"{spec.source}: R{n} names no test in its success criteria")
            # A test that does not exist is the code map check's error (code-map R3).
            errors += [f"{spec.source}: R{n} names {c}, which does not cite {stem} R{n}" for c in citations
                       if ms.test_state(site, stem, n, c) == "test does not cite its requirement"]
    return errors, named


def tests_of(site: ms.Site) -> list[tuple[str, str]]:
    """(file, name) of every test: Python test functions and methods, Kotlin functions marked @Test."""
    found = []
    for path, file in site.files.items():
        if not cm.is_test(pathlib.PurePosixPath(path)):
            continue
        if path.endswith(".py"):
            for node in ast.parse(file.read_text(encoding="utf-8")).body:
                if isinstance(node, ast.ClassDef):
                    found += [(path, f"{node.name}.{f.name}") for f in node.body
                              if isinstance(f, (ast.FunctionDef, ast.AsyncFunctionDef)) and f.name.startswith("test")]
                elif isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and node.name.startswith("test"):
                    found.append((path, node.name))
        elif path.endswith(".kt"):
            found += [(path, name) for name in TEST_FUN_RE.findall(file.read_text(encoding="utf-8"))]
    return found


def names(citation: str, path: str, name: str) -> bool:
    """Whether a `file::name` citation points to the test [name] of [path]."""
    m = ms.CITATION_RE.fullmatch(citation)
    token = re.split(r"\.\.\.|…", m.group(1))[-1].lstrip("/")
    return cm.matches(path, token) and (name == m.group(2) or name.endswith("." + m.group(2)))


def test_errors(site: ms.Site, tests: list[tuple[str, str]]) -> tuple[list[str], int]:
    """R5, R6: (errors, tests that cite their requirements)."""
    criteria: dict[str, dict] = {}
    errors, ok = [], 0
    for path, name in tests:
        where = f"{path}::{name}"
        m = CITE_RE.match(ms.test_doc(site, path, name) or "")
        if not m:
            errors.append(f'{where}: its doc does not start with "<spec> R<n>:"')
            continue
        stem, spec = m.group(1), site.spec(m.group(1))
        found = []
        for ident in re.findall(r"[RA]\d+", m.group(2)):
            if spec is None or (ident[0] == "R" and ident[1:] not in spec.reqs):
                found.append(f"{where}: cites {stem} {ident}, which does not exist")
                continue
            if ident[0] == "R":
                cited = criteria.setdefault(stem, ms.criteria(spec)[0]).get(ident[1:], [])
            elif (cited := steps(spec).get(ident[1:])) is None:
                found.append(f"{where}: cites {stem} {ident}, which does not exist")
                continue
            if not any(names(c, path, name) for c in cited):
                found.append(f"{where}: cites {stem} {ident}, which does not name it")
        errors += found
        ok += not found
    return errors, ok


def check(root: pathlib.Path = ROOT) -> tuple[list[str], str]:
    """(errors, summary line) of the repository under [root]."""
    site = load(root)
    errors, domains, covered = feature_errors(site)
    found, named = requirement_errors(site, domains)
    errors += found
    found, ok = test_errors(site, tests_of(site))
    errors += found
    errors += cm.check(root, *cm.build(root))[1]  # R7: the code map's "cited by no spec" warnings
    inventories = sum(d.kind == "inventory" for d in site.docs)
    return errors, (f"traceability: {len(domains)} of {inventories} domains specified, {covered} features cited; "
                    f"{named} requirements of implemented domain specs name a test; {ok} tests cite their requirement.")


def main(argv: list[str], root: pathlib.Path = ROOT) -> int:
    if argv[1:] != ["check"]:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    errors, summary = check(root)
    print("\n".join(errors) if errors else summary)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
