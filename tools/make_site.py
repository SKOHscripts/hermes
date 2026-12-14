"""HERMES documentation site (docs/spec/docs-site.md): specs, decisions, plan, inventory, traceability, code map and
contributor guide, rendered from the repository into one static site with a sidebar, tables of contents and search.

    python3 tools/make_site.py --out _site                     # write the site
    python3 tools/make_site.py --check                         # build in memory, report errors (CI)
    python3 tools/make_site.py --out _site --stamp "$GITHUB_SHA"

Needs markdown-it-py and mdit-py-plugins (tools/requirements-site.txt). Local preview:
`python3 tools/make_site.py --out _site && python3 -m http.server -d _site`.
"""
from __future__ import annotations

import argparse
import ast
import datetime
import html
import json
import pathlib
import posixpath
import re
import sys
from dataclasses import dataclass, field

# The code map generator of the suite, from the `wip` submodule (SKOHscripts/wip docs/spec/code-map.md): one source for
# what a citation is.
WIP_TOOLS = pathlib.Path(__file__).resolve().parents[1] / "wip" / "tools"
if not (WIP_TOOLS / "make_code_map.py").is_file():
    sys.exit("make_site: wip/ is empty: run `git submodule update --init` (decision 0003 of SKOHscripts/wip)")
sys.path.insert(0, str(WIP_TOOLS))
import make_code_map as cm  # noqa: E402

from markdown_it import MarkdownIt  # noqa: E402
from markdown_it.token import Token  # noqa: E402
from mdit_py_plugins.front_matter import front_matter_plugin  # noqa: E402
from mdit_py_plugins.tasklists import tasklists_plugin  # noqa: E402

REPO = "https://github.com/SKOHscripts/hermes"
SITE_DIR = pathlib.Path(__file__).resolve().parent / "site"
SECTIONS = ["Overview", "About", "Plan", "Inventory", "Specifications", "Decisions", "Traceability", "Code map",
            "Contributor guide"]
# The user pages (user-pages.md R1), in this order: source in docs/about/, site path, sidebar label.
ABOUT = [("index", "about/", "What HERMES does"), ("story", "about/story/", "Story"),
         ("roadmap", "about/roadmap/", "Roadmap"), ("use", "about/use/", "Using HERMES")]
# Replaced in docs/about/roadmap.md by the phases table of the plan (user-pages.md, business rules).
PHASES_MARKER = "<!-- phases -->"
SKILLS = ["spec", "commit", "monte-carlo"]  # the shared skills of the suite, copies of wip

FEATURE_RE = re.compile(r"\b([A-Z]{3})-(\d{2})\b")
PREFIX_RE = re.compile(r"^Prefix: ([A-Z]{3})\b", re.MULTILINE)
DECISION_NAME_RE = re.compile(r"^(\d{4})-[a-z0-9]+(?:-[a-z0-9]+)*\.md$")
DECISION_STATUS_RE = re.compile(
    r"^Status: (proposed|accepted|rejected|superseded by (\d{4})) on (\d{4}-\d{2}-\d{2})\. Issue: #(\d+)\.$")
DATE_RE = re.compile(r"\b(\d{4}-\d{2}-\d{2})\b")
REQ_LEAD_RE = re.compile(r"^R(\d+)\.$")
# In running text: `<spec> Rn`, a bare `Rn` (inside a spec), a feature ID, `#n`. Code spans are never touched.
TEXT_REF_RE = re.compile(r"(?P<spec>\b[a-z][a-z0-9]*(?:-[a-z0-9]+)* R(?P<specreq>\d+)\b)|(?P<req>\bR(?P<reqn>\d+)\b)"
                         r"|(?P<feature>\b[A-Z]{3}-\d{2}\b)|(?P<issue>(?<![\w&/#])#(?P<issuen>\d+)\b)")
AFTER_SPEC_RE = re.compile(r"^(\s+)R(\d+)\b")  # " R3" right after a backticked `code-map.md`
CITATION_RE = re.compile(r"([^`\s*]*?\w\.(?:py|kts|kt))(?:::([\w.]+))?")
SUCCESS_REQS_RE = re.compile(r"^(R\d+(?:(?:,\s*|\s+and\s+|\s+to\s+)R\d+)*)\s*:")
ALERT_RE = re.compile(r"^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*")
BADGES = {"implemented": "ok", "specified": "info", "accepted": "ok", "proposed": "warn", "rejected": "bad",
          "superseded": "neu"}


# ---- Model -----------------------------------------------------------------------------------------------------------

@dataclass
class Doc:
    source: str  # path in the repository ("docs/spec/code-map.md"); a folder or a generator for generated pages
    url: str  # site path: "" (home), "spec/code-map/"
    section: str
    title: str
    kind: str  # home, about, plan, inventory, spec-index, spec, decision, register, traceability, code, guide
    nav: str = ""  # label in the sidebar (the title by default)
    text: str = ""  # Markdown
    lead: str = ""  # plain text under the title
    badge: str = ""  # status shown next to the title
    date: str = ""
    prefix: str = ""  # inventory: feature prefix
    implemented: bool = False  # spec
    cites_code: bool = True  # inventories cite the reference implementation, another repository
    tokens: list = field(default_factory=list)
    anchors: set = field(default_factory=set)
    reqs: dict = field(default_factory=dict)  # requirement number -> line
    features: dict = field(default_factory=dict)  # feature ID -> line
    body: str = ""  # rendered HTML
    toc: list = field(default_factory=list)  # (level, anchor, text)
    search: list = field(default_factory=list)  # search index entries


@dataclass
class Site:
    root: pathlib.Path
    ref: str  # commit (or "main") for links to code
    docs: list = field(default_factory=list)
    errors: list = field(default_factory=list)
    warnings: list = field(default_factory=list)
    modules: list = field(default_factory=list)
    specs: dict = field(default_factory=dict)  # code map's specs
    files: dict = field(default_factory=dict)  # repository source files: path -> pathlib.Path
    names: dict = field(default_factory=dict)  # path -> {name: line}

    def by_source(self, source: str) -> Doc | None:
        return next((d for d in self.docs if d.source == source), None)

    def spec(self, stem: str) -> Doc | None:
        return self.by_source(f"docs/spec/{stem}.md")

    def inventory(self, prefix: str) -> Doc | None:
        return next((d for d in self.docs if d.kind == "inventory" and d.prefix == prefix), None)

    def error(self, doc: Doc, line: int | None, message: str) -> None:
        self.errors.append(f"{doc.source}:{line or 1}: {message}")

    def names_of(self, path: str) -> dict[str, int]:
        if path not in self.names:
            self.names[path] = cm.names_in(self.files[path])
        return self.names[path]


