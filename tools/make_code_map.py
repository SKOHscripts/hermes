"""HERMES code map (docs/spec/code-map.md): modules, declarations, imports and the specs that cite them.

One source, several outputs:

    python3 tools/make_code_map.py --index [filter]       # compact Markdown index (standard output)
    python3 tools/make_code_map.py --check                # spec/code bijectivity check (CI)
    python3 tools/make_code_map.py --json map.json        # raw data

The public page is rendered by the documentation site (tools/make_site.py, docs/spec/docs-site.md R7) from `svg` and
`module_list`. Standard library only; Python sources are read with `ast`, Kotlin sources with regular expressions
(docs/spec/code-map.md § Decisions).
"""
from __future__ import annotations

import argparse
import ast
import html
import json
import pathlib
import re
import sys
from dataclasses import dataclass, field

GITHUB = "https://github.com/SKOHscripts/hermes/blob/main/"
DEFAULT_SRC = ["app", "tools"]  # plus every Gradle module (default_src)
# Directories never read, wherever they are (virtual environments, caches, build output, VCS, IDE).
SKIP_DIRS = {".git", ".venv", "venv", "__pycache__", "node_modules", "build", "dist", "_site", ".gradle", ".kotlin",
             ".idea"}
SOURCE_SUFFIXES = (".py", ".kt", ".kts")
# A backticked token ending in `.py`, `.kt` or `.kts`, optionally followed by `::name` (test or declaration), e.g.
# `app/sync.py`, `Sync.kt`, `tests/test_sync.py::test_idempotent`, `core/.../SyncTest.kt::mergesTwice`.
# A glob (`test_*.py`) or a bare extension (`.py`) is not a citation.
SPEC_TOKEN_RE = re.compile(r"`([^`\s*]*?\w\.(?:py|kts|kt))(?:::([\w.]+))?`")
# Kotlin, read line by line (no parser in the standard library). A declaration: optional annotations on the same line,
# modifiers, then the kind and the name; a receiver (`fun Foo.bar`) or type parameters (`fun <T> baz`) are skipped.
KT_PACKAGE_RE = re.compile(r"^package\s+([\w.]+)")
KT_IMPORT_RE = re.compile(r"^import\s+([\w.]+(?:\.\*)?)")
KT_DECL_RE = re.compile(
    r"^(\s*)(?:@[\w.]+(?:\([^)]*\))?\s+)*"
    r"((?:(?:public|internal|private|protected|data|sealed|enum|abstract|open|value|inline|expect|actual|const|"
    r"annotation|operator|infix|suspend|tailrec|external|lateinit|override|fun)\s+)*)"
    r"(class|interface|object|fun|val|var|typealias)\s+"
    r"(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?([A-Za-z_]\w*)"
)
KT_LABEL_MODIFIERS = ("data", "sealed", "enum", "abstract", "value")
NOT_IMPLEMENTED_RE = re.compile(r"^Status:.*\bnot implemented\b", re.IGNORECASE | re.MULTILINE)


@dataclass
class Module:
    path: str  # relative to the repository, with "/"
    # Dotted name: app.clients.gitlab ("app.clients" for app/clients/__init__.py) in Python; package and file name in
    # Kotlin (org.hermes.core.Sync), with "@<source set>" when two source sets hold the same file (expect/actual).
    name: str
    package: str  # containing package, e.g. app.clients (the graph column)
    lines: int
    decls: list[str] = field(default_factory=list)  # "class GitLabClient", "def sync", "data class Task", "fun due"
    imports: list[str] = field(default_factory=list)  # project modules it imports, sorted
    specs: list[str] = field(default_factory=list)  # file names in docs/spec/


def is_test(path: pathlib.Path) -> bool:
    """Python: conftest.py, test_*.py, *_test.py, under tests/. Kotlin: a test source set (src/test, src/commonTest…)."""
    if path.suffix == ".py":
        return (path.name == "conftest.py" or path.name.startswith("test_") or path.stem.endswith("_test")
                or "tests" in path.parts)
    return any(part in ("test", "tests") or part.endswith("Test") for part in path.parts[:-1])


