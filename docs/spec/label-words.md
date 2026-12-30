# Label words: what the labels of a project mean to HERMES

_Role: the page where a person says what each label of their project means to HERMES, with the usual names filled in,
and what its "Save" writes in the profile. Files covered: `LabelWords.kt`, `ExampleWords.kt`, `LabelWordsPage.kt`. Tests:
`LabelWordsTest.kt`, `LabelWordsPageTest.kt`._

Status: approved on 2026-12-28; implemented. The page of each tracker of a product (R8, R12) approved by the owner on
2026-12-30 with decision [0024](../decisions/0024-a-tracker-is-added-from-the-settings.md); implemented. Tickets: #354, #461.

Decisions: [0002](../decisions/0002-ui-architecture.md) (pages that work without script),
[0006](../decisions/0006-instance-configuration.md) (the words of a team are in one place, its profile),
[0020](../decisions/0020-show-what-the-person-does-not-see.md) (a suggestion says where it comes from, and the person
decides).

## 1. Business need

### Problem and goal

"To do", "Categorise" and "Themes" rest on words that each team writes its own way. A first start fills the profile with
those of the example (`skeleton.md` R24), and a new user says: "HERMES says that my 49 open issues have neither state
nor priority. They have a state: "Doing" on 12 of them, "To Do" on 23." With version 1.0.0, putting their own words in
took 20 clicks, 13 fields and one more restart, on a page of 121 fields (#354).

After the first refresh, HERMES knows the labels of the work items. One page lists them, and one press says what a label
means:

- **Where**: "What your labels mean", a page under "Set up", for whoever has the right "settings and roles". "To do"
  leads to it.
- **What it shows**: one row for each label, with its number of open work items, and one column for each meaning. The
  usual names, in English and in French, are already filled in.
- **What "Save" does**: it writes in the profile the meanings that changed, takes out the words of the example that
  nobody uses, which the page names, and leaves the rest. It asks the tracker nothing, and writes nothing there.
- **What it costs**: from the first refresh to a "To do" that shows its queues, 5 clicks and nothing to type (§ The
  path, click by click).

The choices, approved on 2026-12-28, are in § Decisions and pitfalls.

### Users and roles

- **The administrator**, who has "settings and roles", or anybody on an installation without roles, opens the page,
  chooses and saves.
- **Whoever reads "To do"** learns there that the words of the profile are not those of the project.

### Requirements

#### The page

In a window of 1280 px, for an invented project:

```text
What your labels mean
example-group/example-project · 49 open work items · last refresh 2026-12-27 10:12
One press gives a label its meaning. Nothing changes before "Save", and nothing is written to your tracker.

Label              Open None To draft To      Next to Develop- Control  To inte- Inte-  Almost   Other Blocked Priority
                             requir.  specify start   ment     monitor. grate    grated finished state         1 2 3 4 5
To Do  proposed      23   ○    ○        ○       ●       ○        ○        ○        ○      ○        ○     ○     ○ ○ ○ ○ ○
Doing  proposed      12   ○    ○        ○       ○       ●        ○        ○        ○      ○        ○     ○     ○ ○ ○ ○ ○
In review  proposed   4   ○    ○        ○       ○       ○        ●        ○        ○      ○        ○     ○     ○ ○ ○ ○ ○
Blocked  to choose    3   ●    ○        ○       ○       ○        ○        ○        ○      ○        ○     ○     ○ ○ ○ ○ ○
High  proposed        8   ○    ○        ○       ○       ○        ○        ○        ○      ○        ○     ○     ● ○ ○ ○ ○
Low  proposed        11   ○    ○        ○       ○       ○        ○        ○        ○      ○        ○     ○     ○ ● ○ ○ ○

Blocked: at each synchronisation, HERMES puts this label on the work items that wait for another one or for a request,
and takes it off the others.

[+] Other labels (6)                                       bug 17 · area: web 14 · enhancement 12 · area: api 9 · …

Which labels name a theme?   ● area:  3 labels, 27 work items (area: web, area: api, area: docs)      ○ None

"Save" also takes out these words of the example, which none of your work items bears:
  steps        state::ready, state::doing, state::review
  blocked      state::blocked
  priorities   priority::1, priority::2, priority::3, priority::4
  themes       theme:
The criteria State, Priority and Theme of "Categorise" go with them, or take the start that your labels share.
─────────────────────────────────────────────────────────────────────────────────────────────────────────────────────
 [ Save ]
```

At 360 px, each label is a block:

```text
What your labels mean
example-group/example-project
49 open work items

To Do  proposed            23  ○ None
○ To draft requirements  ○ To specify
● Next to start  ○ Development
○ Control and monitoring
○ To integrate  ○ Integrated
○ Almost finished  ○ Other state
○ Blocked  ○ Priority 1  ○ Priority 2
○ Priority 3  ○ Priority 4  ○ Priority 5
────────────────────────────────────────
Doing  proposed            12  ○ None
…
────────────────────────────────────────
 [ Save ]
```

- **R1.** When `GET /settings/labels` is requested, for "settings and roles", HERMES answers the page "What your labels
  mean · HERMES". The line under its title gives the project, its number of open work items and the last refresh
  (`work-queues.md` R25). The page then says "One press gives a label its meaning. Nothing changes before "Save", and
  nothing is written to your tracker." It reads the cache and the profile file, and asks the tracker nothing. It has no
  entry in the navigation, which marks "Settings".
- **R2.** When there are open work items and none bears a state of the profile (`dependencies.workflowStates`), "To do"
  says under its title "None of the 49 open work items bears a state of the profile.", followed by the link "Say what
  your labels mean", to this page, unless the profile takes an item without state for one that is ready.
  Whoever may not open the page reads the sentence alone; a view shared by a link says neither. The home page says the same to whoever may open the page, when it
  asks for nothing else (`skeleton.md` R37). "Settings" has the same link at the top of "Profile", whatever
  the work items bear.

#### What it lists

- **R3.** When the page is shown, it has one row for each label that an open work item bears, and for each label that
  the profile holds in a key of § The meanings, even on no open work item, but for those that R9 takes out. A row gives
  the label, its number of open work items, and the meaning that the profile file gives it. Labels that differ by the
  case alone are one row, spelled as the most open work items bear it, since HERMES reads a state or a priority in any
  case. The rows with a meaning come first, that of the profile or one filled in by R5, in the order of the columns,
  then by number. The others are in the folded panel "Other labels (6)", by number; it is open when no row stands above
  it.

#### What one press does

- **R4.** When a person presses a circle, or the name beside it in a narrow window (R13), the label of the row takes
  this meaning and loses the one it had. The circles of a row are radio buttons of the browser: one is always filled,
  "None" for a label that means nothing to HERMES. A press sends nothing and needs no script, and the keyboard does the
  same.

#### What is filled in before any press

- **R5.** When the profile file says nothing yet of the steps, HERMES fills in the meaning of each label that has a
  usual name (§ The usual names) and marks its row "proposed"; the title of the mark says why, "Usual name of:
  Development". It does the same, apart, for the priorities. The file says something once it holds a word that R9 does
  not take out, or an empty list, which means "none". "Save" keeps a proposal as it keeps a press.
- **R6.** When a label has the usual name "Blocked" or "Bloqué" and the profile has no label for this meaning, its row
  stands among the first ones, on "None", marked "to choose". Under the rows, the page says what the meaning does:
  "Blocked: at each synchronisation, HERMES puts this label on the work items that wait for another one or for a
  request, and takes it off the others."
- **R7.** When two labels or more start with the same text up to a colon, such as `area: ` or `theme::`, and no row
  gives any of them a meaning, this prefix is one of the answers to "Which labels name a theme?", under the rows: a
  circle for each prefix, that of the profile included, with its number of labels and of open work items, and one for
  "None". One press chooses the theme of all its labels. While the file says nothing yet of the steps (R5), nor of the
  themes, the usual prefix that the most open work items bear is filled in. Without any such prefix, the page says
  "HERMES reads a theme from labels that start alike up to a colon, such as "area: web" and "area: api". Yours do not."

#### What "Save" does

- **R8.** When "Save" is pressed, `POST /settings/labels` changes in the profile file the keys of the labels whose
  choice differs from what the file says (§ The meanings), and leaves every other key as it is. It ends as the save of
  "Settings" does (`settings.md` R3, R4): the profile is checked before it is written, the former file is kept beside it
  as ".bak", and the page comes back with "Settings saved: restart HERMES to apply them." and, in the same cases, the
  button "Restart HERMES", followed by "What you saved waits for it. HERMES then comes back to "Settings"."
  - With several trackers that HERMES reads whole (`product.md` R1), the delivery trackers and the request trackers that
    have their history (`product.md` R77), what a tracker says goes in its `context` (`product.md` R5), and the
    others read what they did. A `context` cannot take a key out: one that goes and that the shared conventions hold
    leaves them, and goes in the `context` of each other tracker, which reads the same as before.
  - With one such tracker in the list, the shared conventions change, unless its `context` holds the key already.
- **R9.** When the profile holds words of the example that no work item bears, open or closed, the page names them above
  "Save", in four groups: the steps, "Blocked", the priorities and the themes. "Save" takes them out, even when nothing
  was pressed. A group with one word that a work item bears is the project's and stays whole, by the rule of
  `skeleton.md` R25; "Blocked" also stays when the steps do. Under the groups, the page says what follows them (R10):
  "The criteria State, Priority and Theme of "Categorise" go with them, or take the start that your labels share."
  - **For a tracker that is only followed**, a request tracker read whole (`product.md` R77), and for no other, the words of the product are
    judged by the same rule. A group of words that the shared conventions give, of which its `context` holds no key, and
    of which no work item of this tracker bears one, open or closed, is not its own.
  - The page then has no row for these words (R3), and fills in the usual names as if the file said nothing of the group (R5 to
    R7). One line above the rows says it: "The words of the product are left out here, as no request bears them:
    steps, blocked, priorities, themes.", with the groups that are left out.
  - "Save" writes a group only when something is chosen in it, a proposal included: what is chosen takes the place of the words of the
    product for this tracker (R8). "Blocked" is a state: chosen, it takes the place of the steps too. Without a choice,
    nothing is written for the group, no empty list either, and the names are proposed again the next time.
  - The criteria of "Categorise" stay those of the product.
- **R10.** When a save changes words that two other keys rest on, these keys follow, but for the last line of R9:
  - `dependencies.fallbackState`, the state given to a work item that is no longer blocked and has no other: when its
    label goes (R9) or is no step any more, the label of "Next to start" that the most open work items bear takes its
    place; without one, the key goes.
  - `categorisation.criteria`: when a group of the example goes, its criterion, "State", "Priority" or "Theme", takes
    the prefix that the labels chosen in its place share up to a colon; without one, or when it holds a space, which a
    criterion refuses, the criterion goes. A criterion that the team wrote stays.

#### When it cannot

- **R11.** When two labels are on the same priority, or two on "Blocked", `POST /settings/labels` saves nothing and
  answers 400 with the form as it was sent. The page starts with a notice of failure (`application-theme.md` R27),
  "Nothing was saved: "High" and "Urgent" are both on priority 1. Keep one.", where each label leads to its row.
- **R12.** When there is nothing to choose, the page says why in place of the form:
  - in the demo, "The demo has no settings to change.";
  - for a tracker that runs and that the file no longer lists, at this address and with this project, "The profile no
    longer lists this tracker.";
  - for a project never read, "Nothing was read yet: "Refresh", on the page "Work items", reads the project and changes
    nothing in it.", with the link (`feature-guide.md` R8).

  When HERMES reads several trackers whole (R8), the page is that of one of them: `GET /settings/labels?tracker=<name>`,
  the first one without a name. A line under its title names them all, "Tracker: app · lib", each with the link to its
  page, the request trackers last. "To do" and the home page lead to that of the tracker that they speak of (R2). A name that the product does not
  have answers 404.

  When the open work items bear no label, the page says "No open work item bears a label.", and "Save" still takes out
  the words of R9.

#### Its width

- **R13.** When the card of the rows is 76rem wide or more, as in a window of 1280 px, the rows are a table with one
  column for each meaning, whose header stays in view. In a narrower one, each label is a block: its name and its
  number, then each circle with its name beside it, on lines that wrap. From 360 to 1920 px the page does not scroll
  sideways, and a circle answers to a press on 24 px at least.

### Business rules and data

#### The meanings

| Column | What it means to HERMES | What "Save" writes |
|---|---|---|
| None | nothing | the label leaves the keys below |
| To draft requirements, To specify, Next to start, Development, Control and monitoring, To integrate, Integrated | a state: "To do" lists its work items in the queue of this name | `dependencies.workflowStates`, and the list of this queue in `workQueues.stateQueues` |
| Almost finished | a state where the development is over: the work item holds no other one back, and the forecasts count it as done | `dependencies.workflowStates` and `dependencies.nearFinalStates` |
| Other state | a state outside the queues above, such as "On hold": "To do" lists it in "Other states" | `dependencies.workflowStates` |
| Blocked | the label that HERMES itself puts on and takes off | `dependencies.blockedLabel` and `dependencies.workflowStates` |
| Priority 1 to 5 | a level, 1 the highest | `dependencies.priorityScale`, in the order of the levels |
| The prefix of the themes (R7) | each of its labels names a theme | `dependencies.themes`: the prefix, and its colons as the separator |

- **One meaning for a label.** A new one takes the label out of the keys of the former. A label that the profile holds
  in two of them, a state of "Control and monitoring" that is also near-final for example, shows "Almost finished",
  where "To do" puts it (`plan-order.md` R1), and keeps both until somebody presses another meaning.
- **The order of `workflowStates`**, from the least advanced to the most: "Blocked", "Other state", then the steps in
  the order of the columns. A new label goes after those of its meaning; the labels already there keep their order.
- **The levels are an order**: labels on 1, 3 and 4 are saved as three levels. The page has five columns for them, or as
  many as the scale of the profile or the names found ask for.
- **A label is written whole**, prefix included, as the tracker writes it.
- **What the page leaves**: every other key, word for word. The other words of the example stay too. The labels of the
  must-have, of the acceptance and of the report do nothing while no work item bears them; the label to arbitrate, the
  prefix of the versions, the people and the days off are named on the pages where they count (`skeleton.md` R25).

#### The usual names

Letters and digits alone are compared, without case or accents: "To do", "TODO" and "to-do" are one name. HERMES looks
for the whole label, then for what follows its last colon, when what precedes says the kind: "state", "status", "stage",
"step", "workflow", "état", "statut" or "étape" for a step; "priority", "prio" or "priorité" for a priority. So `Doing`,
`state: doing` on GitHub and `state::doing` on GitLab are the same name, and `area: testing` is none. Both languages are
read, whatever that of the profile.

| Meaning | In English | In French |
|---|---|---|
| To draft requirements | To draft requirements, Needs requirements | Exigences à rédiger, À rédiger |
| To specify | To specify, Needs spec, Needs decision, Specification, Analysis, Refinement | À spécifier, À décider, À analyser, À affiner, Spécification, Analyse |
| Next to start | Next to start, To do, Ready, Ready for development, Selected for development, Next, Planned | Prochains à démarrer, À faire, À démarrer, Prêt, Prochain, Planifié |
| Development | Development, Doing, In progress, In development, WIP, Started | Développement, En cours, En développement, Commencé, Démarré |
| Control and monitoring | Control and monitoring, Review, In review, Needs review, To test, In test, Testing, QA | Contrôle et suivi, Revue, En revue, À relire, Relecture, À tester, En test, À valider |
| To integrate | To integrate, To merge, Ready to merge | À intégrer, À fusionner |
| Integrated | Integrated, Merged | Intégré, Fusionné |
| Almost finished | Almost finished, Done, Finished, Completed, Resolved | Presque terminé, Fait, Terminé, Fini, Résolu |
| Other state | On hold, Paused, Waiting | En attente, En pause, Suspendu |
| Blocked, in sight and not filled in (R6) | Blocked | Bloqué |
| A priority, the highest first | P0 to P9, Priority 0 to 9; Critical or Urgent, High, Medium or Normal, Low, Lowest | Priorité 0 à 9; Critique ou Urgent, Haute ou Élevée, Moyenne ou Normale, Basse ou Faible |
| A theme, before the colon | theme, topic, area, domain, component, module, feature | thème, sujet, domaine, composant, module, fonctionnalité |

- **In French**, the feminine is read too: "Prête", "Terminée".
- **The priorities found are ranked, and their levels follow each other**: `P0`, `P1` and `P3` are on 1, 2 and 3.
  "Critical" to "Lowest" rank as 1 to 5. Of two labels of one rank, "Critical" and "Urgent" for example, the one that
  the most open work items bear is filled in; the other stays on "None".
- **Without a proposal, on purpose**: "Backlog", "New" and "Triage", which say that nobody has looked yet; "Blocker",
  "Major" and "Minor", which are a severity or a version as often as a priority; "Acceptance" and "Recette", which have
  queues of their own (§ Out of scope).

#### The path, click by click

A project of 49 open work items, 23 with the label `To Do` and 12 with `Doing`; the first refresh has just ended.

| Click | On | What shows |
|---|---|---|
| 1 | "To do", in the navigation | "None of the 49 open work items bears a state of the profile." and the link |
| 2 | "Say what your labels mean" | `To Do` on "Next to start" and `Doing` on "Development", both "proposed" |
| 3 | "Save" | "Settings saved: restart HERMES to apply them." and the button |
| 4 | "Restart HERMES" | HERMES restarts, then comes back to "Settings" by itself (`desktop.md` R13) |
| 5 | "To do", in the navigation | the queues "Next to start", 23, and "Development", 12 |

**5 clicks, 2 forms sent, no field filled**, for 10 clicks at most (#354). A name that HERMES does not know costs one
press: 7 clicks if it knew neither. A HERMES without window is restarted where it was started, in place of click 4.

### Errors and edge cases

| Case | What happens |
|---|---|
| **An existing profile** | Its words show with their meaning and their number. Nothing is filled in for the steps, the priorities or the themes that it already has (R5), and "Save" changes only what was pressed. |
| **Some words of the example are the project's**, `priority::1` for example | The priorities stay whole, without proposal. The steps are proposed, and those of the example go. |
| **GitLab, scoped labels** (`state::doing`) | Read by R5 and written whole. That a work item bears one label of a scope at a time changes nothing here. |
| **GitHub, plain prefixes** (`state: doing`) | The same. The prefix of the themes keeps its space, "area: ", so that the theme is "web", not " web"; "Categorise" gets the criterion "area:", which it reads the same. |
| **200 labels** | Those with a meaning, proposed or to choose are in sight, the others in "Other labels", the most borne first. "Save" sends the rows of the closed panel too. |
| **A product of several trackers** | One page for each tracker that HERMES reads whole, whose words go in its `context` (R8, R12). |
| **A tracker that is only followed** | Its page too, without the words of the product that no request bears (R9): its requests have the priorities that it says, in the list of its work items (`product.md` R48). Nothing is written in it. |
| **A label of the profile on no open work item** | Its row says 0, and keeps its meaning until somebody presses "None". |
| **A team without states** | It saves with "None" everywhere, and nothing is proposed again. The sentence of R2 stays on "To do", where every work item is in "To qualify". |
| **Nothing to change** | "Nothing was changed.": the file and its copy stay as they are. |
| **The labels or the file changed since the page was shown** | The choices sent go into the file as it is then: the last save wins, as on "Settings". |
| **Saved, not restarted yet** | This page shows what the file says; "To do" still reads the profile that runs. |
| **The file cannot be read, or written** | The sentences of "Settings"; nothing changes. |
| **Without the right, or from another site** | 403 (`roles-permissions.md` R10, `work-queues.md` R34). |

### Non-functional requirements

- **Speed**: with 10,000 work items in the cache, the page answers in under 1 s for 200 labels, and in under 2 s for
  1,000, the most that HERMES reads of a project (`providers.md` R2).
- **Without script**: everything on the page, the save included.
- **Accessibility**: the Tab key goes from one row to the next, and the arrows from one meaning to the next. A screen
  reader gives the label, its number and the name of the meaning. "Proposed" and "to choose" are words, not colours.
- **Privacy**: neither the labels nor the choices are written in a log.

### Success criteria

- R1: the title, the line, the rows of a cache of 49 open work items, and no request to the tracker
  (`LabelWordsPageTest.kt::listsTheLabelsOfTheOpenItems`, `LabelWordsPageTest.kt::asksTheTrackerNothing`); the right
  and the feature, by the tables of `LaunchTest.kt` and `FeaturesTest.kt`, which hold every address.
- R2: the sentence and its link, the sentence alone for a list of trackers, nothing where an item without state is
  ready nor once a work item bears a state (`ToDoPageTest.kt::leadsToTheLabelsWhileNoStateIsBorne`); the link of "Settings"
  (`SettingsPageTest.kt::leadsToTheLabels`); the path from
  "To do" to both queues (`LabelWordsPageTest.kt::goesFromTheFirstRefreshToBothQueues`).
- R3: the order of the rows, a label of the profile on 0 work items, two cases on one row, 200 labels with the others
  folded (`LabelWordsPageTest.kt::putsTheLabelsWithAMeaningFirst`, `LabelWordsPageTest.kt::foldsTheOthers`).
- R4: one group of circles for each row, one filled, every meaning once, no script
  (`LabelWordsPageTest.kt::givesACircleForEachMeaning`).
- R5: every name of § The usual names, in capitals, without accent, as `state: x` and as `state::x`; nothing for
  `area: testing`; the ranks of the priorities; nothing once the team has answered, an empty list included
  (`LabelWordsTest.kt::readsEveryNameOfTheTable`, `LabelWordsTest.kt::proposesTheUsualNames`, `LabelWordsTest.kt::ranksThePriorities`,
  `LabelWordsTest.kt::proposesNothingOnceTheTeamHasAnswered`).
- R6: "Blocked" in sight and on "None", with its sentence (`LabelWordsPageTest.kt::leavesBlockedToThePerson`).
- R7: the prefixes found, their numbers, the one filled in, the sentence without any
  (`LabelWordsTest.kt::findsThePrefixesOfTheThemes`).
- R8: each meaning, key by key, the order of the states, a level without gap, every other key as it was
  (`LabelWordsTest.kt::writesTheKeysOfEachMeaning`, `LabelWordsTest.kt::leavesTheOtherKeys`); the copy, the notice, the
  button, "Nothing was changed." (`LabelWordsPageTest.kt::savesAsSettingsDoes`); a form of 1,400 fields read whole
  (`LabelWordsPageTest.kt::readsAFormOfManyLabels`).
- R9: the words named are those taken out, and a group that a closed work item bears stays
  (`LabelWordsTest.kt::takesOutTheWordsOfTheExample`, `LabelWordsPageTest.kt::namesTheWordsItTakesOut`); for a tracker that is
  only followed, the words of the product left out, group by group, and written over by a choice alone
  (`LabelWordsTest.kt::leavesOutTheWordsOfTheProduct`, `LabelWordsTest.kt::writesNothingWithoutAChoice`), on its page and with nothing
  changed for the others (`LabelWordsPageTest.kt::saysTheLabelsOfAFollowedTracker`).
- R10: the fallback state and the three criteria, that follow, go or stay
  (`LabelWordsTest.kt::movesWhatRestsOnTheWords`).
- R11: two labels on one level, two on "Blocked" (`LabelWordsPageTest.kt::givesBackARefusedForm`).
- R12: the demo, a tracker that the file no longer lists, a project never read, no label
  (`LabelWordsPageTest.kt::saysWhyThereIsNothingToChoose`).
- R8, R12: the page of each tracker, its links and its labels, a save that changes one tracker and no other, one tracker
  in a list (`LabelWordsPageTest.kt::saysTheLabelsOfEachTracker`); the same for a request tracker read whole, beside one
  delivery tracker (`LabelWordsPageTest.kt::saysTheLabelsOfAFollowedTracker`).
- R8: the `context` and the shared conventions, key by key
  (`TrackerFileTest.kt::changesTheSharedConventionsOfOneTracker`,
  `TrackerFileTest.kt::changesTheContextOfOneTrackerOfSeveral`,
  `TrackerFileTest.kt::changesTheContextOfARequestTrackerReadWhole`).
- R13: each circle has its name in its cell, which the narrow layout shows (`LabelWordsPageTest.kt::namesEachCircle`);
  its widths by A1, since the demo, which the layout check opens, has no such page.
- The path: from the page that a first refresh ends on to both queues, through the links and the forms of the pages
  alone; the test counts the clicks, the forms sent and the fields filled, and fails above 10 clicks or with one field
  filled (`LabelWordsPageTest.kt::goesFromTheFirstRefreshToBothQueues`).

Acceptance:

- **A1.** Before the code is merged, the page is looked at in both languages, light and dark, at 360, 1200, 1280 and
  1920 px: nothing scrolls sideways.
- **A2.** The owner opens the page on a project of theirs and counts the labels filled in, and those filled in wrongly.
  The names that lack join § The usual names.

### Out of scope / deferred

- **The other words of the profile**, the must-have, the acceptance, the label of the report, the people: on "Settings".
- **A label that no open work item bears**: the page reads the cache, not the list of the labels of the project. It
  joins the page with its first work item.
- **Creating or renaming a label**: in the tracker, or on "Themes" for a theme.
- **Proposing a label for a work item**: #222. **The tips, which would name this page**: #339.

## 2. Technical solution

### Design

- `core/src/commonMain/kotlin/com/skohscripts/hermes/core/profile/LabelWords.kt`, pure: the meanings, and that of each
  label in a profile (R3); the usual names, a table of the code (R5, R6); the prefixes of the themes (R7); and the save,
  a function from the JSON of the file and the choices to the JSON to write, so that a key it does not know goes through
  word for word (R8 to R10).
- `ExampleWords.kt` also gives, for this page, the words of the example in the keys that `skeleton.md` R25 leaves out,
  by the same rule (R9).
- `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/LabelWordsPage.kt`: the two routes and the page. The write of
  `SettingsPage.kt`, its check, its copy and its move become a function that both call.
- `ToDoView.kt` and `SettingsPage.kt` get the link, `Features.kt` its line, `app.css` the table of circles and its
  blocks.
- It rests on #349: `priorityScale` may be empty and every key of `dependencies` has a default.

### Data model and migrations

None: the answers are the profile.

### Interfaces

| Route | Right | Answer |
|---|---|---|
| `GET /settings/labels` | `settings.admin` | 200, the page, or what R12 says |
| `POST /settings/labels` | `settings.admin` | 303 to the page; 400 (R11); 403; 404 in the demo and for a `tracker` that the product does not have (R12) |

Fields of the form, two for each row `<n>`: `label.<n>`, the label, sent as a value since Ktor does not read back a
space in the name of a field, and `meaning.<n>`, with `none`, `toDraftRequirements`, `toSpecify`, `nextToStart`,
`development`, `controlAndMonitoring`, `toIntegrate`, `integrated`, `almostFinished`, `otherState`, `blocked` or
`priority.<n>`; and `themes`, a prefix, or nothing for "None". A field or a value that the page does not offer is
ignored. No key of the profile, no right and no command is added.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R4, R11 to R13 | `LabelWordsPage.kt`, `app.css` | `LabelWordsPageTest.kt` |
| R2 | `ToDoView.kt`, `SettingsPage.kt` | `ToDoPageTest.kt`, `SettingsPageTest.kt` |
| R3, R5 to R7 | `LabelWords.kt`, `LabelWordsPage.kt` | `LabelWordsTest.kt`, `LabelWordsPageTest.kt` |
| R8 to R10 | `LabelWords.kt`, `ExampleWords.kt`, `SettingsPage.kt`, `core/product/TrackerFile.kt` (`conventionsOf`, `withConventions`) | `LabelWordsTest.kt`, `LabelWordsPageTest.kt`, `TrackerFileTest.kt` |

### Decisions and pitfalls

The choices of 2026-12-27, approved by the owner on 2026-12-28:

- **A page of its own, under "Set up", that "To do" leads to.** It serves once or twice, to the person who may change
  the profile. Rejected: a part of the form of "Settings", 22 windows long, which asks for words and shows no label; a
  step of the first start, when no label is known yet; a panel of "To do", which everybody reads every day.
- **A circle for each meaning.** Rejected: a list to unfold in each row, which takes two presses and hides the choices;
  a button that saves at once, since nothing is saved before "Save"; labels dragged into columns, which need a script.
  The price is 16 circles a row. Tried on a mock-up with the stylesheets of the application: the table fits at 1280 px
  in both languages, and Firefox loads 200 labels in 0.23 s, 1,000 in 0.9 s.
- **The usual names are filled in, not only pointed at.** The person checks instead of searching: with `To Do` and
  `Doing`, no press at all. Rejected: rows on "None" with a hint, one press more for each label; the list of names in
  the profile, one more key for something that serves once. A name is added with a line of the table and its test. On
  the open issues of the three repositories of the suite, read on 2026-12-27, the table knows `needs-spec` and
  `needs-decision`, both "to specify" in `product.md` too, and leaves `deferred` to a press.
- **Nothing is proposed once the team has answered.** A label left on "None" on purpose would come back filled in at
  each visit, and a "Save" made for something else would take it. Rejected: remembering each refusal, for which the
  profile has no place.
- **"Blocked" waits for a press.** This meaning makes HERMES write: at each synchronisation it takes the label off the
  work items that wait for nothing it knows. Rejected: filling it in as "Doing" is, since a team that puts it by hand,
  for a reason that HERMES does not see, would lose it there.
- **"Done" is "Almost finished"; "In review" is not.** An open work item marked "Done" is developed and waits to be
  closed. A review may send the work back, and a forecast that counts it as done would come too early. The example does
  count its review so: a team that wants it presses "Almost finished".
- **A theme is a prefix, chosen once for all its labels.** The profile holds one prefix, on which "Themes" builds its
  tree. Rejected: a label without prefix as a theme, "forecast" for example, which needs another form of the key and a
  change of every page that reads the themes.
- **The words of the example go by group**, by the rule of `skeleton.md` R25: who uses `priority::1` uses that scale,
  and `priority::4` is theirs even before a work item bears it; who uses `state::doing` keeps `state::blocked`, which
  HERMES puts on the first blocked work item. Rejected: word by word, which would cut the scale; a box to keep them,
  since who wants the words of the example has nothing to do here.
- **"Blocked" and "Other state" come first among the states.** The progress of a release weighs an open work item by the
  rank of its state (`forecast.md` R10): last of four, as in the example, a blocked work item is done at 4/5 there, and
  at 0 in its theme (`themes.md` R2). First, it weighs the least, and a label such as "Doing" beside it stays the state.
  Rejected: out of the list, since "Work items" would say that its state is missing (`backlog.md` R5).
- **"Save", then "Restart HERMES", as on "Settings"**, whose decision stands (`settings.md` § Decisions and pitfalls).
  Rejected: one button for both, which a HERMES without window could not have.
- **One page for each tracker of a product** (owner, 2026-12-30, #461; announced here on 2026-12-28 for later): the labels
  are those of one project, and so are their number and their meaning. Rejected: one page for all, where one label would
  need as many rows as trackers that read it another way.
- **A word that leaves one tracker stays for the others** (2026-12-30, #461): the shared conventions are laid under the
  `context` of a tracker, which can say another value of a key but not its absence. Rejected: a refusal that asks for a
  change by hand in the file; an empty value, which a label does not have.
- **The `context` as soon as two trackers read the shared conventions, whatever their roles** (2026-12-30, #461): one delivery
  tracker beside a request tracker read whole keeps its words there too, once this page is saved for it. Rejected: the shared conventions for
  that one, with their former words copied in the `context` of the other, a tracker that nobody opened.
- **A tracker that is only followed starts without the words of the product that it does not bear** (2026-12-30, #461): a profile of
  before the list of trackers has its words in the shared conventions, and the page of a Redmine opened on eight rows at 0, without a
  proposal, where the first priority was refused beside that of the product (R11). Rejected: the same for a delivery
  tracker, whose words are those of the product until it says otherwise; "None" pressed on each row.
- **The row of a label is named by its number**, its label sent as a value: Ktor does not read back a space in the name
  of a field.
- **Nothing is said to a profile that takes an item without state for one that is ready** (`product.md` R14).
- **A spec of its own, rather than R12 to R19 of `settings.md`.** "Settings" starts from the keys of the profile, this
  page from the labels of the project, with a vocabulary of its own. And `settings.md` is implemented: the checks
  compare it with the code, and refuse a requirement whose tests do not exist yet.

### Impacts on existing specs

- [`settings.md`](settings.md): R1 (the link at the top of "Profile"), R3 (the write that both pages call).
- [`work-queues.md`](work-queues.md): R22 (the sentence under the title of "To do").
- [`skeleton.md`](skeleton.md): R25 (the words that this page takes out in the keys that R25 leaves out).
- [`categorisation.md`](categorisation.md): R10 (with an empty list of criteria, which this page makes common, "The
  profile has no categorisation criteria.", as without the object, and no longer every work item "complete"); R3 (the
  prefix of the themes and that of their criterion compared without the space at the end).
- [`application-theme.md`](application-theme.md): R15 (the table of circles and its blocks), R28 (the bar of "Save").
- [`desktop.md`](desktop.md): R13 (the button on a second page, with the same way back).
- [`roles-permissions.md`](roles-permissions.md): the table of the rights names `/settings/labels`.
- [`feature-guide.md`](feature-guide.md): one feature more under "Set up", in the application and in
  `docs/about/features.md`.
- [`user-pages.md`](user-pages.md): `docs/about/use.md` § First start no longer says "write yours, or clear the box
  "present" of the sections you do not use". After the first reading, it says: "Open "To do" and press "Say what your
  labels mean". Check the meanings that HERMES proposes, press another circle where one is wrong, then "Save" and
  "Restart HERMES". The words of the example that your project does not use leave your profile."