def markdown() -> MarkdownIt:
    md = MarkdownIt("commonmark", {"html": False}).enable("table").use(front_matter_plugin).use(tasklists_plugin)
    md.add_render_rule("table_open", lambda self, tokens, idx, options, env:
                       '<div class="table-wrap"><table' + self.renderAttrs(tokens[idx]) + ">\n")
    md.add_render_rule("table_close", lambda *_: "</table></div>\n")
    return md


def rel(from_url: str, to_url: str) -> str:
    """Relative link between two site pages, so the site works under any base path."""
    up = "../" * from_url.count("/")
    return (up + to_url) or "./"


def slug(text: str) -> str:
    text = re.sub(r"[^\w\s-]", "", text.lower()).strip()
    return re.sub(r"[\s]+", "-", text) or "section"


def unique(base: str, taken: set) -> str:
    anchor, n = base, 1
    while anchor in taken:
        anchor, n = f"{base}-{n}", n + 1
    taken.add(anchor)
    return anchor


def plain(inline: Token) -> str:
    """Text of an inline token: text and code spans, with breaks as spaces."""
    out = []
    for child in inline.children or []:
        if child.type in ("text", "code_inline"):
            out.append(child.content)
        elif child.type == "html_inline":
            out.append(re.sub(r"<[^>]+>", "", child.content))
        elif child.type in ("softbreak", "hardbreak"):
            out.append(" ")
    return "".join(out)


def line_of(token: Token) -> int | None:
    return token.map[0] + 1 if token.map else None


# ---- Collect ---------------------------------------------------------------------------------------------------------

def read(site: Site, path: pathlib.Path) -> str | None:
    try:
        return path.read_text(encoding="utf-8")
    except UnicodeDecodeError:
        site.errors.append(f"{path.relative_to(site.root).as_posix()}:1: not valid UTF-8")
        return None


def first_title(text: str, default: str) -> str:
    return next((line[2:].strip() for line in text.splitlines() if line.startswith("# ")), default)


def phases_table(plan: str) -> str:
    """The phases table of the plan (docs/plan/README.md, "## Phases"), shown on the home and roadmap pages."""
    m = re.search(r"^## Phases\n(.*?)(?=^#)", plan, re.MULTILINE | re.DOTALL)
    return m.group(1).strip() if m else ""


def collect(site: Site) -> None:
    """Every page, in sidebar order (R3)."""
    root = site.root
    add = site.docs.append
    add(Doc("README.md", "", "Overview", "HERMES documentation", "home", nav="Home"))

    plan_text = (root / "docs" / "plan" / "README.md").read_text(encoding="utf-8") \
        if (root / "docs" / "plan" / "README.md").is_file() else ""
    for name, url, nav in ABOUT:
        source = f"docs/about/{name}.md"
        if not (root / source).is_file():
            site.errors.append(f"{source}:1: missing: the About section needs it (user-pages.md R1)")
            continue
        if (text := read(site, root / source)) is not None:
            if PHASES_MARKER in text:
                text = text.replace(PHASES_MARKER, phases_table(plan_text))
            add(Doc(source, url, "About", first_title(text, nav), "about", nav=nav, text=text))

    plan_dir = root / "docs" / "plan"
    for md in sorted(plan_dir.glob("*.md"), key=lambda p: (p.name != "README.md", p.name)) if plan_dir.is_dir() else []:
        if (text := read(site, md)) is not None:
            url = "plan/" if md.name == "README.md" else f"plan/{md.stem}/"
            add(Doc(f"docs/plan/{md.name}", url, "Plan", first_title(text, md.stem), "plan", text=text))

    inv_dir = root / "docs" / "inventory"
    for md in sorted(inv_dir.glob("*.md")) if inv_dir.is_dir() else []:
        if (text := read(site, md)) is not None:
            doc = Doc(f"docs/inventory/{md.name}", f"inventory/{md.stem}/", "Inventory", first_title(text, md.stem),
                      "inventory", text=text, cites_code=False)
            if m := PREFIX_RE.search(text):
                doc.prefix = m.group(1)
            else:
                site.error(doc, 1, "inventory without a `Prefix: XXX` line")
            add(doc)

    spec_dir = root / "docs" / "spec"
    if (spec_dir / "README.md").is_file() and (text := read(site, spec_dir / "README.md")) is not None:
        add(Doc("docs/spec/README.md", "spec/", "Specifications", first_title(text, "Specifications"), "spec-index",
                nav="Index and template", text=text))
        order = re.findall(r"^\| \[`?([\w-]+\.md)`?\]\(", text, re.MULTILINE)
    else:
        order = []
    names = [p.name for p in sorted(spec_dir.glob("*.md")) if p.name != "README.md"] if spec_dir.is_dir() else []
    for name in [n for n in order if n in names] + [n for n in names if n not in order]:
        if name not in order:
            site.warnings.append(f"docs/spec/{name}: missing from the index of docs/spec/README.md")
        if (text := read(site, spec_dir / name)) is not None:
            implemented = not cm.NOT_IMPLEMENTED_RE.search(text)
            add(Doc(f"docs/spec/{name}", f"spec/{name[:-3]}/", "Specifications", first_title(text, name), "spec",
                    text=text, implemented=implemented, badge="implemented" if implemented else "specified"))

    add(Doc("docs/decisions", "decisions/", "Decisions", "Decision register", "register", nav="Register"))
    dec_dir = root / "docs" / "decisions"
    numbers: dict[str, str] = {}
    for md in sorted(dec_dir.glob("*.md")) if dec_dir.is_dir() else []:
        if (text := read(site, md)) is None:
            continue
        doc = Doc(f"docs/decisions/{md.name}", f"decisions/{md.stem}/", "Decisions", first_title(text, md.stem),
                  "decision", text=text)
        add(doc)
        if not (m := DECISION_NAME_RE.match(md.name)):
            site.error(doc, 1, "decision file name must be NNNN-<slug>.md")
            continue
        if m.group(1) in numbers:
            site.error(doc, 1, f"decision number {m.group(1)} already used by {numbers[m.group(1)]}")
        numbers[m.group(1)] = md.name
        doc.nav = f"{m.group(1)} {doc.title}"
        lines = text.splitlines()
        start = next((i for i, line in enumerate(lines) if line.startswith("# ")), -1) + 1
        index = next((i for i in range(start, len(lines)) if lines[i].strip()), None)
        status = DECISION_STATUS_RE.match(lines[index]) if index is not None else None
        if not status:
            site.error(doc, (index or start) + 1, "the first line under the title must be "
                       "`Status: <proposed | accepted | rejected | superseded by NNNN> on YYYY-MM-DD. Issue: #<n>.`")
            continue
        doc.badge, doc.date = status.group(1), status.group(3)
        if status.group(2) and not list(dec_dir.glob(f"{status.group(2)}-*.md")):
            site.error(doc, index + 1, f"superseded by {status.group(2)}, which does not exist")

    add(Doc("tools/make_site.py", "traceability/", "Traceability", "Traceability", "traceability"))
    add(Doc("wip/tools/make_code_map.py", "code/", "Code map", "Code map", "code"))

    guide = [("CLAUDE.md", "guide/")] + [(f".claude/skills/{s}/SKILL.md", f"guide/{s}/") for s in SKILLS]
    for source, url in guide:
        if (root / source).is_file() and (text := read(site, root / source)) is not None:
            doc = Doc(source, url, "Contributor guide", first_title(text, source), "guide", text=text)
            front = re.match(r"^---\n(.*?)\n---\n", text, re.DOTALL)
            if front:
                meta = dict(re.findall(r"^(\w+):\s*(.*)$", front.group(1), re.MULTILINE))
                doc.title, doc.lead = meta.get("name", doc.title), meta.get("description", "")
            add(doc)


