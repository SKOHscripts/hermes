# Using HERMES

## Install

HERMES runs on Linux, on x86-64 machines. It comes as one archive that holds everything it needs, Java included; you
need no administrator right.

1. Paste these lines in a terminal. They download the latest version from the
   [releases page](https://github.com/SKOHscripts/hermes/releases), `hermes-X.Y.Z-linux-x64.tar.gz` with its checksum
   in `SHA256SUMS`, check the archive and extract it in `~/.local/opt/hermes`:

   ```bash
   bash -ec '
   pgrep -u "$USER" -l hermes && exit 1
   cd "$(mktemp -d)"
   get() { if command -v curl >/dev/null; then curl -fLO "$1"; else wget "$1"; fi; }
   release=https://github.com/SKOHscripts/hermes/releases/latest/download
   get "$release/SHA256SUMS"
   archive=$(grep -o "hermes-.*-linux-x64.tar.gz" SHA256SUMS)
   get "$release/$archive"
   sha256sum --check --ignore-missing SHA256SUMS
   mkdir -p ~/.local/opt ~/.local/bin
   rm -rf ~/.local/opt/hermes
   tar -xzf "$archive" -C ~/.local/opt
   rm "$archive"
   ~/.local/opt/hermes/bin/hermes --version
   '
   ```

   The last line prints the version of HERMES. When a line fails, the next ones do not run.

2. Put its command in your path, when `~/.local/bin` is in it; otherwise, call it from `~/.local/opt/hermes/bin`:

   ```bash
   ln -s ~/.local/opt/hermes/bin/hermes ~/.local/bin/
   ```

3. Look around, with nothing to configure: `hermes --demo` opens City Library, the invented project of a network of
   libraries. Its three trackers and its 440 work items fill every page, you can change what you like, and all of it is
   gone when HERMES stops. Its home page offers a guided tour of the pages.

### Update

1. Quit HERMES: press "Quit", or Ctrl+C in the terminal where it runs without a window. For a service,
   `systemctl --user stop hermes`.
2. Paste the lines of the installation again: they delete the folder `~/.local/opt/hermes` and extract the latest
   version in its place. When their only answer is a number followed by `hermes`, HERMES still runs, and nothing has
   changed.
3. Start HERMES as before. The foot of every page says the version that runs, with a link to all the releases.
   Should it still be the former one, HERMES was not quit: a start then brings back the one that runs, says which
   version that is and which one you asked for, and asks you to quit it. It says the same when you start it with
   another profile.
4. If WALL-E runs in a pipeline, update it too: an older one can refuse the profile of a newer HERMES
   ([The CI robot](#the-ci-robot)).

Your profile (`~/.config/hermes`), your data (`~/.local/share/hermes`) and the entry of your applications menu are
elsewhere, and stay. Until version 0.7.0, a second command, `hermes-desktop`,
opened the window: `hermes` now does it, so start it once from its folder and press "Update" on the home page, for your
applications menu to open it, and add `--no-window` where you started `hermes` as a service.

**To go back to the version before.** An older HERMES refuses the data that a newer one has upgraded, so from version
1.3.0 HERMES keeps a checked copy of `hermes.db` before each change of its format, in `~/.local/share/hermes/backups`,
encrypted as your data is; the 3 newest stay. Each version opens its own copies:

| To go back to | Copy of `hermes.db` | Copy of `learning.db` |
|---|---|---|
| 1.5.0 | none: this version opens `hermes.db` as it is, so leave it | `learning-v4-<day>.db` |
| 1.4.0 | `hermes-v16-<day>.db` | `learning-v4-<day>.db`; from 1.5.0, none: leave `learning.db` as it is. Then see "A tracker added since" below |
| 1.3.0 | `hermes-v15-<day>.db` | `learning-v3-<day>.db` |
| 1.2.0 | `hermes-v11-<day>.db` | none: see "The history" below |

First check that the copy is there, and take the newest of its number. Where the table says none, that file stays in its place.
Quit HERMES, move `hermes.db` away, and any file whose name starts with `hermes.db-`, then move the copy to
`~/.local/share/hermes/hermes.db`. Do the same with the history, below, then install the version before: the lines of the
installation, with `releases/download/v1.5.0` in place of `releases/latest/download`. With a copy of `hermes.db`, what you did in
HERMES since the update is lost, your settings and your links among it; what it wrote in your trackers stays there.

- **The history** recorded in `learning.db` changes of format too, and has its own copy in the same folder:
  `learning-v4-<day>.db` is the one that versions 1.4.0 and 1.5.0 open, `learning-v3-<day>.db` that of version 1.3.0. Move
  `learning.db` away, and any file whose name starts with `learning.db-`, then move the copy to
  `~/.local/share/hermes/learning.db`. What was recorded since that copy is missing, your answers "Not this" among it.
  Version 1.3.0 itself kept no such copy: to go back from it to version 1.2.0, move the file away, start that version, then
  press "Restore the copy of <day>" on the page "Learning", for the last day before the update.
- **A tracker added since**: if you added or followed one since the update, `learning.db` holds its past releases too, and version 1.4.0 corrects the
  dates of your own releases by them. Once 1.4.0 runs, open "Learning" and press "Restore the copy of <day>", for the last day before you added it.
  What was recorded since that copy is missing. HERMES keeps the copies of the last 7 days and the first one of each of the last 4 weeks, so do it
  within the month: after that, only "Forget what was learned" takes this past away, with all the rest of the history.
- **Your profile**: the version before refuses a key that it does not know, such as `learning.load` for version 1.4.0, and names
  it when it starts; take it out. To go back to version 1.4.0 or before, when you have added a tracker since, or changed one on its page:
  your profile now lists its trackers, in `product`. HERMES kept the one from before beside it, in `~/.config/hermes`: move `profile.json` away, then rename
  `profile.json.before-product-<day>` to `profile.json`. What you changed in your settings since that day is not in it.
- When HERMES cannot keep that copy, because the disk is full for example, it changes nothing, says why, and does not
  start: free some space, then start it again, or go on with the version before. For `learning.db` alone, it starts, and
  records nothing until that copy can be kept.

## First start

1. Start `hermes`: it opens in a window of its own. The first start asks how to protect what HERMES keeps on your machine: with a passphrase, or
   without ([Encrypt your data](#encrypt-your-data)). It also writes your profile, the file that tells HERMES your
   tracker and your words: a copy of the example, in `~/.config/hermes/profile.json`, with the pages in French when your
   system is. If you come from the Python
   version, bring your own profile first: see [Move from the Python version](#move-from-the-python-version).
2. Open "Settings" and press "Add a tracker". Paste the address of your project as your browser shows it, give the token
   that the page describes, press "Test", then "Add this tracker" ([Add a tracker](#add-a-tracker)). It takes the place of
   the one of the example, HERMES stores the token in the keyring of your session, and the rest in your profile. The other
   sections of "Settings" hold the invented labels, names and days off of the example. When a setting is refused, the top
   of the page names it, with a link to its field and an example of what to write. After the first reading, open "To do" and press "Say what your labels mean". Check
   the meanings that HERMES proposes, press another circle where one is wrong, then "Save" and "Restart HERMES". The
   words of the example that your project does not use leave your profile. A field
   that you empty takes its default, which the page gives under its name: without `priorityScale`, for a project that
   has no priority, HERMES asks for none and writes none. What you leave would go to your tracker: a synchronisation
   gives your work items the labels of the example, such as `priority::1`, `state::blocked` or `version:2.0`, which
   GitLab creates when your project does not have them, and writes in their descriptions that Amy Lind, Bo Chen and Cy
   Moreau rate your requests. The projected ends skip the public holidays of France. HERMES names the words that are
   left on the pages where they count, and replaces the two addresses of the example by itself.
   For a repository of GitHub, HERMES reads its issues, with their milestones, labels, sub-issues, comments and history,
   and writes nothing to it without your agreement ([Write to GitHub](#write-to-github)). An issue closed as "not
   planned" or as a duplicate counts as closed, never as delivered; on GitLab, name in `notDelivered` the labels that
   say so, such as `["duplicate"]`.
3. Press "Restart HERMES", at the top of the page: HERMES comes back to it with what you saved, and reads your project
   by itself, in the background: "Work items" says so, and fills once it has finished. Reading writes nothing to the
   tracker. HERMES reads the project again at the first page you open each day, and "Refresh" reads it at once. To
   change that, fill in `refreshAfterHours` on the page of your tracker, "Change" in "Settings": a number of hours, or 0 to
   read only when you ask. When HERMES cannot read your tracker, the top of the page says what happened and what to do, with a
   link to the place that does it.
4. On the home page, press "Take the tour": seven short steps at most, each on its page, say what the page is for. You
   can start before HERMES has finished reading, and quit at any step. The home page offers the tour until you answer,
   and the page "Features" starts it again at any time. Later, the home page shows a tip when your data says that a
   feature would serve, or when a new version brought some: one a week at most, which you follow, put off or end. "Turn
   the tips off", on the page "Features", stops them all.
5. Press "Synchronise everything" on the page "Synchronise". HERMES starts with its **dry run** on: it reads
   everything, writes nothing to your tracker, and lists what it would have written, with a mark on each label that your
   project does not have. Read the list, correct the profile and start again until it is right, then press "Turn the dry
   run off" on the page "Synchronise". That page names the words of the example that are left, with a link to each
   setting, and asks you to tick a box if you want them in your tracker.

You can also do it all without the pages. Write `~/.config/hermes/profile.json` yourself, before the first start or after:
`name` and `deliveryTracker` are enough, and the archive holds the example, `profiles/example.json`, to copy from.

```json
{
  "name": "my-product",
  "deliveryTracker": {
    "provider": "gitlab",
    "apiUrl": "https://gitlab.example.org/api/v4",
    "project": "example-group/example-project"
  }
}
```

With this profile, "To do" lists your open work items, those with a due date first. Each key that you add gives more:
the workflow states, in `dependencies` and `workQueues`, sort them into queues; `priorityScale` orders them; `headings`
lets HERMES read and write what blocks what. Write only what your team changes: every other key of `dependencies` has a
default, and what rests on a key that you leave out writes nothing to your tracker. A page that lacks a setting says so,
with a link to it.

A work item that nobody starts, such as an epic, need not stand in "To do": give its labels in `workQueues.leftOut`, for
example `["epic"]`. The page then says how many work items it leaves out, with a link to them; they stay everywhere else.

`hermes token set` asks for the token and stores it in the keyring. On a machine without keyring, set the variable
`HERMES_DELIVERY_TRACKER_TOKEN` instead. The page "Settings" names it too when the keyring refuses a token.
`hermes --help` lists the commands.

## Add a tracker

From version 1.5.0, "Settings" starts with your trackers. Each has a card: what HERMES does with it, whether HERMES
writes there, its token, when it was last read, and "Change". To add one:

1. Press "Add a tracker", and paste the address of the project, or of its list of issues, as your browser shows it. It is a
   project of GitLab, on gitlab.com or on your own server, a repository of GitHub, or a project of Redmine. HERMES finds
   the rest, and says what it found.
2. Give the token that the page describes, and press "Test". HERMES reads the tracker once and changes nothing in it. It
   says the name of the project, how many work items it has and whether the token may write. When it cannot read it, it
   says why, and what to do.
3. Say what you do with this tracker. "We work in it" ticks every use. "We follow it" is for the tracker of another team:
   HERMES reads its links and says when its work items may end, keeps them out of your "To do", and writes nothing there.
   You can still put one of its work items in "To do" when you want it there.
   Then change each box as you like: the sentence under it says what it does.
4. Press "Add this tracker", then "Restart HERMES".

"Change" opens the page of a tracker, with the same fields and its own conventions. Leave one of these blank to do as the
rest of the profile does. The same page takes a tracker out. What HERMES has read from it, your links and the history stay
on your computer, and come back if you add it again.

The tokens in the keyring follow their trackers. When you give a token by a variable, its name changes with the second
tracker of work items: `HERMES_DELIVERY_TRACKER_TOKEN` becomes `HERMES_TOKEN_APP` for a tracker called `app`. The page says
which one to rename before you press the button. If WALL-E reads the same profile, update WALL-E at the
same time as HERMES: WALL-E 1.4.0 refuses what this page can write, says which key stops it, and does nothing.

The rules are in the [settings specification](../spec/settings.md).

## Write to GitHub

HERMES only reads a repository of GitHub until you say otherwise. To let it write there:

1. On GitHub, create a fine-grained personal access token limited to this repository, whose permission "Issues" is
   "Read and write".
2. On "Settings", press "Change" on the card of the repository. Give the token, tick "HERMES may write there", then press
   "Save this tracker". In the file of the profile, it is the access `write` of a tracker listed in `product`: the
   [product specification](../spec/product.md) has an example.
3. Press "Restart HERMES". Its dry run is on until you turn it off, as after a [first start](#first-start).

When your trackers name their labels each their own way, "Say what your labels mean" has one page for each, that of a
tracker followed with its history included. The file as it was is next to it, with ".bak" after its name. The first time,
HERMES keeps it once more, in `profile.json.before-product-<day>`, [to go back to the version before](#update).

HERMES does on GitHub what it does on GitLab, with these differences. A milestone has no start date there. HERMES reads
the "relates to" links of an issue but cannot add nor remove one, as GitHub offers no way to: a "blocked by" link goes
beside it. An issue that you close from HERMES is closed as "completed"; to say "not planned", close it on GitHub. The
CI robot works with GitLab only.

## Steer several trackers

From version 1.2.0, one HERMES steers up to 20 projects at once, on GitLab, on GitHub or on both. "To do", "Work items",
"Categorise", "Themes", "Releases", "Release notes", "Report" and "Sync log" then cover them all, with a filter
"Tracker". A work item has the name of its tracker before its number, `app#12`, and each change goes to the tracker of
its work item. The page "Product", beside "Report", puts the trackers side by side and lists the work items that wait for
another tracker. "What HERMES sees" names the one that holds work up in several of them.

1. Add each tracker on the page "Settings" ([Add a tracker](#add-a-tracker)). It has a name of its own, up to 16 lowercase
   letters, digits or hyphens, and is read only until you tick "HERMES may write there". You can also write the trackers
   in the file of your profile, where a request tracker is in the list too, with its role:

   ```json
   {
     "name": "team",
     "product": {
       "trackers": [
         {
           "name": "app",
           "provider": "gitlab",
           "apiUrl": "https://gitlab.example.org/api/v4",
           "project": "group/app",
           "access": "write"
         },
         {
           "name": "site",
           "provider": "github",
           "apiUrl": "https://api.github.com",
           "project": "owner/site",
           "context": {"notDelivered": ["duplicate"]}
         },
         {
           "name": "tickets",
           "provider": "redmine",
           "apiUrl": "https://requests.example.org",
           "project": "tickets",
           "role": "requests"
         }
       ]
     }
   }
   ```

   The other keys of the profile (the states, the priorities, the themes) hold for every tracker. What one of them says
   in its own words goes in its `context`, "Its own conventions" on its page. The archive of HERMES has a real example, `profiles/suite.json`: the three
   public repositories of the [wip] suite, all read only.

   "To do" compares the priorities of two trackers by their rank in the `priorityScale` of each, 1 for the highest. When
   the scales have not the same length, say in the `context` of a tracker which rank its priorities have. Here "low"
   counts as the fourth priority of the others:

   ```json
   {
     "context": {
       "dependencies": {"priorityScale": ["high", "low"]},
       "priorityRanks": {"low": 4}
     }
   }
   ```
   The weekly report counts the types of the trackers together. It reads the criteria of `categorisation`: two of the
   same name are one, and their values are compared without prefix, case, accents, spaces or hyphens. For labels without
   prefix, list them: `"Type=bug, enhancement"`. When two trackers use two words for one value, say in the `context` of
   one of them what it counts as. Say the unit of its weights too, `points`, `hours` or `none`: HERMES never adds two
   units.

   ```json
   {
     "context": {
       "equivalents": {"Type": {"feature": "enhancement"}},
       "weightUnit": "points"
     }
   }
   ```
2. Give each tracker its token: on its page, or with `hermes token set --tracker app`, or in a variable,
   `HERMES_TOKEN_APP` for `app` (capitals, and "_" for "-"). If you wrote the second tracker in the file yourself, type the
   token of the first one again: HERMES does not know which of the two it was for. A tracker without token is not read, the pages name it, and the others are read.
3. Start HERMES again. The dry run is on for a tracker that is new to it, and has one card on the page "Synchronise" for
   each tracker that HERMES may write to, that of your requests among them.

From version 1.5.0, HERMES can follow the Redmine of another team with its whole history: its requests are then work items like
the others, which you read, search and count.

1. On "Settings", press "Change" on the card of this Redmine, or "Add a tracker" if it is not there. Paste the web address of the
   project, and give your API key if HERMES does not have it.
2. Tick "History", and the uses that you want: "Links" shows which requests your work items answer, "To do" puts them all in your queues,
   "Work items" counts them with yours. To only follow this Redmine, leave these last two unticked: you still have the list of its requests
   (step 6). Press "Save this tracker", then "Restart HERMES".
3. Press "Change" again: "Its own conventions" now has the states of the requests, as `status:New` or `status:In progress`.
4. Go on working: the lists have the requests once all of them are read for the first time. Until then, "Links" is as it was.
   Then press "Change" once more, and "Say what your labels mean", for the lists to show the priorities of the requests: the usual
   names are filled in. Press "Save", then restart.
5. Open "Links". Beside each open request that HERMES has read, "Put in “To do”" takes it in your list when your team does this one
   itself. The column "Closed within 6 months" gives its chance, where the past of this Redmine showed that such a word holds; "Training"
   says why when it does not.
6. To see all the open requests, open "Work items" and pick this Redmine in the filter "Tracker", or press "see the list" on the page "Product". Each
   has its chance to be closed within 6 months and the button "Put in “To do”". They count in no other page. "Look for similar work" finds the closed ones too.
7. In "To do", a work item that waits for a request gives its title, with a link. To take a request there, type its number under "Taken from another
   tracker", as `273`; HERMES asks for the name of the tracker when two of them have this number open. What you took stays on the page, however long the list.
8. If you want this Redmine on "What HERMES sees" too, tick "Work items": the choice "We follow it" leaves it out.

From day to day, once this Redmine is followed:

- **Find what was already asked.** Open one of your work items and press "Look for similar work". The ten closest requests come first, then five of your own work
  items. "State" keeps the open or the closed ones, "Tracker" the lists that you want. From a request, press "Similar work" in the list of step 6, or type its name in the
  field, `desk#273`: your work items come first.
- **See how long it took.** A closed request gives its day and its days, and a sentence under the list says how long most of them took. It is what happened to them, not when
  yours will end: for that, see "Closed within 6 months".
- **Link.** "Link" says that the two are related, and the page says where it is written: a line in the description of your work item, or of the request when HERMES may write there only. "Say what the
  two are" is for the rest, "blocks" for example, which writes a line under "Blocked by". Between two requests, "Link" writes a relation of Redmine. What is linked already says so. "Answers given", on
  "Product", takes back what you said.
- **Take a request, and give it back.** "Put in “To do”" is there too, beside each open request. "Give back", in "To do", takes it out; it leaves by itself once it is closed.

What HERMES reads and writes there:

- HERMES reads the requests of the project and of those under it, 100 at a time, while you work. The page "Product" says how
  far it is. If you quit, it goes on at the next start. It then asks only for what changed.
- The status, the priority, the tracker and the category of a request are labels: `status:New`, `priority:High`, `type:Bug`,
  `category:Billing`.
- Your work items get the name of their tracker, `app#12`: open the pages from HERMES again, as your bookmarks of one work item no
  longer lead to it. The page "Links" and the key of the request tracker stay as they were.
- HERMES writes in this Redmine only if the page of the tracker says so, and only the links that you confirm and the steering section of the
  requests that you link: no status, no person, no date. This Redmine has a dry run of its own on the page "Synchronise", on until you turn it off:
  the other card is that of your work items.
- The address of a request in a "Blocked by" section is that request: the pages give its title and its state.
- HERMES reads the past of the open requests only, for some minutes after the first reading: the home page, the card of the tracker on
  "Settings" and "Learning" say how far it is.
- A request deleted in Redmine leaves the pages a week later.
- A large project needs memory: about 1 GB for 50,000 requests on the lists, or for 100,000 that are only followed. Java takes a quarter of
  the memory of the computer. When it is short, "Test" on the page of the tracker says so, and how to give HERMES more.

A token is kept under the name of its tracker, with the address that you gave it for. When you change the address of a
tracker, or give its name to another one, HERMES sends the old token nowhere: the page "Settings" says for which address
it was given, and asks for it again. It does the same for the key of the request tracker. A token that you give in a
variable has no address: HERMES sends it to the tracker that the profile names.

A work item waits for one of another tracker when its "blocked by" section gives the web address of that one, or when
their server links the two. When you move a work item from a GitLab project to another of the product, HERMES
counts it once, where it is now.

When you add a tracker, take one out or change their order, HERMES keeps what it read, your links, your drafts and your
settings, tracker by tracker: they are there again when the tracker comes back.

What this version does not do with several trackers:

- the page "Links" and its requests are those of one tracker, the first of the list that takes part in the links, and
  the profile has one request tracker at most;
- HERMES does not say which themes of two trackers are the same subject under two names: you say it;
- that two work items are the same work stays in HERMES, unless one server holds them both and can link them, and that one was moved always does: only "related"
  and "blocks" are written in the trackers;
- a release of the product has no place in a roadmap;
- an open milestone is proposed with others by its title or its version number only: any other group is made by hand;
- the CI robot works on the tracker of its pipeline.

"Report" is one report for the product: each figure has the part of each tracker beside it, medians and delivery times
are computed over all the work items, the open ones are counted by queue, and it lists what waits for another tracker.
With the filter "Tracker" on one, it is the report of that tracker alone.

When two trackers have a theme of the same name, it is one subject: "Themes" gives it one row, before the other themes,
and its page has the work items of every tracker, with the part of each and one list to copy. When a theme has another
name in one of them, open the page of the subject, then "Add a label"; "Take out of this subject", in the menu "Edit"
of a label, does the opposite, for two themes that have one name and are two things. HERMES keeps your choice and
changes no label in your trackers. An initiative of "To do" covers the themes of its own tracker, and in all of them
the subjects that you write in its column "Subjects of the product".

From version 1.3.0, milestones of several trackers that deliver together are one release of the product. On "Product",
HERMES proposes the open milestones that have the same title or the same version number, "2.0" and "v2.0.0": "Make one
release" confirms, "Not together" refuses for good. A milestone that a GitLab group shares between its projects is one
release without asking. You may also make a release by hand, from milestones, from parent work items with their
descendants in every tracker, or both. Its page gives the progress, the burn-up and the scope growth, each work item
counted once, and says what is missing when a tracker could not be read. "Set aside" takes a release out of the pages
and keeps it; "Take back" returns it. HERMES writes nothing of it to the trackers.

From version 1.5.0, "Past releases of several trackers", on the same page, offers in one form the milestones that your
trackers have already closed under one title or one number. A box is ticked when every tracker has that title: untick
what did not go out together, then "Make the ticked releases". Do it on the first day: the dates of the next releases
are corrected by those.

From version 1.4.0, HERMES says when a release of the product probably ends, and which tracker decides: "Probably done
around 2026-04-23, and by 2026-05-12 to be cautious; it is lib that decides, last in 72 % of the trials." It draws the
same past weeks for every tracker, and the release ends with the last of them. The page gives the dates of each tracker, "By when, really?",
"What if" with work items of any tracker, and "Where this comes from". Three things to know:

- when a tracker did fewer than 2 work items in the last 26 weeks, or could not be read whole, the dates are "at the
  earliest": HERMES names this tracker and says why;
- "The cautious date does not hold" names a work item that waits for another tracker, where its blocker is planned later,
  and "Neither the due date nor the cautious date holds" says that it is planned after the due date too. The dates and the chance
  count the work left, not this wait: read them as the best case. Move one of the two, or remove the link if it no longer holds;
- the dates are corrected by what past releases really took: those of the product from the first one delivered, those of
  its trackers and of public projects until then.

"Product", "Releases" and the report give the same dates, in the table "Releases of the product". What is finished is folded
under each table of releases, with its number.

From version 1.4.0, a young tracker learns from the rest of the product: the corrected dates of its releases read its own
past first, then that of the other trackers of the product whose box "Releases" is ticked, then that of your other projects,
then public projects. All that is not its own past counts for no more than 5 of its releases, and "Where this comes from"
names the trackers that count. From version 1.5.0, a tracker counts once HERMES has read its past to the end: the dates move
then, once, and until then they say that they may. A tracker that works in another way may be harmed by the others: once it
has 15 releases to compare, HERMES checks it after each refresh. When the past of the others surely puts its dates further from the real ones, this tracker learns from
its own past alone. "Training", under "Learning", then says "learns alone", since when, by how much and over how many
releases. To find the project that harms, use "Measure what each project brings" there, then clear its box: the tracker
learns from the others again.

From version 1.3.0, HERMES finds the same work opened in two trackers or more. On "Product", under "The same work in
several trackers, to confirm", it proposes the work items created within 30 days of each other whose texts are close, with
the reason. On public projects, 9 proposals in 10 were right, and it does not see every pair. Say what they are, then
"Confirm": the same work, one moved to the other, related, or one that blocks the other. "Not the same work" refuses for
good. The answer counts at once: "Work items" then shows the same work together, each work item still counted, and one
that you said is blocked waits in "To do".

HERMES writes the link where the teams of the two trackers read it. The list says where before you confirm, in each choice
that is written:

- **"written in lib, app"**: as a link of the trackers themselves, when both are on the same GitLab and HERMES writes to
  both. Between two repositories of GitHub, only "blocks" is written.
- **"written in app#12"**: when the trackers cannot hold that link, as one line of the description of that work item, among its
  blockers when the other one blocks it. The line gives the path and the address of the other work item: whoever
  reads the description sees them.
- **No place**: for the rest, such as a work item that moved, or a tracker that HERMES only reads. HERMES alone keeps your answer, and writes nothing.

Nothing is written without your click. "Answers given" lists what you said and where it is written; for an answer that no
tracker holds, "Write it in …" writes it, also after a dry run or a refusal of the tracker. "Take back" returns to before
in HERMES, and leaves in the tracker what is written there: the page says where to take it away.

On "Product", "Closest items to" gives, for the work item that you name, the three closest of each other tracker. From there
you can also say what two work items are when HERMES did not propose them: choose, then "Confirm". "Another work item" adds
the one that you name, such as lib#7.

From version 1.3.0, someone who works in several trackers counts once in "By assignee" of the report. The same username on
the same server is one person without asking. For the rest, "Product" shows whoever has the right "settings and roles" the
accounts of the same username or the same displayed name, under "One person, several accounts, to confirm": "The same
person" joins them, "Two people" refuses for good. "Join two accounts by hand" is for accounts that share no name. A person
is written with their first username, the others in brackets. "Answers given about people" lists what you said, and "Take
back" returns to before. HERMES keeps this on your machine and writes nothing in the trackers. It never reads an e-mail
address, and a shared view still shows each account apart.

The rules are in the [product specification](../spec/product.md).

## What each page does

The page of work items is the inventory of the backlog: every item of the project, filtered by state, release,
label, type or a search, with what each one lacks (a workflow state, a theme, a release, an assignee), the open
items nobody has touched for a month, and an export of the list as CSV. The type tells an item that answers a request,
a "tracked request", from a "development": an item is a tracked request as soon as a request is linked to it on the
links page. The page opens on its list. Under the title, the filters stand on one line: the state as three buttons
that say how many items each would list, then the release, the label and the type, then a search by number or by a
part of the title; on a phone these are folded under "Filters", which says how many are on. The panels "Team flow", "Dependencies" and "Backlog hygiene" come next, side by side and folded
until you open them, each with a line that says what it holds; then the count of the list, and the list. A row gives
the number of the item, its title with the day of its last update and its other labels, then its state, its
priority, its theme, its release and its assignee, each in a column of its own: the state and the priority show
their value alone ("review", "1"), and a chip "missing" stands where the item lacks one. When the tracker links work
items as parent and children, a child is listed under its parent, the tasks of an item too, and the last comment a
person wrote on an item is under its title; a line above the list says how that read went, and when the tracker
could not be read for it. "Edit", at the end of a row, opens the page of the item. Each field shows what the item
has today, "unchanged: review", and keeps it unless you choose another value: its workflow state, its priority, its
release, its assignee, whether it is open or closed, its labels and its themes, sent to the tracker in one change,
and the items that block it, which you untick or add by their numbers. HERMES then updates the "blocked by" links of
the tracker and the section of the description, whose previous text it keeps. A number that is not another work item
of the project is refused, and nothing is written. An item that you close keeps its labels, its release and its
blockers; it moves under "Closed", where "Edit" can reopen it, and the items it blocked are freed at the next
synchronisation. To change several items at once, tick their rows and open "Change the selected work items",
which stays at the bottom of the window: a release to set or to remove, labels to add or to remove, a theme to add
or to remove. The page then says how many items changed and which ones failed.

A list of more than 100 lines is cut in pages, with "First", "Previous", "Next" and "Last" under it. The filters, the counts and
the export still cover the whole list, and an item stays on the page of its parent. The rows that you tick are those of the page
you see, and are not kept when you go to another one. To change the whole list at once, tick "Every work item of the list that has a box,
on all its pages" in the panel of the selection, which says how many that makes.

The panel "Dependencies" names every
open item that declares a blocker, what still blocks it and what is already lifted, and the page warns when an open
item waits for an item planned for a later release.

The "Releases" page lists the releases of the project and lets you create one and, from the menu "Edit" of its row,
change its dates and its description, close it or reopen it. When every work item of a release is closed and the release
is still open, a line above the list says so, with a button that opens its form, ready to close it: once no work item
was added to it for 7 days, or once its due date has passed. For each release it shows where it stands: the progress,
what is done and what remains, the end projected from the pace of the team, counted in working days, and how late or
early that is against the due date; a cautious date, which 85 % of the simulated futures meet; a risk, read from version 1.5.0
on what past releases really took when HERMES knows it, so that it says what the page of the release says; and a warning
when a version would still be running at the start of the next one. The figures above the table give the pace of the
team and how it was measured, the effort that remains in all the releases, and how many releases are open and dated.
What remains is weighed: a work item far in the workflow counts for less than one that has not started, by the days
the team spends in each state, which HERMES records at each refresh; the weighed figure follows the count when it
differs, and a sentence under the figures says what it rests on. Once the history of the tracker has been read, and
when work items entered releases after the start date of their milestone, the projected end is followed by a second one,
with a scope margin that counts on as much growth again. A milestone without a start date, as on GitHub, has no such end.
Teams often finish later than these forecasts say. HERMES therefore looks at the releases you already delivered, works
out how long they still took while they were open, and gives under the cautious date a **corrected** one, that 85 % of
the past releases would have held. It reads how many work items are left, how old the release is and how many work items
it finished over the last 4 weeks, then how long releases in that state really took. The current dates stay as they are.
Your own releases count from the first one, beside those of public projects, which count as much as 5 of yours in all,
and a sentence says so. As public projects often run very late, the cautious date can land far away while you have few releases:
it comes closer as yours add up. For a project without a delivered release, the cautious date held only 74 times out of
100, not 85, and the page says so. The releases of your other projects, and those of your learning sources, help too: they
take the place of the public ones, and together count for no more than 5 of the project's own. The page "Training",
under "Learning", lists these projects with a box each, and shows what a change does to your open releases as soon as you
save it: leave out a project that works in another way, or keep to those of the same tracker, or of the product when it has
several trackers. Once your project has 15
delivered releases, "Measure what each project brings" says of each one whether it helps, harms or changes nothing.
Under the table, the folded panel "Where this comes from" says for each figure how it was computed, on
which data, how often it was right in this project, and what it does not know. The corrected dates need the record of the
history, which is on unless you turned it off; a page shared by a link shows neither them nor the panel.
A refresh only sees what changed since the one before, so HERMES
reads in the background, after the first refresh and then every 30 days, when each work item entered its release and its
states, and corrects these figures. The page says how far this reading is, then when it was done. When the tracker asks
to wait, or when you stop HERMES, the reading goes on by itself from where it was. GitHub and GitLab.com count the
requests of all your tools together: HERMES leaves the last fifth of them to the others, and the page says when it goes
on. Trackers at one address are read one after the other. "Read the history", beside the title of the page, makes it go
further, or reads it all again once it is done.

**What will still be added to a release.** A release rarely ends with the work it holds today. Turn learning on, with one
click on the page "Learning" or "Training", and the page of a release says under its answer: "2 to 11 more work items will
probably be added before its end, 6 in the middle." It is marked "learned", and HERMES says how often such ranges held and
what they rest on: the past releases of your project, from the first one, beside those of public projects. When the due date is at
risk, the sentence reminds you that closing the release to new work is one way to hold it. The corrected dates already count
these additions: do not add them again. HERMES computes this after each refresh, in the background, from the history recorded
on your machine; nothing leaves it. While your project has fewer than 50 past cases, the page says that the figure was
measured on public projects and not on yours. After that, HERMES shows it only if it beats the plain share that your past releases
gained, and says so when it does not. "Training" gives both, measured on your own past. The same button turns learning off,
and the pages are then what they were.

**When a work item will leave its state.** With learning on, the form of a work item says, under its title: "state::review for
12 days. One chance in two that it leaves this state by 2026-04-02, 85 in 100 by 2026-05-11." HERMES reads how long the past work items
stayed in that state, and counts from the days that this one has already spent there: the longer it waits, the later the days. When
the day is near, it adds when the work item will be closed. The stuck work items have the same two days under "Team flow", on the
page "Work items", and so do the work items in progress of "To do", for you alone: no copy of the list takes them. One work item in
six goes past the second day: it is not a promise. "Where this comes from", on the form, gives the last work items that left the state
after a longer stay. As above, HERMES says how often such days held, and shows none where a simple count does as well: the count of the
past stays, which needs no learning, stays there.

**Before when a work item will probably not end.** For most of the work items that wait for long, above all those of another team, no day
holds. HERMES then says before which day the work item will probably not be closed: "Probably not closed before 2027-06-28: 91 in 100
like it were still open six months later." It says so on its form, and in "To do" beside your work item that waits for it, for you
alone. It needs a tracker whose first 500 work items are closed, and shows nothing where this sentence was wrong more than 20 times in 100
on the past of that tracker: the form then says why. A closing counts whatever its reason, a refusal included. To see the other end of
the list, press "See first those that have the best chance to be closed within 6 months" on the page "Work items".

**How far to trust these figures.** Each one says what it was worth on your own past, beside it or in "Where this comes from". For a date,
"It was usually within 18 % of the time that the release took (P85: 41 %)" compares, for each past release, the date that HERMES
would have given halfway with the real end. Half of the releases ended closer than the first number, and 85 in 100 closer
than the second. For a release that has 100 days to go, count on 18 days early or late, and on 41 in a bad case. A range
or a second day has no such error: HERMES says how many times it held. It should hold about 8 times out of 10. Once 30 of them
are over, HERMES counts what it really told you, over the last 50, and marks the figure "unreliable" when the range held for
fewer than 7 in 10, or for more than 9 in 10, as a range that always holds is too wide to help. For the second day of
a work item, the mark comes over 95 in 100. The figure stays there: read it as a hint, and decide on something else.

Under the table, the folded panel "Roadmap" places the dated releases on one time axis
and tells which ones overlap, as the table does, where a gap is left between two, and which release holds more than the
team delivers in its window, with what to carry over to the next one; its line says how many releases are placed, and
how many are overloaded, overdue or at risk. "New release", folded under it, creates one. The title of a release opens its
page, as its name does wherever HERMES says it, and the list of work items filtered on a release has a line that leads
there. The page says its risk and its dates under its title, then answers in one sentence: when the release is probably
done, the cautious date, and the chance to hold its due date. Under it stand the figures at the pace of the team: the
progress, what remains, the projected end, the cautious date and, when the release has a due date, the chance to be
done by it, counted on the same simulations as the cautious date. A second row, "With what past releases really took", gives the two corrected dates, the median one, which half
of the past releases held, and the cautious one, and the chance that they give, with how many past releases that had such a
chance did end in as many days. Once HERMES recorded two weeks of forecasts, "How its end moved" gives these dates week after
week, and its due date once unless it moved, and says when the end recedes as fast as time passes. Three folded panels follow. "By when, really?" shows the share of the outcomes that ends each
week, and tells your chances to be done by a day that you type. "What if" compares the release with itself without the work
items that you tick, or with another due date: nothing is written, and you can send the address of the comparison.
It follows what past releases of that size took: without half of its work, a release of up to 81 open work items comes
about a fifth earlier. "Where this comes from" explains each figure. Then come the open items by workflow state, a
burn-up chart of the scope and of what is delivered with the projection, drawn from what
each refresh saw of the release from the first one on, and a go/no-go list of six checks before the release. From
version 1.5.0, when HERMES sees that the release holds too much, it says so under these checks, whose answer stays the
same. The panel
"Team flow" of the page of work items gives the pace of the team, its delivery time (the days within which 85 % of the
closed work items were delivered) and the stuck work items, each judged by its days in its state: "state::doing, 23 d, unusually
long: 9 stays in 10 are over by day 14". It lists the least usual ones first, and compares with the delivery time a state that has fewer
than 20 past stays. The form of a work item says the same under its title, with learning on or off. The stays that go on
count too, up to today: when more than one in ten is not over yet, HERMES says that the state has no usual end. Read "unusually long" as a
wait to look at, not as an alarm. The page "Themes"
lists every theme of the project with its progress and its open work items by state, then the open work items that
have no theme, and, in its panel "Dependencies", the order to treat the themes in when the items of one block those of
another; its figures count the themes, those no work item bears and the open work items without theme. The report of a
theme opens on its figures, the progress, the work items and the open ones, and gives the list of its open work items
in the order to handle them, with a button that copies it into a mail. The menu "Edit" of a row renames a theme with
its sub-themes or deletes it, the work items stay, and the folded panel "New theme" creates one. The page "Release
notes" drafts a release note from one or several parent work items: one section per parent and per child task, with
its description and the remarks people wrote, that you then rewrite, leave out or complete; "Resync" adds the tasks
created since and keeps what you wrote. What you type is saved as you go, two seconds after you stop, and the page
says so; "Save" does it at once. A work item delivered beside the others joins the draft along the way: type its
number in "Add parent work items" under the sections, and it comes with its child tasks, after the sections you
already have. The list of the drafts and the page of each say what its PDF would lack: a section without text, or no
section kept. "Export as PDF", beside the title of a draft, gives the note to send, laid out in the look of the suite:
the title, the table of the components delivered, the summary, the sections you kept, each with the number of its work
item, and the images of the tracker, embedded so that the file reads without access to it; each page names the note
and counts the pages. Nothing is written to the tracker. The page "Report" tells what moved over the last 7, 14 or 30
days, or between two dates. It opens on the figures of the period: what was created and closed, what got blocked, what
joined a release, and the delivery time of the team. Under them, each figure is compared with the previous period,
then come the releases still ahead: from version 1.5.0, each with the corrected date and the chance that its page gives. A label named in the profile lists the work items to raise at another meeting.
HERMES notes, at each refresh, the day a work item entered its release, its workflow state and its blocked state: the
first refresh starts from the dates of the tracker, and the ages get exact from then on. Until the report knows these
days for a period, it writes "–" in place of what got blocked or joined a release, and says from which day the figure
is right. Give your profile a country,
and the days your team does not work, for the projections to skip them.

The "Links" page records which work items answer a request of a stakeholder: give the number of the request and
the numbers of its work items, change them as the work is split, and delete a link recorded by mistake; neither
tracker is touched. "Synchronise the requests" then reads each linked request from the request tracker, so that the
page shows its subject, its status, its batch, its version and the fields your profile follows, and links the
sub-requests of a request to the same work items. It then writes on the work items what your profile asks for:
the solvable state when every request of a work item is resolved, the labels of the versions its requests target,
and a "related" mark between the work items of one request. It needs the key of the request tracker, given once
on the page "Settings", or with `hermes token set --request-tracker`.

The same page is the dashboard of the links. It opens on a card of figures: the links, those "to synchronise", which
no sync has read yet, the requests resolved, the links whose work remains, those "to close", whose request is resolved
while the work is still open, and the drifts, which add the links "reopened", whose work is closed while the request
is not resolved; the name of a figure opens the list filtered to it. Under the card, the filters stand on one line: a
menu of boxes for the batches, the statuses and the versions, four boxes, and the three ways to group the list, by
batch, by version or by work item. In a row, the status of the request is a chip, green once it is resolved, and
"Synchronise" reads that request alone. Grouped by work item, the page lists each linked work item with the requests
that target it, and marks the ones to check: a work item shared by several requests, and one whose requests are all
resolved, where another request may still be to link. The forms that change the links come after the tables, folded:
"New link", the workbook and the exports. The rules are in the [links specification](../spec/links.md).

The people who wait for the product rate the requests there. Declare them in your profile, each with a name and a
weight (`"priorities": {"stakeholders": ["amy=Amy Lind*2", "bo=Bo Chen"], "owner": "amy"}`); without that, HERMES
starts with a lead and three reviewers. "Edit" on a row takes your priority, 0 for the most urgent, your comment, and
an arbitration when you settle the request yourself. Each table shows the rating of everyone, then the priority that
results, with what it comes from: the weighted mean, or your arbitration. It orders the requests of a batch by that
priority, the ones nobody rated last; "My priority" in the filters finds those you have not rated yet.

The others rate in a workbook. "Export the links as a workbook" gives the view you filtered as a spreadsheet, with a
pair of columns per person; send it, and import each file that comes back with "Import the workbook". An import
only adds: a filled cell replaces the value HERMES holds, an empty one keeps it, so the files of several people
can be imported one after the other. The report that follows lists the links it created, the values it replaced
and the rows it skipped, and the page reminds you when the last import is getting old. Keep the first row of the
workbook, in grey: HERMES finds the columns by it. The rules are in the
[collaborative priorities specification](../spec/collaborative-priorities.md).

The people who do the work read the result in the tracker. With `"steeringBlock": {}` in the `priorities` of your
profile, the sync writes a steering block in the description of each linked work item: each request, its status,
its target version, its final priority and the rating of each person. It rewrites the block only when something in
it changed, so nobody is notified for nothing, and it never touches the rest of the description. With
`"arbitrateLabel"`, it also puts that label on a work item while the ratings of a request are 2 apart or more and
nobody arbitrated, and takes it off once they agree. An import of a workbook is followed by a sync, so the blocks
say the new ratings at once.

The people who follow a request can read its priority there too. With `steeringSection` in the `requestTracker` of your
profile, the sync writes a section at the end of the description of each linked request: its final priority, and the
rating and the comment of each person. It names no work item. The request tracker notifies the people who watch a
request, so the section is written only when something in it changed, and never in a request that is finished. It is off
until you ask for it:

```json
"requestTracker": {
  "provider": "redmine",
  "apiUrl": "https://requests.example.org",
  "steeringSection": {
    "markers": {"start": "<!-- STEERING-REQUEST:START -->", "end": "<!-- STEERING-REQUEST:END -->"},
    "finishedStatuses": ["Resolved", "Rejected", "Closed"]
  }
}
```

For the people who do not open HERMES, "Exports", on the links page, gives the view you are looking at, with its
filters, in three forms: a CSV file for a spreadsheet, a PDF report with a cover and one section per batch, and
a table to copy into an e-mail. The table opens as a page that holds nothing else: select it all, copy, and paste
it in your message, where it keeps its layout. Each export says which filters it shows. The rules are in the
[exports specification](../spec/exports-and-sharing.md).

"Synchronise" does everything in one go: it reads the requests, refreshes the cache, then runs the dependency run on
the project, which registers a linked request that is not resolved as a blocker of its work items and lifts it once it
is resolved. The page lists these three steps, and says which one your profile leaves out, and why. A synchronisation
that lasts more than a second shows its progress: the step it is at, the time since it started, and the time left,
which HERMES learns from your earlier synchronisations (none is shown for the first one). It goes on if you close the
page, and its result is on the page "Sync log". "Preview the
synchronisation" shows, without writing anything, what the whole operation would write: first the count of the writes,
in all and by kind, then the labels, the steering block and the related marks that the requests would change on each
linked work item, then each change the dependency run would make and why, with the lines of the description that would
change. When the run sets the blocked label on a work item, it removes the state that this label replaces, the other
labels that share its text up to the last "::", whether your tracker has exclusive scoped labels or not. The rules are
in the [dependencies specification](../spec/dependencies.md).

While the **dry run** is on, HERMES writes nothing to the tracker, so nobody is notified: the synchronisations read as
usual and lead to the list of what they would have written, counted by kind, and an edit answers with what it would
have changed. A chip "Dry run", in the header of every page, says so and leads to the page "Synchronise", which shows
the state in a card, with the button that changes it. It holds for whatever tracker your profile names, and it is on
for a new project and after an import from the Python version, until you turn it off on the page "Synchronise". A
profile whose words differ from your descriptions shows in the list as one rewrite per work item: correct it before
you turn the dry run off. `hermes --dry-run` keeps it on whatever was chosen. Once it is off, a synchronisation that
would write more than 50 changes shows them first and waits for your confirmation. The rules are in the [dry-run
specification](../spec/dry-run.md).

The "Releases" page lists the releases of the project (the milestones of your tracker), creates one and changes one: its title, its dates, its
description, and whether it is open or closed. The rules are in the [backlog specification](../spec/backlog.md).

The "Categorise" page lists the open work items that miss a label your profile asks for: a priority, a theme, a
state, whatever its `categorisation.criteria` name. It counts what is left for each criterion, narrows the list to
one of them or to the items created in the last days, and gives the missing label from a list, one work item at a
time. A theme that has sub-themes counts as missing until the item carries one of them. The rules are in the
[categorisation specification](../spec/categorisation.md).

**Suggested values, since 1.5.0.** With learning on, HERMES suggests the type or the theme that a work item lacks, from the words
of its title and its description. It learns them from the work items of your project that have one already: 100 are needed, 200
for the themes. Each suggestion gives its share, the three work items that weighed the most, and how often such suggestions were right on your
history. "Apply" adds the label, "Not this" removes the suggestion for good; nothing is written until you click. If you have many to sort,
"Go through them, value by value" shows them on one page, the surest first: "Type: bug, 14 work items". Tick those that fit, or all
those of a value with one press, then apply it to them at once.

On 15 public projects, a suggested type was right 86 times out of 100, and a suggested theme 85 times. On projects written in French
it was less: 77 and 79 times. Any other criterion that your profile names is suggested in the same way, though little was measured there: a priority, on 6 projects. While your project has fewer than 50 past cases, the
page says that nothing was measured on it yet. After that, HERMES suggests nothing for a criterion where the most frequent value does as
well; "Training" gives the figures and the reason. A state is never suggested. The rules are in the
[machine learning specification](../spec/machine-learning.md).

Since 1.6.0, HERMES also learns which words go together in your project, from the titles, the descriptions, the comments, the links and
the themes of its 5,000 latest work items. It needs no download and nothing leaves your machine: it works in the background after a refresh, for some
seconds, or up to 4 minutes when the history is very long, once a week or when the project has grown by a tenth. The words serve meanwhile, so there is nothing to wait for. On 19 public projects, of 100 work items without
a theme, 28 then got a good suggestion, against 21 before; the gain is smaller in French. HERMES uses it only where it did better on your own past, and "Training" says so for each criterion.
What it learned stays in `learning.db`: no copy and no export holds it, and "Forget what was learned" deletes it.

**Look for similar work, since 1.5.0.** Before you create a work item, "Work items" leads to a page where you type its title: HERMES gives the five work items
that are the closest to it, open or closed, each with its state, its release and how long it took. With several trackers, each has its list. The form of a work item leads there too, and so does a request without
work item on the "Links" page. "Link" records what you found: for a request, on the "Links" page; for two work items, in the tracker or where the page says. For two
trackers, "Say what the two are" gives the other choices. Nothing is learned and nothing is claimed: of 100 known duplicates on public projects, 59 were in the
first five lines of their tracker, 46 with a search of the words of the title. With a title alone, 50 were. Of 100 work items linked to one of another tracker, 54 had it in the ten
lines of that tracker, 33 with a search of the words of the title.

HERMES also says "Same title as #12" when an open work item has the same words in its title as an older one, on its form and in "Categorise". On public projects, two
such work items were the same work 23 times out of 30, 9 out of 15 in French: look before you close one. "Not the same" removes the line, and the
form of the work item takes that back. The rules are in the [machine learning specification](../spec/machine-learning.md).

The "To do" page shows the open work of a project as a list to follow from its first line to its last. "Almost
finished" comes first: what only needs a last push, by the near-final states of your profile. Then comes one queue per
step, from what is nearly done to what must still be specified. "After unblocking" comes last: what becomes possible
once the lines above are done, each work item under those it waits for. The waiting list keeps apart, by blocker, what
waits for a request, for a work item that the page does not show, or for each other in a circle; the inconsistencies
to fix close the list. A card of figures counts the open work of each queue, and two buttons beside the title copy the
list for a message to the team: all of it, or only the next developments and analyses, with what they unblock.
With several trackers, the page is one list for them all: each step holds the work items of every tracker. Within a
step, a work item comes after the one of another tracker that it waits for, and the page says how it compares the
priorities of each. The filter "Tracker" gives back the list of one of them, with its own settings.
When a tracker is not in "To do", you can still take one of its work items: press "Put in “To do”" on its form, beside it
on "Links" or in a search of similar work, or write its name in the panel "Taken from another tracker", under the list. It
takes its place among the others, with the day you took it and your role, until it is closed or you press "Give back".
Nothing changes in its tracker.
Under the figures, the page shows that list as a mail displays it: first how it is built, with the share of the places
that each initiative gets, then the queues. The last column of a queue names what a work item unblocks, comes after
or still waits for, and is empty when nothing ties it to another.
Folded panels follow the list: the same work items grouped by release and by theme, with a copy button of
their own; "Capacity", which compares, for each dated release, the rate its remaining work needs with what the team
delivers a week, and says which releases are overdue or above that throughput; and "Settings of this page", where
you choose how many lines each queue shows and which initiatives come first.
Try it on the invented project of `hermes --demo`; the rules are in the
[work queues specification](../spec/work-queues.md).

The "What HERMES sees" page points out what your links and your plan say and no list shows: a work item that holds three
others or more, directly or by a chain; one planned in a release that ends before the one of its blocker; one that waits
for a work item put off, or closed without being done; work items that wait for each other in a circle. It also points
out what will probably go wrong: a release with less than one chance in two to be done by its due date, by what your
past releases really took. HERMES then names the fewest work items to move to the next release for a chance of 85 %,
from the end of "To do", when half of the work left is enough, which is rare, and the date to give the release
otherwise. This one needs a delivered release and 60 work items in the history that HERMES records. From version 1.5.0,
with several trackers, it reads the releases of the product too, and says what to move in each tracker. Four
other signs, from the same version on, need 60 work items only: more is opened than closed for 12 weeks; open work items that nobody planned
nor waits for are so old that yours are hardly ever done from that age on; a theme or a type brings far more new work
items than usual in 4 weeks; the work items of a theme or a type are done within 90 days less often than the others.
Their buttons open the list of the work items to look at, or tick the oldest ones, for you to give them a release.
A fifth sign, from version 1.5.0 too, reads the pace of each tracker: far fewer work items were done in 3 weeks than three of
the 26 weeks before usually bring. On public projects, the next 4 weeks stayed under the usual pace 80 times of 100, and 51 without this
sign. Look at what holds the work, in the panel "Team flow" where HERMES leads you, and plan less for the next 4 weeks.
It does not say that a release will be late: it was not so on these projects. HERMES says when the pace dropped at the same
time last year too, and how many days off your profile has in these weeks. It says nothing from 22 November to 23 January, as
work stops at the end of a year, and needs 60 work items and 29 weeks of past in the tracker.
From version 1.5.0, a tracker that is not in "To do" while another one is counts as the tracker of another team: HERMES asks nothing of you
that only that team could do. It says which of its work items hold up three of yours or more, which subject rises there, if its conventions name themes or types, and that
its pace drops when your work waits for it. It does not look there for a release that holds too much, for open work that grows, for old work items or for
a subject that takes longer: "What HERMES checks", at the end of the page, says so.
HERMES says how often each sign was right, on your project once it has seen 20 cases there, on public projects before; a
sign is not shown where it is right less than once in two, or no more often than without it. Each insight gives the fact
with its figure, what it changes, what HERMES suggests, and the work items that it comes from. From version 1.5.0, when
following a fact takes work out of a release, HERMES also says by how many days its cautious date comes earlier, and
what its chance becomes. Its button opens the form that makes the change, filled in: nothing is written until you save.
"Put aside" hides it for four weeks ("Later"), or until its figure grows by half ("Not useful"), with a reason if you
like, which stays on your machine. From version 1.5.0, HERMES keeps what it said on the day of your answer, and the panel
"What came of it" gives what happened then: whether the tracker showed the change within 4 weeks, and, once it can be
read, whether what was hoped for came, for the suggestions you followed as for those you put aside. A release is judged
the day after its due date; the panel says until when HERMES waits for the others. It shows what came after, not what
caused it. The page ends with what HERMES checks, and says what it could not check and why. It
names nobody. The keys are under `insights` in your profile: the labels that mean "postponed", from how many work items
one is said to hold the others, how many insights the page shows, and the checks to leave out. The rules are in the
[insights specification](../spec/insights.md).

"To do", "Releases", the page of a release, "Themes", the report of a theme, the page of a subject and "Product" show, above
their list or under the figures of the release, the insights that are about what they list ("Themes": the themes that rise
or take longer; "Product": those about two trackers or more): two at most, or
what `insights.perPage` says (0 for none), each with its fact, what HERMES suggests and its first button. The weekly
report proposes 3 of them, the five signs of version 1.5.0 after the others, each with a link "Remove": the choice is
in the address of the report, and a shared view shows none.

The "Load" page, from version 1.5.0, answers one question: can what is assigned fit in the next weeks, and if not, what can be
taken out? It is off until you set `learning.load` to "yes" on the "Settings" page, with learning on, and it asks for a right of its own.
Each person has one line, in alphabetical order: their open work items, the work that remains on them, in working days, and the
working days they have in the next 4 weeks (`learning.loadWeeks`, from 1 to 12), without the holidays. Each work item
counts for one ordinary stay in the state where somebody works on it, by the past ones of your project. "Above capacity" says
that the middle goes past these days. Under the table, "What could wait" names the fewest work items without which the rest
probably fits: those without a release first, then the last ones of "To do". The work without assignee has a line of its own.
For who works part time, write their share under `learning.loadShares`, as `ana=0.5`. HERMES does not know the absences: lower the
share of the person while one lasts. The days are an order of size: the work items count one after the other, and the time that one waits
in its state counts too. HERMES never ranks people, gives no speed nor delay by person, suggests nobody, and shows nothing of
this on another page, in an export or in a shared view. While the learned days are not there, the page
counts the past stays of your project in place of them, from 20 in a state on, and says so. The rules are in the [machine learning specification](../spec/machine-learning.md).

Until you set a password, anyone who reaches the application can do everything in it: a chip "No password", in the
header of every page, says so and leads to the page that sets one, which creates the role "Admin". From then on,
people sign in: they choose a role and enter its password, and stay signed in for 14 days. On the "Roles" page, the
administrator creates the other roles, each with its password and its rights, from a preset (reader, release notes
writer, links editor, delivery editor, full editor, administrator) or box by box. A page that a role may not read is
greyed in the navigation and says which right it needs; a form that a role may not send is refused with the name of
the missing right. Synchronising, the links included, writes in your trackers: it needs the right to manage the
project. The right "Load by person" opens one page, which measures people: no preset gives it but the administrator's, and no
role that you had before has it. A role restricts HERMES only: give a person who must only read a tracker token that can only read.
The rules are in the [roles and permissions specification](../spec/roles-permissions.md).

The "Settings" page changes your profile without an editor: one field per key, by sections, a box for each part
that a profile may leave out, and under each name a sentence that says what it changes and what applies when you
leave it blank. The same page stores the token of each tracker in the keyring of your session, or clears it, and never
shows it. One button saves all that you typed. It checks the whole profile as a start does: with a problem the file
stays as it is, and the top of the page says which settings are refused and what each one expects, with a link to its
field; a token is stored all the same.
When you change the name of the profile there, the tokens follow it: once a copy is read back under the new name,
HERMES deletes the former entry of the keyring.
The file as it was is kept next to it, with ".bak" after its name. What
you save applies once HERMES restarts, a token at once. In its window, HERMES then has the button "Restart HERMES" at
the top of each page. When the home page says that a token is missing, `hermes --check-keyring`
tells where each token comes from, and what the keyring answered, without printing any. The rules are in the
[settings specification](../spec/settings.md).

From version 0.4.0, HERMES keeps the **history of your work items**. At each refresh it records, in the file
`learning.db` of your data directory (`~/.local/share/hermes`), every work item of your project, open or closed, and
what changed since the refresh before: its release, its workflow state, whether it is blocked, its labels, its weight,
its assignees, its blockers, its closing. It also records the forecast of each open release on that day, so that you can
later see how a forecast moved. Nothing leaves your machine. The corrected dates of the releases rest on this
history, and so do the learned figures once you turn learning on: what is not recorded now cannot be learned later.
After each
refresh, HERMES also reads in the background the history that your tracker keeps of the work items it has not read yet,
500 at most, the closed ones first: reads only, so that the days recorded are the real ones. It records the **comments**
people wrote on the work items too, with their text and their date and without their author, and the work items and
requests that the descriptions and the comments name, with the sentence around each. HERMES says at each start that it
records, and in which file. To turn the record off, set `learning.record` to "no" on the "Settings" page; to keep one
project out of it, list its path under `learning.excluded`. To keep the comments out of it, set `learning.comments` to
"no": those already recorded for the project are deleted at the next refresh. To give the future models more to learn
from, list under `learning.sources` the paths of other projects of the same tracker, 50 at most: HERMES reads their work
items once a day, after a refresh, with their history and their comments, never writes to them, and shows them on no
page but "Learning" and "Training"; a project taken out of the list is deleted from the file at the next refresh. Once a day, after the
first refresh, HERMES also writes a compressed copy of that file into `backups/` of the data directory, checks that the
copy reads back, and keeps the copies of the last 7 days and the first copy of each of the last 4 weeks
(`learning.backupDays` and `learning.backupWeeks` on the "Settings" page; 0 for both writes none). If `learning.db` is
damaged, HERMES sets it aside as `learning-damaged-<day>.db`, starts a new one, says so at its start, and deletes no
copy until you have deleted the file set aside. The "Learning" page, under "Set up", shows what is recorded: since
when, how many work items, events, comments and forecasts, project by project, the size of the file, and the copies
kept; it never shows a title, a description or a comment. Its button "Forget what was learned" deletes the base and its
copies after a box is ticked, and nothing else; the record then starts again at the next refresh, unless you turn it
off.

The administrator also finds there what moves a base or brings one back:

- **"Save the base to a file"** downloads the whole base as one file, `hermes-learning-<day>.db.gz`, to keep elsewhere
  or to take to another machine. It holds the titles, the descriptions and the comments of your work items: keep it
  where they may be. On an encrypted installation, the page asks twice for a passphrase of the file, 12 characters or
  more, and the file is `hermes-learning-<day>.rows.gz.enc`: it opens on any installation with that passphrase, which
  HERMES keeps nowhere.
- **"Restore"** replaces the base with a saved one: a file you choose, or an automatic copy, by its button
  "Restore the copy of <day>" in the table of the copies. HERMES first shows what the saved base holds next to
  what yours holds now, and replaces nothing before you tick "Replace the base with this one". A restore replaces:
  it never merges two bases. The base it replaces is kept as one more automatic copy of the day (`<day>-2` in the
  table), so that a restore can itself be undone by another; it is not kept when it is empty, nor when your
  profile keeps no automatic copy, which the page says before you confirm.
- A file in clear restores on an encrypted installation, where it becomes encrypted, and the encrypted file of
  one installation restores on another, encrypted or not. An automatic copy of an encrypted installation opens
  only there: to move a base, use "Save the base to a file".

Unless you [encrypt your data](#encrypt-your-data), the base, its copies and the file you save are in clear: your
data directory is readable by your user only, and a backup of your home directory copies them as they are. The
rules are in the [machine learning specification](../spec/machine-learning.md).

To show the state of the requests to a person who has no role, the administrator creates a share link on the
"Roles" page. Whoever opens it reads the links, the work items, the releases, the themes and the report, and
changes nothing; the links page gives the link of its current view, filters included. "Create a new link" ends
the link before it, and "Stop sharing" ends them all. HERMES answers on your machine only: start it with
`hermes --network` for another machine to open the link, on a network you trust, since nothing is encrypted. Until
an administrator password is set, another machine gets nothing. The rules are in the
[exports and sharing specification](../spec/exports-and-sharing.md).

HERMES opens in a window of its own, which needs no browser. On its home page it proposes to add itself to the menu of
your applications, with its icon, or to make the menu open the version you have just started; "Applications menu", on the
page "Settings", does the same at any time, and removes the entry.
Closing the window stops HERMES, as its "Quit" button does. Started a second time, it brings back the window of the one
that runs. A link to your tracker opens in your browser, and a file to export asks where to save it. In the window, Ctrl
with `+`, `-` and `0` changes the size of the text, F5 loads the page again, and Alt with the left arrow goes back. When
a start fails, a text file opens and says why. When its window cannot open, HERMES uses a browser. To have one instead of
the window, set the variable `HERMES_BROWSER` to the command of Chrome, Chromium, Brave, Edge or Vivaldi, `chromium` for
example; for another browser, start `hermes --no-window` and open the address it prints.

To start HERMES with your session and leave it running without a window, write a user unit of systemd whose
`ExecStart` is the path of `bin/hermes` followed by `--no-window` (and `--network` to share a link), and enable it with
`systemctl --user enable --now hermes`. Then open the address it prints in a browser, or start `hermes`, which opens it
for you. The rules are in the [desktop specification](../spec/desktop.md).

The pages are in English, or in French when the profile says `"language": "fr"` (on the "Settings" page, under
"General"); the choice applies at the next start. The names of your states, your sections and your themes are
yours in both: they come from the profile and from the tracker.

The pages have the look of the suite and follow the light or dark setting of your system; nothing is fetched
from another site, fonts included. A page comes back where you left it after you send one of its forms.

The "Sync log" page keeps what each synchronisation did: the requests whose data changed, the work items written
with their labels and their description, the refresh, and every write of the dependency run with its cause; and
what HERMES read by itself. The entries are grouped by run, the last one open; a failure stays there after its
notice is gone. The rules are in the [history specification](../spec/history.md).

HERMES opens on "Today", its home page. It starts with what moved since last time, in five lines at most, the one that matters
most first: a release that no longer holds its due date or holds it again, a cautious date that moved by 5 working days or
more, the work items that came into a release, left it, or were blocked. Each line leads to its page, and you can ask for what
moved since last Friday or for a week. HERMES compares the dates that it recorded at each refresh; it leaves
aside those of a version that counted them in another way, and says since when it can compare.

Each heading of the navigation that has something to say has a card there: how
many work items you can start, how many are blocked or not categorised, and the first thing that HERMES sees; the releases
that are overdue or at risk, and the next due date with the cautious date and the chance that the page of its release gives;
what a synchronisation in dry run would write, the requests that you have not rated, and the last synchronisation. Press a figure to open the page that shows
these very items. When nothing waits, the card says it in words, and what your profile does not name is not there.

Under the cards, "All the pages" unfolds one tile per page, with what the page is for and the first things that you can
do there, as your project and your role allow. A link to this documentation follows. "Today", first in the navigation of
every page, brings you back. "All the features", beside its title, opens the page "Features": everything HERMES can do, page
by page. The name of a feature leads to its place; when the feature is not available, its line says what it needs, a
key of your profile or a right for example. You can search the table, or keep what the last version brought.

The navigation has two rows. The first holds "Today" and five headings: "Steer" (To do, What HERMES sees, Work
items, Categorise, Themes), "Deliver" (Releases, Release notes), "Connect" (Links, Synchronise, Sync log), "Report" and
"Set up" (Settings, Roles, Learning). A heading opens the first of its pages, and the second row shows the pages of
the heading you are in. With several trackers, the heading "Report" is "Review" and holds "Report" and "Product"; it also
holds "Load" while the load by person is on. The cards and the tiles of "Today" stand under the same headings.

## The CI robot

WALL-E is the second program of each release, `wall-e-X.Y.Z-linux-x64`. Run by a scheduled job of the tracker's pipeline
with a profile file, it keeps the blocked-by sections, native links, priorities, releases and blocked label of a project
in order, and can try it first in dry run. Its options, variables and the job to copy are in the
[CI robot specification](../spec/ci-robot.md). Take the version of your HERMES, and update both together: an older
WALL-E can refuse a profile that a newer HERMES wrote or saved, and then writes nothing.

The job to copy names an image that works as it is. Another image must be a Linux for x86-64 with glibc 2.17 or later
and zlib: Alpine does not run WALL-E. It also needs the certificates of the public authorities: in Debian or Ubuntu slim
images, install the package `ca-certificates`. With a company authority, set `SSL_CERT_FILE` to its file (see below).

In the same job, WALL-E can chase the categorisation. When the profile asks for reminders, it posts a comment on
each open item that has missed a criterion for two days, naming the author and what is missing, with the themes of
the linked items as suggestions; it sets a marker label, follows up after a week without change, three times at
most, then leaves a "no answer" label and stops. Once the item is complete the labels go away by themselves. The
delays, the labels and the number of reminders per run are settings of the profile and options of the command.

## On a company network

HERMES follows the variables your machine already sets for other tools: `https_proxy` (or `HTTPS_PROXY`) and
`http_proxy` give the proxy, as `http://host:port`, and `no_proxy` (or `NO_PROXY`) the hosts reached without it.
The certificates of your company are read from the file named by `SSL_CERT_FILE`, else from those of the machine
(`/etc/ssl/certs/ca-certificates.crt`). When a proxy is used, HERMES says so when it starts. A proxy that asks for
a user name and a password is not supported by HERMES.

WALL-E reads the same variables, and `all_proxy` (or `ALL_PROXY`) when none of them gives a proxy for the address of the tracker. It takes a proxy that
asks for a user name and a password: write them in its address, `http://name:password@proxy.example.org:3128`, in a
masked variable of the pipeline, with the special characters of the name and the password percent-encoded (`%40` for
`@`, `%2F` for `/`). When it cannot reach the tracker, it says which of these variables to check, and never
shows the value of a proxy variable.

A HERMES opened from the applications menu does not see what you set in a terminal, nor in `~/.bashrc`. On a desktop
that systemd starts, such as GNOME or KDE Plasma, write the variables in the file
`~/.config/environment.d/company.conf`, one on each line, then restart the computer:

```ini
https_proxy=http://proxy.example.org:3128
SSL_CERT_FILE=/home/alex/company-authority.pem
```

On another desktop, write them in `~/.profile`, each after the word `export`, then restart the computer.

## Encrypt your data

HERMES keeps on your machine what it reads from your trackers: titles, descriptions, comments, and the history it
records, in `~/.local/share/hermes`. With a passphrase, these files are encrypted: a copy of the folder, a backup or
a lost disk gives nothing readable without it.

- **Choose.** The first start shows "Protect this installation": type a passphrase twice, 12 characters or more
  (length matters more than symbols), or press "Continue without encryption". HERMES asks once. To encrypt later,
  the settings page has "Encrypt this installation": HERMES restarts, and asks for the passphrase to choose.
  The files already there are encrypted, then those in clear are deleted; HERMES cannot erase what an older
  backup, or the disk itself, may still hold of them. Nothing turns an encrypted installation back to clear.
- **Each start.** An encrypted HERMES starts locked and shows one page, "Unlock": type the passphrase there. It then
  stays unlocked until it stops. While nobody has set an administrator password (the page "Roles"), each browser
  types the passphrase once; with roles, people sign in as before. The passphrase is typed on the machine that
  runs HERMES, never from another one.
- **Forgotten.** HERMES keeps a copy of the passphrase in the keyring of your session, under "HERMES", account
  "passphrase/" followed by the data folder: open the application of your system that shows the keyring (on GNOME,
  "Passwords and Keys") to read it. HERMES never unlocks from that copy and never shows it. Without a keyring HERMES
  works the same and says so, before you choose a passphrase too: it is then kept nowhere, and the page "Unlock"
  says that HERMES finds no copy of it. Without the passphrase and without that copy,
  nothing recovers the data: move the folder away to start over; the cache is read again from the tracker, and
  the recorded history is lost.
- **Change it** on the settings page, "Change the passphrase", with the current one: nothing is encrypted again,
  the older copies stay readable, and the keyring gets the new one. `hermes --check-keyring` says whether the
  keyring holds it.
- **Another machine.** Copy the whole data folder, `protection.json` included: it opens there with the passphrase.
  That file holds no key that opens anything without the passphrase, and nothing opens without it either: keep it
  in your backups with the rest.

What this protects, and what it does not. It covers the copies that leave the machine. It does not replace the
encryption of the disk, which stays the first protection, and it does nothing against a session left open, a
program that runs under your account while HERMES is unlocked, or the memory of the machine. The copy in the
keyring is as protected as your session: whoever opens it can read the passphrase, and a backup that holds both the
data folder and the file of the keyring is protected by the password of the session alone. The profile, the files
you export, and the tracker itself are not encrypted by HERMES, and the tokens stay in the keyring. On a machine
that several accounts share, open HERMES in a browser profile that opens nothing else on `127.0.0.1`: a browser
hands the session of that address to whatever answers on another of its ports. The demo (`--demo`) asks for
nothing: its data is invented.

## Move from the Python version

What the Python version of HERMES kept, and that no tracker can give back, moves in one file. In the Python
version, `python -m scripts.export_for_kotlin export.json` writes it, readable by you only: the links with their
ratings and arbitrations, the drafts of release notes, the days the work items entered their release and their
states, the durations by state, the daily snapshots, the saved descriptions of work items, the history of the
synchronisations, the settings of the "To do" page and the share link. It holds no token of a tracker, no
password and no role.

Ask the same script for your profile, `python -m scripts.export_for_kotlin export.json --profile profile.json`,
and copy it to `~/.config/hermes/profile.json`: it carries the settings of the Python version and the words it
wrote in the descriptions. A profile written by hand that says otherwise makes the first synchronisation rewrite
descriptions and set labels.

In the new HERMES, with that profile, give the token with `hermes token set`, start it, refresh, and quit. Then
`hermes import export.json` reads the file and prints what it would write, kind by kind, with what it leaves out
and why, and the settings your profile gives another value; it writes nothing. Run it again with `--write` to
import. The import is done once, into an application that has no link and no draft yet: to start over, remove the
data folder. Roles are created again on the "Roles" page, and the file is to delete once imported. The rules are
in the [cutover import specification](../spec/cutover-import.md).

The script that the Python version generated for your pipeline keeps working. Keep it, or replace its job with
[WALL-E](#the-ci-robot). If you keep it, it is yours to maintain in the repository of your project: the new HERMES
generates no script. It and HERMES then write the same sections of your work items, so a rule you change in the
script is one that HERMES does not know.

## Leave HERMES

What HERMES wrote in your trackers stays there. What it put on your machine goes in five steps:

1. On the page "Settings", tick "Clear" beside each secret defined in the keyring and save, then press "Remove" under
   "Applications menu".
2. Press "Quit". If you made HERMES a service, `systemctl --user disable --now hermes` stops it; delete its unit,
   `~/.config/systemd/user/hermes.service`.
3. The links between requests and work items, and the history that HERMES recorded, are nowhere else than in
   `~/.local/share/hermes`. To keep them, copy this folder elsewhere, whole, with your profile, `~/.config/hermes`:
   HERMES opens both again once they are back in their place. Then delete the program, its command, your profile and
   your data:

   ```bash
   rm -rf ~/.local/opt/hermes ~/.local/bin/hermes ~/.config/hermes ~/.local/share/hermes
   ```

4. Open the application of your system that shows the keyring (on GNOME, "Passwords and Keys") and delete every entry
   "HERMES" that is left: the token of a tracker that your profile no longer lists, the one that you gave when it had
   one tracker, or what a name that your profile had before still holds. An entry whose account ends with "/address"
   holds the address that a token is for, no secret. If you encrypted your data, one of them is the
   passphrase, account "passphrase/" followed by the data folder, which HERMES never deletes. A copy that you kept opens
   with this passphrase only: write it down first.
5. Revoke the tokens, and the key of the request tracker, in the settings of your account on each tracker. Deleted from
   your machine, they still work: a token of GitLab with the scope `api` can write wherever you can. If WALL-E runs in a
   pipeline, remove its job and revoke its token too.

## Follow the work

HERMES replaced the Python version on 2026-12-27, the day of version 1.0.0. The [roadmap](roadmap.md) says what comes
next.

- The [plan](../plan/README.md) gives the phases, their deliverables and their exit criteria.
- The [inventory](../inventory/guards.md) lists every feature the new HERMES must keep, domain by domain.
- The [specifications](../spec/README.md) say what each part does.
- The [decisions](../decisions/0001-kotlin-multiplatform-rewrite.md) record each choice and the options it set aside.
- [Issues](https://github.com/SKOHscripts/hermes/issues) on GitHub are where questions and ideas go.
