# Using HERMES

## Today

There is nothing to install yet: HERMES is being specified and rebuilt (see the [roadmap](roadmap.md)). What you can
use today is this site, which shows the work as it happens.

## Follow the work

- The [plan](../plan/README.md) gives the phases, their deliverables and their exit criteria.
- The [inventory](../inventory/guards.md) lists every feature the new HERMES must keep, domain by domain.
- The [specifications](../spec/README.md) say what each part does, before it is built.
- The [decisions](../decisions/0001-kotlin-multiplatform-rewrite.md) record each choice and the options it set aside.
- [Issues](https://github.com/SKOHscripts/hermes/issues) on GitHub are where questions and ideas go.

## The first usable version

The walking skeleton (phase 4) is the first version you can run: a desktop application that connects to a delivery
tracker, reads its issues and shows them, and the CI robot WALL-E running in the tracker's pipeline. Each following
slice adds a domain from [what HERMES does](index.md): backlog, dependencies, queues, forecasts and the rest. A user
guide will come with that version.

The first slice that writes is the dependency engine: WALL-E, run by a scheduled job of the tracker's pipeline with a
profile file, keeps the blocked-by sections, native links, priorities, releases and blocked label of a project in order,
and can try it first in dry run. Its options, variables and the job to copy are in the
[CI robot specification](../spec/ci-robot.md).

In the same job, WALL-E can chase the categorisation. When the profile asks for reminders, it posts a comment on
each open item that has missed a criterion for two days, naming the author and what is missing, with the themes of
the linked items as suggestions; it sets a marker label, follows up after a week without change, three times at
most, then leaves a "no answer" label and stops. Once the item is complete the labels go away by themselves. The
delays, the labels and the number of reminders per run are settings of the profile and options of the command.

The page of work items is the inventory of the backlog: every item of the project, filtered by state, milestone
or label, with what each one lacks (a workflow state, a theme, a milestone, an assignee), the open items nobody has
touched for a month, and an export of the list as CSV. An open item is edited from its row: its workflow state, its
priority, its milestone, its assignee, its labels and its themes, sent to the tracker in one change, and the items
that block it: HERMES then updates the "blocked by" links of the tracker and the section of the description, whose
previous text it keeps. To change
several items at once, tick their rows and fill the form under the table: a milestone to set or to remove, labels
to add or to remove, a theme to add or to remove. The page then says how many items changed and which ones failed.

The "Milestones" page lists the releases of the project and lets you create one, change its dates and its
description, close it or reopen it. For each release it shows where it stands: the progress, what is done and what
remains, the end projected from the pace of the team, counted in working days, and how late or early that is
against the due date; a cautious date, which 85 % of the simulated futures meet; a risk; and a warning when a
version would still be running at the start of the next one. The sentence above the table says how the pace was
measured. What remains is weighed: a work item far in the workflow counts for less than one that has not started,
by the days the team spends in each state, which HERMES records at each refresh; the weighed figure follows the
count when it differs, and a second sentence says what it rests on. When work items entered releases after their
start, the projected end is followed by a second one, with a scope margin that counts on as much growth again.
A refresh only sees what changed since the one before: "Read the history", under the refresh line, asks the tracker
when each work item entered its release and its states, and corrects these figures; the page says when it was last
done and asks for it again after 30 days. Under the table, the roadmap places the dated releases on one time axis and tells which ones overlap,
where the plan has a gap, and which release holds more than the team delivers in its window, with what to carry
over to the next one. The title of a release opens its dashboard, above the work items of that release: the same figures, the
open items by workflow state, a burn-up chart of the scope and of what is delivered with the projection, drawn
from what each refresh saw of the release from the first one on, and a go/no-go list of six checks before the release. The panel "Team flow" of the page of work items gives the pace of
the team, its delivery time (the days within which 85 % of the closed work items were delivered) and the open work
items that have been waiting longer than that. The page "Themes" lists every theme of the project with its progress and the open work items that have none; the
report of a theme gives the list of its open work items in the order to handle them, with a button that copies it
into a mail. The same page creates a theme, renames one with its sub-themes, and deletes one: the work items stay. The page
"Release notes" drafts a release note from one or several parent work items: one section per parent and per child
task, with its description and the remarks people wrote, that you then rewrite, leave out or complete; "Resync"
adds the tasks created since and keeps what you wrote. "Export as PDF" gives the note to send: the title, the
table of the components delivered, the summary, the sections you kept and the images of the tracker, embedded so
that the file reads without access to it. Nothing is written to the tracker. The page "Report" tells what moved over the last 7, 14 or 30 days, or between two dates: what was created and
closed, what got blocked, what joined a release, each figure against the previous period, then the releases still
ahead. A label named in the profile lists the work items to raise at another meeting. HERMES notes, at each refresh, the day a work item entered its
release, its workflow state and its blocked state: the first refresh starts from the dates of the tracker, and the
ages get exact from then on. Give your profile a country, and the days your team does not work, for the projections to skip them.

The "Links" page records which work items answer a request of a stakeholder: give the number of the request and
the numbers of its work items, change them as the work is split, and delete a link recorded by mistake; neither
tracker is touched. "Synchronise the requests" then reads each linked request from the request tracker, so that the
page shows its subject, its status, its batch, its version and the fields your profile follows, and links the
sub-requests of a request to the same work items. It then writes on the work items what your profile asks for:
the solvable state when every request of a work item is resolved, the labels of the versions its requests target,
and a "related" mark between the work items of one request. It needs the key of the request tracker, given once
with `hermes token set --request-tracker`.

The same page is the dashboard of the links. Above the list, it counts the requests resolved, the links whose work
remains, those "to close", whose request is resolved while the work is still open, and those "reopened", whose
work is closed while the request is not resolved; each count opens the list filtered to it. "Filter" narrows the
list by batch, status and version, and groups it by batch or by version; "Synchronise" on a row reads that request
alone. The rules are in the [links specification](../spec/links.md).

The people who wait for the product rate the requests there. Declare them in your profile, each with a name and a
weight (`"priorities": {"stakeholders": ["amy=Amy Lind*2", "bo=Bo Chen"], "owner": "amy"}`); without that, HERMES
starts with a lead and three reviewers. "Edit" on a row takes your priority, 0 for the most urgent, your comment,
and an arbitration when you settle the request yourself. Each table shows the rating of everyone, the weighted mean
and the arbitration, and orders the requests of a batch by the result, the ones nobody rated last; "My priority"
in the filter finds those you have not rated yet.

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

For the people who do not open HERMES, "Exports", on the links page, gives the view you are looking at, with its
filters, in three forms: a CSV file for a spreadsheet, a PDF report with a cover and one section per batch, and
a table to copy into an e-mail. The table opens as a page that holds nothing else: select it all, copy, and paste
it in your message, where it keeps its layout. Each export says which filters it shows. The rules are in the
[exports specification](../spec/exports-and-sharing.md).

"Synchronise" does everything in one go: it reads the requests, refreshes the cache, then runs the dependency run
on the project, which registers a linked request that is not resolved as a blocker of its work items and lifts it
once it is resolved. "Preview the synchronisation" shows first, without writing anything, what the whole operation
would write: the labels, the steering block and the related marks that the requests would change on each linked work
item, then each change the dependency run would make and why. Look at it before the first synchronisation of a
project: a profile whose words differ from the descriptions shows there as one rewrite per work item. The rules are in the [dependencies specification](../spec/dependencies.md).

The "Milestones" page lists the milestones of the project, creates one and changes one: its title, its dates, its
description, and whether it is open or closed. The rules are in the [backlog specification](../spec/backlog.md).

The "Categorise" page lists the open work items that miss a label your profile asks for: a priority, a theme, a
state, whatever its `categorisation.criteria` name. It counts what is left for each criterion, narrows the list to
one of them or to the items created in the last days, and gives the missing label from a list, one work item at a
time. A theme that has sub-themes counts as missing until the item carries one of them. The rules are in the
[categorisation specification](../spec/categorisation.md).

The application also has a "To do" page: the open work of a project sorted into queues, one per step, from what is nearly
done to what must still be specified, then what waits for a request and the inconsistencies to fix. You choose how
many lines each queue shows and which initiatives come first, and two buttons copy the list for a message to the team.
Try it on invented data with `hermes --demo`; the rules are in the
[work queues specification](../spec/work-queues.md).

Until you set a password, anyone who reaches the application can do everything in it, and each page says so. The
link "Set an administrator password" creates the role "Admin". From then on, people sign in: they choose a role
and enter its password, and stay signed in for 14 days. On the "Roles" page, the administrator creates the other
roles, each with its password and its rights, from a preset (reader, release notes writer, links editor, delivery
editor, full editor, administrator) or box by box. A page that a role may not read is greyed in the navigation
and says which right it needs; a form that a role may not send is refused with the name of the missing right. A
role restricts HERMES only: give a person who must only read a tracker token that can only read. The rules are
in the [roles and permissions specification](../spec/roles-permissions.md).

The "Settings" page changes your profile without an editor: one field per key, by sections, a box for each part
that a profile may leave out. Saving checks the whole profile as a start does; with a problem nothing is saved and
each problem is written under its field. The file as it was is kept next to it, with ".bak" after its name. The
same page stores the token of each tracker in the keyring of your session, or clears it, and never shows it. What
you save applies at the next start of HERMES. When a start says that a token is missing, `hermes --check-keyring`
tells where each token comes from, and what the keyring answered, without printing any. The rules are in the
[settings specification](../spec/settings.md).

To show the state of the requests to a person who has no role, the administrator creates a share link on the
"Roles" page. Whoever opens it reads the links, the work items, the milestones, the themes and the report, and
changes nothing; the links page gives the link of its current view, filters included. "Create a new link" ends
the link before it, and "Stop sharing" ends them all. HERMES answers on your machine only: start it with
`hermes --network` for another machine to open the link, on a network you trust, since nothing is encrypted. Until
an administrator password is set, another machine gets nothing. The rules are in the
[exports and sharing specification](../spec/exports-and-sharing.md).

The application image has two commands. `bin/hermes` serves the pages and prints their address, as a service
does. `bin/hermes-desktop` opens HERMES in a window of its own, through Chrome, Chromium, Brave, Edge or Vivaldi
when one is installed, or else in your default browser; it adds HERMES to the applications of your desktop, and
its "Quit" button stops it. Started a second time, HERMES starts nothing and shows the window of the one that
runs. When a start fails, the window is replaced by a text file that says why. To start HERMES with your
session and leave it running, write a user unit of systemd whose `ExecStart` is the path of `bin/hermes`
(with `--network` to share a link), and enable it with `systemctl --user enable --now hermes`. The rules are in
the [desktop specification](../spec/desktop.md).

The pages are in English, or in French when the profile says `"language": "fr"` (on the "Settings" page, under
"General"); the choice applies at the next start. The names of your states, your sections and your themes are
yours in both: they come from the profile and from the tracker.

The pages have the look of the suite and follow the light or dark setting of your system; nothing is fetched
from another site, fonts included. A page comes back where you left it after you send one of its forms.

The "History" page keeps what each synchronisation did: the requests whose data changed, the work items written
with their labels and their description, the refresh, and every write of the dependency run with its cause.
The entries are grouped by run, the last one open; a failure stays there after its notice is gone. The rules are
in the [history specification](../spec/history.md).

HERMES opens on its home page: one tile per page, with what the page is for and what you can do there, and a link
to this documentation. "Home", first in the navigation of every page, brings you back to it.

## On a company network

HERMES follows the variables your machine already sets for other tools: `https_proxy` (or `HTTPS_PROXY`) and
`http_proxy` give the proxy, as `http://host:port`, and `no_proxy` (or `NO_PROXY`) the hosts reached without it.
The certificates of your company are read from the file named by `SSL_CERT_FILE`, else from those of the machine
(`/etc/ssl/certs/ca-certificates.crt`). When a proxy is used, HERMES says so when it starts. A proxy that asks for
a user name and a password is not supported; WALL-E follows the same variables.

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