def source_files(base: pathlib.Path, suffixes: tuple[str, ...] = SOURCE_SUFFIXES) -> list[pathlib.Path]:
    """Every source file under [base] with one of [suffixes], sorted, outside SKIP_DIRS."""
    return sorted(p for p in base.rglob("*") if p.suffix in suffixes and p.is_file()
                  and not SKIP_DIRS.intersection(p.relative_to(base).parts[:-1]))


def py_files(base: pathlib.Path) -> list[pathlib.Path]:
    return source_files(base, (".py",))


def default_src(root: pathlib.Path) -> list[str]:
    """DEFAULT_SRC, then every Gradle module: a top-level directory with a build.gradle.kts."""
    gradle = sorted(p.parent.name for p in root.glob("*/build.gradle.kts"))
    return DEFAULT_SRC + [g for g in gradle if g not in DEFAULT_SRC]


def count_lines(text: str) -> int:
    return text.count("\n") + (0 if text.endswith("\n") or not text else 1)


def top_level_names(tree: ast.Module) -> dict[str, int]:
    """Top-level classes and functions, plus `Class.method`, for `::name` references, with their line."""
    names = {}
    for node in tree.body:
        if isinstance(node, (ast.ClassDef, ast.FunctionDef, ast.AsyncFunctionDef)):
            names[node.name] = node.lineno
            if isinstance(node, ast.ClassDef):
                names.update({f"{node.name}.{n.name}": n.lineno for n in node.body
                              if isinstance(n, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef))})
    return names


def kotlin_names(text: str) -> dict[str, int]:
    """Every declared name of a Kotlin file, at any depth (a test method is nested in its class), with its line; a
    name nested under a top-level class is also given as `Class.name`. First occurrence wins."""
    names: dict[str, int] = {}
    outer = None
    for number, line in enumerate(text.splitlines(), 1):
        if not (m := KT_DECL_RE.match(line)):
            if line[:1].strip() and not line.startswith(("@", "//", "/*", "*")):
                outer = None  # another top-level statement ends the class scope
            continue
        indent, kind, name = m.group(1), m.group(3), m.group(4)
        names.setdefault(name, number)
        if not indent:
            outer = name if kind in ("class", "interface", "object") else None
        elif outer:
            names.setdefault(f"{outer}.{name}", number)
    return names


def names_in(file: pathlib.Path) -> dict[str, int]:
    """Names a `::name` citation may point to in [file], with their line (none for a .kts script)."""
    text = file.read_text(encoding="utf-8")
    if file.suffix == ".py":
        return top_level_names(ast.parse(text))
    return kotlin_names(text) if file.suffix == ".kt" else {}


def read_kotlin(text: str) -> tuple[str, list[str], list[str]]:
    """(package, top-level declarations that are not private, imports) of a Kotlin file."""
    package, decls, imports = "", [], []
    for line in text.splitlines():
        if not package and (m := KT_PACKAGE_RE.match(line)):
            package = m.group(1)
        elif m := KT_IMPORT_RE.match(line):
            imports.append(m.group(1))
        elif (m := KT_DECL_RE.match(line)) and not m.group(1):
            modifiers = m.group(2).split()
            if "private" in modifiers:
                continue
            label = " ".join([w for w in modifiers if w in KT_LABEL_MODIFIERS] + [m.group(3), m.group(4)])
            if label not in decls:
                decls.append(label)
    return package, decls, imports


def declarations(tree: ast.Module) -> list[str]:
    """Public top-level declarations, in source order (a leading underscore means private)."""
    kinds = {ast.ClassDef: "class", ast.FunctionDef: "def", ast.AsyncFunctionDef: "async def"}
    return [f"{kinds[type(n)]} {n.name}" for n in tree.body if type(n) in kinds and not n.name.startswith("_")]


