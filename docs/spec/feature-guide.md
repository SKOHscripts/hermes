# Feature guide: finding what HERMES can do

_Role: what lets a person find what HERMES can do without reading a manual: the table of its features, in the
application and on the site, from one catalogue that the tests compare with the code; the guided tour of the pages; the
tips, which name a feature when the data shows that it would serve. Files covered: none yet; § Design names the planned
ones. Tests: none yet; § Success criteria names them._

Status: proposed on 2026-12-27, not implemented. The owner asked for the guide that day, and left what can be built to be
started: lots 1 and 2 are; lots 3 and 4 wait for their choices (§ Open questions). Tickets: #336 (lot 1), #337 (lot 2),
#338 (lot 3), #339 (lot 4).

Decisions: [0002](../decisions/0002-ui-architecture.md) (pages that work without script),
[0005](../decisions/0005-provider-capabilities.md) (nothing disappears without a reason the user can read),
[0020](../decisions/0020-show-what-the-person-does-not-see.md) (a suggestion comes with its figure).

## 1. Business need

### Problem and goal

HERMES has 57 features (§ The catalogue), and no page lists them. Measured on 2026-12-27 on version 0.8.0, whose home
page is still that of 1.0.0:

- The home page names 30 actions, written by hand. Two are wrong: "Set the limit of work in progress" leads to a form
  that sets how many lines a queue shows, and "Preview what the dependency run would write" to the preview of the whole
  synchronisation. Its tiles name nowhere 11 features of their pages, the capacity, the blocked work items and the
  encryption among them.
- It is the same for every installation. On a project that HERMES only reads, without a request tracker, 9 of the 30
  actions exist on no page, and nothing says why.
- It does not say that the pages stay empty until somebody presses "Refresh".
- On the site, "Using HERMES" says what each page does in 4,900 words, without a heading to find one.

Whoever has used HERMES for months meets a feature by chance, and an update does not say what it brings.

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
  navigation.
- **R2.** When a feature is available, its name links to its place: a page and, in it, the panel, the section or the
  button that the feature is. The browser goes to this element, which has an outline. A folded panel opens by the script
  of the page; without script it stays closed, with its outline. A feature of the terminal has no link: its line gives
  the command.
- **R3.** When a feature is not available, its name is not a link, and its line gives the first of these reasons that
  holds, in the words of its page when the page gives one:
  - the start: "Not in a demo", or "Only in the window of the installed HERMES, on Linux";
  - the tracker: "HERMES only reads this tracker" (`product.md` R7), or "The <provider> connector does not give
    <capability>";
  - the profile: "The profile names no request tracker", "The profile has no <key>", or what the key says, "The record
    is off" for example, with a link to "Settings" for whoever may change the profile; then, when it names a request
    tracker without a key, "No key for the request tracker";
  - the role: "Needs the right: <right>", as the navigation says it (`roles-permissions.md` R11).

  The first three reasons and the pages ask one condition: for a role that has the right of a feature, as soon as the
  project holds what the feature reads, its place is on its page if the table gives none of these three, and only then;
  but every key of the profile is in the form of "Settings", whatever it needs. A role without the right is told so by
  the table and the home page. "Settings" and "Learning" do not show it what only the administrator may do; the other
  pages show their forms to every role that may read them, and HERMES refuses what the role may not send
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
  (`skeleton.md` R8). With one, it is, for whoever may refresh: "Nothing was read yet: "Refresh", on the page "Work
  items", reads the project and changes nothing in it.", with a link to this page.

#### The table on the site (lot 2)

- **R9.** The page "Features" of the site (`/about/features/`) gives the same table in English: each feature with its
  name, its sentence, what it needs and the version that brought it, under the same headings and in the same order. It
  is written by hand, and a test compares each of its lines with the catalogue.

#### The guided tour (lot 3)