# ---- Parse: anchors, requirements, features --------------------------------------------------------------------------

def section_of(tokens: list, i: int) -> str:
    """Text of the nearest level-3 or level-2 heading before token i."""
    for j in range(i, -1, -1):
        if tokens[j].type == "heading_open" and tokens[j].tag in ("h2", "h3"):
            return plain(tokens[j + 1])
    return ""


def parse(site: Site, md: MarkdownIt) -> None:
    for doc in site.docs:
        if not doc.text:
            continue
        tokens = md.parse(doc.text)
        # The page title is shown by the template: drop the first h1. A decision's status line becomes its badge.
        for i, t in enumerate(tokens):
            if t.type == "heading_open" and t.tag == "h1":
                del tokens[i:i + 3]
                break
        if doc.kind == "decision":
            for i, t in enumerate(tokens):
                if t.type == "inline" and t.content.startswith("Status: "):
                    del tokens[i - 1:i + 2]
                    break
        taken = doc.anchors
        for i, t in enumerate(tokens):
            if t.type == "heading_open":
                t.attrSet("id", unique(slug(plain(tokens[i + 1])), taken))
            elif t.type == "inline" and t.children:
                kids = [k for k in t.children if k.type != "text" or k.content]
                if not kids:
                    continue
                if doc.kind == "spec" and len(kids) >= 3 and kids[0].type == "strong_open" \
                        and (m := REQ_LEAD_RE.match(kids[1].content)) and tokens[i - 2].type == "list_item_open":
                    number = m.group(1)
                    if number in doc.reqs:
                        site.error(doc, line_of(t), f"R{number} defined twice (first on line {doc.reqs[number]})")
                    else:
                        doc.reqs[number] = line_of(t)
                        tokens[i - 2].attrSet("id", unique(f"r{number}", taken))
                elif doc.kind == "inventory" and tokens[i - 1].type == "td_open" and tokens[i - 2].type == "tr_open" \
                        and FEATURE_RE.fullmatch(t.content.strip()):
                    fid = t.content.strip()
                    if fid in doc.features:
                        site.error(doc, line_of(t), f"{fid} listed twice")
                    elif fid[:3] != doc.prefix:
                        site.error(doc, line_of(t), f"{fid} does not use the prefix {doc.prefix} of this inventory")
                    else:
                        doc.features[fid] = line_of(t)
                        tokens[i - 2].attrSet("id", unique(fid.lower(), taken))
                elif doc.kind == "spec" and kids[0].type == "strong_open" and tokens[i - 2].type == "list_item_open" \
                        and tokens[i - 2].level == 1 and section_of(tokens, i) == "Decisions and pitfalls":
                    tokens[i - 2].attrSet("id", unique("decision-" + slug(kids[1].content), taken))
        doc.tokens = tokens


# ---- Render: links between documents, code, requirements, features, issues (R11) ------------------------------------

def link(href: str, children: list[Token], cls: str = "") -> list[Token]:
    opening = Token("link_open", "a", 1, attrs={"href": href, **({"class": cls} if cls else {})})
    return [opening, *children, Token("link_close", "a", -1)]


def text_token(content: str) -> Token:
    return Token("text", "", 0, content=content)


def html_token(content: str) -> Token:
    return Token("html_inline", "", 0, content=content)


