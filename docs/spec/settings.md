# Settings

_Role: the settings page: where the settings of an installation live, the form that changes the profile, the
secrets kept in the keyring, and the command that says what the keyring holds. Files covered:
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/SettingsPage.kt`. Tests: `SettingsPageTest.kt`,
`RolesPagesTest.kt`, `LaunchTest.kt`._

Status: the settings page, the secrets and the diagnostic implemented on 2026-12-19 (#155), the sentence of each
setting on 2026-12-22 (#203), the key no longer used on 2026-12-27 (#288), one press that saves all on 2026-12-27
(#346), what was refused at the top of the page on 2026-12-27 (#347), a secret that serves at once on 2026-12-27 (#348),
the link of a page to the setting that it lacks (R10) on 2026-12-27 (#349), what a token must be (a part of R5) on
2026-12-27 (#353), the boxes of the parts of each tracker (R14, #284), the tokens of several trackers (R16, #257) and
the address that a secret was given for (R17, R18, #257) on 2026-12-28, the form of a profile that lists its trackers
(R2, R10, R14, #461) on 2026-12-30, approved by the owner the same day with decision
[0024](../decisions/0024-a-tracker-is-added-from-the-settings.md) ("carte blanche").
The home page is `skeleton.md` R11. The profile, its keys and its checks are in `skeleton.md` and in the domain specs it
names; the roles are in `roles-permissions.md`.
Tickets: #23, #155, #203, #257, #288, #346, #347, #348, #349, #353, #461.

## 1. Business need

### Problem and goal

A profile describes an instance: its trackers, its labels, its milestones, its stakeholders. It is a file that
its owner edits by hand, and a wrong key is found at the next start, with the application stopped. The tokens
are stored from a terminal. The administrator wants to change a setting from the application, be told at once
what is wrong, and never lose the profile that worked. Each person wants to store their token without a
terminal, and to know what the keyring holds when a start fails. Whoever reads a setting wants to know what it
changes without opening a specification.

### Users and roles

- **The administrator** ("settings and roles") changes the profile.
- **Every person who has "own settings"** stores and clears the secrets of the installation they use.
- **The owner, from a terminal**, asks what the keyring holds.

### Requirements

#### The settings page

- **R1.** `GET /settings`, for "own settings", says where the settings live: the profile file and the data
  folder. It then shows, in this order, for "settings and roles", the trackers of a profile that lists them (R14); the
  secrets (R5); for "settings and roles", the profile (R2); the entry of the
  applications menu (`desktop.md` R5); and, for "settings and roles", the encryption of the installation
  (`encryption.md` R9, R11) and a link to the roles. One form holds all that its button saves: for "settings and roles"
  the secrets and the profile are one form, whose button is "Save the settings" (R3). In a demo, which has no profile
  file and no keyring, it says "The demo has no settings to change." and shows no form (CFG-01, CFG-02, CFG-29).
  Above the sections of "Profile", the form starts with the link "Say what your labels mean" (`label-words.md` R2).
- **R2.** The form of the profile has one section per part of the profile, in the order of the profile's keys:
  "General" for the keys of the first level, then one per object of the first level, each a folded panel of the
  theme (`application-theme.md` R11). Each key has one field,
  labelled by its key and filled with the value of the profile file: a text; a list of texts, one per line; a
  whole number; a choice among "default", "yes" and "no" for a key that is true or false; a choice among its
  values for a key that allows only some, where a list of such values is typed as any list. An object that the
  profile may leave out has a box "present", a word that a
  narrow window leaves whole, where the name of the object wraps: its keys are written only when the box is ticked, and
  an object with the box ticked and no key filled is written empty. A field left blank, or on "default", writes no key
  (CFG-01), but for a list that the profile must hold and that may be empty, `categorisation.criteria`: it is written
  empty, and its field is not marked "(required)" as those of the other keys that the profile must hold. A profile that
  lists its trackers in `product` (`product.md` R1) has the same form, without the keys that name a tracker,
  `deliveryTracker` and `requestTracker`: its trackers have a place of their own (R14). A save changes the other keys, and
  leaves `product`, the `context` of each tracker among it, word for word. The form of a profile that names one tracker,
  sent once the file lists them, or the reverse, answers 409 and leaves the file as it is: it would name a tracker twice,
  or drop the list. When the
  file, of either form, holds a key that HERMES no longer uses (`skeleton.md` R6), a text under "Profile" says so: what
  replaces the key, that a save takes it out (R3), and which version of WALL-E still needs it.
- **R3.** `POST /settings/profile`, for "settings and roles", builds a profile from the form and checks it as a
  profile is checked at start, then does what the form asks of the secrets (R5), whatever became of the profile (CFG-25,
  CFG-28).
  - *Without problem*, it keeps the file as it was under its name followed by ".bak", writes the new file in one move,
    without the keys that HERMES no longer uses, and says the sentence of R4, followed by "Secrets: 1 stored, 0
    cleared." when the form held a secret or a ticked box. A form that says what the file already says leaves the file
    and its copy as they are; without any secret either, the page says "Nothing was changed."
  - *When the address of the delivery tracker is that of web pages* (`providers.md` R47), it saves it all the same, asks
    the tracker nothing, and the notice goes on with "The address of the tracker is that of its web pages, not of its
    API. Write <address> in its place.", followed by a link to its field.
  - *With a problem*, it leaves the file as it is and answers 400 with the form as it was sent. The page starts with a
    notice of failure (`application-theme.md` R27), "Nothing was saved: 2 settings are refused.", then one line for
    each of these settings: its key, a link to its field, and what is expected there (`skeleton.md` R6); what is wrong in a tracker of the list leads to the
    trackers (R14). Each problem
    is under the field of its key too, and the sections that have one are opened. A page never sends a secret back, so
    those typed are stored all the same, and the notice becomes "The profile was not saved: 2 settings are refused.
    Secrets: 1 stored, 0 cleared." A number that is not one is a problem of its field, as any other.
  - *When the name of the profile changes*, the secrets that the keyring holds under the former name are copied under
    the new one, where the next start looks for them; an account that already holds a secret keeps it. A secret typed
    in the same form goes under the new name, whatever is there, and a box "Clear" clears the one of the former name.
    The former entry then leaves the keyring (R13), and the address of each secret follows it (R18).
  The page of the labels writes the file by the same check, copy and move (`label-words.md` R8).
- **R4.** A profile saved applies once HERMES restarts, a secret at once (R9), and so do the switch of learning, `learning.enabled`
  (`machine-learning.md` R1), and the two keys that say what the corrected dates learn from, `learning.unselected` and
  `learning.datesReach` (`machine-learning.md` R67), whose own sentences say it (R7). Under its heading, the page says: "What you save here applies once HERMES restarts. A token or
  a key serves at once." The
  notice of a save says "Settings saved: restart HERMES to apply them." while the file differs from the profile that
  runs or a secret waits (R9), and "Settings saved, and in use." otherwise (CFG-26). As long as something waits, the
  page of a HERMES started with a window has, on the machine itself, the button "Restart HERMES" under its notice, with
  "What you saved waits for it. HERMES then comes back to this page." (`desktop.md` R13). Without window, HERMES is
  restarted where it was started, and the page has no button. Neither has the one that a refused form comes back on
  (R3): a restart would lose what it holds.
- **R7.** Under the name of each key, before its field, the form says in one or two sentences what the key changes
  and what applies when it is left blank, on "default", or, for an object, left out. That of the address of the
  delivery tracker gives an example for GitLab and one for GitHub. The sentences follow the
  language of the profile (`work-queues.md` R35), and a screen reader reads the sentence of a key as the
  description of its field or of its box.
- **R8.** The profile sets the windows that the pages look back on and the length of their lists. Without a key, each
  keeps the value of the reference (FCS-35, BKL-09, QUE-02):

  | Key | Without it | Bounds | What it changes |
  |---|---|---|---|
  | `forecast.throughputWeeks` | 12 | 2 to 520 | the window of the team throughput, on every page that says it (`forecast.md` R2) |
  | `forecast.sampleWeeks` | 26 | 2 to 520 | the weeks that the cautious dates draw from (`forecast.md` R3) |
  | `backlog.staleDays` | 30 | 2 or more | the days without update after which an open item is stale (`backlog.md` R6) |
  | `backlog.listLength` | 20 | 1 or more | the length of the lists of stale items (`backlog.md` R6) and of stuck ones (`forecast.md` R23) |
  | `workQueues.dueSoonDays` | 30 | 0 or more | the days before a due date from which it comes before the priority; 0 switches the rule off (`work-queues.md` R5) |

  A page that names a window says the one of the profile.
- **R10.** When a page lacks a setting for what it shows, it says so, followed by "Settings", a link to the field of
  that setting for whoever may change it; the link leads to the box of the object around it when the profile leaves this
  object out, since the keys of a box that is not ticked are not written (R2). For a profile that lists its trackers, a key
  of `deliveryTracker` or of `requestTracker` leads to the trackers (R14). In a demo, which has no setting, the sentence
  stands alone. These pages are "To do" (`work-queues.md` R23), "Categorise"
  (`categorisation.md` R10), "Themes" (`themes.md` R4), "Links" (`links.md` R3) and "What HERMES sees"
  (`insights.md` R17); the table of the features and the
  home page lead to the same place (`feature-guide.md` R3). The line of "To do" on the work items that a label leaves
  out ends with this link too (`work-queues.md` R42).

- **R14.** For a profile that lists its trackers in `product`, the page starts with "Trackers", for "settings and roles",
  a form of its own: what each of the six parts does, one sentence each, then one group of boxes for each tracker of the
  product, request trackers included, in the order of the file, one box for each part (`product.md` R48), ticked as the
  file says or, without the key `parts`, as the role of the tracker says. The box of a part that the connector cannot
  feed is greyed, and the group says why in words: "HERMES reads this tracker one request at a time: it cannot feed the
  greyed parts." Its button is "Save the parts", a plain one, since the main one of
  the page saves the settings (`application-theme.md` R9). Under the form: "The address and the own settings of a tracker
  are changed in the key product of the file." A list that cannot be read has no such form: the page then says "HERMES
  cannot read the trackers of the key product: correct them in the file."
  - `POST /settings/parts`, for "settings and roles", changes the `parts` of the trackers in the file and nothing else:
    the other keys, known or not, those that HERMES no longer uses among them, keep their order and their values (the
    spacing of the file is that of a save of R3). A tracker whose boxes are those of its role gets no `parts` key; one
    whose boxes say what it already says, and are not those of its role, keeps what it wrote. A key `parts` that writes
    the parts of the role is taken out by the next press of the button.
  - The result is checked as a start reads the profile (`product.md` R48, R50), so a greyed part sent all the same, a
    tracker without any box, and the part `links` left to no delivery tracker of a product with a request tracker are
    refused: the file stays, and the page answers 400 as in R3, with the boxes as sent, each problem under its tracker and
    a link to it at the top. What is of no tracker in particular is said at the top alone.
  - The file before is kept, the notice and the restart are those of R3 and R4.
  - A form sent from another site is refused. A file that no longer lists trackers, or lists other names or another order
    than the form, or that no longer reads as a profile, answers 409 and stays as it is. A form that changes nothing in
    the file writes nothing.

#### The secrets

- **R5.** The page lists the secrets of the profile: the token of the delivery tracker, and the key of the request
  tracker when the profile names one. For each it says, under its name, "defined in the keyring", "given by the
  variable <name>" when the environment gives it, or "not defined", with what the keyring answered when it gave no
  secret; then a field that never shows the secret, a box "Clear", and, for a secret given for another address, the
  sentence of R17. Above them, a sentence that a token field reads
  as its description says what to create: "The token is a personal access token: one of GitLab with the scope "api", or
  a fine-grained one of GitHub with the permission "Issues" on the repository, to read, or to read and write if HERMES
  is to write there.". A save stores in the keyring each secret typed,
  without the white space around it (`skeleton.md` R8), deletes from it each secret whose box is ticked, and leaves the
  others. It says the sentence of R4, then "Secrets: 1 stored, 0 cleared.", or "Nothing was changed."; when the keyring
  refuses, the notice is one of failure that says "1 secret was not changed, the keyring
  refused: <its answer>." before what was saved, and what could be saved is. The secrets are in the form of the profile
  when the page shows one (R1, R3). Otherwise, for "own settings" alone or for a file that cannot be read, they have a
  form of their own, with one button, "Save the secrets", and
  `POST /settings/secrets`, for "own settings". The accounts are those of the name that the profile file gives, which
  the next start reads. A secret is never written to a file by HERMES (CFG-03, CFG-10, CFG-27).
- **R9.** A secret that the page stores serves at once: the next refresh, the next synchronisation and every page take
  it, HERMES reads the project by itself with a new token (`storage.md` R28), and one that the page clears serves no
  more. HERMES uses at once what its next start would use for the tracker that it runs with, and nothing else:
  - *a secret typed for another tracker waits*: while the file names another one than HERMES runs with (another
    provider, address or project for the token, another address for the key), and when the profile that came with the
    secret was refused. It serves once HERMES restarts, or from the save after which the file names the tracker that
    runs, but never at another address than the one that it was typed for (R17);
  - *a secret that a variable gives* stays the one that serves (`skeleton.md` R8), whatever the page stores.

  While a secret waits and no other serves, HERMES does not ask for it again. The home page says "The token of the
  delivery tracker is stored, and HERMES uses it once it restarts.", the pages of the links and of the synchronisation
  "The key of the request tracker is stored, and HERMES uses it once it restarts.", and a refresh "the token is stored,
  restart HERMES to use it" (`providers.md` R5).

- **R12.** When the keyring refuses a secret typed, the notice of R5 goes on with "To do without the keyring, quit
  HERMES and start it with the variable <name> set.", which names the variable of each secret refused: that of the
  delivery tracker (`skeleton.md` R8), that of the request tracker (`links.md` R7), or both. A box "Clear" that is
  refused names none.
- **R13.** When a secret follows a change of name (R3), HERMES deletes the entry under the former name once it reads
  the same secret back under the new name, with the same address (R18). When the new account holds another secret, or
  cannot be written or read, the former entry stays.

- **R16.** With several delivery trackers (`product.md` R6), the page asks for the token of each, in the order of the
  profile: "Token of <name>", then, under it, "<project> (<address>)" and where the secret comes from (R5). A token typed
  goes to the account of this name. It serves at once the tracker that has this name while HERMES runs, if the file still
  gives it the same provider, address and project, and no other one (R9). So, whatever the file changes meanwhile, an
  address, a name or the order of the list, a token reaches neither the former address of its tracker nor another tracker.
  - The form sends the project and the address back with each token. When the file gives others by then, the token was
    typed for a tracker that the page no longer shows: it is not stored, and the notice, one of failure, says "The profile
    gives another address since this page was shown, so the token typed was not stored: <names>. Check the address, then
    give the token again."
  - A token is stored under a name, with the address that it was given for. When the file gives this name another address,
    or gives two trackers the name of each other, the next start sends the token nowhere (R17).
- **R17.** A stored secret goes only to the address that it was given for. HERMES keeps this address beside the secret, in
  an entry of the keyring of its own, whose account is that of the secret followed by "/address": the address of the API
  and the provider, as "https://gitlab.example.com/api/v4 (gitlab)". Another provider, scheme, host, port or path is
  another address. The case of the host, the port that the scheme implies and the slashes at the end change nothing, and
  neither does another project. When the profile gives another address, HERMES makes no request with
  this secret, whatever asks for one: a page, a reading that HERMES starts by itself, a synchronisation, a learning
  source. It reads the other trackers. It says so, and what repairs it:
  - the page "Settings", under the secret, and the home page and the page "Features", for whoever has "own settings" and
    never in a shared view, with a link to the secrets: "Token of the delivery tracker: given for <address>, while the
    profile says <address>. HERMES sends it nowhere. Check the address, then give it again.", or "Token of <name>: …", or
    "Key of the request tracker: …", which the pages of the links and of the synchronisation say too;
  - for the others, these two pages say "The key of the request tracker was given for another address: HERMES reads none
    of its requests.", without the addresses. The message of a refresh, which any role may read, does not hold them either
    (`providers.md` R5, R46);
  - a start, on the error output: "the token for the delivery tracker of profile <name> was given for <address>, and the
    profile says <address>: HERMES sends it nowhere. Check the address, then give it on the page "Settings", run
    `hermes token set` or set HERMES_DELIVERY_TRACKER_TOKEN", with the name, the command and the variable of the secret
    (`product.md` R6, `links.md` R7). `hermes shadow` says it and stops (`providers.md` R33);
  - the diagnostic (R6), at the end of the line of the secret: ", given for <address>, while the profile says <address>:
    not sent".

  A secret given again on the page serves at once, as any other (R9). Once the profile gives the former address again,
  the secret serves at the next start, without being given again. A secret that a variable gives is given at each start:
  it has no address, and nothing of this applies to it.
- **R18.** The address kept with a secret is the one that the person had in front of them: that of the form sent, saved or
  refused, or that of the profile for `hermes token set`. A form that has no field for the address, that of the secrets
  alone (R5) or that of a profile that lists its trackers (R2), sends back the one that the page was shown with.
  - *There is none to keep* while the address is not that of the API of a tracker: that of the example, one that is
    refused, or one of web pages (R3). The secret then takes the address of the profile at the first save or the first
    start that finds one, and nobody types it twice.
  - *A secret of an older version* has no address either. The first start that takes it from the keyring keeps the address
    that the profile has then, and sends it as before. An older HERMES still finds each secret: its entry keeps its account
    and its value.
  - *A keyring that refuses the address* loses no secret: this one is stored, and serves. The notice of the page, one of
    failure, says "1 secret was stored without the address that it is for, the keyring refused: <its answer>. After a
    change of address, give it again.", `hermes token set` says on the error output "the keyring did not keep the address
    that it is for: <its answer>", and so does a start, after the name of the secret, before it tries again at the next one.
  - The address leaves the keyring with its secret (a box "Clear"), and follows it under another name of the profile (R3,
    R13).

#### The diagnostic

- **R6.** `hermes --check-keyring [--profile PATH]` starts nothing. It prints the profile file, whether the
  variable of the session bus is set, then for each secret of R5, and for the token of each delivery tracker of a
  product (`product.md` R6), one line: "given by the variable <name>",
  "present in the keyring (<n> characters)", the white space around it not counted, or "not in the keyring" with what
  the keyring answered. It never
  prints a secret, and exits 0, or 2 when the profile cannot be read (CFG-04). On an encrypted installation it adds
  the line of the passphrase (`encryption.md` R17).

### Business rules and data

- **The keys, their kinds and their checks** are the rule table of the profile (`skeleton.md` § Business rules
  and data): the form is drawn from it, so a key added to the profile has its field.
- **The keys of the learning base** are those of `machine-learning.md` § Settings, in the section "learning" of the
  form: `record` turns the record of the history off, `excluded` keeps a project out of it, `sources` lists the other
  projects read for it, `comments` keeps the comments out, `backupDays` and `backupWeeks` say which automatic copies
  are kept, `unselected` and `datesReach` say what the corrected dates learn from, which the page "Training" saves too,
  in a profile that lists its trackers as well (`machine-learning.md` R67), and `load`, `loadWeeks` and `loadShares` turn on the page
  "Load", say how many weeks it covers and who does not work full time (`machine-learning.md` R33, R34). The sentence of each (R7) says what is
  recorded and what its absence means; the learning page shows what the base holds (`machine-learning.md` R35).
- **The file written** is JSON, indented, its keys in the order of the rule table; those of a profile that lists its
  trackers keep the order of the file, a new one at the end.
- **The accounts of the keyring** are those of `skeleton.md` R8, `product.md` R6 and `links.md` R7, each with that of its
  address (R17).

### Errors and edge cases

- **The profile file changed by hand while the page is open**: the form sent replaces it; the copy ".bak" holds
  what it replaced.
- **The profile file cannot be written**: it stays as it is and the page says why at its top, with the form as it was
  sent; the secrets typed are stored all the same (R3).
- **No keyring** (no Secret Service): the page says what the keyring answered next to each secret, and storing fails
  with the same answer, while the profile is saved all the same (R5); the environment variables stay the way to run
  without a keyring. A secret that the keyring refuses names its variable (R12).
- **A secret changed while HERMES reads a tracker**: the requests that are left take the new one. Without any, the read
  stops and says so (`providers.md` R5, R20).
- **The entry of the address cannot be read while the secret can**: it counts as absent, since the keyring of the system
  answers the same for both (§ Decisions).
- **A secret stored from a terminal while HERMES runs** (`skeleton.md` R9): it serves at the next start, the only moment
  when HERMES reads the keyring to use it.
- **The profile file changed by hand into one that cannot be read**: the page says why (R1) and has no button to restart
  (R4), since HERMES would not start again.
- **A form sent from another site** is refused (`work-queues.md` R34).

### Non-functional requirements

- **Security.** The address that a secret was given for is shown on the page "Settings", to whoever has "own settings"
  and on the terminal, never in a shared view, a notice or the history (R17). No page, no message and no line of the
  diagnostic shows a secret or its beginning; a secret
  typed travels in the body of a form only, and its field asks the browser not to fill in a password it knows
  (`autocomplete="new-password"`), such as the one of the sign-in page. The profile file that a save writes is for its
  owner alone to read (rights 600).
- The form asks nothing of a tracker.
- **Accessibility.** Each field has its key as its label and its sentence as its description (`aria-describedby`). The
  link to a field that is refused leaves both in sight above it.

### Success criteria

- R1: the page of a profile file, its two paths, and the page of a demo
  (`SettingsPageTest.kt::showsTheSettings`); the order of its parts, for a profile with a form and for one without
  (`SettingsPageTest.kt::ordersThePage`).
- R2: the fields of each kind with the values of the example profile, the sections and the boxes; the example
  profile sent back as the form shows it gives the same profile
  (`SettingsPageTest.kt::showsTheSettings`, `SettingsPageTest.kt::savesTheProfile`); for a product, a
  field for every key but those that name a tracker, the list and the order of the keys as they were, a problem in a
  context that leads to the trackers (`SettingsPageTest.kt::changesTheRestOfAProduct`), and each form refused for the
  other kind of profile, the file untouched (`SettingsPageTest.kt::keepsEachFormForItsProfile`); the list that may be
  empty, saved so from a blank field, and the keys that a blank field leaves out, whose defaults apply
  (`SettingsPageTest.kt::savesAnEmptyList`); a list whose values are known, typed as any list
  (`SettingsPageTest.kt::typesAListOfKnownTexts`).
- R2, R3: a key no longer used, named with what replaces it for both forms of the profile, left out by a save and
  kept in the copy (`SettingsPageTest.kt::leavesOutAKeyNoLongerUsed`).
- R14: the boxes of each tracker, ticked, greyed with the reason, and the sentence of a list that cannot be read
  (`SettingsPageTest.kt::showsTheBoxesOfTheParts`); only the parts changed, the order kept, the file read again with the
  same trackers, nothing written for the same boxes (`SettingsPageTest.kt::savesTheParts`); a greyed part, no box and
  what a start would refuse, refused (`SettingsPageTest.kt::refusesParts`); another site, a file changed meanwhile
  (`SettingsPageTest.kt::keepsThePartsForItsFile`); HERMES restarted with what the boxes saved
  (`product.md` R50, `ProductLaunchTest.kt`); nothing of it for a role without "settings and roles"
  (`RolesPagesTest.kt::keepsThePartsFromOwnSettings`).
- R3, R4: a key changed, an object added empty and one removed, the copy kept; the refusals counted at the top of the
  page, each with a link to its field, the file untouched; a file that cannot be written
  (`SettingsPageTest.kt::savesTheProfile`).
- R3: the form of a profile that lists its trackers, saved and refused
  (`SettingsPageTest.kt::changesTheRestOfAProduct`).
- R3: the address of a project typed for that of the API, saved, with what to write in its place, and the address of the
  API, with nothing more (`SettingsPageTest.kt::saysWhatToWriteForTheAddressOfWebPages`).
- R3, R5: one press for a change and a secret; a secret alone, which leaves the copy; nothing changed; the secrets
  stored when the profile is refused, and the profile saved when the keyring refuses
  (`SettingsPageTest.kt::savesAllInOnePress`).
- R7: a sentence for every key of the rule table and for no other, in both languages, tied to its field or its box; the
  two examples of an address of the API; the text that applies to each blank word of the steering block and of the
  blocked-by section is the code's own (`SettingsPageTest.kt::saysWhatEachSettingIsFor`).
- R10: the sentence of each page with its link, to the field or to the box around it, or to the trackers of
  a profile that lists them, and without it for a role that may not change the settings and for a demo
  (`CategorisationPageTest.kt::leadsToTheSettingItLacks`, `ThemesPageTest.kt::leadsToTheSettingItLacks`,
  `LinksPageTest.kt::leadsToTheSettingItLacks`; those of "To do" in `work-queues.md` R23).
- R8: the value of each key, its default and its refusal (`ProfileTest.kt::readsTheWindowsOfThePages`); the pages that
  use and name them (`BacklogPageTest.kt::followsTheWindowsOfTheProfile`,
  `MilestonesPageTest.kt::saysTheWeeksOfTheProfile`, `ToDoPageTest.kt::switchesTheDueDatesOff`).
- R5: the three states, what the token must be, a secret stored, cleared and left, the white space around it, the
  keyring that refuses, and no secret in any page
  (`SettingsPageTest.kt::keepsTheSecrets`); one button for an administrator, and one for "own settings" alone
  (`RolesPagesTest.kt::givesOneButtonToSaveTheSettings`).
- R4: what the dates learn from and the switch of learning serve at once, and another change of the same save waits
  (`SettingsPageTest.kt::usesTheSelectionAtOnce`).
- R4, R9: a secret that serves at once, one for another tracker and one of a refused profile that wait, the save after
  which they serve, one cleared, one that the keyring refuses, one that a variable gives, and the sentence of each save
  (`SettingsPageTest.kt::usesASecretAtOnce`).
- R4: the button to restart, with a window only, while what was saved waits, and gone once the file is again the profile
  that runs or cannot be read, and on the page of a profile that was refused (`SettingsPageTest.kt::offersToRestart`).
- R9: the started application, which reads by itself with a token just stored; a refresh with it, without, and with one
  that waits (`LaunchTest.kt::readsWithATokenJustTyped`); what the home page and the page of the links say
  (`HomePageTest.kt::saysThatTheTokenWaits`, `LinksPageTest.kt::takesAKeyStoredWhileItRuns`). That the connectors ask at
  each request is `providers.md` R3 and R19.
- R3, R5: the secrets of a profile saved under another name, one typed afterwards, and an account that holds another
  (`SettingsPageTest.kt::keepsTheSecretsOfARenamedProfile`).
- R16: the fields, the accounts and what serves at once (`SettingsPageTest.kt::asksForTheTokenOfEachTracker`); another
  order, address and name, two names exchanged, one tracker instead of several and back, a file that cannot be read and a
  page shown before the change (`SettingsPageTest.kt::sendsNoTokenToAnotherTracker`); a start after the names of two
  trackers were exchanged (`AddressTest.kt::sendsNoTokenToTheTrackerThatTookItsName`).
- R17: what is one address and what is another (`TokenTest.kt::tellsAnAddressFromAnother`); no request received by a
  tracker that has another port than the one that the token was given for, with the start, the readings of HERMES itself,
  a refresh, a reading of the history, a synchronisation and `hermes shadow`, then its requests once the token is given
  again, without a restart, and what a role without "own settings" and a shared view read
  (`AddressTest.kt::sendsNothingToAnotherAddress`); the same for the key of the request tracker
  (`AddressTest.kt::sendsNoKeyToAnotherAddress`); two trackers whose names are exchanged, one alone whose address changed
  (`AddressTest.kt::sendsNoTokenToTheTrackerThatTookItsName`); the home page for several trackers
  (`HomePageTest.kt::saysForWhichAddressATokenWasGiven`); the page and the diagnostic
  (`SettingsPageTest.kt::saysForWhichAddressASecretWasGiven`, `LaunchTest.kt::checksTheKeyring`); the key of the request
  tracker on its page (`LinksPageTest.kt::saysThatTheKeyIsForAnotherAddress`).
- R18: a token of an older version, which the first start sends as before, then only there
  (`AddressTest.kt::sendsNothingToAnotherAddress`), with a keyring that throws for an entry that it does not have, and one that refuses the
  address (`TokenTest.kt::keepsTheAddressOfATokenOfAnOlderVersion`); `hermes token set`
  (`TokenTest.kt::storesTheAddressWithTheToken`); the address of the form, of the example, refused, of web pages and of a
  page shown before the change, the change of name, "Clear" and the refusal of the keyring
  (`SettingsPageTest.kt::keepsTheAddressOfASecret`).
- R12: the variable named for the delivery token, for the request key and for both; none for a refused "Clear"
  (`SettingsPageTest.kt::namesTheVariableWhenTheKeyringRefuses`).
- R13: the former entry gone once its copy is read back, and kept when the new account holds another secret or
  cannot be written (`SettingsPageTest.kt::keepsTheSecretsOfARenamedProfile`).
- R6: the lines of the diagnostic for each state, without any secret (`LaunchTest.kt::checksTheKeyring`).

### Out of scope

- **Applying the profile without restart** (CFG-26): see the decisions; the page restarts HERMES (R4).
- **A file that keeps a secret when no keyring exists** (CFG-03): see the decisions.
- **Older setting names, the `.env` file and a database in the launch folder** (CFG-05, CFG-30, CFG-31,
  CFG-32): dropped (`docs/inventory/settings.md` § Decisions); what a reference settings file needs is done once
  at the cutover.
- **The home page** (CFG-12, CFG-33) is `skeleton.md` R11, which links to the documentation site instead of
  rendering the README (CFG-34, its decisions).
- **The navigation that folds and remembers the scroll** (CFG-35): the scroll is `application-theme.md` R6; the
  navigation is a bar that wraps and does not fold (its § Out of scope).
- **The number of trials of a forecast** (a part of FCS-35): fixed at 10,000. Fewer make the dates less sure and nobody
  waits for them (`forecast.md` § Business rules and data).
- **The log level** (the first half of PRV-12): fixed at "warn", so that no request header, and no token with it, is
  ever written in a log (`skeleton.md` § Business rules and data, "Logs").
- **The proxy and the certificates of a company network** (PRV-11, PRV-18): they are not keys of the profile nor
  fields of this page; the application follows the variables of its environment (`providers.md` R30).

## 2. Technical solution

### Design

`app`, `SettingsPage.kt`: `fieldValue`, what a field shows for a key of a profile; `profileOf`, the profile that
a form describes, as JSON; `settingsPage`, the page, its form and, in `Keyring.save`, what a form asks of the secrets
with the words of the notice, for the two routes; `checkKeyring`, the lines of R6. The form and its reading both walk
`PROFILE_RULES`, so they cannot differ on a key. `Keyring` (`Token.kt`) gains `delete`. `LiveSecret` (`Token.kt`) is a
secret while HERMES runs: the connectors, built once, are given its `give` and ask for it at each request.
`Keyring.save` keeps in it what it stored in the keyring, and lets it serve when the file names the tracker that runs
(R9) at the address that the secret was given for (R17). `Given` (`Token.kt`) is a secret read from the keyring with its
address, which `Secret.address` compares with that of the profile and `Secret.kept` gives for a new one (R18): both are
read with the parser of URL of the connectors, so that no text means one host here and another there. `settingHelp` gives the sentence of a key, `settings.help.<key>` in the two catalogues (R7); the names that a
value holds between braces, such as `{id}`, are arguments of the sentence, as braces mean something in a pattern. A key
no longer used has its own, `settings.retired.<key>` (R2).

### Data model and migrations

None: the profile file, its copy ".bak" next to it, and the keyring, where each secret has a second entry for its address
(R17). There is nothing to migrate: a secret without this entry gets it at the next start (R18).

### Interfaces

| Interface | Detail |
|---|---|
| `GET /settings` | The page (R1, R2, R5). |
| `POST /settings/profile` | Fields `v:<key>`, the value of a key, `has:<key>`, the box of an optional object, `listed`, sent by the form of a profile that lists its trackers, and those of `POST /settings/secrets` (R2, R3, R5). |
| `POST /settings/parts` | Fields `tracker`, one for each tracker of the form, and `parts:<name>`, one for each box ticked (R14). |
| `POST /settings/secrets` | Fields `token`, `requestKey`, and the boxes `clear:token`, `clear:requestKey` (R5); with several trackers `token:<name>`, `clear:token:<name>` and `for:token:<name>` (R16); `v:deliveryTracker.provider`, `v:deliveryTracker.apiUrl` and those of `requestTracker`, the addresses that the page was shown with (R18). |
| `hermes --check-keyring [--profile PATH]` | The diagnostic (R6). |

### Traceability

| Requirement | Code | Tests |
|---|---|---|
| R1 to R5 | `SettingsPage.kt`, `Token.kt` | `SettingsPageTest.kt`, `RolesPagesTest.kt` |
| R14 | `SettingsPage.kt` (`partsForm`, `withParts`), `core/product/Product.kt` (`trackerBoxes`), `Features.kt` | `SettingsPageTest.kt`, `ProductLaunchTest.kt`, `RolesPagesTest.kt`, `FeaturesTest.kt` |
| R12, R13 | `SettingsPage.kt` (`Keyring.save`, `carry`), `messages.properties`, `messages_fr.properties` | `SettingsPageTest.kt` |
| R9 | `Token.kt::LiveSecret`, `SettingsPage.kt`, `Main.kt`, `HomePage.kt`, `LinksPage.kt`, `SyncPage.kt` | `SettingsPageTest.kt`, `LaunchTest.kt`, `HomePageTest.kt`, `LinksPageTest.kt` |
| R8 | `Profile.kt` (`ForecastSettings`, `BacklogSettings`, `WorkQueueSettings`), `ReleasePages.kt`, `BacklogPage.kt`, `ToDoPage.kt` | `ProfileTest.kt`, `BacklogPageTest.kt`, `MilestonesPageTest.kt`, `ToDoPageTest.kt` |
| R10 | `SettingsPage.kt` (`settingLink`), `ToDoView.kt`, `CategorisationPage.kt`, `ThemesPage.kt`, `LinksPage.kt`, `Features.kt` | `ToDoPageTest.kt`, `CategorisationPageTest.kt`, `ThemesPageTest.kt`, `LinksPageTest.kt`, `FeaturesTest.kt` |
| R7 | `SettingsPage.kt::settingHelp`, `messages.properties`, `messages_fr.properties`, `app.css` | `SettingsPageTest.kt::saysWhatEachSettingIsFor` |
| R16 | `SettingsPage.kt` (`Secret`, `tokenOf`) | `SettingsPageTest.kt`, `ProductLaunchTest.kt` |
| R17, R18 | `Token.kt` (`Given`, `LiveSecret`, `resolveToken`, `resolveRequestKey`), `SettingsPage.kt` (`Secret`, `Keyring.save`, `carry`), `Main.kt`, `Features.kt`, `FeaturesPage.kt`, `LinksPage.kt`, `Advice.kt` | `TokenTest.kt`, `AddressTest.kt`, `SettingsPageTest.kt`, `HomePageTest.kt`, `LinksPageTest.kt`, `LaunchTest.kt` |
| R6 | `SettingsPage.kt`, `Main.kt` | `LaunchTest.kt` |

### Decisions and pitfalls

- **A form drawn from the rule table**, not a page written key by key: the profile has some ninety keys, and
  each domain adds its own. A key added comes with its field, and a test fails until it has its sentence (R7).
- **One form and one button for all that the page saves** (2026-12-27, #346): the secrets and the profile had a form
  each. Whoever typed a token and pressed the button of the profile, the blue one, lost the token without a word, and
  needed 3 restarts to read a first project, or 1 at best. The menu entry and the encryption stand under the form,
  since their buttons load the page again and lose what is typed. Rejected: two forms and a script that warns, as a
  page works without script; the former order, with the fields of the secrets tied to the form of the profile by their
  `form` attribute, since those buttons would stand between the two.
- **The order of a save** (2026-12-27, #346): the file first, as the accounts follow the name it gives; then the
  secrets ticked are cleared under the former name, the others follow the name, and those typed are stored under the
  new one. Each secret is tried by itself, so that one refusal does not lose the other. The key typed for a request
  tracker that the same save takes out of the profile is stored where it was.
- **The former entry of a renamed profile is deleted** (2026-12-27, #351): it left two copies of a token in the
  keyring. The accounts are keyed by the name of the profile alone, so another installation that had the same name
  loses that entry too and asks for its token; a profile file put back under its former name (the ".bak" copy) does
  as well. Set aside: keeping it, and telling the person to delete it by hand.
- **A secret typed is stored even when the profile is refused** (2026-12-27, #346): the page that comes back cannot hold
  it, and it would have to be typed again after each refusal. "Nothing was saved" is said only when nothing was.
- **A form that says what the file says leaves the file** (2026-12-27, #346): whoever stores a token sends the whole
  form, and writing the same profile again would replace the copy ".bak", the only way back. The form of a file that
  holds a key no longer used differs from it, so a press for a token alone takes that key out too (R2).
- **The notice counts the settings and not the problems** (2026-12-27, #347): a list with three wrong lines is one field
  to correct, with one link.
- **A blank list is written `[]` when the profile must hold it and may hold it empty** (2026-12-27, #347): it wrote no
  key, and the check refused a profile that the page had no way to correct. Rejected: making these keys optional,
  which changes the format of the file for a matter of form. Reopened for the two lists of `dependencies` the same day
  (#349), for a matter of substance: a short profile leaves them out (`dependencies.md` R46). The rule holds for
  `categorisation.criteria`, without which the object would say nothing.
- **"new-password" on the fields of the secrets** (2026-12-27, #346): browsers do not follow "off" on a password
  field, and the password of the sign-in page, filled in without a word, would be stored as the token at each save.
- **The windows are keys of the profile, each in the object of what it changes** (2026-12-26, #276), as the reference
  had them as settings. The weeks and the days start at 2: a window of one week measures the week, not the pace of the
  team.
- **A sentence under each key, and the names of the keys kept** (owner, 2026-12-22, #203): this reopens the choice
  of 2026-12-19, fields labelled by their keys without a word of help. After the first real use, nothing said what a
  setting was for; the names stay, as they are those of the file and of the specs.
- **The schema of the profile does not carry the sentences** (2026-12-22, #203): it would be a third copy of each, in
  one language only, to keep equal to the catalogues. Who edits the file by hand reads them on the page, and the full
  rules in the spec of each domain. To revisit if the file is again edited by hand more often than the form.
- **The profile applies at the next start**, where the reference applied it at once: the pages are built from the
  profile read at start, and rebuilding them while requests run is not worth a setting changed once a month. Since
  2026-12-27 (#348) the page restarts HERMES itself: whoever had saved had to press "Quit", find HERMES again in the
  menu of their desktop, and come back to the page.
- **The button to restart stays while something waits** (2026-12-27, #348), where the notice of a save is shown once:
  whoever looks at another page first would have to save again to find it. It is a plain button, since the main one of
  the page saves (`application-theme.md` R9).
- **A secret serves at once** (2026-12-27, #348; reopens the decision above, which held for secrets too): whoever had
  just given a token was asked for it again by the home page and by the refresh, until they found that HERMES had to
  stop. The connectors ask for their secret at each request, so nothing is built again. Rejected: connectors built again
  at each save, which every page holds; the keyring asked at each request, hundreds of times for one refresh.
- **A secret typed for another tracker waits** (2026-12-27, #348): at a first start, the token is typed on the form that
  changes the address too, while HERMES still runs with the address of the example. Used at once, it would leave for the
  wrong tracker, at the page that follows the save, since HERMES reads by itself (`storage.md` R28). A profile that is
  refused says nothing sure of the tracker, so what came with it waits as well.
- **No file ever holds a secret.** The reference fell back on its settings file when the keyring refused; here
  the environment variables are the way without a keyring (`skeleton.md` R8), and a secret in clear on the disk
  is not written for convenience.
- **The secrets follow the name of the profile, and stay under the former one too** (2026-12-26, #295): a first start
  gives the name "example", which most people change on the same page as they type their token; the next start would have
  found none. Copied and not moved: the copy ".bak" and another installation of the same name still find theirs.
- **One sentence says the scope for both trackers** (2026-12-27, #353): the token is typed on the form that also says
  which tracker it opens, and the first profile says GitLab. Rejected: the sentence of the provider in the profile,
  which would tell whoever is about to write "github" to create a token of GitLab.
- **The address is an entry of the keyring of its own** (owner, 2026-12-28, #257): a token stored under a name alone went
  to whatever address the file gave this name at the next start, by hand or with a profile received from somebody else.
  Rejected: the address in the value of the secret, which an older HERMES would send as a token; a table of the local
  database, which another data folder or a deleted one does not have, while the keyring still has the token.
- **The secret is stored before its address, and copied after it** (2026-12-28, #257): a keyring that stops in between
  then leaves a new token with a former address, which is asked for again, and never a former token with a new address.
  Under a new name, where there is no secret yet, the address goes first, since a token copied alone would take the
  address of the next start.
- **An address that cannot be read counts as none** (2026-12-28, #257): the library answers with one exception for an
  entry that is missing and for a keyring that fails, and every token of an older version lacks this entry. The token was
  read from the same keyring just before. Rejected: refusing the token, which every update would have to type again.
- **No address is kept for the one of the example, a refused one or one of web pages** (2026-12-28, #257): whoever saves
  the token first and the address next, or corrects an address that HERMES says is wrong, would have to type again a
  token that GitLab shows once. Nothing real is reached at such an address. An address that is only mistyped is one, and
  the token is asked for again.
- **"own settings" sees the two addresses** (2026-12-28, #257): it is the right that opens the page "Settings" and gives
  the token again, and the page shows it the address of each tracker already (R16).
- **The keyring library answers the same for no secret and for no keyring**: the page and the diagnostic print
  its answer instead of guessing.
- **True, false or default**, three choices for a key that is true or false: a box could not tell "false" from
  "not written", and some keys are true when absent.
- **A number typed wrong is sent as a text to the check**, which reports it with the words of any other
  problem.
- **The key no longer used is named with the one that replaces it** (2026-12-27, #288): whoever had changed
  `dependencies.requestLink` had a reason to, and `dependencies.requestAddress` serves it now (`dependencies.md` R45).
  The text says it on the page where that key is changed; the line of the start only names the old one. It names
  WALL-E 1.0.0 too, since one profile serves the application and the job of the pipeline (`ci-robot.md`). Rejected:
  keeping the key at a save, which would leave it in every file for the sake of one version of WALL-E.
- **The boxes of a product change its JSON, not a model of it** (2026-12-28, #284): the file is read, `parts` set or
  removed tracker by tracker, and written back, so no key that HERMES does not know of is lost. Rejected: writing the
  profile from what was read, which would drop the shared keys and the context as written.
- **A product has the form of every other profile** (owner, 2026-12-30, #461; reopens the choice of 2026-12-26 in
  `product.md`, no form for a product): the form writes over the file that it finds, so it no longer drops the list. Its
  secrets join it, as for any other profile: two buttons on one page lose what the other form holds (#346).
- **Boxes that a start would refuse are not saved** (2026-12-28, #257): the restart that the page offers would end
  HERMES with its window (`desktop.md` R13), and the reason would be read on a terminal only.
- **The copy ".bak" is the one before the last save**: one level, enough to undo a mistake seen at the next
  start.

### Open questions

None.