- **R10.** When a role that has not answered yet opens the home page, HERMES offers the tour in a card (R15): "<n> short
  steps, each on its page, say what HERMES does and where.", with "Take the tour" and "No thanks". The page "Features"
  has "Take the tour" at all times.
- **R11.** When the tour is offered, counted or walked, it has the steps of § The steps of the tour whose feature is
  available (R3), and no other: without a request tracker, the step of the links is left out and the tour counts 6.
- **R12.** When a role opens the page of the step that its tour has reached, HERMES shows above the title the card of
  the step: "Guided tour, step 2 of 7", the text, "Previous" except on the first step, "Next: <page>", or "Finish" on
  the last, and "Quit the tour". "Previous" and "Next" open the page of their step. The other pages show nothing of the
  tour.
- **R13.** When the project was never read, each step starts with the sentence of R8. The tour starts on "Work items":
  once the refresh has ended, the same step shows without it.
- **R14.** When a role presses "No thanks", "Quit the tour" or "Finish", the tour is over: HERMES says that the page
  "Features" starts it again, and offers it no more. When it leaves the tour at a step, the home page says "The tour
  waits at step 3 of 7.", with "Continue the tour" and "Quit the tour". The page of the step shows its card on the day
  of the last move only: a tour left on "To do" does not stay on a page that is opened every morning.

#### One card on the home page (lot 3)

- **R15.** When the home page opens, it shows one card of the guide at most: that of the tour (R10, R14) or, without
  one, a tip (R16). It shows none while it says that the token is missing (`skeleton.md` R8) or tells a failure
  (`application-theme.md` R27). The proposal of the entry of the applications menu (`desktop.md` R5) stands above the
  card of the tour, and no tip shows beside it. No other page shows a tip, and the home page has no field to fill: no
  tip comes while somebody is writing. A card is part of the page that opens: afterwards HERMES adds nothing, moves
  nothing and takes the focus from nobody.

#### The tips (lot 4)

- **R16.** When the sign of a tip holds and nothing shows that its feature was used (§ The tips), the home page shows
  the tip: the name of the feature, one sentence with a figure of the installation, "Show me", "Later" and "Do not show
  again". A tip whose feature is not available (R3) is not shown. When several could be, the first of § The tips is.
- **R17.** When a role presses "Show me", HERMES opens the place of the feature (R2), and the tip does not come back.
  "Later" brings it back after 4 weeks if its sign still holds. "Do not show again" ends it, and HERMES says that the
  page "Features" turns off all of them.
- **R18.** When a role has answered the tour, the first tip waits 7 days; each other one waits 7 days after the last
  answer. A tip that nobody answers stays while its sign holds, and no other takes its place.
- **R19.** When features that are available to a role (R3) came after the last version that it has seen, the first tip
  is "New in HERMES <version>", with their names, three at most, then "and <n> more", and "Show me" opens the table from
  the first version that brought one of them (R4). A role that skipped two versions gets the features of both. After
  "Show me" or "Do not show again", the next version that brings something is announced in its turn; after "Later", the
  same tip comes back (R17).
- **R20.** When a role presses "Turn the tips off" on the page "Features", no tip is shown to it. "Turn the tips on"
  brings them back, with none of the answers given before.

#### What is remembered (lots 3 and 4)

- **R21.** When a role answers the tour or a tip, HERMES keeps the answer for this role, across restarts and updates.
  While the application is open to anybody (`roles-permissions.md` R4), the answers are nobody's in particular, and the
  first administrator takes them over. A shared view has no guide: `/features` answers 403 (`exports-and-sharing.md`
  R11), and its home page has no card. No figure, forecast or export reads the answers.

### Business rules and data

#### What a feature is

- A feature is what a person can do or read in HERMES and can name. One feature has one line, and one line one feature:
  two things that a person would look for separately are two features.
- Signing in and out, unlocking an encrypted installation, the home page, the files of the theme, "Quit" and the guide
  itself are no features, nor are the folded runs of "History" and sections of "Settings" (R6).