def raw_imports(tree: ast.Module, module: str, is_package: bool) -> set[tuple[str, str | None]]:
    """(name, fallback) for every import anywhere in the module (function-level imports included).

    `from pkg import name` imports either the module pkg.name or an attribute of pkg: (pkg.name, pkg)."""
    package = module.split(".") if is_package else module.split(".")[:-1]
    found = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            found.update((alias.name, None) for alias in node.names)
        elif isinstance(node, ast.ImportFrom):
            if node.level:  # relative: `from ..models import X` climbs level - 1 packages
                if node.level - 1 > len(package):
                    continue
                parts = package[:len(package) - (node.level - 1)]
                base = ".".join(parts + (node.module.split(".") if node.module else []))
            else:
                base = node.module or ""
            found.update((f"{base}.{alias.name}", base) if alias.name != "*" else (base, None) for alias in node.names)
    return found


def read_sources(root: pathlib.Path, src: list[str]) -> list[Module]:
    """Production modules (Python and Kotlin) under the [src] directories of [root], sorted by path; tests are left
    out."""
    return sorted(read_python(root, src) + read_kotlin_sources(root, src), key=lambda m: m.path)


def read_kotlin_sources(root: pathlib.Path, src: list[str]) -> list[Module]:
    """Kotlin modules: one per `.kt` file, in the column of its package. An import `a.b.C` (or `a.b.C.member`) points
    to the files of the longest known package `a.b` that declare `C`; `a.b.*` points to every file of `a.b`."""
    found = []
    for top in src:
        base = root / top
        for kt in source_files(base, (".kt",)) if base.is_dir() else []:
            rel = kt.relative_to(root)
            if is_test(rel):
                continue
            text = kt.read_text(encoding="utf-8")
            package, decls, imports = read_kotlin(text)
            parts = rel.parts
            source_set = parts[parts.index("kotlin") - 1] if "kotlin" in parts[1:-1] else ""
            found.append((rel.as_posix(), package, kt.stem, source_set, count_lines(text), decls, imports))
    clashes = {(p, s) for p, s in [(f[1], f[2]) for f in found] if [(g[1], g[2]) for g in found].count((p, s)) > 1}
    modules, imported = [], {}
    for path, package, stem, source_set, lines, decls, imports in found:
        name = f"{package}.{stem}" if package else stem
        if (package, stem) in clashes:
            name += f"@{source_set}"
        modules.append(Module(path=path, name=name, package=package or "(default)", lines=lines, decls=decls))
        imported[name] = imports
    declared: dict[tuple[str, str], set[str]] = {}
    for m in modules:
        for decl in m.decls:
            declared.setdefault((m.package, decl.split()[-1]), set()).add(m.name)
    packages = sorted({m.package for m in modules}, key=len, reverse=True)
    for m in modules:
        resolved = set()
        for target in imported[m.name]:
            package = next((p for p in packages if target.startswith(p + ".")), None)
            if package is None:
                continue
            head = target[len(package) + 1:].split(".")[0]
            if head == "*":
                resolved |= {x.name for x in modules if x.package == package}
            else:
                resolved |= declared.get((package, head), set())
        m.imports = sorted(resolved - {m.name})
    return modules


