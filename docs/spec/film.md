# The film

_Role: the film of about one minute that shows what HERMES does to whoever finds it on GitHub or on its site: what it
shows, its music, how it is made again from the demo, and where it is shown. Files covered: `tools/film/film.mjs`,
`tools/film/stage.js`, `tools/film/script.json`, `tools/film/MUSIC.md`, `tools/film/spring-on-the-horizon.mp3`,
`tools/browser.mjs`, `.github/workflows/checks.yml`, `docs/about/film.mp4`, `docs/about/film.jpg`,
`docs/about/film-play.jpg`. Tests: `tools/test_film.py`, `tools/test_user_pages.py`._

Status: implemented on 2026-12-31, on the film that the owner approved that day. Ticket: #386.

## 1. Business need

### Problem and goal

Whoever finds HERMES on GitHub sees a logo and text. Nothing shows in less than a minute what it does for a team. The
film does, with the pages of HERMES themselves, and a person makes it again with one command when these pages change:
7 versions were released from 2026-12-27 to 2026-12-30.

### Users and roles

- **Visitor**: watches the film, often without sound, on a computer or a phone.
- **Owner**: makes it again, looks at it, and publishes it.

### Requirements

- **R1.** The film lasts 75 s at most, in 1920 × 1080 at 30 images a second. It is an MP4 file that browsers and GitHub
  play (H.264 with 4:2:0 colours, AAC sound), whose playing starts before its end is loaded, of 9 MB at most: GitHub
  takes 10 MB on a free plan.
- **R2.** It has nine parts, in this order. Each one has its sentence, and shows what the sentence says on a page of
  HERMES. The film is in English.

  | From | Page | Sentence | What is marked on the page |
  |---|---|---|---|
  | 0 s | Work items, dimmed | "Your trackers list the work" | nothing |
  | 2.5 s | Today | "HERMES helps you steer it" | by how much a cautious date went later |
  | 7.7 s | What HERMES sees | "It shows what nobody asked about, with the figures" | the chance of a release, then a work done twice |
  | 20.1 s | To do | "What comes next, in order, and why" | the work items that the first one unblocks |
  | 26.3 s | A release | "By when, really?" | its chance to be on time |
  | 34.6 s | The same page, lower | "Machine learning, trained on your past releases" | its chance at the pace of the team, then its chance with what past releases really took |
  | 44.9 s | Its "What if" | "And without these five?" | the work items that HERMES says to take out, ticked one by one; its chance without them |
  | 59.4 s | Links | "Each request, followed to the work that answers it" | a request resolved whose work is open |
  | 67.7 s | None | "Free software, on your machine" | the logo, `github.com/SKOHscripts/hermes`, "Filmed on its demo: the City Library is invented" |

- **R3.** The film is understood without sound: everything it says is written. A person has the time to read it: each
  part lasts long enough for its sentence and what is marked, at 17 characters a second, with one second more each time
  the view moves on the page.
- **R4.** It is read in a small player: the sentences are 62 px high at least on the image of 1920 px, and a page is
  shown at 1.9 times its size at least when something is marked on it.
- **R5.** The pages are those of the demo (`demo.md`), as HERMES shows them: the film enlarges them and marks them, and
  changes no word and no figure. "without these five" says the number of work items of the page. The part on machine
  learning is shown only when what it learned lowers the chance of the release: both chances are those of the page.
- **R6.** One command makes the film from a demo that runs, in under 3 minutes on 4 cores, whatever the day. Two makings
  on the same demo show the same thing at the same times.
- **R7.** When a page no longer holds what a part shows, or when a part became too short to be read (R3), the command
  stops, names the page and what it looked for, and leaves the former film. CI looks for it on every pull request,
  without making the film.
- **R8.** The music is "Spring On The Horizon" by HoliznaCC0, under CC0 1.0 (owner, 2026-12-31). The parts change on
  its bars, and the question "By when, really?" comes with its second part, at 26.3 s. Its loudness is -18 LUFS, and it
  fades out over the last 2.6 s. The repository keeps the file used, its address, its licence, the day it was read, and
  its checksum.
- **R9.** The page "What HERMES does" of the site shows the film under its first paragraph: a picture until the person
  presses play, then the controls of the browser. A link under it leads to the text of the nine parts, at the end of the
  page. Nothing plays by itself.
- **R10.** The README shows that picture below its logo, its badges, its introduction and the way to install HERMES, and
  above its warning. It leads to the page of the site, since a README shows no video that it holds.

### Business rules and data

- A bar lasts 2.069 s (116 beats a minute), and bar 0 starts at 1.464 s: the times of R2 are bars 0.5, 3, 9, 12, 16,
  21, 28 and 32, and the film ends at bar 35.5 (74.9 s). The answer of "What if" comes at bar 24 (51.1 s).
- From its second part on, the music goes by phrases of 8 bars: "By when, really?" and "Links" each start one.
- The second part of the music comes at its bar 8. To bring it at bar 12 of the film, bars 1 and 2 are played twice,
  then bars 5 and 6: each half of the beginning repeats one bar, to the sample.
