# CI robot WALL-E

_Role: native WALL-E, the program a scheduled pipeline of the delivery tracker runs in place of the script the
reference generated: it reads a profile and the pipeline's variables, runs the dependency run (`dependencies.md` R15
to R24) in dry run or for real, caps and orders its writes, then reminds the people who can complete a work item
that misses categorisation criteria, prints what it does and exits with a code the pipeline can read. In a profile of
several trackers, it works on that of its pipeline. Files covered:
`wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/robot/DryRunMode.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/robot/PipelineTracker.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/robot/Reminders.kt`. Tests: `WallETest.kt`,
`PipelineTrackerTest.kt`, `RemindersTest.kt`, `ReminderRunTest.kt`, and the replay of the fixtures of
`conformance/fixtures/ci-robot/` in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-18 for the dependency run (#73), on 2026-12-19 for the author reminders (#120), on
2026-12-27 for the key of the profile no longer used (a part of R1, #288), for the keys of `dependencies` that a
profile may leave out (a part of R1, #349) and for the tracker of a profile that lists several (R18 to R20, #257), and on
2026-12-29 for what WALL-E says of a proxy and of certificates (R21, R22, #341).
Tickets: #73, #120, #288, #349, #257, #341.

## 1. Business need

### Problem and goal

The reference keeps the dependencies of a delivery tracker's project in order with a generated Python script that a
scheduled pipeline of that project runs: it embeds a copy of the engine's code, is regenerated whenever a setting
changes, and must be copied into the project by hand. Native WALL-E replaces it (plan, Phase 5, "Dependency engine and
native WALL-E"): one binary, released with the application, that runs the same dependency run as the application,
with its settings read from a profile at run time. Nothing is generated any more (owner's decision of 2026-12-18).
A project that comes from the reference may keep the script it deployed, and then maintains it itself
([decision 0016](../decisions/0016-pipeline-script-may-stay.md)): WALL-E is for the projects that want a binary.

The same script also chased the categorisation: a work item that nobody labelled stays out of every view built on
labels, and nobody notices. After the dependency run, WALL-E reminds the author of each open work item that misses a
criterion, follows up a few times, then stops and leaves a label (R8 to R17).

### Users and roles

- **The team's pipeline** runs WALL-E on a schedule, with a project token in a masked variable.
- **A maintainer** of the project configures the job, the profile and the token, and reads the job's log.
- **An author or an assignee** of a work item is mentioned by a reminder, and completes the labels in the tracker.
- **The owner** runs the shadow run (A1) against the reference tracker.

No role is checked: WALL-E runs outside any interactive request, where the connector's write lock lets writes pass
(`providers.md` R14); what it may write is what the token allows.

### Requirements

- **R1.** When WALL-E runs as `wall-e --profile PATH [--dry-run] [--force] [--max-writes N] [--max-reminders N]
  [--api-url URL] [--project ID_OR_PATH]`, it loads the profile at `PATH` (validated as `skeleton.md` R6 says, the
  `dependencies` object required, any of whose keys may be left out (`dependencies.md` R46, R47), and a key no longer
  used said on the standard error, "wall-e: profile <path>: <key>: no longer used, it can stay"), takes the token from
  `GITLAB_TRIAGE_TOKEN` only, without the white space around it (`skeleton.md` R8), the API address from `--api-url`,
  else `CI_API_V4_URL`, else the profile's, and the project from `--project`, else `CI_PROJECT_ID`, else the profile's,
  an empty variable, or a token of white space only, counting as absent; it builds the GitLab connector with the Curl
  engine and the profile's managed regions, and runs the dependency run with no request version (`dependencies.md` R24),
  so it never reads the request tracker and never creates a milestone (BOT-01, BOT-02, BOT-03, BOT-09). When the profile
  lists several delivery trackers, R18 says which one gives the address and the project.
- **R2.** When WALL-E starts, it decides its mode from the `TRIAGE_DRY_RUN` variable alone (BOT-06): its value, trimmed
  and in any case, `1`, `true`, `yes`, `y` or `on` simulates; absent, empty, `0`, `false`, `no`, `n` or `off` writes;
  any other value stops WALL-E with exit 2 and "wall-e: TRIAGE_DRY_RUN="<value>" is not recognised: 1, true, yes, y or
  on simulate; 0, false, no, n, off, empty or absent write. Nothing was written.", even with `--dry-run`. Otherwise
  `--dry-run` forces the dry run. Its first line is "Mode: dry run, nothing is written (<origin>)." or "Mode: write
  (<origin>).", the origin being "--dry-run", "TRIAGE_DRY_RUN absent" or `TRIAGE_DRY_RUN="<value>"`.
- **R3.** When the run has planned, WALL-E prints each note of the run as "Note: <note>", then "<n> work item(s) read
  from <project>: <w> write(s) planned (<a> ancestor labels and must-have milestone, <b> native links, <c> propagation,
  <d> blocked-by sections, <e> derived states)." (DEP-28's summary, the engine's part of BOT-26).
- **R4.** When more than 500 writes are planned and `--force` is not given, WALL-E stops before any write, with exit 3
  (BOT-15): on the standard error, "wall-e: <w> writes planned, above the alert threshold of 500: the settings are
  probably wrong. Run again with --force if this is intended.", the first 20 writes as "  #<n>: <text>", and "Nothing
  was written."; in a dry run it prints instead "Dry run: in write mode, this run would stop here." and goes on.
  Otherwise it sorts the writes by item, the highest number first, keeping the run's order within an item, and keeps
  the first `N` of `--max-writes` (50 by default, 0 or more), the rest left to the next run; when some are left, it
  prints "Slice of this run: <k> write(s), <p> postponed to the next run." `--force` keeps them all and skips the
  alert (BOT-05 and BOT-26 for the engine's writes, BOT-06).
- **R5.** When WALL-E applies the writes kept (`dependencies.md` R22: each description re-read, deferred when changed,
  guarded, its sync marker read live; BOT-13, GRD-24), it prints each one before sending it, as "#<n>: <text>", or
  "dry run: #<n>: <text>" followed by one line per request the connector recorded instead of sending it, "  <method>
  <path> <JSON body>" (the body left out when there is none). Each write that fails prints "wall-e: #<n>: <error>" on
  the standard error, and the others go on; at the end, when some failed, "wall-e: <f> write(s) failed: they are tried
  again at the next run." on the standard error and exit 1, otherwise exit 0 (BOT-10). It sends nothing but the run's
  writes: labels and milestones changed, "is blocked by" links created, the "relates to" links they replace removed,
  and descriptions rewritten in their blocked-by section, which the guard holds to that section; and the writes of
  the reminders (R16), whose failures count with the others; it never deletes a work item or a comment (BOT-30).
- **R6.** WALL-E exits 2 with lines on the standard error starting with "wall-e: ", and writes nothing, when (BOT-09,
  BOT-10):
  - an option is unknown or lacks its value: "wall-e: unknown option <option>" or "wall-e: option <option> needs a
    value", then the usage; `--max-writes` or `--max-reminders` that is not a whole number of 0 or more: "wall-e:
    <option> must be a whole number of 0 or more";
  - the profile or the token is missing: "wall-e: missing --profile, GITLAB_TRIAGE_TOKEN", naming only what is
    missing;
  - the profile cannot be read, "wall-e: profile <path>: cannot be read", is not valid, one line per problem,
    "wall-e: profile <path>: <key>: <problem>", or has no `dependencies` object, "wall-e: profile <path>: no
    dependencies settings";
  - it would write, not simulate (R2), and the access of its tracker is "read" (`product.md` R7): "wall-e: <name> is
    read-only in the profile";
  - the project or its milestones cannot be read, or the token cannot be sent: "wall-e: <message>", the message of
    `providers.md` R5, after what the HTTP library or the decoder says, on a line of its own, when it is what failed;
  - the native links that R18 needs cannot be read, as the blocked label would then be wrong: "wall-e: the links of
    <name> with other projects cannot be read: <message>".
- **R7.** WALL-E verifies the tracker's certificate against the bundle at the path in `SSL_CERT_FILE` when that
  variable names a file, and against `/etc/ssl/certs/ca-certificates.crt` otherwise; it goes through the proxy given by
  `https_proxy`, else `HTTPS_PROXY`, for an `https` address, by `http_proxy` for an `http` address, and else, for both, by
  `all_proxy`, else `ALL_PROXY`, except for the hosts of `no_proxy` or `NO_PROXY`. A user name and a password in the
  address of the proxy, `http://name:password@host:port`, go to the proxy and not to the tracker. `wall-e --help` prints the usage and exits 0; `wall-e --version` is in `build.md` R5.

#### The way to the tracker

- **R21.** When a read of the tracker gets no answer (R6), and its certificate is not what failed, WALL-E adds one line
  on the standard error that says what to check, naming the variable and never its value: no line of WALL-E holds the
  value of a proxy variable, nor any part of it. The variable is the first one of R7 that is not empty for the address:
  - the name of the proxy is not known: "wall-e: the name of the proxy in <variable> is not known here: check
    <variable>.";
  - anything else: "wall-e: the run goes by the proxy of <variable>, unless no_proxy lists <host>: check the address
    in <variable>, that this proxy runs and lets <host> through, and the user name and password it may ask for.";
  - no such variable is set: "wall-e: no proxy variable is set for this address: where the runner reaches <host> through a
    proxy only, set <https_proxy or http_proxy, by the address>."
- **R22.** When the certificate is what failed (R6), the line of R21 is replaced by one about the certificates, whether
  a proxy leads to the tracker or not. <bundle> is `/etc/ssl/certs/ca-certificates.crt`:
  - no certificate can be read, and `SSL_CERT_FILE` names a file: "wall-e: no certificate can be read from the file that
    SSL_CERT_FILE names: give it the certificates of the authorities, in PEM."; it names none: "wall-e: no certificate
    can be read from <bundle>: install ca-certificates in the image of the job, or give a file of authorities in
    SSL_CERT_FILE.";
  - the certificate is refused, and `SSL_CERT_FILE` is empty or absent: "wall-e: where an authority of your company
    signed the certificate of <host>, give its file in SSL_CERT_FILE; a certificate out of date or made for another
    name is refused too."; it names a file: "wall-e: check that the file SSL_CERT_FILE names holds the authority that
    signed the certificate of <host>, and that this certificate is in date and made for this name.";
  - in the two cases above without a file, when `SSL_CERT_FILE` is set and names none, the line starts instead with
    "wall-e: SSL_CERT_FILE names no file, so <bundle> was used: " before the same advice.

#### One tracker of several

- **R18.** When the profile lists several delivery trackers (`product.md` R1), WALL-E works on one of them only: the one
  whose address and project are those of its pipeline.
  - The address is that of `--api-url`, else of `CI_API_V4_URL`. The project is that of `--project` alone when it is
    given, else of `CI_PROJECT_ID` or of `CI_PROJECT_PATH`, as a profile holds the number or the path. A job of GitHub
    Actions has none of these three variables: there, they are those of `GITHUB_API_URL` and `GITHUB_REPOSITORY`. An
    empty variable counts as absent. Both are compared whatever the case, without the "/" that may end an address. When
    the profile holds the number, WALL-E goes on with the path that the run says: the texts and the native links know a
    project by its path only.
  - The profile never gives what the run does not say, and the project alone never chooses: two GitLab may each have a
    project of that path or of that number.
  - WALL-E then takes from the profile what it gives for this tracker (`product.md` R5): its address, its project, its
    access (R6) and its words. So the token, which is that of the pipeline, goes to an address that the profile lists
    and that the run names, and to no other. Of the `parts` of the tracker (`product.md` R48), only `links` changes
    something here, as said below: the others say which pages show it.
  - WALL-E asks the other trackers nothing. It knows their projects from the profile, so it tells in a blocked-by
    section the work items of other projects from its own (`product.md` R18), for the dependency run as for the
    reminders (R12): such a blocker keeps its row and counts for the blocked label, and its number is none of this
    tracker's.
  - The state of such a blocker, open or closed, is what a native link of this tracker says (`providers.md` R50), which
    WALL-E reads when the `parts` of the tracker hold `links`; without a link, what its row says, where the application,
    which reads every tracker, wrote it: "closed" and "development finished" lift it. As a link does not say that the
    development is finished, a row that says so lifts a blocker whose link is open. When neither says anything, the
    blocker is unread, and blocks (`product.md` R19).
  - A repository of GitHub is found the same way, then stops the run as `providers.md` R39 says.
  - With one delivery tracker, R1 holds as it is, and nothing of R18 to R20 applies.
- **R19.** When WALL-E works on one tracker of several, its second line, after the mode (R2), names it: "Tracker: <name>,
  <project> at <address>." The numbers in the lines that follow are those of this tracker (`product.md` R3).
- **R20.** When none of the trackers is the one of R18, when several are, or when the path of a project is not known,
  WALL-E sends nothing, prints nothing on the standard output and exits 2, with one line on the standard error, which
  starts as the others about the profile do (R6), "wall-e: profile <path>: product: ". <run> is what the run says,
  "<number> or <path> at <address>" or, with one name for the project, "<project> at <address>"; <trackers> is the list
  "<name> (<project> at <address>), …":
  - none is: "none of its delivery trackers is <run>, the project of this run: it lists <trackers>";
  - several are, such as a project listed by its number and by its path: "<name> and <name> are both <run>, the project
    of this run: keep one of them";
  - the run does not say its address or its project: "nothing says which of its delivery trackers is the project of this
    run: run WALL-E in its pipeline, or give --api-url and --project; it lists <trackers>";
  - the profile gives a tracker by the number of its project, and it is another one than that of R18, or the run does
    not say its path: "<name> gives its project by a number, <number>: give its path, by which the texts name it".

#### The author reminders

- **R8.** When the profile has a `categorisation.reminders` object, WALL-E reminds the people who can complete an
  open work item that misses categorisation criteria (BOT-04): once the writes of the dependency run are sent (R5),
  it plans the reminders from the work items as that run plans to leave them (`dependencies.md` R23), reads the
  comments and the links it needs, prints and sends its own writes (R16) and prints the coverage (R17). The object
  holds `marker`, the label a reminded item carries, and `startDate`, `YYYY-MM-DD`, the day from which the author
  is the one reminded (R11), both required; and, optional, `delayDays` (2), `followUpDays` (7) and `maxFollowUps`
  (3), whole numbers of 0 or more, `noAnswerLabel` (the marker followed by "-no-answer") and `commentMarker`
  (`<!-- categorisation-reminder -->`), a hidden comment `<!--…-->`. It is validated with the rest of the profile
  (`skeleton.md` R6), a value that is not a whole number of 0 or more being refused as "<key>: expected a whole
  number of 0 or more". Without the object WALL-E does nothing of R9 to R17: it reads no comment, sends no reminder
  and prints nothing more; and when the connector does not declare "labels" and "comments" (`providers.md` R9), it
  only prints "Reminders: none, the tracker does not support labels and comments."
- **R9.** When WALL-E lists what a work item misses, it takes, in the order of the profile, each criterion of
  `categorisation.md` R1 that has no value on the item (R2 there), with its name, its prefix and its rule, "only
  one" for an exclusive prefix and "at least one" otherwise, the reminder writing the prefix followed by "…", or each label
  of a listed criterion in its place; then, when the rule of the precise themes applies (R3
  there), one entry for each theme to specify, named "Precise theme", with the rule "choose a sub-theme of" and,
  as prefix, the theme followed by the separator. A theme to specify does not make the criterion of the themes
  missing here, as it does in the categorisation view. The labels of the project are those of every work item
  read, open or closed. A work item that misses nothing is *complete* (BOT-16).
- **R10.** When WALL-E plans the reminders at an instant, it looks at the open work items only (BOT-16, BOT-21,
  BOT-23). An item that carries the marker and is complete is a *lift*. An item that carries the marker and is not
  complete is a *follow-up candidate* when `followUpDays` and `maxFollowUps` are both above 0, it does not carry
  the "no answer" label, and its last update is on or before the day `followUpDays` days before the instant, both
  days taken in UTC, so that the hour of the job never delays a follow-up by a day. An item without the marker
  that is not complete and was created `delayDays` days before the instant or earlier, to the second, is a *first
  reminder*. An item without a readable creation date gets no first reminder, and one without a readable update
  date no follow-up. An item is *older* when the day of its creation date is before `startDate`, or when it has
  no creation date, and *new* otherwise. The first reminders go the new items first, from the oldest to the most recent, then the older ones,
  from the most recent to the oldest; the follow-up candidates go from the longest without update.
- **R11.** When WALL-E names the recipients of a reminder, they are the author of a new item; for an older item,
  its assignees, as its author may have left, and its author when it has no assignee; nobody when the item has
  none of them (BOT-17).
- **R12.** When the profile names the theme labels (`dependencies.themes`), WALL-E suggests with a reminder the
  themes of the related work items: those the blocked-by section of the item declares (`dependencies.md` R2) and
  those its links name in the same project (`providers.md` R8), in the order of their numbers, the item itself and
  the items WALL-E did not read left out. From each related item it takes each theme (a value of the themes'
  prefix, `categorisation.md` R2) that is a leaf there, the related item carrying no label that starts with the
  theme followed by the separator, and that the reminded item neither carries nor specifies with a sub-theme of
  its own. The suggestions are sorted by label and cut to 8, each with the numbers of the items that carry it;
  they never count in what the item misses, and an item whose links cannot be read keeps those of its section
  (BOT-18).
- **R13.** When WALL-E writes a reminder, the comment holds, in this order (BOT-19): one line with the recipients,
  each as "@<username>", then "Please complete the categorisation of this work item. It misses:" for a first
  reminder, "Reminder <n>/<maxFollowUps>: this work item is still incomplete. It misses:" for the follow-up `n`,
  and "Last reminder: this work item is still incomplete. It misses:" when `n` reaches `maxFollowUps`; an empty
  line; one line for each entry of R9, "- **<name>**: <rule> `<prefix>…`"; when there are suggestions, an empty
  line, "Themes of the linked or blocking work items, to add if they also concern this one:", an empty line and
  one line for each, `- ~"<label>" (#<n>, #<m>)`; an empty line, "Please also check that **every** theme concerned
  is present, at the most precise level.", an empty line and `The label ~"<marker>" is removed automatically once
  the work item is complete.`; on the last reminder, `No reminder follows: the work item stays flagged with the
  label ~"<no answer label>".`; an empty line and the comment marker, which the reader does not see.
- **R14.** When WALL-E prepares the follow-ups, it reads the comments of each candidate, in the order of R10, and
  counts those that hold the comment marker and that the tracker did not write itself: that count is the number
  `n` of the follow-up (BOT-21). It stops reading once as many follow-ups are ready as the cap of R15 allows, and
  reads them all with `--force`. A count of 0 is a marker somebody set by hand: the item gets the text of the first
  reminder. A candidate that counts more reminders than `maxFollowUps` is *exhausted*: nobody is notified again
  (BOT-22). A candidate whose comments cannot be read is postponed, with "wall-e: #<n>: comments unreadable:
  <error>; follow-up postponed" on the standard error, which does not change the exit code.
- **R15.** When WALL-E shares a run, `--max-reminders N` (30 by default, 0 or more) caps the first reminders and
  the follow-ups together (BOT-05, BOT-24). One place in three, rounded down and at least one, is reserved for the
  older items, as far as there are some; the new items take the other places in their order, the follow-ups ready
  take what the new items leave of those, and the older items take the rest, in their order. `--force` keeps
  every first reminder and every follow-up. The exhausted items and the lifts are not capped. What is not kept
  waits for the next run, which plans it again.
- **R16.** When WALL-E sends the reminders, it prints each action before sending it, as R5 does, "#<n>: <text>" or
  "dry run: #<n>: <text>" followed by the requests recorded: the first reminders kept, the follow-ups kept, the
  exhausted items, then the lifts (BOT-20, BOT-22, BOT-23, BOT-26).
  - A first reminder is "reminder to <recipients>: missing <names>", the recipients as "@<username>" joined by ", "
    and the names those of R9; "reminder without recipient: missing <names>" when there is nobody; and "; suggested
    themes: <labels>" at the end when there are suggestions. WALL-E adds the marker label, then posts the comment
    (R13): the label first, so that a comment that fails is never posted twice.
  - A follow-up is "follow-up <n>/<maxFollowUps> to <recipients>: missing <names>", written like a first reminder,
    and "reminder …" when `n` is 0. WALL-E posts the comment; when `n` reaches `maxFollowUps`, it adds the "no
    answer" label first, so that no follow-up comes after the last one.
  - An exhausted item is "<maxFollowUps> follow-up(s) without answer: label "<no answer label>" set, nobody
    notified": WALL-E adds that label and posts nothing.
  - A lift is "marker lifted: the work item is complete": WALL-E removes the marker and the "no answer" label in
    one change.

  A label that cannot be written leaves its comment unsent. An action that fails prints "wall-e: #<n>: <error>" on
  the standard error, the others go on, and it counts in the failed writes of R5 (exit 1). In a dry run the
  comments and the links are read, and nothing is sent (`providers.md` R15).
- **R17.** When WALL-E has planned the reminders, it prints, before its actions, "Reminders: <r> work item(s) to
  remind, <f> possible follow-up(s), <l> marker(s) to lift (criteria: <names>; reminder after <delayDays> day(s),
  to the author since <startDate>, to the assignees before)."; and, when a first reminder or a follow-up waits for
  the next run, "Slice of this run: <k> reminder(s), <p> postponed to the next run; <g> follow-up(s), <q>
  postponed.", the follow-ups postponed being the candidates neither kept nor exhausted (BOT-26). After its
  actions it prints the coverage (BOT-25): "Coverage: <m> incomplete work item(s) left to remind (<a> created
  since <startDate>, <b> earlier), <q> follow-up(s) postponed, <e> write(s) of the dependency run postponed.", the
  items left being the first reminders not kept; then "At <N> reminder(s) per run: about <runs> more run(s) to
  cover them all.", the runs being the items left divided by the cap, rounded up, when some are left and the cap
  is above 0; or "Every open work item was reviewed." when none is left and no write of the dependency run was
  postponed; and "Warning: new work items arrive faster than they are reminded: raise --max-reminders." when a new
  item is left.

### Business rules and data

- **Variables** keep the reference's names, so the pipeline and its schedules need no change at cutover:
  `CI_API_V4_URL` and `CI_PROJECT_ID`, set by GitLab CI; `GITLAB_TRIAGE_TOKEN`, a masked variable holding a project
  access token with the `api` scope and a role that may edit issues; `TRIAGE_DRY_RUN`, set on a schedule to try it. Those
  that R18 adds, `CI_PROJECT_PATH`, `GITHUB_API_URL` and `GITHUB_REPOSITORY`, are set by GitLab CI and GitHub Actions.
- **The profile** is a file of the project's repository, or of the job's image, holding the keys of `skeleton.md` R6
  and the `dependencies` object of `dependencies.md` § Interfaces; it never holds the token.
- **Defaults and bounds**: 50 writes per run (`--max-writes`, from 0, 0 sending none); an alert above 500 planned
  writes; 30 reminders per run (`--max-reminders`, from 0), a reminder after 2 days, a follow-up after 7 days
  without update, 3 follow-ups, 8 suggested themes; a read gives up after 20 s and is tried 4 times in all when it
  cannot connect (`providers.md` R7).
- **Exit codes** (BOT-10): 0 done; 1 some writes failed, tried again at the next run; 2 bad input or tracker
  unreadable, nothing written; 3 alert threshold passed, nothing written, no reminder either.
- **The marker label** says that an item was reminded: WALL-E never reminds it a second time, only follows it up,
  and lifts the label once the item is complete. The **"no answer" label** says that the follow-ups are over.
  GitLab creates a label that does not exist yet when it is first set.
- **The comment marker** is how WALL-E counts its reminders on an item: it keeps no store. A profile that takes
  over a project the reference reminded gives the reference's marker and "no answer" label, so that nobody is
  reminded from the start again.
- **The reminder texts** use the references GitLab renders, `@user`, `~"label"` and `#n`.
- **No backup**: WALL-E has no local store, so it gives the connector a backup that keeps nothing, as the reference's
  script took none; the guard still refuses any loss (`providers.md` R12).

### Errors and edge cases

- A dry run: the connector's plan mode (`providers.md` R15) reads, re-reads and guards as the real run does and sends
  nothing; a write it refuses is a failed write, exit 1, so a dry run shows what a real run would refuse.
- An item whose links cannot be read, a missing milestone, a mutual block: a note, and the run goes on
  (`dependencies.md` R16 to R18).
- A description changed by a person while WALL-E runs: that rewrite fails, exit 1, and is planned again at the next
  run (`dependencies.md` R22).
- A blocker of another project, named by its address in a blocked-by section, in a profile of one tracker: WALL-E takes
  its number for one of its own project, as the application does then.
- A blocker of another project that only a native link names, and that the token of WALL-E may not read: a GitLab does
  not list this link (`providers.md` R50), so WALL-E lifts the blocked label that the application, with the token of a
  person who reads both projects, sets. Named in the section, the blocker counts for both.
- A blocker of another project that only a native link names, and whose development is finished: no row says so to
  WALL-E, which sets the blocked label that the application lifts. Named in the section, the blocker is lifted for both.
- Two pipelines at once: each reads and guards on its own; the last write wins, as in the reference.
- `--max-writes 0`: nothing is sent; every write is postponed and listed in the slice line.
- `--max-reminders 0`: no reminder and no follow-up is sent, and no comment is read, so no exhausted item is
  found; the lifts are still written.
- An item completed between two runs: its marker is lifted at the next run, whoever completed it.
- An item updated by anybody, a comment or a label: its next follow-up waits `followUpDays` days again; the
  reminder itself updates the item.
- A marker removed by hand from an incomplete item: the item gets a first reminder again, after `delayDays`.
- A closed work item: never reminded, and its marker stays.
- A criterion list that is empty: every item is complete, so WALL-E only lifts markers.
- A title or a note with control characters: printed as it is; WALL-E prints no title.

### Non-functional requirements

- **Token.** Never printed, on success or failure; tests run with a recognisable token and search every output for it.
- **Network.** Only the tracker of the profile or the variables, and with several trackers only one that the profile
  lists (R18); tests reach 127.0.0.1 only.
- **Parity.** WALL-E plans with the same common code as the application (`dependencies.md`), compiled for linuxX64.

### Success criteria

- R1: the address and project from the options, the variables or the profile, and the white space around the token; a
  real run against the synthetic
  tracker sends the run's writes (`WallETest.kt::takesItsSettingsFromThePipeline`,
  `WallETest.kt::runsTheDependencyRunForReal`); a profile without request tracker that holds a key no longer used keeps
  the requests of a description (`WallETest.kt::keepsTheRequestsOfADescription`).
- R2: every mode and origin, an unknown value stopping (`WallETest.kt::takesTheModeFromTheVariable`); the fixture
  `ci-robot/dryRunMode.json` replays.
- R3: the notes and the summary (`WallETest.kt::runsTheDependencyRunForReal`).
- R4: the alert in write mode and in dry run, the slice, `--force` (`WallETest.kt::capsAndOrdersTheWrites`).
- R5: each write printed and sent in order (`WallETest.kt::runsTheDependencyRunForReal`); the dry run prints the
  requests it would send and sends nothing, then the real run sends those requests; a failed write gives exit 1
  (`WallETest.kt::dryRunPlansWhatTheRealRunSends`, `WallETest.kt::reportsFailedWrites`).
- R6: `WallETest.kt::namesMissingConfiguration`, `WallETest.kt::reportsProfileProblems`,
  `WallETest.kt::reportsReadErrors`, `WallETest.kt::outputNeverShowsTheToken`,
  `WallETest.kt::writesToNoReadOnlyTracker`.
- R7: `WallETest.kt::readsOverHttpWithCurl`, `WallETest.kt::caBundleFollowsSslCertFile`,
  `WallETest.kt::helpPrintsUsage` (the Curl engine's CA bundle is the file of `SSL_CERT_FILE` when it names one, the
  default path otherwise). A real handshake, through a proxy and with an authority made for the run, in the image of
  the job: the step of `continuous-integration.md` R11.
- R21: the variable chosen, each line, and a proxy value that no line shows
  (`WallETest.kt::namesTheProxyVariableWithoutItsValue`); the lines libcurl leads to, in the image:
  `continuous-integration.md` R11.
- R22: `WallETest.kt::saysWhatToCheckAboutCertificates`; in the image: `continuous-integration.md` R11.
- R18: the options, the variables of GitLab CI and of GitHub Actions, the number and the path, the same project at
  another address (`PipelineTrackerTest.kt::takesTheTrackerOfItsPipeline`); a run writes to this tracker only, with its
  access, and a repository of GitHub stops it (`WallETest.kt::worksOnTheTrackerOfItsPipeline`); a blocker of another
  project keeps its row and its state, from a native link or from the row, and its number is none of this tracker's, in
  the run (`DependencyRunTest.kt::believesTheRowsOfTrackersNotRead`), in the reminders
  (`ReminderRunTest.kt::suggestsNoThemeOfAnotherProject`) and in what WALL-E sends, the links refused included
  (`WallETest.kt::keepsTheBlockersOfOtherProjects`).
- R19: the line of the tracker, absent with one (`WallETest.kt::worksOnTheTrackerOfItsPipeline`,
  `WallETest.kt::runsTheDependencyRunForReal`).
- R20: the four sentences (`PipelineTrackerTest.kt::stopsWithoutOneTracker`); the exit code, and nothing on the standard
  output (`WallETest.kt::worksOnTheTrackerOfItsPipeline`).
- R8: the keys, their defaults and their refusals (`ProfileTest.kt::validatesTheReminderSettings`; the schema
  and the example profile are held to them by the tests of `skeleton.md` R7); WALL-E reminds
  after the dependency run, in a dry run and for real, and prints nothing more without the object
  (`WallETest.kt::remindsAfterTheDependencyRun`, `WallETest.kt::runsTheDependencyRunForReal`); a connector without
  comments (`ReminderRunTest.kt::needsLabelsAndComments`).
- R9: `RemindersTest.kt::listsWhatAnItemMisses`; the fixture `ci-robot/missingCriteria.json` replays.
- R10: `RemindersTest.kt::plansRemindersFollowUpsAndLifts`; the fixture `ci-robot/reminderPlan.json` replays.
- R11: `RemindersTest.kt::namesTheRecipients`; the fixture `ci-robot/reminderRecipients.json` replays.
- R12: `RemindersTest.kt::suggestsTheThemesOfRelatedItems`; the fixture `ci-robot/suggestedThemes.json` replays;
  the links read from the tracker, and those that cannot be read (`ReminderRunTest.kt::remindsFollowsUpAndLifts`).
- R13: `RemindersTest.kt::writesTheReminderText`.
- R14: the number read from the comments, the marker set by hand, the exhausted item, the comments that cannot be
  read (`ReminderRunTest.kt::numbersFollowUpsFromTheComments`).
- R15: `RemindersTest.kt::sharesTheRun`; the fixture `ci-robot/reminderShare.json` replays; the cap, `--force`
  and what is read (`ReminderRunTest.kt::capsTheRemindersOfARun`); the option
  (`WallETest.kt::remindsAfterTheDependencyRun`, `WallETest.kt::namesMissingConfiguration`).
- R16: the actions, their order and their requests (`ReminderRunTest.kt::remindsFollowsUpAndLifts`); with a plan
  nothing is sent (`ReminderRunTest.kt::plansTheWritesWithoutSendingThem`); a label that fails
  (`ReminderRunTest.kt::aFailedLabelSendsNoComment`); WALL-E prints and sends them, in a dry run and for real
  (`WallETest.kt::remindsAfterTheDependencyRun`). A failed action counts through the loop of the writes of R5.
- R17: `RemindersTest.kt::summarisesTheCoverage`; the fixture `ci-robot/reminderCoverage.json` replays; the lines
  of a run (`ReminderRunTest.kt::remindsFollowsUpAndLifts`, `ReminderRunTest.kt::capsTheRemindersOfARun`).

#### Acceptance step (the owner's)

- **A1. Shadow run of the dependency run.** Replaced on 2026-12-26 by a comparison of both versions on a copy of the
  data (#28). The step read: on the owner's side, against the reference tracker and one project of
  the reference profile, from one live state that nobody changes meanwhile: the reference's script runs in write
  mode with `--force`, its transport replaced by a recorder that answers the reads from the tracker and records each
  write instead of sending it (`conformance.md` R12, R13: `python -m oracle.shadow ci-robot`); then `wall-e
  --dry-run --force --profile <the reference profile, translated>` runs on the same project. **What is compared**:
  the writes, as method, path and body, in the comparison of the journal kind (in order within a path, as a multiset
  across paths), by `python -m oracle.shadow compare`, and the exit codes, with question 6 of `dependencies.md` as
  the one difference known beforehand. **Pass**: zero difference; only that verdict and the number of writes
  compared are written in #28, never the tracker's data (decision 0006). **The owner provides**, at that time: the
  reference tracker and a token, the reference profile's `dependencies` settings, the recorder in the reference
  repository, and a place to run the binary (a pipeline of a scratch project, or a machine that reaches the
  tracker). What this repository proves with invented data is `WallETest.kt::dryRunPlansWhatTheRealRunSends`: on the
  synthetic tracker, the dry run's requests are the ones the real run sends.

### Out of scope / deferred

Each feature of the inventory that this slice does not cover goes to the slice of the [plan](../plan/README.md),
Phase 5, named here, or leaves parity.

- **Leaves parity, owner's decision of 2026-12-18**: the generation of a script disappears with native WALL-E, and
  with it BOT-07 (the script fitted to the host repository), BOT-27 (the settings embedded in the script), BOT-28 (the
  generation's refusals) and BOT-29 (the job's generated rules and comments). WALL-E reads its settings from the
  profile at run time instead, validated when it starts (R6).
- **The job definition**, BOT-08: no longer generated; § Interfaces gives the job to copy, with the same shape as the
  reference's (a schedule carrying a variable of its own, the first stage, no cache).
- **Leaves parity with the reminders** (#120, § Decisions): the sentence of the reference's first reminders,
  which it still counted beside its marker (BOT-21); the workflow state its text named (BOT-19); a start date left
  empty, which meant the day of the run (BOT-04).
- **A shadow run of the reminders**: A1 compares the dependency run only. The reminders' requests carry texts in
  another language than the reference's, so they have no zero-difference comparison; a dry run prints each
  request they would send (R16).
- **How the binary reaches the pipeline** (the inventory's genericity note): a release file of `build.md` R10, copied
  or downloaded by the job; the choice belongs to the owner's environment (`skeleton.md` A1).

## 2. Technical solution

### Design

- `wall-e` (linuxX64Main), `Main.kt`: `main` reads the variables of § Interfaces and calls `run(args, env, out, err)`,
  which returns the exit code, so the tests call it in process. `run` parses the options, decides the mode with
  `dryRunMode` (R2), loads the profile with `parseProduct` (a POSIX read of the file), of which it takes the one tracker
  (`Product.single`) or that of its pipeline (`Product.trackerOfPipeline`), builds `GitLabTracker` with the Curl client,
  the profile's `DescriptionWrites` (a backup that keeps nothing) and, in a dry run, a plan list; reads the work items
  once, for the run and, with several trackers, for `Product.linksAround` (R18); then `DependencyRun(tracker, settings,
  GitLabTracker.WORK_ITEM_LINK, profile.requestLink, across, believesRows).plan(items)` (`dependencies.md` R45), the
  summary (R3), the alert and the slice (R4), and `apply` write by write, printing the requests the plan list gained
  (R5). With reminders in the profile, it then gives the work items the run planned, the instant, the cap and the number
  of writes postponed to `ReminderRun.plan`, prints the journal's lines, applies its actions through the same loop, and
  prints the coverage (R8, R16, R17). `run` takes the instant as a parameter, the system clock by default, so the tests
  fix it.
- `core`, `robot/Reminders.kt`, pure but for `ReminderRun`: `missingCriteria` (R9), `reminderPlan` (R10),
  `reminderRecipients` (R11), `suggestedThemes` (R12), `reminderText` (R13), `reminderShare` (R15), `reminderCoverage`
  and `coverageLines` (R17). `ReminderRun(tracker, categorisation, dependencies, workItemLink, requestLink, elsewhere)`
  is the part that reads and writes: `plan` reads the comments (R14) and the links (R12) and answers a
  `ReminderJournal`, its lines, its problems, its actions and its coverage; `apply` sends one action, the label before
  the comment (R16). It is in `core` with the engine, so that the JVM tests run it against the connector.
- `core`, `robot/PipelineTracker.kt`: `Product.trackerOfPipeline(apiUrl, project, env)` (R18), pure, takes the two
  options and the variables and answers the profile of the tracker, or fails with the sentence of R20 as a profile that
  is not valid does, so that WALL-E prints both the same way. `Product.linksAround(own, items, native, workItemLink,
  requestLink)` (R18), pure too, answers the `TrackerLinks` of that tracker (`product.md` § Design), the others having
  no work item.
- `core`, `robot/DryRunMode.kt`: `dryRunMode(flag, variable)` (R2), pure, in `core` so that the conformance replay,
  which cannot depend on `wall-e`, reaches it.

### Data model and migrations

None: WALL-E stores nothing.

### Interfaces

| Command | Effect |
|---|---|
| `wall-e --profile PATH [--dry-run] [--force] [--max-writes N] [--max-reminders N] [--api-url URL] [--project ID_OR_PATH]` | The dependency run (R1 to R6), then the reminders (R8 to R17). |
| `wall-e --help`, `wall-e --version` | Usage (R7), version (`build.md` R5). |

| Variable | Use |
|---|---|
| `GITLAB_TRIAGE_TOKEN` | The token (R1), never an option. |
| `CI_API_V4_URL`, `CI_PROJECT_ID` | The API address and the project, after the options and before the profile (R1); with several delivery trackers, what names the one to work on (R18). |
| `CI_PROJECT_PATH`, `GITHUB_API_URL`, `GITHUB_REPOSITORY` | With several delivery trackers only, what names the one to work on (R18). |
| `TRIAGE_DRY_RUN` | The mode (R2). |
| `SSL_CERT_FILE`, `https_proxy`, `HTTPS_PROXY`, `http_proxy`, `all_proxy`, `ALL_PROXY`, `no_proxy`, `NO_PROXY` | Certificates and proxy (R7), and what WALL-E says of them (R21, R22). |

The usage: "usage: wall-e --profile PATH [--dry-run] [--force] [--max-writes N] [--max-reminders N] [--api-url URL]
[--project ID_OR_PATH]", "wall-e --help | --version", a sentence saying where the token, the mode, the address and the
project come from, and one saying that they name the tracker when the profile lists several.

**Profile keys** (R8), in the optional `categorisation` object of a profile (`categorisation.md` § Data model):

| Key | Type | Required | Rule |
|---|---|---|---|
| `categorisation.reminders` | object | no | the author reminders; none without it |
| `categorisation.reminders.marker` | string | yes | the label of a reminded item, such as `needs-categorisation` |
| `categorisation.reminders.startDate` | string `YYYY-MM-DD` | yes | items created from that day go to their author, the earlier ones to their assignees (R11) |
| `categorisation.reminders.delayDays` | whole number, 0 or more | no | days left to the author before the first reminder; 2 by default |
| `categorisation.reminders.followUpDays` | whole number, 0 or more | no | days without update before a follow-up, 0 for none; 7 by default |
| `categorisation.reminders.maxFollowUps` | whole number, 0 or more | no | follow-ups after the first reminder, 0 for none; 3 by default |
| `categorisation.reminders.noAnswerLabel` | string | no | the label left when the follow-ups are over; the marker followed by `-no-answer` by default |
| `categorisation.reminders.commentMarker` | string `<!--…-->` | no | the hidden comment that ends each reminder and counts them; `<!-- categorisation-reminder -->` by default |

`missingCriteria(labels, known, criteria, themes)` answers `Missing(name, prefix, rule)`, the rule `ONE`, `SEVERAL`
or `SUB_THEME`; `reminderPlan(items, criteria, themes, settings, now)` a `ReminderPlan(reminders, followUps, lifts)`
of `Reminder(item, missing, followUp)`, `followUp` being `null` for a first reminder and the number read from the
comments otherwise; `reminderRecipients(item, startDate)` usernames; `suggestedThemes(item, byNumber, linked,
themes, section)` a list of `Suggestion(theme, items)`; `reminderText(reminder, recipients, suggestions,
settings)` the comment; `reminderShare(reminders, followUps, cap, startDate)` the pair kept;
`reminderCoverage(reminders, kept, followUpsPostponed, engineWritesPostponed, cap, startDate)` a `Coverage`,
which `coverageLines` words. `themes` is `null` when the rule of the precise themes is off.
`ReminderAction(item, text, addLabels, removeLabels, comment)` is what `ReminderRun.apply` sends.

`dryRunMode(flag: Boolean, variable: String?)` answers `DryRunMode(simulate, origin)`, the origin `FLAG`, `VARIABLE` or
`VARIABLE_ABSENT`, or `null` for a value it does not recognise; the fixture's `dryRunFlag` and `variable` are its
parameters.

The image of the job is a Linux for x86-64 with glibc 2.17 or later, not a musl one such as Alpine, with zlib and,
for HTTPS, the certificates of the public authorities in `/etc/ssl/certs/ca-certificates.crt` or in the file that
`SSL_CERT_FILE` names (R7); `continuous-integration.md` R10 checks the images. The image below has them as it is. In
Debian or Ubuntu slim images, install the package `ca-certificates`; Fedora and Arch Linux have it.

The job, to copy into the project's `.gitlab-ci.yml`. It takes the release from GitHub and checks it; where the
runners cannot reach GitHub, keep the file in the project and leave the download out. `WALL_E_VERSION` is the last
release, written here at each one (`build.md` R12). Run the version of the HERMES that writes the profile: an older
WALL-E can refuse it, as 1.0.0 refuses a profile without `dependencies.requestLink`, a key that later versions neither
ask for nor write (`skeleton.md` R6), and as 1.1.0 refuses one that leaves out a word of `dependencies`
(`dependencies.md` R46). The project gives the variable `GITLAB_TRIAGE_TOKEN` (protected and masked) and `WALL_E_RUN=1`
on the schedule:

[//]: # (x-release-please-start-version)

```yaml
wall-e:
  image: buildpack-deps:trixie-curl
  stage: .pre
  rules:
    - if: '$CI_PIPELINE_SOURCE == "schedule" && $WALL_E_RUN == "1"'
  cache: []
  variables:
    WALL_E_VERSION: "1.3.0"
  script:
    - WALL_E="wall-e-$WALL_E_VERSION-linux-x64"
    - RELEASE="https://github.com/SKOHscripts/hermes/releases/download/v$WALL_E_VERSION"
    - curl -fsSL -O "$RELEASE/$WALL_E" -O "$RELEASE/SHA256SUMS"
    - sha256sum --check --ignore-missing SHA256SUMS
    - chmod +x "$WALL_E"
    - ./"$WALL_E" --profile .hermes/profile.json
```

[//]: # (x-release-please-end)

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1, R3 to R7 | `wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt` | `WallETest.kt` |
| R2 | `DryRunMode.kt`, `Main.kt` | `WallETest.kt`, `ConformanceReplayTest.kt` |
| R8 | `Profile.kt`, `profiles/profile.schema.json`, `profiles/example.json`, `Main.kt`, `Reminders.kt::ReminderRun` | `ProfileTest.kt`, `ProfileFilesTest.kt`, `WallETest.kt`, `ReminderRunTest.kt` |
| R9 to R13 | `Reminders.kt` | `RemindersTest.kt`, `ConformanceReplayTest.kt`, `ReminderRunTest.kt` |
| R14, R16 | `Reminders.kt::ReminderRun`, `Main.kt` | `ReminderRunTest.kt`, `WallETest.kt` |
| R15, R17 | `Reminders.kt`, `Main.kt` | `RemindersTest.kt`, `ConformanceReplayTest.kt`, `ReminderRunTest.kt`, `WallETest.kt` |
| R18 to R20 | `PipelineTracker.kt`, `Main.kt`, `Run.kt`, `Section.kt`, `Reminders.kt` | `PipelineTrackerTest.kt`, `DependencyRunTest.kt`, `ReminderRunTest.kt`, `WallETest.kt` |

### Decisions and pitfalls

- **WALL-E writes** (2026-12-18, #73): the skeleton's refusal to run without `--dry-run` (`skeleton.md` § Decisions)
  ends with the dependency run; the mode follows the reference's variable again (R2), so a schedule tried in dry run
  is switched to writing by its variable alone.
- **The dry run is the connector's plan mode** (2026-12-18, #73): the reference's simulation only listed what it
  planned; WALL-E sends each write to a connector that records it instead, so the dry run prints the exact requests
  (R5), which the shadow run compares. It also re-reads and guards, so a refused rewrite fails a dry run too.
- **The profile is a file the job names** (2026-12-18, #73): the generated script embedded the settings; WALL-E reads
  them at run time, so a setting changes without regenerating anything. The address and the project still default to
  the pipeline's variables, so one profile serves the job and the application. Rejected: settings in variables, which
  cannot hold lists and markers readably.
- **The writes are sorted and capped by WALL-E, not by the run** (2026-12-18, #73): the application will send every
  write of its run; the cap is the robot's, as in the reference (BOT-15). The sort is stable, so an item's link writes
  come before its rewrite, whose sync marker then sees them.
- **The dry run is capped like the real run** (2026-12-18, #73): the reference's script says that its simulation
  shows the full list above the alert threshold, but then caps it as in write mode; WALL-E does what the script does
  and its message promises no full list (R4). Asked as a question of this slice; the owner's answer (2026-12-18) keeps
  the cap and changes the message rather than the behaviour.
- **`dryRunMode` is in `core`** (2026-12-18, #73): the replay of `conformance` cannot reach `wall-e` (`build.md`
  § Business rules); the function is a pure rule of a few lines. The reference's words in its own language are left
  out, as the fixture excludes them.

- **The reminders are a step of their own, after the engine's writes** (2026-12-19, #120): the reference printed
  one count line and one slice line for the engine and the reminders together, before any write. WALL-E keeps the
  lines of R3 and R4 as they are and prints the reminders' own count, slice and coverage around their actions
  (R17): a profile without reminders keeps its log unchanged, and the step is one call. What is planned does not
  move: the reminders read the items as the run plans to leave them, postponed writes included, as the reference
  did, so a priority the propagation is about to set is not asked from the author.
- **The marker, the "no answer" label and the comment marker are keys of the profile** (2026-12-19, #120): the
  reference had the marker in its settings, and built the other two from words of its own language. A team that
  takes over a project it reminded gives them in `noAnswerLabel` and `commentMarker`: without them WALL-E would
  count no earlier reminder and start the follow-ups again. The defaults are English.
- **The start date is required** (2026-12-19, #120): empty, the reference took the day of the run, which silently
  sent every reminder to the assignees. A profile that asks for reminders says from when the author answers.
- **Leaves parity** (2026-12-19, #120): the sentence of the reference's first reminders, counted beside the marker
  (an item reminded only then counts fewer follow-ups, so it may get up to `maxFollowUps` more); and the workflow
  state the text named, "it cannot move to" a fixed state: the text says what is missing and nothing about the
  workflow, which belongs to each team's profile.
- **The texts are English constants of `core`** (2026-12-19, #120): the job's log and the comments are in one
  language, as the reference's were. A second language is a message catalogue for WALL-E, asked by no one yet.
- **Days in UTC** (2026-12-19, #120): the follow-up delay compares days, not seconds, as the reference does, so a
  job that starts a few seconds earlier than the day before still follows up. Both days are UTC days; the older
  items are told by the first ten characters of the creation date, as the tracker writes it.
- **`ReminderRun` is in `core`** (2026-12-19, #120): the native tests of WALL-E run on linuxX64 only; the step is
  proved on the JVM against the GitLab connector and its stub, and WALL-E keeps the options, the clock and the
  printing.
- **One run, one tracker** (2026-12-27, #257, R18): a pipeline has the token of its own project, and that of a tracker
  never leaves for another address. Rejected: a run over every tracker of the profile, which would need the token of
  each in every pipeline and would write the same items from several jobs.
- **The address and the project both choose, or nothing does** (2026-12-27, #257, R18). Rejected: the project alone, which
  two GitLab may share; and, when the run does not say one, that of the profile, as with one tracker: the token of a
  pipeline would then go to an address that the pipeline never named.
- **WALL-E believes the row of a blocker of another project** (2026-12-27, #257, R18): it has no token to read the other
  tracker, and a project token rarely reads another project. In the application, which reads every tracker, a blocker
  that is unread blocks whatever its row says (`product.md` R19): read so by WALL-E, every row lifted by the application
  would set the blocked label again at each run of the pipeline, and the application would lift it at each of its own.
  A native link comes first, but for "development finished": the near-final states are labels, which no link gives.
- **The native links are read, or the run stops** (2026-12-27, #257, R6, R18): without them, WALL-E would lift the
  blocked label of each work item that only such a link blocks, which the application sets. A GitLab that refuses them
  is one to take `links` out of the `parts` of: both then leave them aside.
- **Another project given by its number stops the run** (2026-12-27, #257, R20): HERMES learns the path of such a
  project from the work items that it reads, and WALL-E reads none there. `lib#7`, typed in a section, would name
  nothing, and be lost when the section is written again. The profile of the pipeline may be a file of its own: in that
  of the application, a project that changes from its number to its path is another project for what HERMES keeps.
- **The number and the path are both compared** (2026-12-27, #257, R18). Pitfall: `CI_PROJECT_ID` is a number, while most
  profiles hold the path, which is in `CI_PROJECT_PATH`. `--project` stands alone: with it, the path of the pipeline would
  name a second project.
- **A repository of GitHub is recognised, then refused** (2026-12-27, #257, R18): without its variables, WALL-E would say
  in a job of GitHub Actions that nothing names the project of the run, which is not what stops it. Working there stays
  out of scope (`providers.md`): the token, the dry run (`providers.md` R15) and the texts of the reminders are GitLab's.
- **A tracker that WALL-E does not find is a problem of the profile** (2026-12-27, #257, R20): exit 2 and the start of its
  other lines, not a code of its own, as the pipeline reads "bad input, nothing written" either way.
- **A second read of the project is not made**: `RunPlan` gives the items it planned (`dependencies.md` R23).
- **The reminder for a marker set by hand** posts the first text without the marker write, as the label is there;
  it is printed "reminder", and shares the places of the follow-ups (R15), as in the reference.

- **What WALL-E says of the way is measured** (2026-12-29, #341, a debug build against a fake proxy and a test
  authority; CI runs four of these ways with the release binary, `continuous-integration.md` R11). libcurl answers the
  same error, "Could not connect to server", to a proxy that is off and to one that refuses the tunnel with 403, 407 or
  502, and the same "peer certificate not OK" to an unknown authority, another name and a date passed: the lines of R21
  and R22 say what to check, not a cause. libcurl follows `all_proxy` too, proxies `localhost`, and reads `*` in
  `no_proxy` only when it is alone, unlike the application (`providers.md` R30): WALL-E does not guess whether
  `no_proxy` applies, it says so. Set aside: sharing the application's choice of the proxy, which follows other rules;
  showing the host and the port of the proxy, as a job log is read by more people than the application's console. A
  proxy that answers an `http` request itself reads as the tracker's answer (R6).

### Open questions

None.