def read_python(root: pathlib.Path, src: list[str]) -> list[Module]:
    """Python modules under the [src] directories."""
    modules: list[Module] = []
    imported: dict[str, set[str]] = {}
    for top in src:
        base = root / top
        if not base.is_dir():
            continue
        for py in py_files(base):
            if is_test(py.relative_to(root)):
                continue
            rel = py.relative_to(root)
            parts = list(rel.with_suffix("").parts)
            is_package = parts[-1] == "__init__"
            name = ".".join(parts[:-1] if is_package else parts)
            text = py.read_text(encoding="utf-8")
            tree = ast.parse(text, filename=str(rel))
            modules.append(Module(
                path=rel.as_posix(), name=name, package=name if is_package else ".".join(parts[:-1]),
                lines=count_lines(text), decls=declarations(tree),
            ))
            imported[name] = raw_imports(tree, name, is_package)
    known = sorted({m.name for m in modules}, key=len, reverse=True)
    for m in modules:
        resolved = set()
        for target, fallback in imported[m.name]:
            if target not in known and fallback is not None:
                target = fallback
            match = next((k for k in known if target == k or target.startswith(k + ".")), None)
            sibling = f"{m.package}.{target.split('.')[0]}"
            if match is None and m.package and sibling in known:
                # A script's directory is on sys.path: `import make_code_map` in tools/make_site.py is its sibling.
                full = f"{m.package}.{target}"
                match = next(k for k in known if k.startswith(sibling) and (full == k or full.startswith(k + ".")))
            if match is not None and match != m.name:
                resolved.add(match)
        m.imports = sorted(resolved)
    return modules


def spec_tokens(text: str) -> list[tuple[str, str | None]]:
    """(path token, `::name` or None) cited by a spec, in order, without duplicates; "..." abbreviations are cut."""
    tokens = []
    for path, name in SPEC_TOKEN_RE.findall(text):
        path = re.split(r"\.\.\.|…", path)[-1].lstrip("/")
        token = (path, name or None)
        if path and token not in tokens:
            tokens.append(token)
    return tokens


def read_specs(root: pathlib.Path) -> dict[str, dict]:
    """docs/spec/*.md → title, cited tokens, and whether the spec is still "not implemented"."""
    specs = {}
    spec_dir = root / "docs" / "spec"
    for md in sorted(spec_dir.glob("*.md")) if spec_dir.is_dir() else []:
        text = md.read_text(encoding="utf-8")
        title = next((line[2:].strip() for line in text.splitlines() if line.startswith("# ")), md.stem)
        specs[md.name] = {"title": title, "tokens": spec_tokens(text), "implemented": not NOT_IMPLEMENTED_RE.search(text)}
    return specs


def matches(path: str, token: str) -> bool:
    """A token is a full path, a path tail (`clients/gitlab.py`) or a bare file name (`gitlab.py`)."""
    return path == token or path.endswith("/" + token)


def link_specs(modules: list[Module], specs: dict[str, dict]) -> None:
    for m in modules:
        m.specs = [name for name, spec in specs.items() if any(matches(m.path, t) for t, _ in spec["tokens"])]


def build(root: pathlib.Path, src: list[str] | None = None) -> tuple[list[Module], dict[str, dict]]:
    modules = read_sources(root, src or default_src(root))
    specs = read_specs(root)
    link_specs(modules, specs)
    return modules, specs


# ---- Bijectivity check ----------------------------------------------------------------------------------------------

def check(root: pathlib.Path, modules: list[Module], specs: dict[str, dict]) -> tuple[list[str], list[str]]:
    """(errors, warnings). Error: an implemented spec cites a `.py`, `.kt` or `.kts` file, or a `::name` in it, that
    does not exist. Warning: a production module that no spec cites."""
    files = {p.relative_to(root).as_posix(): p for p in source_files(root)}
    names_cache: dict[str, dict[str, int]] = {}

    def names(path: str) -> dict[str, int]:
        if path not in names_cache:
            names_cache[path] = names_in(files[path])
        return names_cache[path]

    errors = []
    for spec_name, spec in specs.items():
        if not spec["implemented"]:
            continue  # cites code to come; checked once its Status says it is implemented
        for token, name in spec["tokens"]:
            hits = [p for p in files if matches(p, token)]
            if not hits:
                errors.append(f"docs/spec/{spec_name}: `{token}` matches no file")
            elif name and not any(name in names(p) for p in hits):
                errors.append(f"docs/spec/{spec_name}: `{token}::{name}` not found in {', '.join(hits)}")
    # An __init__.py that declares nothing only re-exports: it carries no behaviour to specify.
    warnings = [f"{m.path}: cited by no spec" for m in modules
                if not m.specs and (m.decls or not m.path.endswith("__init__.py"))]
    return errors, warnings


