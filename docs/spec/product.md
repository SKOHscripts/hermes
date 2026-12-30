# Products: several trackers steered as one

_Role: the product a profile describes, made of one or more trackers on any mix of providers: how a work item is named
across them, how each tracker keeps its own words while HERMES compares them, how the linked subjects, the releases and
the people of the product are found and confirmed, and how the estimates use the whole product without losing precision.
Files covered: `core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/Product.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/CrossLinks.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/Waiting.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/CommonScale.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/CommonCriteria.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/SameWork.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/People.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/learning/Resemblance.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/SameWorkPages.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/PeoplePages.kt`,
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ProductPage.kt`; § Design names the planned
ones. Tests: `ProductProfileTest.kt`, `ProductAccessTest.kt`, `CrossLinksTest.kt`, `WaitingTest.kt`,
`CommonScaleTest.kt`, `CommonCriteriaTest.kt`; § Success criteria names the planned ones._

Status: approved by the owner on 2026-12-26; one use of lot 3 is not implemented: what the texts and the labels learn from
the rest of the product waits for the measure of the packs (R38, #222). The rest of the three lots is, with the
acceptance steps A1 to A3. On 2026-12-30 (#461, decision 0024, for which the owner gave a free hand that day): the keys `history` and
`dates` of a tracker (R76), and a request tracker read whole (R77), then what HERMES writes of it: its links and the lines of the descriptions (R24, R73). Lot 3: the dates of the releases of the product, on 2026-12-30 (#259), are R33 to R36, what
R42 says of them, and what R44, R46 and R67 do. The past releases in one form, the same day, are what R29, R44 and R68 say of them.
The same day, what the dates of the releases of a tracker learn from the rest of the product: R37 to R39 for this
use, the only one that reads the past of other projects today (the time that remains, `machine-learning.md` R20, and the suggested values, R29, read their
own project alone), and what R42 says of it; the label suggested for a criterion (R40, #222); and the load by person over the trackers
(R41, #223). The same day, the days of a work item say which tracker they are learned from (R42, #259), and the bound of R37 for a
duration and the release suggested of R40 are withdrawn.
Lot 2 has seven slices. The seventh, on 2026-12-29 (#258): the people of the product, one person for several accounts (R32, R74, R75, and what R44
and R46 say of them). The sixth, on 2026-12-29 (#258): what a person confirmed is written where the teams read it (R24,
R72, R73, and what R18, R20, R23, R70 and R71 say of it). The fifth, on 2026-12-29 (#258): the same work in several
trackers, proposed, confirmed or refused (R21 to R23, R25, R28, R70, R71, what R11 and R44 say of them, and A2). The
fourth, on 2026-12-29 (#258): the releases of the product (R29 to R31, R67 to R69, and what R43, R44 and R46 say of
them). The third, on 2026-12-29 (#258): the subjects of the product (R27,
R64, R65, and what R43 and R45 say of them). The
second, on 2026-12-29 (#258): the weekly report of the product (R46, with R16 and R17, and `weightUnit` and
`equivalents`). The first, on
2026-12-29 (#258): one list in "To do" for all the trackers (R45 but for the subjects, with R13 to R15 as far as it
reads them, and the key `priorityRanks`). Lot 1 is, with its acceptance step A1: on 2026-12-26 (#257), the two forms of
the profile (R1), the names (the last sentence of R3), the context of a tracker for `dependencies`, `workQueues` and
`categorisation.criteria` (R5), what HERMES does with a tracker it only reads, in the application and in WALL-E (R7),
the work items closed without being done (R12), which the learning base tells apart since 2026-12-29
(`machine-learning.md` R64, #220), and the reading of several trackers by a refresh (R8, R9), which skips one without
its secret, the place of each token (R6), the connectors and the records that the start gives each tracker (R6, R8), the
edits of the work items (R4), the key `parts` with its defaults and its refusals (R48), and the page of the work items
(R2, R43, R48); on 2026-12-27, the pages "Categorise", "Releases" and "Themes" with their writes, and the report of a
theme (R2, R4, R43, R48), the reading of the history of every tracker (R8), "Synchronise everything" with its preview,
the dry run of each tracker and the page "Sync log" (R4, R7, R8, R43), the links of the work items with those of other
projects (R18 to R20), "To do" with its settings (R2, R4, R43, R48), "Release notes" (R62, R63) and the page "Product"
with its trackers, what waits for another tracker and what a provider lacks (R26, R47, R44 as far as these); on
2026-12-28, the weekly report with a block for each tracker (R43), the sentence on a tracker read long before the others
(R10), the work items moved from a tracker to another (R11, R18), the boxes of the parts on the settings page (R48, #284; the page of each tracker since 2026-12-30, `settings.md` R22,
#461), the tracker of the page "Links" (R49), the start of a product of several delivery trackers
whatever their parts (R50), the guide over the trackers (R51), the trackers being read (R52), the state of an item
without label (the last sentence of R14) and the profile of the suite (R59). A product of more than one request tracker
is refused at start (R50). Tickets:
#255, #257, #284, #345.
WALL-E works on the tracker of its pipeline (`ci-robot.md` R18 to R20).

Decisions: [0019](../decisions/0019-one-product-several-trackers.md),
[0010](../decisions/0010-second-provider-github-issues.md) (GitHub Issues, the suite as an instance, the bounds of the
agents), [0005](../decisions/0005-provider-capabilities.md) (capabilities),
[0018](../decisions/0018-corrected-dates-and-origin-of-figures.md) (corrected dates, origin of the figures),
[0022](../decisions/0022-each-tracker-chooses-its-parts.md) (the parts of the steering each tracker takes part in).

## 1. Business need

### Problem and goal

A product is rarely planned in one place. The [wip] suite is planned in three repositories; another team has its code
in GitLab, its requests in Redmine and its support in Jira. HERMES reads one project of one tracker. Four things are
lost:

- **what blocks from elsewhere**: a work item that waits for another tracker looks ready. In the suite, 27 of the 58
  blocking links join two repositories;
- **what is the same subject**: the same work opened in three trackers, a work item moved from one to another, a theme
  that bears two names;
- **the real end of a release**: when several trackers deliver together, the last one gives the date, and it is often
  not the main one (41 of 71 releases measured);
- **the real load of a person** who works in several trackers.

The goal: one HERMES for the whole product. Each tracker keeps its own words, workflow and releases. HERMES finds what
links them, compares them on a common scale, and gives figures that are at least as precise as those of each tracker
taken alone.

### Users and roles

- **The steering person** reads every page over the whole product or one tracker, and confirms or refuses the links,
  the subjects and the releases that HERMES proposes (right `workItems.write`).
- **The administrator** (right "settings and roles") declares the trackers, their access and their tokens, and
  confirms the people (R32).
- **A team member** reads the pages, as today.
- **An autonomous agent** (0010) uses the pages like a person, within the access of each tracker (R7).
- No new right: the rights of [`roles-permissions.md`](roles-permissions.md) hold for the whole product.

### Requirements

#### The product and its trackers (lot 1)

- **R1.** When a profile holds a `product` object, HERMES steers the trackers it lists, from 1 to 20, of which one at
  least has the role "delivery". A profile with `deliveryTracker`, and `requestTracker` if any, stays valid: it is a
  product of one delivery tracker and at most one request tracker, whose access is "write", except that of a GitHub
  repository, which is "read": HERMES writes to a repository only when `product` lists it with the access "write" (R7).
  A profile that holds both forms is refused: "product: a profile lists its trackers in product, or names them in
  deliveryTracker and requestTracker, not both".
- **R2.** When the product has one delivery tracker, the pages are as they are without this spec: no column, no filter
  and no prefix for the tracker.
- **R3.** When the product has several trackers, HERMES writes a work item `<name of the tracker>#<number>`, for
  example `wip#73`, and for Jira its own key, `ABC-12`. The name is 1 to 16 lowercase letters, digits or hyphens,
  unique in the product. A number alone inside the text of a planned write, of a note, of a failure or of an entry of
  the history ("“blocked by” link to #12") is that of the same tracker, which the block, the run or the line names.
- **R4.** When two work items of two trackers have the same number, HERMES never mistakes one for the other, on a page,
  in an address, in a link, in a backup, in an export or in the learning base. A work item is identified by the
  address and the project of its tracker and by its number.
  - With several trackers, the edit of a work item (`backlog.md` R8 to R14) is at `/work-items/<name>/<number>/edit`,
    and its form is sent to `/work-items/<name>/<number>`. It has the words, the milestones, the members, the links and
    the dry run of that tracker, and writes to no other. A number without a name answers 404, as a name that is not in
    the product does: HERMES never picks a tracker by itself.
  - The change of several work items (`backlog.md` R12) names each as in R3, `<name>#<number>`; a number without a name
    selects nothing. Each work item is written to its own tracker, with the milestones and the theme labels of that
    tracker. When a tracker lacks what is asked, the notice adds "<name> has no milestone <title>." or "<name> has no
    themes." and is an alert; its work items that nothing changes are not counted "Already as asked".
  - With several trackers, the fix of a row of "Categorise" (`categorisation.md` R11) is sent to
    `/categorisation/<name>/<number>`. It has the criteria, the labels, the themes, the dry run and the access of that
    tracker, and writes to no other, whatever numbers and labels the two have in common: the identifier of the form of
    a row holds the name of the tracker, so that the lists of a row are sent with that row only. A number without a
    name, a name that is not in the product and a tracker that the page does not cover (R43, R48) answer 404. The
    notice names the work item as in R3.
  - With several trackers, the forms of "Releases" (`backlog.md` R16, R17) are sent to `/milestones/<name>`, which
    creates, and to `/milestones/<name>/<id>`, which changes. Each writes to that tracker only, under its dry run and
    its access, then refreshes the cache of that tracker. An ID without a name, a name that is not in the product and
    a tracker that the page does not cover answer 404. The notice starts with "<name>: ", and so does the line on the
    standard error after "milestones: ".
  - With several trackers, the report of a theme (`themes.md` R8, R9) is at `/themes/<name>/<theme>`, and the forms of
    "Themes" (`themes.md` R11 to R14) are sent to `/themes/<name>`, which creates, to `/themes/<name>/rename` and to
    `/themes/<name>/delete`. Each reads and writes the labels of that tracker only, with its prefix, its separator, its
    dry run and its access, then refreshes the cache of that tracker, whatever labels the two have in common. A theme
    without a name, a name that is not in the product, a tracker that the page does not cover and, when others have
    theme labels, one without them answer 404. The notice starts with "<name>: ", and so does the line on the standard
    error after "themes: ".
  - Each tracker follows its own dry run. When it is on for some of them only, the others are written to, and the page
    of what was held back (`dry-run.md` R8) opens with their notice. That page has a block for each tracker that held
    writes of the last operation: its name, its project line, which is no longer under the title, then what one tracker
    shows, the sentence that says why nothing was sent included.
  - With several trackers, the switch of the dry run (`dry-run.md` R4) is sent to `/sync/dry-run/<name>`, and turns the
    mode of that tracker only. Without a name, or with one that is not in the product, the address answers 404. The
    notice starts with "<name>: ". The chip of the header and the line of a start (`dry-run.md` R3, R5) are there as
    soon as the mode holds one tracker, and name those that it holds: "Dry run: nothing is written to <names>.". The
    text of the chip ends with these names, "Dry run · <names>", while HERMES writes to another tracker: "Dry run"
    alone says that nothing is written at all.
  - The 50 writes that a synchronisation sends without asking (`dry-run.md` R9) are those of the trackers whose dry run
    is off, added up. Above, HERMES writes to none of them: each one that has writes has its block, with "Nothing was
    sent yet: more than 50 writes are planned over the trackers. Read the lists, then confirm; the trackers notify the
    people concerned.", and the page of what was held back ends with one button for them all, "Write these <n> changes
    to <names>". A tracker whose dry run is on holds its writes in both cases, and they are not counted.
- **R5.** When HERMES reads the conventions of a tracker (its workflow states, its priorities, its themes, its
  criteria, its queues, its near-final states, its texts of the blocked-by section), it takes those the profile gives
  for the product, and in their place, key by key, those that the `context` of the tracker gives. A key that a tracker
  may not change (§ Interfaces) is refused in a `context`, with its name.
  - `dependencies.workItemAddress` is the address of one project, which HERMES writes in the links of its pages and of the
    descriptions. With several delivery trackers, it is refused among the shared conventions,
    "dependencies.workItemAddress: the address of one project: with several delivery trackers, give it in the context of
    each", unless it is that of the example, which counts as absent (`skeleton.md` R25). A tracker that gives none has
    plain numbers where the cache holds no address (`dependencies.md` R13).
- **R6.** When HERMES reaches a tracker, it uses the secret of that tracker, kept as `settings.md` says. A tracker
  without its secret is not read: the pages say "<name>: no token, not read", and the others are read.
  - With one delivery tracker in the product, its token keeps the variable and the account of `skeleton.md` R8. With
    several, each has its own: the variable `HERMES_TOKEN_<NAME>`, the name in capitals with "_" for "-", and the
    account "<profile name>/trackers/<name>". A second tracker added on the page "Settings" takes the token of the first
    to its new account, and one taken out brings it back (`settings.md` R24). For a file changed by hand, HERMES does not
    know which tracker the token of `skeleton.md` R8 belongs to: each token is typed again.
  - A token goes only to the address that it was given for (`settings.md` R17): a tracker that takes the name of another one
    does not receive its token.
  - `hermes token set --tracker <name>` stores the token of this tracker (`skeleton.md` R9), and
    `hermes --check-keyring` has one line for each secret (`settings.md` R6). With several delivery trackers, a
    `token set` that names none of them stores nothing and stops with "--tracker must name a delivery tracker of the
    profile: <names>".
  - A start without the token of a tracker says the line of `skeleton.md` R8. With several, it names the tracker, the
    command and the variable: "no token for <name> of profile <profile name>: give it on the page "Settings", run
    `hermes token set --tracker <name>` or set HERMES_TOKEN_<NAME>".
- **R7.** When HERMES is about to write to a tracker whose access is "read", the default in `product`, it sends
  nothing and answers "<name> is read-only in the profile", with the project for a tracker that has no name (R1). The
  pages show no form that would write to it. The lock stands before every connector, for a person, for WALL-E and for an
  agent alike (0010).
  - Every tracker that HERMES only reads is shown so, whatever its provider: the pages hide the edit of a work item and
    of a selection, the choices of the categorisation, and the creation, the change, the renaming and the deletion of
    milestones and themes; the address of the edit form answers 404.
  - A synchronisation still reads the requests and the tracker, and keeps what it reads; it plans no write and no
    dependency run, whatever the dry run says. The page "Synchronise" says "HERMES only reads this tracker: a
    synchronisation reads, and writes nothing." in place of the card of the dry run, without the link to the preview;
    under "What it does", it names the reads only, "Reads the linked requests." and "Refreshes the cache.". The header
    does not show the chip "Dry run", and the start does not say that nothing is written because of it.
  - With several trackers, that page has the card of the dry run of each tracker that HERMES writes to, "Dry run ·
    <name>", then, for each of the others, "<name>: HERMES only reads this tracker: a synchronisation reads, and writes
    nothing.". With `--dry-run` (`dry-run.md` R3), which holds them all, one card without a name says so. Under "What it
    does", the dependency run names each tracker whose profile has no dependency settings.

- **R48.** (lot 1) When the profile lists a tracker, its `parts` say which parts of the steering it takes part in
  (§ Interfaces): `backlog`, `queues`, `releases`, `report`, `load` and `links`. Without the key, a tracker of the role
  "delivery" takes part in all of them, and one of the role "requests" in `links` only. Wherever this document says "the
  trackers" of a list, a figure, a queue, a release, a person or a proposal, it means those that take part in it.
  - A part lists, counts, orders and forecasts nothing of a tracker that is not in it, and its filter "Tracker" does not
    offer that tracker, but for the list below. One line under the title of the page names what is left out: "Not in this page, by the profile:
    <names>." A product of one delivery tracker whose trackers all have the parts of their role has no such line (R2).
  - **The list of a tracker that is left out**: on the page of the work items, "Tracker" also offers each tracker that HERMES reads whole and whose
    parts leave `backlog` out. Its box is not ticked, the menu names the others, "Tracker: app", and the page neither reads nor counts any work item of it, until
    somebody ticks it, alone or with others. "See the open work items of <name>" leads to it alone, after the line above, on "Links" (`links.md` R3) and,
    as "see the list", on the page "Product" (R44).
    - The list and its export then have its open work items alone, whatever the state asked. A line under the title says it: "<name> is only followed: you
      picked it here, with its open work items. They count nowhere else, but for those put in “To do”."; for one whose parts hold more than `links`, "<name> is left out of this page by
      the profile: you picked it here, with its open work items only."; then, for requests that are read whole (R77), "“Look for similar work” finds the closed ones too.".
      With no other tracker, the page has no segments of the state.
    - They are in the counts of the list (`backlog.md` R3), which are those of these trackers alone when no other is shown, and in no panel, alert nor line of the hierarchy. The share of
      the tracked requests is that of the other trackers. They miss nothing (`backlog.md` R5), as another team keeps them, and
      have neither box nor "Edit", even where HERMES may write.
    - Each has its chance to be closed within 6 months, with the short word (`machine-learning.md` R71), and "Put in “To do”" in a column "To do", when its tracker is not
      there (`work-queues.md` R43); under its title when the list also has the column "Edit", as the two would not hold in the window (`application-theme.md` R16).
      "Similar work", under its title, leads to its search (`machine-learning.md` R30) for who may open it, when this tracker is searched.
    - A shared view does not offer it: who shares a page shows what the profile put there.
  - The past of a tracker feeds what its parts say and no more: its past releases correct dates with the part `releases` only (R37).
  - What a person takes in "To do" from a tracker that is not in it is there, on the home page, in "What HERMES sees" and in "Load", and
    nowhere else (`work-queues.md` R43).
  - What a work item waits for is named whatever the parts of the tracker that holds it (`work-queues.md` R9): the
    blocker takes no place in a queue.
  - A part that needs the work items of a request tracker that HERMES does not read whole (R76) is refused:
    "product.trackers[2].parts: queues needs history". The page of the tracker, in the settings, has one box for each part, and
    changes this tracker and nothing else in the profile (`settings.md` R21, R22); the form of the other keys
    leaves the list as it is (`settings.md` R2). The box "History" of a tracker of requests says where they are listed, and that "Work items" counts them with the others.
- **R49.** (lot 1) When the product has several delivery trackers, the page "Links" (`links.md`) covers one of them: the
  first, in the order of the profile, that has the part `links`. The links, their ratings, their exports, their
  workbook and its tip, the requests that a synchronisation reads, what it writes in them (`links.md` R28), under a dry run
  of their own (`dry-run.md` R2), and the releases that the versions of the requests lead to, are those of this tracker. Putting another tracker first moves the page to it, and each tracker
  keeps the links recorded for it.
  - The dependency run of a tracker that the page does not cover takes the links recorded for it while the page did, and
    never those of the page, whose numbers are of another tracker (R8).
- **R50.** (lot 1) When HERMES starts with a product, it takes up to 20 delivery trackers, whatever their `parts`. It
  refuses what no page can do yet with one line, as any problem of the profile (`skeleton.md` R6):
  - several request trackers: "product: HERMES reads one request tracker for now: keep one, and take out <names>";
  - a request tracker that has the part `links` while no delivery tracker has it: "product: no delivery tracker takes part in the
    links, which the requests of <name> need: add links to the parts of one, or take <name> out".
  - `hermes import` and `hermes shadow` (`cutover-import.md`) work on one project. They refuse a product of several
    delivery trackers: "product: this command works on one delivery tracker, and this profile lists <n>: give it
    a profile that lists one".
- **R51.** (lot 1) When the product has several trackers, the guide (`feature-guide.md`) answers for them all. A feature
  is available when one of them gives it. Its line then has one sentence for each reason that keeps it from others: "Not
  for <names>: <reason>.", where the reason is that of `feature-guide.md` R3 or, for a page that the profile leaves
  them out of (R48), "the profile leaves this tracker out of the page". What reads a tracker wherever its button stands is not refused so:
  "Refresh", "Read the history", "Put in “To do”", the list of the work items with its export and its chances (R48), and the search of similar work for a request tracker that is read whole (R77). When none gives it, these sentences are the
  reason. What the whole product lacks, a request tracker for example, comes before them.
  - Where a page has one for each tracker (the panels "New theme", "Roadmap" and "New milestone", the card "Dry run"), the
    name of the feature leads to that of the first tracker that gives it, and the tip of the dry run to that of the tracker
    that it names.
  - Where `feature-guide.md` R8 asks for a token, the home page and the table of the features name each tracker without
    one, but for a tracker whose token waits for a restart (`settings.md` R9): "No token, so not read: <names>. On the
    page "Settings", give each its own." "Nothing was read yet" stands while none was read.
  - The tip of the initiatives reads the trackers that have the part `queues`, one after the other. It names the first
    where its sign holds, and is over once one of them has initiatives.
- **R52.** (lot 1) While HERMES reads by itself (`storage.md` R28, R29), "To do" says so, above its figures and after
  the name of the tracker, for each one that it is reading for the first time, and not for the others. "Work items" says
  it, and loads itself again, while HERMES reads one of the trackers that the page covers. The chip of the header is one
  for the product.
- **R59.** (lot 1) The repository holds the profile of the suite, `profiles/suite.json` (§ Business rules and data):
  three public repositories, all read only. It starts as it is, with a token for each, and gives no key whose default
  says the same. The application image carries it beside the example (`build.md` R6).
- **R76.** When the profile lists a tracker, two keys beside its `parts` say what HERMES does with its work items, each `true` or
  `false` (decision 0024): `history`, whether HERMES reads them all, with their past, and `dates`, whether its pages say when each will
  probably end. A list of `parts` says nothing of them.
  - A tracker of the role "delivery" is always read whole, so `history` is refused there, whatever it says:
    "product.trackers[0].history: a tracker of role delivery is always read whole". For one of the role "requests" it is `false`
    without the key: HERMES reads one request at a time (`providers.md` R17).
  - `dates` is `true` without the key, for a tracker that is read whole. When it is `false`, no page gives the days by which a work item of
    this tracker will probably leave its state or be closed, or before which it will probably not be (`machine-learning.md` R20, R71), and HERMES records none. The rest stays:
    its releases keep their dates and the load by person its figures, which have their own parts (R48).
  - What needs the history of a request tracker is refused without it: "product.trackers[1].dates: needs history" for `true`, and the
    same for `refreshAfterHours`.
  - A tracker whose work items are all read needs its `project`: "product.trackers[1].project: required key missing". One of requests read
    one at a time is known by the address of its server alone, and may leave it out.
- **R77.** When a request tracker has `history` at `true`, HERMES reads it whole (`providers.md` R58, `storage.md` R38) and it is
  one of the trackers of the product, after the delivery trackers wherever the profile lists it. HERMES only reads its work items (R7).
  - Its name, the filters "Tracker", its history, its record and what its `parts` and `dates` say are as for any other (R3, R43, R48, R76),
    and `refreshAfterHours` is taken. A capability that its connector does not have hides what needs it, as for any other (R47).
  - A product of one delivery tracker and of one request tracker becomes a product of two when somebody sets `history`: its work items are
    named `app#12`, their addresses have the name of the tracker, the page "Product" comes, and so does what two trackers have. The addresses
    without a name, those of the bookmarks of before, answer 404 (R4). Without `history`, nothing changes.
  - The token of the delivery tracker and the key of the request tracker keep their variable, their place in the keyring and their field on
    the page "Settings" (R6, `links.md` R7): the same key reads the work items.
  - The shared conventions are its own, under its `context` (R5), which takes the keys of a request tracker and those of a delivery tracker. The
    addresses of `dependencies.workItemAddress` and `dependencies.requestAddress`, which are those of other trackers, are its own only in its
    `context`. It has its page of the label words, which changes this `context` alone (`label-words.md` R8, R12).
  - It has no form, whatever its `access`. With the access `write`, HERMES writes there two things: the steering section of a linked request
    (`links.md` R24), as before, and what a person confirms of two work items, a relation or a line in a description (R24, R73, `providers.md` R62). No status,
    no assignee and no day is ever sent. A **dry run** of its own holds back both, on when the tracker is new or gets that access (`dry-run.md` R2): it has its card on
    "Synchronise" as any other tracker (R4), and nothing there says that HERMES only reads this tracker.
  - An **address of one of its issues**, in a description or a comment, names that request, as the address of any work item of the product (R18, R20).
    In a blocked-by section too: a request that HERMES holds is one blocker of the product in place of a number, with its title on "To do" and in the panels
    of the dependencies, and blocks no more once it is closed, once its status is one of the `solvableStatuses` or once its row says so. One that HERMES does not hold stays a number. What a synchronisation
    writes and what WALL-E reads do not change: for them, it is a request (`dependencies.md` R45).
  - A pair of the page **"Links"**, a request and its work item, is known: each is under "Mentioned with" on the row of the other, and HERMES never proposes the
    two as the same work.
  - The page "Links" stays that of the first delivery tracker that has the part `links` (R49), and reads the requests one at a time
    (`providers.md` R17). It adds to each request what the last refresh read of it (`links.md` R3, R10). WALL-E reads and writes nothing of the request tracker.
  - The page "Product" says, under "What a provider does not give", that the work items of the projects under it are read with its own, and
    that the past of the open ones only is read. While its first reading goes on, its line there says how far it is, "12,400 of 48,000 read".
  - Its history is what finds the requests close to a work item, whatever its other parts: they are in the search of similar work
    (`machine-learning.md` R30) and, with the part `links`, in the same work to confirm (R21, R22). The insights (`insights.md` R14) and the lists count
    them with their own part only; without it, the page of the work items lists the open ones for who picks their tracker (R48).
  - HERMES compares the texts of 10,000 work items at most for the same work (R21, R22), and reads those of 50,000 at most for the search of similar work (`machine-learning.md` R30), or of as many as the memory that Java has here holds on the lists (`settings.md` R20), 25,000 for 512 MB, and never under 10,000: the trackers that hold few whole, a part of
    each of the others, their open work items first, then the last closed. The pages that show close work items say so when some are left out, each with its own bound: "HERMES
    compares 10,000 work items at most: the open ones, then the last closed. It leaves out <n> older ones.". A work item that is left out and that somebody
    names in the search is told so. These bounds are those of any product.

#### Reading the trackers (lot 1)

- **R8.** When a refresh or a synchronisation runs, HERMES reads every tracker of the product, 4 at once at most. A
  tracker that fails keeps the data and the day of its last reading, and the others are refreshed. The page says "<name>
  could not be read: <what the tracker said>. Its data is from <day and hour>.", or "It was never read." in place of the
  last sentence.
  - HERMES keeps what it read one tracker at a time, each as soon as it is read.
  - After `POST /refresh`, the next page says once the counts of `work-queues.md` R25, added up over the trackers read,
    then one sentence for each of the others, which HERMES also writes on its standard error after "refresh: ", then
    what to do about each (`providers.md` R46). With one tracker in the product, the sentences are those of
    `work-queues.md` R25.
  - `POST /refresh/history` (`storage.md` R26) reads the history of every tracker of the product that has one, side by
    side, or one after the other at one address (`storage.md` R33). Once each has ended or stopped, the next page says
    once the sentence of `storage.md` R26, with the counts of the trackers read added up, then, for each of the others,
    "<name> could not be read: <what the tracker said>.", or the sentence of R6 or of R9, then what to do about each
    (`providers.md` R46); it says these only when nothing was read. HERMES also writes each on its standard error after
    "history: ", as it does for a reading that it started by itself (`storage.md` R30). A tracker that fails keeps the
    days and the durations it had, and stops no other. With one tracker in the product, the sentences are those of
    `storage.md` R26.
  - "Synchronise everything" (`dependencies.md` R30) is one operation over the product. HERMES reads the requests of the
    links, refreshes every tracker, plans the dependency run of each one that it writes to, and only then sends, so that
    nothing is written before the whole is planned (`dry-run.md` R6). The plans, then the writes, go tracker after
    tracker, in the order of the profile. The run of a tracker reads its work items in its own words, and writes to it
    only, whatever numbers two trackers have in common. A tracker that is not read, or whose run cannot be planned or
    sent, stops no other.
  - The notice of a synchronisation has the counts of the refresh and the sentences of the trackers that were not read,
    as after `POST /refresh`, and what was written to each tracker, after "<name>: ". On the standard error, after
    "sync: ", a note and a run that cannot be planned start with "<name>: ", and a work item that a run could not write
    is named as in R3. The page that follows a synchronisation (`dependencies.md` R42) says "Reading the projects" while
    it reads several, and names the tracker when a step is about one: "Sending the writes · <name>".
  - The links between requests and work items (`links.md` R1) are those of the tracker of the page "Links" (R49): a
    synchronisation reads their requests, and writes what they change to that tracker and, under its dry run, to the
    requests. The run of another tracker gets none of them; what it knows of the requests that the descriptions of its
    work items name comes from the same reading (`dependencies.md` R29). A work item of the links that could not be read
    or written keeps its number alone on the standard error.
  - How long a synchronisation lasts (`dependencies.md` R43) is kept for the product when it has several trackers
    (§ Data model), once every one of them was read. It is of the kind "planned" when writes were held back and none was
    sent.
  - The trackers share one learning base (`machine-learning.md` R38): each is recorded there under its address and its
    project, with its own first reading (R57 there). A refresh starts one copy of the day (R42 there), once every
    tracker is recorded.
  - Until a learning source (`machine-learning.md` R7) can name its tracker, it is a project at the address of the first
    delivery tracker of the product, read with its token. A project of the product, which has its own record, is never
    one.