class Renderer:
    def __init__(self, site: Site, md: MarkdownIt):
        self.site, self.md = site, md
        self.features = {fid: d for d in site.docs if d.kind == "inventory" for fid in d.features}
        self.prefixes = {d.prefix for d in site.docs if d.kind == "inventory" and d.prefix}
        self.modules = {m.path: m for m in site.modules}

    # -- targets

    def page_link(self, doc: Doc, target: Doc, anchor: str = "") -> str:
        if target is doc:
            return f"#{anchor}" if anchor else "#"
        return rel(doc.url, target.url) + (f"#{anchor}" if anchor else "")

    def requirement(self, doc: Doc, stem: str, number: str, line: int | None) -> str | None:
        spec = self.site.spec(stem)
        if spec is None:
            return None  # not a spec name: plain words ("requirement R1")
        if number not in spec.reqs:
            self.site.error(doc, line, f"{stem} R{number} does not exist")
            return None
        return self.page_link(doc, spec, f"r{number}")

    def citation(self, doc: Doc, content: str, line: int | None) -> str | None:
        """HTML for a backticked code citation (R11), or None to leave it as code."""
        m = CITATION_RE.fullmatch(content)
        if not m or not doc.cites_code:
            return None
        token = re.split(r"\.\.\.|…", m.group(1))[-1].lstrip("/")
        hits = sorted(p for p in self.site.files if cm.matches(p, token))
        strict = doc.kind == "spec" and doc.implemented
        if not hits:
            if strict:
                self.site.error(doc, line, f"`{content}` matches no file")
            return None
        path, anchor = hits[0], ""
        if m.group(2):
            found = next(((p, self.site.names_of(p)[m.group(2)]) for p in hits if m.group(2) in self.site.names_of(p)),
                         None)
            if found is None:
                if strict:
                    self.site.error(doc, line, f"`{content}` not found in {', '.join(hits)}")
                return None
            path, anchor = found[0], f"#L{found[1]}"
        out = f'<a class="cite" href="{REPO}/blob/{html.escape(self.site.ref)}/{path}{anchor}"><code>' \
              f'{html.escape(content)}</code></a>'
        if path in self.modules:
            out += f' <a class="map" href="{rel(doc.url, "code/")}#{html.escape(self.modules[path].name)}" ' \
                   f'title="{html.escape(self.modules[path].name)} in the code map">map</a>'
        return out

    def relative(self, doc: Doc, href: str, line: int | None) -> str:
        """A relative link of the Markdown source, rewritten to its site page (or to GitHub for another file)."""
        if href.startswith("#"):
            if href[1:] and href[1:] not in doc.anchors:
                self.site.error(doc, line, f"link to #{href[1:]}, which is not an anchor of this page")
            return href
        if re.match(r"^[a-z][a-z0-9+.-]*:", href) or href.startswith("//"):
            return href
        path, _, anchor = href.partition("#")
        base = posixpath.dirname(doc.source) if doc.kind != "home" else ""
        target_path = posixpath.normpath(posixpath.join(base, path)) if path else doc.source
        target = self.site.by_source(target_path)
        if target is not None and target.kind not in ("traceability", "code"):
            if anchor and anchor not in target.anchors:
                self.site.error(doc, line, f"link to {href}: no anchor #{anchor} in {target_path}")
            return self.page_link(doc, target, anchor)
        file = self.site.root / target_path
        if target_path.startswith("..") or not file.exists():
            self.site.error(doc, line, f"link to {href}: {target_path} does not exist")
            return href
        kind = "tree" if file.is_dir() else "blob"
        return f"{REPO}/{kind}/{self.site.ref}/{target_path}" + (f"#{anchor}" if anchor else "")

    # -- passes

    def references(self, doc: Doc, content: str, line: int | None, after_spec: str | None) -> list[Token]:
        """Split a text token on requirement references, feature IDs and issue numbers."""
        out, pos = [], 0
        if after_spec and (m := AFTER_SPEC_RE.match(content)):
            href = self.requirement(doc, after_spec, m.group(2), line)
            if href:
                out += [text_token(m.group(1)), *link(href, [text_token(f"R{m.group(2)}")])]
                pos = m.end()
        for m in TEXT_REF_RE.finditer(content, pos):
            href = None
            if m.group("spec"):
                stem = m.group("spec").rsplit(" ", 1)[0]
                href = self.requirement(doc, stem, m.group("specreq"), line)
                if href is None and self.site.spec(stem) is None and doc.kind == "spec":
                    # "the R3" or "and R3": not a spec name, so maybe a bare requirement of this spec.
                    start = m.start() + len(stem) + 1
                    if m.group("specreq") in doc.reqs:
                        out += [text_token(content[pos:start]),
                                *link(f"#r{m.group('specreq')}", [text_token(content[start:m.end()])])]
                        pos = m.end()
                    continue
            elif m.group("req"):
                if doc.kind == "spec" and m.group("reqn") in doc.reqs:
                    href = f"#r{m.group('reqn')}"
            elif m.group("feature"):
                fid = m.group("feature")
                if fid[:3] in self.prefixes:
                    target = self.features.get(fid)
                    if target is None:
                        self.site.error(doc, line, f"feature {fid} does not exist")
                    else:
                        href = self.page_link(doc, target, fid.lower())
            elif m.group("issue"):
                href = f"{REPO}/issues/{m.group('issuen')}"
            if href:
                out += [text_token(content[pos:m.start()]), *link(href, [text_token(m.group(0))])]
                pos = m.end()
        if pos == 0:
            return [text_token(content)]
        out = [t for t in out if t.type != "text" or t.content]
        return out + ([text_token(content[pos:])] if content[pos:] else [])

    def inline(self, doc: Doc, token: Token) -> None:
        line, out, depth, after_spec = line_of(token), [], 0, None
        for child in token.children or []:
            spec_ref = None
            if child.type == "link_open":
                depth += 1
                child.attrSet("href", self.relative(doc, child.attrGet("href") or "", line))
                out.append(child)
            elif child.type == "link_close":
                depth -= 1
                out.append(child)
            elif child.type == "text" and depth == 0:
                out += self.references(doc, child.content, line, after_spec)
            elif child.type == "code_inline" and depth == 0:
                spec = re.fullmatch(r"([a-z0-9-]+)\.md", child.content)
                if spec and self.site.spec(spec.group(1)) is not None and doc.kind != "inventory":
                    out += link(self.page_link(doc, self.site.spec(spec.group(1))), [child])
                    spec_ref = spec.group(1)
                elif (cited := self.citation(doc, child.content, line)) is not None:
                    out.append(html_token(cited))
                else:
                    out.append(child)
            else:
                out.append(child)
            after_spec = spec_ref
        token.children = out

    def alerts(self, tokens: list) -> None:
        """GitHub alerts (`> [!WARNING]`) become callouts."""
        for i, t in enumerate(tokens):
            if t.type == "blockquote_open" and i + 2 < len(tokens) and tokens[i + 2].type == "inline":
                inline = tokens[i + 2]
                first = (inline.children or [None])[0]
                if first is not None and first.type == "text" and (m := ALERT_RE.match(first.content)):
                    t.attrSet("class", f"callout {m.group(1).lower()}")
                    first.content = first.content[m.end():]
                    inline.children[:0] = [html_token(f'<strong class="callout-title">{m.group(1).title()}</strong>'),
                                           Token("softbreak", "br", 0)]

    def render(self, doc: Doc) -> None:
        tokens = doc.tokens
        self.alerts(tokens)
        for t in tokens:
            if t.type == "inline":
                self.inline(doc, t)
        for i, t in enumerate(tokens):
            if t.type == "heading_open" and t.tag in ("h2", "h3"):
                doc.toc.append((int(t.tag[1]), t.attrGet("id"), plain(tokens[i + 1])))
            if t.type == "heading_open":
                tokens[i + 1].children.append(html_token(
                    f'<a class="anchor" href="#{t.attrGet("id")}" aria-label="Link to this section"></a>'))
        doc.body = self.md.renderer.render(tokens, self.md.options, {})
        doc.search = search_entries(doc)


