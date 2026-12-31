# The film

_Role: the film of 45 seconds that shows what HERMES does to whoever finds it on GitHub or on its site: what it shows,
its music, how it is made again from the demo, and where it is shown. Files covered: none yet; planned:
`tools/film/film.mjs`, `tools/film/stage.js`, `tools/film/MUSIC.md`, `docs/about/film.mp4`, `docs/about/film.jpg`.
Tests: planned `tools/test_film.py`._

Status: specified on 2026-12-31, not implemented. Ticket: #386.

## 1. Business need

### Problem and goal

Whoever finds HERMES on GitHub sees a logo and text. Nothing shows in less than a minute what it does for a team. The
film does, with the pages of HERMES themselves, and a person makes it again with one command when these pages change:
7 versions were released from 2026-12-27 to 2026-12-30.

### Users and roles

- **Visitor**: watches the film, often without sound, on a computer or a phone.
- **Owner**: makes it again, looks at it, and publishes it.

### Requirements

- **R1.** The film lasts 45 s at most, in 1920 × 1080 at 30 images a second. It is an MP4 file that browsers and GitHub
  play (H.264 with 4:2:0 colours, AAC sound), whose playing starts before its end is loaded, of 8 MB at most: GitHub
  takes 10 MB on a free plan.
- **R2.** It has seven parts, in this order. Each one has its sentence, and shows what the sentence says on a page of
  HERMES. The film is in English.

  | From | Page | Sentence | What is marked on the page |
  |---|---|---|---|
  | 0 s | Work items, dimmed | "Your trackers list the work" | nothing |
  | 2.5 s | Today | "HERMES helps you steer it" | a cautious date that went later |
  | 5.6 s | What HERMES sees | "It shows what nobody asked about, with the figures" | the chance of a release, then a work done twice |
  | 13.9 s | To do | "What comes next, in order, and why" | the work items that the first one unblocks |
  | 18.0 s | A release, then its "What if" | "By when, really?", then "And without these five?" | its chance to be on time; the work items that HERMES says to take out, ticked one by one; its chance without them |
  | 32.5 s | Links | "Each request, followed to the work that answers it" | a request resolved whose work is open |
  | 38.7 s | None | "Free software, on your machine" | the logo, `github.com/SKOHscripts/hermes`, "Filmed on its demo: the City Library is invented" |

- **R3.** The film is understood without sound: everything it says is written, and no sentence passes faster than 15
  characters a second.
- **R4.** It is read in a small player: the sentences are 62 px high at least on the image of 1920 px, and a page is
  shown at 1.9 times its size at least when something is marked on it.
- **R5.** The pages are those of the demo (`demo.md`), as HERMES shows them: the film enlarges them and marks them, and
  changes no word and no figure. "without these five" says the number of work items of the page.
- **R6.** One command makes the film from a demo that runs, in under 3 minutes on 4 cores, whatever the day. The same
  demo gives the same images.
- **R7.** When a page no longer holds what a part shows, the command stops, names the page and what it looked for, and
  leaves the former film. CI looks for it on every pull request, without making the film.
- **R8.** The music is "Spring On The Horizon" by HoliznaCC0, under CC0 1.0 (owner, 2026-12-31). The parts change on
  its bars, and the question "By when, really?" comes with its second part, at 18.0 s. Its loudness is -18 LUFS, and it
  fades out over the last 2.6 s. The repository keeps the file used, its address, its licence, the day it was read, and
  its checksum.
- **R9.** The page "What HERMES does" of the site shows the film under its first paragraph: a picture until the person
  presses play, the controls of the browser, and the text of the seven parts under it. Nothing plays by itself.
- **R10.** The README shows that picture under its warning. It leads to the page of the site, since a README shows no
  video that it holds.

### Business rules and data

- A bar lasts 2.069 s (116 beats a minute), and the first one starts at 1.464 s: the times of R2 are bars 0.5, 2, 6, 8,
  15 and 18. "What if" comes at bar 11 (24.2 s) and its answer at bar 13 (28.4 s).
- The picture of R9 and R10 is the image of the film at 8.9 s: a release with a chance of about 30 %, marked, under "It
  shows what nobody asked about, with the figures". The one of the README carries the sign of a player.
- The film is made with the light theme, from pages 900 px wide, 1280 px for "Links", whose table needs it.

### Errors and edge cases

- The address does not answer, or is not that of a demo: the command says so and writes nothing.
- A page answers with an error, or lacks what a part shows: R7.
- The music is absent or its checksum differs: the command says so and writes nothing.
- `ffmpeg` is absent: the command names it and writes nothing.
- The film is over 8 MB: the command says its size, keeps it beside the former one, and ends in error.

### Non-functional requirements

- **Privacy**: the film shows invented data only (`demo.md` R12). The file carries no date, no name and no address of
  the machine that made it.
- **Accessibility**: the text under the film says what it shows, for whoever does not see it; nothing flashes; the film
  is reached and played from the keyboard, by the controls of the browser.
- **Weight of the site**: the page loads the picture, 200 kB at most, and not the film until the person presses play.

### Success criteria

- R1, R8: the film of the repository has the length, the size, the image size and the order of its parts that R1 says,
  read in the file itself; the music has the checksum that `MUSIC.md` writes
  (`tools/test_film.py::FilmTest.test_film_and_music`).
- R2, R3, R4: the sentences of the script are those of R2, each stays long enough, and no mark is shown on a page
  enlarged less (`tools/test_film.py::FilmTest.test_script_says_what_the_spec_says`).