- **R9.** When a tracker answers that its limit of requests is reached, HERMES waits as long as the tracker says and
  asks again, 60 s at most in all for one refresh or one reading of its history. Beyond, it stops reading this tracker
  and says "<name> asks to wait until <day and hour>.", then the last sentence of R8. A tracker that does not say how
  long is one that could not be read (R8). What the reading of a history keeps then, says, and when it goes on:
  `storage.md` R25, R26, R30.
- **R10.** When a figure rests on a tracker last read more than 24 hours before the others, it says "<name> read on
  <day>". A page that counts over several trackers together says it once, under its title: the page of the work items,
  "Categorise", "Themes", "To do" and "What HERMES sees". "The others" are the most recently read of the trackers that
  the page counts: one that the filter or its parts leave out is not compared, and one that was never read has no day
  and is not compared. "Releases" adds nothing up, and each tracker has its line of the last refresh there. The weekly
  report of the product counts several trackers together and says it (R46). A product of one tracker never has the
  sentence (R2).
- **R11.** When a work item was moved from a tracker of the product to another, HERMES keeps the one it became, and
  counts it once: with the day the first was created, and never as closed on the day it was moved. The move is known
  from the tracker (§ Business rules, what each provider gives). Where the tracker does not say it, two items with the
  same title, the same description and the same second of creation are proposed as "Moved" (R23), and count twice until
  a person confirms.
  - A refresh of a product of several trackers asks each one that tells them (`providers.md` R54) which of its work
    items moved, whatever its parts; a product of one asks nothing (R2).
  - A work item that is closed, or no longer listed, and whose destination is the web address of a work item of a tracker
    of the product, is left out of what the refresh read before anything is kept: it is not cached, neither a task nor a
    parent in the hierarchy, and the learning base gets nothing new of it. So the refresh that drops one kept before
    counts it once as no longer listed. The destination counts even when its tracker was not read yet, or failed. A
    project that the profile names by its number is recognised after its first reading.
  - One still open, or whose destination is outside the product or hidden from the token, stays, counted as before.
  - A tracker that refuses the question stops nothing: what it said last stands. The reading that follows a write from
    "Releases" or "Themes" leaves out the same ones, without asking.
  - WALL-E reads its tracker alone and still sees the old one, closed; a request linked to the old number is not followed
    to the new one. A move that GitHub makes is not told: the issue leaves its repository, and the cache with it.
- **R12.** When a work item was closed without being done, HERMES counts it closed, but never as delivered: not in the
  throughput, nor in the samples, the durations, the progress or the past releases. This is told by the reason the
  tracker gives (not planned, duplicate, rejected), or by one of the labels of the key `notDelivered`, compared without
  case.
  - It leaves the scope of its release and of its theme: they count it neither in their total nor in their progress,
    and the burn-up drops it. A blocker closed so blocks nothing any more, the list of the work items shows it closed,
    and the weekly report counts it among the closed, without its duration.
  - HERMES settles it when it reads the work item, and keeps the answer in the cache: a change of the key applies at the
    next refresh. Closing it records no duration for the state it leaves, and the reading of the history (`storage.md`
    R25) records none for any of its states.

#### The common scale (lot 2)

- **R13.** When a page shows a work item, its state, its priority, its labels and its release are written as its
  tracker writes them. HERMES translates only to compare, to order, to count and to filter over several trackers.
- **R14.** When HERMES compares the **states** of two trackers, it compares their queues (`work-queues.md` R2 and R3),
  each state being mapped by the profile, a near-final one to "almost finished" (`plan-order.md` R1). Any other state
  that the profile maps to no queue takes the queue of its category when the tracker has categories: "next to start" for
  to do, "development" for in progress; no connector gives categories yet, so this waits for that of Jira. An open item
  without state goes to "to qualify", as today, or to "next to start" when the key `workQueues.withoutState` of the
  context of its tracker says `nextToStart` (lot 1).
  - With that key, no page asks for a state: such an item is "open" in the list and in its form (`backlog.md` R4) and
    misses none (`backlog.md` R5), is no inconsistency of "To do" (`work-queues.md` R10), and is not counted "without
    state" in the themes (`themes.md` R2). "To do" keeps the button of its short copy, even when no state feeds "next to
    start" nor "to specify" (`work-queues.md` R23).
- **R15.** When HERMES compares the **priorities** of two trackers, it compares their rank in the scale of their
  tracker, 1 for the highest. A tracker whose scale is longer or shorter may give the rank of each of its priorities
  in the key `priorityRanks`; an item without priority comes after every other, as today.
  - `priorityRanks` is in the `context` of a tracker. It names priorities of its scale, in any case, each with a whole
    number from 1; a priority that it does not name keeps its place in the scale. Two priorities may have the same rank.
  - The ranks follow the order of the scale: a priority never has a lower number than one above it. A profile that
    breaks one of these rules is refused, and the sentence names the tracker and the priority (§ Interfaces).
  - A tracker without scale has no rank to give: its work items are items without priority.
  - Inside one tracker, the ranks change nothing: its priorities are compared by its own scale.
- **R16.** When HERMES compares the **criteria** (type, and any other of `categorisation.md`), two criteria of the same
  name are the same criterion. Two values are the same when what follows their prefix is the same, compared without
  case, accents, spaces or hyphens, or when the key `equivalents` says so. A criterion may be given as a list of
  labels, for a tracker whose labels have no prefix.
  - Names of criteria are compared as values are. The value of a label of a listed criterion is the whole label.
  - A listed criterion is written "<name>=<label>, <label>…", two labels or more (`categorisation.md` R1, R2).
  - `equivalents` is in the `context` of a tracker: for a criterion of that tracker, its values, each with the value of
    the product that it counts as, `{"Type": {"feature": "enhancement"}}`. It applies once: what a value counts as is
    not looked up again. A profile that breaks its form is refused (§ Interfaces).
  - A value is written as the first tracker that has it writes it, in the order of the profile, or as `equivalents`
    writes what it counts as.
- **R17.** When the weights of two trackers have different units (points, hours, or none), HERMES never adds them. The
  weights are totalled by tracker, and over the product the progress and the forecasts count work items.
  - `weightUnit`, in the `context` of a tracker, says `points`, `hours` or `none`. Without the key, the unit is not
    told: the weights of such a tracker are added to no other's.
  - The one place that totals weights over trackers is the report of the product (R46).

#### Linked subjects (lots 1 and 2)

- **R18.** (lot 1) When a tracker gives a native link, or a parent, whose other end is in another tracker of the
  product, HERMES reads it like a link inside a tracker: the blocker counts as a blocker (`dependencies.md` R6 and R7),
  the child stands under its parent, and the queues order the two items (`work-queues.md` R4).
  - A refresh reads the links of each tracker whose parts hold `links` (R48), when the product has several
    (`providers.md` R50), and keeps them (`storage.md` R34). With one tracker, HERMES asks nothing more (R2). A
    tracker that refuses them is refreshed all the same: its links stay those of the reading before, and the page of
    the work items says so on a line of its own, after that of the hierarchy (`backlog.md` R21): the name of the
    tracker, the chip "links not read" and "The last refresh could not read the links with other projects: <what the
    tracker said>. Those shown are older, or missing."
  - A blocker, a parent or a mention that names the old number of a moved work item (R11), by its address, by its
    reference, by a native link or, in a text of its own project, as `#12`, leads to the one it became, over several
    moves, a move back included. Its state is that of the new one, never that of the old one, which is closed, and its
    row is written again on the new one without the status that the old row said. A number in the text of a link is the
    link's, and stays. A run does not mirror the native link to the old one, and neither a run nor the form of a work
    item removes it. A native link to a work item of another project that bears the same number is not that one.
  - A web address names a work item of the product when its project is that of a tracker, in any case: the project of
    the web addresses of the work items in the cache or, before the first reading, that of the profile, under the path
    of a server that has one. Until HERMES knows the project of a tracker that the profile names by a number, its
    texts name nothing outside the product.
  - The blocked-by section names a blocker of another project too (`dependencies.md` R2), by its web address or by its
    reference as its provider writes it (R20), whose path is looked for on the server of the text, then in the one other
    tracker that has it. A native link that one of the two trackers says, or that the section says too, is one link.
  - The blocker has the status that its own tracker gives it: its state, and the near-final states of that tracker. In a
    product of several, the native links inside a tracker block too, beside what the section declares: a GitHub
    repository says its blockers nowhere else. A tracker whose profile has no `dependencies.headings` has no blocker
    here either, whichever end says it (`dependencies.md` R47): its parents and its mentions stay.
  - The panel "Dependencies" names it, `lib#7`, after the blockers of the tracker itself, followed by "(not in the
    cache)" when HERMES has not read it and no link gives its state; so do the export, the report of a theme, and the
    form of a work item, which changes nothing of it (`backlog.md` R13). It counts in the go/no-go of a release until
    it is closed (`forecast.md` R20), and in the blocked work items of a theme. Declared in a section, it counts for
    "Blocked since" when the profile has no blocked label (`storage.md` R19), and the learning base keeps it by its path
    (`machine-learning.md` R5), in the texts of a learning source too.
  - In the queues of its tracker, a work item that waits for one of another comes after those as urgent that wait for
    nothing (`work-queues.md` R4, R7), and counts the work items that it unblocks elsewhere. The waiting list has a group
    by blocker of another tracker. "To do" names both after those of the tracker, a blocker as the panel "Dependencies"
    does, whether or not the page shows their tracker. An urgency is not inherited from another tracker before the
    common scale (R13).
  - In the list of the work items, a child follows its parent wherever the parent is, with its own children, when the
    list holds both; "child of lib#7 <title>" is under its title in all cases, with "(closed)" after a closed one. A
    task, which no cache holds (`backlog.md` R19), is listed under a parent of its own tracker only.
  - A dependency run writes to its tracker alone: it keeps a row for each blocker of another project that the section
    declares, with its state (`dependencies.md` R13), and counts them, with those that a native link alone gives, for
    the blocked label (R8 there). It writes no row for a native link with another project, and creates no link between
    two trackers: only the click of a person does (R24). WALL-E, which reads its own tracker alone, takes the state of these blockers from its
    native links and from their rows (`ci-robot.md` R18). The priorities, the releases, the order of the themes and
    the releases out of order stay inside a tracker.
- **R19.** (lot 1) When the other end is outside the product, HERMES shows it with its address, and its title and state
  when the tracker gives them. An open blocker outside the product blocks; one whose state is unknown is "unread", and
  blocks too.
  - A text names a work item outside the product by an address that ends as those of GitLab or of GitHub do,
    `/-/issues/<n>`, `/-/work_items/<n>` or `/<owner>/<repository>/issues/<n>`, or by a path with a "/",
    `other/tool#3`, which stands on the server of the text. On GitLab a project of the same group is named without it,
    `tool#3`, which is `group/tool#3`: the word before the "#" does not end with "." or "-" (in `cf.#3`, `#3` is a number
    of the project of the text). Any such word counts, `PR#12` in a blocked-by section too: a row too many is seen, a
    lost blocker is not. HERMES reads no other address there, and an address of the request tracker names a request
    (`dependencies.md` R45).
  - Its title follows its address, then "(closed)" when it is; a blocker whose state is unknown is followed by "(state
    unknown)".
  - A link to a work item that the tracker hides from the token has no address: "a work item that the tracker does not
    show", which blocks, and "?" in the export.
- **R20.** (lot 1) When the description or a comment of a work item holds the address of a work item of the product, or
  its reference as its provider writes it (`group/project#12`, `owner/repository#12`, `ABC-12`), HERMES shows the two
  items as "mentioned", on both. A mention blocks nothing.
  - A refresh looks for them in the description, outside its blocked-by section, and in the last comments that it reads
    (`providers.md` R32), and keeps them with the links. In a GitLab, `lib#7` names the project of that name in the same
    group. The keys of Jira come with its connector.
  - "Mentioned with lib#7, site#6" is under the title of each of the two, in the list of the work items, when the
    cache holds both, when no parent and no blocker ties them already, when no person confirmed them as the same work
    (R25), and when the two trackers take part in the links (R48).
  - A native link "relates to" between two trackers of the product (`providers.md` R50) is shown the same way.
- **R21.** When work items of two trackers look like **the same work**, HERMES proposes them under "To confirm" of the
  page "Product" (R44). Two look like it when both were created within 30 days of each other, one at least is open or was
  closed in the last 30 days, and their texts are close (§ Business rules): 0.75 or more, or 0.55 or more when they have
  the same title (compared as in R16). A pair already linked or mentioned (R18, R20), or answered (R23), is not proposed.
  - The work items are those of the trackers that have the part `links` (R48), whatever their other parts: one that is only followed is where a
    work item has its twin. A request tracker is one of them when it is read whole (R77).
  - Work items of three trackers or more make one proposal when each looks like each of the others. A proposal holds one
    work item of each tracker at most, and a work item is in one proposal at most: the same titles are joined first,
    then the closest texts, and of those as close, the pairs with an open work item.
  - The work items that a person confirmed as the same work count as one: another that looks like all that are not yet
    answered with it is proposed with them. No proposal holds two work items that a person said not to be the same work.
  - HERMES compares the texts in memory, outside any request, within 10 seconds of a change of the cache, and keeps the
    result until the next change. Until then the page shows the last one; before the first one, and after the first reading of
    one more tracker, "To confirm" says that HERMES is comparing the work items. With 1,000 work items or fewer, the page compares them itself.
- **R22.** When `GET /product/closest` is requested with `item`, the name of a work item of the trackers of R21 as in R3,
  HERMES gives the 3 closest of each other tracker: their title, their state, their closeness, and the 3 words of both
  texts that weigh most. They are a help to search: nothing says they are linked, and the page says so. The page
  "Product" has a field that leads there, and a line of another tracker in "Look for similar work" a link, "Say what the two
  are", beside "Link", which confirms "related" at once (`machine-learning.md` R30). The form of a work item leads to that search only, which covers the whole product. A line shares a word that tells something, as
  there. An unknown work item, or none, gives the field with what is wrong.
- **R23.** When a person who has the right `workItems.write` answers a proposal, HERMES keeps the answer in its own base,
  with its day, and writes in the trackers what R24 says, nothing else. For two work items, they choose what they are, "the same work", "moved"
  (from which to which), "related", or which of the two blocks the other, then confirm; or they say "Not the same work",
  and this pair is never proposed again.
  - "Moved" is chosen first when both have the same title, the same description and the same second of creation (R11);
    "the same work" otherwise.
  - A proposal of three work items or more has a box for each, all ticked, and two answers only, "The same work" and "Not
    the same work". The answer is given to each pair of those ticked, two at least.
  - An answer to what is not proposed any more, as a second click, changes nothing and says so.
  - Who may not write sees the proposals without the buttons.
  - What a person says of two work items of one tracker (`machine-learning.md` R30) is kept beside these answers, which leave it out.
- **R24.** (lot 2) When a person confirms what two work items of two trackers are (R23, R72), HERMES keeps the answer, then
  writes it in the first of these places that can take it:
  - *in the trackers*, as their native link, when both have the same provider and the same address, when HERMES writes to
    both (R7), and when it can write that link there (`providers.md` R9, R11): "the same work" and "related" give "relates
    to", which GitHub does not let HERMES write; "blocks" gives "is blocked by" on the blocked one, unless the profile of
    its tracker keeps no native link (`dependencies.nativeLinks`);
  - *in a description*, as one line that names the other one (R73), when HERMES writes the descriptions of its tracker: that of
    the blocked one for "blocks", in its blocked-by section, and that of either for "related", which the person chooses;
  - *in HERMES only*, for the rest: "moved", as HERMES moves nothing, "the same work" where no native link holds it, "Not the same
    work", and a block in a tracker whose profile names no section of blockers (R71).

  And then:
  - The page says the place **before the click**, in each choice of the answer that a tracker would hold: "related: written in <a>, <b>", the two trackers,
    or "related: written in <item>", whose description holds the line: in few words, as a phone cuts a long choice, and two of them would look the same. One note under the table says it of the
    rest: "a choice that says no place is kept by HERMES alone, and writes nothing". When "related" may go to either description, it is there twice, that of the delivery tracker
    first; beside a request of a tracker that is read whole (R77), "related" is chosen first. For three work items or more, a line above the
    button says it of each pair that is written, then "the other pairs are known to HERMES only". The notice, then "Answers given" (R70), say it after.
  - HERMES reads both work items and their links again before it writes. The link that is there already is not sent again,
    and is no error: "already written in …". For "related", one of the two descriptions that names the other one is enough, and one that
    blocks the other one already gets no line. When a link of another kind ties the two, which the tracker would refuse,
    or when the other one blocks this one already, nothing is written and the notice says so.
  - The dry run of one of the two trackers holds a native link back, and that of the description holds a line; the notice
    says what would have been written (`dry-run.md` R11), and the answer is kept.
  - When a write fails, the answer stays, the notice says why, and the answer has the button of the next point. When the
    tracker refused a native "blocks" (HTTP 400 to 499, but neither a refused token nor a limit of requests) or holds a
    link of another kind, that answer offers the description too, by its name, when it may be written. HERMES never takes
    another place than the one the page said.
  - The form sends the place that it showed. When the place is no longer that one at the click, as the profile changed
    since, nothing is kept nor written, and the notice says to choose again. A form without a place showed HERMES only.
  - An answer that no tracker holds, given before this version, held back or refused, has the button "Write it in …" in
    "Answers given", for who may write. HERMES writes nothing without a click on "Confirm" or on that button.
  - The answers are written one after the other: two clicks write once.
- **R25.** When a person confirmed work items as the same work, the page of the work items shows them together: the first
  one opened, followed by the others, as a parent by its children (`backlog.md` R20). Under the title of each stands "Same
  work as", with the others, whether the filter shows them or not. The panels, the counts, the filters and the export stay
  as they are: each still counts as one work item, for the work is done in each tracker.
  - "To do" keeps its order, its figures and its limit: each work item stays at the place that its own tracker gives it, and
    the same line says, under its title, where the same work is. One that its label leaves out (`work-queues.md` R42)
    stays out, and the line of the other still names it.
- **R70.** When a person who has the right `workItems.write` takes an answer back, HERMES forgets it, and the two work items
  may be proposed again, unless a tracker ties them. HERMES deletes nothing in a tracker: the notice says where the link stays,
  "The link stays in <a>, <b>: take it away there if it is wrong", or "The line stays in the description of <item>: …".
  The page "Product" lists the answers in a folded list, the last given first: the two work items,
  what was said, where it is written (R24), its day and "Take back". A work item that no cache holds is named with "no longer readable", but for one
  confirmed as moved. The answers of a project that the profile no longer lists are kept and not shown.
- **R71.** What a person confirmed counts in HERMES at once, wherever it is written (R24):
  - *the same work*: R25, and the insight K3 (`insights.md`), whatever the days between the two;
  - *moved*: R11, as if the tracker had said it. A closed one leaves the lists and the figures of the pages at once; one
    still open stays and counts until it is closed. The cache keeps it as its tracker gives it, with its days
    (`storage.md` R19): an answer taken back brings it back at once, as it was. What the learning base learns, the
    days that a refresh follows and what HERMES writes in a tracker rest on what the trackers say, never on this answer;
    the forecast kept of a release is that of the pages;
  - *related*: the line "Mentioned with" (R20) of both;
  - *blocks*: a link of R18 on every page, so the other is blocked in "To do", in the panels of the dependencies and
    under "Waiting for another tracker" (R26); not in a tracker whose profile names no section of blockers, where nothing
    says what blocks a work item (`dependencies.md` R47). The dependency run (`dependencies.md`) never reads an answer: it
    reads what the trackers hold, so a link of R24 counts for it once it is written there, as any link of R18.
- **R72.** (lot 2) When `GET /product/closest` shows the work items close to one (R22), each has the form of R23, for who has
  the right `workItems.write`: what the two are, with the place of each choice (R24), and "Confirm". So a link that HERMES did
  not propose is said by hand, and is kept, written and taken back as an answer to a proposal.
  - The field "Another work item" adds the one that it names, `with=lib#7`, to the table, whatever its closeness; one that is unknown,
    or of the same tracker, is said to be so.
  - Two work items that a person has already answered of have what was said in place of the form.
  - Nothing is kept of a pair that is not two cached work items of two trackers of R21, or that is answered already.
- **R73.** (lot 2) When HERMES writes a link in a description (R24), it adds one line and changes nothing else of the text,
  whose line ends it follows. A blocker goes
  - in the table of HERMES, a row after the last one, as `dependencies.md` R13 writes the blocker of another project, or
    in place of the row of dashes;
  - in a section without that table, the line `- [<path>#<n>](<address>)`, first under the heading, with the mark of the
    list that starts there;
  - without a section, the first accepted heading at level 2 and that line, above the steering block, else at the end
    (`dependencies.md` R14).

  A request of a tracker that is read whole (R77) has, in a table, the row that the dependency run gives a request (`dependencies.md` R13), after the
  others of its kind, and elsewhere `- [#<n>](<address>)`. In the description of a request, whose formatting may not be that of these
  links, the line holds the address alone.

  "Related" is a paragraph of one line, "Related to <address>", in the language of the interface, above the blocked-by section and the block that
  HERMES keeps there, the steering one or that of the priorities of a request, else at the end.

  HERMES writes the text only when it reads in it the blockers that it read before, and the new one for a blocker, and when the line is not
  inside a block of code or a comment. Otherwise nothing is written, and the notice says which line to add by hand. The
  rest is as for any write of a description: the guard and the backup (`providers.md` R12, R13).
- **R26.** (lot 1) When an open work item waits for a blocker in another tracker, the page "Product" lists it under
  "Waiting for another tracker", the longest wait first: the item, the blocker, the state of the blocker, its
  assignee, its release with its due date, and the days waited.
  - One row for each open work item and each blocker of another tracker of the product that is not lifted
    (`dependencies.md` R6, R7). A blocker outside the product (R19) is no row: no tracker of the product says who has
    it, nor for when. It stays in the panel "Dependencies".
  - The rows come from the trackers whose parts hold both `backlog` and `links` (R48), so the page names no work item
    that the page of the work items does not list. The blocker is named whatever the parts of its tracker.
  - The state, the assignees and the release are those of the blocker, and the heads of their columns say so. The state is its workflow state, as its own
    tracker writes it, else "Open"; "not read" when HERMES has not read it. A missing value is "–".
  - The days waited are counted from the day from which HERMES knows the work item blocked (`work-queues.md`
    "Blocked since"), by whatever blocks it, not this blocker alone. It is "–" when HERMES does not know it, which is so
    when only the link with another tracker blocks it and the profile has no blocked label. The longest wait comes
    first, the unknown ones last; then the order of the trackers in the profile and the numbers. Under the table: "Days
    since HERMES knows the work item blocked; “–” when it does not know."
  - With learning on, a last column gives the chance that the blocker is closed within 6 months, where it is shown for its tracker
    (`machine-learning.md` R71), and "–" elsewhere; there is no such column when no blocker has one, nor in the report, which shows the same table.
  - Without a row, the section says "No work item waits for another tracker."
  - Under the table, the section names the trackers whose work items it leaves out, by the parts they have not: "The work items of
    these trackers that wait are not listed, by the profile: <names>." The table may name one of them all the same, as a blocker.

#### Subjects, releases and people of the product (lot 2)

- **R27.** When two trackers have a theme of the same name, their prefixes left out (compared as in R16), it is one
  **subject** of the product. A person may add to a subject the themes, or the labels, that bear another name in a
  tracker (R65). The page of a subject shows its items from every tracker (R64).
  - A name is compared level by level, whatever separates the levels in each tracker: "core:api" in one and "Core/API"
    in another are one name. A theme and its sub-theme have two names, so they are never one subject by themselves.
  - Without anybody doing anything, a name makes a subject as soon as work items of two trackers bear a theme of that
    name. HERMES reads it from the cached work items each time it shows a page, and keeps nothing of it: a theme that
    comes, goes or changes its name in a tracker joins or leaves at the next refresh.
  - A label has one subject at most: the one that a person gave it, otherwise that of its name when it is a theme, and
    none when a person said that it is not the subject of its name. What a person says bears on one label of one
    tracker, neither on its sub-themes nor on the theme of the same name in the others. The labels of one tracker may
    be several in a subject.
  - A subject that holds a label added by a person is one as soon as a work item bears one of its labels, whatever the
    tracker. A theme that is in no such subject, nor shared, stays the theme of its tracker, as before.
  - Its name is written as the first tracker that has a theme of that name writes it, in the order of the profile, its
    levels separated by ":"; without any, as it was when a person added the label.
  - It covers the trackers whose parts hold `backlog` (R48), one that names no theme labels included, whose labels a
    person may add.
- **R28.** When a person adds a label to a subject (R65), HERMES gives first, for each tracker of R21, the 5 labels whose
  work items have the closest texts to those of the subject, under "Closest by their texts", then all of them as before.
  It selects none. Each side is read on its 30 last work items, and compared by the words alone. Before the first
  comparison of R21, the list stays as before.
- **R64.** When `GET /product/subjects/<name>` is requested in a product of two trackers or more that R27 covers, the
  name being that of a subject written in any of the ways that R27 compares as one, HERMES answers the page "<name> ·
  HERMES", headed "Subject <name>", with the header of `themes.md` R4, a line for each tracker shown as in R43, the
  link "All themes" and the filter "Tracker", which offers the trackers that have a label in the subject. It writes
  nothing in a tracker and asks none. With one tracker, it answers 404, as R65 does.
  - The work items of a subject are those that bear exactly one of its labels at least, as those of a theme
    (`themes.md` R6), the ones closed without being done left out (R12). One that bears two of its labels counts once.
  - First comes the block of the insights about these work items, and of what HERMES sees of the subject itself
    (`insights.md` R3), then a card of figures: those of
    the report of a theme (`themes.md` R8), over the trackers shown. The counts (work items, closed, open, must-have,
    optional, without state, blocked) add up, and the part of each tracker stands beside the work items, the open ones
    and the progress when several are shown: "app 3 · lib 2". The progress is that of all the work items, each read in
    the workflow of its tracker (`themes.md` R2): neither the sum nor the mean of the parts.
  - "Labels of this subject" is a table of its labels, tracker after tracker in the order of the profile, then by name.
    A row has the label, in the monospace, which leads to the report of the theme, or to the work items of its tracker
    that bear it when it is no theme; "added by hand" when a person added it; the name of its tracker; and the
    progress, the open work items and the states of that label, as a row of "Themes" (`themes.md` R4), each state in
    the words of its tracker. A label that no work item of the cache bears says so, and stays until a person takes it
    out. When work items bear two of these labels, a line under the table says how many, and that the subject counts
    them once.
  - For who has the right `workItems.write`, the menu "Edit" of a row takes the label out of the subject (R65), and
    holds the forms of the theme in its tracker (`themes.md` R11) when HERMES writes to it.
  - "Same name, not in this subject" lists the themes that have the name of this subject and are not in it, because a
    person took them out or gave them to another, which it names, each with its button "Put back". It is there only
    when there is one.
  - "Open work items (<n>), in the order to handle them" has the button "Copy" and the block of `themes.md` R9 over the
    trackers shown: its title is the name of the subject, a state is written after the name of its tracker, and a line
    is in the words of its tracker, its numbers written as in R3. The order is one: that of `themes.md` R7 on the
    common scale of the priorities (R15), where a blocker of another tracker shown counts as one of its own, and where
    "the most advanced state" is the share of its workflow that a work item went through. "Closed work items (<n>)"
    follows.
  - A name that no label has says "No work item bears a label of <name>.", above what R65 offers.
  - A page of a theme (`themes.md` R8) in a product of several trackers has the link "Its subject in the product", to
    the subject of that theme, or to the page of its name when it is in none: from there a person starts a subject of
    two names, or puts a theme back.
- **R65.** When `POST /product/subjects/<name>` is requested with a tracker of R27, one of its labels and whether the
  label is in this subject, HERMES keeps what the person says, under the right `workItems.write`, and returns (303) to
  the page of the subject with a notice. It writes in HERMES only: no label is created, renamed or put on a work item,
  a tracker that HERMES only reads (R7) has the form too, and the dry run holds nothing back.
  - "Add a label", folded on the page of the subject (R64), offers in one list the labels that the cached work items
    bear and that are not in the subject, a group for each tracker, its themes first, then its other labels, each by
    name. None is selected. Under the list, it says that a label has one subject at most, and that nothing is written
    in the tracker. R28 puts the closest first.
  - Saying that a label is in the subject of its own name, or taking out a label that a person added, forgets what was
    said of it: the label is again where its name puts it. So each answer is undone by the other, from the same page.
  - A label that neither a cached work item nor an answer has is refused with a notice, and nothing is kept.
  - An address of another site is refused (403), as is every write (`work-queues.md` R34).
  - When HERMES renames a theme (`themes.md` R13), what a person said of each label renamed follows it. That it is not
    the subject of its old name is forgotten, as its new name says something else. And when no tracker has a theme of
    the old name any more, the labels that a person added to that subject follow it to the new name, so that nothing
    they joined comes apart. A dry run changes nothing of this. A theme renamed in the tracker itself is a new theme
    for HERMES: the label that was added by hand stays in the table of the subject, with no work item, to be taken
    out.