- The picture of R9 and R10 is the image of the film at 12 s: a release with a chance of about 30 %, marked, under "It
  shows what nobody asked about, with the figures". The one of the README carries the sign of a player.
- The film is made with the light theme, from pages 900 px wide, 1280 px for "Links", whose table needs it.

### Errors and edge cases

- The address does not answer, or is not that of a demo, whose pages say "Demo": the command says so and writes nothing.
- HERMES has just started, and a page says that it still computes: the command opens the page again every half second,
  for one minute at most, then says so and writes nothing.
- A page answers with an error, or lacks what a part shows: R7.
- The music is absent or its checksum differs: the command says so and writes nothing.
- `ffmpeg` is absent: the command names it and writes nothing.
- The past releases no longer lower the chance of the release (R5): the command gives both chances and writes nothing.
- The film is over 9 MB: the command says its size, keeps it in the temporary folder of the machine, whose address it
  gives, leaves the former one, and ends in error. Its picture is over 200 kB: it says so and writes nothing.

### Non-functional requirements

- **Privacy**: the film shows invented data only (`demo.md` R12). The file carries no date, no name and no address of
  the machine that made it.
- **Accessibility**: the text under the film says what it shows, for whoever does not see it; nothing flashes; the film
  is reached and played from the keyboard, by the controls of the browser.
- **Weight of the site**: the page loads the picture, 200 kB at most, and not the film until the person presses play.

### Success criteria

- R1: the film of the repository has the length, the image rate, the weight, the image size and the formats that R1
  says, and its index comes before its images, read in the file itself (`tools/test_film.py::FilmTest.test_film`).
- R1, R3, R4: the script asks for 75 s at most, for sentences of 62 px, for no mark on a page enlarged less than 1.9
  times, and for an end that can be read (`tools/test_film.py::FilmTest.test_length_and_sizes`); `film.mjs --check`
  measures the time of the other parts, with the texts of the pages.
- R2: the sentences of the script and their times are those of the table of R2
  (`tools/test_film.py::FilmTest.test_script_says_what_the_spec_says`).
- R5: the texts marked are looked for in the pages, and drawn from their pictures: by reading the code.
- R7: `film.mjs --check` finds everything the film shows on the packaged demo, in the step of CI that runs it
  (`tools/test_film.py::FilmTest.test_ci_checks_the_scenes`); on a page that lacks one, it stops and names it
  (`tools/test_film.py::CommandTest.test_says_what_a_page_lacks`).
- R6: the scenes were found on three start days, and two makings on the same demo were compared, image by image:
  measured by hand, in the pull request.
- R8: the music has the checksum that `MUSIC.md` writes, and its second part comes with the main question
  (`tools/test_film.py::FilmTest.test_music`); without this file, the command stops
  (`tools/test_film.py::CommandTest.test_makes_nothing_without_its_music`).
- R9, R10: the page shows the film under its first paragraph, with every sentence of the script in text, and the README
  shows its picture between the way to install HERMES and its warning (`tools/test_user_pages.py::UserPagesTest.test_film_is_shown`).

### Out of scope / deferred

