# Documentation site

_Role: publish the whole documentation of HERMES on GitHub Pages (specifications, decisions, plan and inventory,
contributor guide, traceability, code map) with a sidebar, tables of contents, full-text search, and links between the
documents, the code and the code map, all generated from the repository by one generator. Files covered:
`tools/make_site.py`, `tools/site/` (page template, stylesheet, script, fonts and their licence),
`tools/requirements-site.txt`, `tools/make_code_map.py` (Kotlin sources, site links), `.github/workflows/pages.yml`,
`.github/workflows/checks.yml`, `docs/decisions/`, `docs/plan/`, `docs/inventory/`, `docs/about/`. Tests:
`tools/test_make_site.py`, `tools/test_make_code_map.py`._

Status: implemented on 2026-12-04. Ticket: #31.

## 1. Business need

### Problem and goal

HERMES is specified before it is coded, and the specs must stay one-to-one with the code and the decisions. Today the
specs are Markdown files read one by one on GitHub. The decisions are scattered across GitHub issues and the "Decisions
and pitfalls" sections of each spec. The feature inventory lives only in issues. The code map is a separate page that
links to GitHub, never to the specs. Nobody can navigate this as one body of knowledge, search it, or see at a glance
what is specified, decided, tested and coded.

The goal is a public site, regenerated on every change to `main`, where every document is one click away from the code
it describes and from the decisions behind it. It is built before any application code, so that the first line of
Kotlin lands in a documented, traceable frame.

### Users and roles

- **Owner and contributors**: read and search the specs, decisions and plan while working; follow a requirement to
  its test and its code.
- **Reviewers and colleagues**: read the documentation without cloning the repository.
- **Coding agents**: keep using the Markdown index of the code map (`code-map.md` R1); the site adds nothing they
  need.

The site is public and read-only. Nobody needs a permission.

### Requirements

#### Publication

- **R1.** On every push to `main`, HERMES publishes the site at `https://skohscripts.github.io/hermes/`. The previous
  version stays online until the new one is deployed.
- **R2.** On every pull request, the checks workflow builds the site without publishing it. Any build error (R16)
  turns the PR red.

#### Content

- **R3.** The site has these sections, in this order in the sidebar:
  "Overview" (home page), "About" (`docs/about/`, the user pages of `user-pages.md` R1), "Plan" (`docs/plan/`),
  "Inventory" (`docs/inventory/`, one page per domain),
  "Specifications" (`docs/spec/`, one page per spec, in the order of the index in `docs/spec/README.md`),
  "Decisions" (`docs/decisions/`, one page per decision, plus the register of R9), "Traceability" (R10),
  "Code map" (R7), and "Contributor guide" (`CLAUDE.md`, then the skills `hermes-spec`, `commit` and
  `hermes-monte-carlo`).
- **R4.** The home page shows the README's description of HERMES, the links to the "About" pages
  (`user-pages.md` R2), the status of each phase of the plan, and the count of specs per status (implemented,
  specified, not implemented), with links to each section.
- **R5.** A decision is a file `docs/decisions/NNNN-<slug>.md` (four digits, never reused). Its title is its first
  line, and its first non-empty line under the title is
  `Status: <proposed | accepted | rejected | superseded by NNNN> on YYYY-MM-DD. Issue: #<n>.` The site shows the
  status as a badge on the page and in the register.

#### Navigation

- **R6.** Every page has:
  - a top bar with the HERMES logo and name (link to the home page), the search field (R12) and a link to the
    repository;
  - a left sidebar with every section and its pages, the current page highlighted and its section expanded;
  - an "On this page" table of contents built from the page's level-2 and level-3 headings, highlighting the heading
    being read;
  - a footer with "Edit this page" (the source file on GitHub) and "Generated from <short commit> on <YYYY-MM-DD>".

  At 360 px wide, the sidebar opens from a menu button, the table of contents folds into a block at the top of the
  page, and the page never scrolls horizontally (wide tables and code blocks scroll inside their own box).
- **R7.** The code map (`code-map.md` R4) is a page of the site at `/code/`, with the same top bar and sidebar. Each
  module's specs link to their site page, not to GitHub.
- **R8.** Every heading has a stable anchor derived from its text, and a link icon on hover or focus to copy its URL.
  Every requirement `**Rn.**` of a spec has the anchor `rn` (`/spec/code-map/#r3`). Every feature ID of an inventory
  (`GRD-01`) has its own anchor.