# ---- Markdown index --------------------------------------------------------------------------------------------------

def index(modules: list[Module], query: str | None = None) -> str:
    """Compact Markdown, one section per package; [query] filters on the dotted name or the path."""
    shown = [m for m in modules if not query or query in m.name or query in m.path]
    packages = sorted({m.package for m in shown})
    out = [f"# Code map ({len(packages)} packages, {len(shown)} modules)" + (f" · filter \"{query}\"" if query else "")]
    for package in packages:
        members = [m for m in shown if m.package == package]
        out += ["", f"## {package} · {len(members)} modules, {sum(m.lines for m in members)} lines"]
        for m in members:
            decls = ", ".join(m.decls[:8]) + (" …" if len(m.decls) > 8 else "")
            imports = f" · imports {', '.join(m.imports)}" if m.imports else ""
            spec = f" · specs {', '.join(m.specs)}" if m.specs else " · no spec"
            out.append(f"- `{m.path}` ({m.lines})" + (f" {decls}" if decls else "") + imports + spec)
    return "\n".join(out) + "\n"


# ---- Data and rendering ----------------------------------------------------------------------------------------------

def data(modules: list[Module], specs: dict[str, dict], stamp: str | None) -> dict:
    return {
        "stamp": stamp,
        "packages": sorted({m.package for m in modules}),
        "specs": {name: spec["title"] for name, spec in specs.items()},
        "modules": [{"id": m.name, "path": m.path, "package": m.package, "lines": m.lines, "decls": m.decls,
                     "imports": m.imports, "specs": m.specs} for m in modules],
    }


BOX_W, BOX_H, GAP_Y, COL_W, PAD = 200, 26, 8, 260, 20


def layout(model: dict) -> tuple[dict[str, tuple[int, int]], int, int]:
    """Position (x, y) of each module: one column per package, modules sorted by name."""
    pos, height = {}, 0
    for c, package in enumerate(model["packages"]):
        column = sorted((m for m in model["modules"] if m["package"] == package), key=lambda m: m["id"])
        for r, m in enumerate(column):
            pos[m["id"]] = (PAD + c * COL_W, PAD + 30 + r * (BOX_H + GAP_Y))
        height = max(height, PAD + 30 + len(column) * (BOX_H + GAP_Y))
    width = PAD * 2 + max(len(model["packages"]) - 1, 0) * COL_W + BOX_W
    return pos, width, height + PAD


def label(module: dict) -> str:
    """The module name inside its column: `gitlab` in column app.clients, `app.clients` for a package itself."""
    name = module["id"][len(module["package"]) + 1:] if module["id"] != module["package"] else "__init__"
    return name if len(name) <= 26 else "…" + name[-25:]


def svg(model: dict) -> str:
    pos, width, height = layout(model)
    parts = [f'<svg id="graph" viewBox="0 0 {width} {height}" width="{width}" height="{height}" role="img" '
             f'aria-label="Module dependency graph">']
    for c, package in enumerate(model["packages"]):
        parts.append(f'<text class="col" x="{PAD + c * COL_W}" y="{PAD + 12}">{html.escape(package)}</text>')
    for m in model["modules"]:
        x1, y1 = pos[m["id"]]
        for d in m["imports"]:
            x2, y2 = pos[d]
            a, b = y1 + BOX_H / 2, y2 + BOX_H / 2
            if x2 < x1:  # towards a column on the left: from the left edge of the source to the right edge of the target
                sx, ex = x1, x2 + BOX_W
                mid = (sx + ex) / 2
                path = f"M{sx},{a} C{mid},{a} {mid},{b} {ex},{b}"
            else:  # same column (or to the right): an arc on the right, bounded by the gap between two columns
                sx, ex = x1 + BOX_W, x2 + BOX_W
                bulge = max(sx, ex) + min(COL_W - BOX_W - 8, 16 + abs(b - a) / 12)
                path = f"M{sx},{a} C{bulge},{a} {bulge},{b} {ex},{b}"
            parts.append(f'<path class="edge" data-from="{m["id"]}" data-to="{d}" d="{path}"/>')
    for m in model["modules"]:
        x, y = pos[m["id"]]
        parts.append(
            f'<g class="node" data-id="{m["id"]}" tabindex="0" role="button" aria-label="{html.escape(m["id"])}">'
            f'<rect x="{x}" y="{y}" width="{BOX_W}" height="{BOX_H}" rx="6"/>'
            f'<text x="{x + 10}" y="{y + 17}">{html.escape(label(m))}</text></g>'
        )
    parts.append("</svg>")
    return "".join(parts)