- **R29.** When milestones of several trackers deliver together, they are one **product release**: at once when the
  provider shares one milestone between projects; otherwise when a person confirms it. HERMES proposes to group the
  milestones that have the same title or the same version number. A person may also make a product release by hand,
  from milestones, from parent work items with all their descendants, or both, and give it a name and a due date.
  HERMES writes nothing of it to the trackers.
  - A product release has a name, a due date when a person gives one, and its **parts**: milestones and parent work
    items, of the trackers whose parts of the steering hold `releases` (R48). A milestone is one that the tracker lists,
    or a title that its work items bear and its list has not, as a milestone of a GitLab group.
  - HERMES proposes the milestones of two trackers or more that have the same version number or, without one, the same
    title, compared as in R16. One at least is open: one that the tracker lists says it, any other is open while a work
    item that bears it is.
  - A **version number** is two numbers or more joined by dots, "2.0", or one number after a "v", "v2". The zeros at its
    end do not count: "v2", "2.0" and "2.0.0" are one. "alpha", "beta", "rc" or "pre" after it, with its number, is
    part of it: "2.0-rc1" is not "2.0". A number alone ("Phase 8", "Sprint 8") is none, and a title that holds two
    different ones has none.
  - A proposal counts nowhere, in no figure, no report and no other page, until a person confirms it (R68). HERMES makes
    none for milestones that are all in one product release, one set aside included, nor for milestones that are already
    in two. When some are in one product release, the proposal is to add the others to it.
  - The milestones of two trackers or more that have the same version number or title and are all closed make a **past
    release**, offered apart (R68), when none of them is in a product release, one set aside included. HERMES is
    **sure** of it when each tracker that takes part in the releases and has a milestone has one there, and one only,
    all under one title.
  - The provider shares one milestone between projects when two GitLab projects of the same address and the same group
    have work items that bear one title that neither lists: GitLab gives a title once in a group and its projects. After
    each refresh, HERMES makes a product release of each such milestone that is open and in none yet, set aside or not.
- **R30.** When HERMES counts a product release, it counts each work item once, even when it is in it by its milestone
  and by its parent. A parent whose children are counted is not counted itself. The due date is the one given by hand,
  else the latest of its milestones.
  - A milestone brings the work items that bear it. A parent brings itself and its descendants, at any depth, in the
    hierarchy of its tracker (`backlog.md` R19) and in every other tracker that takes part in the releases (R18); one
    whose parts have no `links` (R48) brings those of its own hierarchy only.
  - A work item closed without being done (R12) counts nowhere: neither in the total, nor in the progress, nor in the
    burn-up. Its children count all the same.
  - Then a work item leaves the count when one of its descendants, at any depth, is counted. A parent whose children are
    all left out, or tasks that the cache does not hold (`backlog.md` R19), counts for itself. Parents that lead back to
    themselves are not parents of each other: each counts.
  - What is done, what remains and the progress are those of `forecast.md` R1 and R10, each work item read in the
    workflow of its tracker: the progress is that of all the work items, neither the sum nor the mean of the trackers'.
  - A milestone or a parent may be in several product releases. Each counts it, no page adds product releases up, and
    each page names the others.
  - A milestone renamed in its tracker stays, under its new title, and one that is closed stays with its work items. One
    that the tracker no longer lists, a parent that the cache no longer holds, and a part of a tracker that the profile
    no longer lists or keeps out of the releases bring nothing: the page names them and says why, and they stay in the
    product release until a person takes them out. A parent moved to another tracker of the product is followed (R11).
  - A milestone that only its work items name has no identifier: renamed, it is another one.
- **R31.** When a product release changes, by a milestone or an item added or taken away, the change is in its burn-up
  and in its scope growth (`forecast.md` R30 and R31), like that of a release (R69).
- **R32.** When the same person has an account in several trackers, HERMES makes them one: at once for the same username
  at the same address; otherwise when the administrator confirms it. HERMES proposes the accounts that have the same
  username or the same displayed name, and never reads, asks for or keeps an e-mail address.
  - An **account** is a username at the address of a tracker, as the profile writes this address, whatever the project.
    The accounts are those of the assignees of the cached work items, in the trackers whose parts hold `report` (R48).
  - Two usernames at two addresses, or two displayed names, at one address too, are the same when they are equal as the
    names of R16 are compared, and hold a letter or a digit. A proposal joins nothing and counts nowhere.
  - The account of a robot is neither proposed nor offered: its username ends with "[bot]", or starts with
    `project_<n>_bot` or `group_<n>_bot`.
  - Two people have one proposal at most, by the username first, whatever the number of their accounts. Nothing is
    proposed between two accounts that have an answer (R74), nor between two people when an account of one and an
    account of the other are said to be two people.
  - The displayed names come with the assignees of the work items, in the same requests (`providers.md` R1). HERMES keeps
    them for these proposals only, as the setting `people.names` of the project (`storage.md` R34), which each refresh
    replaces, in a product of several trackers and for a tracker whose parts hold `report`; otherwise a refresh empties
    it. A displayed name that holds "@" may be an e-mail address: HERMES drops it as it reads the answer.
- **R74.** When a person who has the right `settings.admin` says that two accounts are one person, or two, HERMES keeps the
  answer in its own base, with its day, writes nothing in a tracker, and returns (303) to its place on "Product" with a
  notice.
  - A proposal has two buttons, "The same person" and "Two people". "Join two accounts by hand", folded, has two lists of
    the accounts and the button "The same person": it joins what no name shows, and two accounts of one tracker.
  - Confirmations add up: when A is B, and B is C, the three accounts are one person. HERMES does not keep a confirmation
    that would make one person of two accounts said to be two people: the notice says so, and to take that answer back
    first. When the answers kept contradict each other all the same, as when a tracker comes back in the profile, none
    of the accounts that they tie together is joined.
  - "Answers given about people (<n>)", folded, lists the answers, the last given first: the two accounts, what was said,
    its day and "Take back", which forgets this answer and no other. Those about an address that the profile no longer
    lists are kept, not shown, and count nowhere.
  - An account renamed in its tracker is a new one. The answer about the old name stays, and does nothing.
  - An answer to what is not proposed any more, as a second click, changes nothing and says so. With one tracker, the
    address answers 404.
- **R75.** When the report covers several trackers (R46), its distribution by assignee counts a person once for each work
  item assigned to one of their accounts or to several, with the part of each tracker beside.
  - A person is written with the username of their first account, in the order of the trackers shown then of the
    alphabet, followed in brackets by the other usernames of their accounts there: "ana (ana-m)". A username that two
    people have in the report is followed by the trackers of its address: "ana · app".
  - Nothing else counts by person but the page "Load" (R41): the lists, "To do", what waits for another tracker (R26), the exports, the insights
    and the learning base keep the account of each tracker, and a write names the account of the tracker it goes to.
  - A shared view joins what has the same username at the same address, and nothing else: that two accounts are one
    person stays between those who sign in.

- **R67.** When `GET /product/releases/<id>` is requested in a product of several trackers, HERMES answers the page
  "<name> · HERMES", headed "Product release <name>", with the line of each tracker that has a part or a work item in it
  (R43), the button "Refresh" and the link "All product releases". It reads the cache alone, and a shared view shows it.
  An id that no product release has, and any id with one tracker, answers 404.
  - Under the title stand the sentence of R10 over these trackers, then what the count lacks, each with the names: a
    tracker never read; when the release has a parent, a tracker of the product whose last refresh could not read the
    hierarchy or the links; and a part of a tracker that the profile no longer lists or keeps out of the releases. The
    count is then said to be "incomplete".
  - A line gives its state, "empty" without a work item, "done" once nothing is open, "overdue" when its due date is
    past, else "in progress", or "set aside", then its due date with where it comes from: "given by hand", or "the
    latest of its trackers, that of <title · name>", and the milestones without due date. The page calls a milestone a
    release of its tracker (`application-theme.md` R32).
  - A card starts with the answer, larger than the rest: the sentence of R33, or that of R34, or "Nothing remains to do in
    this release." and "This release has no work item yet: there is no date to give."; then what `forecast.md` R17 says of
    the due date, on the dates of the first sentence. Under it stand the sentences of R36, then, for each tracker with
    fewer than 4 weeks with work done in the window, "<name>: fewer than 4 of the last 26 weeks had work done: do not trust
    these dates yet."
  - Then the figures, under the words "Today, each tracker at its own pace": the progress and what remains, each with the
    part of each tracker beside it ("app 3 of 5 done · lib 0 of 2 done", with what is done and still open as in
    `forecast.md` R17), the scope growth (R69), the median date and the cautious date of the trials, and the chance to hold the due date. The dates of R34 bear "at the earliest". A second row
    gives the corrected dates and chance (R35), as on the page of a release of one tracker. There is no projected end, and
    no risk that rests on a date.
  - The words beside a date and the chance are those of R36 while a blocker keeps the date from holding.
  - Under the figures: what the correction rests on, the dates at 50, 85 and 95 %, how a work item is counted, and,
    folded, how the trials are drawn, with the first work item of a young tracker (`forecast.md` R16).
  - "Each tracker at its own pace" is a table of the trackers with a work item in the release: what remains, its median
    and its cautious date, and how often it ends last (R33); without a date, the reason of R34, or "nothing remains".
  - Then come, as on the page of a release of one tracker (`machine-learning.md` § The page of a release), the insight
    that this release holds too much, those about a work item of it (`insights.md` R3), and the folded panels: "By when, really?" (R48 there) on the
    corrected dates, "What if" (R49 there), whose work items are written as in R3 and which gives no projected end, and
    "Where this comes from" (R42). Where the first two name the pace of the team, they say "each tracker at its own pace".
    A shared view has the dates of the trials and "What if" alone.
  - "What it is made of" is a table of its parts: the title, which leads to the page of the release of its tracker or to
    the work item; the tracker; what it brings by itself, done and in all; its due date. Under a title stand the other
    product releases that have it, and what keeps a part from being counted (R30). When the parts bring more than the
    release counts, a line under the table says how many work items several parts bring, and how many parents give way
    to their children.
  - "Burn-up" is the chart of `forecast.md` R19 without a projected end, from the series of R69: the dates to come are the
    due date and the P50 and P85 of the trials.
  - "Open work items (<n>)", folded, lists those counted, tracker after tracker, each with its state, its milestone and
    its assignees.
- **R68.** When a person who has the right `workItems.write` answers a proposal, makes a product release or changes one,
  HERMES keeps it, and returns (303) to its page, or to "Product" for one set aside, with a notice. It writes in HERMES
  only: no milestone is created or changed, a tracker that HERMES only reads (R7) is offered too, and the dry run holds
  nothing back.
  - Each proposal of "To confirm" (R44) has two buttons: "Make one release", or "Add to <name>", and "Not together",
    which keeps the same milestones as a product release **set aside**. The first gives it the title of its milestones
    when they have one title, else the version number. An answer to what is not proposed any more, as a second click,
    changes nothing and says so. The forms are answered one after the other.
  - "Past releases of several trackers (<n>)", folded on "Product", is one form with a box for each past release of R29,
    ticked when HERMES is sure of it: "1.4 · app, lib, site", or "v2 · app, 2.0.0 · lib" when the titles differ. "Make
    the ticked releases" makes one product release of each, named as above, and returns to "Product" with their number.
    When none is ticked, or when one that is ticked is not offered any more, nothing is made and the notice says so.
  - "New product release", folded on "Product", and "Change this release", folded on its page, ask for the name, the due
    date, the milestones, each with its tracker, the open ones first and the closed ones folded, and the parents, as
    "wip#73, app#12". The form of a change has a box ticked for each part, those that bring nothing included: what is
    left unticked is taken out, and nothing else is. Opened by an insight, it is unfolded, with the due date that the
    insight fills in, says so, and comes back to the insights once saved (`insights.md` R10).
  - Opened by an insight that this release holds too much (`insights.md` K4), for who has the right `project.manage`, its page starts
    with the form "Move the due dates of <name>": a box ticked and a day for each milestone that must move, and for
    the due date given by hand. "Save" writes each ticked date in its tracker, and nothing else of the milestone, then reads that tracker again; the one
    given by hand is kept in HERMES. The dry run of each tracker holds its own back, as for the form of a milestone (`backlog.md` R17). A date that
    could not be written stops none of the others: the notice says what came of each. It comes back to the insights. Without a
    box ticked, or with a day that is not one, nothing is written and the notice says so.
  - "Set aside", on its page, takes a product release out of every list and figure. It deletes nothing: "Set aside
    (<n>)", folded on "Product", lists them, each with "Take back", which gives it back with its parts and its burn-up.
  - A name that is empty, no part, a date that is not one, a parent that the cache does not hold and a part that is no
    longer offered change nothing: the notice says which. A form from another site answers 403, an unknown id 404.
- **R69.** When a refresh ends, and when a product release is made, changed or taken back, HERMES records for each one
  that is not set aside what it counts that day: the work items open and closed, which take the place of those of the
  same day, and the day it first saw each work item in it. Nothing is recorded while the count is incomplete (R67).
  - The burn-up is the series of `forecast.md` R31: rebuilt from the creation and closing days of the work items that
    were there on the first day recorded, or of those it counts now without one, up to that day, then what was recorded.
    So on the day a part is added, the scope goes up by the work items that it brings and that were not counted, those
    already closed are delivered that day, and the days before do not change. Taken out, they go down the same way.
  - The scope growth is the work items that entered after its start over those there at its start (`forecast.md` R30). It
    starts on the earliest start date of its milestones, else on the first day recorded. A work item there on that first
    day entered on the day it entered its milestone (`storage.md` R19), when a milestone brings it, else on the day it was
    created; any other, on the day HERMES first saw it there. The entry in its milestone counts when it is not after that
    first day: one that left the milestone and came back was there all the same.
  - The figure is "+25 %", with "3 added since 2026-10-01, to the 12 there". It is "–" before the first day recorded, when
    nothing was there at the start, and when it starts before the first day recorded and the history of a tracker that
    has one was never read (`forecast.md` R32), which it names.

#### Estimates over the product (lot 3)

- **R33.** When a product release has open work items, HERMES forecasts it tracker by tracker: in each trial, it draws a
  past week, the same one for every tracker, and takes from each tracker's remaining items what that tracker closed in
  that week (`forecast.md` R3 and R4). The end of the trial is the end of the last tracker to finish. The page gives
  P50, P85 and P95, and for each tracker its own dates and the share of the trials in which it is the last.
  - What remains in a tracker is the remaining effort of `forecast.md` R11, with the costs of its own states, and its
    days are counted as there, from the earliest start of the work items that remain: the start date of the milestone of
    the release that brings one, else the day. So a tracker whose part is one milestone has the dates of the page of this
    milestone (`forecast.md` R12). A tracker where nothing remains is in no trial.
  - A trial ends on the latest of the days on which its trackers end; one that goes beyond the horizon
    (`forecast.md` R6) in a tracker does so for the whole. The chance to hold the due date is the share of the trials
    that end by that day, as in `forecast.md` R34.
  - A trial that several trackers end on the same day counts for each of them in equal parts. The shares are whole
    percentages, rounded down.
  - The first sentence of the page says it all: "Probably done around <P50>, and by <P85> to be cautious; it is <name>
    that decides, last in 72 % of the trials." A tracker decides when it ends last in more than half of the trials.
    Otherwise "…; no tracker decides alone: <name> ends last in 48 % of the trials, <name> in 41 %.", with the two that end
    last most often; and "…; only <name> has work left." when the others have none.
- **R34.** When a tracker of the release has no usable sample (fewer than 2 closings in the 26 weeks of the
  window), or was never read, HERMES gives no date for the whole. It gives "at the earliest" the dates of the others,
  and "without <name>: <reason>".
  - Only a tracker where work items remain needs a sample. The window is that of the profile (`settings.md` R8).
  - Any count that is incomplete (R67) does the same: a hierarchy or links that the last refresh did not read, and a part
    of a tracker that the profile no longer lists or keeps out of the releases, may hold what ends last.
  - The first sentence is then "At the earliest around <P50>, and by <P85> to be cautious, without <name>: <reason>.", or,
    when no tracker has a sample, "No date yet, without <name>: <reason>.". These dates are those of the trials: HERMES
    gives beside them no corrected date, no chance, and no tracker that decides.
- **R35.** When a product release has a past of its own kind, from its first delivered product release, its dates are
  corrected as `machine-learning.md` R64 says, a product release counting as one release.
  - Where a product release stands (`machine-learning.md` § The past of the releases) is read over all its trackers: its
    open work items and those finished over the last 28 days are added up, and its age is that of its oldest milestone.
    A tracker whose history HERMES has not read, and whose milestone has no start date, says nothing of the age. The
    days are counted from the earliest day that a tracker starts on.
  - **It never ends before one of its trackers.** What remains in a tracker has corrected dates too: those of a release
    of its project that stands so, by the past that the project learns from. Each corrected date of the product release is the
    latest of its own and of these, beyond the horizon when one of them is, and its chance to be done by a day is the
    lowest. "What if" (`machine-learning.md` R49) reads the same dates, and "Where this comes from" says the rule.
  - The releases of the trackers, those of the other projects of the base and the public ones weigh 5 in all at most
    beside the product releases, which weigh 1 each. Until the first delivered one, they correct alone; the corrected
    chance waits for it, as for the first release of a project.
  - Until the first delivered one, "Where this comes from" says that the corrected dates were not measured for a product: 8 of
    the 79 public product releases of A3 were in that case, too few to say more. For the 71 others, the cautious date
    held 62 times, judged in the middle of their life.
  - A delivered product release is one that is not set aside, whose count is complete (R67), and that would be a delivered
    release if its work items were those of a milestone (`machine-learning.md` § The past of the releases). It is replayed
    as there, on each past day by the trials of R33: a work item is in it on that day when it bore one of its milestones,
    or, brought by a parent, as soon as it was created, as no tracker says when it went under this parent. One that has
    given way to its children since counts on no day.
  - Neither the product release that is corrected nor the milestones that make it count for its own dates. The milestones
    of a delivered product release count in it, and no more as releases of their projects. A product release never counts
    for the dates of a release of one tracker.
  - The releases of the projects are those that one of the projects of the product learns from, by what the page "Training"
    says (`machine-learning.md` R67).
  - The page says what the correction rests on, as R64 does, of the product and no longer of the project. With the record
    off, or for a tracker with a work item in the release that the profile excludes, the dates of the trials stand alone.