- Its sentence says what it serves, not the list of its buttons, which would go stale, and says neither "always" nor
  "never".
- The features of `docs/inventory/` (`GRD-01`) are something else: they describe the reference implementation.

#### When a feature is available

- "Needs", in the catalogue below, says what a feature takes from the installation. *Plan*: the profile has `workQueues`
  and `dependencies`. *Themes*: it has `dependencies.themes`. *Requests*: it names a request tracker. *Form*: HERMES is
  not a demo, and the profile does not list its trackers in `product`, for which "Settings" has no form (`settings.md`
  R2). *Base*: HERMES is not a demo, and `learning.record` is not off. *Milestones*, *history*: the connector has this
  capability. *Writes*: HERMES may write to the delivery tracker, which neither a connector that only reads
  (`providers.md` R38) nor the access "read" (`product.md` R7) allows.
- "Right" says what it takes from the role, by the address that does what the feature says (`roles-permissions.md` R10):
  *work items* is `workItems.write`, *project* `project.manage`, *links* `links.write`, *release notes*
  `releaseNotes.write`, *settings* `settings.admin`. An empty cell is the right to read its page. A reader sees "Edit a
  work item" with "Needs the right: Work items: write", and the tile of the home page does not promise it.
- The availability is that of the installation, neither of its data nor of a failure. The timeline of the releases is
  available on a project without a milestone, whose page says that it has none; a base that did not open is said on the
  page "Learning".
