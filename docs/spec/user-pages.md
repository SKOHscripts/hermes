# User pages of the documentation site

_Role: the pages of the HERMES site written for users rather than contributors: what HERMES does, the table of its
features, its story, its roadmap and how to use it. Files covered: `docs/about/*.md`, `docs-site.json` (the "About"
pages), `README.md`. The "About" section is built by the site generator of wip. Tests: those of the generator, in wip,
and `tools/test_user_pages.py`._

Status: implemented on 2026-12-06; the page "Features" on 2026-12-27 (#337). Ticket: #40. Decision: [wip decision
0002](https://github.com/SKOHscripts/wip/blob/main/docs/decisions/0002-sites-first.md), users read the sites.

## 1. Business need

### Problem and goal

The documentation site (`docs-site.md`) is written for contributors: plan, inventory, specifications, decisions,
traceability, code map. A visitor who wants to know what HERMES is, where it comes from, what it will do and when, has
to piece it together from the README, the plan's vision and the inventory tables. The owner's decision of 2026-12-06
puts user content on the sites first and leaves the README as headings pointing to them. This spec adds an "About"
section to the site, in English, content first: its look follows the current site until the suite theme.

### Users and roles

- **Visitor**: a team lead or product owner deciding whether HERMES is for them, or following its progress.
- **Owner**: writes the pages in Markdown, published with the rest of the site.

### Requirements

- **R1.** The site has an "About" section, second in the sidebar after "Overview", with these pages:
  - **What HERMES does** (`/about/`): the problem it solves, for whom, and its features by domain, one short paragraph
    per inventory domain, each linking to that domain's inventory page, with a link to the table of the features. The
    film stands under its first paragraph, and what it shows is written at the end of the page (`film.md` R9).
  - **Features** (`/about/features/`): everything HERMES can do, page by page, with what each feature needs and the
    version that brought it (`feature-guide.md` R9).
  - **Story** (`/about/story/`): where HERMES comes from, why it is rebuilt in Kotlin Multiplatform, and why it joined
    the [wip] suite, each step linking to its decision.
  - **Roadmap** (`/about/roadmap/`): the phases of the plan in plain words, what each one delivers to a user, and where
    the work stands, with a link to the plan and to the [wip] progress page.
  - **Using HERMES** (`/about/use/`): how to install a version, update it, start it for the first time and leave it
    (R5), how to steer several trackers (`product.md`), what each page does, WALL-E, the use on a company network, from
    a terminal and from the applications menu, the encryption of the data (`encryption.md`), the move from the Python
    version, and how to follow the work.
- **R2.** The home page links to the five pages under its description.
- **R3.** The README has the order of that of Kairos, so that whoever knows one finds their way in the other:
  - the name, with the logo at its right, then two rows of badges. The first says the state of the project, live: the
    checks of `main`, the latest release, the downloads, the commits, the licence. The second says what HERMES is: the
    data on the machine, the trackers, what it writes, the suggestions, the forecasts, machine learning, the platform,
    the languages of its pages, Kotlin Multiplatform, the specifications. Each badge leads to what it sums up: a page
    of GitHub, a section of the site or of the README, or a file;
  - the introduction, one paragraph, then the platform with the link to the installation and the command of the demo,
    the picture of the film (`film.md` R10), the warning, and one sentence on the [wip] suite;
  - the user sections, a heading, one sentence and a link each: "What HERMES does", "Story", "Machine learning, trained
    on your past releases", "Install", "Features", "Using HERMES", "Roadmap";
  - "Development", for contributors: what HERMES is written in, the commands that build it, the documentation site, the
    specifications, the code map and the contribution rules; then the licence.
- **R4.** The build fails (wip `docs-site.md` R16) when an "About" page links to a file that does not exist, like any page.
- **R5.** "Using HERMES" says how to install a released version on Linux, how to update it, start it and leave it:
  - lines to paste in a terminal, from bash, zsh or fish, that name no version: they take the two files of the latest
    release, under the names the release workflow gives them (`build.md` R10), check the archive, extract it and print
    its version. A line that fails stops them; while HERMES runs, the first one does, and prints the number of its
    process;
  - the update: quit HERMES, then paste the same lines. They replace the program and nothing else: the profile, the
    data and the entry of the applications menu stay. WALL-E is to update with it (`ci-robot.md` § Interfaces). Whoever
    wants to be able to go back copies the data first, since an older version refuses those that a newer one has
    upgraded (`storage.md` R3);
  - the first start: the shortest valid profile, the token, the first refresh, what the words of the example would write
    to the tracker (`skeleton.md` R25), and the dry run (`dry-run.md`) to leave on until the list of a synchronisation
    is right;
  - "Leave HERMES", in this order: the secrets to clear and the menu entry to remove, on the settings page, under the
    names of their buttons; the quit, or the service to stop; what is nowhere else than in the folders of HERMES, to
    copy first, then a line that deletes these folders and the link of the command; every entry of HERMES to delete from
    the keyring, since the settings page shows neither the token of a tracker that the profile no longer lists, nor the
    one given when it had one tracker, nor the secrets of a former name of the profile (`settings.md` R3, R5), and
    HERMES never deletes the passphrase (`encryption.md` R10); the tokens to revoke in the trackers, that of WALL-E too.

### Business rules and data

- Sources: `docs/about/index.md`, `features.md`, `story.md`, `roadmap.md`, `use.md`. The section order and
  the sidebar labels are the `about` key of `docs-site.json`, in that order.
- The pages describe the reference implementation only in public terms: what it does, never where it runs or for whom
  (`CLAUDE.md`, public repository).
- A phase's status on the roadmap page comes from the phases table of `docs/plan/README.md`, as on the home page: the
  line `<!-- phases -->` of `docs/about/roadmap.md` is replaced by that table when the site is built.

### Errors and edge cases

- A missing `docs/about/` file fails the build with its path (`docs/about/story.md:1: missing: the About section needs
  it (user-pages.md R1)`).

### Non-functional requirements

- Same as `docs-site.md`: no third party at run time, deterministic build, accessible.

### Success criteria

- R1, R2: the built site has the pages that `docs-site.json` names in the sidebar after "Overview", the roadmap shows the phases table, and the home page links to them under its description (the generator's `test_about_section`, in SKOHscripts/wip, tools/test_make_site.py).
- R3: the README has its sections in that order, and links to the five pages
  (`tools/test_user_pages.py::UserPagesTest.test_readme_points_to_about`); its logo, its two rows of badges, its
  introduction, its installation and the film come in that order, and each section that a badge or a sentence leads to exists
  (`tools/test_user_pages.py::UserPagesTest.test_readme_starts_like_that_of_kairos`).
- R4: a broken link in an "About" page, or a missing page, fails the build (the generator's `test_about_broken_link`, in SKOHscripts/wip, tools/test_make_site.py).
- R5: the page names the files that the release workflow publishes, and its profile holds the keys that
  `profiles/profile.schema.json` requires and no other
  (`tools/test_user_pages.py::UserPagesTest.test_use_says_how_to_install`); the lines of the page, run as they are
  written on a release made by the test: an installation, a HERMES that runs and an archive that does not match its
  checksum, which change nothing, an update that keeps the profile, the data and the menu entry, the same without
  `curl`, and the removal (`tools/test_user_pages.py::UserPagesTest.test_use_lines_run_as_written`); the steps to leave,
  in order, with the names of the buttons (`tools/test_user_pages.py::UserPagesTest.test_use_says_how_to_leave`).

### Out of scope / deferred

- **Design**: no visual change (wip decision 0002, point 4).
- **A guide with captures**, one page per screen: "Using HERMES" describes each page in a paragraph, and the home page
  of the application says what each one is for (`skeleton.md` R11).

## 2. Technical solution

### Design

`docs-site.json` lists "About" among the sections and names the five pages (`about`, wip `docs-site.md` R18). The
site generator of wip reads them as documents of kind `about`, replaces the line `<!-- phases -->` of the roadmap with
the phases table of the plan, which the home page also uses, and renders them like the plan pages: links, anchors,
search. The home page adds the line "About HERMES:" with the five links right after the README's description, before
the phases (wip `docs-site.md` R3, R4).

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `docs-site.json`, `docs/about/index.md`, `docs/about/features.md`, `docs/about/story.md`, `docs/about/roadmap.md`, `docs/about/use.md` | the generator's tests, in wip |
| R2 | `docs-site.json` | the generator's tests, in wip |
| R3 | `README.md` | `tools/test_user_pages.py::UserPagesTest.test_readme_points_to_about`, `tools/test_user_pages.py::UserPagesTest.test_readme_starts_like_that_of_kairos` |
| R4 | `docs-site.json` | the generator's tests, in wip |
| R5 | `docs/about/use.md` | `tools/test_user_pages.py::UserPagesTest.test_use_says_how_to_install`, `tools/test_user_pages.py::UserPagesTest.test_use_lines_run_as_written`, `tools/test_user_pages.py::UserPagesTest.test_use_says_how_to_leave` |

### Decisions and pitfalls

- **One "About" section, not a second site** (2026-12-06): the documentation site already has search, navigation and
  publication. Rejected: a separate landing site, which would duplicate them.
- **Features by domain, from the inventory** (2026-12-06): the inventory already lists every feature with an ID; the
  "What HERMES does" page summarises each domain and links to it rather than copying the tables.
- **A marker for the phases** (2026-12-06): the roadmap's status comes from the plan's table, never written twice.
  Rejected: a status written by hand on the roadmap page, which drifts from the plan.
- **The install page is tested against the release workflow** (2026-12-22): the page went on saying "nothing to
  install" for four days after the application had an archive to release. A test cannot tell when a text is out of
  date, but it keeps the names of the files and the shortest profile true.
- **The lines to paste find the version by themselves** (2026-12-27, #355), so that they never go out of date and leave
  nothing to fill in: GitHub serves the files of the latest release at one address, `SHA256SUMS` has the same name in
  each release, and it names the archive. Rejected: the version written by Release Please, as in the job of
  `ci-robot.md` (`build.md` R12), which the page would name before that release exists, since its pull request is merged
  first; downloading with a browser, which names a second `SHA256SUMS` otherwise, so that the check of an update would
  read the former one.
- **One text for the installation and the update** (2026-12-27, #355): the folder to delete, which a first installation
  does not have, is their only difference. The lines are given to `bash -e`, so that nothing is deleted once a line has
  failed, and so that they run the same from fish or zsh. They fall back on `wget`: the desktop of Ubuntu brings no
  `curl` (its lists of packages for 24.04 and 26.04).
- **The README follows that of Kairos** (owner, 2026-12-31): the same order, and the badges that HERMES did not have. The
  second row has the colours of the logo, slate `3F4D5F` and its teal darkened to `1E7E86`: white text on the teal of the
  logo, `27A3AC`, has a contrast of 3.0:1, against 4.8:1 on this one. The badges come from shields.io, which GitHub loads
  through its own server; the site loads nothing from another origin, so its home page leaves them out
  (SKOHscripts/wip, spec of the documentation site, its R21).
- **Pitfall**: the phases table replaces one line of the roadmap source, so an error reported after the marker names a
  line number of the expanded text. Keep the marker near the end of the page.

### Open questions

None.

### Impacts on existing specs (applied)

- `docs-site.md`: R3 adds the "About" section after "Overview"; R4 adds the links on the home page; "Business rules"
  adds the `docs/about/` sources and the `/about/` URLs.
- `CLAUDE.md`: step 4 becomes "document on the site", and the README only points to it.