- R5, R7: `film.mjs --check` finds everything the film shows on the packaged demo, in the step of CI that runs it
  (`tools/test_film.py::FilmTest.test_ci_checks_the_scenes`); on a page that lacks one, it stops and names it
  (`tools/test_film.py::FilmTest.test_says_what_a_page_lacks`).
- R6: the film was made on three start days, and two makings on the same demo gave the same images: measured by hand, in
  the pull request.
- R9, R10: the page and the README show the picture and the film
  (`tools/test_user_pages.py::UserPagesTest.test_film_is_shown`).

### Out of scope / deferred

- **A film for each subject, a voice, another language**: one film, in English, with music (owner, 2026-12-31).
- **The film of the Microsoft Store**: with the Windows version (#305).
- **A part on Kairos**: once the link exists (#200).
- **A film made by CI at each release**: see Decisions.
- **Kairos's own film** (SKOHscripts/Kairos#404): `stage.js` moves to wip if Kairos needs it.

## 2. Technical solution

### Design

`film.mjs` opens the pages of a running demo in the Chromium of Playwright, the one of `tools/package.json`, in three
steps:

1. **Take**: for each view, it opens the page, looks for the texts that the film marks, by a selector and a pattern,
   notes their rectangles line by line, and takes one picture of the page at 2.5 times its size. `--check` ends there.
2. **Draw**: `stage.js` draws an image for a time given in seconds, on a canvas: the page under a camera, the marks,
   the sentence. Nothing in it reads the clock, so each core draws its share of the 1,347 images in any order.
3. **Encode**: `ffmpeg` joins the images and the music.

The colours come from `wip/theme/tokens.json`, the fonts from `wip/tools/suite/fonts/`, the logo from `assets/logo.svg`.

A trial made on 2026-12-31 outside the repository, on the demo of #490: 45 s of film in 41 s on 4 cores, 6.7 MB, on
three start days (2026-12-31, 2027-08-17, 2028-02-28), where only the figures change.

### Data model and migrations

None: the film touches neither the store nor the profile.

### Interfaces

- `node tools/film/film.mjs <address of a demo> [--check]`: writes `docs/about/film.mp4` and `docs/about/film.jpg`, or
  only looks at the pages. Exit 0 when done, 1 on an error of § Errors, 2 on a wrong use.
- `tools/film/spring-on-the-horizon.mp3`: 3.7 MB, as downloaded.
- `tools/film/MUSIC.md`: title, author, address, licence, day, SHA-256.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `tools/film/film.mjs` | `tools/test_film.py` |
| R2, R3, R4, R5 | `tools/film/stage.js`, `tools/film/film.mjs` | `tools/test_film.py` |
| R6, R7 | `tools/film/film.mjs`, `.github/workflows/checks.yml` | `tools/test_film.py` |
| R8 | `tools/film/film.mjs`, `tools/film/MUSIC.md` | `tools/test_film.py` |
| R9 | `docs/about/index.md`, the generator of wip | `tools/test_user_pages.py`, the generator's tests, in wip |
| R10 | `README.md` | `tools/test_user_pages.py` |

### Decisions and pitfalls

- **Images drawn one by one, not a screen recorded** (2026-12-31): a recording depends on the speed of the machine,
  drops images, and blurs the text when it is enlarged. Drawn from one picture at 2.5 times the size of the page, the
  text stays sharp, and the film is the same on any machine.
- **No slow zoom during a shot** (2026-12-31): it moved every pixel of every image, and the text trembled. The first
  trial weighed 19 MB with it; without it, and with a little more compression, the next one weighed 6 MB.
- **Pages 900 px wide**: at 1280 px, the text of a page is under 20 px high on the image, and closer shots cut the
  sentences on the right.
- **The bars choose the times** (2026-12-31): the parts of the table of #386 keep their order, and the main one has 14.5
  s in place of 12, since the second part of the music starts at 18.0 s. "To do" has 4.1 s in place of 8.
- **"these five" in place of "these two"** (2026-12-31): the film ticks the work items that HERMES itself says to take
  out, and the sentence counts them.
- **The film is in the repository, and a person decides when to make it again** (2026-12-31): 7 MB more in the history
  each time, for a site that builds without network and a film that somebody looked at. Rejected: a film made by CI at
  each release, which nobody would look at before it is published; a file of the GitHub release, which the site cannot
  show since it loads nothing from another origin (`docs-site.md`).
- **The whole music is kept, not its 45 seconds**: its checksum is that of the file its author published, which shows
  where it comes from.

### Open questions

- **Q1. Does the film itself suit you?** The trial of 2026-12-31 is what this spec describes. Proposed: yes, the
  sentences and the order as they are in R2.
- **Q2. Where does the film live?** Proposed: in the repository, about 7 MB each time it is made again.

### Impacts on existing specs

- `user-pages.md` R3: the README may show one picture, that of the film; R1: "What HERMES does" shows the film.
- `continuous-integration.md`: the step that looks at the scenes, about 3 s, in the job that starts the packaged demo.
- SKOHscripts/wip, `docs-site.md`: a new requirement. An image of Markdown whose address ends in `.mp4` is shown as a
  video of the site, with its controls, the picture of the same name in `.jpg`, and nothing loaded before play; the
  generator copies the images and the videos that a page names, which it does not today. Then a release of wip, and the
  pin of HERMES.
