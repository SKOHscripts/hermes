# Documentation site

_Role: publish the whole documentation of HERMES on GitHub Pages (specifications, decisions, plan and inventory,
contributor guide, traceability, code map) and check it on every pull request. The generator is the suite's, in the
`wip` submodule (SKOHscripts/wip `docs/spec/docs-site.md`, where requirements R3 to R17 now live); this spec covers
what is HERMES's own: its publication, its configuration, its checks. Files covered: `docs-site.json`,
`.github/workflows/pages.yml`, `.github/workflows/checks.yml`, `docs/decisions/`, `docs/plan/`, `docs/inventory/`,
`docs/about/`. Tests: those of the generator, in wip._

Status: implemented on 2026-12-04; the generator moved to SKOHscripts/wip on 2026-12-17 (#35, SKOHscripts/wip#18),
where it also serves Kairos and wip; suite bar on 2026-12-18 (#36). Ticket: #31.

## 1. Business need

### Problem and goal

HERMES is specified before it is coded, and the specs must stay one-to-one with the code and the decisions. The
documentation site makes this one body of knowledge: a public site, regenerated on every change to `main`, where every
document is one click away from the code it describes and from the decisions behind it, with search, the decision
register, the traceability matrix and the code map.

HERMES built its own generator for it (#31). The three repositories of the suite need the same one, so it moved to
wip ([wip spec](https://github.com/SKOHscripts/wip/blob/main/docs/spec/docs-site.md)) and HERMES runs it from its
`wip` submodule, configured by `docs-site.json`. The published site does not change (#35).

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
- **R2.** On every pull request, the checks workflow builds the site without publishing it. Any build error (wip
  docs-site R16) turns the PR red.

#### Moved to wip

Requirements R3 to R17 described the generator. They keep their numbers here, so that references to them stay valid,
and are withdrawn in favour of the same numbers in the wip spec, except R14.

- **R3.** (withdrawn on 2026-12-17: the sections of the site are wip docs-site R3; HERMES lists its own in R18.)
- **R4.** (withdrawn on 2026-12-17: the home page is wip docs-site R4.)
- **R5.** (withdrawn on 2026-12-17: the format of a decision is wip docs-site R5; HERMES requires the issue in its
  status line, R18.)
- **R6.** (withdrawn on 2026-12-17: now wip docs-site R6.)
- **R7.** (withdrawn on 2026-12-17: now wip docs-site R7.)
- **R8.** (withdrawn on 2026-12-17: now wip docs-site R8.)
- **R9.** (withdrawn on 2026-12-17: now wip docs-site R9.)
- **R10.** (withdrawn on 2026-12-17: now wip docs-site R10.)
- **R11.** (withdrawn on 2026-12-17: now wip docs-site R11.)
- **R12.** (withdrawn on 2026-12-17: now wip docs-site R12.)
- **R13.** (withdrawn on 2026-12-17: now wip docs-site R13.)
- **R14.** (withdrawn on 2026-12-17: reading Kotlin is the code map generator's, wip code-map R1 to R3.)
- **R15.** (withdrawn on 2026-12-17: now wip docs-site R15.)
- **R16.** (withdrawn on 2026-12-17: now wip docs-site R16.)
- **R17.** (withdrawn on 2026-12-17: now wip docs-site R17; the command is `python3 wip/tools/make_site.py`.)

#### Configuration

- **R18.** HERMES configures the generator in `docs-site.json` at its root (wip docs-site R18), and its repository URL
  is the `repo` of `code-map.json`. The site, the pages workflow, the checks and a local preview run from the
  repository root with no option other than `--out`, `--check` and `--stamp`. It sets `site` to `hermes`: every page
  shows the suite bar, whose search across the sites replaces the pages' own field (requirement 19 of the wip spec,
  #36).

### Business rules and data

- `docs-site.json`:

  | Key | Value | Why |
  |-----|-------|-----|
  | `name` | `HERMES` | The name in the top bar and the titles. |
  | `logo` | `assets/logo.svg` | The logo of the top bar and the icon of the pages. |
  | `sections` | About, Plan, Inventory, Specifications, Decisions, Traceability, Code map, Contributor guide | The sections HERMES has, in the sidebar order it has always had (the home page, "Overview", comes first). |
  | `about` | `index` "What HERMES does", `features` "Features", `story` "Story", `roadmap` "Roadmap", `use` "Using HERMES" | The user pages of `user-pages.md` R1, from `docs/about/`. |
  | `decision_issue` | `true` | Every HERMES decision names its issue (`CLAUDE.md`, "Where specs live"). |

- Sources of each section: `README.md` (home description), `docs/about/`, `docs/plan/`, `docs/inventory/`,
  `docs/spec/` (the index `README.md` gives the order), `docs/decisions/`, `CLAUDE.md` and the shared skills
  `.claude/skills/{spec,commit,monte-carlo}/SKILL.md` (copies of wip).
- Site URLs and the format of decisions, features and requirements: those of the wip spec.
- The site is built from the commit of the push: the Pages workflow passes `--stamp "$GITHUB_SHA"`.

### Errors and edge cases

- Clone without submodules: `wip/` is empty and the generator is not there; `git submodule update --init` fixes it
  (`CLAUDE.md`, "Checks before pushing").
- The rest, as in the wip spec: broken links, unknown references, malformed decisions, missing "About" pages or logo.

### Non-functional requirements

- Those of the generator (wip spec): no third party at run time, accessible, deterministic, fast.
- **Dependencies**: Python ≥ 3.11; `markdown-it-py` and `mdit-py-plugins`, pinned with hashes in
  `wip/tools/requirements-site.txt`. HERMES's own tools keep running with the standard library alone.

### Success criteria

- R1, R2: the "Pages" workflow publishes the site from `main`, and the checks workflow fails on a PR with a broken
  link (checked on GitHub, not by a unit test).
- R3 to R17: the generator's tests in SKOHscripts/wip (its tools/test_make_site.py), and its parity check on this
  repository on 2026-12-17: the site built by the former HERMES generator and by wip 1.1.0 with `docs-site.json`,
  same commit and `--stamp`, differs only by what the generator changed since (headers of `style.css`, the search
  engine moved to `suite/suite.js`, its script tag, and the footer links to the generator); the pages and the search
  index are identical.
- R18: the workflows run the generator with this configuration (the checks job fails on an invalid `docs-site.json`).
  With wip 1.2.0, the 45 built pages carry the suite bar with HERMES as the current site, and the search index is
  unchanged (checked on the built site on 2026-12-18).

### Out of scope / deferred

- Everything the generator does not do, as listed in the wip spec (syntax highlighting, versioned documentation,
  translations, API documentation).
- Making coverage gaps fail the build (feature without requirement, requirement without test): #26.

## 2. Technical solution

### Design

- `pages.yml` checks out the repository with its submodules, installs `wip/tools/requirements-site.txt` (with
  `--require-hashes`), runs `python3 wip/tools/make_site.py --out "$RUNNER_TEMP/site" --stamp "$GITHUB_SHA"`, and
  deploys.
- `checks.yml`, job `tools`, runs `python3 wip/tools/make_site.py --check` after installing the same dependencies.
- The generator is the one of the `wip` submodule at the pinned commit: moving the pin moves the generator for the
  site, the checks and the preview.

### Data model and migrations

- `docs/decisions/`, `docs/plan/`, `docs/inventory/`, filled from the issues in #31 (unchanged).
- The former generator of `tools/` (script, assets, dependencies, tests) is removed; they are in `wip/tools/`.

### Interfaces

```bash
pip install --require-hashes -r wip/tools/requirements-site.txt   # once, in a virtual environment
python3 wip/tools/make_site.py --check                             # CI check
python3 wip/tools/make_site.py --out _site && python3 -m http.server -d _site   # local preview
```

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `.github/workflows/pages.yml` | the workflow run |
| R2 | `.github/workflows/checks.yml` | the workflow run |
| R3 to R17 | the generator of wip | its tests, in wip |
| R18 | `docs-site.json`, `code-map.json`, `.github/workflows/pages.yml` | the workflow run |

### Decisions and pitfalls

- **Pitfall: the warning about the search index is expected** (2026-12-21, SKOHscripts/wip#60). The site's text
  passes the budget of the search index that the three sites share, so `make_site.py --check` warns that the text of
  each entry is cut to a length, and still passes. Every title, heading, requirement and feature ID is found; only
  the tail of the longest sections is not. The choice and what would reopen it are in the generator's spec
  (SKOHscripts/wip, `docs/spec/docs-site.md`, § Decisions and pitfalls). Since the 75th page (2026-12-24) the cut
  is at the generator's floor of 2,000 characters, and the index is published a little over the budget, as that
  spec allows (R24): the warning then says by how many bytes.
- **In-house generator on `markdown-it-py`, rather than MkDocs Material** (2026-12-04). Recorded in the wip spec, which
  carries the generator. Rejected: a standard-library-only Markdown subset (fragile), MkDocs Material (theme and plugin
  coupling).
- **Plan, inventory and decisions versioned in the repository** (2026-12-04, owner's choice). Issues cannot be
  checked by CI or linked one-to-one with specs; files can.
- **The generator moved to wip, requirements withdrawn rather than renumbered** (2026-12-17, #35): the numbers R3 to
  R17 are cited by other specs and by commits, and the wip spec keeps them. Rejected: renumbering this spec to its
  two remaining requirements.
- **The HERMES design and decisions about the look of the site** (fonts, text sizes, anchors, the matrix listing every
  requirement) moved with the generator, in the wip spec; this site's look is the generator's until the suite theme.
- **The suite bar comes with the pin, by one key** (2026-12-18, #36): wip 1.2.0 replaces the pages' search field by
  the bar's, so the pin moves and `site` is set in the same pull request; a pin moved alone would leave the pages
  without search.
- **Pitfall: the "Source of this page" links of the traceability and code map pages** lead to `wip/tools/`, which
  GitHub does not browse from a tool's site (wip spec, § Decisions and pitfalls).

### Open questions

None.

### Impacts on existing specs (applied)

- `code-map.md`, `user-pages.md`, `continuous-integration.md`: cite the generator and its tests as wip's.