- **R36.** When an open item of a release waits for a blocker in another tracker, and the blocker is planned later than
  the P85 date of the release (by the P85 of the blocker's own release, else by its due date), the page says "The cautious
  date does not hold: <item> waits for <blocker>, planned on <day>", or "Neither the due date nor the cautious date holds: …"
  when the blocker is planned after the due date too. When the blocker has no date, it says "<item> waits for
  <blocker>, which has no date".
  - The dates and the chance of a release count the work that remains, never what waits for what (`forecast.md` R4). While a
    sentence says that a date does not hold, they are the best case, and the page says so everywhere: under the sentences, "The
    dates and the chances of this page count the work left, not this wait: they are the best case."; beside
    a date, "at the earliest" in place of "on time". When the blocker is planned after the due date, the chance to hold it is
    "at most 85 %" among the figures, and in the first sentence "At most 85 % chance to be done by its due date, <day>.". A blocker
    without a date, or not read, changes none of them: nothing says that it comes late.
  - The sentences stand under the first one of the page, before the figures. Both names lead to their work item, in its
    tracker.
  - The two dates compared are those that a reader sees: the cautious date that the first sentence gives, corrected or
    not, at the earliest included, and the one that the page of the blocker's release gives first (`forecast.md` R17).
    When that page gives none, the due date of the blocker, else that of its release.
  - The waits are those of R26, for the work items of the release that are not done (`forecast.md` R1). A blocker that the
    release counts itself is not named: its work is in the forecast already. Of one that HERMES has not read, it says "…,
    which HERMES has not read".
  - The blocker planned last comes first, those without a date after. The page gives 3 of them, then "<n> more work items
    wait for another tracker", which leads to the list of R26.
- **R37.** When the dates of a release of a tracker are corrected, the past of the tracker comes first. It is completed by
  that of the other trackers of the product, then by that of the other projects within reach, then by the public releases
  that HERMES ships. The weight of all that is not the past of the tracker is bounded: 5 releases in all, however many
  there are. The figure says how many releases come from the tracker, from the product and from elsewhere. (Withdrawn on
  2026-12-30: the same for a duration, 30 examples in all. The days that ship, `machine-learning.md` R20 and R33, read the
  past of their own project alone, beside public stays: other projects were not measured for them.)
  - An example weighs 1. Once those of a level would go beyond the bound, they share what the levels before left of it, in
    equal parts. A level for which nothing is left teaches nothing, and the figure does not count it.
  - In a profile of one tracker, no level is that of the product: its dates are what they would be without this rule.
  - A tracker teaches the dates when it has the part `releases` (R48). Without it, HERMES reads none of its past releases: they correct no
    date, neither its own, nor those of another tracker, nor those of a product release (R35), and nothing is measured of the
    work items still to be added to a release (`machine-learning.md` R27). It stays so once the tracker is taken out of the profile, as its project stays
    in the base, until a profile that lists it says otherwise. What it teaches of its own, the stays, the load, the closeness of
    the texts, follows its own parts and no other tracker reads it.
  - A tracker whose history was never read to its end (`storage.md` R30) teaches nothing to the others yet, nor to a product
    release, and its own past stays what the first replay of the run gave, whatever a refresh finds meanwhile: the dates move once, at the end of
    that reading. A tracker that denies its history (HTTP 403) is no longer waited for: what HERMES knows of its past counts. Until
    then the sentence on what corrects the dates ends with "HERMES has not read the whole past of <names> yet: these dates may
    move once, when it has.", with the trackers that the date would learn from, its own included. The list "Releases" does not
    say it of the tracker itself, whose history has its own sentence there (`storage.md` R26). Once the work items of the tracker came for
    the first time, then once that reading has ended, its forecasts know more than the past that corrects them, until that past is replayed, seconds later: the pages give no corrected date of it,
    nor of a product release that it is part of, and say, as before the first replay, that HERMES is reading the past releases again
    (`machine-learning.md` R64).
  - The releases that correct a product release (R35) stay one level.
- **R38.** When the reach of the dates is chosen (`machine-learning.md` R67), "the projects of the product" is a choice: the
  trackers of the profile, whatever their address, but for those that are not selected. The page "Training" offers it once
  the product has several trackers. The dates keep "every selected project" by default. What the texts and the labels learn
  from stays the tracker alone (R40): the reach of the texts comes with the measure of the packs (#222).
- **R39.** When the past releases are replayed, HERMES compares, for the dates of each tracker of a product of several, the
  reach in place with "this project only", on at least 15 releases. When the reach loses, the whole 95 % interval being
  against it, this tracker goes back to its own past, and the page "Training" says it. With fewer releases, the reach
  stays, and the page says that nothing is checked yet. The dates are the only figure that reads another project: a use
  that will read one is compared in the same way, on at least 50 resolved cases, from the day it ships.
  - The comparison is that of `machine-learning.md` § What a project brings, with its score and its interval,
    shared between the trackers compared. It reads one forecast a release, that of the middle of its life, and leaves out
    the releases for which no other project had delivered anything by then. It is made again at each replay and as soon as a
    selection is saved, and no page waits for it more than for the selection itself.
  - What is compared is the reach in place, also while the tracker learns alone: the tracker goes back to the others by
    itself once the loss is no longer certain. Its own past is still completed by the public releases (R37).
  - A tracker that learns alone goes on teaching the others.
  - The page "Training" says one of three sentences for each tracker that another project teaches: "Since <day>, the
    dates of this project learn from its own past alone: with that of the other projects, they were <x> % further from the
    real ones (from <low> to <high>), over <n> releases.", with how to find the project that harms; "The past of the other
    projects is kept for the dates of this one: with it, they were <x> % closer (from <low> to <high>), over <n>
    releases. HERMES leaves it out when it surely harms."; or "HERMES has not checked yet whether the past of the other
    projects helps the dates of this one: it needs 15 releases of this one delivered after the first one of another
    project, and knows <n>." The day is the first one on which this tracker learned alone without a break; a restart keeps it.
  - In a profile of one tracker, HERMES leaves nothing out by itself: a person clears the box of a project that harms
    (`machine-learning.md` R68).
- **R40.** When HERMES suggests a label for a work item, that of a theme or of a priority included, the value is one that
  exists in its tracker, in the words of that tracker. It is learned from the work items of the tracker alone
  (`machine-learning.md` R29): weights common to the product were not measured, so none are used. (Withdrawn on 2026-12-30:
  a release suggested: it was right 51 % of the time, where the release of the work item put last was right 59 %,
  `machine-learning.md` § Decisions and pitfalls.)
- **R41.** When the load by person is on (`machine-learning.md` R33 and R34), a person has one line, whatever their accounts
  (R32, R74), written as in the report (R75), with their open items and the work that remains over every tracker, and the part of each
  tracker: its number of open items and the middle of their work. A work item assigned to two accounts of one person counts once. The
  working days are those of the person, never added up over the trackers; each tracker teaches its own stays. A tracker left out of the
  part "load" (R48) is named and not counted. HERMES suggests no assignee, and ranks no one.
- **R42.** When "Where this comes from" is opened on a figure of the product (`machine-learning.md` R66), it has one
  line by tracker: the number of items, the day it was read, the pace taken, and the share of the trials in which it
  ended last.
  - For the dates of a product release, the items are those that remain, and the pace is the work items done a week over
    the window of the samples, with the number of weeks that had work done. A tracker without a usable sample (R34) has its
    line, without a share. The other lines of R66 speak of the product, and what the dates were worth is judged on its
    delivered releases (R35).
  - For the corrected dates of a release of one tracker, "Data" names each other tracker of the product with the number of
    its releases that count; a project from elsewhere is counted and never named. When the tracker learns alone (R39), it
    says so, with how much further the dates were with the others and over how many releases.
  - A figure that a tracker learns from its own past alone names this tracker. The days of a work item
    (`machine-learning.md` R20) say "Only the past work items of <name> count, not those of the other trackers of the
    product.". The load (R41) and the suggested values (`machine-learning.md` R29) have a part for each tracker, with the
    number of past stays, or of categorised work items, that it read.

#### The pages (lots 1 and 2)

- **R43.** (lot 1) When the product has several trackers, every page that lists or counts work items covers them all,
  has the filter "Tracker" (all by default, kept in the address), and a column with the name of the tracker. The
  exports have the same column. "To do" is one list over the trackers (R45); the weekly report is one report of the product
  (R46).
  - The page of the work items (`backlog.md` R1 to R7, R18 to R21) covers the trackers whose parts hold `backlog`, and lists another one for who picks it (R48).
    Under its heading, each tracker shown has a line: its name, its project line and its last refresh.
  - The filter "Tracker" is a menu of boxes, one for each tracker covered, those shown being ticked. Its name says the
    trackers kept, "Tracker: all" or "Tracker: lib, site". The address says `tracker=<name>` for each when some are
    left out. All of them, none, or a name that the page does not cover filter nothing. A form that writes, "Refresh"
    and "Read the history" return to the trackers that the page showed. The page of the work items also lists an active
    one as "Tracker: <name>", linked to the address without it, and its lists of the milestones and of the labels hold
    those of every tracker covered.
  - The list goes tracker after tracker, in the order of the profile, each ordered as `backlog.md` R4 and R20 say. The
    column "Tracker" follows "Item". The columns "Priority" and "Theme" are there when a tracker shown has them, and are
    empty for the work items of one that has not. What an item is missing, its tasks, its last comment and whether it
    is a tracked request are read in its tracker only; a child stands under a parent of another tracker (R18).
  - A row has its box and "Edit" when HERMES writes to its tracker (R7), and the panel of the selection is there when one
    row at least may have a box. It offers the milestones and the themes of the trackers shown that HERMES writes to, each
    name once.
  - The counts of the segments, of the line above the table and of "Backlog hygiene" are added up; its stale work items
    follow the order of the list, and are cut once at the length of the profile. The rest is given for each tracker, under
    its name, and never added up: the dashboard of a release, the releases out of order, "Team flow", "Dependencies" and
    the line of the hierarchy. Two milestones of the same title are two releases there, each of its tracker, even in one
    product release (R29).
  - The export has the column `tracker` first, and the numbers of its other columns are those of that tracker.
  - "Categorise" (`categorisation.md` R4 to R11) covers the trackers whose parts hold `backlog` and that have
    criteria; a line names the others of that part, "No categorisation criteria in the profile for: <names>.". Under
    its heading, each tracker shown has a line: its name and its project line. A work item is read with the criteria,
    the labels and the themes of its tracker only: its score, the values it may be given, the dots of its themes. The
    figures and the choices name each criterion once, in the order of the trackers, and add up the counts; `missing`
    is the rank in that list, the same whatever the filter "Tracker" keeps. A criterion that a tracker has not is
    missing on none of its work items. The rows are one list, in the order asked (`categorisation.md` R6), with the
    column "Tracker" after "Work item". The sentences under the table are those of each tracker, after "<name>: ".
  - "Releases" (`backlog.md` R15 to R17, `forecast.md` R16, R28) covers the trackers whose parts hold `releases`.
    Under its heading, each tracker shown has the line that it has on the page of the work items, and the filter
    "Tracker" is a form above the figures. "Read the history" stands beside the title when a tracker shown has a
    history, and reads that of every tracker (R8). The table is one list, in the order of `backlog.md` R15, with the
    column "Tracker" after the title. A release is forecast from the work items, the pace and the history of its
    tracker, and overlaps those of that tracker, alone. Its menu is named "Edit <title> · <name>" for who does not see
    the row. With several trackers shown, the figures are a folded panel "Figures", with a block for each: its
    figures, what was read of its history and what its dates rest on, the correction of `machine-learning.md` R64
    included; with one, they are the card of `backlog.md` R15.
    "Roadmap" is a panel for each tracker that has a release, and "New milestone" one for each that HERMES writes to
    (R7); their titles end with " · <name>". Without any release, the page says what was read of the history of each
    tracker, after "<name>: ". When a product release has a part in a tracker shown, the table "Releases of the
    product" of R44 stands above the figures with those that have one, and the row of a milestone that is in one says
    under its title "in <name>", which leads to the page of R67.
  - "Themes" (`themes.md` R4, R5, R10, R11) covers the trackers whose parts hold `backlog` and that have theme labels; a
    line names the others of that part, "No theme labels in the profile for: <names>.", and a product where none has any
    says what `themes.md` R4 says. Under its heading, each tracker shown has the line that it has on the page of the
    work items, and the filter "Tracker" is a form above the figures. These are added up, and "themes without work item"
    is "–" as soon as the labels of a tracker shown could not be read. The table goes tracker after tracker, in the
    order of the profile, each with its whole tree and the dots of its themes, with the column "Tracker" after "Theme".
    When several trackers are shown, the subjects of the product (R27), read over these trackers, come first, by name,
    one row each: the name, linked to its page (R64), with its labels under it, each after the name of its tracker;
    the names of its trackers; the progress and the open work items over them, a work item counted once; and its
    states tracker by tracker. Its themes have no row of their own then, a theme below one of them is written with its
    whole name, and the figure "themes" counts the subject once. A tracker that names no theme labels is in the filter
    as soon as one of its labels is in a subject. The menu of a row is named "Edit <label> · <name>" for who does not
    see the row, and what its box confirms starts with "<name>: ". The panel of the dependencies has a block for each
    tracker, whose order leads to the reports of that tracker. The open work items without theme are one list. The
    themes without work item are a list for each tracker, under its name; one that has none says the sentence of
    `themes.md` R10 after "<name>: ", and one that was not read the first sentence of R6, R8 or R9. "New theme" is a
    panel for each tracker that HERMES writes to (R7), whose title ends with " · <name>".
  - The report of a theme holds the work items of its tracker only, written as in R3, in the block to copy too. Its
    title and that of the block name the theme "<label> · <name>".
  - The title of a release, in the table of "Releases", in "Roadmap" and in the weekly report, and "Its work items" on
    the report of a theme lead to the work items of their tracker only: the address says `tracker=<name>`. The title is
    a plain text when the page of the work items does not cover that tracker (R48), whose name would filter nothing
    there.
  - The weekly report (`weekly-report.md` R11) covers the trackers whose parts hold `report`, with one block for each.
  - "To do" (`work-queues.md` R22 to R40) covers the trackers whose parts hold `queues`. Under its heading, each tracker
    shown has the line that it has on the page of the work items, and the filter "Tracker" is a form above the figures.
    The card of the figures and the list are one for them all (R45). The view by release, "Capacity" and "Settings of
    this page" each hold a block for each tracker, under its name, in the order of the profile: its releases, its pace
    and its two forms, from its own work items, words and settings. The line of "Capacity" gives that of each tracker,
    after "<name>: ". The two forms change HERMES only, and a tracker that it only reads (R7) has them too; the names of
    their buttons end with " · <name>" for who does not see the block.
  - A tracker whose parts leave `queues` out gives the list the work items that a person took from it one by one, and nothing else
    (`work-queues.md` R43): it is then in the lines, in the filter and in the view by release, and has neither capacity nor settings there.
  - A tracker whose profile does not say the workflow has its work items in the list all the same (`work-queues.md`
    R23); one without open work item (R24 there) has the block of its settings only. What it lacks is said above the
    figures, after "<name>: ", and takes nothing from the others.
  - The copies of "To do" (`work-queues.md` R33, R39) take the trackers shown, under one title. "Copy next developments
    and analyses" is there as soon as one of them has a state that feeds its two queues. The view by release goes
    tracker after tracker in its copy.
  - The preview of a synchronisation (`dependencies.md` R31) has a block for each tracker, as the page of what was held
    back (R4).
  - "Sync log" (`history.md` R5) has the runs of every tracker in one list, the last first, and the filter "Tracker" as a
    form above them. One synchronisation is a run for each tracker, in the order of the profile, with what was read of
    it and written to it, and so is a refresh that HERMES made by itself (`storage.md` R28), for each tracker it read.
    The line of a run ends its source with " · <name>", and its work items are written as in R3. The 2,000 newest
    entries are those of the trackers shown, taken together.
  - "What HERMES sees" (`insights.md` R15) covers the trackers whose parts hold `backlog`, and has no filter "Tracker":
    a chain may go from one to another, and each insight names those it is about. Of one that is not in "To do" while another is, it says
    only what concerns the others.
- **R44.** (lot 1, then 2) When `GET /product` is requested, HERMES answers the page "Product · HERMES", in this order:
  the trackers (name, provider, access, last reading, open items, closed in the last 4 weeks, next release); "Waiting
  for another tracker" (R26); the product releases with their dates (R29, R33); "To confirm" (R21, R27, R29 and, for
  the administrator, R32), each with its reason. A product of one tracker has no such page, and its address answers
  404.
  - First comes the block of the insights about two trackers or more, a product release that holds too much included
    (`insights.md` R3); what the providers lack (R47) is last. "To confirm" has the proposals of R29, those of R21 and those of R32.
  - The proposals of R21 are a table of their own: the work items, each with its title and "(closed)" when it is; the reason,
    "the same title" or "close texts", with the closeness; the answer (R23). The 20 closest are shown, the same titles
    first, and the page says how many there are in all. The field of R22 and the answers given (R70) follow.
  - The proposals of R32 are a table of their own, only for who has the right `settings.admin` and never in a shared view:
    the two people, one under the other, each with their accounts, "ana · app", and the displayed name of each account; the
    reason, "the same username" or "the same displayed name"; the answer (R74). The 20 first are shown, the same usernames
    first, and the page says how many there are in all. "Join two accounts by hand" and the answers given (R74) follow.
  - "Releases of the product" is a table of the product releases that are not set aside and have a part in a tracker of
    the profile: the name, which leads to the page of R67; the trackers of its parts and of its work items; its state
    (R67); the progress, with what is done; what remains; the probable end; the scope growth (R69); the due date. The open ones come first, by due date, those without one last,
    then by name. Those whose work items are all done are in a second table of the same columns, folded under the first:
    "Finished releases of the product (12)"; when all are, there is one table and no panel. The probable end is the median date that the page of R67 gives first, with "at the earliest" when it
    is one of R34; under it "cautious: <day>", then the tracker that decides and its share, "<name> decides, 72 %", or
    "without <name>: <reason>", then "does not hold" in an amber chip when a blocker is planned later (R36). Without any
    release, "No release of the product yet.", and that HERMES proposes the releases of one title or one number.
  - "To confirm" lists each proposal: the milestones with their trackers, those that are closed saying so, and its
    reason, "the same title" or "the same number"; for who may answer, the two buttons of R68. Without a
    proposal, the section is absent. The past releases, when there are some, "New product release" and "Set aside" (R68)
    follow.
  - The trackers are the delivery trackers, in the order of the profile. "Open" counts the open work items of the
    cache. "Closed, 4 weeks" counts those closed in the last 28 days, today included, whether they were delivered or not
    (R12). "Next release" is the open milestone that comes first by due date, an overdue one included, those without a
    due date last, with its due date; one whose work items are all closed has nothing left to deliver and is passed over: "Releases
    to close" lists it (`machine-learning.md` R54). Without another one, it is "–". A tracker never read says "never refreshed" and "–" for the counts and the release. A tracker whose
    parts have no `backlog` has "–" for the two counts, or "see the list" in place of the first once it was read (R48), and one without `releases` has "–" for the next release.
  - The page is under the heading "Review" of the navigation ("Report" with one tracker, `application-theme.md` R33), for a product of several trackers only. It opens to who
    may read the work items, has the button "Refresh" (`work-queues.md` R25), reads nothing from a tracker, and a
    shared view shows it (`exports-and-sharing.md` R11). The table of the features lists it for a product of several
    trackers only (`feature-guide.md`), so with one tracker the pages stay as they are (R2).
- **R45.** (lot 2) When "To do" covers several trackers, the queues are one list, ordered as `work-queues.md` R5 to R7
  on the common scale (R14, R15), and read from top to bottom over all of them (`plan-order.md` R2 to R5). The
  initiatives may take subjects of the product.
  - The list holds the open work items of the trackers shown, each once, written as in R3. With one tracker that has
    some, because the filter "Tracker" keeps it alone or the others have none, it is the list that this tracker has
    alone: its own scale, its own settings, and no word about several trackers.
  - Each work item is read in the words of its tracker (R5): its queue, whether it is nearly final, its blocked state,
    its acceptance, its importance, the solvable state, the window of its due date (`workQueues.dueSoonDays`), its
    themes. What a profile cannot tell (`work-queues.md` R41) is no inconsistency for the work items of that tracker,
    and stays one for the others.
  - A work item that waits for one of another tracker of the list waits for it as for one of its own: it gives it its
    urgency, comes after it when the two are in one queue and no circle stands before them, stands in "After unblocking"
    when it is in the blocked state and that one is on a line above, and is in a circle with it when each waits for the
    other. As with one tracker, one that is not in the blocked state stays in the queue of its state, which may be above
    that of its blocker: the inconsistencies name it, unless its profile names no blocked state (`work-queues.md` R10,
    R41). A blocker that the list does not hold (left out by the filter or by its parts, outside the product, not in the
    cache) stays what R18 says.
  - Two work items that all the rules of `work-queues.md` R7 leave equal come in the order of their trackers in the
    profile, then by number. The same order settles each tie of R6, R9 and R14 there.
  - The limit of the queues is the largest of those of the trackers of the list, and "everything" when one of them has
    0. The `limit` of an address (`work-queues.md` R30) takes its place.
  - An initiative covers the themes that it names in its own tracker only, and the subjects that it names in every
    tracker of the list (R27): the work items that bear a label of the subject, or a theme below one of its themes
    (`work-queues.md` R14). A theme is never read as the subject of its name: the initiatives saved before make the
    same list. It is named "<initiative> · <name>", after the tracker whose settings hold it. The initiatives rank by
    their rank in their tracker, then by the order of the trackers; each keeps its weight, and the weight of the other
    themes is the sum of those of the trackers. So the share of an initiative is lower than in the list of its tracker
    alone: a weight of 3 against 1 becomes 3 against 2 beside a tracker without initiative; and themes that one
    tracker puts after all the others, with the weight 0, have places as soon as another tracker gives its own a
    weight. The page gives the sum above the forms.
  - The waiting list is one: a request that work items of two trackers wait for has one group. The inconsistencies are
    one list, each kind once. The places of the page have no name of a tracker: `#queue-next-to-start`, `#waiting`.
  - The explanation of the list (`work-queues.md` R32) says besides, in both copies: "One list for <names>: each step
    holds the work items of all these trackers, by what the profile says of the states of each. Work items that the
    rules leave equal follow the order of the trackers, then their number." When the scales of these trackers differ, or
    one of them gives ranks, it adds "Priorities are compared by their rank, 1 for the highest: ", then for each tracker
    "<name>: <priority> = <rank>, …", with "(ranks given by the profile)" when `priorityRanks` gives them, or "<name>:
    no priority scale, so its work items come after those that have a priority". When the windows of the due dates
    differ, the rule of the order gives each with its tracker, without those that are 0.
  - The short copy (`work-queues.md` R33) takes the two queues of the list, and a line of "After unblocking" whose
    blockers, of any tracker, are all in it.
  - A tracker never read has no work item in the list: the page says so above the figures, or that HERMES is reading it
    (R52). One read long ago is in the list as it was then, and the page says from which day (R10).
  - "Settings of this page" says above the forms, when the list holds several trackers, the limit of the list, then "The
    list takes the largest number of lines of these trackers. An initiative covers the themes of its own tracker, and
    its subjects in all of them. The weights of the other themes add up: <n> in this list." The form of the
    initiatives has the column "Subjects of the product (separated by commas)" after the themes, which offers those
    of the trackers shown; it is there in a product of several trackers, and in one of one as soon as an initiative
    names a subject, so that saving the form loses none.
  - The home page counts what waits, what is to start and what lacks a state in this list (`skeleton.md` R36, R37).
- **R46.** (lot 2) When the weekly report covers several trackers, its figures are those of the product, with the part
  of each tracker, and it has the list of R26. It covers several when two or more of those whose parts hold `report`
  (R48) are shown; with one, because the filter "Tracker" keeps it alone or the parts leave the others out, it is the
  block of that tracker (`weekly-report.md` R11).
  - Under the title stand the line of each tracker shown, with its name, its project and its last refresh, then the
    sentences of R10, then "<name>: never read, not counted." for each one without a reading. A tracker never read has
    no part anywhere: its zeros would read as a quiet week. When none was read, the page stops there.
  - The report is that of `weekly-report.md` R3 to R10, once, over the work items of the trackers read, each written as
    in R3. The work items moved from a tracker to another are counted once, as the refresh leaves the old one out (R11).
  - **Added up:** the work items created and closed, the net balance, the new blockages, the release entries, the counts
    of each slice and of each group of the active work items. Beside each stands the part of each tracker read, "app 3 ·
    lib 2", in the order of the profile, zeros included.
  - **Never added:** the median delivery time, its 85th percentile, the average age of the new blockages, the delivery time
    and the percentages are computed over the work items of all these trackers, each closed one read with the states of
    its own tracker. Beside the median and the delivery time stands the value of each tracker that has one.
  - The new blockages and the release entries are those of the trackers that know their days for the whole period
    (`weekly-report.md` R12): the part of another is "–", and so is the total when none knows them. A change is given only
    when the two periods count the same trackers. The sentence of R12 is said for each tracker that has a "–", with its
    name in place of "this project".
  - The essentials and the lists of `weekly-report.md` R7 and R8 take the 12 first of the whole product.
  - "To raise" is one table of every work item with the label, open first, then by latest update. Each keeps the
    workflow state of its tracker.
  - The distribution by state is by queue ("By queue"), as states of two trackers compare by their queues (R14): a closed
    work item is "closed", an open one in the blocked state is "waiting", any other is named by its queue
    (`work-queues.md` R2). The links with other trackers are not read for this. The distribution by release writes a
    release "<title> · <name>": two releases of the same title are two until a person joins them (R29). A milestone that
    is in a product release is written by the name of that one, the first made when it is in several, so its work items
    are one line; a work item that is in it by its parent only stays under its milestone. The
    distribution by assignee counts a person once, whatever their accounts (R75). Each table
    keeps the 8 largest groups of the product, then gives their parts. A distribution, those of the criteria included, where no
    group has 5 active work items says little: it is folded after the others, under "Small groups (4)", whose line names
    the folded ones.
  - After them, one table "By <criterion>" for each criterion that a tracker read has (R16): value, count, share and
    parts, over the active work items of the trackers that have it. A work item with several values counts for each;
    one without any is "none". Under a table, the trackers without the criterion are named: "Not counted here, without
    this criterion: <names>."
  - When a work item closed in the period bears a weight, a line gives the weights of the trackers that have one, never
    two units added (R17): "Weight of the closed work items: 20 points (app 12 · lib 8)." when all of them name the same
    unit, else "Weight of the closed work items, by tracker: app 12 points · lib 8 hours." A tracker whose `weightUnit`
    is `none` is left out; one without the key is written without unit, and no total is given.
  - "Waiting for another tracker" then lists the rows of R26 whose waiting work item is of a tracker shown, with the same
    columns, the same sentence without a row and the same names of the trackers left out.
  - "Releases of the product" is the table of R44, with the product releases that have an open work item and a part in a
    tracker shown; without one, it is absent.
  - "Ongoing releases" is one table with a column "Tracker", tracker after tracker in the order of the profile.
  - The line "The profile names no workflow states…" of `weekly-report.md` R11 is not said: no figure of the product
    counts the open work items by their workflow state.
- **R47.** (lot 1) When a provider lacks what a column, an action or a page needs, this is hidden for its items only,
  and the page "Product" says what is absent and why (0005).
  - In lot 1, under "What a provider does not give", one line by tracker and by lack that hides something on a page,
    "<name>: " then:
    - no start date of a milestone, for a tracker with the part `releases`: "The <provider> connector gives milestones no
      start date: their form has none, and the roadmap has no declared start for them.";
    - no attached files, for a tracker with the part `releases`: "The <provider> connector cannot read the files attached
      to an issue: release notes embed none of their images.";
    - no "relates to" links, for a tracker that HERMES writes to and has the part `links`: "The <provider> connector
      reads “relates to” links and writes none: HERMES adds and removes none.";
    - no moved items, for a tracker with the part `links`: "The <provider> connector does not say where a moved work
      item went: a blocker that names its old number stays unread."
  - What a tracker that HERMES only reads cannot do comes from its access, shown in the list of the trackers, and is no
    lack of its provider. Without a line, the section is absent.
- **R62.** (lot 1) When the product has several trackers, "Release notes" (`release-notes.md` R5) covers those whose
  parts hold `releases` (R48). Under its heading, each tracker shown has a line: its name and its project line. The
  filter "Tracker" (R43) is a form above the list. The drafts are one list over the trackers shown, the last saved
  first, with the column "Tracker" after the title, and their parents written as in R3. "New release note" is a folded
  panel for each of these trackers, those that HERMES only reads included, as a draft writes nothing to a tracker; its
  title ends with " · <name>", and its button is not a main one (`application-theme.md` R9).
  - The page of a draft has the name and the project line of its tracker alone. It writes the parents and the number of
    each section as in R3.
  - What the draft holds keeps the numbers of its tracker without its name: the title and the headings that HERMES gives
    it (`release-notes.md` R3, R4), its texts and its PDF, which is the same whatever other trackers the product has.
- **R63.** (lot 1) When the product has several trackers, the address of a draft names its tracker,
  `/release-notes/<name>/<id>`, with its forms and its PDF under it, and the form of a new one is sent to
  `/release-notes/<name>/new`. Each form asks that tracker only (`release-notes.md` R20) and returns to the trackers
  that the page showed. Its notice starts with "<name>: ", and so does, after "release
  notes: ", the line on the standard error of a read of the work items that failed; that of an image gives its whole
  address. The number of a draft is its own over all the trackers (`storage.md` R21), and leads to it without a name
  too, or after another one (`release-notes.md` R18). A number that no draft has, a draft of a tracker that the page
  does not cover, and a creation without a name or for such a tracker answer 404.

### Business rules and data

**What a tracker of a product is.** One project of one provider at one address. Two projects of the same GitLab are two
trackers. A group of projects is not a tracker: its projects are listed one by one.

**Closeness of two texts** (R21, R22, R28): the mean of two cosines, between 0 and 1, on the title and the first 5,000
characters of the description, without what HERMES wrote itself (`machine-learning.md` R32), code, comments of a template, addresses or
references. The first is on the words,
without accents, the second on the sequences of 3 to 5 characters inside a word, its edges counting as one
([decision 0017](../decisions/0017-resemblance-of-texts.md)). Each term weighs (1 + ln n) × (1 + ln((1 + N) / (1 + d))): n times in the text, in d of the
N work items of the trackers of R21. A line that more than 5 work items of a tracker bear, as those of a form, is not
compared. This is the comparison by words of `machine-learning.md` R32, without the subjects and without the pack: a
threshold needs a scale that does not move from one installation to another.

**What each provider gives.** Read in the documentation of each provider on 2026-12-26; what is marked "to check" was
not found there, and is settled by the spec of the connector. A connector declares what it gives (0005); a line that
says "none" is hidden (R47).

| Need | GitLab | GitHub | Redmine | Jira |
|---|---|---|---|---|
| Number | in the project | in the repository | in the whole instance | in the project, with its key |
| State | labels, open or closed | labels, open or closed | status, with a "closed" flag | status, with 3 fixed categories |
| Closed without being done (R12) | a label | the closing reason "not planned" | a status | the resolution (to check) |
| Moved (R11) | `movedTo`, by the query endpoint | the item leaves the repository, and its old address leads to the new one | the project changes, the number stays (to check) | the key changes (to check) |
| "Blocks" links | issue links, across projects; the edition needed is to check | dependencies, across repositories | relations, across projects when the instance allows it | issue links between any two items (across projects, to check) |
| Parent and children | the work-item hierarchy | sub-issues, 100 by parent, 8 levels, across the repositories of one owner | subtasks | the parent (to check) |
| Link to another system | the text | the text | the text | remote links, with an address and a title |
| Releases | milestones of a project or of a group, with a start and a due date | milestones of a repository, a due date only | versions, a due date only, shared between projects when chosen | versions, with a start and a release date, several by item |
| Weight | on paid editions | none | estimated hours | a field of the instance |
| History | events of labels, states and milestones | the timeline | journals | the changelog, 1,000 items by request |
| People | username | username | identifier and name | account identifier; the e-mail may be hidden |
| Limit of requests | set by the instance | 5,000 by hour and by token; a "not modified" answer is free | set by the instance | 429 with the seconds to wait |

- A GitHub milestone, like a Redmine version, has no start date: the start of the release is the day its first item
  entered it, else the day it was created.
- A Jira item with several versions belongs to the first version not released, by date; without one, to the last.
- GitHub lists pull requests with the issues: they are left out.

**Bounds and defaults.** 20 trackers; 4 read at once; 60 s of waiting (R9); 24 hours (R10); 30 days, 0.75,
and 0.55 with the same title (R21); 20 proposals shown (R44); 3 items and 3 words (R22); 5 labels, by 30 work items (R28); 2 closings (R34); 5 releases (R37); 50 cases and 15 releases (R39).

**The suite, as the example.** Its profile is committed (0010), as `profiles/suite.json` (R59):

| | wip | hermes | kairos |
|---|---|---|---|
| Provider, role, access | GitHub, delivery, read | GitHub, delivery, read | GitHub, delivery, read |
| Type (R16) | the listed criterion "Type": `enhancement`, `bug`, `documentation`, `infrastructure`, `decision`, the same in the three | the same | the same |
| State (R14) | `needs-decision`, `needs-spec` and `deferred`: "to specify"; no label: "next to start", by `workQueues.withoutState` | the same | the same |
| Left out of "To do" (`work-queues.md` R42) | `epic` | the same | the same |
| Put off (`insights.md` R17) | `deferred` | the same | the same |
| Themes (R27) | `suite:`, the step of the suite | the same, and `domain:` as the criterion "Domain" | the same, and its own labels as the listed criterion "Domain" |
| Releases | the versions of wip | the phases | the versions of Kairos |
| Priority, weight, assignee | none: hidden (R47) | none | none |

Its product releases are the steps of the suite: each is an epic of wip with its sub-issues in the three repositories
(R29, by the parent). The types and the labels of Kairos have no prefix: each is a listed criterion (R16). The sandbox repository of the agents, SKOHscripts/sandbox-hermes, is not in it: it is steered by a
profile of its own, the only one that gives the access "write" (§ Decisions, "The bounds of an agent").

### Errors and edge cases

- *No tracker can be read*: the pages show the last data of each, with its day. At the first start, "Nothing was read
  yet" with the reason by tracker.
- *A tracker taken out of the profile*: its items leave the pages at the next start; its backups and what was learned
  stay, as for a project that is no longer followed (`storage.md`, `machine-learning.md` R8). Its links become links
  outside the product (R19).
- *A tracker renamed in the profile*: the name is only shown; the data, kept by address and project, stays.
- *Two trackers with the same address and project*: the profile is refused, "product: <a> and <b> are the same
  project".
- *A cycle of blockers across trackers*: treated as inside a tracker (`work-queues.md` R4, `dependencies.md` R38).
- *A link that a tracker refuses*, its licence or the rights of the token being too short: the answer stays, the page gives
  the words of the tracker, and the button of R24 tries again. Of a group, what was written stays, and each pair says its
  own place.
- *An answer of the tracker that is lost on its way*: HERMES reads the links again, and says "written" when the link is there.
- *A work item that left its tracker since it was read*: nothing is written, and the notice says that it was not found.
- *A work item deleted or made private in its tracker*: it leaves the cache at the next refresh, and the links that named
  it become "unread". What a person answered of it stays, does nothing as long as it is gone, and is listed with "no longer
  readable" (R70); it counts again when the work item comes back.
- *Three work items are proposed, and a person refuses two of them together*: the third is proposed with the closest of
  the two, never with both.
- *A work item is confirmed the same as one, and refused with another that is the same as that one*: both answers stay;
  the lists show the confirmed ones together, and nothing more is proposed between them.
- *A proposal on an item that is closed since*: it is withdrawn when both are closed for more than 30 days.
- *Hundreds of same titles* ("test", "update"): a title of one word, and a title that more than 5 items of a tracker
  bear, are not the same title; their texts are still compared, at 0.75.
- *A title of one word without description* ("Release"): it says nothing by itself, and nothing is proposed of it.
- *A message that a robot writes in each repository*: its texts are close and the work is not the same. It is proposed until a
  person refuses it (§ Decisions and pitfalls, "What the first rule got wrong").
- *A person with two accounts in one tracker*: two people, until the administrator joins them.
- *Two people of one name, or a username that is a common word* ("admin"): each pair is proposed with its accounts and
  displayed names, and refused in one click; none is joined by itself.
- *The same tracker whose address is written in two ways* in the profile: two addresses, so the accounts are proposed.
- *A username given up, then taken by another person* in the same tracker: HERMES cannot see it, and an answer about this
  username counts until it is taken back.
- *A tracker in another language*: the closeness by words is low between two languages, so few pairs are proposed; the
  names, the links and the mentions are not affected.

### Non-functional requirements

- **Precision**: over the replays of an installation, no figure of a tracker is worse, beyond its 95 % interval, than
  the same figure learned on this tracker alone (R39).
- **Performance**, on the JVM with 4 cores and 8 GB of memory, for 10 trackers and 50,000 work items of which 5,000
  open: any page in under 1 s from the cache; the proposals of R21 recomputed in under 10 s, in the background, after
  a refresh (held for 3 trackers of 5,000: 5 s on 2026-12-29, on public texts; not yet for 50,000, of which 8,200 open or
  just closed: 17 to 19 s); the forecast of a product release over 10 trackers, 10,000 trials, in under 1 s.
- **Reading**: a refresh asks for the links in pages of 100 work items, never by one request for each, and a product
  of one tracker does not ask for them. On GitHub, a refresh of the suite when nothing changed costs fewer than 20
  requests. Not held yet: 23 on 2026-12-27, 18 of them before the links (§ Decisions and pitfalls).
- **Privacy**: no e-mail address; the accounts joined (R32) stay in the local database, in no export and in no file of
  the learning base saved on request.
- **Security**: a token goes only to the address of its tracker; an address found in a text is never requested unless
  it is that of a tracker of the product, or of an image of a release note, asked for without a token
  (`release-notes.md` R14, R20).
- **Compatibility**: a profile of today opens with no change, and its database is migrated without losing a row.

### Success criteria

- R1, R3, R5: the two forms, the names, the context over the shared conventions, the refusals
  (`ProductProfileTest.kt::readsAProduct`, `ProductProfileTest.kt::readsTheProfileOfOneTracker`,
  `ProductProfileTest.kt::refusesBothForms`, `ProductProfileTest.kt::refusesAWrongProduct`,
  `ProductProfileTest.kt::takesTheContextOfTheTracker`, `ProductProfileTest.kt::sharesNoAddressOfAWorkItem`); a GitHub
  repository named without a list is only read (`ProfileTest.kt::readsAGitHubTracker`).
- R2: with one tracker, every page is the same, byte for byte, as before
  (`ProductPagesTest.kt::changesNothingForOneTracker`, `ProductPagesTest.kt::hasNoProductPageWithOneTracker`); "Work items"
  and the form of a work item, against the pages written before the same work (R25), of which nothing is there
  (`BacklogEditTest.kt::keepsThePagesOfOneTracker`, `SameWorkPagesTest.kt::hasNothingWithOneTracker`); "To do",
  with its list, its settings and its panels, against the page written before the list of several trackers (R45)
  (`ToDoPageTest.kt::keepsThePageOfOneTracker`); "Themes" and the report of a theme, against the pages written before
  the subjects (R27) (`ThemesPageTest.kt::keepsThePagesOfOneTracker`); "Releases", its roadmap and the page of a release,
  against the pages written before the product releases (R67) (`ReleasePageTest.kt::keepsThePagesOfOneTracker`), and no
  product release (`ProductReleasesPageTest.kt::hasNoReleaseWithOneTracker`); and its plan on 500 products
  (`CommonScaleTest.kt::holdsEveryWorkItemOnce`).
- R4: two items number 12 in two trackers (`ItemRefTest.kt::keepsEqualNumbersApart`); the edits, with a tracker whose words, milestones and dry run differ
  (`ProductPagesTest.kt::writesToTheTrackerOfTheItem`, `ProductPagesTest.kt::changesTheItemsOfSeveralTrackers`,
  `ProductPagesTest.kt::holdsTheWritesOfEachTracker`); the fix of a row of "Categorise", with trackers that hold the
  same numbers and the same labels, each write received by one tracker only, with its token, its dry run, its access
  and the right of the role (`ProductPagesTest.kt::fixesTheRowOfItsTracker`,
  `ProductPagesTest.kt::refusesWhatTheRoleMayNotWrite`); the switch of the dry run, with the card, the address, the
  right and the notice of each tracker, the option of the command line, the chip of the header and the line of a start
  (`ProductPagesTest.kt::turnsTheDryRunOfOneTracker`, `ProductPagesTest.kt::refusesWhatTheRoleMayNotWrite`); a
  synchronisation with one tracker in dry run, one that receives its writes and one that is only read
  (`ProductPagesTest.kt::holdsTheSynchronisationOfEachTracker`), and the confirmation of more than 50 writes over two
  trackers that have fewer each, one of them then in dry run
  (`ProductPagesTest.kt::confirmsTheWritesOfEveryTracker`); the creation and the change of a milestone, with trackers
  that hold the same IDs and the same titles, in the same way
  (`ProductPagesTest.kt::writesTheMilestonesOfItsTracker`); the creation, the renaming and the deletion of a theme,
  with trackers that hold the same labels, in the same way, and with one whose prefix and separator differ
  (`ProductPagesTest.kt::writesTheThemesOfItsTracker`); the address of the report of a theme, and those that have none
  (`ProductPagesTest.kt::reportsTheThemeOfItsTracker`); the two forms of "To do", with a tracker whose prefix of the
  themes differs and one that HERMES only reads (`ProductPagesTest.kt::keepsTheSettingsOfItsTracker`).
- R6, R7: a missing token; no request reaches a read-only tracker, from any page or from WALL-E
  (`ProductRefreshTest.kt::skipsATrackerWithoutToken`, `ProductRefreshTest.kt::reachesEachTrackerWithItsToken`,
  `TokenTest.kt::keepsOneTokenForEachTracker`, `ProductLaunchTest.kt::startsWithAGitLabAndAGitHub`,
  `ProductLaunchTest.kt::readsTheOtherTrackers`,
  `ProductAccessTest.kt::sendsNoWriteToAReadOnlyTracker`, `ProductAccessTest.kt::hidesTheFormsThatWrite`,
  `DryRunTest.kt::synchronisesByReading`, `ProductPagesTest.kt::turnsTheDryRunOfOneTracker`,
  `GitHubPagesTest.kt::writesToARepositoryGivenAsWritable`; for WALL-E, the test of `ci-robot.md` R6).
- R8, R9, R10: one tracker down, one that asks to wait (`ProductRefreshTest.kt::keepsTheLastReadingOfAFailedTracker`,
  `ProductRefreshTest.kt::readsFourTrackersAtOnce`, `ProductRefreshTest.kt::reachesEachTrackerWithItsToken`,
  `ProductRefreshTest.kt::waitsAsTheTrackerAsks`, `ProductPagesTest.kt::saysAnOldReading`,
  `ProductLaunchTest.kt::readsTheOtherTrackers`); the history of every tracker, with one that
  has none, two that fail and one cut by its limit (`ProductRefreshTest.kt::readsTheHistoryOfEveryTracker`); what a
  write reads again and what the histories give, recorded for their tracker alone
  (`ProductPagesTest.kt::recordsEachTrackerApart`); a synchronisation of trackers that hold the same numbers, with words
  of their own, the links of the requests in the first alone and one that is only read
  (`ProductPagesTest.kt::synchronisesEveryTracker`), one where a tracker is not read, refuses its writes, cannot be
  planned or is not read again (`ProductPagesTest.kt::goesOnWithoutTheTrackerThatFails`), its steps, and how long it
  lasts
  (`ProductPagesTest.kt::followsTheStepsOfEveryTracker`).
- R11, R12: a moved item, by the tracker, and as a person says it (`SameWorkPagesTest.kt::dropsWhatAPersonSaysMoved`); a
  closing "not planned"
  (`ProductItemsTest.kt::countsAMovedItemOnce`, `ProductItemsTest.kt::countsNoDeliveryForNotPlanned`,
  `ProductRefreshTest.kt::dropsTheMovedItems`, `ProductPagesTest.kt::keepsAMovedItemOutAfterAWrite`,
  `EntryDaysTest.kt::settlesWhatWasNotDelivered`; in the cache, the tests of `storage.md` R13, R20, R23 and R25).
- R13 to R15: two trackers whose states and near-final states differ (`CommonScaleTest.kt::comparesTheQueues`), whose
  scales differ, one with ranks and one without scale (`CommonScaleTest.kt::comparesTheRanks`); the key and what it is
  refused for (`ProductProfileTest.kt::readsTheRanksOfThePriorities`).
- R16: names and values compared without case, accents, spaces and hyphens, `equivalents`, a listed criterion, a
  tracker without a criterion (`CommonCriteriaTest.kt::countsByValue`); the key read and refused
  (`ProductProfileTest.kt::readsEquivalentsAndWeightUnit`); a listed criterion filled and offered
  (`CategorisationTest.kt::readsAListedCriterion`).
- R17: units added only when they are the same, `none` left out, a unit not told
  (`CommonCriteriaTest.kt::addsOneUnitOnly`); the key read and refused
  (`ProductProfileTest.kt::readsEquivalentsAndWeightUnit`); the line of the report is tested with R46.
- R18, R19, R20: a blocker, a parent and a mention across trackers and outside the product
  (`CrossLinksTest.kt::blocksAcrossTrackers`, `CrossLinksTest.kt::placesAChildUnderItsParent`,
  `CrossLinksTest.kt::showsALinkOutsideTheProduct`, `CrossLinksTest.kt::readsTheMentions`), what is related in the
  trackers shown as a mention (`CrossLinksTest.kt::showsWhatIsRelated`), the rows of the section
  and the writes of a run (`CrossLinksTest.kt::keepsTheRowsOfOtherProjects`,
  `DependencyRunTest.kt::countsTheBlockersOfOtherProjects`); the old number of a moved work item, in a section, a link
  and the writes of a run (`CrossLinksTest.kt::followsTheMovedItems`,
  `DependencyRunTest.kt::writesTheRowOfAMovedItemOnWhatItBecame`,
  `ProductPagesTest.kt::keepsTheLinkToAMovedItemInTheForm`); nothing of the blockers without a heading, in the core
  and in the pages (`CrossLinksTest.kt::readsNoBlockerWithoutHeading`,
  `ProductPagesTest.kt::readsNoBlockerWithoutHeading`); texts made to trap the reading
  (`CrossLinksTest.kt::readsAnyText`); a refresh whose links are refused, and one of a tracker alone
  in its product, which asks for none (`ProductRefreshTest.kt::keepsTheLastLinks`); in the pages, three trackers that
  name the work items of each other and some outside (`ProductPagesTest.kt::placesAChildUnderAParentOfAnotherTracker`,
  `ProductPagesTest.kt::namesTheBlockersOfOtherProjects`, `ProductPagesTest.kt::plansWithTheLinksOfOtherProjects`,
  `ProductPagesTest.kt::saysWhatIsMentioned`,
  `ProductPagesTest.kt::readsTheLinksOfTheTrackersThatTakePart`,
  `ProductPagesTest.kt::saysThatTheLinksCouldNotBeRead`), and their synchronisation
  (`ProductPagesTest.kt::synchronisesWithTheBlockersOfOtherProjects`); these blockers in the entry days of the cache
  and in the learning base (`ProductPagesTest.kt::recordsTheBlockersOfOtherProjects`).
- R21, R22, R23: the pairs of a set of invented texts, the refusals kept
  (`SameWorkTest.kt::proposesTheSameWork`, `SameWorkTest.kt::proposesNothingUnderTheThreshold`,
  `SameWorkTest.kt::neverProposesARefusal`, `SameWorkTest.kt::joinsWhatIsConfirmed`), the closeness and what it leaves out
  (`ResemblanceTest.kt::weighsTheRareWords`, `ResemblanceTest.kt::leavesOutWhatIsNotTheText`), the 3 closest and their words
  (`SameWorkTest.kt::givesTheClosestItems`, `SameWorkPagesTest.kt::givesTheClosestItems`); on the page, a proposal answered in each way
  (`SameWorkPagesTest.kt::proposesTheSameWork`, `SameWorkPagesTest.kt::comparesAgainOnceATrackerIsRead`,
  `SameWorkPagesTest.kt::knowsTheOthersOnceAnEmptyTrackerIsRead`, `SameWorkPagesTest.kt::keepsARefusal`,
  `SameWorkPagesTest.kt::answersAGroup`, `SameWorkPagesTest.kt::refusesWhatIsNotProposed`); a tracker whose only part is `links`, compared as the
  others (`SameWorkPagesTest.kt::comparesATrackerOfTheLinksAlone`); many work items, compared in
  the background (`SameWorkPagesTest.kt::comparesManyInTheBackground`); the base keeps the
  answers (`StorageTest.kt::keepsTheAnswersOnTheSameWork`); on the public texts of the measures, at least 90 % of the
  proposals are the same work (acceptance step A2).
- R70, R71: an answer taken back, and who may (`SameWorkPagesTest.kt::takesAnAnswerBack`,
  `SameWorkPagesTest.kt::refusesWhatIsNotProposed`, `StorageTest.kt::keepsTheAnswersOnTheSameWork`); a block known to HERMES only, on the pages and
  not in the dependency run (`SameWorkPagesTest.kt::blocksInThePagesOnly`), a move, taken
  back, of which nothing that a synchronisation writes depends (`SameWorkPagesTest.kt::dropsWhatAPersonSaysMoved`,
  `SameWorkPagesTest.kt::writesNothingOfAMoveThatAPersonSays`).
- R25: the grouped lines (`SameWorkPagesTest.kt::groupsTheSameWork`), one left out of "To do"
  (`SameWorkPagesTest.kt::bringsBackNothingLeftOut`), and what a person confirmed taken as one
  (`SameWorkTest.kt::joinsWhatIsConfirmed`), whose native link is no mention beside it
  (`CrossLinksTest.kt::showsWhatIsRelated`).
- R24: the place of each answer, by provider, address, access and settings (`CrossLinksTest.kt::writesTheLinkWhereItCan`);
  on the pages, over the synthetic trackers: each answer written in the trackers, read back after a refresh, a dependency
  run and the form of the work item that add nothing (`ConfirmedLinksTest.kt::writesTheAnswerInTheTrackers`), a group
  (`ConfirmedLinksTest.kt::writesEachPairOfAGroup`), two addresses, two providers and a tracker only read, in the description or in HERMES
  (`ConfirmedLinksTest.kt::writesTheLineInTheDescription`, `ConfirmedLinksTest.kt::staysInHermes`), two repositories of GitHub
  (`ConfirmedLinksTest.kt::writesBetweenTwoRepositories`), a link already there, one of another kind, one the other way and
  two clicks (`ConfirmedLinksTest.kt::writesOnce`), a blocker of the same number in another project
  (`ConfirmedLinksTest.kt::tellsTwoWorkItemsOfOneNumber`), an old page whose place has changed
  (`ConfirmedLinksTest.kt::writesWhereThePageSaid`), a refusal, an answer lost, then the other place
  (`ConfirmedLinksTest.kt::saysWhyItIsNotWritten`), the dry run of either tracker
  (`ConfirmedLinksTest.kt::holdsTheLinkBack`), an answer given before (`ConfirmedLinksTest.kt::writesAnAnswerGivenBefore`); a work item
  and a request, related in the description of either (`RequestLinksTest.kt::relatesAWorkItemToAPastRequest`,
  `RequestLinksTest.kt::writesInTheRequest`), a block either way (`RequestLinksTest.kt::blocksBetweenAWorkItemAndARequest`), two requests
  (`RequestLinksTest.kt::linksTwoRequests`), and the line of a related item where it changes nothing else (`DependenciesTest.kt::addsOneLineForARelatedItem`).
- R26: the waiting list (`ProductPagesTest.kt::listsWhatWaitsForAnotherTracker`, `ProductPagesTest.kt::saysWhoseWaitsAreLeftOut`).
- R70: what a tracker holds stays when the answer is taken back (`ConfirmedLinksTest.kt::leavesWhatItWrote`).
- R72: the forms, a work item named, one already answered, a reader and what is refused (`ConfirmedLinksTest.kt::saysALinkByHand`).
- R73: whole texts compared: the table, its row of dashes, Windows line ends, a section written by hand with each kind of
  list, no section, a steering block, a heading or an end inside a block of code
  (`DependenciesTest.kt::addsOneLineForABlocker`, `DependenciesTest.kt::writesNoLineThatItCannotRead`), the same text left by the next
  run (`DependenciesTest.kt::writesTheRowOfTheRun`), the text sent by the page, for each pair of providers
  (`ConfirmedLinksTest.kt::writesTheLineInTheDescription`), and the row of a request (`DependenciesTest.kt::writesTheRowOfARequest`,
  `RequestLinksTest.kt::blocksBetweenAWorkItemAndARequest`).
- R27: themes of one name written in other ways, a theme that one tracker alone has, a label added, one taken out, a
  label that no work item bears, two labels of one tracker (`ProductGroupsTest.kt::joinsTheThemesOfOneName`,
  `ProductGroupsTest.kt::keepsWhatAPersonSays`); its row in "Themes" (`ProductPagesTest.kt::listsTheSubjectsFirst`).
- R64: the work items of three trackers, one of two labels counted once, the progress over them all, the order over the
  trackers (`ThemesTest.kt::reportsTheWorkItemsOfSeveralTrackers`); the page, its figures and their parts, its labels,
  its one list, the filter, the way from the report of a theme, a name that no label has, the right to write
  (`ProductPagesTest.kt::showsTheSubjectOfSeveralTrackers`); 404 with one tracker
  (`ProductPagesTest.kt::changesNothingForOneTracker`); open to a shared view
  (`ProductPagesTest.kt::opensTheProductToWhoReadsTheWorkItems`); its insights
  (`InsightsPageTest.kt::showsTheInsightsOfASubject`).
- R65: a label added and taken out, a theme taken out and put back, a label of a tracker without theme labels, what is
  refused, nothing sent to a tracker (`ProductPagesTest.kt::keepsWhatAPersonSaysOfASubject`); a theme renamed
  (`ProductGroupsTest.kt::followsTheLabelsRenamed`, `ProductPagesTest.kt::keepsTheSubjectOfAThemeRenamed`); kept by the
  upgrade, by the encryption and by a file of an earlier version (`StorageTest.kt::keepsWhatAPersonSaysOfTheSubjects`,
  `::losesNothingWhenTheSubjectsCome`, `MigrationTest.kt::encryptsAnInstallationInClear`).
- R28: `SameWorkPagesTest.kt::ordersTheLabelsByTheirTexts`.
- R32: what is proposed and in which order, robots, empty names, a name that several bear, one proposal for two people
  (`PeopleTest.kt::proposesTheAccountsOfOneName`); a displayed name that may be an e-mail address dropped
  (`PeopleTest.kt::keepsNoAddress`); no e-mail address in what the connectors ask nor in what they give
  (`GitLabTrackerTest.kt::readsTheNamesOfTheAssignees`, `GitHubTrackerTest.kt::readsTheNamesOfTheAssignees`); what a
  refresh keeps, with several trackers and with one, no e-mail address in any table of the base, and no name in the
  learning base (`PeoplePagesTest.kt::keepsTheNamesAndNoAddress`).
- R74: the proposals answered, joined by hand, taken back, what is refused, nothing sent to a tracker
  (`PeoplePagesTest.kt::answersAProposal`, `PeoplePagesTest.kt::joinsByHand`); a chain that holds a refused pair, and
  answers that contradict each other (`PeopleTest.kt::joinsNoRefusedPair`); the right, another site, one tracker, a tracker
  out of the profile (`PeoplePagesTest.kt::opensToTheAdministrator`); kept by the upgrade and by the encryption
  (`StorageTest.kt::keepsTheAnswersOnThePeople`, `StorageTest.kt::losesNothingWhenThePeopleCome`,
  `MigrationTest.kt::encryptsAnInstallationInClear`).
- R75: a person of three accounts, two people of one username of whom one is joined with another, two accounts of one person
  on one work item (`PeopleTest.kt::namesThePeopleOfAReport`, `PeoplePagesTest.kt::countsAPersonOnce`); a shared view, one
  tracker shown (`PeoplePagesTest.kt::countsAPersonOnce`); with one tracker, the page byte for byte
  (`ReportPageTest.kt::keepsThePageOfOneTracker`).
- R29: the titles that hold a version number and those that hold none
  (`ProductReleasesTest.kt::readsAVersionNumber`); the proposals by title and by version, none of closed milestones
  alone, of one tracker, or of what a person answered, and one to add to a release
  (`ProductReleasesTest.kt::proposesTheReleasesOfOneName`, `ProductReleasesPageTest.kt::answersAProposal`); the past
  releases, those HERMES is sure of and the others (`ProductReleasesTest.kt::findsThePastReleases`); the milestone of a
  group (`ProductReleasesTest.kt::makesOneReleaseOfASharedMilestone`,
  `ProductReleasesPageTest.kt::makesTheReleaseOfAGroup`).
- R30: on 300 products drawn at random, with the same numbers in every tracker, parents of other trackers, circles of
  parents and work items closed without being done, the total is that of a count made in another way, no counted work
  item is an ancestor of another, and the parts of the trackers add up to the total
  (`ProductReleasesTest.kt::countsAnItemOnce`); the workflow of each tracker
  (`ProductReleasesTest.kt::readsEachItemInItsTracker`); a part renamed, closed, gone, moved, or of a tracker out of the profile
  (`ProductReleasesTest.kt::saysWhatAPartBecame`, `ProductReleasesPageTest.kt::saysWhatTheCountLacks`); the due date and where it comes from
  (`ProductReleasesTest.kt::takesTheLatestDueDate`).
- R31, R69: the day a part is added and the day it is taken out, on the burn-up and in the scope growth, nothing recorded
  while a tracker or the hierarchy is not read (`ProductReleasesPageTest.kt::recordsWhatAReleaseCounts`); the start, the
  entry of a work item, no figure without a start (`ProductReleasesTest.kt::measuresTheScopeGrowth`); at the end of a
  refresh (`ProductReleasesPageTest.kt::makesTheReleaseOfAGroup`); kept with the release
  (`StorageTest.kt::keepsTheReleasesOfAProduct`).
- R67: the page, its figures and their parts, its table, what it says of the dates, a tracker never read, a milestone in
  two product releases (`ProductReleasesPageTest.kt::showsAReleaseOfTheProduct`,
  `ProductReleasesPageTest.kt::saysWhatTheCountLacks`); its dates, its first sentence and its panels
  (`ProductReleasesPageTest.kt::givesTheDatesOfAProductRelease`, `ProductReleasesPageTest.kt::saysWhichTrackerHasNoDate`,
  `ProductReleasesPageTest.kt::saysTheDateThatDoesNotHold`, `ProductReleasesPageTest.kt::asksWhatIfOverTheProduct`,
  `CorrectedDatesPageTest.kt::correctsTheDatesOfAProductRelease`); 404 with one tracker
  (`ProductReleasesPageTest.kt::hasNoReleaseWithOneTracker`); "Releases", its roadmap and the page of a release of one
  tracker, byte for byte (`ReleasePageTest.kt::keepsThePagesOfOneTracker`).
- R68: a proposal confirmed, refused, taken back, and one added to a release
  (`ProductReleasesPageTest.kt::answersAProposal`), and two answers at the same time that make one
  (`ProductReleasesPageTest.kt::takesOneAnswerOfTwoClicks`); the past releases made in one press, a second one, none
  ticked (`ProductReleasesPageTest.kt::makesThePastReleases`); a release made by hand and changed, what is refused, a
  part that brings nothing kept by the form, nothing sent to a tracker
  (`ProductReleasesPageTest.kt::makesAReleaseByHand`); the right to write, a shared view, another site
  (`ProductReleasesPageTest.kt::opensToWhoMayWrite`); every due date moved in one press, one that is held back or fails, and who may
  not (`LateProductReleasesPageTest.kt::movesEveryDateAtOnce`,
  `LateProductReleasesPageTest.kt::asksForTheDatesItCannotChange`, `LateProductReleasesPageTest.kt::givesTheButtonsOfTheRole`); kept by the upgrade of a file of an earlier version, by the
  encryption and by a transaction that stops (`StorageTest.kt::keepsTheReleasesOfAProduct`,
  `StorageTest.kt::losesNothingWhenTheReleasesCome`, `MigrationTest.kt::encryptsAnInstallationInClear`).
- R33, R34, R36: the last tracker gives the end, the same seed the same dates, those of the page of its milestone, a
  tracker without sample, a blocker planned later (`ProductForecastTest.kt::endsWithTheLastTracker`,
  `ProductForecastTest.kt::drawsTheSameWeeks`, `ProductForecastTest.kt::givesNoWholeDateWithoutATracker`,
  `ProductForecastTest.kt::saysTheDateThatDoesNotHold`); the same on the page, in the tables and in the report
  (`ProductReleasesPageTest.kt::givesTheDatesOfAProductRelease`, `ProductReleasesPageTest.kt::saysWhichTrackerHasNoDate`,
  `ProductReleasesPageTest.kt::saysTheDateThatDoesNotHold`).
- R35, R42: a product release replayed, corrected by its own past and by that of the projects, never by itself nor by its
  milestones, each delivery once (`ProductLearningTest.kt::correctsAProductRelease`); where it stands over its trackers
  (`ProductLearningTest.kt::standsAsOneRelease`); never an end before that of one of its trackers, on its page and in "What if"
  (`ProductLearningTest.kt::neverEndsBeforeOneOfItsTrackers`, `CorrectedDatesPageTest.kt::aProductReleaseWaitsForItsTrackers`); what the page says of it, tracker by tracker, with a
  record and without, and on a shared page (`CorrectedDatesPageTest.kt::correctsTheDatesOfAProductRelease`,
  `ProductReleasesPageTest.kt::givesTheDatesOfAProductRelease`).
- R37, R38, R39, R42: the order of the levels and their bound, and nothing new without a product (`SelectionTest.kt::theProductComesFirst`); the reach (`SelectionTest.kt::reachesTheProduct`,
  `ProfileTest.kt::checksTheLearningKeys`); an invented product of three trackers, one with 20 releases, one with 2 that reads
  them, and one that the others harm, which goes back to its own past, comes back when they no longer harm it, and is not
  checked under 15 releases (`SelectionTest.kt::goesBackToItsOwnPast`); the same on the pages, with the three sentences,
  the day kept from one replay to the next and what "Where this comes from" says (R42)
  (`SelectionPageTest.kt::saysWhoLearnsAlone`, `LearningBaseTest.kt::keepsSinceWhenATrackerLearnsAlone`); the past of a
  product of 20 trackers and 2,000 releases in time (`PastBudgetTest.kt::holdsThePastOfTwoThousandReleases`).
- R37, R48: a tracker without the part `releases` moves no date of the others, and says so, also once it is taken out
  (`SelectionPageTest.kt::aTrackerWithoutReleasesMovesNoDate`, `LearningBaseTest.kt::keepsWhoseReleasesTeachNothing`); the dates move once,
  when a history was read to its end (`SelectionTest.kt::waitsForAWholePast`, `SelectionPageTest.kt::theDatesMoveOnceTheHistoryIsRead`,
  `SelectionPageTest.kt::aTrackerThatArrivesWaitsForItsOwnPast`),
  or is refused (`HistoryReadingTest.kt::aRefusedHistoryIsNotAwaited`).
- R40: `SuggestionsPageTest.kt::suggestsTheLabelsOfEachTracker`.
- R42: the days of a work item name their tracker (`RemainingTimesTest.kt::namesTheTrackerThatTeaches`), the load and the
  suggested values have a part for each (`LoadTest.kt::joinsTheTrackersOfAPerson`,
  `SuggestionsPageTest.kt::suggestsTheLabelsOfEachTracker`).
- R41, R75: a person of three accounts on one line with the part of each tracker, their days once, a work item of two of them once,
  a tracker left out of the part "load" named and not counted
  (`LoadTest.kt::joinsTheTrackersOfAPerson`).
- R48: the defaults of each role (`ProductProfileTest.kt::readsThePartsOfEachTracker`), a part refused without the
  history (`ProductProfileTest.kt::refusesAPartWithoutHistory`), a delivery tracker left out of a page and the
  line that names it (`ProductPagesTest.kt::coversTheTrackersOfEachPart`), a blocker still named when its tracker is
  left out (`ProductPagesTest.kt::readsTheLinksOfTheTrackersThatTakePart`), what was kept of its links and its
  mentions then said no more (`CrossLinksTest.kt::readsTheMentions`), the list of a tracker that is left out, for who picks it: alone or with
  others, its export, its line, the share of the tracked requests beside it, its button, the trackers that "Refresh" and an edit return to, the links that lead there, and nothing of it on a shared view
  (`ProductPagesTest.kt::listsATrackerLeftOutForWhoPicksIt`), its chances (`machine-learning.md` R71), and the boxes of the
  settings page (`TrackerPagesTest.kt::ticksTheUsualBoxes`, `TrackerPagesTest.kt::changesATracker`). A request tracker put in
  "To do" is proved with R77.
- R76: the days given unless the profile says not, whatever the parts (`ProductProfileTest.kt::readsTheDatesOfEachTracker`), what is
  refused for the role and without the history (`ProductProfileTest.kt::refusesAHistoryOutOfPlace`), and what the boxes know
  (`ProductProfileTest.kt::saysWhetherATrackerIsReadWhole`); the project that a tracker needs, or not
  (`TrackerFileTest.kt::asksForAProjectWhereOneIsRead`); no day on the form, in the list nor in "To do", and none recorded
  (`RemainingTimesTest.kt::saysNothingWithoutTheDates`), nor the word on the closing, nor its chances (`NotBeforeTest.kt::saysNothingWithoutTheDates`); the load as it was (`LoadTest.kt::keepsTheLoadWithoutTheDates`).
- R77: the profile of a request tracker read whole, its conventions and its place (`ProductProfileTest.kt::readsARequestTrackerWhole`), and one out of
  the links (`ProductProfileTest.kt::followsARequestTrackerWithoutLinks`); a start with a GitLab project and a Redmine that is first in the file: the
  tokens, the names, every page, the addresses, "Links", and the one write there was, held back (`ProductLaunchTest.kt::followsARequestTracker`); a profile of
  1.4.0 whose requests are followed from the page of their tracker, HERMES started again, until the pages find them, with the link and the secrets of
  before (`ProductLaunchTest.kt::followsTheRequestsOfAFormerProfile`); which texts are compared (`SameWorkPagesTest.kt::comparesTheLatest`), each comparison with its bound (`SameWorkPagesTest.kt::leavesOutWhatItsBoundDoes`), and what the
  pages say until they are (`SameWorkPagesTest.kt::comparesAgainOnceATrackerIsRead`); a request that a section names by its address, one blocker with its
  state (`CrossLinksTest.kt::readsARequestAsOneWorkItem`), the row that HERMES writes for it (`DependenciesTest.kt::writesTheRowOfARequest`) and the page
  after it (`RequestLinksTest.kt::blocksBetweenAWorkItemAndARequest`); what is written there and what is not
  (`RequestLinksTest.kt::writesInTheRequest`, `RequestLinksTest.kt::linksTwoRequests`), the access and the dry run
  (`RequestLinksTest.kt::holdsBackWhatIsNotToBeWritten`), the pairs of "Links" (`RequestLinksTest.kt::knowsThePairsOfThePageLinks`), and a synchronisation that
  plans the same writes with the history and without (`RequestLinksTest.kt::changesNothingOfTheRun`).
- R43: the page of the work items, with equal numbers, a parent, a task, a link and a priority scale that one tracker
  only has (`ProductPagesTest.kt::listsTheItemsOfEveryTracker`), its filter and its export
  (`ProductPagesTest.kt::filtersByTracker`), one that only its filter brings (`ProductPagesTest.kt::listsATrackerLeftOutForWhoPicksIt`), its counts
  (`BacklogTest.kt::addsUpTheCounters`); the trackers that a
  refresh returns to (`ProductPagesTest.kt::returnsToTheTrackersShown`); "Categorise", with criteria that differ, one
  that a tracker lacks and a tracker without any (`ProductPagesTest.kt::categorisesOverTheTrackers`); "Releases", with
  the same titles in each tracker, an overlap that one only has, and a tracker that the page of the work items does not
  cover (`ProductPagesTest.kt::listsTheMilestonesOfEveryTracker`); "Themes", with trees of the same names, a tracker
  whose labels cannot be read and one without theme labels (`ProductPagesTest.kt::listsTheThemesOfEveryTracker`), and
  the subjects before them, one with a label of a tracker without theme labels
  (`ProductPagesTest.kt::listsTheSubjectsFirst`); the report of a theme that two trackers have, and of one that the
  other has (`ProductPagesTest.kt::reportsTheThemeOfItsTracker`); the releases of the weekly report
  (`ProductPagesTest.kt::leadsFromTheReportToItsTracker`); "To do", with the same numbers in every tracker, one whose
  profile does not say the workflow and one without open work item (`ProductPagesTest.kt::plansEachTracker`), and what
  its copies take (`ProductPagesTest.kt::copiesThePlansShown`); the weekly report, with a block for each tracker, one
  never read and one without workflow (`weekly-report.md` R11); the preview of a synchronisation
  (`ProductPagesTest.kt::previewsEveryTracker`); the runs of the history, the filter, and the limit over the trackers
  shown (`ProductPagesTest.kt::showsTheHistoryOfEveryTracker`).
- R62: the drafts of three trackers with the same numbers, their order, the filter, the panels, and the page of a draft
  whose text names no tracker (`ProductPagesTest.kt::listsTheDraftsOfEveryTracker`).
- R63: a draft created, saved, resynced, exported and deleted at the address of its tracker, the notices, the failed
  reads, the trackers shown, and the addresses that lead nowhere
  (`ProductPagesTest.kt::keepsTheDraftsOfItsTracker`); the right of each address
  (`ProductPagesTest.kt::refusesWhatTheRoleMayNotWrite`).
- R26: the waits (`WaitingTest.kt::ordersTheLongestWaitFirst`, `WaitingTest.kt::leavesOutWhatIsLifted`,
  `ProductPagesTest.kt::listsWhatWaitsForAnotherTracker`).
- R43, R44, R46: for the product releases, the table on "Product" and on "Releases", the row of a milestone, the
  distribution by release (`ProductReleasesPageTest.kt::listsTheReleasesOfTheProduct`,
  `ProductReleasesPageTest.kt::joinsTheReleasesInTheReport`).
- R44, R46: the probable end of a product release on "Product", on "Releases" and in the report
  (`ProductReleasesPageTest.kt::givesTheDatesOfAProductRelease`).
- R44: the place of the past releases (`ProductReleasesPageTest.kt::makesThePastReleases`); the page, its trackers, what
  it proposes and who it opens to (`ProductPagesTest.kt::showsTheProduct`, `ProductPagesTest.kt::passesOverAReleaseThatIsDone`,
  `ProductReleasesPageTest.kt::foldsTheFinishedReleases`,
  `SameWorkPagesTest.kt::proposesTheSameWork`, `PeoplePagesTest.kt::answersAProposal`,
  `PeoplePagesTest.kt::opensToTheAdministrator`, `ProductPagesTest.kt::hasNoProductPageWithOneTracker`, `ProductPagesTest.kt::opensTheProductToWhoReadsTheWorkItems`).
- R47: the lacks of the providers (`ProductPagesTest.kt::saysWhatAProviderLacks`).
- R14: in lot 1, an item without state, in the queues, in their inconsistencies, in the list and in the themes
  (`WorkQueuesTest.kt::takesAnItemWithoutStateForAReadyOne`, `BacklogPageTest.kt::missesNoStateWhereNoneMeansReady`,
  `ThemesTest.kt::asksForNoState`).
- R49: the tracker of the links, by the order and by the parts (`ProductProfileTest.kt::saysWhichTrackerTheLinksCover`);
  the release that the version of a request leads to (`ProductLaunchTest.kt::leadsToTheReleaseOfTheTrackerOfTheLinks`);
  a synchronisation when it is not the first of the profile, the links recorded for another one, and the dry run that
  holds what is written in the requests (`ProductPagesTest.kt::synchronisesTheLinksOfTheirTracker`); the links kept
  when the order changes (`ProductLaunchTest.kt::losesNothingFromOneToSeveralAndBack`).
- R50: what a start and a command of one project take and refuse (`ProductProfileTest.kt::saysWhatAStartRefuses`); a
  product of a GitLab project and a GitHub repository started, read and written to
  (`ProductLaunchTest.kt::startsWithAGitLabAndAGitHub`), protected, shared and in dry run
  (`ProductLaunchTest.kt::startsLockedSharedAndInDryRun`), restarted with a tracker or a part more
  (`ProductLaunchTest.kt::restartsWithATrackerMore`), and one tracker made several and back
  (`ProductLaunchTest.kt::losesNothingFromOneToSeveralAndBack`).
- R51: the reasons of each tracker (`FeaturesTest.kt::saysWhichTrackersGiveAFeature`), the panel that each name leads to
  (`ProductLaunchTest.kt::startsWithAGitLabAndAGitHub`), the missing tokens
  (`HomePageTest.kt::namesTheTrackersWithoutToken`, `ProductLaunchTest.kt::readsTheOtherTrackers`), the tips (`TipsTest.kt::readsTheQueuesOfEachTracker`,
  `TipsTest.kt::leadsToTheDryRunOfItsTracker`).
- R52: `AutoRefreshTest.kt::saysWhichTrackerItReads`, `ProductPagesTest.kt::saysWhichTrackerIsBeingRead`.
- R59: `ProfileFilesTest.kt::suiteProfileIsValid`.
- R45: the page, its order, its explanation, its waiting list and its inconsistencies
  (`ProductPagesTest.kt::ordersTheQueuesOverTheTrackers`), its settings and its short copy
  (`ProductPagesTest.kt::plansEachTracker`, `ProductPagesTest.kt::keepsTheSettingsOfItsTracker`,
  `ProductPagesTest.kt::copiesThePlansShown`), the counts of the home page (`TodayTest.kt::severalTrackersAreAddedUp`),
  the page of one tracker as it was (`ToDoPageTest.kt::keepsThePageOfOneTracker`), a blocker and a circle over two
  trackers (`CommonScaleTest.kt::waitsForAnotherTracker`, `ProductPagesTest.kt::plansWithTheLinksOfOtherProjects`), a
  tie (`CommonScaleTest.kt::keepsTheOrderOfTheTrackers`), the limits, the initiatives and their weights
  (`CommonScaleTest.kt::sharesTheListBetweenTheInitiativesOfEachTracker`), an initiative on a subject
  (`ProductGroupsTest.kt::tellsTheSubjectsOfAWorkItem`, `CommonScaleTest.kt::coversASubjectInEveryTracker`), its form,
  its explanation and the way back to one tracker (`ProductPagesTest.kt::takesASubjectInAnInitiative`), the list of
  the initiatives saved before the subjects, byte for byte
  (`ProductPagesTest.kt::keepsTheListOfTheInitiativesSavedBefore`); on 500 products drawn at random, every open work
  item of each tracker is in the list once, a line of "After unblocking" stands under all that it waits for, a line of
  any other queue under what it waits for in that queue but behind a circle, and one tracker alone has the plan that
  it has without the others (`CommonScaleTest.kt::holdsEveryWorkItemOnce`).
- R46: one report with the parts, the lists, the queues, the criteria, the waits, the releases, the filter on one
  tracker, a tracker never read and one read long before the others (`ProductPagesTest.kt::reportsTheProduct`, `ProductPagesTest.kt::reportsWhatWaits`); on
  products drawn at random, each total is the sum of its parts, the medians are those of all the work items, and the
  filter on one tracker gives its own report (`ProductPagesTest.kt::addsUpTheReport`); with one tracker the page is
  unchanged, byte for byte (`ReportPageTest.kt::keepsThePageOfOneTracker`); a tracker that does not know its entry days
  yet, counted in no total of them (`ProductPagesTest.kt::countsNoTrackerThatDoesNotKnowYet`).
- Performance: the past of a product of 20 trackers (`PastBudgetTest.kt::holdsThePastOfTwoThousandReleases`). The pages of
  10 trackers and 50,000 work items have no test.

Acceptance, by the owner:

- **A1.** The suite profile is opened on the three repositories, read-only. The page "Product" gives the same open
  issues, epics and blockers as the Gantt of wip on the same day, and scenario S13 is replayed. Done on 2026-12-28, with
  HERMES behind a local program that passes on the reads of these three repositories and nothing else: 34 open issues on
  GitHub, in the Gantt and in HERMES (wip 4, hermes 24, Kairos 6), and the 14 open blockers of the Gantt all found in HERMES, the
  three that cross two repositories on the page "Product". This does not show that the two sets are equal: the comparison was on 46
  pairs, mentions included. The two epics have their open sub-issues under them, those of the other
  repositories included, and "Themes" gives the progress of each step by repository. The first reading took 31 requests
  and less than 10 seconds.
- **A2.** On the texts of the public projects used for the measures, kept out of the repository, the proposals of R21
  are read one by one, and at least 90 % are the same work, with the same title and with another one. Done on 2026-12-29,
  on public projects that chose none of the thresholds: 79 of 82 with the same title (96 %) and 75 of 83 with another
  (90 %), 154 of 165 in all. One of the three products, where robots write in each repository, is at 29 of 36. Of 26 pairs
  of the same work that people had linked by hand, HERMES finds 14.
- **A3.** On public products that chose none of the constants, steering the product costs no precision that can be seen: the dates of R33
  are not surely further from the real ones than those of the main tracker alone or of one pot, and the dates of a tracker
  are not surely further with the past of the product (R37) than with its own alone, but where R39 takes it back. Done on
  2026-12-30, by the code of HERMES, on 8 products of 22 repositories, the rules written before the data was read:
  - **The end of a shared release**: 79 delivered ones, in 5 products, 68 of them in one. The main tracker alone is 19 %
    further from the real end [8; 34], one pot 12 % [7; 17]. The two products with 5 or more, each weighing the same, say 47 %
    [11; 216] and 19 % [7; 72]. The cautious date of the trials held 42 times out of 100, against 35 and 33.
  - **The past of the product**: 179 releases of 18 trackers. With it, the error is the same: 0 % [-8; +9], each tracker
    weighing the same. None of the 4 trackers with 15 releases to compare is surely harmed, nor surely helped.
  - **The corrected dates of a product release** (R35), judged in the middle of its life: the cautious one held for 69 of the
    79, where that of the trials held for 26.
  - The figures of decision 0019 were to be found again within 3 points. They cannot be: neither the names nor the
    history of its three families were kept, and the correction of the dates has changed since. On these other products,
    the main tracker alone costs as much as there (+20 %), one pot far less (+99 % there), and the cautious date of the trials
    holds less often (62 times out of 100 there).

### Out of scope / deferred

- **Creating the same label, milestone or work item in several trackers at once**: HERMES groups, it does not copy.
- **Synchronising the content of two work items** that are the same work: each team keeps its own.
- **The effect of a blocker of another tracker inside the draws** (R33): to measure once 50 such blocked items have a
  recorded history; R36 says the risk until then.
- **A calendar of working days by tracker or by person**: the product has one, that of `forecast.md` R15.
- **A suggested assignee**: excluded by decision 0013 and `machine-learning.md` R34.
- **The links of a request tracker read whole** (#461): its relations, "Links" from what is read, the pairs already linked and the writes come
  with the next pull request of the issue. Until then two work items of the two trackers may be proposed as the same work though a link is recorded.
- **Two request trackers** (R50): one is taken for now.
- **The Jira connector, and Redmine as a delivery tracker**: a spec of their own, after the three lots; the table of
  § Business rules says what they will give.
- **Trackers of the product in the exchange with Kairos** (#200): the contract names a work item by its address, which
  is enough.

## 2. Technical solution

### Design

- `core/src/commonMain/kotlin/com/skohscripts/hermes/core/product/`, pure:
  - `Product.kt`: `parseProduct(text)` reads both forms of a profile as `Product(name, trackers, requestTrackers)`: each
    of its delivery `trackers` is a whole `Profile`, the shared conventions with its context over them, key by key (R5),
    so that what works for a profile works for a tracker of a product; its `deliveryTracker` holds the name and the
    access. `Product.served()` is what a start may serve (R50), `Product.single()` the profile
    of a product of one tracker, for a command of one project, and `linked()` the place of the tracker of the page
    "Links" (R49). `ItemRef(tracker, number)` is a work item as
    the pages name it, the name of its tracker `null` in a product of one: it is for what a person reads and sends, and
    nothing is stored under it, as a name may change. `TrackerId(apiUrl, project)` comes with the engines that read
    several trackers;
  - `CommonScale.kt` (R13 to R15, R45): `onCommonScale` puts what "To do" plans of each tracker (`PlanSource`) on one
    scale: the rank of its priorities, and its blockers of the other trackers of the list as blockers like its own. The
    queue of a work item needs no translation: the planner reads each with the rules of its tracker. A `planKey` stands
    for a work item in a plan of several trackers, and `placeOf` and `numberOf` read it;
  - `CommonCriteria.kt` (R16): `criterionShares` counts the active work items of the trackers by the values of each
    criterion; `compared` is what two names are compared by; `weightTotals` settles what of the weights adds up (R17);
  - `CrossLinks.kt` (R18 to R20): `itemLinks` makes what a refresh keeps; `crossLinks` makes, from the caches of all
    the trackers, the `TrackerLinks` of each: the blockers, what each work item blocks elsewhere, the parents, the
    mentions, and the reader of its texts (`FarReader`), which a `SectionFormat` holds. `References` tells in a text
    what names another project, and `FarItem` is a work item of one: its name in the product, its address, its title,
    its status. `linkPlaces` says where what a person confirmed can be written (R24);
  - `SameWork.kt`: `alike` finds the pairs, `sameWork` makes the proposals from them and from the answers
    (`AnsweredPair`), `closest` gives those of R22; `learning/Resemblance.kt` compares two texts;
  - `Groups.kt` (R27, R65): `subjectsOf` makes the subjects from what each tracker gives (`SubjectSource`: its cached
    work items, its theme labels and what a person said of its labels), `subjectsBorne` tells the subjects that a work
    item takes part in for an initiative, and `afterRename` what a person said once labels are renamed;
  - `People.kt` (R32, R74, R75): `People` makes the people from the answers (`AnsweredAccounts`), says whether two may be
    joined, gives the proposals from the displayed names, and writes the people of a report; `displayedNames` is what the
    connectors keep of an answer;
  - `ProductReleases.kt` (R29 to R31, R69): `versionNumber` reads that of a title; `releaseProposals` and
    `sharedMilestones` make the groups from the `TrackerRelease` of each tracker; `ReleaseCounter` counts a
    `ProductRelease` over the `ReleaseSource` of each tracker: its cached work items, its milestones, its rules, its
    parents and what it could not read; `releaseGrowth` measures the scope growth;
  - `ProductForecast.kt`: `productForecast` puts the trials of the trackers side by side (R33), `releaseEnds` makes what they
    draw from out of a `ReleaseCount`, or says who has no date (R34), and `unheld` finds the blockers planned later (R36);
  - `ProductLearning.kt` (R35): `pastRelease` replays a delivered product release, by the rule of `delivered`
    (`learning/PastReleases.kt`), `productCorrection` says what corrects one, `standings` and `standing` where it stands
    in each tracker and over them, and `partDates` the corrected dates of a tracker, before which it never ends.
- `HeldTracker.kt`: `behindAccess(settings, tracker)` puts a tracker whose access is "read" behind a lock that refuses
  every write (R7), in front of the lock of the dry run, and that does not declare "writes" nor "description writes" any
  more: the pages ask `DeliveryTracker.writes`, whether HERMES may write to the tracker, for each form. The application
  builds its connector so, and WALL-E, which writes by itself, does not start on such a tracker unless it simulates
  (`ci-robot.md` R6).
- `DeliveryTracker.kt` stays the interface of **one** tracker. `ProductReader.kt` in `app` holds one connector by
  tracker (`Reached`), each behind the lock of its access (R7), the write lock and the dry run, in this order. `reach`
  builds them, each with its token, its dry run and its `Record`; `refreshProduct` reads them, and `HistoryReading`
  their histories (`storage.md` R30).
- `BacklogPage.kt` in `app` has a `BacklogModel` for each tracker shown, `CategorisationPage.kt` a `Triage`,
  `MilestonesPage.kt` a `TrackerReleases`, `ThemesPage.kt` a `Themes` and `ToDoPage.kt` a `ToDoModel`; a row of a list
  holds that of its tracker. `Product.without(part)` names what a page leaves out. `Theme.kt` holds what these pages
  share: the lines under the title, what is left out, and the filter "Tracker". `ReleaseNotesPage.kt` serves a draft
  once for all the trackers, whose `Reached` it finds by the number of the draft (R63).
- `BacklogEdit.kt`, `CategorisationPage.kt`, `MilestonesPage.kt`, `ThemesPage.kt` and `ToDoPage.kt` in `app` serve their
  forms once for each `Reached`, which gives them all that a tracker decides, its address among them (`Reached.at`);
  `bulkEdit` makes one plan by tracker. `dryRunPages` finds the trackers that held the last operation by the `Operation`
  they share.
- `SyncPage.kt` in `app`: `plan` gives a `Whole` for each tracker, for a synchronisation and for its preview: what the
  links read for it, its dependency run, and what both would write. `everything` decides on all of them, with
  `DryRun.hold` and the total of the writes, before it sends the first. `writtenTo` and `held` (`DryRun.kt`) give the
  trackers that HERMES may write to and those that the mode holds: the cards, the header, the line of a start and the
  count of R4 rest on them. `List<Journal>.record` (`HistoryPage.kt`) opens a run in the journal of each tracker, all of
  one start.
- `Record.kt` in `app`: `Record.of(profile)` gives the record of another tracker in the same base. What the records
  share (the base, the turn of the writes, the copies, the restore) is in one place, `SharedBase`.
- The engines that work inside a tracker (blocked-by section, propagation, native mirror, guards, reminders of WALL-E)
  keep their numbers and run once by tracker. They receive the blockers of other trackers as `FarItem`, each with its
  status, as they receive the requests today (`dependencies.md` R26).
- `SameWorkPages.kt` in `app` holds `SameWorks`, which compares the texts and keeps the pairs in memory, as `Insights` keeps
  its insights, and serves the table, the answers and the page of R22. `linksOf` (`ProductLinks.kt`) adds the answers to the
  links that a refresh read, but for the dependency run.
- `ProductReleasesPage.kt` in `app` reads the sources of the releases from the store (`releaseBook`), records what they
  count (`recordReleases`, which `refreshProduct` calls), and serves the page of R67, the forms of R68 and the table and
  the proposals that `ProductPage.kt` and `MilestonesPage.kt` show. `ReleasePages.kt` draws its burn-up (`burnup`), as
  that of a release of one tracker.
- `ProductDates.kt` in `app` measures each tracker once for all the releases of a page and gives each its dates
  (`DatedRelease`), with the sentences, the figures and the cell that show them. The panels of the page of a release read
  both kinds through `Questioned` (`ReleaseQuestions.kt`). `Record.kt` replays the product releases after the projects,
  one whose content did not change being kept, and again when a person makes or changes one.
- `PeoplePages.kt` in `app` keeps the displayed names that a refresh read (`keepNames`), gives the answers of the trackers of
  the profile (`answersOnPeople`), and serves the proposals and the answers that `ProductPage.kt` shows.
- `ProductLinks.kt` in `app` keeps what a refresh read of the links (`keepLinks`), says whether it read them
  (`linksRead`), gives the pages those of the product (`linksOf`), writes a work item of another project (`far`), and
  gives the entry days (`storage.md` R19) and the learning base (`machine-learning.md` R5) what reads them in a section
  (`farReader`), through `Reached.tracking` and `Record`.
- The engines that read several trackers (forecast, report, themes, panels) take `ItemRef`. The compiler shows each
  place: `ItemRef` has no conversion from or to a number. The planner of the queues keeps its numbers, and takes a
  `planKey` in their place (§ Decisions and pitfalls); `OneList` of `ToDoPage.kt` is the only one that makes a list of
  several trackers, and gives back the tracker and the number of a line.
- `providers/`: a connector of GitHub Issues, specified with #46. Each connector adds to its capabilities "closing
  reason" and "moved items"; one that has "links" gives those with other projects, and the parents there
  (`providers.md` R50).

### Data model and migrations

The cache, the settings, the backups, the links and the learning base are already kept by tracker and project
(`storage.md` R6, R9 and R17, `machine-learning.md` R5): no row changes its key. The migrations of the database add:

| Table | Holds |
|---|---|
| `item_link` | what the last refresh read of the links with other projects: the work item, the kind (parent, blocked by, blocks, mention), the web address of the other end, its title and its state (`storage.md` R34) |
| `proposal_answer` | what a person answered of two work items: the tracker, the project and the number of each, the answer and the day (R23; `storage.md`, version 14) |
| `product_subject_label` | what a person said of a label: its tracker, its project, the label, and the name of the subject that it is in, empty when it is not in the subject of its own name (R27, R65; `storage.md`, version 12) |
| `product_release`, `product_release_part` | the product releases, set aside or not, and their milestones and parents by tracker (R29, R68; `storage.md`, version 13) |
| `product_release_day`, `product_release_item` | what each one counted on a day, and the day each work item was first seen in it (R69) |
| `person_answer` | what the administrator said of two accounts: the address and the username of each, whether they are one person, and the day (R74; `storage.md`, version 15) |

What belongs to the product is kept under the `name` of the profile: how long its synchronisations last (R8) is the
setting `sync.durations` of the project of that name, whose address is empty. The learning base gains nothing: the
product of a project is read from the profile at each training.

### Interfaces

The profile, in place of `deliveryTracker` and `requestTracker`:

```json
{
  "name": "example-product",
  "product": {
    "trackers": [
      {"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4",
       "project": "example-group/app", "role": "delivery", "access": "write"},
      {"name": "site", "provider": "github", "apiUrl": "https://api.github.com",
       "project": "example-org/site", "role": "delivery",
       "context": {"dependencies": {"priorityScale": ["high", "low"]}, "priorityRanks": {"low": 3},
                   "notDelivered": ["duplicate"], "weightUnit": "none"}},
      {"name": "requests", "provider": "redmine", "apiUrl": "https://requests.example.org",
       "project": "example", "role": "requests"}
    ]
  }
}
```

| Key of a tracker | Meaning | Default | Bounds |
|---|---|---|---|
| `name` | the short name (R3) | required | 1 to 16 of `a-z`, `0-9`, `-`; unique |
| `provider` | the connector | required | `gitlab`, `github`, `redmine`; `jira` with its connector |
| `apiUrl`, `project` | the address and the project | required, but for the project of a tracker of role `requests` without `history` (R76) | the pair is unique |
| `refreshAfterHours` | the age, in hours, from which HERMES refreshes this tracker by itself (`storage.md` R28); a tracker read whole only | 24 | a whole number, 0 or more; 0 for never |
| `role` | `delivery` or `requests` | `delivery` | one `delivery` at least |
| `access` | `read` or `write` (R7) | `read` | |
| `parts` | the parts of the steering it takes part in (R48) | all for `delivery`, `links` for `requests` | one at least, among the table below; `links` alone for a tracker that is not read whole |
| `history` | whether HERMES reads all its work items, with their past (R76, R77); a tracker of role `requests` only | `false` | `true` or `false` |
| `dates` | whether the pages say when each of its work items will probably end (R76) | `true` for a tracker read whole | `true` or `false`; `true` only for a tracker read whole |
| `context` | what differs from the shared conventions (R5) | nothing | the keys below |

| Part | What it covers |
|---|---|
| `backlog` | the work items, their categorisation, their themes and the health of the backlog |
| `queues` | "To do" and the order of the work |
| `releases` | the milestones, their readiness, the pace, the forecasts and the release notes |
| `report` | the weekly report |
| `load` | the load by person (`machine-learning.md` R33) |
| `links` | the links between requests and work items, and between two trackers (R18 to R24) |

A `context` may hold `dependencies`, `workQueues` and `categorisation.criteria` as they are at the top of the profile,
and `priorityRanks` (R15), `equivalents` (R16), `notDelivered` (R12) and `weightUnit` (`points`, `hours` or `none`,
R17). It may not hold `forecast`, `learning`, `priorities`, `weeklyReport` or the rest of `categorisation`: these belong
to the product, and such a key is refused: "product.trackers[1].context.forecast: a tracker may not change this key".

What `priorityRanks` is refused for, with the place that all these sentences start with,
"product.trackers[1].context.priorityRanks":

- "…: expected an object";
- "….urgent: not a priority of dependencies.priorityScale", the scale of the tracker once its `context` is taken;
- "….low: expected a whole number of 1 or more";
- "…: medium (2) may not rank before high (4), which is above it in the scale".

What `equivalents` is refused for, with the place "product.trackers[1].context.equivalents":

- "…: expected an object";
- "….Area: not a criterion of categorisation.criteria", the criteria of the tracker once its `context` is taken;
- "….Type: expected an object";
- "….Type.feature: expected a text".

`weightUnit` is refused with "product.trackers[1].context.weightUnit: must be one of: points, hours, none".

The `context` of a tracker of role "requests" holds the other keys of `requestTracker` (`providers.md` R24):
`followedFields`, `solvableStatuses`, `versionLabelPrefix`, `relatedLinks` and `steeringSection`. The last one writes in
the requests, so it is refused unless the `access` of the tracker is "write" (R7):
"product.trackers[2].context.steeringSection: needs the access write".

The profile is checked as one of a single tracker is (`skeleton.md` R6), every problem listed. What is wrong in the
shared conventions is said once; what is wrong with a tracker names it,
`product.trackers[1].context.dependencies.headings: …`. Two trackers of the same name are refused, "product: two
trackers share the name <name>", and so is a product without a delivery tracker, "product: one tracker at least has the
role delivery".

Routes: `GET /product`; `POST /product/same-work`, with the fields `item`, once for each work item, `answer`, "confirm",
"refuse", "back", or the place that the button of an answer names, "tracker" or "description" (R24), `as`, "same",
"moved", "moved-back", "related", "blocks" or "blocked", what the first is for the second (R23, R70), then the place shown,
"blocks tracker", when it is not HERMES only (R24), `place`, "<item> <item> tracker", for each pair of a group that the
page says is written (R24), `by`, "hand" for what HERMES did not propose (R72), and `from`, "similar", with the query of the search of similar work in `back`, which it then goes back to
(`machine-learning.md` R30); `GET /product/closest`, with `item`
(R22) and `with` (R72);
`GET /product/subjects/<name>`, with `tracker=<name>` for the filter; `POST /product/subjects/<name>` with the fields
`label`, "<name of the tracker> <label>", and `in`, "yes" or "no" (R65); `POST /product/people`, with the field `account`
twice, "<name of the tracker> <username>", and `answer`, "same", "apart" or "back" (R74); `GET /product/releases/<id>`, with `from=insights` and
`fill-dueDate` when an insight opens it; `POST /product/releases` and `/product/releases/<id>`, with the
fields `name`, `dueDate`, `part` for each part ticked and `parents`; the first takes the answer to a proposal too, with
its `part`s and `answer`, "together" or "apart", and the past releases, with `answer`, "past", and `past` for each one
ticked; `POST /product/releases/<id>/aside`, with `aside`, "yes" or "no" (R68); `POST /product/releases/<id>/dates`, with `move`, a
milestone or `hand`, once for each date ticked, and its day in `due-` and that value, percent-encoded, which asks for the right `project.manage` (R68).
The address of a work item takes the name of its tracker,
`/work-items/<name>/<number>/edit` and `/categorisation/<name>/<number>`, and that of a milestone too,
`/milestones/<name>/<id>`, as does the address of a creation, `/milestones/<name>`, and those of a theme,
`/themes/<name>/<theme>`, `/themes/<name>`, `/themes/<name>/rename` and `/themes/<name>/delete`, that of the switch of
the dry run, `/sync/dry-run/<name>`, those of the settings of "To do", `/to-do/limit/<name>` and
`/to-do/initiatives/<name>`, and those of a draft, `/release-notes/<name>/<id>` and under, and of its creation,
`/release-notes/<name>/new`; the current ones stay for a product of one tracker. Every page takes `tracker=<name>`,
repeated for several.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R5 | `core/product/Product.kt`, `core/profile/Profile.kt`, `profiles/profile.schema.json`, `app/BacklogEdit.kt`, `app/CategorisationPage.kt`, `app/MilestonesPage.kt`, `app/ThemesPage.kt`, `app/ToDoPage.kt`, `app/DryRun.kt`, `app/SyncPage.kt` | `ProductProfileTest.kt`, `ProfileTest.kt`, `ItemRefTest.kt`, `ProductPagesTest.kt` |
| R6 to R10 | `app/ProductReader.kt`, `app/RefreshRoute.kt`, `app/SyncPage.kt`, `app/DryRun.kt`, `app/SettingsPage.kt` (`secretsOf`), `core/HeldTracker.kt`, `app/Main.kt`, `wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt` | `ProductAccessTest.kt`, `GitHubPagesTest.kt`, `ProductRefreshTest.kt`, `TokenTest.kt`, `ProductPagesTest.kt` |
| R10 | `app/ProductReader.kt` (`oldReadings`), `app/Theme.kt` (`oldReadingsLine`), `app/BacklogPage.kt`, `app/CategorisationPage.kt`, `app/ThemesPage.kt`, `app/ToDoView.kt`, `app/InsightsPage.kt` | `ProductPagesTest.kt` |
| R11, R12 | `core/product/CrossLinks.kt` (`movedAway`), `app/ProductLinks.kt` (`movedFrom`), `app/Store.kt` (`readProject`), `core/backlog/EntryDays.kt`, `core/forecast/Readiness.kt`, `core/themes/Themes.kt`, `core/report/WeeklyReport.kt`, the connectors | `ProductItemsTest.kt`, `ProductRefreshTest.kt`, `ProductPagesTest.kt` |
| R13 to R15, R45 | `core/product/CommonScale.kt`, `core/product/Product.kt` (`priorityRanks`), `core/queues/Initiatives.kt` (`PlanSource`), `core/queues/WorkQueues.kt` (`Ordering`), `app/ToDoPage.kt` (`OneList`), `app/ToDoView.kt`, `app/Today.kt` | `CommonScaleTest.kt`, `ProductProfileTest.kt`, `ProductPagesTest.kt`, `TodayTest.kt` |
| R16, R17 | `core/product/CommonCriteria.kt`, `core/product/Product.kt`, `core/categorisation/Categorisation.kt` | `CommonCriteriaTest.kt`, `ProductProfileTest.kt`, `CategorisationTest.kt` |
| R46 | `app/ReportPage.kt`, `core/report/WeeklyReport.kt`, `app/ProductPage.kt` | `ProductPagesTest.kt`, `ReportPageTest.kt` |
| R18 to R20 | `core/product/CrossLinks.kt`, `core/dependencies/Section.kt`, `core/dependencies/Run.kt`, `core/dependencies/Panels.kt`, `core/queues/WorkQueues.kt`, `core/backlog/Hierarchy.kt`, `core/forecast/VersionDashboard.kt`, `core/themes/Themes.kt`, `core/insights/Insight.kt`, `core/backlog/EntryDays.kt`, `core/learning/Record.kt`, `app/ProductLinks.kt`, `app/ProductReader.kt`, `app/Record.kt`, `app/Store.kt`, `app/Insights.kt`, the current pages, the connectors | `CrossLinksTest.kt`, `DependencyRunTest.kt`, `EntryDaysTest.kt`, `RecordRulesTest.kt`, `InsightsTest.kt`, `ProductPagesTest.kt`, `ProductRefreshTest.kt`, `InsightsPageTest.kt` |
| R24, R72 | `core/product/CrossLinks.kt` (`linkPlaces`), `app/ConfirmedLinks.kt`, `app/SameWorkPages.kt`, `app/ProductLinks.kt`, the connectors | `CrossLinksTest.kt`, `ConfirmedLinksTest.kt`, `RequestLinksTest.kt`, `TrackerContractTest.kt` |
| R73 | `core/dependencies/Section.kt` (`withBlockerLine`, `withRelatedLine`), `app/ConfirmedLinks.kt` | `DependenciesTest.kt`, `ConfirmedLinksTest.kt`, `RequestLinksTest.kt` |
| R21 to R23, R70, R71 | `core/product/SameWork.kt`, `core/learning/Resemblance.kt`, `app/SameWorkPages.kt`, `app/ProductLinks.kt`, `app/ProductPage.kt`, `app/BacklogEdit.kt`, `app/Insights.kt`, `storage/LocalStore.kt`, `Proposal.sq`, `13.sqm` | `SameWorkTest.kt`, `ResemblanceTest.kt`, `SameWorkPagesTest.kt`, `InsightKindsTest.kt`, `StorageTest.kt`, `MigrationTest.kt` |
| R25 | `core/product/CrossLinks.kt`, `app/BacklogPage.kt`, `app/ToDoView.kt` | `SameWorkPagesTest.kt` |
| R27, R64, R65 | `core/product/Groups.kt`, `core/themes/Themes.kt` (`subjectReport`), `app/SubjectPage.kt`, `app/ThemesPage.kt`, `app/SharePages.kt` (`sharedOpens`), `storage/LocalStore.kt`, `Subject.sq`, `11.sqm` | `ProductGroupsTest.kt`, `ThemesTest.kt`, `ProductPagesTest.kt`, `InsightsPageTest.kt`, `StorageTest.kt`, `MigrationTest.kt` |
| R28 | `core/learning/Resemblance.kt`, `app/SubjectPage.kt` | `SameWorkPagesTest.kt` |
| R32, R74, R75 | `core/product/People.kt`, `app/PeoplePages.kt`, `app/ProductPage.kt`, `app/ReportPage.kt`, `app/RoleGate.kt`, `app/ProductReader.kt`, the connectors, `storage/LocalStore.kt`, `Person.sq`, `14.sqm` | `PeopleTest.kt`, `PeoplePagesTest.kt`, `GitLabTrackerTest.kt`, `GitHubTrackerTest.kt`, `StorageTest.kt`, `MigrationTest.kt` |
| R29 to R31, R67 to R69 | `core/product/ProductReleases.kt`, `app/ProductReleasesPage.kt`, `app/ProductPage.kt`, `app/MilestonesPage.kt`, `app/ReportPage.kt`, `app/ProductReader.kt` (`refreshProduct`), `app/ReleasePages.kt` (`burnup`), `app/SharePages.kt` (`sharedOpens`), `storage/LocalStore.kt`, `ProductRelease.sq`, `12.sqm` | `ProductReleasesTest.kt`, `ProductReleasesPageTest.kt`, `ReleasePageTest.kt`, `StorageTest.kt`, `MigrationTest.kt` |
| R33, R34, R36 | `core/product/ProductForecast.kt`, `app/ProductDates.kt` | `ProductForecastTest.kt`, `ProductReleasesPageTest.kt` |
| R35, R42 | `core/product/ProductLearning.kt`, `core/learning/PastReleases.kt`, `app/ProductDates.kt`, `app/OriginPanel.kt`, `app/Record.kt` | `ProductLearningTest.kt`, `CorrectedDatesPageTest.kt`, `ProductReleasesPageTest.kt` |
| R37 to R39 | `core/learning/CorrectedDates.kt`, `core/learning/Selection.kt`, `app/Record.kt`, `app/HistoryReading.kt`, `app/TrainingPage.kt`, `app/OriginPanel.kt`, `storage/LearningStore.kt` | `HistoryReadingTest.kt`, `SelectionTest.kt`, `SelectionPageTest.kt`, `CorrectedDatesPageTest.kt`, `LearningBaseTest.kt`, `PastBudgetTest.kt` |
| R40 | `app/SuggestionsPage.kt`, `app/Record.kt` | `SuggestionsPageTest.kt` |
| R41 | `app/LoadPage.kt`, `core/learning/Load.kt`, `core/product/People.kt` | `LoadTest.kt` |
| R42 (the days of a work item) | `app/RemainingTimes.kt` | `RemainingTimesTest.kt` |
| R43 | `app/BacklogPage.kt`, `app/CategorisationPage.kt`, `app/MilestonesPage.kt`, `app/ThemesPage.kt`, `app/ToDoPage.kt`, `app/ToDoView.kt`, `app/ReportPage.kt`, `app/SyncPage.kt`, `app/HistoryPage.kt`, `app/Theme.kt`, `app/TeamFlowPanel.kt`, `app/DependencyPanels.kt`, `app/ReleasePages.kt`, `app/Insights.kt`, `app/InsightsPage.kt`, `core/backlog/Backlog.kt`, `core/categorisation/Categorisation.kt`, the other current pages | `ProductPagesTest.kt`, `BacklogTest.kt`, `InsightsPageTest.kt` |
| R26, R44 to R47 | `core/product/Waiting.kt`, `app/ProductPage.kt` and the current pages | `WaitingTest.kt`, `ProductPagesTest.kt` |
| R62, R63 | `app/ReleaseNotesPage.kt` | `ProductPagesTest.kt` |
| R14 (lot 1), R59 | `core/profile/Profile.kt` (`asksForState`), `core/queues/WorkQueues.kt`, `core/queues/PlanItems.kt`, `core/themes/Themes.kt`, `app/BacklogPage.kt`, `profiles/suite.json` | `WorkQueuesTest.kt`, `ThemesTest.kt`, `BacklogPageTest.kt`, `ProfileFilesTest.kt` |
| R49, R50 | `core/product/Product.kt` (`linked`, `served`, `single`), `app/Main.kt`, `app/ProductReader.kt`, `app/SyncPage.kt`, `app/DryRun.kt` | `ProductProfileTest.kt`, `ProductPagesTest.kt`, `ProductLaunchTest.kt` |
| R51, R52 | `app/Features.kt` (`Here`), `app/FeaturesPage.kt`, `app/Tips.kt`, `app/AutoRefresh.kt`, `app/RoleGate.kt`, `app/ToDoPage.kt`, `app/BacklogPage.kt` | `FeaturesTest.kt`, `HomePageTest.kt`, `TipsTest.kt`, `AutoRefreshTest.kt`, `ProductPagesTest.kt` |
| R48 | `core/product/Product.kt`, `core/profile/Profile.kt` (`Part`), `profiles/profile.schema.json`, the current pages, `app/BacklogPage.kt` (`aside`), `app/Theme.kt` (`trackerFilter`), `app/RefreshRoute.kt`, `storage/LocalStore.kt` (`openWorkItems`), `app/SettingsPage.kt` | `ProductProfileTest.kt`, `ProductPagesTest.kt`, `SettingsPageTest.kt` |
| R77 | `core/product/Product.kt` (`followed`, `read`), `core/product/CrossLinks.kt` (`placeOf`, `crossLinks`), `app/ProductReader.kt` (`reach`), `app/ProductLinks.kt` (`recordedPairs`), `app/DryRun.kt` (`requestDryRun`), `app/Main.kt`, `app/ProductPage.kt`, `app/SameWorkPages.kt` (`latest`), `app/SimilarWorkPage.kt`, `app/PagedReading.kt` | `ProductProfileTest.kt`, `ProductLaunchTest.kt`, `SameWorkPagesTest.kt`, `CrossLinksTest.kt`, `DependenciesTest.kt`, `RequestLinksTest.kt` |
| R76 | `core/product/Product.kt` (`trackerBoxes`), `core/profile/Profile.kt`, `profiles/profile.schema.json`, `app/RemainingTimes.kt` (`times`), `app/LoadPage.kt` | `ProductProfileTest.kt`, `ProfileFilesTest.kt`, `RemainingTimesTest.kt`, `NotBeforeTest.kt`, `LoadTest.kt` |

### Decisions and pitfalls

- **The moves are a setting of the project, not links** (2026-12-28, R11): a new kind of link would make an older
  HERMES, which reads each kind by name, fail on the file. No migration either way.
- **A destination counts when its address is in the product** (2026-12-28, R11), its tracker read or not: waiting for
  it would count the item twice while it fails. An open work item is never dropped, whatever the tracker says.
- **By tracker, then the last to finish** (2026-12-26). One pot held its P85 20 times in 100: it lets the fast tracker
  finish the work of the slow one. Corrected by the past it holds 87 times in 100, against 77 by tracker, with 11 % more
  error [-2; +27], a gap that stays uncertain; but it cannot say which tracker ends last. Drawing the same weeks for all
  costs nothing and keeps the slow weeks common to a product (holidays, incidents); measured, it changes the error by
  1 % only.
- **A bounded total rather than a weight by example** (2026-12-26, amends 0018). At 0.5 by example, 5,000 examples of
  others drown 100 of its own, and at 300 the figure jumps when they are dropped. Bounded at 30, the others matter for
  a young tracker and fade by themselves.
- **The replay decides by tracker** (2026-12-26). On average the product costs nothing. For the type of a work item, one
  tracker of 13, with 30 examples of its own, fell from 65 to 35 right in 100 with those of the others, and an average
  hides it.
- **Names before texts for the labels** (2026-12-26). The texts put the right label first 16 to 72 times in 100: enough
  to order a list, far too little to choose.
- **30 days** (2026-12-26): over 30 days they are chores that come back. The thresholds are not a setting: a person who
  refuses is heard at once.
- **0.75, and 0.55 with the same title** (2026-12-29, #258, R21) replace the 0.55 of decision 0019, whose closeness used
  pairs of words and stems, which decision 0017 set aside since: the scale is another. Rejected: a stemmer for this
  comparison alone, which would give HERMES two closenesses.
- **What the first rule got wrong** (2026-12-29, #258, A2): the same title whatever the texts, or 0.65, chosen on three
  public products, was right 93 times in 104 and 54 in 62 on four others. Two teams give one title to two lists of things
  to do, such as the findings of an audit in each application; and two defects of one feature are described alike. The
  rule in place was then set on these seven, and judged once on three products that nobody had read. It is just above
  90 % without the same title, and under it where robots write. What a robot opened is compared like the rest (owner,
  2026-12-29): a wrong proposal is refused once, and it changes no figure; it may take one of the 20 lines shown (R44), and
  the insight K3 may name it (`insights.md`). Rejected: tuning again on the products of the judgement.
- **A line that many work items bear is not compared** (2026-12-29, #258, R21): the forms of the issues made wrong pairs.
- **An answer is about two work items, whatever the group** (2026-12-29, #258, R23): a third one that comes later is
  proposed with those already confirmed, and one refused pair does not lose the others. Rejected: an answer about the
  group, which a new work item would make void.
- **A refused pair is in no proposal, even through a third work item** (2026-12-29, #258, R21): the person already said no.
- **Taking an answer back deletes it** (2026-12-29, #258, R70), for a confirmation as for a refusal: HERMES is then as if
  nobody had answered. Rejected: a history of the answers, which nothing would read.
- **The answers have a table of their own** (2026-12-29, #258, R23): each refresh replaces the links of a tracker
  (`item_link`) and its moves (`links.moved`), and an answer must outlive them. The two work items are kept by the address
  of their tracker, their project and their number, so a tracker renamed in the profile keeps them.
- **What a person says moved is hidden, not dropped** (2026-12-29, #258, R71): the pages leave it out when they read the
  cache, which keeps it. Rejected: leaving it out of the refresh, as a move that the tracker tells (R11). Its row would go
  with its days, which an answer taken back could not bring back; and the dependency run, which no longer saw it closed,
  left `blocked` on the work items that waited for it.
- **A confirmed block counts at once, and only the click writes it** (2026-12-29, #258, R24, R71; replaces "A confirmed block
  counts at once, and is written nowhere", of the slice before): it is a fact that the person gave, so the pages count it whatever
  the trackers hold. The dependency run still leaves the answers out: a run that wrote them would write in a tracker what
  the person was never told it would.
- **"The same work" and "related" give the same link** (2026-12-29, #258, R24): "relates to" is what GitLab has for both.
  Rejected: the quick action "duplicate" of GitLab, which closes a work item, when the work is done in each tracker (R25).
- **A native link needs the right to write to both trackers** (2026-12-29, #258, R24): it shows on both work items, so a
  tracker that HERMES only reads would change. Rejected: writing it from the other side, which GitLab accepts.
- **A refused native link is not written in the description by itself** (2026-12-29, #258, R24): the page had said another
  place. A GitLab without the licence refuses every "blocks", so the answer then offers the description by its name, and
  the person clicks. HERMES remembers the refusal until it stops: after that, the button names the trackers again. Rejected:
  a table for the refusals, which would outlive a licence that is bought. No answer from a tracker is not a refusal: the link
  may be there, and only the same place is offered.
- **HERMES deletes no link in a tracker when an answer is taken back** (2026-12-29, #258, R70): it could not prove that the
  link is its own. A link of GitHub has no ID of its own, a dependency run writes the rows again, and somebody may have
  said the same thing there. Rejected: keeping the ID of what was written.
- **Where a link stands is read from what the trackers hold** (2026-12-29, #258, R24): the links and the descriptions of the
  cache, which a write updates at once. Rejected: a column "written", which a link taken away in the tracker would belie.
- **One line, and not the section as the run writes it** (2026-12-29, #258, R73): the run writes the whole section again and trims
  the text around it. A description that a person never gave to HERMES must come out with one line more. A dependency run
  of that tracker later gives the section its table, as for any section written by hand. Rejected: the table at once in a
  description without a section, ten lines for one blocker.
- **In a section written by hand, the line comes first** (2026-12-29, #258, R73): the end of a section is the next heading,
  and a line that starts with "#" in a block of code looks like one.
- **What the line shows** (2026-12-29, #258, R73): the path and the address of the other work item, never its title. Who
  reads that description learns that this project exists, so the page says it before the click.
- **"To do" does not bring the same work together** (2026-12-29, #258, R25): its order says what to take first, and each
  tracker has its own urgency. Rejected: moving the second under the first, or counting both as one in the limit, when two
  teams have two things to do.
- **The proposals are not stored** (2026-12-29, #258, R21): they follow the texts, and cost less to compute than to keep in
  step. Only the answers are.
- **A pair linked by a "relates to" of GitHub may be proposed** (2026-12-29, #258, R21): HERMES reads these links of a GitLab
  since it writes them (R24), and does not ask a GitHub for them, where it writes none. The person refuses the pair or
  confirms it "related".
- **The same work counts in each tracker** (2026-12-26): it is done, reviewed and delivered in each. A moved item is
  the opposite: one work, two traces.
- **A move is never guessed** (2026-12-26). In family B of decision 0019, 39 of the 42 pairs with the same title and
  the same text also have the same second of creation, and are moves. In family A, 14 pairs of 35 have it too, and are
  the same work opened in each tracker by one gesture. The texts cannot tell the two cases apart.
- **The two levels of R37 were measured for the durations**, the tracker, the product, then the others. For the dates
  of the releases, one level was: the others, 5 releases in all. The replay of R39 watches the second.
- **No duration reads another project** (2026-12-30, #259, R37): decision 0019 measured the bound of 30 examples on the chance
  that a work item is closed within 28 days, a figure that HERMES does not show. The days that ship are others (`machine-learning.md` R20): they rest on
  public stays from the first one on, which is what the rest of the product was to bring to a young tracker. To read the product too is a
  new measure, not a rule kept for later.
- **A3 asks its question of other products** (2026-12-30, #259): the data of decision 0019 is gone, and its question is whether the
  product costs precision. The products are those of A2, chosen for another measure. The rules written before the measure
  took "it was not measured for a product" off the page from 30 releases of 3 products on. There were 79 of 5, and the sentence
  stays all the same: it is shown for a product without a delivered release only, and a second count, made after the first
  result, found 8 of the 79 in that case. What A3 does not show: 68 of the 79 shared releases are of one product, and a loss
  under 9 % could hide in the interval of the second part.
- **One bound for all the levels** (2026-12-30, #259, R37): the approved text gave the product 5 releases, then the others 5
  more, and the public ones would have come on top. The 5 were measured for all the others together, and a young tracker
  would have waited for 15 releases of its own before it weighed as much as they do. The levels take what the one before
  leaves, so the product decides alone from 5 delivered releases on. A profile of one tracker sees no change.
- **A tracker teaches the dates by its part `releases`** (2026-12-30, #461, R37, R48): a Redmine followed for its links alone, with a very
  long past, moved the cautious date of a release of the main tracker from February to August, then to April, in an hour. The measure
  of #459 says the same: the past of the tracker alone gave the best dates of the three, and that of the rest of the product brought
  nothing measurable. Set aside: leaving the box to clear on "Training", which nobody looks for before a date is wrong; and
  `learning.unselected` written by HERMES, which would still leave the tracker out once its box "Releases" is ticked. The base
  keeps the mark, so a tracker taken out of the profile does not start to teach by leaving it.
- **A past counts once it is whole** (2026-12-30, #461, R37): the mark is that of the history read to its end at least once, and not
  the work items that still wait, which come back with each new one, and never reach 0 for a tracker read page after page.
  Reading it again (`storage.md` R26) keeps the mark, so the dates do not go back and forth.
- **The return is decided on one forecast a release** (2026-12-30, #259, R39), the one that says what a figure was worth, and
  which HERMES already computes with the reach in place: what is added is the correction by its own past alone, so the check
  is made at each replay for every tracker. Set aside: every case of a release, as R68 does on request, which corrects the
  whole past 12 times more often, over a minute for 2,000 releases after each refresh. The two may differ on one page,
  and the page says over how many releases each one speaks.
- **The product harms by its whole past, not by one project** (2026-12-30, #259, R39): the tracker leaves all the others at
  once, as the approved text says, and "What each project brings" (`machine-learning.md` R68) names the one to leave out, after
  which the others teach again. Set aside: clearing the box by itself, which changes what every other tracker reads (R4 there).
- **A tracker that learns alone still teaches** (2026-12-30, #259, R39): what its past does to another tracker is measured on
  that one. Under 15 releases, a young tracker reads a mixture of the product, which nothing can check yet.
- **A tracker of a product is a whole profile** (2026-12-26, #257): the context is laid over the JSON of the shared
  conventions before the check, so one rule table, one decoder and every engine serve both forms. Rejected: a type of
  its own for the conventions of a tracker, which every page and engine would have to learn.
- **One tracker's dry run never holds back another** (2026-12-26, #257, R4): the mode is a setting of each tracker.
  Rejected: holding back the whole change as soon as one tracker is in dry run, which would let the switch of one decide
  for the others.
- **A tracker that lacks what is asked is an alert** (2026-12-26, #257): on one tracker the milestones come from its own
  list, so an unknown title changes nothing and says nothing (`backlog.md` R12). Over several, a milestone of one is
  often unknown to another: counting its work items "Already as asked" would hide that they were not changed.
- **The page of the work items keeps one model for each tracker** (2026-12-26, #257, R43): each lookup by number stays in
  its tracker, and only what is shown is joined. Rejected: keys of `ItemRef` in one model for the product, which every
  engine would have to take, for a page that adds up nothing but counts.
- **The list of the work items goes tracker after tracker** (2026-12-26, #257, R43): their numbers have no common order, and
  the common scale comes with lot 2 (R15). Rejected: by number over the trackers, which would mix them without a meaning.
- **One panel "Team flow" with a block for each tracker** (2026-12-26, #257, R43): one panel for each would push the list
  down by a row for each tracker.
- **The rows of "Categorise" are one list over the trackers** (2026-12-27, #257, R43): the page says "most recent
  first", and days compare from one tracker to another. Rejected: tracker after tracker, as the list of the work items
  goes, whose numbers have no common order.
- **The criteria are joined by their name, and `missing` stays a rank** (2026-12-27, #257, R43): the address of a
  product of one tracker does not change (R2). The rank is that of the joined list over every tracker covered, so that
  the filter "Tracker" does not move it. Rejected: the name of the criterion in the address, a second form of one
  parameter. Two criteria that one tracker names alike stay two. Pitfall: a tracker that lacks the criterion shows no
  row, while a rank that is not in the list filters nothing.
- **The identifier of the form of a row holds the name of its tracker** (2026-12-27, #257, R4): the lists of a row of
  "Categorise" name the form they are sent with. With the number alone, a browser sends the lists of `lib#12` with the
  first form 12 of the page, that of `app#12`: the write would reach the wrong project.
- **The releases of "Releases" are one table over the trackers** (2026-12-27, #257, R43): due dates compare from one
  tracker to another, and the next one is what a person looks for. Rejected: a table for each tracker, which hides
  which release comes first.
- **The figures of "Releases" are folded with several trackers** (2026-12-27, #257, R43): a pace is that of the team
  of one tracker, and two are never added up. Rejected: a card for each tracker, which would push the table down.
- **One panel "New milestone" for each tracker** (2026-12-27, #257, R4): the panel names the tracker, and its address
  says where the milestone goes. Rejected: a list of the trackers in one form, where the choice left as it was writes
  to the wrong project.
- **The table of "Themes" goes tracker after tracker** (2026-12-27, #257, R43): a theme has its place in the tree of its
  tracker. Rejected: one list by name, where a theme of `lib` whose parent has no work item stands under that of `app`.
  The names that two trackers share have one row, above, since 2026-12-29: they are subjects (R27).
- **The figure "themes without work item" is "–" as soon as one tracker does not answer** (2026-12-27, #257, R43): these
  themes come from the tracker itself. Rejected: the sum of the others, too low without a word. The heading over their
  lists counts what these hold, above the sentence of the tracker that did not answer.
- **The report of a theme names its tracker in its path** (2026-12-27, #257, R4), as the other pages of one thing do.
  Rejected: `/themes/<theme>?tracker=<name>`: without its parameter, the address would lead to the theme of another
  tracker.
- **"To do" stays one page, whose two copies take the whole product** (2026-12-27, #257, R43), or one tracker once the
  filter keeps it alone; the places that the table of the features leads to stay the same (`feature-guide.md` R2).
  Rejected: the whole page once for each tracker, each with its own main button (`application-theme.md` R9), or two
  buttons to copy for each. Its list and its figures had a block for each tracker until 2026-12-29 (R45).
- **"Refresh" returns to the trackers shown by their names** (2026-12-27, #257, R43), read as those of any address are.
  Rejected: the whole address of the page in `back`, which a form could then send anywhere (`work-queues.md` R25).
  Since 2026-12-30 (#461) it takes every name that the address had, one that the filter alone brought included: without it, "Refresh" on the list of a followed
  tracker would lead to the page of the others.
- **A tracker that is only followed has its list, for who picks it** (2026-12-30, #461, R48): ticking "Work items" was the one way to see 1,300 requests, and it made
  the share of complete work items of the team fall from 68 % to 1 %. The filter says what one person looks at now, the box what the page counts for everybody.
  Rejected: a page of its own, a second list to keep; and a third state of the box, one more word to learn.
- **That list has the open work items only** (2026-12-30, #461, R48): 48,000 closed requests are not read for a page (`storage.md` R38), and
  the search of similar work finds them. Measured the same day on an invented Redmine: 1,384 open requests are shown in half a second, 2,584 in one, for 3.4 and 6.4 MB of page.
- **A shared view does not offer it** (2026-12-30, #461, R48): the person who shares chose the parts, and never agreed to show another team's requests.
- **The drafts of the release notes are one list over the trackers** (2026-12-27, #257, R62): a person looks for the
  one saved last, whatever its tracker. Rejected: a list for each tracker.
- **A new draft has an address of its own, `/release-notes/<name>/new`** (2026-12-27, #257, R63), where the other pages
  create at `/<page>/<name>`: a name may be "7", and `/release-notes/7` is where a page opened with one tracker saves
  the draft 7 (`release-notes.md` R19). What was typed there would be read as a new draft, and lost.
- **The histories are read side by side, except at one address** (2026-12-27, #257, R8; reopened twice the same day,
  #238). One tracker after the other suited a page that waited for them all; in the background, one whose limit is
  reached would hold the others for up to an hour. The trackers at one address share that limit: they take turns again,
  and one that rests holds nobody (`storage.md` R33). Each work item is still read alone (`storage.md`, "One work item
  at a time").
- **Every tracker is planned before one is written to** (2026-12-27, #257, R8): the 50 writes sent without asking can
  only be counted over the plans of all. Rejected: planning and writing one tracker after the other, where the first is
  already written to when the second goes over the count.
- **The 50 writes are counted over the trackers written to together** (2026-12-27, #257, R4): one button sends them, and
  a person must know what it sends. Rejected: 50 for each tracker, which lets four trackers receive 200 writes without
  a word; and counting those of a tracker in dry run, which are not sent.
- **One synchronisation is one run of the history for each tracker** (2026-12-27, #257, R43): the entries stay under
  their tracker, as `storage.md` keeps them, and the filter "Tracker" shows whole runs. A refresh that HERMES made by
  itself follows: it was one run of the first tracker, whose name it would have borne. Rejected: one run with the
  tracker as a column, which the filter would cut into pieces.
- **The text of a write keeps the numbers of its tracker** (2026-12-27, #257, R3): it says what is written there, where
  "#12" is that of the tracker. Rejected: the name before each number, which the engines that work inside one tracker
  do not know.
- **How long a synchronisation lasts belongs to the product** (2026-12-27, #257, R8): it reads and writes them all.
  Rejected: keeping it with the first tracker, whose durations alone would then follow the number of the others.
- **Only the run of the tracker of the page "Links" gets its links** (2026-12-27, #257, R8). Pitfall: the request tracker belongs to
  the shared conventions, so that the profile of every tracker has it, and a link names its work items by their number
  alone. Given to each run, the request of `app#12` would also block `lib#12`.
- **"Dry run" alone in the header means that nothing is written at all** (2026-12-27, #257, R4), as with one tracker.
  Rejected: the chip alone as soon as the mode holds one tracker, which tells whoever edits a work item of another that
  nothing leaves; and the names of all when all are held, which fill the header of a new product, whose trackers all
  start in dry run.
- **One record for each tracker, over one base** (2026-12-26, #257): what is recorded follows the conventions of a
  tracker, while the writes, the copies and a restore concern the whole file. Rejected: one record that takes the
  tracker at each call, which every page would have to pass; and one base for each tracker, from which nothing could be
  learned across them (R37).
- **The learning sources follow the first tracker for now** (2026-12-26, #257): the profile lists them once for the
  product, by their path alone, and a path asked through each tracker would leave with the token of another address. A
  source that names its tracker is not built: no requirement asks for it (§ Impacts, `machine-learning.md` R7).
- **The settings form does not edit a product** (2026-12-26, #257; reopened on 2026-12-30, #461): it wrote the keys it
  knew, and would have dropped the list of the trackers. It now writes them over the file, whose list stays as it is
  (`settings.md` R2), and the trackers have pages of their own (`settings.md` R19 to R25).
- **A synchronisation of a read-only tracker reads** (2026-12-26, #257): it refreshes the requests and the cache, and
  has nothing to plan. Rejected: hiding the synchronisation, which would leave the requests of the links as they were;
  and planning the writes as a dry run does, a list that nobody could ever send.
- **Not delivered is settled once, when the work item is read** (2026-12-26, #257): the cache keeps the answer, so that
  the forecast, the themes, the report and the snapshots never disagree. Rejected: giving the labels to each engine.
- **The number stays inside a tracker** (2026-12-26). Rejected: a text key everywhere, which would touch every engine
  for no gain; a number of HERMES's own, which nobody could read.
- **Read by default** (2026-12-26): a tracker added to a product is often another team's.
- **A GitHub repository named without a list is read** (2026-12-27, #264, R1). HERMES wrote nothing to GitHub until
  then, whatever the profile said, and an update must not turn those profiles into ones that write. Rejected: "write",
  as for a GitLab project; and a key `deliveryTracker.access`, a second place for what the list says, until the settings
  form edits a product.
- **The bounds of an agent** (2026-12-27, #264, which 0010 deferred). An autonomous agent plays a person who steers,
  through the pages of a HERMES of its own, on SKOHscripts/sandbox-hermes, whose data is invented. There it may do all
  that the pages offer; no other tracker of its profile has the access "write", and R7 holds it to that. HERMES is not
  given a token that opens another repository: it gets one limited to the sandbox or, without it, the address of a local
  program that passes on the reads and the writes of the sandbox, refuses the rest and keeps a journal. A run is
  reported in one text: what stopped the agent, the most serious first, each with what it did and what it saw; then what
  it wrote, compared with what GitHub holds. It opens no issue: the owner chooses what becomes one.
- **A key of the profile says where an item without state goes** (2026-12-26, the owner's choice, R14): in the suite,
  no state label means ready, while in the reference profile it means "to qualify", which stays the default. Rejected:
  a label "ready" to add in the three repositories.
- **The old reading is one sentence under the title** (2026-12-28, #257, R10): it is about every figure of the page, so
  it stands once, above them. A tracker is compared with the most recent reading of those counted: compared with each
  of the others, two trackers both left behind would hide each other. Set aside: the sentence in each card of figures.
- **One block by tracker before one list** (2026-12-26, the owner's choice, R43; replaced on 2026-12-29, #258, for
  "To do" by R45 and for the report by R46): without the common scale of lot 2, a merged list would order states and priorities that nothing compares
  yet. Rejected: moving the scale to lot 1.
- **A tracker without priority scale comes after those that have one** (2026-12-29, #258, R15, R45): R15 says so of an
  item without priority, and the page says it in its explanation, with the name of the tracker, since a long queue may
  then cut all its lines. Set aside: a middle rank for them, a priority that nobody gave.
- **The ranks are whole numbers that follow the scale** (2026-12-29, #258, R15): ranks that turned a scale over would
  make the one list contradict the list of the tracker alone. Two priorities of one rank are equal: the next rule
  decides, and the scale of the tracker does not come back as a hidden rule. Set aside: ranks over the shared
  conventions too, where one scale has nothing to be compared with.
- **`priorityRanks` has no field on the page "Settings"** (2026-12-29, #258, R15): no key of a `context` has one, but for the
  words of the labels, on their own page (`label-words.md` R8).
- **An equality is settled by the order of the profile, then by the number** (2026-12-29, #258, R45): the profile is the
  only order that the person gave to their trackers, and the numbers of two trackers have no common order. The page says
  it. Set aside: the number first, which would favour the youngest tracker without a reason that the page could say.
- **The settings of "To do" stay those of each tracker** (2026-12-29, #258, R45): nothing is lost nor asked again when a
  second tracker comes, and the filter on one gives its list back. The list takes the largest limit, so that nobody gets
  fewer lines than one of their settings asks for. Set aside: a second set of settings for the product, of which nobody
  would know which one acts; the sum of the limits, a list as long as the blocks that it replaces; the smallest.
- **An initiative covers another tracker by a subject that it names, never by a theme** (2026-12-29, #258, R45): two
  trackers may have a theme of the same name that is not the same work, and nobody's list may change by itself when
  HERMES is updated. So the themes of an initiative stay those of its tracker, and the subjects have a field of their
  own. Set aside: reading each saved theme as the subject of its name, which would move work items of other trackers up
  in lists already in use; and a mark in the field of the themes, that a theme could also bear. Two initiatives of the
  same name in two trackers are two, each with the name of its tracker. The weight of the other themes is the sum of
  those of the trackers, since these themes then hold the work of them all, and the page says it. Set aside: the largest
  weight, with which a second tracker would shrink the share of what no initiative covers.
- **A name makes a subject, and a person corrects it** (2026-12-29, #258, R27): the approved requirement joins one name
  at once, and asking first would leave the page empty until somebody answers. Seeing two themes on one page takes
  nothing away: the report of each tracker stays, and one form undoes it. How often one name in two trackers is not one
  subject was not measured. Set aside: a subject only once it is confirmed; and subjects by the closeness of the texts,
  right 16 to 72 times in 100 ("Names before texts for the labels").
- **What a person says is one row for a label, and a subject has no row** (2026-12-29, #258, R27, R65): a name
  identifies the subject, so the first label added changes neither its address nor what an initiative names, and an
  answer is undone by deleting its row. The key of the row gives a label one subject at most. Set aside: a second
  table of subjects with a number and a title, which a subject read from the names alone would not have; the name of
  the profile in the row, with which renaming the product would hide what a person said.
- **"Not the same" is said of one label, not of a pair** (2026-12-29, #258, R27): with three trackers, the two others
  stay joined. Set aside: the pairs refused, which leave open where a third theme goes.
- **A sub-theme is not in the subject of its theme, but an initiative covers it** (2026-12-29, #258, R45, R64): both
  do as they do for a theme (`themes.md` R6, `work-queues.md` R14), so that a subject and its theme count alike. The
  dependency run puts the parent theme on the work items of a sub-theme.
- **The progress of a subject is counted again over its work items** (2026-12-29, #258, R64): the mean of 90 % over 10
  work items and of 10 % over 90 is 50 %, and 18 % of the work is done. The states are not added up either, though the
  queues they feed could be: this page says where each team is, in its own words. Set aside: the states by queue, as
  in the report of the product (R46), which leaves out what feeds no queue.
- **In one order over several workflows, a state counts by the share of its workflow that is behind it** (2026-12-29,
  #258, R64): the third state of three is further than the third of eight. With one tracker it is the order of the
  states, as before. Set aside: the rank of the state alone.
- **The subjects come before the trees of the trackers in "Themes"** (2026-12-29, #258, R43): what is shared is what
  the person could not see before, and a tree by tracker follows, as it was. Set aside: a page for the subjects, which
  would give one theme two places, and two rows more for each theme shared.
- **A theme that HERMES renames takes with it the labels added to its subject, when its old name is gone** (2026-12-29,
  #258, R65): somebody joined them, and a new name does not say that they come apart. When another tracker keeps the old
  name, the subject stays there with them, and the theme renamed leaves, as a new name is a way to say so.
- **The list holds the trackers that have an open work item** (2026-12-29, #258, R45): one never read would change the
  shares and the explanation of a list where it has nothing.
- **The planner keeps its numbers** (2026-12-29, #258, R45): in a list of several trackers, a number made of the place
  of the tracker and of the number of the work item stands for it, and those of the first tracker are their own. With
  one tracker nothing is translated, so its page is the same by construction (R2). One class makes these numbers and
  reads them back. Set aside: `ItemRef` through the planner, the views of the themes and of the releases and the replays
  of the reference, a change of every signature for no change of behaviour.
- **No column "Tracker" in the list of "To do"** (2026-12-29, #258, R45): each work item starts with the name of its
  tracker, `lib#12`, which the two copies take to a mail where the width counts.
- **The parts of a tracker are a setting, not a consequence of its role** (2026-12-26, the owner's choice, R48, decision
  0022): the owner's request tracker is another team's work and only followed, but this is their case. The role gives
  the default. What a model learns from is chosen elsewhere (`machine-learning.md` R67). The owner approved the six parts
  and their defaults the same day (#284).
- **A request that a section names stays a request for the run** (2026-12-30, #461, R77): the pages make it the work item that HERMES holds once the links of
  the product are put together (`crossLinks`), not when a section is read. Set aside: to read its address as that of a work item in every section.
  The rows of the requests would then change at the first synchronisation, WALL-E, which holds no request, would write them back, and each would undo the other.
- **"Related" between two trackers is a line of the description** (2026-12-30, #461, R24, R73): no other place shows it to who reads the ticket, the need of
  a team that looks for what was asked before. "The same work" stays native or in HERMES: in a text, nothing would tell it from "related". The person chooses the
  description, as one of the two trackers is often that of another team.
- **One dry run for all that is written in the requests** (2026-12-30, #461, R77): the steering section and the relations have the same one, or the
  tracker would be written to by one and held back by the other. It is not that of the page "Links", which was off long before the tracker of the requests came (`dry-run.md`).
- **A tracker of the links alone is searched** (2026-12-30, #461, R21, R22): the pairs asked for `backlog` too, so a tracker that a team only follows, the very one where it looks for
  what was asked before, gave nothing. `backlog` puts work items on the lists; `links` says where links are looked for. R26 keeps both parts, as its rows are work items of the lists.
- **The page "Links" reads the requests one at a time, even when HERMES holds them** (2026-12-30, #461, R77): what is held of a request has neither the name of its batch
  nor the fields that the profile follows (`links.md` R8), so a row made from it would lose them; to be opened again when the list gives them.
- **A request tracker read whole is a tracker of the product, not a third kind** (2026-12-30, #461, R77, decision 0024): every page, figure and
  search reads it as any other, and none asks whether it is a Redmine. What it lacks is a capability (decision 0005). Its place after the
  delivery trackers keeps the first one, whose settings serve the whole product and the page "Links", where it was.
- **Two trackers, so two names** (2026-12-30, #461, R77): one delivery tracker, with a request tracker whose requests are read one at a time, keeps `#12`; setting `history` brings
  `app#12`, as adding a second delivery tracker does. An exception for this case would give a number two meanings.
- **The texts of 10,000 work items** (2026-12-30, #461, R77): the closeness took 13 to 28 s at 10,000 work items each time a text changed, and grows with their
  number. The closed ones of long ago are the least likely to be the same work; the page says that it leaves them out.
- **50,000 for the search** (2026-12-30, #461, R77): it asks for the closeness of one text at a time, not of each to each, and what somebody looks for in a long past is often old: with 10,000,
  four in five requests of a Redmine of 50,000 were out of its reach. Pitfall: the search holds the texts of before until it has read the new ones. With 512 MB and
  50,000 requests that are only followed, one text that changed used up the memory, and pages failed; so its bound follows the memory. The search of the same title (`machine-learning.md` R30) reads as many: with 2,000 requests of one title, 500 of
  them open, all the texts take 70 s in place of 50, in the background, and no more memory. What it costs is in `storage.md` § Performance.
- **`history` and `dates` say what they do, or are refused** (2026-12-30, #461, R76, decision 0024): as for the parts, a key taken and
  ignored would look like something that HERMES forgets. So `history` on a tracker of the role "delivery" is refused, as `dates` and
  `refreshAfterHours` are on a request tracker without `history`, and `dates: false` hides the days that the pages give today. What a tracker
  can feed is known from the profile alone: the settings need it before any tracker is read.
- **`dates` leaves the load alone** (2026-12-30, #461, R76): "Load" draws from the same past stays, and a tracker leaves it by its part `load`.
  The training goes on for the same reason.
- **What no page can do is refused at start** (2026-12-28, #257, R50; replaces "A part that no page reads yet is refused at
  start", of 2026-12-26, #284): accepted and ignored, a second request tracker would look like one that nobody asks
  anything of. The sentence says what to take out, since the settings form does not edit a product.
- **The page "Links" covers one tracker in lot 1, the first that has the part** (2026-12-28, #257, R49): the order of
  the profile is there already, and the part `links` lets a tracker give way. Rejected: a key that names the tracker, a
  second way to say it; and the links of every tracker on the page, which its imports, its exports and its workbook,
  whose lines name a work item by its number alone, do not tell apart.
- **A tracker that lacks what a feature needs is named under it** (2026-12-28, #257, R51), and the feature stays: "Edit a
  work item" is true of the trackers that HERMES writes to. Rejected: the reason of the first tracker, which hides the
  feature of the others.
- **The image carries the profile of the suite** (2026-12-28, #257, R59): the task copies the folder `profiles`
  (`build.md` R6), and it is the one example of a product that starts as it is. It names public repositories only, read
  only. Rejected: leaving it out, an exception to write for one file of 1 kB.
- **The keys of the suite's profile are those that change something** (2026-12-28, #257, R59): whoever copies it sees
  what a product needs, and nothing else.
- **The place of the lots** (2026-12-26, the owner's choice): lot 1 in Phase 7 with #46; lots 2 and 3 in Phase 8, the
  second before the waves of 0018. Changed by the owner on 2026-12-29: the first slice of these waves, the corrected
  dates of a release (#220), goes before lot 2, as it needs one tracker only and corrects the largest error.
- **A blocker without a common native link is written where the team reads it** (2026-12-26, the owner's choice): in the
  blocked-by section of the blocked item when it may be written (R24). Rejected: HERMES only, which the team of that
  tracker would never see.
- **Jira comes after the three lots** (2026-12-26, the owner's choice), once GitHub has proved the model on the suite.
- **A Redmine number is unique in its instance**, not in its project: two trackers on two projects of one Redmine must
  not both take an item that moved. The project read with the item decides.
- **A GitHub issue carries two numbers**: `number`, that people write, and `id`, that the dependencies and the
  sub-issues ask for. `ItemRef` holds the first; the connector keeps the second to itself.
- **The other end of a link is kept as its address** (2026-12-27, R18, `storage.md` R34), and looked for among the
  trackers when a page is shown: a tracker added to the profile, renamed or taken out changes what a link means
  without a new reading. Rejected: the name of the tracker and the number in the row.
- **The links are read whole, in pages** (2026-12-27, replaces "only of the items that changed, or that say they have
  some" in § Non-functional requirements): a refresh reads all the work items anyway, 100 of them give their links for
  one request, and nothing says that a link taken away at its other end changed this one. Counted from the code for
  the 51, 189 and 135 issues of the suite, a refresh costs 23 requests, 5 of them for the links; asking for what
  changed only would leave 21. The target of 20 needs the refresh to ask first whether anything changed at all, for
  every reading and not for the links alone.
- **A reading of its own for the links** (2026-12-27, R18): GitHub could give them with the hierarchy and save the 5
  requests, but an address that lacks one of these fields would then lose its hierarchy too.
- **With one tracker, the native links stay unread** (2026-12-27, R2, R18): a page of one tracker does not change,
  byte for byte. So a GitHub repository alone in its product still shows the blockers of its descriptions only, while
  beside another tracker its native links block.
- **In the blocked-by section a reference is a blocker, elsewhere a mention** (2026-12-27, R18, R20). "Relates to"
  links are neither a blocker nor a parent; those of a GitLab are read since R24 writes them (2026-12-29, #258).
- **The row of a blocker of another project is a link to its address** (2026-12-27, R18, `dependencies.md` R13), as
  R24 asks: a short reference opens nothing from another server.
- **What the patterns of the references repeat is bounded** (2026-12-27, R18, R20): 25 names in a path, above the 22 of
  the deepest project of GitLab, and 300 characters in the text of a link. Anybody writes in a public project, and a
  text of 6 kB, "a/a/a…", overflowed the stack: one work item stopped the reading of the whole product.
- **The learning base names a blocker of another project by its path** (2026-12-27, R18), `group/lib#7`, as the base
  names a project. Rejected: `lib#7`, which changes when the profile renames the tracker, and its address, which a
  tracker writes in several forms: each would be a blocker lifted and another declared.

- **Only a tracker of the product is "another tracker"** (2026-12-27, R26): a blocker outside has no assignee nor
  release to show, and stays in "Dependencies".
- **The days waited are those of "Blocked since"** (2026-12-27, R26): HERMES keeps no day for each link. Rejected: the
  day the link was first read, a column to store for every link.
- **What a provider lacks is a list of the lacks that hide something** (2026-12-27, R47), one sentence each, and a test
  fails when a connector lacks a capability that has none. Rejected: the capabilities as they are named in the code,
  which say nothing to a person, and those that the access takes away.

- **The report of the product replaces the blocks** (2026-12-29, #258, R46): the blocks asked the reader to add the
  figures by hand, which was the request. Rejected: a total above the blocks, twice as long and read by no one.
- **Parts are written beside each figure, not one column by tracker** (2026-12-29, #258, R46): a product may hold 20
  trackers and the page holds at 360 px.
- **Medians and delivery time are computed over all the work items** (2026-12-29, #258, R46): the mean of two medians
  is not the median of the two sets.
- **States are compared by queue, not by name** (2026-12-29, #258, R14, R46): two trackers that write "ready" may mean
  two steps; the queues are the only scale the profile states. Rejected: the links between trackers for the waiting
  state, which would change the figure of a tracker read alone.
- **Releases of one title stay two until a person joins them** (2026-12-29, #258, R29, R46).
- **A listed criterion is a text with commas** (2026-12-29, #258, R16): the settings page keeps one criterion by line, so
  nothing else changes; a prefix holds no comma, and one label alone stays refused, as it is more likely a colon
  forgotten. Rejected: a second key for the lists, and an object in place of the text.
- **`equivalents` names the criterion** (2026-12-29, #258, R16): "feature" may be a type in one criterion and another
  thing elsewhere.
- **Weights are shown by the report only, never in another unit** (2026-12-29, #258, R17): no other page totals the
  weights of work items. Rejected: converting hours to points, which no tracker states.
- **A tracker never read is named, not counted** (2026-12-29, #258, R46).
- **A version number has a dot or a "v"** (2026-12-29, #258, R29): on the 39 milestones of the suite, a number alone would
  join "Phase 4" of one repository with any "4", and the dots join nothing wrong. Set aside: the order of the versions of
  `forecast.md` R7, which reads every number of a title; and the closeness of two titles, which "2.0" and "2.1" have.
- **A proposal needs one open milestone** (2026-12-29, #258, R29): without it, the first day lists every version that
  two trackers ever delivered. An old release of the product is made by hand (reopened by the next one).
- **The past releases are offered in one form** (2026-12-30, #259, R29, R68), which reopens the decision above. The
  dates of a product release are corrected by those delivered before it, from the first one (R35), and by hand they
  took, on an invented product of three trackers, 12 forms of three ticks. They stand apart from "To confirm", in a
  closed panel, so that the first day lists nothing more. Set aside: to make them without asking, as two trackers may
  each have their own "1.0"; a box ticked for the same title in two trackers out of three, for that reason; a refusal,
  as what is left unticked costs one folded line; and to add a past milestone to a product release that has the others,
  which "Change this release" does.
- **To refuse and to undo are one act, "set aside", and nothing is deleted** (2026-12-29, #258, R68): the same row keeps
  the milestones, so they are not proposed again, whatever their titles become, and taking it back gives back its
  burn-up, which HERMES cannot rebuild. Set aside: a table of the answers beside the releases, which would say twice
  which milestones go together; the refusal of a title or of a version number, which would also hide the next tracker
  that uses it; and a button that deletes, for a list that costs a folded line.
- **A milestone that joins a group refused is a new proposal** (2026-12-29, #258, R29): the person said no to the others,
  not to it. So is a milestone taken out of a product release: "Not together" ends it.
- **A milestone may be in two product releases** (2026-12-29, #258, R30): a library delivers for two applications. Nothing
  adds product releases up, so nothing counts twice. Set aside: one at most, which would force a choice the work does
  not have.
- **A milestone of a GitLab group is told by what the lists lack** (2026-12-29, #258, R29): the connector reads the list
  of a project, which leaves those of its groups out. Asking for them would change the pages of one tracker (R2). Only
  two projects of one group are joined so: elsewhere, two titles that no list has may be two milestones, and are
  proposed. It is made once: a person who takes a part out is not contradicted by the next refresh.
- **A parent is followed down each time, never copied** (2026-12-29, #258, R30): a child added in the tracker is in the
  release at the next refresh. Set aside: the list of its descendants kept with the release, which would be old the
  same evening.
- **A parent gives way to a descendant at any depth, not to a child only** (2026-12-29, #258, R30): with an epic and a
  task of its story counted, the epic would count the task's work again. A parent whose children were all left out
  counts for itself, as nothing else says that its work remains.
- **What HERMES could not read stops the recording, not the page** (2026-12-29, #258, R69): a hierarchy refused leaves an
  epic alone, and a day recorded then would show a scope that falls and comes back. The page says what is missing.
- **What a release counts is recorded, not added up from its trackers** (2026-12-29, #258, R69): the snapshots of the
  milestones (`storage.md` R23) hold counts, so a work item in two parts would count twice, and they know no parent.
- **The day of entry is kept for each work item** (2026-12-29, #258, R69): no tracker says when a work item went under a
  parent, and a day not kept cannot be found later. Set aside: the growth read from the burn-up, where one that enters
  and one that leaves the same day are nothing.
- **The past of a burn-up is that of the first day recorded** (2026-12-29, #258, R69): rebuilt from what the release
  counts now, a part added later filled the days before the first record, and the scope fell on that day.
- **Without a start date, the growth starts on the first day recorded** (2026-12-29, #258, R69): the first entry of a work
  item, as in `forecast.md` R30, is often one item, and fourteen more are "+1400 %". GitHub gives no start date.
- **No projected end, and no risk that rests on one** (2026-12-29, #258, R67): the end of the whole is that of the last
  tracker in each trial (R33, since 2026-12-30). Set aside: the latest of the projected ends of its milestones, which is wrong as
  soon as a parent is in it, and which a reader would take for the date of the whole.
- **A trial of the product is the trials of its trackers, side by side** (2026-12-30, #259, R33): a trial of `forecast.md`
  R4 draws the same weeks for one seed whatever remains, and the window is one for the product. So the same trials
  serve a tracker alone and the whole, and the dates of a tracker are those that its own page gives. Set aside: a
  second simulation, whose figures for a tracker would differ from those of its page.
- **A tie counts for each in equal parts** (2026-12-30, #259, R33): a trial counts whole weeks, so two trackers often end
  on the same day. Set aside: the tie for both, whose shares add up to more than 100 %; and the place inside the last
  week, a precision that weekly counts do not have.
- **A tracker decides above half of the trials** (2026-12-30, #259, R33): at 40 % among three, it is the first of them, and the
  end is still more often that of another.
- **An incomplete count gives no date of the whole** (2026-12-30, #259, R34): what was not read may be what ends last.
  A date with a warning beside it would be read without the warning.
- **What the dates give at the earliest is never corrected** (2026-12-30, #259, R34, R35): a correction speaks of whole
  releases, and a chance on a part would be a promise too high.
- **The past of the product releases stays apart** (2026-12-30, #259, R35): counted among the releases of the base, each
  would weigh on the dates of every tracker, which it already does by its milestones.
- **A milestone of a delivered product release counts once, in it** (2026-12-30, #259, R35): as a release of its project
  too, one delivery would weigh twice, and a past product release would be judged with the miss of its own milestones.
- **The product learns from what one of its projects learns from** (2026-12-30, #259, R35): "Training" chooses project by
  project, and the product has no line there. Set aside: every release of the base, which brings back what a person left
  out, and those of its own trackers alone, which leaves the correction to the public ones when these have delivered little.
- **On a past day, an item brought by a parent counts from its creation** (2026-12-30, #259, R35): HERMES sees the day it
  goes under a parent only since it records the release (R69), and a release made after its delivery has no such day.
  The release then holds a little too much open work on those days, so the correction is a little short: the milestones
  and the other projects, which know their days, weigh beside it.
- **The standing of a product release is a sum** (2026-12-30, #220, R35): it is judged as one release, by the formula
  measured on releases of one tracker. A release of three trackers has more open work items than most of these, and
  finishes more: both numbers grow together, and nothing said how far that holds. Since the same day, A3 does: the
  corrected cautious date held for 69 public product releases of 79, where that of the trials held for 26.
- **A product release never ends before one of its trackers** (2026-12-30, #220, R35): read as one release alone, the sum
  gave "by 2027-02-02 to be cautious" to a release whose slowest tracker said 2027-02-22 on its own page. The sum stays,
  with a bound that is certain: the last of several dates is never before one of them, whatever their law. The bound is not
  in the replay that says how often these dates held, which reads the sum alone: with it, the dates can only have held
  more often. "Of <n> past releases given under 33 %" sorts them by that chance too, without the bound. Set aside: multiplying the chances of the trackers, which are late together.
- **The wait is right, and the chance is the best case** (2026-12-30, #220, R36): with its due date moved to its cautious date, a page
  said "This date does not hold", "85 %" and "on time" at once. Each was computed as it should be: the trials draw how fast the work left
  is done, and the sentence reads the plan. A work item cannot be done before what it waits for, so that the
  sentence decides, and the others say what they are, a bound. Set aside: drawing the end of the blocker's release in the trials, which no
  replay has measured, as no public project says what waits for what in another; and hiding the chance, which stays useful once
  the work item is moved.
- **The two dates of a blocker and of a release are the ones a reader sees** (2026-12-30, #259, R36): each page gives its
  first date by its own past, and the reader follows the link to find the same day. Set aside: the P85 of the trials on both
  sides, which could say that a date does not hold beside two dates that agree.
- **An address is what the profile writes** (2026-12-29, #258, R32): two spellings of one server are two addresses, and
  their accounts are proposed. Set aside: comparing the hosts, which would join by itself what a proxy, or two servers
  behind one name, tell apart. Two people taken for one is worse than one counted twice.
- **A name that several people bear is proposed all the same** (2026-12-29, #258, R32): a proposal joins nothing, and the
  accounts and the displayed names beside it tell the two people apart. Set aside: a list of common words, which no
  language ends.
- **The displayed names come with the work items** (2026-12-29, #258, R32), so a refresh sends no more request. Set
  aside: the members of the project, one request or more by tracker at each refresh, which also reads people who have no
  work item. HERMES keeps no name of who is assigned to nothing, and the next refresh forgets that of who is gone.
- **The displayed name is never the name of a person in a report** (2026-12-29, #258, R75): it is kept to propose, and the
  report shows usernames, as it does with one tracker.
- **What is said of people is said of two accounts** (2026-12-29, #258, R74), in one table, `person_answer`, as for two work
  items (R23). Set aside: the tables `person` and `person_account` of the approved spec: a refusal has no person to be
  kept with, and taking one answer back must undo that answer alone, which a list of accounts does not remember.
- **Contradictory answers join nobody** (2026-12-29, #258, R74). Set aside: the first answers win, which would leave a
  person made of accounts that the administrator said are two.
- **"The administrator" is the right `settings.admin`** (2026-12-29, #258, R74), which exists: what is said there changes
  the report of everyone. Who has it not sees neither the proposals nor the displayed names.
- **One place counts by person** (2026-12-29, #258, R75): the distribution by assignee of the report, the only count by
  assignee over several trackers. The page "Load" is the second one since 2026-12-30 (R41, #223), as its lines are people. Set aside: the person beside the account in what waits for another tracker, where the
  reader looks for the account to write to in that tracker.
- **A shared view does not join** (2026-12-29, #258, R75): who receives a link sees what it showed before, and not who is
  behind an account.

### Open questions

None. The owner answered them all on 2026-12-26: they are in "Decisions and pitfalls".

### Impacts on existing specs

- [`skeleton.md`](skeleton.md) and `profiles/profile.schema.json`: the `product` object, `context`, the two forms.
- [`providers.md`](providers.md): R1 (GitHub), R9 (two capabilities), R50 (the links of a whole project), R11 (links
  to another project, no longer "of the project"), R24 (several request trackers), R30 (the network by tracker).
- [`storage.md`](storage.md): R9 and R16 (a refresh by tracker), R19 (the workflow state by the context of the tracker),
  the tables of § Data model.
- [`dependencies.md`](dependencies.md): R2 and R3 (a full address in the section), R5 (links to another project kept
  apart instead of ignored), R6 and R7 (the state of a blocker of another tracker), R17 (the mirror stays inside a
  tracker), R33 to R39 (the panels over the product).
- [`links.md`](links.md): R1 and R2 (a request of one of several request trackers, items of several delivery trackers),
  which replace R49.
- [`work-queues.md`](work-queues.md): R4, R12, R20, R22, R31, R38 (the plan, the
  initiatives and the capacity over the product).
- [`insights.md`](insights.md): K3 follows R21 and its answers.
- [`backlog.md`](backlog.md): R1, R2, R4, R7, R8, R12, R15, R20 (tracker in the filter, the lists, the exports and the
  addresses; children across trackers). It has no filter by assignee, so the people (R32) change nothing there.
- [`themes.md`](themes.md): R4, R7, R8, R13 (subjects of the product, done on 2026-12-29); the writes of R12 to R14
  stay by tracker.
- [`categorisation.md`](categorisation.md): R1 (criteria as a list of labels), R4 to R7 (each tracker its criteria).
- [`forecast.md`](forecast.md): R1 to R3 (closed without being done), R10 to R13, R16, R25 to R28 (product releases: the
  counts and the burn-up are done on 2026-12-29, in R67 to R69; the dates on 2026-12-30, in R33 to R36 and R67, which R12 there names). The
  roadmap (R25 to R28) is not changed: no requirement asks for a release of the product there, and each tracker keeps its own.
- [`machine-learning.md`](machine-learning.md): R10 (the order of R37), R33 (one line for a person over the trackers), R35
  and R61 (the tracker that learns alone), R64 and R67 (the reach "product"), done on 2026-12-30. R21 is withdrawn, and
  the key `textsReach` comes with #222. R7 is not changed: a source is still a
  project of the first tracker, as no requirement asks for more. Its R64, built on
  2026-12-29, corrects the releases of each tracker with its own past, and with that of every other project of the base,
  5 releases in all at most, those of the product first since 2026-12-30 (R37), when R67 got the reach "product". The
  release of a product (R35, 2026-12-30) has a past of its own, which corrects no release of a tracker.
- [`exports-and-sharing.md`](exports-and-sharing.md): the product, with the part of each tracker.
- [`settings.md`](settings.md): the list of trackers, and the pages that add, change and take out one.
- [`guards.md`](guards.md), [`dry-run.md`](dry-run.md): the access of the tracker before the other locks; the dry run by
  tracker.
- [`user-pages.md`](user-pages.md): the pages "What HERMES does" and "Use", for lots 2 and 3.