# ---- Search index (R12, R13) -----------------------------------------------------------------------------------------

def search_entries(doc: Doc) -> list[dict]:
    """One entry per heading section, plus one per requirement and per feature, so that an ID lands on its line."""
    entries, current = [], {"a": "", "h": doc.title, "x": [], "i": set()}

    def flush():
        text = " ".join(" ".join(current["x"]).split())
        if text or current["a"]:
            entries.append({"u": doc.url + (f"#{current['a']}" if current["a"] else ""), "p": doc.title,
                            "s": doc.section, "h": current["h"], "x": text, "i": sorted(current["i"])})

    tokens, stem = doc.tokens, doc.source.rsplit("/", 1)[-1][:-3]
    for i, t in enumerate(tokens):
        if t.type == "heading_open":
            flush()
            current = {"a": t.attrGet("id"), "h": plain(tokens[i + 1]), "x": [], "i": set()}
        elif t.type == "inline" and not (i and tokens[i - 1].type == "heading_open"):
            words = plain(t)
            current["x"].append(words)
            for cited in re.findall(r"`([^`]+)`", t.content):
                if m := CITATION_RE.fullmatch(cited):
                    current["i"].add(m.group(1).rsplit("/", 1)[-1])
        if t.type in ("list_item_open", "tr_open") and t.attrGet("id") and \
                (t.attrGet("id").startswith("r") and t.attrGet("id")[1:].isdigit() or FEATURE_RE.fullmatch(
                    t.attrGet("id").upper())):
            depth, j, words = 0, i, []
            while j < len(tokens):
                depth += tokens[j].nesting
                if tokens[j].type == "inline":
                    words.append(plain(tokens[j]))
                j += 1
                if depth == 0:
                    break
            anchor = t.attrGet("id")
            ident = f"R{anchor[1:]}" if anchor.startswith("r") and anchor[1:].isdigit() else anchor.upper()
            ids = [ident, f"{stem} {ident}"] if ident.startswith("R") else [ident]
            entries.append({"u": f"{doc.url}#{anchor}", "p": doc.title, "s": doc.section, "h": ident,
                            "x": " ".join(" ".join(words).split()), "i": ids})
    flush()
    return entries


# ---- Generated pages -------------------------------------------------------------------------------------------------

def esc(text: str) -> str:
    return html.escape(text, quote=True)


def badge(status: str) -> str:
    key = status.split()[0] if status else ""
    return f'<span class="badge {BADGES.get(key, "neu")}">{esc(status)}</span>' if status else ""


def table(head: list[str], rows: list[str], cls: str = "") -> str:
    return (f'<div class="table-wrap"><table{f" class={chr(34)}{cls}{chr(34)}" if cls else ""}><thead><tr>'
            + "".join(f"<th>{h}</th>" for h in head) + "</tr></thead><tbody>\n" + "\n".join(rows)
            + "\n</tbody></table></div>\n")


def home(site: Site, md: MarkdownIt, renderer: Renderer) -> None:
    doc = site.docs[0]
    readme = (site.root / "README.md").read_text(encoding="utf-8") if (site.root / "README.md").is_file() else ""
    intro = readme.split("\n## ", 1)[0]
    intro = "\n".join(line for line in intro.splitlines() if not line.startswith("<"))
    plan = site.by_source("docs/plan/README.md")
    phases = phases_table(plan.text) if plan is not None else ""
    # user-pages R2: the About pages, right under the description.
    about = [f"[{d.nav}]({d.source})" for d in site.docs if d.kind == "about"]
    links = "\n\n**About HERMES:** " + " · ".join(about) + "." if about else ""
    doc.text = intro.rstrip() + links + ("\n\n## Phases\n\n" + phases + "\n" if phases else "")
    doc.tokens = md.parse(doc.text)
    taken = doc.anchors
    for i, t in enumerate(doc.tokens):
        if t.type == "heading_open":
            t.attrSet("id", unique(slug(plain(doc.tokens[i + 1])), taken))
    renderer.render(doc)
    specs = [d for d in site.docs if d.kind == "spec"]
    implemented = sum(d.implemented for d in specs)
    counts = (f"<p>{len(specs)} specifications: <strong>{implemented}</strong> implemented, "
              f"<strong>{len(specs) - implemented}</strong> specified, not implemented yet.</p>")
    cards = []
    for section in SECTIONS[1:]:
        first = next((d for d in site.docs if d.section == section), None)
        if first is None:
            continue
        count = sum(d.section == section for d in site.docs)
        cards.append(f'<li><a href="{rel(doc.url, first.url)}"><span>{esc(section)}</span>'
                     f'<span class="meta">{count} page{"s" if count > 1 else ""}</span></a></li>')
    doc.body += (f'<h2 id="specifications">Specifications<a class="anchor" href="#specifications" '
                 f'aria-label="Link to this section"></a></h2>\n{counts}\n'
                 f'<h2 id="sections">Sections<a class="anchor" href="#sections" aria-label="Link to this section"></a>'
                 f'</h2>\n<ul class="cards">{"".join(cards)}</ul>\n')
    doc.toc += [(2, "specifications", "Specifications"), (2, "sections", "Sections")]


