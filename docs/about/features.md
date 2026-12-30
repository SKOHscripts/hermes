# Features

Everything HERMES can do, page by page, to read before you install it. The application has the same table on its page
"Features", where the name of a feature leads to its place, or the line says why it is not available.

A feature may need more than a project that HERMES reads, on GitLab or on GitHub. Its line says it after "Needs:", where

- `dependencies`, for example, is a key of the profile, the file that describes your project to HERMES. The
  [example](../../profiles/example.json), which `hermes --demo` runs on, has all those that follow "Needs:". You change
  the profile on the page "Settings";
- a tracker that HERMES may write to is a project of GitLab or a repository of GitHub, with a token that may write.
  When the profile lists it in `product`, it has the access `write` there. HERMES only reads a repository of GitHub
  that is not listed so ([how](use.md#write-to-github));
- a request tracker is the one where your stakeholders ask for changes: Redmine.

Under "Settings of the profile", "Key:" names the key to fill in.

A version beside a name is the one that brought the feature; the features without one came with 1.0.0. A version later
than the [latest release](https://github.com/SKOHscripts/hermes/releases/latest) is in preparation. Once your roles have
passwords, a role also needs the right that goes with a feature.

## To do

- **Follow the work, queue by queue**: The open work items in the order to take them, grouped by step, with what each one waits for.
- **Read the plan from top to bottom** (since 1.1.0): First what is almost finished, then what can start, then what the lines above make possible.
- **Read one plan for all your trackers** (since 1.3.0): The open work of every tracker in the same queues, each work item under the name of its tracker, the priorities compared by their rank.\
  Needs: several delivery trackers in the profile.
- **Take one work item of another tracker** (since 1.5.0): Take, one by one, work items of a tracker that stays out of “To do”: each is there until it is closed. Nothing changes in its tracker.\
  Needs: a delivery tracker whose `parts` leave `queues` out, several delivery trackers in the profile.
- **Copy the list for the team**: The list of the page, ready to paste in a message: all of it, or only what comes next.
- **Read the plan by release and theme**: What is left to do in each release, theme by theme, with a copy to paste in a message.
- **Compare the plan with the capacity**: For each release that has a date, the pace that the work left asks for, beside the pace of the team.
- **Share the queues between initiatives**: An initiative groups themes and has a weight: the heavier it is, the more lines it gets.
- **Choose how many lines a queue shows**: A short list keeps the next work in sight; what it leaves out is counted under each queue.

## What HERMES sees

- **See what HERMES points out** (since 1.2.0): A work item that holds many others, a plan that contradicts itself: the fact, what it changes, and what to do.
- **See which release will be late** (since 1.4.0): A release with less than one chance in two to hold its date: the fewest work items to move, or the date to give it.\
  Needs: your own project (not the demo), the record of the history (on by default).
- **See where the work is going** (since 1.5.0): The open work that grows, the pace that drops, what will not be done, a theme that rises or takes longer: the figures, and what to do.
- **Follow a suggestion, or put it aside** (since 1.2.0): A button opens the form that makes the change, filled in; "Put aside" hides it for a while, with your reason.
- **See what came of the suggestions** (since 1.5.0): For each suggestion you followed or put aside, what HERMES said that day, then what happened; and how often what was hoped for came.

## Work items

- **Filter and search the work items**: Every work item of the project, open or closed, with what each one lacks: a state, a theme, a release.
- **Read the project again**: HERMES shows a copy of the project: read it again when the tracker has changed. Nothing is written there.
- **Edit a work item**: Put a work item right without opening the tracker: HERMES writes the change there.\
  Needs: a tracker that HERMES may write to.
- **Edit several work items at once**: Tick the lines, then change their release, their labels or their themes in one go.\
  Needs: a tracker that HERMES may write to.
- **Close or reopen a work item** (since 1.1.0): Say that a work item is finished, or open it again, without opening the tracker: HERMES writes it there.\
  Needs: a tracker that HERMES may write to.
- **See where the work waits**: The pace of the team, the days that a work item takes, and those that have been stuck the longest.
- **See that a work item is stuck** (since 1.5.0): Its days in its state beside the other stays there: by which day 9 in 10 are over, and whether it is unusually long.
- **See what will probably not end soon** (since 1.5.0): The day before which a work item will probably not be closed, and first those that have the best chance to be, within six months.\
  Needs: your own project (not the demo), the record of the history (on by default).
- **See what each blocked item waits for**: What still holds each blocked work item, and those that nothing holds any more.\
  Needs: `dependencies.headings`.
- **Find the stale and incomplete items**: The open work items without release, assignee or label, and those that nobody has touched for a while.
- **Export the list as CSV**: The list as you filtered it, in a file that a spreadsheet opens.
- **Look for similar work before creating** (since 1.5.0): From a title or a work item, HERMES lists the closest ones of each tracker and how long they took, and says when two titles are the same.

## Categorise

- **See what each work item lacks**: The open work items without a label that your project asks for, a priority or a theme for example.\
  Needs: `categorisation`.
- **Give the work items what they lack**: Choose the missing labels in a list, one work item after the other: HERMES writes them in the tracker.\
  Needs: a tracker that HERMES may write to, `categorisation`.
- **Sort many work items at once** (since 1.5.0): HERMES suggests the missing type or theme from the words of those already sorted, and how often it was right here. You apply, or refuse.\
  Needs: your own project (not the demo), a tracker that HERMES may write to, `categorisation`, the record of the history (on by default).

## Themes

- **Follow the progress of each theme**: How much of each theme is done, what is left state by state, and the work items that have no theme.\
  Needs: `dependencies.themes`.
- **Read and copy the report of a theme**: One theme on one page: its progress and its open work items, with a summary to paste in a message.\
  Needs: `dependencies.themes`.
- **Follow a subject in all your trackers** (since 1.3.0): A theme that two trackers share has one page, with the work items of both. You add a label that has another name there, or take one out.\
  Needs: `dependencies.themes`, several delivery trackers in the profile.
- **See in which order to take the themes**: The themes whose work holds the others back come first.\
  Needs: `dependencies.headings`, `dependencies.themes`.
- **Create, rename and delete a theme**: A theme is a label of your tracker: HERMES changes it there, together with its sub-themes.\
  Needs: a tracker that HERMES may write to, `dependencies.themes`.

## Releases

- **See when each release should end**: The day each release should end at the pace of the team, and a later day that is safer to promise.
- **See the dates corrected by the past** (since 1.3.0): Beside each date, the one that past releases tell you to expect; and, for each figure, where it comes from and how often it was right.\
  Needs: the record of the history (on by default).
- **See the releases on a timeline**: The releases that overlap, the gaps between them, and those that hold more than the team can deliver.
- **Open the page of a release**: One release on one page: what is left, the chance to end on time, and what to check before it goes out.
- **See what a date is made of** (since 1.4.0): On the page of a release, the share that ends each week, and the chance to be done by a day that you choose.\
  Needs: the record of the history (on by default).
- **See whether the end of a release recedes** (since 1.5.0): On the page of a release, its median and its cautious date week after week over the last 4 weeks, beside its due date.\
  Needs: the record of the history (on by default).
- **Try a release with less in it** (since 1.4.0): Take work items out of a release, or change its due date, and see the dates that it would have: nothing is written.
- **Create a release, change its dates**: Plan a release or close it without opening the tracker: HERMES writes the change there.\
  Needs: a tracker that HERMES may write to.
- **Read the whole history of the tracker**: HERMES reads by itself what happened before you installed it, so that its dates rest on the real days; the button reads it all again.\
  Needs: a tracker that gives its history (GitLab and GitHub do).

## Release notes

- **Draft a release note from work items**: HERMES gathers the texts of the work items you name; you rewrite them, and the tracker does not change.
- **Export a release note as PDF**: A document ready to send, with the images of the work items inside.

## Links

- **Follow each request and its work items**: What the stakeholders ask for, the work items that answer, and where one is finished and not the other.\
  Needs: a request tracker.
- **Link a request to its work items**: Give the number of the request and those of its work items: HERMES then follows them together.\
  Needs: a request tracker.
- **Rate a request, settle its priority**: Say how urgent a request is for you, and decide yourself when the others do not agree.\
  Needs: a request tracker.
- **Synchronise the requests alone**: Brings the linked requests up to date without reading the whole project again.\
  Needs: a request tracker, an API key for the request tracker.
- **Collect the ratings in a workbook**: A spreadsheet to send to those who do not open HERMES; you then import what they filled in.\
  Needs: a request tracker.
- **Export the links as CSV, PDF or table**: The requests as you filtered them, for a spreadsheet, a meeting or an e-mail.\
  Needs: a request tracker.

## Synchronise

- **Synchronise everything**: Reads the requests and the project, then writes in the tracker what the links and the blockers change.
- **See the writes before they are made**: While the dry run is on, HERMES sends nothing to the tracker and lists what it would have written.\
  Needs: a tracker or a request tracker that HERMES may write to.

## Sync log

- **See what each synchronisation did**: What changed, why, and what failed, the last synchronisation first.

## Report

- **Read the report of the week**: What was created, closed and blocked lately, beside the days before, with the part of each tracker when there are several.
- **See what moved since last time** (since 1.5.0): On the home page and in the report: the dates that no longer hold or moved, and the work items that came in, went out or got blocked.\
  Needs: the record of the history (on by default).

## Product

- **See the product across its trackers** (since 1.2.0): Its trackers side by side, and each work item that waits for another tracker, the longest wait first.\
  Needs: several delivery trackers in the profile.
- **Follow one release over several trackers** (since 1.3.0): Releases and parent work items of several trackers as one release, each work item counted once, with its burn-up and scope growth.\
  Needs: several delivery trackers in the profile.
- **Join the past releases in one press** (since 1.5.0): The releases that every tracker delivered under one title, each with its box: they correct the dates of the next ones.\
  Needs: several delivery trackers in the profile.
- **Know which tracker decides the end** (since 1.4.0): The probable and cautious dates of a release of several trackers, how often each one ends last, and the blockers planned later.\
  Needs: several delivery trackers in the profile.
- **Find the same work in several trackers** (since 1.3.0): HERMES finds the work items of two trackers that say the same work. Say what they are: the link is written where their teams can read it.\
  Needs: several delivery trackers in the profile.
- **Count one person once** (since 1.3.0): Join the accounts that one person has in several trackers: the report then counts their work together.\
  Needs: several delivery trackers in the profile.

## Load

- **See whether the assigned work fits** (since 1.5.0): For each person, the work that remains and the days they have in the next weeks, then what could wait. No ranking.\
  Needs: your own project (not the demo), the record of the history (on by default), `learning.load`.

## Settings

- **Change the settings of the project**: The words, the states and the rules of your project, each one explained, and checked before they are saved.\
  Needs: your own project (not the demo).
- **Say what your labels mean** (since 1.2.0): One page lists the labels of your work items: one press says what a label means, and the usual names are already filled in.\
  Needs: your own project (not the demo).
- **Add a tracker** (since 1.5.0): Paste the address of a project of GitLab, GitHub or Redmine, test its token, and choose what HERMES does with it.\
  Needs: your own project (not the demo).
- **Choose what each tracker is used for** (since 1.2.0): The page of a tracker has one box for each use, whether HERMES may write there, its own conventions, and the way to take it out.\
  Needs: your own project (not the demo).
- **Follow the Redmine of another team** (since 1.5.0): Its requests, tens of thousands if need be, are read in the background: HERMES finds those close to your work, and writes the link.\
  Needs: your own project (not the demo).
- **Give the tokens of the trackers**: A token lets HERMES read your project in your name; it stays in the keyring of your session.\
  Needs: your own project (not the demo).
- **Encrypt the data with a passphrase**: Whoever gets a copy of the files of HERMES then reads nothing in them without the passphrase.\
  Needs: your own project (not the demo).
- **Add HERMES to the applications menu**: HERMES then opens by its icon, like your other applications.\
  Needs: your own project (not the demo), the window of the installed HERMES, on Linux.

## Roles

- **Give each role its rights**: A password for each role, and what it may read or change in HERMES.
- **Share the pages, read-only, by a link**: Whoever has the link reads the project in a browser, without a password, and changes nothing.

## Learning

- **See what is kept of the history**: What HERMES notes about your work items at each refresh, on this machine only.\
  Needs: your own project (not the demo), the record of the history (on by default).
- **Save the base to a file, restore it**: A copy of the history that HERMES keeps, to put elsewhere or to take to another machine.\
  Needs: your own project (not the demo), the record of the history (on by default).
- **Learn from your past releases** (since 1.4.0): What a release will probably still gain, and when a work item will leave its state. One click turns it on, nothing leaves your machine.\
  Needs: your own project (not the demo), the record of the history (on by default).
- **Choose what the dates learn from** (since 1.4.0): The projects whose past corrects your dates, what a change does to your open releases, and which ones help, harm or learn alone.\
  Needs: your own project (not the demo), the record of the history (on by default).
- **See what your texts taught HERMES** (since 1.6.0): How many more good values HERMES suggests once it has read your titles, descriptions, comments and links, and what it read.\
  Needs: your own project (not the demo), `categorisation`, the record of the history (on by default).
- **Forget what was learned**: Deletes the history that HERMES keeps, with its copies; your project and your settings stay as they are.\
  Needs: your own project (not the demo).

## Settings of the profile

- **Choose the language of the pages**: English or French, for everybody who opens this HERMES.\
  Key: `language`. Needs: your own project (not the demo).
- **Choose how often HERMES reads by itself** (since 1.1.0): HERMES reads your project once a day, when a page opens: give another number of hours, or 0 to read it only when you ask.\
  Key: `deliveryTracker.refreshAfterHours`. Needs: your own project (not the demo).
- **Leave public holidays out of the dates**: Give your country: the dates that HERMES computes then count no work on its public holidays.\
  Key: `forecast.holidayCountry`. Needs: your own project (not the demo).
- **List apart the items to raise**: Name a label: the weekly report lists apart the work items that bear it, for your next meeting.\
  Key: `weeklyReport.flagLabel`. Needs: your own project (not the demo).
- **Learn from other projects**: Name other projects of the same tracker: HERMES keeps their history too, and changes nothing in them.\
  Key: `learning.sources`. Needs: your own project (not the demo), the record of the history (on by default).
- **Ask the authors for what is missing**: WALL-E, the robot of HERMES, asks in a comment for the label that a work item lacks, then asks again.\
  Key: `categorisation.reminders`. Needs: your own project (not the demo), a tracker that HERMES may write to, `categorisation`.
- **Mark the requests to arbitrate**: When the ratings of a request are far apart, its work items bear the label you name until somebody decides.\
  Key: `priorities.arbitrateLabel`. Needs: your own project (not the demo), a tracker that HERMES may write to, a request tracker.
- **Write the priorities in the work items**: Whoever does the work reads in the tracker which requests it answers, and how urgent they are.\
  Key: `priorities.steeringBlock`. Needs: your own project (not the demo), a tracker that HERMES may write to, a request tracker, `dependencies`.
- **Write the priorities in the requests**: Whoever follows a request reads there its priority, and what each stakeholder thinks of it.\
  Key: `requestTracker.steeringSection`. Needs: your own project (not the demo), a request tracker.

## From a terminal

- **Try HERMES on an invented project**: Every page is filled and nothing is real: change what you like, it is all gone when HERMES stops.\
  Command: `hermes --demo`.
- **Open HERMES to other machines**: Your colleagues open it in their browser, once the administrator has a password.\
  Command: `hermes --network`.
- **Apply the rules from a pipeline**: WALL-E, a second program, keeps the blockers and the priorities of the tracker in order while nobody is there.\
  Command: `wall-e --profile PATH`. Needs: a tracker that HERMES may write to, `dependencies`.