#### Links between documents, code and decisions

- **R9.** The "Decisions" section opens on a **register**: one row per decision file (number, title, status, date) and
  one row per entry of every spec's "Decisions and pitfalls" section (its bold lead, its date, its spec). The register
  is sorted by date, newest first, and filtered as the user types.
- **R10.** The "Traceability" page shows, for every feature ID of the inventory, the requirements that cite it, the
  tests that prove them (from the success criteria), whether each test exists, and the code files of the spec's
  traceability table. Below, the same columns list every requirement of every spec. Gaps are shown in their own
  column, in words and not by colour alone: "no requirement", "no test", "test not found", "test does not cite its
  requirement", and "not implemented yet" for a requirement of a spec that is not implemented.
- **R11.** In every rendered document:
  - a relative Markdown link to another document (`[spec](code-map.md)`, `../decisions/0001-…md#context`) becomes a
    link to its site page;
  - a backticked citation of a source file (`.py`, `.kt`, `.kts`), with or without `::name`, becomes a link to the file
    on GitHub at the published commit (at the declaration's line for `::name`), followed by a link to the module in the
    code map;
  - a requirement reference written `<spec> Rn` or `` `<spec>.md` Rn `` (`code-map R3`) becomes a link to that
    requirement, and a bare `Rn` inside a spec becomes a link to the spec's own requirement;
  - a backticked spec file name (`` `code-map.md` ``) becomes a link to the spec's page;
  - a feature ID (`GRD-01`) becomes a link to its inventory row;
  - `#<n>` becomes a link to the GitHub issue or pull request `n`.

#### Search

- **R12.** The search field searches the full text of every page (titles, headings, body, requirement and feature IDs,
  cited file names). Results appear as the user types, grouped by section, each with its page, its heading and a
  snippet with the matching words highlighted. An exact ID or file name (`R3`, `GRD-01`, `make_code_map.py`) is listed first.
  The `/` key focuses the field; arrow keys move through the results; Enter opens one; Escape closes the list. A search
  with no result says "No result for "<query>"".
- **R13.** The search works from the published files alone: no service, no request outside the site.

#### Code map and Kotlin

- **R14.** The code map reads Kotlin sources (`.kt`) under the source directories as well as Python: package,
  top-level declarations that are not private (`class`, `interface`, `object`, `fun`, `val`, `var`, `typealias`), and
  imports of project packages. A spec citation of a `.kt` or `.kts` file, or of a `::name` it does not declare, is
  checked like a `.py` citation (`code-map.md` R3).

#### Build

- **R15.** For the same repository content and the same `--stamp`, the generated site is identical byte for byte,
  apart from the date of the footer.
- **R16.** The build fails, listing each error with its file and line, when a document has: a relative link to a file
  or anchor that does not exist; a requirement reference or feature ID that does not exist; two requirements with the
  same ID in one spec; a decision file whose name or status line breaks R5. A code citation that does not resolve fails
  the build only in an implemented spec, as in `code-map.md` R3.
- **R17.** `python3 tools/make_site.py --out DIR` writes the site into DIR. With `--check`, it builds in memory, reports
  the errors of R16 and writes nothing. With `--stamp TEXT`, the footer shows TEXT as the commit.

### Business rules and data

- Sources of each section: `README.md` (home description: the text before its first level-2 heading, without its HTML
  header), `docs/about/{index,story,roadmap,use}.md` (`user-pages.md`), `docs/plan/*.md` (the phases table of
  `docs/plan/README.md` is also shown on the home page and on the roadmap page),
  `docs/inventory/*.md`, `docs/spec/*.md` (`README.md` gives the order of the specs and is the section's first page,
  "Index and template"), `docs/decisions/*.md`, `CLAUDE.md`,
  `.claude/skills/{hermes-spec,commit,hermes-monte-carlo}/SKILL.md`.
- Site URLs, one folder per page: `/`, `/about/`, `/about/story/`, `/about/roadmap/`, `/about/use/`, `/plan/`
  (`docs/plan/README.md`), `/plan/<name>/`, `/inventory/<domain>/`,
  `/spec/` (`docs/spec/README.md`), `/spec/<name>/`, `/decisions/`
  (register), `/decisions/<NNNN-slug>/`, `/traceability/`, `/code/`, `/guide/` (`CLAUDE.md`), `/guide/<skill>/`.
- Inventory files hold the tables of issues #9 to #24, with the same columns: ID, feature, reference source, usage.
  From this change on, the files are the source of truth, and the issues keep the discussion and link to the files.
- A feature ID matches `[A-Z]{3}-[0-9]{2}`. The first three letters name the inventory file through its front line
  `Prefix: GRD`.
- A requirement reference in another document is a spec file name without `.md`, a space, then `R` and a number.
- A spec cites a feature in plain text. A feature ID in a code span is an example: it is not linked and does not count
  in the traceability matrix.
- A requirement's tests are the backticked `file::name` citations of its success criteria line, which starts with the
  requirement IDs (`R1, R2:` or `R1 to R3:`). Its code is the citations of its row in the traceability table.
- A test cites its requirement when its docstring (Python) or KDoc (Kotlin) starts with the spec name and the
  requirement (`sync R3: …`, or `sync R3, R4: …`).
- Inventory files cite the reference implementation in their "Reference source" column, a different repository:
  their code citations are shown as code, never linked or checked.
- A code citation links to GitHub at the commit given by `--stamp` (`main` without it), so the links of a published
  page always show the code that page was generated from.
- The search index holds, per heading section: page title, section heading, anchor, plain text (Markdown removed), and
  the IDs found in it.
- The skills' front matter (`name`, `description`) is shown as the page title and lead, not as raw text.

### Errors and edge cases

- Empty folder (`docs/decisions/` before the first decision): the section exists and says "No decision yet."
- A page with no level-2 heading has no "On this page" block.
- A spec missing from the index of `docs/spec/README.md` is still published, at the end of the "Specifications"
  section, and listed as a warning.
- A document that is not valid UTF-8 fails the build with its path.
- JavaScript disabled: every page and link works. Search, the "On this page" highlight and the sidebar menu at phone
  width need JavaScript; without it, the search field is hidden and the sidebar is shown above the content.
- An issue reference `#n` is not checked: issues live on GitHub, outside the build.

### Non-functional requirements

- **No third party at runtime**: no script, stylesheet, font or image from another origin. Fonts are served by the
  site.
- **Design**: the colours, typography and spacing of the HERMES design charter (`hermes-design` skill in the dotfiles
  repository: palette, IBM Plex Sans and IBM Plex Mono), as CSS custom properties. The theme follows the system light
  or dark setting. Instance-specific names in the charter are not carried over.
- **Accessibility**: WCAG 2.1 AA contrast; every control reachable and usable with the keyboard; a "Skip to content"
  link; the sidebar menu and the search results announced to screen readers (`aria-expanded`, `role="listbox"`).
- **Performance**: building the current documentation takes under 10 s on a CI runner. A page weighs under 200 kB
  without the search index; the search index stays under 1.5 MB uncompressed and loads only when the search field is
  first focused. A search returns in under 50 ms on that index.
- **Dependencies**: Python ≥ 3.11; `markdown-it-py` and `mdit-py-plugins` pinned with hashes in
  `tools/requirements-site.txt`. The code map's `--index` and `--check` keep working with the standard library alone.

### Success criteria

- R1, R2: the "Pages" workflow publishes the site from `main`, and the checks workflow fails on a PR with a broken
  link (checked on GitHub, not by a unit test).
- R3, R4, R5: `tools/test_make_site.py::SiteTest.test_sections_order_and_home_counts`,
  `tools/test_make_site.py::SiteTest.test_decision_status_badge`.
- R6, R8: `tools/test_make_site.py::SiteTest.test_page_layout_sidebar_toc_footer`,
  `tools/test_make_site.py::SiteTest.test_anchors_for_headings_requirements_and_features`.
- R7: `tools/test_make_site.py::SiteTest.test_code_map_links_to_spec_pages`.
- R9: `tools/test_make_site.py::SiteTest.test_decision_register_rows_and_order`.
- R10: `tools/test_make_site.py::SiteTest.test_traceability_gaps`.
- R11: `tools/test_make_site.py::SiteTest.test_links_documents_code_requirements_features_issues`.
- R12, R13: `tools/test_make_site.py::SiteTest.test_search_index_content_and_size`; the search behaviour is checked in
  a browser on the published site at 360 px and on desktop, in light and dark themes (manual check, listed in the PR).
- R14: `tools/test_make_code_map.py::KotlinTest.test_reads_kotlin_declarations_and_imports`,
  `tools/test_make_code_map.py::KotlinTest.test_check_kotlin_citations`.
- R15: `tools/test_make_site.py::SiteTest.test_output_is_deterministic`.
- R16, R17: `tools/test_make_site.py::SiteTest.test_build_errors_with_file_and_line`,
  `tools/test_make_site.py::SiteTest.test_check_mode_writes_nothing`.
- Non-functional, third party: `tools/test_make_site.py::SiteTest.test_no_third_party_resource`.

### Out of scope / deferred

- Syntax highlighting of code blocks: it would add a dependency for little value in specs, which quote little code.
- Versioned documentation (one site per release): there is no release yet.
- Translations: the repository is in English (`CLAUDE.md`).
- Making coverage gaps fail the build (feature without requirement, requirement without test). The matrix shows them;
  turning them into errors, domain by domain, is #26.
- API documentation generated from KDoc (Dokka): reconsidered once there is Kotlin code.

## 2. Technical solution

### Design

- `tools/make_site.py` works in passes over `Doc` records, one per page, gathered in a `Site`:
  1. `collect` reads every source of § Business rules in sidebar order, with the decision status lines (R5).
  2. `parse` turns Markdown into tokens with `markdown-it-py` (CommonMark, tables, and the front matter and task list
     plugins of `mdit-py-plugins`; raw HTML is escaped), drops the title (shown by the template) and sets the anchors
     of headings, requirements, features and "Decisions and pitfalls" entries (R8).
  3. `Renderer.render` rewrites the token stream (R11): `Renderer.relative` for links, `Renderer.citation` for code
     spans, `Renderer.references` for requirement, feature and issue references in text. Code blocks are separate
     tokens, so they are never touched. `search_entries` then builds the page's part of the search index.
  4. `home`, `register` (with `pitfalls`), `traceability` (with `criteria`, `test_state`, `test_doc`) and `code_page`
     build the generated pages; `page` puts each one in the template with `sidebar` and `toc`.
- It imports `tools/make_code_map.py` for the model (modules, declarations, `names_in` for `::name`). There is one
  source for citations, so the site, the code map and `--check` agree on what a citation is.
- `tools/site/page.html` is the single page template. `tools/site/style.css` holds the charter tokens and the layout.
  `tools/site/site.js` loads `search-index.json` and runs the search, highlights the table of contents, opens the
  sidebar menu, filters the register and drives the code map graph. `tools/site/fonts/` holds IBM Plex Sans and
  Mono in WOFF2, with their licence (SIL OFL 1.1).
- The code map page puts `make_code_map.svg` and `make_code_map.module_list` in the same template, with spec links to
  site pages.
- `pages.yml` installs `tools/requirements-site.txt`, runs `make_site.py --out "$RUNNER_TEMP/site" --stamp
  "$GITHUB_SHA"`, and deploys. `checks.yml` runs `make_site.py --check` in the `tools` job.

### Data model and migrations

- New folders, filled in the same change from the existing issues:
  - `docs/decisions/`: one file per issue labelled "decision" (#2 to #7, #29, #30), with its current status;
  - `docs/plan/README.md` (vision, phases, from #1) and `docs/plan/scenarios.md` (#8);
  - `docs/inventory/<domain>.md` (#9 to #24).
- Each migrated issue gets a link to its file.

### Interfaces

| Option | Effect |
|--------|--------|
| `--out DIR` | Writes the site into DIR, creating it if needed. |
| `--check` | Builds in memory, prints the errors (R16) on standard error, exits 1 if there is one. |
| `--stamp TEXT` | Commit shown in the footer (CI passes `$GITHUB_SHA`). |
| `--root DIR` | Repository root (default: the parent of `tools/`). |

Local preview: `python3 tools/make_site.py --out _site && python3 -m http.server -d _site`.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `.github/workflows/pages.yml` | the workflow run |
| R2 | `.github/workflows/checks.yml` | the workflow run |
| R3 | `tools/make_site.py::collect`, `tools/make_site.py::sidebar` | `tools/test_make_site.py::SiteTest.test_sections_order_and_home_counts` |
| R4 | `tools/make_site.py::home` | `tools/test_make_site.py::SiteTest.test_sections_order_and_home_counts` |
| R5 | `tools/make_site.py::collect`, `tools/make_site.py::badge` | `tools/test_make_site.py::SiteTest.test_decision_status_badge` |
| R6 | `tools/make_site.py::page`, `tools/make_site.py::sidebar`, `tools/make_site.py::toc`, `tools/site/page.html`, `tools/site/site.js` | `tools/test_make_site.py::SiteTest.test_page_layout_sidebar_toc_footer` |
| R7 | `tools/make_site.py::code_page`, `tools/make_code_map.py::module_list` | `tools/test_make_site.py::SiteTest.test_code_map_links_to_spec_pages` |
| R8 | `tools/make_site.py::parse`, `tools/make_site.py::Renderer.render` | `tools/test_make_site.py::SiteTest.test_anchors_for_headings_requirements_and_features` |
| R9 | `tools/make_site.py::register`, `tools/make_site.py::pitfalls` | `tools/test_make_site.py::SiteTest.test_decision_register_rows_and_order` |
| R10 | `tools/make_site.py::traceability`, `tools/make_site.py::criteria`, `tools/make_site.py::test_state`, `tools/make_site.py::test_doc` | `tools/test_make_site.py::SiteTest.test_traceability_gaps` |
| R11 | `tools/make_site.py::Renderer.inline`, `tools/make_site.py::Renderer.relative`, `tools/make_site.py::Renderer.citation`, `tools/make_site.py::Renderer.references` | `tools/test_make_site.py::SiteTest.test_links_documents_code_requirements_features_issues` |
| R12, R13 | `tools/make_site.py::search_entries`, `tools/site/site.js` | `tools/test_make_site.py::SiteTest.test_search_index_content_and_size` |
| R14 | `tools/make_code_map.py::read_kotlin_sources`, `tools/make_code_map.py::read_kotlin`, `tools/make_code_map.py::kotlin_names` | `tools/test_make_code_map.py::KotlinTest.test_reads_kotlin_declarations_and_imports`, `tools/test_make_code_map.py::KotlinTest.test_check_kotlin_citations` |
| R15 | `tools/make_site.py::build` (sorted output, compact JSON) | `tools/test_make_site.py::SiteTest.test_output_is_deterministic` |
| R16 | `tools/make_site.py::collect`, `tools/make_site.py::parse`, `tools/make_site.py::Renderer.relative`, `tools/make_site.py::Renderer.citation` | `tools/test_make_site.py::SiteTest.test_build_errors_with_file_and_line` |
| R17 | `tools/make_site.py::main` | `tools/test_make_site.py::SiteTest.test_check_mode_writes_nothing` |
| Third party | `tools/site/style.css` (fonts served by the site) | `tools/test_make_site.py::SiteTest.test_no_third_party_resource` |

### Decisions and pitfalls

- **In-house generator on `markdown-it-py`, rather than MkDocs Material** (2026-12-04). The features that matter here
  (citations linked to code and code map, requirement and feature references, decision register, traceability matrix)
  need the model the code map already builds; with MkDocs, each would be a plugin around a theme we would have to
  override to follow the charter. A Markdown parser is the only part not worth writing: CommonMark has too many edge
  cases. Rejected: a standard-library-only Markdown subset (fragile), MkDocs Material (theme and plugin coupling).
- **Plan, inventory and decisions versioned in the repository** (2026-12-04, owner's choice). Issues cannot be
  checked by CI or linked one-to-one with specs; files can.
- **Search index loaded on first focus**: pages stay light, and the index is fetched once.
- **IBM Plex served by the site** (2026-12-04, owner's choice). The charter's typefaces, with no third party. Only the
  Latin-1 subsets of the weights used are shipped (Sans 400, 500, 600, 700 and Mono 400, 500, 600, plus the Sans
  "Pi" subset for arrows and mathematical signs): about 170 kB, each file loaded only when a page uses it.
- **Body text at 15 px, interface at 13 px** (2026-12-04). The charter's 13 px base is for a dense application. Long
  specs are read, not scanned, so the prose is larger; the sidebar, tables of contents and tables keep 13 px.
- **The matrix also lists every requirement** (2026-12-04). Until the first domain spec cites the inventory, every
  feature shows "no requirement"; the requirement table already shows the state of the tooling specs, and keeps doing
  so for requirements that cover no inventory feature.
- **Anchors computed by the generator, not by a plugin** (2026-12-04). Requirement, feature and decision anchors need
  the same "taken" set as heading anchors to stay unique, and a GitHub-like slug keeps links copied from GitHub working.
- **One page source for the code map** (2026-12-04). The site renders the graph and the module list from
  `make_code_map.py` in its own template; the standalone `--html` page is removed rather than kept in step.

### Open questions

None.