def pitfalls(site: Site) -> list[dict]:
    """Every entry of the "Decisions and pitfalls" sections of the specs (R9)."""
    rows = []
    for spec in (d for d in site.docs if d.kind == "spec"):
        tokens = spec.tokens
        for i, t in enumerate(tokens):
            if t.type == "list_item_open" and (t.attrGet("id") or "").startswith("decision-"):
                inline = tokens[i + 2]
                kids = [k for k in inline.children if k.type != "text" or k.content]
                lead = plain(Token("inline", "", 0, children=kids[1:kids.index(
                    next(k for k in kids if k.type == "strong_close"))]))
                date = DATE_RE.search(plain(inline))
                rows.append({"date": date.group(1) if date else "", "title": lead.rstrip(". "), "status": "",
                             "url": f"{spec.url}#{t.attrGet('id')}", "where": spec.title, "where_url": spec.url})
    return rows


def register(site: Site) -> None:
    doc = next(d for d in site.docs if d.kind == "register")
    decisions = [d for d in site.docs if d.kind == "decision"]
    rows = [{"date": d.date, "title": d.nav, "status": d.badge, "url": d.url, "where": "Decision file",
             "where_url": d.url, "num": d.nav[:4]} for d in decisions]
    rows += pitfalls(site)
    for n, r in enumerate(rows):
        r["idx"] = n
    # Newest first; on the same day, the highest decision number, then the specs in their order.
    dated = sorted((r for r in rows if r["date"]), key=lambda r: (r["date"], r.get("num", ""), -r["idx"]), reverse=True)
    ordered = dated + [r for r in rows if not r["date"]]
    lines = []
    for r in ordered:
        text = esc(" ".join([r["date"], r["title"], r["status"], r["where"]]).lower())
        lines.append(f'<tr data-text="{text}"><td class="num">{esc(r["date"]) or "undated"}</td>'
                     f'<td><a href="{rel(doc.url, r["url"])}">{esc(r["title"])}</a></td><td>{badge(r["status"])}</td>'
                     f'<td><a href="{rel(doc.url, r["where_url"])}">{esc(r["where"])}</a></td></tr>')
    if not decisions:
        empty = "<p>No decision yet.</p>\n"
    else:
        empty = ""
    doc.lead = ("Every decision of the project, newest first: the decision files of docs/decisions/, and every entry "
                "of the \"Decisions and pitfalls\" section of each specification.")
    doc.body = (empty + '<p><label class="filter">Filter <input type="search" data-filter="register" '
                'placeholder="Word, date, status or specification"></label></p>\n'
                + table(["Date", "Decision", "Status", "Recorded in"], lines, "register")
                + '<p class="meta" data-filter-empty="register" hidden>No decision matches this filter.</p>\n')
    doc.search = [{"u": doc.url, "p": doc.title, "s": doc.section, "h": doc.title,
                   "x": " ".join(r["title"] for r in ordered), "i": []}]


def criteria(spec: Doc) -> tuple[dict[str, list[str]], dict[str, list[str]]]:
    """(requirement -> cited tests) from "Success criteria", (requirement -> cited code) from "Traceability"."""
    tests: dict[str, list[str]] = {}
    code: dict[str, list[str]] = {}
    tokens = spec.tokens
    for i, t in enumerate(tokens):
        if t.type != "inline":
            continue
        section = section_of(tokens, i)
        cited = [c for c in re.findall(r"`([^`]+)`", t.content) if CITATION_RE.fullmatch(c)]
        if section == "Success criteria" and tokens[i - 2].type == "list_item_open":
            m = SUCCESS_REQS_RE.match(t.content)
            if not m:
                continue
            numbers = []
            for part in re.split(r",\s*|\s+and\s+", m.group(1)):
                bounds = [int(x) for x in re.findall(r"R(\d+)", part)]
                numbers += range(bounds[0], bounds[-1] + 1)
            for n in numbers:
                tests.setdefault(str(n), []).extend(c for c in cited if "::" in c)
        elif section == "Traceability" and tokens[i - 1].type == "td_open" and tokens[i - 2].type == "tr_open":
            numbers = re.findall(r"R(\d+)", t.content)
            j = i + 3  # the next cell
            if numbers and j < len(tokens) and tokens[j].type == "inline":
                for n in numbers:
                    code.setdefault(n, []).extend(c for c in re.findall(r"`([^`]+)`", tokens[j].content)
                                                  if CITATION_RE.fullmatch(c))
    return tests, code


def test_doc(site: Site, path: str, name: str) -> str | None:
    """The docstring (Python) or KDoc (Kotlin) of a test, or None when there is none."""
    text = site.files[path].read_text(encoding="utf-8")
    if path.endswith(".py"):
        tree = ast.parse(text)
        scope = tree.body
        for part in name.split("."):
            node = next((n for n in scope if isinstance(n, (ast.ClassDef, ast.FunctionDef, ast.AsyncFunctionDef))
                         and n.name == part), None)
            if node is None:
                return None
            scope = node.body
        return ast.get_docstring(node)
    line = site.names_of(path).get(name)
    if line is None:
        return None
    lines = text.splitlines()[:line - 1]
    while lines and (not lines[-1].strip() or lines[-1].strip().startswith("@")):
        lines.pop()
    if not lines or not lines[-1].strip().endswith("*/"):
        return None
    block = []
    while lines:
        block.insert(0, lines.pop())
        if block[0].strip().startswith("/**"):
            return re.sub(r"^\s*(/\*\*|\*/|\*)\s?", "", "\n".join(block), flags=re.MULTILINE).strip(" */\n")
    return None