- **A film for each subject, a voice, another language**: one film, in English, with music (owner, 2026-12-31).
- **The film of the Microsoft Store**: with the Windows version (#305).
- **A part on Kairos**: once the link exists (#200).
- **A film made by CI at each release**: see Decisions.
- **Kairos's own film** (SKOHscripts/Kairos#404): `stage.js` moves to wip if Kairos needs it.
- **Making a passage alone**: the whole film takes a minute.

## 2. Technical solution

### Design

`script.json` says what the film shows and when: the sentences, the view under each, where the camera goes, what is
marked or ticked, all in bars of the music. `film.mjs` opens the pages of a running demo in the browser that
`tools/browser.mjs` starts, as `tools/layout_check.mjs` does, in three steps:

1. **Take**: for each view, it opens the page, looks for the texts that the film marks, by a selector and a pattern,
   notes their rectangles line by line, measures the reading time of R3, and takes one picture of the page at 2.5 times
   its size. `--check` ends before the pictures.
2. **Draw**: `stage.js` draws an image for a time given in seconds, on a canvas: the page under a camera, the marks,
   the sentence. Nothing in it reads the clock, so each core draws its share of the 2,247 images in any order.
3. **Encode**: `ffmpeg` joins the images and the music.

The colours come from `wip/theme/tokens.json`, the fonts from `wip/tools/suite/fonts/`, the logo from `assets/logo.svg`.

Measured on 2026-12-31, on the demo of #490: 74.9 s of film in 63 s on 4 cores, 8.0 MB. The scenes were found on three
start days (2026-12-31, 2027-08-17, 2028-02-28), where only the figures change: the chance of the release is 100 % at
the pace of the team on the three, and 40 %, 34 % and 36 % with what past releases took. At the two
places where the music goes back, the sound jumps no more than at its other bars. The command of the repository
gave the film of 65 s that the owner approved first: their images, compared twice a second, are alike at 0.9998 (SSIM).

### Data model and migrations

None: the film touches neither the store nor the profile.

### Interfaces

- `node tools/film/film.mjs <address of a demo> [--check]`: writes `docs/about/film.mp4`, `docs/about/film.jpg` and
  `docs/about/film-play.jpg`, the picture with the sign of a player, or only looks at the pages. Exit 0 when done, 1 on
  an error of § Errors, 2 on a wrong use, or without a browser.
- `tools/film/script.json`: `music` (the first bar in seconds, the beats a minute, the bars played again, each as the
  bar where it ends and the bar where it goes back), `opening`, `shots`, `closing`, `end`, all in bars, and `poster`, in
  seconds. A shot with `stay` keeps the page of the one before, under another sentence. `{count}` in a sentence is the
  number of work items that HERMES says to take out.
- `tools/browser.mjs`: `launch(script)` starts the browser for the scripts of `tools/`.
- `tools/film/spring-on-the-horizon.mp3`: 3.7 MB, as downloaded.
- `tools/film/MUSIC.md`: title, author, address, licence, day, SHA-256.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 | `tools/film/film.mjs` (`encode`, `make`) | `tools/test_film.py` |
| R2, R4 | `tools/film/script.json`, `tools/film/stage.js` | `tools/test_film.py` |
| R3 | `tools/film/script.json`, `tools/film/film.mjs` (`readable`) | `tools/test_film.py` |
| R5 | `tools/film/film.mjs` (`take`, `locate`), `tools/film/stage.js` | |
| R6, R7 | `tools/film/film.mjs`, `tools/browser.mjs`, `.github/workflows/checks.yml` | `tools/test_film.py` |
| R8 | `tools/film/film.mjs` (`ready`, `encode`), `tools/film/script.json`, `tools/film/MUSIC.md` | `tools/test_film.py` |
| R9 | `docs/about/index.md`, the generator of wip | `tools/test_user_pages.py`, the generator's tests, in wip |
| R10 | `README.md` | `tools/test_user_pages.py` |

### Decisions and pitfalls

- **Images drawn one by one, not a screen recorded** (2026-12-31): a recording depends on the speed of the machine,
  drops images, and blurs the text when it is enlarged. Drawn from one picture at 2.5 times the size of the page, the
  text stays sharp, and the film is the same on any machine.
- **No slow zoom during a shot** (2026-12-31): it moved every pixel of every image, and the text trembled. The first
  trial weighed 19 MB with it; without it, and with a little more compression, the next one weighed 6 MB.
- **One picture at a time** (2026-12-31, pitfall): Chrome mixes up the pictures that several pages take together: 3
  pictures of the page "Links" out of 4 were made of tiles. Taken one after the other, none of 17 was, and it takes no
  longer.
- **The page is laid out again once its fonts are there** (2026-12-31, pitfall): a table laid out before keeps a column
  one pixel wider, in some makings and not in others.
- **Pages 900 px wide**: at 1280 px, the text of a page is under 20 px high on the image, and closer shots cut the
  sentences on the right.
- **Longer than the 45 s of #386** (2026-12-31): the owner found the parts of the first trial too fast to be read. Each
  shot has about 2 s more, which gave 65 s. The part on machine learning adds 10 s. The order is that of #386.
- **A part says "machine learning"** (owner, 2026-12-31: the film must make it understood). It shows what it changes, on
  the page of the release: the same chance twice, at the pace of the team, then with what past releases really took. It
  answers "By when, really?", where the difference is seen at once. Rejected: "Categorise", where the values that HERMES
  learned to suggest are 4 lines among 40; the page "Training", which explains more than it shows; another sentence on
  "What HERMES sees", whose signs are not all learned.
- **What the page says of its own limits stays in the image** (2026-12-31): under the corrected chance, "too few past
  releases to say what it is worth". The film hides no word of a page (R5).
- **The beginning of the music is prolonged** (2026-12-31), so that its second part still comes with the main question.
  Rejected: starting the film before the music, in silence; letting the change fall in the middle of "What HERMES sees".
- **"these five" in place of "these two"** (2026-12-31): the film ticks the work items that HERMES itself says to take
  out, and the sentence counts them.
- **The film is in the repository, and a person decides when to make it again** (2026-12-31): 7 MB more in the history
  each time, for a site that builds without network and a film that somebody looked at. Rejected: a film made by CI at
  each release, which nobody would look at before it is published; a file of the GitHub release, which the site cannot
  show since it loads nothing from another origin (`docs-site.md`).
- **In the README, below the logo, the badges and the introduction** (owner, 2026-12-31), as in that of Kairos: the
  visitor reads what HERMES is and how to have it, then sees it. It stays above the warning. It first came right under the
  title, above every word.
- **The whole music is kept, not only what the film plays**: its checksum is that of the file its author published,
  which shows where it comes from.

### Open questions

None.

### Impacts on existing specs (applied)

- `user-pages.md` R3: the README shows one picture, that of the film; R1: "What HERMES does" shows the film.
- SKOHscripts/wip, spec of the documentation site, its R26: a page shows the images and the videos that it names
  (SKOHscripts/wip#87). The pin of HERMES holds it.
