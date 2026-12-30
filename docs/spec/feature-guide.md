# Feature guide: finding what HERMES can do

_Role: what lets a person find what HERMES can do without reading a manual: the table of its features, in the
application and on the site, from one catalogue that the tests compare with the code; the guided tour of the pages; the
tips, which name a feature when the data shows that it would serve. Files covered: `Features.kt`, `FeaturesPage.kt`,
`Tour.kt` and `Tips.kt`, and for the lists of its tiles and the cards of the tour and of a tip `HomePage.kt`, under
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/`, with the texts `feature.*`, `features.*`, `tour.*` and `tip.*` of the two
catalogues of the messages, and `docs/about/features.md` for the site. Tests:
`FeaturesTest.kt`, `FeaturesPageTest.kt`, `TourTest.kt`, `TipsTest.kt` and `HomePageTest.kt`._

Status: approved on 2026-12-27; implemented on that day: the table in the application (#336) and on the site (#337),
the guided tour (#338) and the tips (#339), with the reasons of a short profile (a part of R3, #349). The owner approved
both the tour and the tips that day, with every choice that this spec proposed (§ Decisions and pitfalls). The tip
`followed-requests` came on 2026-12-30 (#461). Tickets: #336
(lot 1), #337 (lot 2), #338 (lot 3), #339 (lot 4), #349, #461.

Decisions: [0002](../decisions/0002-ui-architecture.md) (pages that work without script),
[0005](../decisions/0005-provider-capabilities.md) (nothing disappears without a reason the user can read),
[0020](../decisions/0020-show-what-the-person-does-not-see.md) (a suggestion comes with its figure).

## 1. Business need

### Problem and goal

Version 1.0.0 had 57 features, and no page listed them. Measured on it on 2026-12-27:

- The home page named 30 actions, written by hand. Two were wrong: "Set the limit of work in progress" led to a form
  that sets how many lines a queue shows, and "Preview what the dependency run would write" to the preview of the whole
  synchronisation. Its tiles named nowhere 11 features of their pages, the capacity, the blocked work items and the
  encryption among them.
- It was the same for every installation. On a project that HERMES only read, without a request tracker, 9 of the 30
  actions existed on no page, and nothing said why.
- It did not say that the pages stay empty until somebody presses "Refresh".
- On the site, "Using HERMES" says what each page does in 4,900 words, without a heading to find one.

Whoever had used HERMES for months met a feature by chance, and an update did not say what it brought.

The goal, in three parts. The **table** answers "can HERMES do this, and where?". The **tour** answers "what are these
pages for?", one page after the other. A **tip** names, once a week at most, a feature that the data shows would serve.

Kairos has the three parts and has corrected them since October 2026. This spec keeps what the corrections taught
(§ Decisions and pitfalls) and not the forms: Kairos is an application that one person holds; HERMES is a set of pages
that work without script, and that several persons may open under one role.

### Users and roles

- **The newcomer** opens HERMES for the first time, on the demo or on a project that was never read.
- **The steering person** opens it every day, and installs a new version from time to time.
- **A reader**, or a role with a few rights, is told what it may do, and which right the rest needs.
- **The administrator** also learns what a key of the profile would turn on.
- **A visitor of the site** reads the table before installing anything.

HERMES knows roles, not persons (`roles-permissions.md` R2): what this spec remembers, it remembers for a role.

### Requirements

#### The table of the features (lot 1)

- **R1.** When `GET /features` is requested, HERMES answers the page "Features · HERMES" to every role: the features of
  its catalogue under the name of their page, in the order of the navigation, then "Settings of the profile" and "From a
  terminal". The line of a feature has its name, one sentence that says what it is for and, when it came after 1.0.0,
  the version that brought it. The home page links to this page beside its title. The page has no entry in the
  navigation. The features of a page are a folded panel (`application-theme.md` R11) whose line says how many they are;
  every panel is open while the table is filtered (R4).
- **R2.** When a feature is available, its name links to its place: a page and, in it, the panel, the section or the
  button that the feature is, or the sentence that says that its list is empty. The browser goes to this element, which
  has an outline. While the project holds nothing for it, the timeline of releases without a release for example, the
  link opens the page. A folded panel opens by the script of the page; without script it stays closed, with its outline.
  A feature of the terminal has no link: its line gives the command. A feature of the page "Product", and the one list
  of "To do", are listed for a product of several delivery trackers only (`product.md` R2, R44 and R45): elsewhere they
  are absent from the table, not unavailable. "Add a tracker" and the uses of each tracker (`settings.md` R19) are listed
  for every profile, and lead to the list of the trackers.
- **R3.** When a feature is not available, its name is not a link, and its line gives the first of these reasons that
  holds, in the words of its page when the page gives one:
  - the start: "Not in a demo", or "Only in the window of the installed HERMES, on Linux";
  - the tracker: "HERMES only reads this tracker, as the profile gives it no access "write"" (`product.md` R7), or "The
    <provider> connector does not give the history";
  - the profile: "The profile names no request tracker", "The profile has no <key>" or "The record is off", with a link
    to the field of the key on "Settings" for whoever may change the profile, or to the box of the object around it when
    the profile leaves this object out, or to the page of the tracker for a key of its own in a profile that lists them
    (`settings.md` R10); then, for a request tracker without a key, "No key for the request tracker",
    or that the key is stored and waits for a restart (`settings.md` R9), or that it was given for another address
    (`settings.md` R17), with a link to the secrets for whoever may give one;
  - the role: "Needs the right: <right>", as the navigation says it (`roles-permissions.md` R11), for the right to read
    the page, then for the right of the feature.

  The first three reasons say what the pages do: for a role that has the right of a feature, as soon as the project
  holds what the feature reads, its place is on its page if the table gives none of these three, and only then; but
  every key of the profile is in the form of "Settings", whatever it needs. A role without the right is told so by the
  table and the home page. "Settings" and "Learning" do not show it what only the administrator may do; the other pages
  show their forms to every role that may read them, and HERMES refuses what the role may not send
  (`roles-permissions.md` R10), as before.
- **R4.** When the address of the page has `q`, the table keeps the features whose name or sentence holds every word of
  it, whatever the case and the accents. When it has `since`, the table keeps those that this version or a later one
  brought, and the page offers one such link for each version that brought some. When nothing is left, the page says "No
  feature matches." with a link to the whole table.
- **R5.** When the home page shows the tile of a page (`skeleton.md` R11), the tile lists the names of the features of
  that page that are available, the first four, then "and <n> more", which leads to the page's heading in the table.
  When none is available, the tile gives the reason of the first (R3). A shared view, which has no table (R21), names
  all those that its addresses serve (`exports-and-sharing.md` R11).
- **R6.** When HERMES gains an address or a folded panel, its tests fail until a feature of the catalogue has it, or the
  list of what is no feature, with the reason. They also fail when the catalogue names an address, an element, a command
  or a key of the profile that HERMES does not have.
- **R7.** When a text of the guide is written, a feature, a step or a tip, it keeps the same bounds in each language: a
  name has 40 characters at most, a sentence 140, the text of a step 240; words in quotation marks are words that the
  page concerned shows. A version is written X.Y.0 and is not later than the one in preparation. The features of 1.0.0
  have no version, and the tests fix their number: a feature added later cannot come without its own.
- **R8.** When the project was never read, the home page and the page "Features" say what fills the pages, whatever was
  answered to the tour. Without a token, it is the sentence of the home page for whoever has "own settings"
  (`skeleton.md` R8), that the token waits for a restart (`settings.md` R9), or that it was given for another address
  (`settings.md` R17). With one, it is, for whoever may
  refresh, while HERMES is not reading the project by itself (`storage.md` R28; it never does when the profile says so,
  and rests after a reading that failed): "Nothing was read yet: "Refresh", on the page "Work items", reads the project
  and changes nothing in it.", with a link to this button.

#### The table on the site (lot 2)

- **R9.** The page "Features" of the site (`/about/features/`) gives the same table in English, under the same headings
  and in the same order: each feature with its name, the version that brought it when it came after 1.0.0, its sentence,
  its key or its command when it has one, then, after "Needs:", what it takes from the installation. For whoever has no
  installation yet, the top of the page says how to read a line, its needs, its key and its version, and that a role
  needs a right too. The page is written by hand, and a test compares its lines with the catalogue: it fails when one
  is missing, too many, out of place or different.

#### The guided tour (lot 3)

- **R10.** When a role that has not answered yet opens the home page, HERMES offers the tour in a card (R15): "<n> short
  steps, each on its page, say what HERMES does and where.", with "Take the tour" and "No thanks". The page "Features"
  has "Take the tour" at all times. Neither has it for a role whose tour would have one step.
- **R11.** When the tour is offered, counted or walked, it has the steps of § The steps of the tour whose feature is
  available (R3), and no other: without a request tracker, the step of the links is left out and the tour counts 6.
- **R12.** When a role opens the page of the step that its tour has reached, HERMES shows above the title the card of
  the step: "Guided tour, step 2 of 7", the text, "Previous" except on the first step, "Next: <page>", or "Finish" on
  the last, and "Quit the tour". "Previous" and "Next" open the page of their step. The other pages show nothing of the
  tour.
- **R13.** When the project was never read, each step starts with what fills the pages, which "Features" does not say
  again under its card: the sentence of R8 or, while HERMES reads the project by itself (`storage.md` R28), "HERMES is
  reading the project by itself: the pages show what it read once it has finished.", but on "Work items", which says it
  in its own words (`backlog.md` R1). The tour starts there: once the project was read, the same step shows without it.
- **R14.** When a role presses "No thanks", "Quit the tour" or "Finish", the tour is over: the page where it pressed
  says "The page "Features" can start the tour at any time.", and HERMES offers it no more. When it leaves the tour at a
  step, the home page says "The tour waits at step 3 of 7.", with "Continue the tour" and "Quit the tour". The page of
  the step shows its card on the day of the last move only: a tour left on "To do" does not stay on a page that is
  opened every morning.

#### One card on the home page (lot 3)

- **R15.** When the home page opens, it shows one card of the guide at most: that of the tour (R10, R14) or, without
  one, a tip (R16). It shows none while the delivery tracker has no token (`skeleton.md` R8) or while it tells a failure
  (`application-theme.md` R27), that of a reading that HERMES started by itself included (`storage.md` R29). The
  proposal of the entry of the applications menu (`desktop.md` R5) stands above the card of the tour, and no tip shows
  beside it. No other page shows a tip, and the home page has no field to fill: no tip comes while somebody is writing.
  A card is part of the page that opens: afterwards HERMES adds nothing, moves nothing and takes the focus from nobody.

#### The tips (lot 4)

- **R16.** When the sign of a tip holds and nothing shows that its feature was used (§ The tips), the home page shows
  the tip: the name of the feature, one sentence with a figure of the installation, "Show me", "Later" and "Do not show
  again". In the sentence of the tip "release-note", the name of the release leads to its page (`forecast.md` R36).
  A tip whose feature is not available (R3) is not shown. When several could be, the first of § The tips is.
- **R17.** When a role presses "Show me", HERMES opens the place of the feature (R2), and the tip does not come back.
  "Later" brings it back after 4 weeks if its sign still holds. "Do not show again" ends it, and HERMES says that the
  page "Features" turns off all of them.
- **R18.** When a role has answered the tour, the first tip waits 7 days; each other one waits 7 days after the last
  answer. A tip that nobody answers stays while its sign holds: it does not leave for another as time passes, but one that
  stands before it in § The tips comes first as soon as its sign holds.
- **R19.** When features that are available to a role (R3) came after the last version that it has seen, the first tip
  is "New in HERMES <version>", with their names, three at most, then "and <n> more", and "Show me" opens the table from
  the first version that brought one of them (R4). A role that skipped two versions gets the features of both. After
  "Show me" or "Do not show again", the next version that brings something is announced in its turn; after "Later", the
  same tip comes back (R17).
- **R20.** When a role presses "Turn the tips off" on the page "Features", no tip is shown to it. "Turn the tips on"
  brings them back, with none of the answers given before.

#### The demo from the pages

- **R25.** The line of the table that names `hermes --demo` also stands for the button that opens it from the pages
  (`desktop.md` R18, R20), which the home page shows to a newcomer whose pages nothing fills, under the sentence of R8.

#### What is remembered (lots 3 and 4)

- **R21.** When a role answers the tour or a tip, HERMES keeps the answer for this role, across restarts and updates.
  While the application is open to anybody (`roles-permissions.md` R4), the answers are nobody's in particular, and the
  first administrator takes them over. A shared view has no guide: `/features` answers 403 (`exports-and-sharing.md`
  R11), and its home page has no card. No figure, forecast or export reads the answers.

### Business rules and data

#### What a feature is

- A feature is what a person can do or read in HERMES and can name. One feature has one line, and one line one feature:
  two things that a person would look for separately are two features.
- Signing in and out, unlocking an encrypted installation, the home page, the files of the theme, "Quit",
  "Restart HERMES" and the guide itself are no features, nor are the folded runs of "Sync log", sections of "Settings",
  insights of "What HERMES sees" and ends of a table, such as "Finished releases" (R6).
- Its sentence says what it serves, not the list of its buttons, which would go stale, and says neither "always" nor
  "never".
- The features of `docs/inventory/` (`GRD-01`) are something else: they describe the reference implementation.

#### When a feature is available

- What a feature takes from the installation is a list of needs, those of `Need` in `Features.kt`, in the order of the
  reasons of R3: that HERMES is not a demo; that "Settings" offers the entry of the applications menu to who asks
  (`desktop.md` R5); that HERMES may write to the delivery tracker, which the access "read" (`product.md` R7) does not
  allow, or, for the dry run, to one of the two trackers; that the connector gives the history; that the profile names a
  request tracker, has `dependencies`, `dependencies.headings`, `dependencies.themes` or `categorisation`, or does not
  turn `learning.record` off; that the request tracker has a key.
- What it takes from the role is the right to read its page, then the right of the address that does what the feature
  says (`roles-permissions.md` R10). A reader sees "Edit a work item" with "Needs the right: Work items: write", and
  the tile of the home page does not promise it.
- The availability is that of the installation, neither of its data nor of a failure. The timeline of the releases is
  available on a project without a milestone, whose page says that it has none; a base that did not open is said on the
  page "Learning".
- **With several trackers**, a feature is available when one of them at least gives it, and its line names the others with
  the reason of each (`product.md` R51). The tour does not change. The sign of a tip is read tracker by tracker, and the
  tip names the first one where it holds. The sentence of R8 goes with the first tracker read.

#### The catalogue

It is `FEATURES` of `Features.kt`, one line per feature: its page and the element of this page that it is, what it
needs, the address that does what it says, those that serve it too, and the version that brought it when it came after
1.0.0. Its name and its sentence are in the catalogues of the messages. 57 features have no version, those of 1.0.0.

"Settings of the profile" has what one key of the profile turns on: the place of such a feature is the field of the
key, and its line gives the key under the sentence. The sentence of `author-reminders` says that WALL-E sends them.

#### The steps of the tour

| Step | Its feature | Its text |
|---|---|---|
| Work items | `refresh` | "HERMES shows a copy of the project, dated under the title. "Refresh" reads the project again and changes nothing in it. Each line is a work item with what it lacks; the panels above the list say where the work waits." |
| To do | `queues` | "The open work in the order to take it, queue by queue; the rules of this order stand above the list. "Copy for the team" copies it, ready to paste in a message." |
| Milestones | `release-dates` | "The day each release should end at the pace of the team and, when enough work was done lately, a later one that is safer to promise. "Roadmap", under the table, shows where the releases that have dates overlap." |
| Links | `links` | "What the stakeholders ask, and the work items that answer it. Each stakeholder rates the requests, and the final priority orders the list." |
| Synchronise | `dry-run` | ""Synchronise everything" reads the trackers, then writes in them what the links and the blockers change. While the dry run is on, it writes nothing and lists what it would write." |
| Report | `report` | "What was created, closed and blocked in the last days, beside the period before: the page to open before a meeting of the team." |
| Features | none: the step is there for every role | "The tour ends here. This page lists everything HERMES can do, each feature with a link to its place, or the reason why it is not available here." |

A tour of one step is not offered: that of a role that may open none of the other pages.

#### The tips

In their order. "The feature was used" is read, as the sign is, in the store, the cache or the profile: a tip that
cannot know it is not made (R16).

| Tip | Its sign | The feature was used when | Its sentence |
|---|---|---|---|
| what is new (R19) | a feature came after the last version that the role has seen | the tip was answered for this version, "Later" aside | the names of the features |
| `dry-run` | the dry run is on, not forced by `--dry-run`, and it held back the writes of each of the last 3 synchronisations or more, as the history says (`dry-run.md` R7): a synchronisation of the links alone is not counted | the project keeps a choice of the dry run | "The dry run held back the writes of the last <n> synchronisations: nothing was sent. When its list is right, turn it off." |
| `release-note` | a release was finished: a closed milestone with 3 closed work items or more, delivered ones (`product.md` R12), the last of which was closed within the last 14 days; of several, the last one finished | the project has a draft; with several trackers, one of them has | ""<milestone>" ended with <n> work items delivered: a release note can be drafted from them." |
| `workbook` | the profile names other stakeholders than `priorities.owner`, and 5 requests or more, linked with a work item and not finished (closed, or of a status that ends one, `links.md` R27), have no rating from any of them | a workbook was imported once | "<n> requests wait for the rating of other stakeholders: a workbook collects the ratings in one file." |
| `initiatives` | 2 themes or more have open work items, and the queues of "To do" leave out 20 lines or more | the project has initiatives | ""To do" leaves out <n> lines: initiatives say which themes come first." |
| `learning` | a milestone is open, and the record knows 5 delivered releases of the project or more (`machine-learning.md` § The past of the releases) | learning is on (`machine-learning.md` R1) | "HERMES knows <n> past releases of this project: it can learn from them how many work items will still be added to the next ones." |
| `followed-requests` | the profile names a request tracker, and one request at least is linked | HERMES reads the tracker of the requests whole (`product.md` R77) | "HERMES knows <n> requests of this tracker, those that you linked. Tick "History" and it reads them all: it then finds the ones close to a work item and, where their past allows it, says which will probably not be closed soon." |

The figure of `dry-run` counts synchronisations. `workbook` and `followed-requests` read the links of the page "Links" (`product.md` R49).
`dry-run` and `learning` read each tracker, `release-note` each one that takes part in the releases and `initiatives` each
one that takes part in the queues (`product.md` R48); these four name, in a product of several, the first where the sign holds.
The lines that `initiatives` counts are those that the list of this tracker alone leaves out, which the filter of "To
do" shows. The version of "New in HERMES <version>" is the latest that brought one of the features it names; a role
whose version HERMES does not know, as it never answered the tour, is told nothing new. An answer to a tip counts only
once the tour is over, as the card of a tip shows only then.

The bounds of these texts, the four names of a tile, the 7 days and the 4 weeks, which are those of an insight
(`insights.md` R11), are constants and not settings: whoever wants no tip turns them off (R20).

### Errors and edge cases

- *First start, without a token*: the home page says that the token is missing, and offers no tour (R15). The page
  "Features" says it too (R8), and can start the tour.
- *A demo*: its data is deleted when it stops, so it offers the tour at each start. A tip, which waits 7 days, does not
  come.
- *A role that several persons use*: the answer of one is the answer of all. The table and "Take the tour" stay there
  for the others.
- *The feature of the current step is no longer available*, a right taken away for example: the tour is at the next step
  that is.
- *A form sent by a page that is out of date*, with a step or a tip that no longer exists: nothing changes, and the home
  page opens.
- *The answers of a role cannot be read*: they count as none, and the tour is offered again.
- *An older version is started again on the same data*: nothing is new; the version that the role has seen does not go
  back.
- *A role is deleted, then created again under the same name*: it finds its answers.
- *A page of the tour shows a form that somebody is filling*: the card is above the title and does not move. "Next"
  leaves the page as any link does.
- *A page that answers a form refused by HERMES*: it shows no card, so that nothing stands between the person and the
  problem.

### Non-functional requirements

- **Performance**, on the JVM with 4 cores and 10,000 work items in the cache: `/features` answers in under 200 ms, and
  a card adds less than 100 ms to the home page. Neither reads a tracker nor computes a forecast.
- **Without script**, everything works, but for the panel that opens by itself (R2).
- **Accessibility**: a card is a region named by its title, read and reached with the keyboard in the order of the page;
  the outline of R2 is a line, not a colour alone; the reason of R3 is text.
- **Security**: the address that a button opens comes from the catalogue, never from the form. The forms refuse a
  request from another site, as the others do.
- **Privacy**: nothing leaves the machine. HERMES counts neither the pages opened nor the cards shown.

### Success criteria

- R1: every feature is there, once, under its page, for a reader as for the administrator
  (`FeaturesPageTest.kt::listsEveryFeatureUnderItsPage`).
- R2, R3: the link of each feature leads to an element of its page or to a page that shows more than why it is empty,
  and a feature without a link has none; the links of the reasons lead to a field of "Settings". So it is for the
  administrator, on a tracker that HERMES writes to, in the window of an installed HERMES; on one that it only reads; on
  a profile that has the required keys only; in a demo (`FeaturesTest.kt::theTableAndThePagesAgree`). In a browser, each
  element is in the window, in an open panel, with an outline (`tools/layout_check.mjs`, on the demo).
- R3: the four reasons, in their order, with their links, for an administrator and a reader
  (`FeaturesTest.kt::saysTheFirstReason`).
- R4: `FeaturesPageTest.kt::searchesWithoutCaseNorAccent`, `FeaturesPageTest.kt::keepsWhatCameSinceAVersion`,
  `FeaturesPageTest.kt::saysThatNothingMatches`.
- R5: for an administrator, a reader and a shared view, on a whole profile, on one that has the required keys only for
  a tracker that HERMES only reads, and in a demo, no tile promises what is not available, and none is left without a
  list or a reason (`HomePageTest.kt::listsWhatTheReaderCanDoHere`).
- R6: the addresses of a start with and without a window, against the catalogue, both ways
  (`FeaturesTest.kt::everyAddressHasItsFeature`); the keys and the commands
  (`FeaturesTest.kt::everyKeyAndCommandExists`); the folded panels of every page, in the installations of R2
  (`FeaturesTest.kt::theTableAndThePagesAgree`).
- R7: `FeaturesTest.kt::theTextsKeepTheirBounds`, `FeaturesTest.kt::theQuotedWordsAreOnThePage`,
  `FeaturesTest.kt::aNewFeatureHasItsVersion`, in both languages.
- R8: both pages without a token, with one, then after the refresh (`HomePageTest.kt::saysWhatFillsThePages`, also while
  HERMES reads by itself, `FeaturesPageTest.kt::saysWhatFillsThePages`).
- R9: `FeaturesTest.kt::theTableOfTheSiteIsTheCatalogue`.
- R10: offered until it is answered, with how many steps it has, and started at any time
  (`TourTest.kt::offersTheTourUntilItIsAnswered`).
- R11: the steps whose feature is available, and no other (`TourTest.kt::leavesOutTheStepsThatAreNotAvailable`).
- R12: `TourTest.kt::followsTheStepsFromPageToPage`, `TourTest.kt::leavesTheTourAloneForAFormOutOfDate`; the tour is
  walked to its end in a browser at 360 and 1280 px, where no page scrolls sideways (`tools/layout_check.mjs`).
- R14: over for good, taken up again the next day, finished at its last step (`TourTest.kt::isOverForGood`,
  `TourTest.kt::waitsAtItsStepTheNextDay`, `TourTest.kt::followsTheStepsFromPageToPage`).
- R13: `TourTest.kt::saysThatNothingWasReadUntilTheRefresh`, `TourTest.kt::saysThatThePagesFillByThemselves`.
- R15: one row for each state of the home page, and what it shows, the proposal of the menu entry beside the tour among
  them (`HomePageTest.kt::showsOneCardAtMost`); no page but the home page shows a tip
  (`TipsTest.kt::onlyTheHomePageShowsATip`).
- R16: for each tip, one test where it shows, one just under its sign, one where the feature was used; that of the
  initiatives also with a profile that names themes and no queue (`TipsTest.kt::everyTipHasASignAndAProof`); that of the
  release note with three trackers, one of them out of the releases (`TipsTest.kt::namesTheTrackerOfTheRelease`);
  that of learning (`TipsTest.kt::namesWhatLearningWouldAdd`); that of the followed requests, with one link and without any, and once their tracker is
  read whole (`TipsTest.kt::saysWhatTheHistoryOfTheRequestsBrings`).
- R17: `TipsTest.kt::answersATip`.
- R18: `TipsTest.kt::waitsBetweenTwoTips`, `TipsTest.kt::staysUntilItIsAnswered`.
- R19: `TipsTest.kt::namesWhatCameSinceTheVersionSeen`, for an administrator and a reader; `TipsTest.kt::announcesTheNextVersion`,
  after each of the three answers.
- R20: `TipsTest.kt::turnsTheTipsOff`.
- R25: `FeaturesTest.kt::everyAddressHasItsFeature`, where the button's address belongs to that line; where it shows is
  proved by `desktop.md` R18 and R20.
- R21: `TourTest.kt::keepsTheAnswersOfEachRole`, `TourTest.kt::keepsTheVersionOfTheFirstAnswer`,
  `TourTest.kt::theFirstAdministratorTakesTheAnswersOver`, `TourTest.kt::aSharedViewHasNoGuide`.
- The budgets of § Non-functional requirements are measured once, in the pull requests of lots 1 and 4.

Acceptance, by the owner:

- **A1.** Somebody who has never opened HERMES starts the demo and takes the tour. The owner then names three things
  that HERMES can do: this person finds each through the page "Features", without help, in under a minute.
- **A2.** After 4 weeks of use, the owner says of each tip that came whether it was true and whether it served. One that
  served nobody leaves the list.

### Out of scope / deferred

- **Forms hidden from the role that may not send them** (R3): a choice for `roles-permissions.md`, which refuses them
  today.
- **Arrows that point at the elements of a page, pictures, videos**: they break or go stale at each change of a page,
  and need script.
- **A tip about a feature whose use leaves no trace** (§ Decisions and pitfalls).
- **A notification outside HERMES.**

## 2. Technical solution

### Design

- `Features.kt` holds the catalogue: `Feature(id, page, element, needs, action, others, key, command, since)`. `action`
  is the address that does what the feature says, as the routes write it, and gives its right by `permissionFor`;
  `others` are the other addresses that serve it (R6).
- `Here`, in the same file, is how the installation stands: the start, the two trackers as it built them, the profile,
  and whether the project was read. It holds or lacks each `Need`, and `refuses(feature, viewer)` gives the first
  reason, or nothing: the first need that is lacking, in the order of `Need`, then the first right. `Main.kt` builds it
  at each request for the two pages.
- `fieldOf(key)` of `SettingsPage.kt` names the field of a key, for the links of that page to what was refused
  (`settings.md` R3) as for those of the table.
- `fold()` of `Theme.kt` asks for the identifier of its panel, so that no panel comes without one; with several
  trackers, the name of the tracker ends it, as it ends that of the card of the dry run. The other elements that a
  feature names have theirs in their page.
  `app.css` outlines `:target` as it does the focus; `app.js` opens the panels that hold what the address names.
- `FeaturesPage.kt` answers `GET /features`, and says what fills the pages (R8) for the home page too, whose lists come
  from the catalogue (`HomePage.kt`).
- `Tour.kt` holds the steps, the answers of a role and `POST /features/tour`. `RoleGate` puts the step in the `Viewer`
  of a `GET` whose path is that of its page, as it does the state of the dry run, and `page()` of `Theme.kt` shows the
  card above the content: the pages of the steps do not know the tour. Two pages do: the home page, for its card, and
  "Features", for "Take the tour".
- The sentence that ends the tour (R14) is the notice of an action (`application-theme.md` R27), which "Features" and
  "Report" (`weekly-report.md` R1) show for it, as the other pages of the tour did already.
- `RoleStore.save`, by which every way to create the first administrator goes, hands the answers of the open application
  over to that role (R21).
- `Tips.kt` holds the tips, each with its sign, its proof and its sentence, the first one that shows (`card`), the
  card (`tipCard`) that `HomePage.kt` shows, or another page after it, and `POST /features/tips`. A sign is read only
  when the tips before it have none to show, and the lines of `initiatives` are counted once for each reading of the
  project, day and limit.

#### Order of the work

Each lot is useful alone.

| Lot | What it brings alone | Requirements | It waits for |
|---|---|---|---|
| 1. The table | everything HERMES can do on one page, the reason for what is missing, and a home page that tells the truth and says what fills the pages | R1 to R8 | nothing else |
| 2. The site | the same table before installing | R9 | lot 1 |
| 3. The tour | a newcomer led from page to page | R10 to R15, R21 | lot 1 |
| 4. The tips | a feature, or a new version, pointed out to whoever uses HERMES already | R16 to R20 | lot 3, for its card and what it remembers |

No lot waits for another issue, and none blocks one. #246 folded the tiles of the home page, with the lists of R5; the
card of R15 stands above the figures of the day (`skeleton.md` R11). #257 and #284 bring several trackers: § When a feature is available says what changes. #273
brings the insights, which speak of the work: the home page says the fact of the first one under its figures
(`skeleton.md` R36), whether it has a tip or not.

### Data model and migrations

No migration. The answers of a role are one setting of the application (`storage.md` R17), under an empty tracker and an
empty project, with the key `guide:<role>`, the role being empty while nobody signs in. Its text is a JSON object, whose
keys may all be absent:

| Key | Meaning |
|---|---|
| `step` | the step that the tour has reached; `"over"` once it is over; absent, the role has not answered |
| `day` | the day of the last answer, to a tip or to the tour, whose every move is one |
| `seen` | the version of HERMES that the role has seen: that of its first answer to the tour, which another tour does not change, kept from lot 3 on; then that of each "Show me" or "Do not show again" on the tip of what is new, which writes nothing in `answers`, unlike "Later" |
| `tips` | `false` when the tips are off |
| `answers` | for each tip answered, `"over"`, or the day from which it may come back |

### Interfaces

| Address | Right | What it does |
|---|---|---|
| `GET /features?q=<words>&since=<version>` | none, as the home page | the table (R1 to R4) |
| `POST /features/tour`, `step=<id>` or `step=over`, and `from=/` from the home page | none | keeps the step, then opens its page; over, opens the page of the step that was reached, or the home page when the form came from it (R12, R14) |
| `POST /features/tips`, `tip=<id>&answer=show`, `later` or `over`; or `tips=on`, `off` | none | keeps the answer, then opens the place of the feature, the home page or `/features` (R17, R20) |

What R6 cannot see is a rule for whoever changes HERMES: "A change that a person sees has its line in the catalogue
(`Features.kt`), its texts still true, and its line on the site." It is proposed for `CLAUDE.md`, where the owner
decides.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R4 | `app/FeaturesPage.kt` | `FeaturesPageTest.kt` |
| R2, R3, R6, R7 | `app/Features.kt`, `app/Theme.kt` and the pages, for the identifiers, `assets/app.css`, `assets/app.js` | `FeaturesTest.kt`, `tools/layout_check.mjs` |
| R5, R8, R15 | `app/HomePage.kt`, `app/FeaturesPage.kt`, `app/Tour.kt` | `HomePageTest.kt`, `FeaturesPageTest.kt`, `TipsTest.kt` |
| R9 | `docs/about/features.md` | `FeaturesTest.kt` |
| R10 to R14, R21 | `app/Tour.kt`, `app/RoleGate.kt`, `app/Theme.kt`, `app/HomePage.kt`, `app/FeaturesPage.kt` | `TourTest.kt`, `tools/layout_check.mjs` |
| R16 to R20 | `app/Tips.kt`, `app/HomePage.kt`, `app/FeaturesPage.kt`, `app/RoleGate.kt` | `TipsTest.kt` |

### Decisions and pitfalls

What the corrections of Kairos taught, all in SKOHscripts/Kairos:

| What was corrected there | Issue | What it became here |
|---|---|---|
| The tour was two fixed lists, which left out half of the application, behind a "?" that went unnoticed | SKOHscripts/Kairos#64 | one catalogue (R6), a tour offered on the home page (R10) |
| The invitation and the news came back at each start | SKOHscripts/Kairos#94 | the answer is kept, and the tour can be started again (R14, R21) |
| "Show the screen" opened the top of a long screen | SKOHscripts/Kairos#95 | the place of a feature is an element of its page, outlined (R2) |
| The interactive tour had to change with a rule of the application, or it would have shown something false | SKOHscripts/Kairos#96, SKOHscripts/Kairos#166 | short texts on the real pages, whose quoted words are compared with them (R7) |
| "New in this version" left out whoever had skipped versions | SKOHscripts/Kairos#153 | what came since any version (R4, R19) |
| The list and its documentation disagreed: 13 features of 50 shared a card, 7 cards were documented nowhere, some versions were wrong | SKOHscripts/Kairos#153 | one feature, one line; versions that the tests check (R7); a table of the site compared line by line (R9) |
| A card still described four buttons after they had changed | commit a66da6e2 | a sentence says what a feature serves (§ What a feature is) |
| Tips came up in the tests and in the pictures of the stores; a setting left on its default was no sign of ignorance | SKOHscripts/Kairos#221 | no tip before the tour is answered (R18); a sign and a proof (R16) |
| What the guide remembered was part of the fingerprint of the forecasts, which were said out of date as soon as they were made | SKOHscripts/Kairos#264 | nothing computed reads the answers (R21) |

The six questions that this spec left to the owner, all answered on 2026-12-27 as it proposed:

1. **Cards in the page rather than windows over it**, for the tour and the tips (R12, R15): cards.
2. **The tips are on from the start** (R20): yes, one a week at most, and one press turns them off.
3. **A fifth page "About" on the site** for the table, in English like the site (R9): yes.
4. **A demo that starts from the pages**, without a terminal, by a button that starts `hermes --demo` beside the
   application: yes, after lot 3, as part of #344 (done on 2026-12-27: R25, `desktop.md` R18 to R20).
5. **The place in the plan**: Phase 7, the lots before #246, which changes the same home page.
6. **A first refresh made by HERMES itself**, in the background, as soon as a token is there: it reads, and writes
   nothing. Yes: done with #356 (`storage.md` R28 and R29).

Chosen on 2026-12-27, and approved by the owner that day:

- **Cards in the page, not a window over it.** A window covers what the person came for, the whole page at 360 px, and
  takes the focus of whoever types; a card on the home page, which HERMES opens on, is read as well, and nothing moves
  (R15). For Kairos the owner chose a dialog, which opens 5 seconds after its home screen (SKOHscripts/Kairos#221); for
  HERMES, the cards.
- **"Tip", not "reminder".** The reminders of HERMES are the comments that WALL-E writes to the authors (`ci-robot.md`,
  `categorisation.reminders`).
- **What the tests of R6 do not see**: a button added to a form that exists, a key of the profile, a sentence that went
  stale. Comparing every button would list what no person would look for; the rule of § Interfaces is for the three.
- **The pages keep their own conditions, and a test compares them with the table** (R3). A page asks the profile for
  the very part that it then reads; a condition held in one place would double that question.
  `theTableAndThePagesAgree` opens every page in four installations, and fails when one side changes alone.
- **A name that leads into "Settings" leads to the field of its key**, by the identifiers that the page gives its
  fields for the links to what was refused (`settings.md` R3).
- **The right to read the page is named before that of the feature** (R3): whoever got the second alone would be sent
  to a page that they may not open.
- **What is not available stays in the table and leaves the home page.** The table is where one looks for what exists; a
  tile says what can be done now. A shared view lists what it can do, and no more. Reasons that hold for everybody come
  before the right (R3): a reader who asked for the right to edit a tracker that HERMES only reads would gain nothing.
- **The table of the site is written by hand and compared**, as the owner chose for Kairos. Generating it would tie the
  generator of the suite, which reads documents, to the application. The tests of the application run on every pull
  request, a change of the site alone included: the page is one of their inputs (`app/build.gradle.kts`), or the build
  cache would give back their last result.
- **A page of its own on the site**: 57 lines would bury "What HERMES does" or "Using HERMES". "Features by domain"
  stays on the first, for whoever discovers HERMES, with a link to the table.
- **A list on the site, not columns.** At 360 px, three columns are so narrow that the theme of the site cuts the keys
  of the profile in the middle of a word. The needs of a feature have a line of their own, as in the application.
- **The site gives the needs, and no right.** It speaks to whoever has no installation: there is no first reason (R3) to
  choose, and a line gives them all. A right on each line would say little, since an installation asks for none before
  its administrator has a password (`roles-permissions.md` R4). The words of the needs are in
  `FeaturesTest.kt`, not among the messages: the application says what is lacking, and would never show them.
- **The answers in the store, by role.** Rejected: the address of the page, which a refresh, a filter and a form lose; a
  cookie, which the window of HERMES forgets when it closes (`desktop.md`).
- **The tour on the real pages.** Rejected: a series of dialogs, which speak of pages that nobody sees; an interactive
  tour on invented data, which `hermes --demo` gives already.
- **The tour is offered to each role, whether new or not.** Guessing who is new costs a rule that is sometimes wrong;
  "No thanks" costs one press, once.
- **HERMES counts answers, not displays**: opening a page writes nothing.
- **The proposal of the menu entry does not hide the tour** (R15): it stays until somebody answers it (`desktop.md` R5),
  and whoever left it there would never be offered the tour. A tip, which nobody is waiting for, waits for that answer.
- **Five tips.** A tip needs a sign that it would serve and the proof that it was not used, both in what HERMES keeps.
  Set aside for want of a proof: editing several work items, categorising, the report, WALL-E, saving the base. Set
  aside because the feature writes more in the trackers: the priorities in the work items and in the requests, the label
  to arbitrate. Set aside because few would meet it: the public holidays, whose country is in the example that a first
  start copies (`skeleton.md` R24). Set aside because a page says it at the right moment: reading the history, the
  encryption, the password.
- **No record of the features used**, which would give the proof for all: empty on the day it comes, it would point out
  to whoever has used HERMES for months what they do every day.

Chosen while building the tips (#339), on 2026-12-27:

- **The sign of `release-note` is a release that was finished.** The first one, 3 children of one work item closed
  within 30 days, held on 22 of 23 days of wip, 24 of 24 of HERMES and 30 of 91 of Kairos, replayed on their issues: a
  tip that is always there says nothing. The one kept holds on 2 of 23, 1 of 24 and 44 of 91.
- **A release is finished on the day of its last closed work item.** HERMES keeps no day for the closing of a
  milestone, and keeping one would take a migration. The day of GitHub was replayed too (2 of 23, 1 of 24, 48 of 91):
  milestones closed all at once would announce old releases.
- **Which tip was shown is not kept** (R18): opening a page writes nothing, so the order alone chooses.
- **The history is read in the language in use**: after a change of language, the runs held back before count for
  nothing, and the tip `dry-run` comes 3 synchronisations later.
- **The tip `learning` asks for 5 releases** (2026-12-30, #220), and not for one: below, what HERMES would show rests more on
  public projects than on this one, and the tip promises to learn from its own past.
- **What the signs of `release-note` and `initiatives` count is kept** for one reading of the project and one day, as
  reading 10,000 work items at each opening is slow. A work item changed by a form counts at the next one.

Chosen while building the tour (#338), on 2026-12-27:

- **Four texts of the steps were corrected on a project that had just been read** (§ The steps of the tour). "Work
  items" gave "Refresh" as what fills the page, which HERMES now does by itself (`storage.md` R28): the step says where
  the page dates its copy, which is true for whoever turned that reading off, and in a demo. "To do" promised the
  reason of each line: the page gives the rules of the order, above the list. "Releases" promised a later
  day for each release: HERMES gives none to a team that finished too little lately (`forecast.md` R12), and "Roadmap"
  holds the releases that have dates. "Synchronise" read "the requests", which the profile may not have.
- **The buttons of the card are neutral**: a page has one main button (`application-theme.md` R9), and on "Synchronise"
  it is the one that the step speaks of.
- **"Quit the tour" and "Finish" leave the person on the page where they are**, and "No thanks" on the home page: the
  sentence that follows (R14) is then where they look.
- **The tour waits for the token for every role**, whoever may give it: a tour of empty pages would teach nothing to a
  role that cannot. "Features" can start it all the same.

Chosen with the short profile (#349), on 2026-12-27:

- **The features of "To do" need nothing of the profile**, since the page shows a plan without any of its keys
  (`work-queues.md` R23). What each blocked item waits for, and the order of the themes, need `dependencies.headings`,
  without which HERMES reads no blocker (`dependencies.md` R47).
- **A reason leads to the object that is missing, not to a key inside it** (R3): the form drops what is typed under a
  box that is not ticked (`settings.md` R2), and the link to `dependencies.themes` of a profile without `dependencies`
  led there.

### Open questions

None.

### Impacts on existing specs

Lot 1 changed [`skeleton.md`](skeleton.md) R8 and R11, [`application-theme.md`](application-theme.md) R6, R11 and R17,
[`roles-permissions.md`](roles-permissions.md) R10 and [`exports-and-sharing.md`](exports-and-sharing.md) R11. Lot 2
changed [`user-pages.md`](user-pages.md) R1 to R3 and the configuration in [`docs-site.md`](docs-site.md). Lot 3 changed
[`skeleton.md`](skeleton.md) R8 and R11, [`desktop.md`](desktop.md) R5, [`application-theme.md`](application-theme.md)
R10, R17 and R28, [`roles-permissions.md`](roles-permissions.md) R5 and R10, [`storage.md`](storage.md) R17 and
[`weekly-report.md`](weekly-report.md) R1. Lot 4 changed [`roles-permissions.md`](roles-permissions.md) R10, [`desktop.md`](desktop.md) R5 and
[`dry-run.md`](dry-run.md) R7. Still to come:

- [`product.md`](product.md): R47 and R48 (the table and the page "Product" say the same reasons).