def test_state(site: Site, stem: str, number: str, citation: str) -> str:
    """"" when the test exists and cites its requirement, else the gap."""
    m = CITATION_RE.fullmatch(citation)
    token = re.split(r"\.\.\.|…", m.group(1))[-1].lstrip("/")
    hits = [p for p in sorted(site.files) if cm.matches(p, token) and m.group(2) in site.names_of(p)]
    if not hits:
        return "test not found"
    text = test_doc(site, hits[0], m.group(2)) or ""
    cited = re.match(rf"^{re.escape(stem)} (R\d+(?:,\s*R\d+)*)", text)
    if not cited or f"R{number}" not in re.findall(r"R\d+", cited.group(1)):
        return "test does not cite its requirement"
    return ""


def traceability(site: Site, renderer: Renderer) -> None:
    doc = next(d for d in site.docs if d.kind == "traceability")
    specs = [d for d in site.docs if d.kind == "spec"]
    found = {s.source: criteria(s) for s in specs}
    cites: dict[str, list[tuple[Doc, str]]] = {}
    for spec in specs:
        for i, t in enumerate(spec.tokens):
            if t.type == "list_item_open" and (t.attrGet("id") or "").startswith("r") and t.attrGet("id")[1:].isdigit():
                # Plain text only: a feature ID in a code span is an example, not a citation.
                words = " ".join(c.content for c in spec.tokens[i + 2].children or [] if c.type == "text")
                for fid in sorted(set(FEATURE_RE.findall(words))):
                    cites.setdefault("-".join(fid), []).append((spec, t.attrGet("id")[1:]))

    def cells(spec: Doc, number: str) -> tuple[str, str, list[str]]:
        stem = spec.source.rsplit("/", 1)[-1][:-3]
        tests, code = found[spec.source][0].get(number, []), found[spec.source][1].get(number, [])
        gaps, test_cells = [], []
        for c in tests:
            state = test_state(site, stem, number, c)
            test_cells.append((renderer.citation(doc, c, None) or f"<code>{esc(c)}</code>")
                              + (f' <span class="gap">{state}</span>' if state else ""))
            if state:
                gaps.append(state)
        if not tests:
            gaps.append("no test")
        code_html = ", ".join(renderer.citation(doc, c, None) or f"<code>{esc(c)}</code>" for c in code)
        return "<br>".join(test_cells), code_html, gaps

    def gap_cell(gaps: list[str]) -> str:
        return ('<td class="gaps">' + "<br>".join(sorted(set(gaps))) + "</td>") if gaps else '<td class="ok">none</td>'

    feature_rows = []
    for inv in (d for d in site.docs if d.kind == "inventory"):
        for fid in inv.features:
            link_feature = f'<a href="{rel(doc.url, inv.url)}#{fid.lower()}">{fid}</a>'
            reqs = cites.get(fid, [])
            if not reqs:
                feature_rows.append(f"<tr><td class=\"num\">{link_feature}</td><td>{esc(inv.title)}</td><td></td><td>"
                                    f"</td><td></td>{gap_cell(['no requirement'])}</tr>")
            for spec, number in reqs:
                stem = spec.source.rsplit("/", 1)[-1][:-3]
                tests, code, gaps = cells(spec, number)
                feature_rows.append(
                    f'<tr><td class="num">{link_feature}</td><td>{esc(inv.title)}</td><td><a href="'
                    f'{rel(doc.url, spec.url)}#r{number}">{stem} R{number}</a></td><td>{tests}</td><td>{code}</td>'
                    f"{gap_cell(gaps)}</tr>")
    req_rows = []
    for spec in specs:
        stem = spec.source.rsplit("/", 1)[-1][:-3]
        for number in spec.reqs:
            tests, code, gaps = cells(spec, number)
            if not spec.implemented:
                gaps = ["not implemented yet"]
            req_rows.append(f'<tr><td class="num"><a href="{rel(doc.url, spec.url)}#r{number}">{stem} R{number}</a>'
                            f"</td><td>{tests}</td><td>{code}</td>{gap_cell(gaps)}</tr>")
    total = sum(len(d.features) for d in site.docs if d.kind == "inventory")
    covered = sum(1 for d in site.docs if d.kind == "inventory" for f in d.features if f in cites)
    doc.lead = ("From each feature of the inventory to the requirements that cite it, the tests that prove them, and "
                "the code that implements them. Gaps are listed in words.")
    doc.toc = [(2, "features", "Features"), (2, "requirements", "Requirements")]
    doc.body = (
        f'<h2 id="features">Features<a class="anchor" href="#features" aria-label="Link to this section"></a></h2>\n'
        f"<p>{covered} of {total} features are cited by a requirement.</p>\n"
        + table(["Feature", "Inventory", "Requirement", "Tests", "Code", "Gaps"], feature_rows, "trace")
        + '<h2 id="requirements">Requirements<a class="anchor" href="#requirements" aria-label="Link to this section">'
        "</a></h2>\n<p>Every requirement of every specification, with the tests of its success criteria and the code "
        "of its traceability table.</p>\n"
        + table(["Requirement", "Tests", "Code", "Gaps"], req_rows, "trace"))
    doc.search = [{"u": doc.url, "p": doc.title, "s": doc.section, "h": doc.title, "x": doc.lead, "i": []}]


def code_page(site: Site) -> None:
    doc = next(d for d in site.docs if d.kind == "code")
    model = cm.data(site.modules, site.specs, site.ref)
    body = cm.module_list(model, spec_href=lambda s: rel(doc.url, f"spec/{s[:-3]}/"),
                          file_href=lambda p: f"{REPO}/blob/{site.ref}/{p}")
    links = {"modules": [{"id": m["id"], "imports": m["imports"]} for m in model["modules"]]}
    payload = json.dumps(links, ensure_ascii=False, sort_keys=True).replace("</", "<\\/")
    doc.lead = ("How the code is organised: one column per package, one box per module, a line for each module that "
                "imports another. Select a module to see what it imports and what imports it.")
    doc.toc = [(2, "graph", "Graph"), (2, "modules", "Modules")]
    doc.body = (
        f'<h2 id="graph">Graph<a class="anchor" href="#graph" aria-label="Link to this section"></a></h2>\n'
        f'<div class="scroll">{cm.svg(model)}</div>\n'
        f'<h2 id="modules">Modules<a class="anchor" href="#modules" aria-label="Link to this section"></a></h2>\n'
        '<p><label class="filter">Filter <input type="search" data-filter="modules" '
        'placeholder="Module, file or declaration"></label></p>\n'
        f'<section id="module-list" data-filter-target="modules">{body}</section>\n'
        f'<script type="application/json" id="code-data">{payload}</script>\n')
    doc.search = [{"u": f"{doc.url}#{m.name}", "p": doc.title, "s": doc.section, "h": m.name,
                   "x": " ".join([m.path, *m.decls]), "i": [m.path, m.path.rsplit("/", 1)[-1]]} for m in site.modules]