- **With several trackers** (#257), a feature is available when one of them at least gives it. Its line then names the
  others with the reason of each, "Not for <name>: HERMES only reads this tracker.", in the words of the page "Product"
  (`product.md` R47), and so for a tracker that the profile leaves out of a page (`product.md` R48). The tour does not
  change. The sign of a tip is read tracker by tracker, and the tip names the first one where it holds. The sentence of
  R8 goes with the first tracker read.

#### The catalogue

The 57 features of 1.0.0, on which lot 1 is accepted. Those that come before lot 1 ends are added to it, with their
version. Once the code holds the catalogue, this list leaves the spec. "The page" is what it shows under its title: a
page that only says why it is empty does not have it.

| Page | Feature | Place | Needs | Right |
|---|---|---|---|---|
| To do | Follow the work, queue by queue (`queues`) | the page | plan | |
| | Copy the list for the team (`team-copy`) | the buttons "Copy for the team" and "Copy next developments and analyses" | plan | |
| | Read the plan by release and theme (`by-release`) | panel "By release and theme" | plan | |
| | Compare the plan with the capacity (`capacity`) | panel "Capacity" | plan | |
| | Share the queues between initiatives (`initiatives`) | panel "Settings of this page" | plan | work items |
| | Choose how many lines a queue shows (`queue-lines`) | panel "Settings of this page" | plan | work items |
| Work items | Filter and search the work items (`backlog`) | the page | | |
| | Read the project again (`refresh`) | the button "Refresh" | | |
| | Edit a work item (`edit-item`) | "Edit" on each line | writes | work items |
| | Edit several work items at once (`bulk-edit`) | the bar "Change the selected work items" | writes | work items |
| | See where the work waits (`team-flow`) | panel "Team flow" | | |
| | See what each blocked item waits for (`blockers`) | panel "Dependencies" | `dependencies` | |
| | Find the stale and incomplete items (`hygiene`) | panel "Backlog hygiene" | | |
| | Export the list as CSV (`backlog-csv`) | the link of the export | | |
| Categorise | See what each work item lacks (`triage`) | the page | `categorisation` | |
| | Give the work items what they lack (`categorise`) | the choices on each line | `categorisation`, writes | work items |
| Themes | Follow the progress of each theme (`themes`) | the page | themes | |
| | Read and copy the report of a theme (`theme-report`) | the list, the name of a theme | themes | |
| | See in which order to take the themes (`theme-order`) | panel "Dependencies" | themes | |
| | Create, rename and delete a theme (`theme-edit`) | panel "New theme", and each line | themes, writes | project |
| Milestones | See when each release should end (`release-dates`) | the page | milestones | |
| | See the releases on a timeline (`roadmap`) | panel "Roadmap" | milestones | |
| | Open the dashboard of a release (`release-dashboard`) | the list, the name of a release | milestones | |
| | Create a milestone, change its dates (`release-edit`) | panel "New milestone", and each line | milestones, writes | project |
| | Read the whole history of the tracker (`read-history`) | the button "Read the history" | history | |
| Release notes | Draft a release note from work items (`release-note`) | the page | | release notes |
| | Export a release note as PDF (`release-note-pdf`) | the list, "PDF" on each draft | | |
| Links | Follow each request and its work items (`links`) | the page | requests | |
| | Link a request to its work items (`new-link`) | panel "New link" | requests | links |
| | Rate a request for each stakeholder (`rate`) | "Edit" on each line | requests | links |
| | Synchronise the requests alone (`sync-requests`) | the button "Synchronise the requests" | requests, and their key | project |
| | Collect the ratings in a workbook (`workbook`) | panel "Workbook of the priorities" | requests | links |
| | Export the links as CSV, PDF or table (`links-exports`) | panel "Exports" | requests | |
| Synchronise | Synchronise everything (`sync`) | the page | | project |
| | See the writes before they are made (`dry-run`) | the card of the dry run | writes, or `requestTracker.steeringSection` and its key | project |
| History | See what each synchronisation did (`history`) | the page | | |
| Report | Read the report of the week (`report`) | the page | | |
| Learning | See what is kept of the history (`record`) | the page | base | |
| | Save the base to a file, restore it (`save-base`) | section "Save the base to a file" | base | settings |
| | Forget what was learned (`forget`) | the end of the page | not a demo | settings |
| Settings | Change the settings of the project (`profile`) | the form of the profile | form | settings |
| | Give the tokens of the trackers (`tokens`) | the form of the secrets | not a demo | |
| | Encrypt the data with a passphrase (`encryption`) | section "Encryption" | not a demo | settings |
| | Add HERMES to the applications menu (`menu-entry`) | section "Applications menu" | the window of the installed HERMES, on Linux, and no other machine (`desktop.md` R5) | |
| Roles | Give each role its rights (`roles`) | the page | | |
| | Share the pages, read-only, by a link (`share-link`) | section "Share link" | | |
| Settings of the profile | Choose the language of the pages (`language`) | `language` | form | settings |
| | Leave public holidays out of the dates (`holidays`) | `forecast.holidayCountry` | form | settings |
| | List apart the items to raise (`flag-label`) | `weeklyReport.flagLabel` | form | settings |
| | Learn from other projects (`learning-sources`) | `learning.sources` | form, base | settings |
| | Ask the authors for what is missing (`author-reminders`) | `categorisation.reminders` | form, `categorisation`, writes | settings |
| | Mark the requests to arbitrate (`arbitrate-label`) | `priorities.arbitrateLabel` | form, requests, writes | settings |
| | Write the priorities in the work items (`steering-block`) | `priorities.steeringBlock` | form, `dependencies`, requests, writes | settings |
| | Write the priorities in the requests (`steering-section`) | `requestTracker.steeringSection` | form, requests | settings |
| From a terminal | Try HERMES on an invented project (`demo`) | `hermes --demo` | | none |
| | Open HERMES to other machines (`network`) | `hermes --network` | | none |
| | Apply the rules from a pipeline (`wall-e`) | `wall-e --profile PATH` | `dependencies`, writes | none |

"Settings of the profile" lists what a key turns on: the place is the section of the form that holds the key, and the
line names the key. The sentence of `author-reminders` says that WALL-E sends them.

#### The steps of the tour

| Step | Its feature | Its text |
|---|---|---|
| Work items | `refresh` | "HERMES shows a copy of the project. "Refresh" reads the project again and changes nothing in it. Each line is a work item with what it lacks; the panels above the list say where the work waits." |
| To do | `queues` | "The open work in the order to take it, queue by queue, and the reason of each line. "Copy for the team" puts the list in a message." |
| Milestones | `release-dates` | "Each release with the day it should end at the pace of the team, and a later day that is safer to promise. "Roadmap", under the table, shows the releases that overlap." |
| Links | `links` | "What the stakeholders ask, and the work items that answer it. Each stakeholder rates the requests, and the final priority orders the list." |
| Synchronise | `dry-run` | ""Synchronise everything" reads the requests and the project, then writes what the links and the blockers change. While the dry run is on, it writes nothing and lists what it would write." |
| Report | `report` | "What was created, closed and blocked in the last days, beside the period before: the page to open before a meeting of the team." |
| Features | none: the step is there for every role | "The tour ends here. This page lists everything HERMES can do, each feature with a link to its place, or the reason why it is not available here." |

A tour of one step is not offered: that of a role that may open none of the other pages.

#### The tips

In their order. "The feature was used" is read, as the sign is, in the store, the cache or the profile: a tip that
cannot know it is not made (R16).

| Tip | Its sign | The feature was used when | Its sentence |
|---|---|---|---|
| what is new (R19) | a feature came after the last version that the role has seen | the tip was answered for this version, "Later" aside | the names of the features |
| `dry-run` | the dry run is on, not forced by `--dry-run`, and it held back the writes of the last 3 synchronisations or more, as the history says (`dry-run.md` R7) | the project keeps a choice of the dry run | "The dry run held back the writes of the last <n> synchronisations: nothing was sent. When its list is right, turn it off." |
| `release-note` | 3 children or more of one work item were closed within 30 days | the project has a draft | "<n> work items under "<title>" were closed within 30 days: a release note can be drafted from them." |
| `workbook` | the profile names other stakeholders than `priorities.owner`, and 5 linked requests or more, not finished, have no rating from any of them | a workbook was imported once | "<n> requests wait for the rating of other stakeholders: a workbook collects the ratings in one file." |
| `initiatives` | 2 themes or more have open work items, and the queues of "To do" leave out 20 lines or more | the project has initiatives | ""To do" leaves out <n> lines: initiatives say which themes come first." |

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
- R2: the link of each feature leads to an element of its page, in a demo and, for what a demo does not have, in a start
  on a data folder (`FeaturesTest.kt::everyPlaceIsOnItsPage`); the panel opens and is outlined, in a browser
  (`tools/layout_check.mjs`).
- R3: the four reasons, in their order, for an administrator and a reader (`FeaturesTest.kt::saysTheFirstReason`); a
  place of the pages is there when the table gives no reason of the installation, and only then, for the administrator,
  on a tracker that HERMES writes to, on one that it only reads, on a profile that has the required keys only, and in a
  demo (`FeaturesTest.kt::theTableAndThePagesAgree`).
- R4: `FeaturesPageTest.kt::searchesWithoutCaseNorAccent`, `::keepsWhatCameSinceAVersion`, `::saysThatNothingMatches`.
- R5: in the same installations, for an administrator, a reader and a shared view, no tile promises what is not
  available, and none is left without a list or a reason (`HomePageTest.kt::listsWhatTheReaderCanDoHere`).
- R6: the addresses of a start with and without a window, and the folded panels of every page in both installations of
  R2, against the catalogue, both ways (`FeaturesTest.kt::everyAddressAndPanelHasItsFeature`,
  `::everyKeyAndCommandExists`).
- R7: `FeaturesTest.kt::theTextsKeepTheirBounds`, `::theQuotedWordsAreOnThePage`, `::aNewFeatureHasItsVersion`, in both
  languages.
- R8: both pages without a token, with one, then after the refresh (`HomePageTest.kt::saysWhatFillsThePages`,
  `FeaturesPageTest.kt::saysWhatFillsThePages`).
- R9: `FeaturesTest.kt::theTableOfTheSiteIsTheCatalogue`.
- R10, R14: offered once, over for good, taken up again the next day, started again
  (`TourTest.kt::offersTheTourUntilItIsAnswered`, `::isOverForGood`, `::waitsAtItsStepTheNextDay`).
- R11, R12: `TourTest.kt::leavesOutTheStepsThatAreNotAvailable`, `::followsTheStepsFromPageToPage`; the tour is walked
  to its end in a browser at 360 and 1280 px, where no page scrolls sideways (`tools/layout_check.mjs`).
- R13: `TourTest.kt::saysThatNothingWasReadUntilTheRefresh`.
- R15: one row for each state of the home page, and what it shows, the proposal of the menu entry beside the tour among
  them (`HomePageTest.kt::showsOneCardAtMost`); no page but the home page shows a tip
  (`TipsTest.kt::onlyTheHomePageShowsATip`).
- R16: for each tip, one test where it shows, one just under its sign, one where the feature was used
  (`TipsTest.kt::everyTipHasASignAndAProof`).
- R17, R18: `TipsTest.kt::answersATip`, `::waitsBetweenTwoTips`, `::staysUntilItIsAnswered`.
- R19: `TipsTest.kt::namesWhatCameSinceTheVersionSeen`, for an administrator and a reader; `::announcesTheNextVersion`,
  after each of the three answers.
- R20: `TipsTest.kt::turnsTheTipsOff`.
- R21: `TourTest.kt::keepsTheAnswersOfEachRole`, `::keepsTheVersionOfTheFirstAnswer`,
  `::theFirstAdministratorTakesTheAnswersOver`, `::aSharedViewHasNoGuide`.
- The budgets of § Non-functional requirements are measured once, in the pull requests of lots 1 and 4.

Acceptance, by the owner:

- **A1.** Somebody who has never opened HERMES starts the demo and takes the tour. The owner then names three things
  that HERMES can do: this person finds each through the page "Features", without help, in under a minute.
- **A2.** After 4 weeks of use, the owner says of each tip that came whether it was true and whether it served. One that
  served nobody leaves the list.

### Out of scope / deferred

- **A demo started from the pages**, for whoever does not use a terminal: a choice of the owner (§ Open questions),
  with its own issue.
- **A first refresh made by HERMES itself**, once the token is there: a choice of the owner (§ Open questions), as
  `storage.md` R15 leaves it to the person. The sentence of R8 would then have no reason to be.
- **Forms hidden from the role that may not send them** (R3): a choice for `roles-permissions.md`, which refuses them
  today.
- **Arrows that point at the elements of a page, pictures, videos**: they break or go stale at each change of a page,
  and need script.
- **A tip about a feature whose use leaves no trace** (§ Decisions and pitfalls).
- **A notification outside HERMES.**

## 2. Technical solution

### Design

- `app/.../Features.kt` holds the catalogue: `Feature(id, page, action, others, element, needs, since)`. `action` is the
  address that does what the feature says, and gives its right by `permissionFor`; `others` are its other addresses
  (R6). The texts are `feature.<id>.name` and `feature.<id>.what` of `messages.properties`, in both languages.
- `Here`, in the same file, is what the installation allows: the start, the delivery tracker and its capabilities, the
  profile. It has one property for each condition of "Needs", and `lacks(feature)` gives the reason or nothing. The
  pages ask these properties for what they show, in place of the test that each writes today. The right is no part of
  it: the table and the tiles ask the viewer, last.
- `fold()` of `Theme.kt` takes the identifier of its panel, which it did not have; the other elements that a feature
  names get one. `app.css` outlines `:target` as it does the focus; one line of `app.js` opens the panel that the
  address names.
- `app/.../FeaturesPage.kt` answers `GET /features`. `HomePage.kt` takes its lists from the catalogue, and the 26 texts
  `home.<page>.do` go away. Both show the sentence of R8.
- `app/.../Tour.kt` holds the steps, the answers of a role and `POST /features/tour`. `RoleGate` puts the step in the
  `Viewer` of a `GET` whose path is that of its page, as it does the state of the dry run, and `page()` of `Theme.kt`
  shows the card above the content: no page knows the tour.
- `app/.../Tips.kt` holds the tips, each with its sign, its proof and its sentence, and `POST /features/tips`.
  `HomePage.kt` receives one card, already chosen.

#### Order of the work

Each lot is useful alone. Lots 3 and 4 also wait for the owner's choices (§ Open questions).

| Lot | What it brings alone | Requirements | It waits for |
|---|---|---|---|
| 1. The table | everything HERMES can do on one page, the reason for what is missing, and a home page that tells the truth and says what fills the pages | R1 to R8 | nothing else |
| 2. The site | the same table before installing | R9 | lot 1 |
| 3. The tour | a newcomer led from page to page | R10 to R15, R21 | lot 1 |
| 4. The tips | a feature, or a new version, pointed out to whoever uses HERMES already | R16 to R20 | lot 3, for its card and what it remembers |

No lot waits for another issue, and none blocks one. #246 may fold the tiles of the home page: the lists of R5 and the
card of R15 follow them. #257 and #284 bring several trackers: § When a feature is available says what changes. #273
brings the insights, which speak of the work: on a home page that has both, an insight goes before a tip.

### Data model and migrations

No migration. The answers of a role are one setting of the application (`storage.md` R17), under an empty tracker and an
empty project, with the key `guide:<role>`, the role being empty while nobody signs in. Its text is a JSON object, whose
keys may all be absent:

| Key | Meaning |
|---|---|
| `step` | the step that the tour has reached; `"over"` once it is over; absent, the role has not answered |
| `day` | the day of the last answer, to the tour or to a tip |
| `seen` | the version of HERMES that the role has seen: that of its first answer to the tour, which another tour does not change, kept from lot 3 on; then that of each "Show me" or "Do not show again" on the tip of what is new, which writes nothing in `answers`, unlike "Later" |
| `tips` | `false` when the tips are off |
| `answers` | for each tip answered, `"over"`, or the day from which it may come back |

### Interfaces

| Address | Right | What it does |
|---|---|---|
| `GET /features?q=<words>&since=<version>` | none, as the home page | the table (R1 to R4) |
| `POST /features/tour`, `step=<id>` or `step=over` | none | keeps the step, then opens its page; over, opens the page of the step that was reached, or the home page (R12, R14) |
| `POST /features/tips`, `tip=<id>&answer=show`, `later` or `over`; or `tips=on`, `off` | none | keeps the answer, then opens the place of the feature, the home page or `/features` (R17, R20) |

The rule of `CLAUDE.md` that covers what R6 cannot see: "A change that a person sees has its line in the catalogue
(`Features.kt`), its texts still true, and its line on the site."

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R4 | `app/FeaturesPage.kt` | `FeaturesPageTest.kt` |
| R2, R3, R6, R7 | `app/Features.kt`, `app/Theme.kt`, `assets/app.css`, `assets/app.js` | `FeaturesTest.kt`, `tools/layout_check.mjs` |
| R5, R8, R15 | `app/HomePage.kt`, `app/FeaturesPage.kt` | `HomePageTest.kt`, `FeaturesPageTest.kt`, `TipsTest.kt` |
| R9 | `docs/about/features.md` | `FeaturesTest.kt` |
| R10 to R14, R21 | `app/Tour.kt`, `app/RoleGate.kt`, `app/Theme.kt` | `TourTest.kt`, `tools/layout_check.mjs` |
| R16 to R20 | `app/Tips.kt` | `TipsTest.kt` |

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

Chosen on 2026-12-27, for the owner to approve:

- **Cards in the page, not a window over it.** A window covers what the person came for, the whole page at 360 px, and
  takes the focus of whoever types; a card on the home page, which HERMES opens on, is read as well, and nothing moves
  (R15). For Kairos the owner chose a dialog, which opens 5 seconds after its home screen (SKOHscripts/Kairos#221): this
  is the first of the open questions.
- **"Tip", not "reminder".** The reminders of HERMES are the comments that WALL-E writes to the authors (`ci-robot.md`,
  `categorisation.reminders`).
- **What the tests of R6 do not see**: a button added to a form that exists, a key of the profile, a sentence that went
  stale. Comparing every button would list what no person would look for; a rule of `CLAUDE.md` covers the three.
- **What is not available stays in the table and leaves the home page.** The table is where one looks for what exists; a
  tile says what can be done now. A shared view lists what it can do, and no more. Reasons that hold for everybody come
  before the right (R3): a reader who asked for the right to edit a tracker that HERMES only reads would gain nothing.
- **The table of the site is written by hand and compared**, as the owner chose for Kairos. Generating it would tie the
  generator of the suite, which reads documents, to the application. The tests of the application run on every pull
  request, a change of the site alone included.
- **A page of its own on the site**: 57 lines would bury "What HERMES does" or "Using HERMES". "Features by domain"
  stays on the first, for whoever discovers HERMES, with a link to the table.
- **The answers in the store, by role.** Rejected: the address of the page, which a refresh, a filter and a form lose; a
  cookie, which the window of HERMES forgets when it closes (`desktop.md`), while the setup asks to start HERMES again.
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

### Open questions

For the owner, each with what this spec proposes:

1. **Cards in the page rather than windows over it**, for the tour and the tips (R12, R15). Proposed: cards.
2. **The tips are on from the start** (R20). Proposed: yes, one a week at most, and one press turns them off.
3. **A fifth page "About" on the site** for the table, in English like the site (R9). Proposed: yes.
4. **A demo that starts from the pages**, without a terminal: a button that starts `hermes --demo` beside the
   application. Proposed: yes, after lot 3, as an issue of its own.
5. **The place in the plan.** Proposed: Phase 7, the lots before #246, which changes the same home page.
6. **A first refresh made by HERMES itself**, in the background, as soon as a token is there: it reads, and writes
   nothing. It reopens `skeleton.md` R8 and `storage.md` R15. Proposed: yes, as an issue of its own; the sentence of R8
   then goes.

### Impacts on existing specs

- [`skeleton.md`](skeleton.md): R8 (the home page also says that nothing was read yet; the tour waits for the token),
  R11 (the lists of the tiles come from the catalogue; the link to "Features").
- [`application-theme.md`](application-theme.md): R4 (a page outside the navigation), R11 (each folded panel has an
  identifier; the outline of the element that an address names), R17 (the layout check walks the tour), R28 (the first
  screens are measured without the tour).
- [`roles-permissions.md`](roles-permissions.md): R5 (the first administrator takes the answers over), R10 and its table
  (three addresses that ask for no right).
- [`exports-and-sharing.md`](exports-and-sharing.md): R11 (`/features` is not part of a shared view, whose tiles list
  what it can do).
- [`desktop.md`](desktop.md): R5 (its proposal stands above the card of the tour, and a tip waits for its answer).
- [`storage.md`](storage.md): R17 (the setting `guide:<role>`).
- [`dry-run.md`](dry-run.md): the test of R1 lists the forms of HERMES, two more; R7 (a tip reads its note in the
  history).
- [`insights.md`](insights.md): R3, once the home page shows insights.
- [`product.md`](product.md): R47 and R48 (the table and the page "Product" say the same reasons).
- [`user-pages.md`](user-pages.md): R1 to R3 (the fifth page), with `docs-site.json`, the README and its test.
- `CLAUDE.md`: the rule of § Interfaces.