def module_list(model: dict, spec_href=lambda s: f"{GITHUB}docs/spec/{s}", file_href=lambda p: f"{GITHUB}{p}") -> str:
    """One folding block per module: file, declarations, imports, specs. The site passes its own links."""
    out = []
    for m in model["modules"]:
        specs = " ".join(f'<a href="{html.escape(spec_href(s))}">{html.escape(model["specs"].get(s, s))}</a>'
                         for s in m["specs"])
        imports = ", ".join(html.escape(i) for i in m["imports"])
        text = html.escape((m["id"] + " " + m["path"] + " " + " ".join(m["decls"])).lower())
        out.append(
            f'<details class="mod" id="{html.escape(m["id"])}" data-id="{html.escape(m["id"])}" data-text="{text}">'
            f'<summary><strong>{html.escape(m["id"])}</strong> <span class="meta">{m["lines"]} lines</span></summary>'
            f'<p class="row"><span class="k">File</span> <a href="{html.escape(file_href(m["path"]))}">{html.escape(m["path"])}</a></p>'
            + (f'<p class="row"><span class="k">Declares</span> {html.escape(", ".join(m["decls"]))}</p>' if m["decls"] else "")
            + (f'<p class="row"><span class="k">Imports</span> {imports}</p>' if imports else "")
            + f'<p class="row"><span class="k">Specs</span> {specs or "<span class=none>none</span>"}</p></details>'
        )
    return "".join(out)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=pathlib.Path, default=pathlib.Path(__file__).resolve().parents[1])
    parser.add_argument("--src", nargs="+", help="source directories, relative to --root (default: app, tools and "
                        "every Gradle module)")
    parser.add_argument("--index", nargs="?", const="", metavar="FILTER", help="Markdown index, filtered by name or path")
    parser.add_argument("--check", action="store_true", help="fail when a spec cites code that does not exist")
    parser.add_argument("--json", type=pathlib.Path, help="write the data")
    parser.add_argument("--stamp", help="commit recorded in the data")
    args = parser.parse_args(argv)
    modules, specs = build(args.root, args.src)
    status = 0
    if args.index is not None:
        sys.stdout.write(index(modules, args.index or None))
    if args.check:
        errors, warnings = check(args.root, modules, specs)
        # shortcut: modules without a spec only warn; they become errors with the traceability check (#26,
        # docs/spec/code-map.md § Decisions).
        for line in warnings:
            print(f"warning: {line}", file=sys.stderr)
        for line in errors:
            print(f"error: {line}", file=sys.stderr)
        print(f"code map check: {len(errors)} error(s), {len(warnings)} module(s) without spec", file=sys.stderr)
        status = 1 if errors else 0
    if args.json:
        model = data(modules, specs, args.stamp)
        args.json.write_text(json.dumps(model, ensure_ascii=False, indent=1, sort_keys=True) + "\n", encoding="utf-8")
    if args.index is None and not (args.check or args.json):
        parser.print_help()
    return status


if __name__ == "__main__":
    sys.exit(main())