# ---- Page assembly ---------------------------------------------------------------------------------------------------

def sidebar(site: Site, doc: Doc) -> str:
    out = []
    for section in SECTIONS:
        pages = [d for d in site.docs if d.section == section]
        if not pages:
            continue
        here = doc.section == section
        current = ' aria-current="page"'
        items = "".join(f'<li><a href="{rel(doc.url, p.url)}"{current if p is doc else ""}>{esc(p.nav or p.title)}'
                        "</a></li>" for p in pages)
        if len(pages) == 1:
            out.append(f'<li class="single"><a href="{rel(doc.url, pages[0].url)}"'
                       + (current if pages[0] is doc else "") + f">{esc(section)}</a></li>")
        else:
            out.append(f'<li><details{" open" if here else ""}><summary>{esc(section)}</summary><ul>{items}</ul>'
                       "</details></li>")
    return "<ul>" + "".join(out) + "</ul>"


def toc(doc: Doc) -> str:
    if not any(level == 2 for level, _, _ in doc.toc):
        return ""
    items = "".join(f'<li class="l{level}"><a href="#{esc(anchor)}">{esc(text)}</a></li>'
                    for level, anchor, text in doc.toc)
    return (f'<details class="toc" open><summary class="toc-title">On this page</summary>'
            f'<nav aria-label="On this page"><ul>{items}</ul></nav></details>')


def page(site: Site, doc: Doc, template: str, date: str) -> str:
    root = rel(doc.url, "")
    root = "" if root == "./" else root
    short = site.ref[:7] if site.ref != "main" else ""
    stamp = (f'Generated from <a href="{REPO}/commit/{esc(site.ref)}"><code>{esc(short)}</code></a> on {esc(date)}.'
             if short else f"Generated from a local copy on {esc(date)}.")
    source = site.root / doc.source
    if source.is_file() and doc.kind not in ("traceability", "code"):
        edit = f'<a href="{REPO}/edit/main/{doc.source}">Edit this page</a>'
    else:
        kind = "tree" if source.is_dir() else "blob"
        edit = f'<a href="{REPO}/{kind}/main/{doc.source}">Source of this page</a>'
    header = f"<h1>{esc(doc.title)}{badge(doc.badge)}</h1>"
    if doc.lead:
        header += f'<p class="lead">{esc(doc.lead)}</p>'
    description = doc.lead or f"{doc.title}: HERMES documentation, {doc.section.lower()}."
    values = {"ROOT": root, "TITLE": esc(doc.title if doc.kind != "home" else "HERMES documentation"),
              "DESCRIPTION": esc(description), "NAV": sidebar(site, doc), "TOC": toc(doc), "HEADER": header,
              "BODY": doc.body, "EDIT": edit, "STAMP": stamp, "KIND": doc.kind, "REPO": REPO}
    return re.sub(r"@@([A-Z]+)@@", lambda m: values[m.group(1)], template)


# ---- Build -----------------------------------------------------------------------------------------------------------

def build(root: pathlib.Path, stamp: str | None = None, date: str | None = None) -> tuple[dict[str, bytes], Site]:
    """Every output file (path -> bytes) and the site with its errors and warnings."""
    site = Site(root=root, ref=stamp or "main")
    site.modules, site.specs = cm.build(root)
    site.files = {p.relative_to(root).as_posix(): p for p in cm.source_files(root)}
    md = markdown()
    collect(site)
    parse(site, md)
    renderer = Renderer(site, md)
    for doc in site.docs:
        if doc.tokens:
            renderer.render(doc)
    home(site, md, renderer)
    register(site)
    traceability(site, renderer)
    code_page(site)
    template = (SITE_DIR / "page.html").read_text(encoding="utf-8")
    date = date or datetime.date.today().isoformat()
    out: dict[str, bytes] = {}
    for doc in site.docs:
        out[doc.url + "index.html"] = page(site, doc, template, date).encode("utf-8")
    index = [entry for doc in site.docs for entry in doc.search]
    out["search-index.json"] = json.dumps(index, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode()
    for asset in sorted(p for p in SITE_DIR.rglob("*") if p.is_file() and p.name != "page.html"):
        out[asset.relative_to(SITE_DIR).as_posix()] = asset.read_bytes()
    if (root / "assets" / "logo.svg").is_file():
        out["logo.svg"] = (root / "assets" / "logo.svg").read_bytes()
    return dict(sorted(out.items())), site


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=pathlib.Path, default=pathlib.Path(__file__).resolve().parents[1],
                        help="repository root (default: the parent of tools/)")
    parser.add_argument("--out", type=pathlib.Path, help="write the site into this folder")
    parser.add_argument("--check", action="store_true", help="build in memory, report the errors, write nothing")
    parser.add_argument("--stamp", help="commit shown in the footer and used by the links to the code")
    args = parser.parse_args(argv)
    if not (args.out or args.check):
        parser.print_help()
        return 2
    files, site = build(args.root, args.stamp)
    for line in site.warnings:
        print(f"warning: {line}", file=sys.stderr)
    for line in site.errors:
        print(f"error: {line}", file=sys.stderr)
    pages = sum(name.endswith(".html") for name in files)
    print(f"documentation site: {pages} pages, {len(site.errors)} error(s), {len(site.warnings)} warning(s)",
          file=sys.stderr)
    if site.errors:
        return 1
    if args.out and not args.check:
        for name, content in files.items():
            target = args.out / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(content)
    return 0


if __name__ == "__main__":
    sys.exit(main())
