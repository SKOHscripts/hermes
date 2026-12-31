# The invented project

_Role: City Library, the invented project that shows what HERMES can do: what its trackers hold, what each page shows
of it whatever the day, and the first start of a new HERMES, which opens on it. Files covered:
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/CityLibrary.kt`,
`conformance/src/commonMain/kotlin/com/skohscripts/hermes/conformance/CityLibraryTexts.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/Demo.kt`, `profiles/city-library.json`. Tests:
`CityLibraryTest.kt`, `CityLibraryPagesTest.kt`; for lot 2, `FirstProjectTest.kt`, not written yet._

Status: approved by the owner on 2026-12-31; lot 2 (R13 to R20, #491) is not implemented. Lot 1 (R1 to R12, #490)
implemented on 2026-12-31.

## 1. Business need

### Problem and goal

Whoever discovers HERMES does so without a project to give it, and sees little of what it is for.

- **The demo was too small and aged.** Until 1.6.0 it held 12 work items dated January and February 2026. On 2026-12-31
  its release page said that nothing was done in the last 26 weeks and gave no cautious date, its roadmap was empty,
  its weekly report counted nothing created and nothing closed, and 5 of the 8 signs of "What HERMES checks" lacked data.
- **It showed one tracker, and recorded nothing.** So 9 features that need several trackers, and 8 that need what HERMES
  records, were closed to it.
- **A new HERMES opens on nothing.** It asks how to protect data that does not exist yet, then says that there is no
  token. The invented project is one press away, in a second window, for whoever notices the button.

The goal: one invented project, whose content tells one story, that shows HERMES at work on any day of the year, and
on which a new HERMES opens. It also feeds the promotional film (#386).

### Users and roles

- **The newcomer**, who has just installed HERMES and has no tracker configured. They are the owner of their
  installation (`roles-permissions.md` R4).
- **Whoever shows HERMES to others**, with `hermes --demo` or with the film.
- **Contributors**, whose tests keep a small set of their own (R3).

### Requirements

#### The project (lot 1)

- **R1.** When HERMES runs as a demo, it shows **City Library**, the online service of an invented network of
  libraries, as § The story and § What the trackers hold give it: three delivery trackers, one request tracker, 440
  work items and 18 requests.
- **R2.** When a title, a description, a comment or a request of City Library is read, it makes sense in the story.
  Each title is written by hand and is the only one of its text in its tracker. An open work item, and a closed one of
  the last 8 weeks, has a description of one to four sentences. Nothing is made by joining words from lists, nor
  numbered.
- **R3.** When the tests and WALL-E read an invented project, they keep the 12 work items of `skeleton.md` R19, whose
  dates are fixed. A demo no longer shows them.
- **R4.** When the demo starts, every date of City Library counts from that day, in working days from Monday to Friday
  (§ The calendar). The same demo opened a year later shows the same project, a year later.
- **R5.** When a page of HERMES opens on City Library, it has the content that § What each page shows gives. No page
  of the navigation is empty.
- **R6.** When "What HERMES sees" opens, once the signs are computed, it shows the signs of § What HERMES sees in it,
  on any start day. It also shows kinds that find nothing: they say that HERMES checked and invents nothing.
- **R7.** When a person tries in "What if" what HERMES suggests for a release that holds too much, the date to give it
  or the work items to move, its chance to be done by its due date becomes 85 % or more.
- **R8.** When the demo starts, HERMES already remembers former days, as if it had been used for 9 weeks: the
  forecasts of the last 4 weeks, two suggestions answered, one synchronisation, one draft of a release note (§ What
  HERMES remembers). It knows the history of each work item too, as if it had read it on those days. So "What moved", the
  drift of a release, "What came of it" and "Sync log" are filled on the first page opened, with their final figures.
- **R9.** When a demo runs, HERMES records and learns, in the temporary folder that a demo deletes when it stops
  (`desktop.md` R19). The features of § What a demo now opens are available in it. Those that would read or write
  something of the person stay closed, with the reason that they give today, "Not in a demo" (`feature-guide.md` R3).
- **R10.** When a person changes something in a demo (a work item, a label, a release, a link, a rating), or
  synchronises, the invented trackers take it, and the pages show it until the demo stops. The third tracker, which
  HERMES only reads, refuses as a real one would (`product.md` R7).
- **R11.** When `hermes --demo` starts, it prints one line by tracker: "Demo tracker <name> at <api address>, project
  <path>, token demo-token." for a delivery tracker, and "Demo request tracker at <address>, requests 4021 to 4038,
  key demo-key."
- **R12.** When City Library names a person, a library, a server or an organisation, it is invented. Its addresses are
  under `example.org`, which nobody can own; a link to a work item in its tracker leads nowhere, as today.

#### A new HERMES (lot 2)

- **R13.** When `hermes` starts with a window, for the first time, HERMES opens on City Library in that window, and
  asks nothing: neither a passphrase, nor a token, nor the keyring. It is the first time when no profile exists at the
  default path, the data folder holds no file of HERMES but its lock, and no variable gives a token.
- **R14.** When a page of this first start is shown, it says that the project is invented: the chip "Demo", with the
  sentence "This project is invented, until you give HERMES yours: what you change here is gone when it stops."
- **R15.** When the home page of this first start opens, its first card is "Welcome to HERMES", with "City Library is
  an invented project: look around and change what you like, nothing leaves this machine. When you are ready, use
  HERMES on your own project." and the button "Use my own project". The pages "Features" and "Settings" have the same
  button. The guided tour is offered under this card (`feature-guide.md` R10).
- **R16.** When the person presses "Use my own project", HERMES writes the first profile (`skeleton.md` R24), then
  restarts in the same window (`desktop.md` R13), without City Library. It asks how to protect the installation
  (`encryption.md` R9), then opens "Add a tracker" (`settings.md` R20). From there on, each start is that of their own
  project.
- **R17.** When the person closes the window without pressing it, their folders hold nothing of HERMES but the lock
  file, and the next start opens on City Library again.
- **R18.** When HERMES was started otherwise, it starts as it does today: with `--profile`, `--no-window` or
  `--network`; on Linux without a display; where a profile, the data of an installation or a token exists.
- **R19.** When a person who uses their own project wants to see City Library again, the button "Try HERMES on an
  invented project" opens it in a window of its own (`desktop.md` R18), as today.
- **R20.** When the system is in French, the pages of the first start are in French, as the first profile already is
  (`skeleton.md` R24). The content of City Library is in English in every language, and `hermes --demo` is all in
  English (owner, 2026-12-31).

### Business rules and data

#### The story

City Library is the online service of an invented network of twelve libraries: search the catalogue, borrow, reserve,
renew, pay a late fee. A team of five builds its **website** and its **mobile app**, and has released about every
eight weeks for two years. Another team, that of the city, runs the **card service**, which says whether a library
card is valid.

The team prepares **2.0, "One account for the whole family, and fees paid online"**, which was promised to the
libraries for a day that is six weeks away. It believes that it is on time: most of the work is done, and
nobody is alarmed. HERMES shows what they do not see:

1. at the pace of the past releases, 2.0 will probably be late;
2. one work item that nobody has started, the single account, holds four others;
3. a part of the mobile app waits for the card service, which plans it after the day of 2.0;
4. one work item of 2.0 waits for another that was planned in 2.1;
5. the requests about payments come in five times as fast as usual, for one cause: the notices of late fees confuse
   the readers;
6. a reminder that the website already sends is still to do in the app;
7. accessibility takes far longer than the rest, and old ideas that nobody planned will never be done.

#### What the trackers hold

| Tracker | What it is | Its parts, its access | Work items | Open | Releases |
|---|---|---|---|---|---|
| `website`, synthetic GitLab, `city-library/website` | the website | all, write | 250 | 52 | 11 delivered, 1.0 to 1.10; 2.0; 2.1 |
| `mobile`, synthetic GitLab, `city-library/mobile` | the mobile app | all, write | 150 | 30 | 8 delivered, 1.3 to 1.10, on the days of the website; 2.0; 2.1 |
| `cards`, synthetic GitHub, `city-services/cards` | the card service of another team | `backlog`, `releases`, `links`; read | 40 | 8 | 3.0 |
| `requests`, synthetic Redmine | what the libraries ask for | requests | 18 requests, 4021 to 4038 | | |

The open work items, by what they are there for:

| | website | mobile | cards |
|---|---|---|---|
| In 2.0, less what is done | 15 of 26 | 9 of 16 | |
| In 2.1 | 12 | 6 | |
| Payments, opened in the last 4 weeks, without a release | 5 | 3 | |
| Old ideas, opened 54 to 100 weeks ago, without a release | 20 | 12 | |
| In 3.0 | | | 8 |

- **The themes**: search, loans, reservations, accounts, notices, payments, accessibility, under the prefix of the
  profile. The types: feature, bug, chore. 47 open work items lack a priority or a type, so that "Categorise" has work
  and something to suggest.
- **The people**: the team is Ana Lopes, Ben Carter, Cleo Marsh, Dan Novak and Eva Strand. The work given to Dan goes
  over his capacity. Ana has a second account
  in `cards`, which HERMES proposes to join (`product.md` R32). The stakeholders are Amy Lind, for the loans, Bo Chen,
  for the readers, and Cy Moreau, for the small libraries. The team of `cards` is Ida Winter, Tomas Berg and that second
  account of Ana.
- **A delivered release** has 8 to 14 work items in each tracker, lasted 38 to 42 working days, its last work items
  taking longer to come, and ended between 1 working day before its due date and 2 after it. 1.3 to 1.9 are releases of the product, made in both trackers, and so is 2.0. 1.10 is left to
  join, in one press.
- **The requests** have each state of a link: four not linked, four in progress, two to arbitrate, two decided, two to
  close, one reopened, three done. One of them holds a work item of 2.0.
- **The families**: "Family accounts" is a parent work item with six children in both trackers. One child has a
  comment and a picture, so that a release note has sections to edit and an image to embed.
- **The days off**: the public holidays of the United Kingdom, and one invented day, the inventory of the libraries, 8
  working days after the start.

#### The calendar

- Day 0 is the day on which HERMES starts, in the time zone of the machine. A day "-5" is 5 working days before it,
  "+20" is 20 after it.
- Nothing happens on a Saturday or a Sunday, nor after day 0. When day 0 is a Saturday or a Sunday, the last working
  day before it is "-1".
- The oldest work item is opened on day -518, about two years before. 1.10 ended on day -32. 2.0 started on day -31 and
  is due on day +31; the team filled 2.1 on day -20, which is due on day +83; 3.0 of `cards` is due on day +45.
- City Library stays that of its start day while HERMES runs: past midnight, nothing new happens in it.

#### What HERMES sees in it

| Sign (`insights.md`) | On what | Shown |
|---|---|---|
| K1. Holds the others | "Give each reader one account for the website and the app", in 2.0, holds 4 | on any day |
| K2. The plan contradicts itself | in `website`, a work item of 2.0 waits for one of 2.1; in `mobile`, one of 2.0 waits for one of `cards`, planned in 3.0 | on any day |
| K3. Already done elsewhere | "Send a reminder two days before a loan is due", done in `website`, open in `mobile` | on any day |
| K4. The release holds too much | 2.0, over the two trackers: HERMES suggests a date. 2.1 of `website`: HERMES names work items to move | on any day, each with a chance from 10 to 50 % |
| K6. Will not be done | the 32 old ideas | on any day |
| K7. A subject rises | payments, 8 in 4 weeks | on any day |
| K8. A subject takes longer | accessibility | on any day |
| K5. The open work grows | nothing | "None now." |
| K10. The pace drops | nothing | "None now.", and "Not checked" from 22 November to 23 January |

That is 9 suggestions of 7 kinds, 5 of them predictions.

#### What HERMES remembers

- **Its forecasts** of 2.0 and 2.1, in both trackers, on days -20, -15, -10 and -5. The cautious date of 2.0 went back by
  3 weeks or more in 4 weeks: the page of 2.0 of `website` says "Its end recedes as fast as time passes.", and "What
  moved" says at least three things since the week before: 2.0 no longer holds its due date, two work items came into
  it, two are blocked.
- **Two answers**: on day -42, a suggestion about 1.10, which was followed and then done by its due date on day -32;
  and on day -40, one put aside as "Not useful", with its reason.
- **One synchronisation**, on day -5: five changes, and none that failed.
- **One draft** of a release note, that of 1.10, dated day -29.
- **One work item of `cards`** taken in "To do", the answer that the mobile app waits for.

#### What each page shows

| Page | What the newcomer sees there |
|---|---|
| Today | figures on each card, 2.0 at risk, its next due date, what moved, the first insight |
| To do | each queue filled, the waiting list, one work item of `cards`, an inconsistency |
| What HERMES sees | 9 suggestions, two answers with what came of them |
| Work items | 440 work items to filter, children under their parent, stale and incomplete ones, how long each stays in its state |
| Categorise | 40 work items to complete, those of the two trackers that HERMES writes to, with suggested values and how often they were right |
| Themes | 7 themes with their progress, in the trackers that hold them |
| Releases | the corrected dates, a timeline of 5 open releases, 19 finished ones |
| Release 2.0 | its chance, its two dates, their drift, the weeks when it may end, "What if", which tracker decides the end |
| Release notes | one draft to edit and to export |
| Links | the 14 links of 18 requests, their ratings, two to arbitrate, two to close |
| Synchronise, Sync log | what a synchronisation would change, more than 50 writes, so that HERMES asks before it runs (`dry-run.md` R9), and what the last one did |
| Report | work items created and closed in the last 7 days, two to raise, what moved |
| Product | three trackers, one wait between two teams, the joined releases, two proposals to answer |
| Load | five people, the work that remains and their days, one above capacity |
| Learning | what is recorded, what the past taught, how often it was right |

#### What a demo now opens

| Open in a demo from now on | Still closed in it, and why |
|---|---|
| See which release will be late | The settings, the labels, the trackers and the tokens: a demo has neither profile file nor keyring |
| See what will probably not end soon | Encrypt the data, add HERMES to the applications menu: they are about the installation |
| Sort many work items at once | Save the base to a file, restore it: a real history would enter an invented project |
| See whether the assigned work fits | Forget what was learned: it is gone when the demo stops |
| See what is kept of the history | Each feature that is a key of the profile |
| Learn from your past releases, choose what the dates learn from: to read, the choices being those of City Library | |
| See what your texts taught HERMES | |

### Errors and edge cases

- **The demo cannot start** (no free port for a synthetic tracker, a temporary folder that cannot be written): `hermes
  --demo` prints "The invented project did not start: <cause>" on the standard error and stops (exit 2), with nothing left
  of its folder. A first start prints the same and goes on as R18 does, so that HERMES stays usable.
- **The first profile cannot be written** when "Use my own project" is pressed: nothing stops, and the page says
  "HERMES could not write <path>: <cause>. The invented project stays open."
- **The button pressed twice, or in two windows**: one restart (`desktop.md` R13); the second page waits for it.
- **A second launch during the first start** brings its window to the front (`desktop.md` R3): it starts no second
  one.
- **A first start with `--dry-run` or `--port`** takes the option as a demo does; `--dry-run` applies to City Library
  alone.
- **The person quits after "Use my own project" and before giving a tracker**: the next start is that of their
  project, whose home page says that there is no token and offers City Library in a second window (`feature-guide.md`
  R8, R25).
- **A profile that was deleted while the data stays**: this is no first start, and HERMES writes the first profile
  (`skeleton.md` R24).
- **Another machine, or a page of another site**, that sends "Use my own project" is refused (403), like "Quit".
- **A demo left open for days**: its ages grow with the clock, no date moves, and 2.0 ends up past its due date.
- **Signs not computed yet**, in the first second: "What HERMES sees" says so, as for any project (`insights.md`
  R17).
- **A clock set far away**, in 1980 or in 2080: City Library follows it. Without a holiday table for that year, the
  dates count no holiday, as `forecast.md` R16 says.

### Non-functional requirements

- **Speed**, on the CI machine and with the packaged application: the first page answers within 5 s of the start, with
  its work items; each page then answers in under 1 s; the last sign is there within 30 s. Measured with the packaged
  application on 2026-12-31, 4 cores: 4.1 to 4.4 s for the first page, 4.5 to 4.8 s for the last sign.
- **Privacy**: a demo and a first start read and send nothing outside the machine, and read neither the keyring nor a
  file of the person.
- **Size**: the texts of City Library add 200 KB at most to the application.
- **Languages**: R20. The new sentences of R14, R15 and of the errors are in the two catalogues (`work-queues.md`
  R35).
- **Accessibility and widths**: the pages of the demo pass the browser check at its five widths
  (`application-theme.md` R17).

### Success criteria

- R1: the counts of § What the trackers hold (`CityLibraryTest.kt::holdsWhatTheSpecCounts`).
- R2: no title twice, a description where one is asked, no pair of titles that HERMES takes for the same work but that
  of K3 (`CityLibraryTest.kt::everyTitleIsItsOwn`, `CityLibraryPagesTest.kt::findsOneWorkDoneTwice`).
- R3: the 12 work items unchanged, and read by WALL-E (`WallETest.kt`, `FakeGitLabTest.kt`); a demo that shows none of
  them (`CityLibraryPagesTest.kt::opensOnCityLibrary`).
- R4: on five start days, a Monday, a Saturday, a 17 August, a 26 November and a 29 February, the same project in
  working days, nothing after day 0 and nothing on a weekend (`CityLibraryTest.kt::countsFromTheDayItStarts`).
- R5: each page of the navigation opened, with what § What each page shows says of it
  (`CityLibraryPagesTest.kt::noPageIsEmpty`), each in under 1 s, the first within 5 s of the start and the last sign within
  30 s (`CityLibraryPagesTest.kt::staysInItsBudget`).
- R6: on eight start days, those five and three more, so that each day of the week is there, the signs of the table and no
  other, on the two releases of K4 a chance from 10 to 50 %
  (`CityLibraryPagesTest.kt::showsTheSameSignsWhateverTheDay`).
- R7: on the same eight days, both suggestions of K4, then "What if" with each (`CityLibraryPagesTest.kt::whatIfBringsTheReleaseBackOnTime`).
- R8: what moved, the drift, the two outcomes, the synchronisation and the draft, on the first page opened
  (`CityLibraryPagesTest.kt::remembersFormerDays`).
- R9: each feature of the table, open or closed with its reason, and the temporary folder gone after the stop
  (`CityLibraryPagesTest.kt::recordsInItsOwnFolder`, and the features of a demo by the test of `feature-guide.md` R3).
- R10: a work item changed, a synchronisation, and a write refused by the third tracker
  (`CityLibraryPagesTest.kt::takesWhatIsChanged`).
- R11: the lines printed (`LaunchTest.kt::printsTheTrackersOfTheDemo`); a demo that cannot start
  (`LaunchTest.kt::saysWhyTheDemoDidNotStart`).
- R12: no address outside `example.org`, no name out of the list of the spec (`CityLibraryTest.kt::namesNothingReal`).
- R13, R17: a first start in empty folders, its pages, then the folders and the keyring after the stop
  (`FirstProjectTest.kt::opensOnCityLibraryAndLeavesNothing`).
- R14, R15: the sentence on each page, the card, its button on three pages, for the owner only
  (`FirstProjectTest.kt::saysThatItIsInvented`).
- R16: the profile, the restart in the same process, the choice of the protection, then "Add a tracker"
  (`FirstProjectTest.kt::leavesForTheirOwnProject`); a folder that cannot be written
  (`FirstProjectTest.kt::staysWhenTheProfileCannotBeWritten`).
- R18: each case of R18, and a demo that cannot start (`FirstProjectTest.kt::startsAsBeforeOtherwise`).
- R19: the button once the project is the person's own (`FirstProjectTest.kt::opensCityLibraryAgain`).
- R20: a system in French, then `hermes --demo` on it (`FirstProjectTest.kt::speaksTheLanguageOfTheSystem`).
- Speed: by the second test of R5; the CI job that starts the packaged application prints how long the work items took.
- **A1.** The owner starts a new HERMES in an empty session, looks around for five minutes, then connects their own
  project, and says what they did not understand.

### Out of scope / deferred

- **The film** (#386): its script and its scenes have their own spec. This one gives them their data.
- **City Library in French**: the owner chose English only on 2026-12-31. The texts are in one file, which a
  translation could double.
- **Pages for the invented trackers**: a link to a work item in its tracker leads nowhere. The synthetic trackers
  answer an interface for programs only.
- **A project that lives**, where new work items arrive while the demo runs: the film and the tests need the same
  picture twice.
- **The example profile** `profiles/example.json` stays what a person's own profile starts from, with its invented
  words (`skeleton.md` R25). Starting from an empty one is another subject.
- **Kairos**: its demo and its film are SKOHscripts/Kairos#404.

## 2. Technical solution

### Design

- **`CityLibrary.kt`**, in `conformance`: the class `CityLibrary(start)` gives the whole project for a start day, without
  reading a clock: a `Side` for each delivery tracker, with its work items, their events and its milestones, then the
  people, the requests, the links and the comments. `gitLab(token)`, `gitHub(token)` and `redmine(key)` fill the synthetic
  trackers with it. A work item is one line of data: its title, its theme, its release and its days (opened, started,
  reviewed, closed), counted back from day 0. The state, the labels and the history of the tracker are derived from
  these days, so that they cannot contradict each other. The days are irregular, by a draw whose seed never changes.
- **`CityLibraryTexts.kt`**: the titles, the descriptions and the comments, one line for each work item, the names that the
  story gives to some of them, by which a text or a blocker is written before its number is known.
- **`Demo.kt`**, in `app`. `cityLibrary(start)` starts the three synthetic servers, `FakeGitLabServer`, `FakeGitHubServer`
  and `FakeRedmineServer`, with this project, loads `profiles/city-library.json` with their addresses, and gives an
  `Invented`: the product, its tokens, the lines of R11, what stops the servers. `Demo.start` creates the temporary folder,
  has `Memory` write what HERMES remembers in the store and in the learning base (R8), then opens both. `Main.kt` serves
  them as those of a person, and asks `Invented.recall` for the history once the trackers are read, before the server
  listens.
- **What HERMES remembers is data, not a replay** (§ Decisions): forecasts of former days, answers, a run of
  synchronisation and a draft are written with the functions that write them in a real installation.
- **What it knows of the history comes from `CityLibrary`** (`Invented.recall`): the reading of the history of a real project
  (`backfillHistory`, `storage.md` R16 and R19) is run on the events that the class already holds, in place of a request for
  each work item; the base takes them in one transaction (`LearningStore.together`); then the past is replayed and the
  forecasts of the day are recorded again, corrected by it.
- **The first start**: `launch` asks `firstTime(env, options)`; when it is, it starts the demo with the window and the
  lock of the installation, and `Ending` gains a third value, that of `POST /own-project`. The loop of `main` then
  starts again without the demo, as after a restart, and opens `/settings/add-tracker` once the protection is chosen.
- `DemoData.kt` stays for the tests and for WALL-E. The tests that start `--demo` for a reason other than its content
  give `launch` this small project by its parameter `invented` (`smallProject` of `TestSupport.kt`).

### Data model and migrations

None. The demo writes in the tables that exist, in its temporary folder.

### Interfaces

- `hermes --demo`: the options of `skeleton.md` § Interfaces. It reads `profiles/city-library.json`, which the archive also holds, as an
  example of a profile with several trackers.
- `POST /own-project`: the right "own settings", from the machine itself, during a first start only (404 otherwise).
  303 to `/restart`; on a failure, 303 to the page it came from, with the sentence of § Errors.
- No new key in the profile, no new variable.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R2, R4, R12 | `CityLibrary.kt`, `CityLibraryTexts.kt` | `CityLibraryTest.kt` |
| R3 | `DemoData.kt` | `WallETest.kt`, `FakeGitLabTest.kt` |
| R5 to R10 | `CityLibrary.kt`, `Demo.kt`, `Features.kt`, `profiles/city-library.json` | `CityLibraryPagesTest.kt`, `FeaturesTest.kt` |
| R11 | `Demo.kt` | `LaunchTest.kt` |
| R13, R16 to R19 | `Main.kt`, `Demo.kt`, `Desktop.kt` | `FirstProjectTest.kt` |
| R14, R15, R20 | `Theme.kt`, `HomePage.kt`, `FeaturesPage.kt`, `SettingsPage.kt` | `FirstProjectTest.kt` |

### Decisions and pitfalls

All of 2026-12-31. The owner asked for a richer project that makes sense, that shows all that HERMES can do, and that
a new HERMES opens on, then approved what follows.

- **A public library.** Everybody has borrowed a book: the film and the newcomer need no explanation. It has readers,
  fees, two products and a neighbouring team. Rejected: the building of HERMES itself, today's subject, which only its
  authors understand; a shop, whose words are those of a company.
- **Three trackers, one of them on GitHub and of another team.** 9 features need several trackers, and the wait
  between two teams is what a person sees least. Two would not show a tracker that is followed and not planned
  (`product.md` R48).
- **440 work items**, checked with a prototype that served about as many, invented, to HERMES 1.6.0, outside the
  repository. Each sign has its minimum: 20 old work items for K6, 20 of a subject for K8, 60 in all for the
  predictions, two years of past for K8. Fewer work items would take a sign away; more would only cost time.
- **The two releases that hold too much were tuned on eight start days**, one for each day of the week at least: their
  chance moves with the weekday of the start, as the weeks of the past are cut elsewhere, and with the holidays. The sign leaves above
  50 %, so the due dates keep each chance away from that edge. Three things made 2.1 of `website` one whose work items
  HERMES names (R7), and not a date alone: past releases of a regular length (38 to 42 working days), whose last work items
  come slower than the first, and a release filled at once, on day -20.
- **The past begins on every day of the week.** Releases of 40 working days each, exactly eight weeks, all began on the
  weekday of the start: the forecasts learned something else on each day of the week, and the signs came and went.
- **The work planned in 2.1 was asked for over six months**, not in the last weeks: with more of it among the work items
  of the last 12 weeks, the open work of `website` grew just enough for K5 when the demo started on a Saturday or a Sunday.
- **Titles written by hand** (R2). In the first try, titles made of a verb and a noun drawn from lists gave seven
  false "already done elsewhere": HERMES compares texts, and lists look alike. The 440 titles are part of the work of
  lot 1.
- **Working days, not calendar days** (R4). Counted in calendar days, a demo opened on a Sunday would show work done
  on Saturdays, and a week with 3 working days or 7. In working days, the five days tried gave the same signs.
- **What HERMES remembers is written, not computed** (R8). Playing the former days again gives true forecasts, but one
  reading of the prototype took 12.7 s until its forecasts were there: four of them would delay the first page by a minute.
  The test of R8 checks what "What moved" and the drift say of them on the first page.
- **The history is known at the start, not read** (R8). Read as in a real project, a request for each of the 440 work
  items ended 6 s after the first page, and K4 came 5 s later. Meanwhile the dates of the day, counted without that past,
  were compared with former ones that had it: "What moved" said that a late release held its due date again. Handed at
  once, it costs about 1.2 s before the first page, and the last sign is there 0.5 s after it. Rejected: the first page
  while the history is read, which shows wrong facts for some seconds, to the newcomer and to the film.
- **The base takes many histories in one transaction.** One for each, 440 waits for the disk took 4.3 s of the start.
- **HERMES may write to the request tracker and to two of the delivery trackers, not to `cards`** (R10): a demo shows both.
- **A synchronisation of the demo asks first**: it plans 53 writes, and above 50 HERMES asks, as in a real project
  (`dry-run.md` R9). It is left so: this is what a person will meet.
- **A demo records and learns** (R9). This reopens `storage.md` "The demo keeps nothing" and `machine-learning.md` "a
  demo records nothing" (2026-12-19 and 2026-12-24). Their reason holds: the person's data is untouched, and nothing
  invented mixes with a real history. The base goes in the temporary folder too, and restoring a base stays closed.
- **The first start is the demo in the window of HERMES, not a mode of the person's installation.** Rejected: putting
  City Library in their real store and base, then cleaning it: one mistake would leave invented work in their
  forecasts. This keeps `desktop.md` "The demo of the pages is a second program" (#344) for whoever has a project: the
  reason, one process has one window and one language, does not stand at a first start, where there is nothing beside
  it.
- **The question of the protection comes after** (R13). Asked first, as today, it is about nothing: there is no data
  yet. It comes before the first token is stored, so `encryption.md` R9 loses nothing.
- **City Library comes before the question of the protection** (R13), the pages of a first start are in the language of the
  system and the content of City Library is in English, `hermes --demo` being all in English (R20), and the demo records and
  learns in its temporary folder (R9): the owner's three answers on 2026-12-31. Rejected: everything in English until "Use
  my own project", which would give a French newcomer a first page in English, against #353; the protection asked first.
- **A window only** (R18). A service, a machine without a display or a start open to the network must never show an
  invented project to colleagues who expect the real one.
- **City Library comes back until it is left** (R17). Whoever closed the window without choosing has nothing else to
  see.
- **K5 and K10 stay silent on purpose** (R6): a page where every sign shines would hide that HERMES says "None now."
  most of the time.
- **Two lots.** The film needs the first alone.

### Open questions

None.

### Impacts on existing specs

Those of lot 1 are reported. Lot 2 will change:

- `skeleton.md`: R24 (written at "Use my own project" when a window opened on City Library) and R35 (the card).
- `desktop.md`: R3 (the lock of a first start), R13 (a third way to restart), R18 to R20, and its decision of 2026-12-27
  (#344).
- `encryption.md`: R9 (after City Library).
- `feature-guide.md`: R8 and R15 (the card "Welcome to HERMES" above that of the tour) and R25.
- `settings.md`: R1 (the button on the page of a demo) and R20 (reached after the protection).
- `roles-permissions.md`: `/own-project` in the table of the addresses.
- `docs/about/use.md` (§ First start).
