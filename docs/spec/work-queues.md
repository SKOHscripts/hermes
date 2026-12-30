# Work queues

_Role: what to work on next, and in which order: the queue of each open work item, from the step closest to delivery
to the one furthest from it; the order inside a queue, by readable rules that follow the dependencies; the waiting
list, grouped by blocker; the inconsistencies of the data; and the sharing of each queue between weighted initiatives,
and the plan by release, the load of each release against the team throughput with the same items grouped by
release and by theme, as pure functions of `core`, with the profile keys that say which workflow state feeds which
queue; and the "To do" page of the application, which shows those plans, keeps its settings and gives the copies for
the team. Files covered:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/queues/WorkQueues.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/queues/ReleasePlan.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/queues/Initiatives.kt`,
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/queues/PlanItems.kt`, and the `workQueues` keys of
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/profile/Profile.kt` and `profiles/profile.schema.json`; for
the page, `ToDoPage.kt`, `ToDoView.kt`, `Taken.kt` and `Texts.kt` of `app/src/jvmMain/kotlin/com/skohscripts/hermes/app/`, with
`app/src/jvmMain/resources/messages.properties` and `app/src/jvmMain/resources/to-do.js`. Tests:
`WorkQueuesTest.kt`, `PlanOrderTest.kt`, `ReleasePlanTest.kt`, `WorkQueuesBudgetTest.kt`, `ProfileTest.kt`,
`ProfileFilesTest.kt`, `ToDoPageTest.kt`, `TakenTest.kt`, `TextsTest.kt`, and the replay of
`conformance/fixtures/work-queues/` in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-19: the planner (#80), then the "To do" page, its settings and its copies (#86); the
plan by release, its capacity panel and its view on 2026-12-23 (#178). The figures that lead to their queue (R40 as
rewritten) implemented on 2026-12-25 (#245); the explanation before the queues and the column of the dependencies alone
(R27, R32 as rewritten) on 2026-12-27 (#317). The plan read from top to bottom, whose rules are in
[`plan-order.md`](plan-order.md) (R2, R3, R9 to R11, R16 to R19, R27, R28, R32, R33), on 2026-12-27 (#198). The plan of
a short profile (R23 as rewritten, R41) on 2026-12-27 (#349). The project that holds nothing (R24 as rewritten) and
the profile without blocked label (a part of R41) on 2026-12-27 (#353). The page of a product of several trackers
(`product.md` R43), and what it says during a first reading (a part of R24), on 2026-12-27 (#257, #356). One list for
several trackers (`product.md` R45), then the subjects that an initiative takes, then the labels left out (R42), on
2026-12-29 (#258). One work item taken from a tracker that is not in "To do" (R43), specified and implemented on 2026-12-30 (#461): the
owner approved it that day, with a free hand on the design ([decision 0024](../decisions/0024-a-tracker-is-added-from-the-settings.md)).
Tickets: #80, #86, #178, #198, #245, #257, #258, #317, #349, #353, #356, #461.

## 1. Business need

### Problem and goal

A product owner decides every week what the team works on next. The milestone of a work item does not answer: it says
when the item ships, not what to pick up on Monday. Today the reference implementation answers with its "To do" page:
one queue per step of the workflow, the steps closest to delivery first, so that what is started is finished before
anything else is opened; inside a queue, an order made of rules a reader can check, where an item that unblocks
another one comes before it and takes its urgency; the items that wait for somebody else apart, grouped by what they
wait for; and each queue shared between initiatives in proportion to a weight, so that a favoured initiative comes up
more often and the others are not forgotten. This slice rewrites those computations in the core (plan, Phase 5, "Work
queues"), with the steps of the workflow given as configuration (decisions 0004 and 0006), then the page that shows
the plan, where the product owner sets the initiatives and copies the list for the team.

### Users and roles

- **Product owners and leads** read the plan and send it to the team; they set the initiatives and their weights.
- **Team members** take the first lines of the queue of their step.
- **The "To do" page** of the application calls these functions with the cached work items and shows
  what they answer. No role is checked here.

### Requirements

- **R1.** When HERMES plans the work, it plans the open work items only: a closed item is in no queue, in no group of
  the waiting list and in no inconsistency, and the plan's total is the number of open items (QUE-20).
- **R2.** When HERMES decides the step of an open item, it takes the first of these that applies (QUE-18): the item
  is in the blocked state, and it goes to the waiting list; it has an acceptance value, and it goes to the acceptance
  queue of that value, "acceptance validated", "acceptance in progress" or "acceptance to assign" for the three values
  that the profile names, compared in any case, and "acceptance to launch" for any other value; its workflow state is
  near-final, and it goes to "almost finished", whatever queue the profile maps that state to (`plan-order.md` R1); it
  has another workflow state, and it goes to the queue to which the profile maps that state, compared in any case, the
  first queue of R3's order when the profile lists a state under several, and "other states" when the profile maps it to
  none (QUE-19); it has no state, and it goes to "to qualify", or to "next to start" when the key
  `workQueues.withoutState` says so (`product.md` R14). An item of a profile that names no acceptance prefix has
  no acceptance value.
- **R3.** When HERMES gives the queues, it gives them from the step closest to delivery to the step furthest from it
  (QUE-01): almost finished, acceptance validated, acceptance in progress, acceptance to assign, acceptance to launch,
  integrated, to integrate, control and monitoring, development, next to start, to specify, to draft requirements, other
  states, to qualify; then "after unblocking", which is no step (R17). A queue without an item is not given.
- **R4.** When HERMES reads the dependencies that order the plan, it counts the work-item blockers only, never the
  requests (QUE-21): an open item waits for each of its work-item blockers that is open and not in a near-final state,
  itself left out; a blocker that is closed, in a near-final state or not among the items read counts for nothing.
  The depth of an item is 0 when it waits for nothing, and otherwise one more than the greatest depth of what it waits
  for; in a cycle, the link that closes the cycle is ignored, so every depth is finite. What an item unblocks is every
  item that waits for it, directly or through others, itself left out. In a product of several trackers, what an item
  waits for in another one counts for its depth, and what it unblocks there for the number it unblocks (`product.md`
  R18).
- **R5.** When HERMES decides the urgency of an item on its own, it compares, in this order (QUE-02): its importance,
  must-have first, then none, then optional; its due date when that date is passed or at most the due-soon window
  ahead (30 days by default, ≥ 0, 0 switching this rule off), the earliest first, an item without such a date after
  them; its priority level, the highest first, an item without priority last; its due date whatever it is, the
  earliest first, an item without due date last. The milestone of the item plays no part.
- **R6.** When an item unblocks an item whose own urgency is stronger than its own, HERMES gives it that urgency, the
  strongest among everything it unblocks, items of the waiting list included, and names the item it comes from, the
  one with the lowest number when several have that urgency (QUE-02). An item that unblocks nothing more urgent keeps
  its own urgency and names nothing.
- **R7.** When HERMES orders the items of a queue, it compares, in this order (QUE-02): the urgency of R6; the depth of
  R4, the item that waits for nothing first, so that a blocker never comes after what it blocks; the number of items
  it unblocks, the most first; the day it entered its state, the earliest first, its day of creation standing for an
  unknown entry day, an item with neither coming last; its number. The order is total: the same items always give the
  same plan.
- **R8.** When HERMES gives a line of a queue, it gives with the item what explains its place (QUE-03): the items it
  unblocks directly, in the order of R7; the item its urgency comes from (R6), or none; whether its due date is
  passed; the number of days since it entered its state, or nothing when that day is unknown (QUE-31: the page does not
  show it, as in the reference, § Decisions); and whether it is in the solvable state that the profile names (QUE-12).
- **R9.** When HERMES gives the waiting list, it groups the items of the blocked state by what they wait for (QUE-04):
  each work-item blocker that is not lifted (open and not in a near-final state, or not among the items read, the item
  itself left out), and each request blocker that is not lifted. An item that waits for several blockers is in the
  group of each; an item of the blocked state with no such blocker is in no group. The items of the blocked state that
  wait for each other in a circle are one group, in the order of the links from the lowest number, and none of them is in
  the group of another of the circle (`plan-order.md` R7). The items of any other group are in the order of R7. The groups
  are ordered by the urgency of their first item, then the group holding the most items first, then a work-item blocker
  before a request and a request before a circle, then the blocker's number, the lowest one of a circle. The waiting
  count is the number of items of the blocked state, in a group or not. A blocker of another project has a group too,
  which comes, for the same number, after the work-item blockers of this one (`product.md` R18).
- **R10.** When HERMES lists the inconsistencies of the data, it gives, in this order and each with its items by
  number, the kinds that have at least one item (QUE-05): in progress without assignee, an item outside the blocked
  state whose queue expects an assignee (acceptance in progress, to integrate, control and monitoring, development) and
  that has none, the queue of an item almost finished being here the one that the profile maps its state to
  (`plan-order.md` R1); cites an open blocker without the blocked state, an item outside the blocked state with a blocker
  of R9; blocked state without blocker, an item of the blocked state with no blocker of R9; no state, an item of "to
  qualify"; no priority, an item without priority level, whatever its queue.
- **R41.** When the profile does not name what an inconsistency of R10 rests on, HERMES leaves this kind out: "no state"
  without workflow states, "no priority" without a priority scale, "cites an open blocker without the blocked state"
  without a `blockedLabel`. Such an item lacks nothing that the profile asks for.
- **R11.** When a queue limit above 0 is given (10 by default, ≥ 0, 0 for no limit), HERMES gives at most that many
  lines in each queue that is not started (acceptance to assign, acceptance to launch, next to start, to specify, to
  draft requirements, other states, to qualify, after unblocking) and at most that many groups of the waiting list, the
  first ones in their order, with the full count of the queue and the number of lines or groups left out; the queues in
  progress, "almost finished" among them, are always whole (QUE-22). A work item that a person took (R43) is shown beyond the
  limit, in its place, and so is the group of the waiting list that holds one.
- **R42.** When an open work item bears a label that `workQueues.leftOut` of its tracker names, compared in any case,
  "To do" leaves it out: it is in no queue, in no group of the waiting list as an item that waits, in no inconsistency,
  and neither in the view by release nor in the capacity (R36, R37). Without the key, no work item is left out.
  - The rest of the plan is the one that it would have with it. What waits for it still does: such an item stays in the
    waiting list, which names the work item left out as its blocker (R9, R28), as no line of the page has it (R17). The
    lines still say that they unblock it (R8), and take its urgency (R6) and its initiative (R14).
  - Only "To do" and what rests on its plan, the figures of the home page (`skeleton.md` R36) and the tip on the limit of
    the queues, leave it out: it stays in the work items, the report, the releases, the themes and the insights.
  - The total of R1 counts it, and the plan gives the number of work items left out: the total is the items of the
    queues, those of the waiting list and those left out.
  - Under the figures of R40, the page says, for each tracker that has some, "<n> open work items are left out of this
    page by a label: " ("1 open work item is" for one), then each label with the number of its work items, "epic (2)",
    the label leading to their list on the page "Work items" (`backlog.md` R2), a plain text when that page does not cover
    the tracker (`product.md` R48), then the link to the setting (`settings.md` R10). A work item with two of these labels
    counts for each. No copy takes this line.
- **R43.** When a person who has the right `workItems.write` takes an open work item of a tracker that HERMES reads whole and whose
  `parts` leave `queues` out (`product.md` R48), "To do" lists it with the others until it is closed or given back. HERMES alone
  keeps this choice: it writes nothing in the tracker, which may be one that it only reads (`product.md` R7).
  - **Where**: "Put in “To do”" stands on the form of such a work item (`backlog.md` R9), beside each one that the search of similar
    work lists (`machine-learning.md` R30) and in the closest ones (`product.md` R22), beside each one that the page "Links" names, a linked request that HERMES read whole included (`links.md` R3), and at the end of
    the panel below, beside a field that takes its name, "lib#12", or "12" when one such tracker alone has an open work item of this number. One that is taken has
    "in “To do”" in its place, which leads to that panel; a closed one has neither. In a table, the words of the button stay on one line. The answer is the page where the button was,
    with "lib#12 is in “To do”.". Any other name takes nothing, and the notice is "HERMES knows no open work item lib#99 outside “To do”.". Unless the name has
    one of the trackers that are read whole and are not there, it says what to write, with all of them: "Write its tracker and its number, as lib#12 or desk#12.".
    For a number that several of them have open, it is "Several trackers have an open work item 12. Write the one that you want: lib#12 or desk#12.".
  - **Its place** is that of any other (R2 to R19), in the words of its tracker, on the common scale of several trackers
    (`product.md` R45). One that bears no workflow state of its profile is in "next to start", whatever `workQueues.withoutState`
    says: who took it says that it can start. No label of `workQueues.leftOut` (R42) keeps it out.
  - What it waits for in its tracker, and that is not lifted, makes it wait as a blocker that was not read does (R9). The other work items of
    that tracker have no line, give no urgency and count in no total.
  - Its tracker brings no initiative, no weight of the other themes and no limit: the shares and the limit are those of the list without
    it, 10 lines when it is alone. A subject that an initiative names covers it. The limit cuts the others only (R11): who took it wants to see it.
  - The inconsistencies (R10) name it under "blocked state without blocker" only: what else it lacks is for the team of its tracker
    to say.
  - **The page** has the tracker in its lines, in the filter "Tracker" and in the view by release (R39), and does not say that it is
    not there. "Capacity" (R38) and "Settings of this page" have no block for it: its pace is that of another team. The line of the work item
    has under its title "taken on 2026-12-30 by lead", the role that took it, or "taken on 2026-12-30" while no role signs in
    (`roles-permissions.md` R4), which the copies take with it. "How this list is built" says "Of lib, this list has only the work items that a
    person took, all of them, whatever the limit."
  - Under the list, first of the panels, "Taken from another tracker" is there as soon as the product has such a tracker; its line is "nothing is taken", "1 work item" or "<n> work items". It has a table of those taken, by the day they were: the work item
    with its title, "Taken", and "Give back", which takes it out of the list; then the field above. Who may not write has neither
    the button nor the field.
  - **What counts it**: "To do" and what rests on its plan, the figures of the home page (`skeleton.md` R36), "What HERMES sees"
    (`insights.md` R15) and "Load" (`machine-learning.md` R33). Every other page, figure and export leaves it out as it leaves its
    tracker out.
  - **It leaves by itself** once the cache has it closed. The page says so once, above its figures, to the first person who may write:
    "lib#12 “<title>”, taken on 2026-12-30 by lead, is closed: it has left this list." HERMES then forgets that it was taken: open again,
    it does not come back.
  - What HERMES can no longer list is never lost in silence. The page says "lib#12 “<title>”, taken on 2026-12-30 by lead, " then
    "moved to app#45: it has left this list." (`product.md` R11), "is no longer in its tracker: it has left this list.", or "is of a
    tracker that HERMES no longer reads: it has left this list.", each with "Do not say it again", until somebody who may write presses
    it. A tracker that was never read, or that a refresh could not read, changes nothing.
  - A tracker that gets the part `queues` has all its work items in the list; those that were taken are no different there, and are
    taken again if it loses the part.
- **R12.** When HERMES cleans the initiatives that a user typed, it trims each name and each theme; removes from a
  theme the prefix of the theme labels when it starts with it, in any case, and trims it again; drops the empty themes
  and the themes already listed in the row, keeping the first; cleans the subjects of the product of the row
  (`product.md` R45) in the same way, but for the prefix; drops a row whose name is empty or that has neither theme nor
  subject left; and reads the weight as a whole number, a negative one becoming 0, and a missing or unreadable one
  becoming 1 (QUE-25). The order of the rows is kept: it is the rank of the initiatives.
- **R13.** When HERMES shares places between ordered lists with a weight each, it interleaves them by smooth weighted
  round-robin (QUE-09): at each place, every list that still has items and a weight above 0 adds its weight to its
  credit, the list with the highest credit gives its next item, the first list winning a tie, and the total of those
  weights is taken from its credit; a list that runs out leaves its share to the others. Each list keeps its order.
  The lists of weight 0 come after all the others, each whole, in their order.
- **R14.** When HERMES attaches an open item to an initiative, it takes the initiative of the best rank among those
  that cover one of its themes and those that cover a theme of an item it unblocks (R4), and names the unblocked item
  it comes from when that rank is better than its own, the one with the lowest number when several give it (QUE-10,
  QUE-23). An initiative covers a theme equal to one of its themes, or below one of them in the hierarchy of themes,
  compared in any case; and, in a product, the items of the subjects that it names (`product.md` R45). An item that no
  initiative covers belongs to the other themes, which rank after every initiative.
- **R15.** When HERMES shares a queue between initiatives, it interleaves (R13) the lists of the initiatives, in rank
  order and then the other themes with their own weight (1 by default, ≥ 0), each list in the order of R7; it does so
  first for the items that are not optional, then for the optional ones, which always come after all the others
  (QUE-11). An item is optional when its importance is optional, or, when its urgency comes from another item (R6),
  when that item's importance is optional: an optional item that unblocks a more important one is not optional here.
- **R16.** When the sharing of R15 has put a blocker after an item that waits for it (R4), HERMES moves the blocker
  just before that item, so that no line of a queue comes before what it waits for in the same queue (QUE-10); it
  repeats until no such pair remains, with at most as many moves as the queue has lines.
- **R17.** When an item of the blocked state waits for work items only, at least one work-item blocker of R9 and no
  request blocker of R9, and each of them stands on a line of the queues above as R11 leaves them, or above it in the
  same queue, HERMES takes it out of the waiting list and plans it in "after unblocking" (QUE-13, `plan-order.md` R3 to
  R5): the queue is shared like the others (R15), then each line that stands before one of its blockers of the same queue
  goes just after the last of them, chains included. HERMES gives with each line the work items it waits for, in the
  order of the list.
- **R18.** When HERMES gives the waiting list of a plan shared between initiatives, it groups as in R9 the items of the
  blocked state that R17 leaves there, and each group takes the best rank among the initiatives of its items (R14); the
  groups are ordered by that rank, then as in R9, and limited as in R11. The waiting count is the number of the items
  that are in a group.
- **R19.** When HERMES gives a plan shared between initiatives, it gives with it (QUE-17, QUE-24): the total of R1; for
  each initiative of weight above 0, and for the other themes when their weight is above 0, its share of the places,
  its weight as a percentage of the total of those weights, rounded to the nearest whole number, a half going to the
  even one; for each queue, its full count, the number of its items per initiative for those that have at least one,
  in rank order, the number of its optional items, the lines left out by R11, and whether it shows the solvable
  column, which is the case of each queue to which the profile maps the solvable state (QUE-12); and the number of
  optional items of all the queues.
- **R20.** When HERMES reads a work item of the delivery tracker for the plan, it reads through the profile: open or
  closed; its workflow state, the most advanced of the profile's workflow states among its labels, compared in any case;
  the blocked state, when it has the profile's blocked label; its acceptance value, what follows the acceptance prefix
  in its first label that starts with it, in any case, trimmed; its priority level, by the priority scale
  (`dependencies.md` R12); its importance, must-have or optional, by the first of its labels that is one of the two
  importance labels; its themes, each label of the theme family (`dependencies.md` R16) without the prefix; its
  work-item blockers and its request blockers that are not lifted, declared in the blocked-by section of its description
  (`dependencies.md` R2); its assignees, its due date, its day of creation, and the day it entered its state, as the cache recorded it
  (`storage.md` R19); and its release with the day that release is due, which the plan does not read and the order
  of a theme does (`themes.md` R7).
- **R21.** When a profile has a `workQueues` object, HERMES validates it with the rest of the profile (`skeleton.md`
  R6), by the rules of § Interfaces: the workflow states of each queue fed by a state, the solvable state, the
  acceptance prefix and its three values, the two importance labels. A profile without it is valid, and R23 says what
  its plan is.

#### The "To do" page

- **R22.** When `GET /to-do` is requested, HERMES answers 200 with a page titled "To do · HERMES" that shows the heading
  "To do" with the line under it and its buttons (R25, R33; `application-theme.md` R10), the figures of R40, the plan of
  the cached work items of the profile's project (`storage.md` R13), read through the profile (R20) and shared between
  the kept initiatives (R14 to R19), for today, the day of the machine in its own time zone. The page reads nothing from
  the tracker. Above the plan, and outside what the copy buttons take, stands the block of the insights that the page
  holds (`insights.md` R3). Under the plan come the folded panels of the page, in this order: the view by release (R39),
  the capacity (R38) and "Settings of this page", whose line reads "lines per queue, priorities by initiative" and which
  holds the two forms of R30 and R31. It and the page of work items each link to the other (`skeleton.md` R11). In a
  product of several trackers, it covers them as `product.md` R43 says, with one list as R45 there says. The same work
  confirmed in two of them keeps its two lines, each naming the other; a blocker that a person confirmed blocks here even
  when HERMES only knows it (`product.md` R25, R71).
- **R23.** When the profile lacks the `dependencies` or the `workQueues` object, or some of their keys, the page shows
  the plan all the same, with the default of each (`dependencies.md` R46, § Interfaces). With a name and a delivery
  tracker alone, every open work item is in "to qualify", in the order of R7: those with a due date first, the earliest
  one leading. Above the figures, the page then says what would sort them, and leads to the setting (`settings.md` R10):
  "The profile names no workflow states: the queues need them." without `dependencies.workflowStates`, or "The profile
  does not say which workflow state feeds which queue." when `workQueues.stateQueues` names none. The button "Copy next
  developments and analyses" is left out when no state feeds "next to start" nor "to specify", since it copies these two
  queues (R33), unless an item without state goes to "next to start" (`product.md` R14).
  While no open work item bears a state of the profile, the sentence and the link of `label-words.md` R2 take the place of
  what this requirement says, unless the profile takes an item without state for one that is ready (`product.md` R14).
- **R24.** When the cache holds no open work item of the project, the page shows, in place of the list, "The cache
  holds no open work item: refresh the backlog." (QUE-29) until the project was read once, or, while HERMES reads it by
  itself, the sentence of `storage.md` R29; and after that "The project has no open work item: those you create in the
  tracker show here after a refresh."; the refresh line, the "Refresh" button and the panel "Settings of this page" stay,
  without the figures, the copy buttons and the other panels.
- **R25.** When the page is shown, the line under its title ends with its refresh line: " · last refresh <yyyy-MM-dd
  HH:mm>", the time of the project's last refresh (`storage.md` R12) in the machine's time zone, written in the
  monospace, or " · never refreshed"; "Refresh" is a text button beside the title (`application-theme.md` R10). When
  `POST /refresh` is requested, HERMES runs the refresh (`storage.md` R16), one at a time, without the trackers that it
  was reading by itself at that moment (`storage.md` R28), and redirects (303) to the page whose form sent it,
  `/work-items`, `/milestones`, the page of a release, `/insights` or `/product` when its `back` parameter says so (`backlog.md` R1, R15;
  `insights.md` R1; `product.md` R44)
  and `/to-do` otherwise; the next display of either page shows once "Refreshed: <n> work items read, <o> open, <c>
  closed, <p> no longer listed." (the notice of PRV-20), or, when the refresh failed, "The refresh failed: <message>.
  The cache is as it was.", which HERMES also writes on its standard error after "refresh: ", then, on the page alone,
  what to do about it (`providers.md` R46).
- **R26.** When the plan has open items, the list starts with the title "Work to do, by step and by priority: as of
  <today>" and the summary line (the display of QUE-17): "<n> open work items" ("1 open work item" for one), then ", <k>
  of them optional" when some are, then ": " and, for each queue given, its count and its name in lower case, separated
  by " · ", then "<w> waiting", then, when a label leaves work items out (R42), "<n> left out (<labels>)".
- **R27.** When the page shows a queue, it gives its name, its count, ", <k> of them optional" when some are, and, when
  initiatives are kept and the queue holds items of several, the count of each (R19); then a table with one column per
  datum (QUE-14): "Initiative", only when initiatives are kept, the name of the line's initiative or "Other themes",
  followed by "via #<n>" when it comes from an unblocked item that the line does not name already (R14); "Item",
  "#<number>" linking to its web address; "Title", as text, with under it, for an item in progress and with learning on, the time that
  remains until it leaves its state (`machine-learning.md` R20); "Solvable", only in a queue that shows the solvable column
  (R19), saying "Solvable" for the lines in that state (QUE-12); "Due date", the day, in bold and followed by
  "(overdue)" when passed; "Dependencies", what ties the item to others and nothing else (the display of QUE-03),
  separated by " · ": "unblocks #a, #b"; "priority for #x" when its urgency comes from an item it does not unblock
  directly; and "blocked by" with all that the item still waits for whatever its state, its work items then its requests
  (R9), written as the blockers of R28, or, in "after unblocking", "after #a, #b" in its place (`plan-order.md` R8). The
  work items of other projects follow those of the tracker (`product.md` R18), and for you alone, under them, before which day each, as each request that HERMES read whole, will
  probably not be closed (`machine-learning.md` R71). The cell of an item tied to no other is
  empty. Under the table, "+ <h> more, in the same order." when lines are left out by the limit.
- **R28.** When the plan has waiting groups, the page shows "Waiting (<count>): by blocker, " followed by "the first
  initiative first" when initiatives are kept and "the most penalising first" otherwise, then a table (QUE-30):
  "Initiative", only when initiatives are kept; "Blocker", a work item as in R27, linked when it is cached or when
  the profile gives the address of a work item, and followed by "(further down its queue, not shown)" when its line is one that the
  limit leaves out of a queue (`plan-order.md` R4), a request as "<request word> #<number>", linked when the profile
  gives the address of a request, or a circle as "Circle: #a waits for #b, #b waits for #a" (`plan-order.md` R7), and under a work item of
  another tracker, a request that HERMES read whole among them, for you alone, before which day it will probably not be closed (`machine-learning.md` R71). Such a
  request (`product.md` R77) is a blocker of another project: once a refresh found it in a text, it has its name, `desk#101`, then its title, and leads to its own address. Once closed, it blocks no more; "Items
  held", each as "#<number> <title>" on its line. Under it, "+ 1 more blocker." or "+ <h> more blockers." when groups
  are left out.
- **R29.** When the plan has inconsistencies, the page lists them under "Inconsistencies to fix", each as "<kind>
  (<count>): #a, #b", the items linked (the display of QUE-05).
- **R30.** When the page is shown, a form gives the queue limit of the project, 10 until it is set; when `POST
  /to-do/limit` is requested with a field `limit` that is a whole number from 0, HERMES keeps it for the project, and
  with anything else it changes nothing; both redirect (303) to `/to-do` (QUE-06). When `GET /to-do` carries
  `?limit=<n>`, a whole number from 0, the page uses it for this display without keeping it. Under the form the page
  says "Queues not started and the waiting list are limited to <n> lines." or "Everything is shown.".
- **R31.** When the page is shown, a form gives the initiatives of the project (QUE-08, the form of QUE-25): one row
  per initiative with its rank, its name, its themes separated by ", " and its weight, three blank rows of weight 1,
  and the weight of the other themes, 1 until it is set; above the form, "Priorities by initiative: " is followed by
  "<rank>. <name> (weight <w>)" for each and "other themes (weight <w>)", or by "no initiative: every theme
  shares the queues equally". The themes of the cached items are offered as suggestions. A product of several trackers
  adds a column for the subjects that an initiative takes (`product.md` R45). When `POST
  /to-do/initiatives` is requested, HERMES orders the rows by their rank, a rank that is not a whole number counting
  as the position of its row, the rows of equal rank in their order; splits the themes on commas and semicolons;
  cleans the rows (R12); reads the weight of the other themes, empty for 0, unreadable for 1, negative for 0; keeps
  the result for the project; and redirects (303) to `/to-do`. Nothing is written to the tracker.
- **R32.** When the plan has open items, the page explains how the list is built, before the queues: under the title
  "How this list is built", between the summary line (R26) and the first queue (R27), in what both copies take: the
  initiatives in order, each with its themes, then its subjects as "subject <name>", and "about <p> % of the places of
  each queue", or "after the others" for a weight of 0, and the other themes likewise; then the rules of the planner
  in sentences (the order of the queues, what is almost finished when the profile names a near-final state, the
  sharing, the order inside a theme with the due-soon window unless it is 0, the urgency a blocker takes, what comes
  after unblocking, the solvable column, the optional items, the reason of the waiting list).
- **R33.** When the user presses "Copy for the team", the browser copies the list of R26 to R29 and R32, in the order
  of the page, as rich text and as plain text (QUE-15); when they press "Copy next developments and analyses", it
  copies the same with the title "Next developments and analyses, by priority: as of <today>", without the summary
  line, with the rules that apply to them only, and with the queues "next to start" and "to specify", then the lines of
  "after unblocking" that wait for nothing out of this copy and the count of the others (QUE-16, `plan-order.md` R10).
  The copied list carries its styles on each element, so that a mail client keeps them, in the light colours of the
  suite theme (`application-theme.md` R14): its links in the accent, what is quieter in the secondary colour, what is
  wrong in red. The button says "Copied" for two seconds; when the clipboard refuses, the browser falls back to
  copying the selected list, and the button says "Copy failed: select the list and copy it." when that fails too
  (QUE-26). Neither copy takes what was learned (`machine-learning.md` R20, R71).
- **R34.** When a form of the page (R25, R30, R31) reaches HERMES with an `Origin` header that names another origin than
  the one it was sent to, HERMES answers 403 and does nothing, so that another site open in the user's browser cannot
  change the settings or start a refresh. A site that passes for the application's own origin by its name is
  refused before, on every route (`skeleton.md` R21).
- **R35.** When a page shows a text of its own (headings, column names, sentences, queue and inconsistency names),
  it takes it from the catalogue of the language that the profile names (`language`, `skeleton.md` R6):
  `messages.properties` in English, the default, and `messages_fr.properties` in French, which has the same keys
  with the same arguments. The page says its language (`lang`). The words of the instance (the request word, the
  names of states and themes) come from the profile and from the tracker.

#### The plan by release

- **R36.** When HERMES gives the plan by release, it takes the open work items, but those that a label leaves out (R42),
  in the order to handle them (`themes.md` R7) and groups them by release, the releases in the order of their first item
  and the items without release as one group among them (QUE-07). In a release, the items that bear the same leaf themes form a group, the
  groups in the order of their first item and the items of a group in the order of the plan; the leaf themes of an
  item are those of its themes that none of its other themes continues after the separator, by name, so that
  "core:api" hides "core" (the groups of QUE-28). HERMES gives with the plan the work items each open item still
  waits for (R9).
- **R37.** When HERMES gives the load of a release of R36, it gives how many open work items it has and how many
  of them are left to do, those that are not in a near-final state (`forecast.md` R1); its due date, the one its
  first item carries, when it is a real day; and, when it has a due date (QUE-27): the weeks left, the days from
  today to the due date divided by 7, to one decimal, below 0 once the date is passed; whether it is overdue, its
  due date before today; the rate needed, the work items left to do of this release and of every release due
  before it, one due the same day counting when the plan lists it first, divided by the weeks left, to one
  decimal, and none when no week is left; and whether it is above a team throughput given in work items a week:
  overdue, or a rate needed above that throughput. A release without due date and the items without release have no
  weeks left and no rate, and are neither overdue nor above the throughput.
- **R38.** When the plan has open items, the page shows a folded panel titled "Capacity", whose line reads
  "<n> dated releases" ("1 dated release", "no dated release"), then ", <k> overdue" and ", <k> above the team
  throughput" when some are, the second counting the releases that are not overdue. The panel gives the sentence of
  the team throughput and of its measurement period (`forecast.md` R16), measured over the whole cache on the day
  of the page; the sentence "A work item counts as done once it is closed or in a near-final state. The rate needed
  counts what is left to do in the release and in those due before it."; and a table of the releases of R36, the
  dated ones first, by due date, the order in which the rate accumulates, then the others in the order of R36:
  "Release", its title, which leads to its page (`forecast.md` R36), or "No release"; "Open work items"; "Due date", the day or "no due date"; "Weeks left"; and
  "Rate needed (cumulative)", a red chip "overdue" for an overdue release, else "<r> a week", followed by an
  amber chip "above the throughput" when it is (R37). A cell without figure holds "-".
- **R39.** When the plan has open items, the page shows under the list a folded panel titled "By release and
  theme", whose line reads "in the order to handle them: importance, release, priority, state" (QUE-07, the detail
  of QUE-28). It holds the button "Copy this view" and the view: the title "Work items to handle, in order: as of
  <today>"; for each release of R36, "Release <title>, due <day>", "Release <title>, no due date" or "No release", the title
  leading to its page on screen and staying a plain text in the copy (`forecast.md` R36),
  followed by "(<n> work items)" ("1 work item"); under it the numbered list of its groups, each "Theme <a + b>",
  its leaf themes joined by " + ", or "No theme"; and under each group the numbered list of its items, each as
  "#<number>" linking to its web address, "[P<priority> · must-have]", or "optional", with the parts the item has, its title, then,
  separated by " · ": its workflow state, "blocked" in the blocked state, "no state" without one, unless the profile
  names none (R41); its assignees, or "unassigned"; and "blocked by" with the work items it still waits for and its
  requests, written as the blockers of R28. The button copies the view as rich text and as plain text, with the
  messages and the fallback of R33, and the view carries its styles on each element; like the list, it is shown on a
  light sheet in both themes (`application-theme.md` § Decisions).
- **R40.** When the plan has open items, the page shows above the list a card of figures
  (`application-theme.md` R11): the count of open work items, named "open work items" ("open work item" for one)
  and followed by "<k> optional" when some are; the count of each queue given, under its name in lower case; and
  the count of the waiting items, named "waiting"; then, when there are some, the count of those that a label leaves out
  (R42), named "left out", which leads to the line that names the labels. The name of a queue's figure and "waiting" are
  links to that queue and to the waiting list lower on the page; "waiting" is a link only when the page has a waiting
  list. A
  copy leaves out the places these links lead to, as it leaves out the one of the list itself. They are the counts
  of the summary line of R26, and no copy takes them. Between the card and the list, a line in the secondary colour says 'What "Copy for the team" takes,
  as a mail shows it:', or, when some lines have what was learned (`machine-learning.md` R20), '…, without the lines marked "learned":'.

### Business rules and data

- **Configuration** (decision 0006). The steps of the workflow are the instance's: the profile's optional `workQueues`
  object (R21, § Interfaces) maps workflow states to the seven queues fed by a state, names the solvable state, the
  acceptance prefix with its three values, and the importance labels. The notions that the dependency run already
  reads stay where they are, in the profile's `dependencies` object (`dependencies.md` R25): the workflow states in
  order, the near-final states, the blocked label, the priority scale, the theme family and the texts of the
  blocked-by section. A profile may leave out either object, or any of their keys (R23).
- **Two orders, on purpose.** The queues order the work without the release (R5): they say what to pick up next.
  The plan by release orders it with the release (`themes.md` R7): it says what each date asks for. Both read the
  same items (R20) and the same dependencies (R4).
- **The team throughput** of the capacity panel is the one of the forecast (`forecast.md` R2): the work items done
  a week over the last 12 weeks, or since the first one done when the window holds none. The panel and the page of
  the milestones say it with the same sentence.
- **A work item as the planner sees it** (R20): its number; open or closed; its workflow state or none; whether it is
  in the blocked state; its acceptance value or none; its priority level, from 1, or none; its importance, must-have,
  optional or none; its themes, without the label prefix; its work-item blockers and its request blockers that are
  not lifted; its assignees; its due date, its day of creation and the day it entered its state, each possibly
  unknown.
- **The fifteen queues** (R3), with what feeds each and two traits:

  | Queue | Fed by | Not started (R11) | Expects an assignee (R10) |
  |---|---|---|---|
  | almost finished | the near-final states, without an acceptance value | no | as the queue that the profile maps the state to |
  | acceptance validated | the acceptance value "validated" | no | no |
  | acceptance in progress | the acceptance value "in progress" | no | yes |
  | acceptance to assign | the acceptance value "to assign" | yes | no |
  | acceptance to launch | any other acceptance value | yes | no |
  | integrated | workflow states of the profile | no | no |
  | to integrate | workflow states of the profile | no | yes |
  | control and monitoring | workflow states of the profile | no | yes |
  | development | workflow states of the profile | no | yes |
  | next to start | workflow states of the profile | yes | no |
  | to specify | workflow states of the profile | yes | no |
  | to draft requirements | workflow states of the profile | yes | no |
  | other states | a workflow state that the profile maps to no queue | yes | no |
  | to qualify | no workflow state | yes | no |
  | after unblocking | the blocked state, once each blocker stands on a line above (R17) | yes | no |

  The three acceptance values are the profile's words; the names of the queues are the page's texts, not data.
- **Dates** are the tracker's ISO 8601 texts, of which the first ten characters are the day; today is given by the
  caller. A due date that is not a real day is no due date. The day an item entered its state, or was created, is
  compared as text, so an unreadable one only orders the item among its equals.
- **Themes** form a hierarchy by the separator of the theme family (`dependencies.md` R16): with the separator ":",
  the theme "core:api" is below "core".
- **An initiative** has a name, the themes it covers and a weight, a whole number ≥ 0; its rank is its place in the
  list, from the first. The other themes have a weight of their own.
- **Numbers** of items and requests are positive integers.
- **Settings of the page**, kept per project in the local store (`storage.md` R17): the queue limit (`toDo.queueLimit`,
  a whole number from 0, 10 by default), the initiatives (`toDo.initiatives`, the cleaned list of R12) and the weight
  of the other themes (`toDo.otherWeight`, a whole number from 0, 1 by default). A kept value that cannot be read
  counts as not set.
- **Names of the queues**, in the catalogue: "Almost finished", "Acceptance validated", "Acceptance in progress",
  "Acceptance to assign", "Acceptance to launch", "Integrated", "To integrate", "Control and monitoring", "Development",
  "Next to start", "To specify", "To draft requirements", "Other states", "To qualify", "After unblocking". **Names of the
  inconsistencies**: "In progress without assignee", "Cites an open blocker without the blocked state", "Blocked state
  without blocker", "No state", "No priority".
- **The request word** is the profile's `dependencies.requestSource`; the addresses of a work item and of a request
  are its `dependencies.workItemAddress` and `dependencies.requestAddress`, where `{id}` stands for the number.
- **A link** is written only for an address that starts with `http://` or `https://`, as on the page of work items.

### Errors and edge cases

- No item, or closed items only: a total of 0, no queue, no group, no inconsistency.
- An item that names itself as a blocker: the reference is ignored everywhere (R4, R9), as the dependency engine does
  (`dependencies.md` R7).
- A blocker that is not among the items read (another project's, or one removed since): it orders nothing (R4), but
  the item still waits for it (R9, R10), under a group of its own in the waiting list.
- A cycle of blockers: the items keep finite depths (R4) and each one unblocks the others; none of them is lost. Those
  of the blocked state are one group of the waiting list (R9).
- An item of the blocked state without any blocker: it counts in the waiting count of R9, is in no group, and is
  listed as "blocked state without blocker" (R10).
- A workflow state listed under two queues of the profile: the first queue of R3's order takes the item (R2).
- An acceptance value with a workflow state: the acceptance queue wins (R2).
- No initiative: every item belongs to the other themes, and the queues keep the order of R7.
- Every weight at 0: no share is given (R19), and the lists follow each other whole, in rank order (R13).
- Two initiatives covering the same theme: the first one takes the item (R14).
- A weight typed that does not fit a signed 32-bit integer: unreadable, so 1 (R12).
- A cycle of blockers in one queue shared between initiatives: the moves of R16 stop at their bound; no line is lost.
  "After unblocking" never holds one (R17).
- A profile without theme family: no item has a theme. A profile without blocked label: no item is in the blocked
  state (R20). A profile without `dependencies.headings`: no item waits for another one (`dependencies.md` R47), and one
  of the blocked state is listed as "blocked state without blocker" (R10).
- A queue limit, a due-soon window or a weight of the other themes below 0, or a today that is not a real day: the
  caller's error, refused with a message that names the bound.
- A release due today: 0.0 week left, no rate needed, and not overdue yet (R37).
- A release whose open items are all in a near-final state: nothing left to do; its rate is 0.0 when nothing is left
  in the releases due before it either (R37).
- A team that has done no work item yet: its throughput is 0, so every rate above 0 is above it; the sentence of
  the panel says that the throughput is undetermined (R38).
- A due date that is not a real day: the release has no due date (R37). A profile without theme family: every group
  of the view is "No theme" (R39).
- A refresh requested while another one runs: it waits, then runs (R25). While HERMES reads by itself, it waits, then
  reads the other trackers only, and its notice counts both (`storage.md` R28).
- A title, a theme or a name with markup: shown as text, never interpreted (R27, R31).
- A browser without script: the page and its forms work; only the three copy buttons do nothing (R33, R39).
- A `limit` parameter that is not a whole number from 0: ignored, the kept limit applies (R30).

### Non-functional requirements

- **Performance**: a project of 2,000 open work items in one queue, a tenth of them blockers of another, is planned
  with three initiatives in under 2 s on the JVM.
- **Portability**: common code only, compiled for the JVM and linuxX64 (`build.md` § Business rules); no clock is
  read, today being a parameter.
- **Determinism**: the same items and settings always give the same plan (R7).
- **Accessibility**: tables have column headers and a caption; nothing is said by colour alone (an overdue date says
  so); the forms' fields have labels; the page works without script, the copies excepted.
- **Privacy**: the page is served on the loopback interface only (`skeleton.md` R10), and sends nothing anywhere.

### Success criteria

- R1: closed items in no queue, group or inconsistency, the total (`WorkQueuesTest.kt::plansOpenItemsOnly`); the
  fixture `work-queues/workQueues.json` replays.
- R2: blocked first, the three acceptance values in any case, another value, a mapped state in any case, a state under
  two queues, an unmapped state, no state, no acceptance prefix (`WorkQueuesTest.kt::decidesTheStepOfAnItem`); a
  near-final state (`plan-order.md` R1); the fixture `work-queues/workQueues.json` replays.
- R3: the queues in order, an empty queue left out (`WorkQueuesTest.kt::givesTheQueuesFromDeliveryBackwards`).
- R4: requests and lifted, closed, unread and self blockers left out, depths of a chain, a cycle, transitive unblocking
  (`WorkQueuesTest.kt::readsTheDependenciesThatOrderThePlan`).
- R5: importance, due soon, the window at 0, priority, due date, a date that is not a day
  (`WorkQueuesTest.kt::ordersByUrgency`).
- R6: inherited through a chain and from the waiting list, the lowest number named, nothing named without a stronger
  urgency (`WorkQueuesTest.kt::givesABlockerTheUrgencyOfWhatItUnblocks`).
- R7: depth, unblocks most, entry day, creation day, number, the same plan for the items in another order
  (`WorkQueuesTest.kt::breaksTiesByReadableRules`).
- R8: unblocked items, overdue, days in state, solvable (`WorkQueuesTest.kt::explainsEachLine`).
- R9: groups by blocker, an item under each of its blockers, an unread blocker, lifted blockers, the order of groups
  (`WorkQueuesTest.kt::groupsTheWaitingListByBlocker`); the circles (`plan-order.md` R7).
- R10: the five kinds, their order, the items by number, an empty kind left out
  (`WorkQueuesTest.kt::listsTheInconsistencies`); an item almost finished without assignee (`plan-order.md` R1).
- R41: a profile without workflow states, one without scale and one without blocked label, each losing its kind and no
  other (`WorkQueuesTest.kt::leavesOutWhatTheProfileCannotTell`), and the page of one that has neither
  (`ToDoPageTest.kt::plansWithAShortProfile`).
- R42: a label in another case, in no queue, waiting group nor inconsistency, the total and the count, the blocker named
  by the waiting list, the place that the graph gives to the others, the view by release and the loads
  (`WorkQueuesTest.kt::leavesOutTheLabelsOfTheProfile`); the line with its labels, their links and their numbers, the
  figure, the summary line, what each copy holds, and nothing without the key (`ToDoPageTest.kt::saysWhatALabelLeavesOut`);
  several trackers, each by its own key (`ProductPagesTest.kt::leavesOutTheLabelsOfEachTracker`).
- R43: the place of one that has a state and of one that has none, a closed blocker, a label left out, the inconsistencies, the shares and the limit
  of the others (`WorkQueuesTest.kt::plansWhatWasTakenFromATracker`), and what it takes beyond the limit (`WorkQueuesTest.kt::showsBeyondTheLimitWhatWasTaken`); what is kept, whatever is refreshed, and in which order
  (`StorageTest.kt::keepsWhatWasTaken`); taken from its form, listed, filtered, without capacity nor settings, given back, and the page as it was
  (`TakenTest.kt::takesOneWorkItemOfAnotherTracker`); its blockers (`TakenTest.kt::waitsForItsOwnTracker`); the button on the other pages, for a
  tracker that is only read too (`TakenTest.kt::offersItWhereItIsNamed`), beside the requests of the page "Links"
  (`TakenTest.kt::offersTheRequestsOfTheLinks`); a number alone, a wrong name, and a form of another site
  (`TakenTest.kt::refusesWhatItCannotTake`); closed, gone, no longer read, in "To do" whole (`TakenTest.kt::saysWhatLeftTheList`); the rights and the
  role (`TakenTest.kt::asksForTheRightToWrite`); the home page and the insights (`TakenTest.kt::isCountedWhereToDoIs`); the load
  (`LoadTest.kt::countsWhatWasTaken`).
- R11: not-started queues and groups cut, queues in progress whole, the counts, 0 for no limit, a negative limit
  refused (`WorkQueuesTest.kt::limitsTheQueuesNotStarted`); what a person took, beyond the limit (`WorkQueuesTest.kt::showsBeyondTheLimitWhatWasTaken`).
- R5 to R11: the fixture `work-queues/workQueues.json` replays.
- R12: names and themes trimmed, the prefix removed in any case, duplicates, empty rows, weights
  (`WorkQueuesTest.kt::cleansTheInitiatives`); the fixture `work-queues/normalizeInitiatives.json` replays.
- R13: equal weights, proportions, an exhausted list, weights of 0, no list
  (`WorkQueuesTest.kt::interleavesByWeight`); the fixture `work-queues/interleave.json` replays.
- R14: own themes, a theme below, any case, the best rank of what it unblocks with the item named, other themes, two
  initiatives on one theme (`WorkQueuesTest.kt::attachesAnItemToItsBestInitiative`).
- R15: places by weight, optional items after all the others, an optional blocker of a more important item
  (`WorkQueuesTest.kt::sharesAQueueBetweenInitiatives`); the budget of § Non-functional requirements, 2,000 items
  under 2 s (`WorkQueuesBudgetTest.kt::plansTwoThousandItemsInTime`).
- R16: a blocker moved before the item that waits for it, chains (`WorkQueuesTest.kt::keepsBlockersFirst`).
- R17: a chain after unblocking, with what each item waits for, and none of it in "next to start"; an item waiting for a
  request too, left in the waiting list (`WorkQueuesTest.kt::plansWhatWaitsForWorkItemsAfterUnblocking`); the rest with
  `plan-order.md` R3 to R5.
- R18: groups without the items after unblocking, ordered by initiative, the counts
  (`WorkQueuesTest.kt::ordersTheWaitingListByInitiative`).
- R19: shares and their rounding, a weight of 0, counts per initiative, optional counts, the solvable column
  (`WorkQueuesTest.kt::givesTheSharesAndTheCounts`).
- R14 to R19: the fixture `work-queues/initiativePlan.json` replays.
- R20: each datum read through the profile, the most advanced of two states, labels in any case, lifted requests left
  out (`WorkQueuesTest.kt::readsAWorkItemThroughTheProfile`).
- R22: the title, the heading, the project line, the plan of the cache, the three panels in their order under it,
  the links between the two pages, no request to the tracker (`ToDoPageTest.kt::showsThePlanOfTheCache`).
- R23: a profile with a name and a delivery tracker alone: its one queue, its order, its two forms, its two views, no
  short copy, no inconsistency, no "no state" (`ToDoPageTest.kt::plansWithAShortProfile`); the sentence of each lacking
  setting, its link, and who has it (`ToDoPageTest.kt::saysWhatTheProfileLacks`).
- R24: a project never read, an empty one and closed items only, each with its sentence: the button and the settings
  stay, the figures and the copy buttons do not (`ToDoPageTest.kt::asksForARefreshWhenNothingIsOpen`); a project that
  HERMES reads for the first time (`AutoRefreshTest.kt::saysThatThePlanIsBeingRead`).
- R25: "never refreshed", the text button, the time after a refresh, the notice once with its counts, a failed
  refresh with its message on the page and on the standard error, the cache kept, the return to the page of work
  items and to no other address (`ToDoPageTest.kt::refreshesTheCacheFromThePage`).
- R26: the title with today, the summary with and without optional items
  (`ToDoPageTest.kt::summarisesThePlan`).
- R27, R33: with learning on, the time that remains under the title, out of both copies, by the tests of
  `machine-learning.md` R20.
- R27: each column, the initiative column only with initiatives, "via", the solvable column, an overdue date, each
  part of the dependencies cell, an empty one although the day it entered its state is known, the lines left out, markup
  in a title shown as text (`ToDoPageTest.kt::showsEachQueueAsATable`); an item in progress that waits for a work item
  and a request, one that waits for a request without the blocked state, a closed blocker left out
  (`ToDoPageTest.kt::saysWhatEachLineStillWaitsFor`); a line after unblocking (`plan-order.md` R8).
- R28: both headings, a cached blocker, an unknown one with and without the address, a request with and without the
  address, a blocker that the limit hides, a circle, the groups left out (`ToDoPageTest.kt::showsTheWaitingList`).
- R27, R28: a request that HERMES read whole, with its name, its title and its address, a closed one, which blocks no more, and one that it did not read (`TakenTest.kt::namesTheRequestsThatAreReadWhole`).
- R29: the kinds with their counts and links (`ToDoPageTest.kt::listsTheInconsistenciesOnThePage`).
- R30: the default, a limit kept, an input that changes nothing, the one-off parameter, both sentences
  (`ToDoPageTest.kt::keepsTheQueueLimit`).
- R31: the rows and the blank rows, the line above the form with and without initiative, the suggestions, ranks that
  reorder, an unreadable rank, themes split and cleaned, the three readings of the other weight, kept per project
  (`ToDoPageTest.kt::keepsTheInitiatives`).
- R32: the initiatives with their shares, a weight of 0, the rules, with and without initiatives, and their place
  between the summary and the queues, inside what both copies take (`ToDoPageTest.kt::explainsHowTheListIsBuilt`); the
  whole explanation on the first screen (`application-theme.md` R28).
- R33: the two buttons, the parts marked for the full copy and for the short one, inline styles on the copied
  elements, in no colour but those of the theme, the script (`ToDoPageTest.kt::marksWhatEachCopyTakes`); the lines of
  "after unblocking" that each copy takes (`plan-order.md` R9, R10); the copy itself is the acceptance step A1.
- R34: a POST from another origin answers 403 and changes nothing; one from the page's origin, and one without the
  header, pass (`ToDoPageTest.kt::refusesAPostFromAnotherOrigin`).
- R35: every pattern of the catalogue formats, every queue and every inconsistency has its name, one and several,
  a key that the catalogue lacks (`TextsTest.kt::everyTextOfThePageIsInTheCatalogue`); the tests of the page fail on
  a key it uses and the catalogue lacks. The French catalogue has the same
  keys in the same order, the same arguments in each pattern, an apostrophe doubled where a pattern has arguments
  and only there, and its sentences are in French; a profile in French gives pages in French that say so, and
  the default and the demo stay in English (`TextsTest.kt::theFrenchCatalogueSaysTheSame`,
  `LaunchTest.kt::speaksTheLanguageOfTheProfile`).
- R36: the order of `themes.md` R7 with a must-have item, dated and undated releases and no release; the groups
  by leaf themes, a group at the place of its first item; a blocker that takes the place of what it unblocks; the
  blockers still waited for (`ReleasePlanTest.kt::groupsTheOpenItemsByReleaseAndTheme`); the fixture `workPlan`
  replays, case `order-and-groups`.
- R37: an overdue release, one due today, two due the same day, a near-final item counted as done, a release
  without due date, items without release, a due date that is not a day, a throughput of 0
  (`ReleasePlanTest.kt::weighsEachDatedRelease`); the fixture `workPlan` replays, case `capacity`.
- R38: the title, its line and its counts, the sentence of the throughput, the rows by due date, the two chips, the
  cells without figure; no panel without open item (`ToDoPageTest.kt::showsTheCapacityPanel`).
- R39: the title of the panel and its line, the button, the title, the headings of a dated release, of an undated
  one and of no release, the groups, a line with its marks, its state, its assignees and its blockers, a title with
  markup, inline styles (`ToDoPageTest.kt::listsTheItemsByReleaseAndTheme`); the copy itself is the acceptance step
  A1.
- R40: the figure of the open items with and without optional ones, one and several, a figure for each queue and
  for the waiting items with their links, the line above the list, the card outside what a copy takes, no card
  without open item (`ToDoPageTest.kt::showsTheFigures`).
- **A1.** The owner copies both lists from the demo into the mail client and the chat tool the team uses, and checks
  that tables, links and bold survive.
- R21: a full object, an empty one, an unknown queue, a missing acceptance value, an empty label
  (`ProfileTest.kt::validatesTheWorkQueueSettings`); the example profile holds one, and the schema says the same
  rules, which the two tests of `skeleton.md` R7 prove.

### Out of scope / deferred

Each feature of the inventory that this slice does not cover goes to the slice named here.

- **Roles**: who may set the limit and the initiatives (the rest of QUE-06 and QUE-25), and the right the page needs
  (the rest of QUE-29): `roles-permissions.md` R10.
- **The suite's theme** on the pages of the application: `application-theme.md`.
- **What stays in English whatever the language**: the messages of the command line and of WALL-E, the problems
  of a profile (they are also the command line's), and what a tracker answers. Dates and numbers keep their form
  (§ Decisions).
- **The cadence in words, as the reference writes it** (a part of QUE-27, excluded from the fixture `workPlan`):
  the panel says the throughput with the sentence of `forecast.md` R16.
- **The queue limit among the settings** (the rest of QUE-06): it is set on the page itself (R30).

## 2. Technical solution

### Design

- `WorkQueues.kt`: `Queue` (the fifteen queues in R3's order, with the two traits of § Business rules), `Importance`,
  `PlanItem` (a work item as the planner sees it), `QueueRules` (the states of each queue, the three acceptance values,
  the near-final states, the solvable state, the window of R5), and the results `QueueLine`, `PlannedQueue`,
  `WaitingGroup` with its `WaitingKind`, `AnomalyKind`, `Anomaly`, `QueuePlan`; `planStep` (R2: the queue, or `null` for
  the waiting list) and `workQueues` (R1 to R11). An internal `Ordering` holds what both plans share: the graph of R4,
  the urgencies of R5 and R6, the keys of R7, the lines of R8, the groups of R9 with their circles and the
  inconsistencies of R10; it asks the rules of each work item, which are those of its tracker (`product.md` R45);
  `within` applies the limit of R11. Days are counted by `epochDay`, with no date library.
- `Initiatives.kt`: `Initiative`, `InitiativeRow` (a row as typed), and the results `InitiativeLine`, `InitiativeQueue`,
  `InitiativeCount`, `InitiativeWaitingGroup`, `Share`, `InitiativePlan`; `normalizeInitiatives` (R12), `interleave`
  (R13) and `initiativePlan` (R14 to R19), which shares each queue of the same `Ordering`, then limits it, then places
  the items of R17 against the lines that are left. It takes one `PlanSource`, what the plan reads of a tracker, or
  several (`product.md` R45), and its first signature makes one. In its results an initiative is its index in the list,
  `null` standing for the other themes.
- `ReleasePlan.kt`: `ThemeGroup`, `ReleaseLoad`, `ReleasePlan` and `releasePlan` (R36, R37), on the same `Ordering`
  and on the order of the themes, `processingOrder` of `themes/Themes.kt`, which the two share; `leafThemes`.
  One decimal is `oneDecimal` of the forecast.
- `PlanItems.kt`: `queueRules` builds the `QueueRules` of a profile, and `planItems` reads the work items of a tracker
  (R20), with `declaredBlockers` and `priorityLevel` of the dependencies.
- `Profile.kt`: `WorkQueueSettings`, `StateQueueSettings`, `AcceptanceSettings`, `ImportanceSettings`, and their
  rules in `PROFILE_RULES` (R21); `profile.schema.json` says the same, kept equal by
  `ProfileFilesTest.kt::schemaMatchesValidation` (`skeleton.md` R7).
- The conformance replay (`ConformanceReplayTest.kt`, `build.md` R9) registers the replays of the five fixture
  files of `conformance/fixtures/work-queues/`. The replay gives the theme separator ":", which the fixtures do not
  carry; that of `workPlan.json` measures the throughput over the window the fixture names, 4 weeks.

- `RefreshRoute.kt` (application), shared with the page of work items: `refreshRoute` adds `POST /refresh` (R25)
  and `POST /refresh/history` (`storage.md` R26), both over the trackers of the product (`product.md` R8),
  `historySentence` says when a history was read, `historyButton` writes its button,
  `Notice` keeps the notice in memory until a page takes it, `refreshed` writes the refresh line and
  `refreshButton` its button, and `fromAnotherSite` is the check of R34.
- `ToDoPage.kt` (application): `toDoPage` adds the routes `GET /to-do`, `POST /to-do/limit` and `POST
  /to-do/initiatives` (R22, R30, R31), each `POST` after the check of R34, those of the settings once for each tracker
  of the page (`product.md` R4); a `ToDoModel` is what it shows of one, and the `OneList` that `oneList` makes is the
  plan of those that have an open work item; `ToDoSettings` reads and keeps the three
  settings of the page through the store; `orderedRows` reads the rows of the initiatives form. A refresh runs under a
  mutex.
- `ToDoView.kt`: `toDoView` writes the page with kotlinx.html, which escapes every text; the list is one element,
  `#plan-copy`, whatever the number of trackers (`product.md` R43), whose parts carry `data-full-only` or
  `data-brief-only` when one copy only takes them, and inline styles. `to-do.js`, read from the resources and written in
  the page, does the copies (R33, R39): each button copies one element, `#plan-copy` or `#release-copy`. `capacityPanel`
  writes the panel of R38 and `releaseView` the view of R39. `ToDoPage.kt` computes the throughput (`teamThroughput`
  over `flowItems`, `forecast.md` R2) and the plan by release with the theme rules of the profile, the separator ":"
  without theme family.
- `Taken.kt` (application, R43): `taken` of the store compares what was taken with the cache, and gives what is here by tracker and what left with its reason;
  `toDoModels` (`ToDoPage.kt`) makes the models of the page, of the home page and, through them, of the counts; `Taking` writes the button of the other
  pages, `takenPanel` the panel, and `takenRoute` adds `POST /to-do/taken`. `takenItems` and `ofTaken` (`PlanItems.kt`) give the planner the work items and the rules.
- `Texts.kt`: `message(key, arguments…)` reads `messages.properties` with the JDK's `ResourceBundle` and formats with
  `MessageFormat` in the root locale (R35); a missing key throws, which the test of R35 catches for every key. A
  French text takes the typography of French on the way, and `catalogueText` gives the words of a file as the
  catalogue holds them (`application-theme.md` R25).
- The page of work items links to the "To do" page (R22), and `Main.kt` installs both pages.
- The demo data (`skeleton.md` R19) gains labels, assignees, dates and blockers, so that `hermes --demo` shows a
  plan with several queues, one item almost finished and one after unblocking among them, a waiting group and
  inconsistencies.

### Data model and migrations

The planner keeps nothing. The page keeps its three settings in the `setting` table of the local store, added by
its migration `3.sqm` (`storage.md` R17), and the work items taken (R43) in the table `taken_item` of `17.sqm` (`storage.md` § Data model): a refresh
replaces the cache and leaves this table alone.

### Interfaces

| Function | Parameters | Result |
|---|---|---|
| `planStep` | the item, `QueueRules` | its `Queue`, or `null` for the waiting list |
| `workQueues` | the items, `QueueRules`, today, queue limit (10), due-soon window in days (30) | `QueuePlan(total, queues, waiting, waitingCount, waitingHidden, anomalies)` |
| `normalizeInitiatives` | the rows typed, the prefix of the theme labels | the `Initiative` list |
| `interleave` | the lists, their weights | one list |
| `initiativePlan` | the items, `QueueRules`, the initiatives, today, the theme separator, the weight of the other themes (1), queue limit (10), due-soon window (30) | `InitiativePlan(total, initiatives, otherWeight, shares, queues, optionalCount, waiting, waitingCount, waitingHidden, anomalies, leftOut)`, where `leftOut` is a count (R42) |
| `releasePlan` | the items, `ThemeRules`, the team throughput in work items a week, today | `ReleasePlan(total, releases, openBlockers)`, whose `total` counts the work items of its releases (R36), each `ReleaseLoad(release, dueDate, count, remaining, weeksLeft, overdue, neededRate, aboveThroughput, groups)` with its `ThemeGroup(themes, items)` |
| `queueRules` | `DependencySettings`, `WorkQueueSettings` | `QueueRules` |
| `planItems` | the work items, `DependencySettings`, `WorkQueueSettings`, the work-item link, the request link (`dependencies.md` R45) | the `PlanItem` list |
| `takenItems` | those of `planItems`, and the numbers taken | the `PlanItem` list of those that are open, without what is lifted in their tracker (R43) |
| `QueueRules.ofTaken` | none | these rules for what was taken: ready without state, one kind of inconsistency (R43) |

| Route | Parameters | Answer |
|---|---|---|
| `GET /to-do` | `limit` (optional, a whole number from 0); `tracker` (`product.md` R43) | 200, the page |
| `POST /refresh` | `back`; `tracker` | 303 to the page of `back`, or to `/to-do` |
| `POST /to-do/limit`, or `/to-do/limit/<name>` with several trackers | form field `limit` | 303 to `/to-do` |
| `POST /to-do/initiatives`, or `/to-do/initiatives/<name>` with several trackers | form fields `rank`, `name`, `themes`, `weight`, and `subjects` when the form has it, one of each per row, and `otherWeight` | 303 to `/to-do` |

| `POST /to-do/taken` | form fields `answer`, `take` or `back`; `item`, the name of the work item, or the address, project and number of the one given back; `back`, a page of HERMES (optional) | 303 to the page of `back`, or to `/to-do#taken` (R43) |

A `QueueLine` holds the item's number, `inheritsFrom`, `unblocks`, `overdue`, `daysInState` and `solvable` (R8); an
`InitiativeLine` adds its `initiative`, `via` (R14), `optional` (R15) and `blockedBy` (R17). An `InitiativeQueue` gives the
lines that the limit leaves, in `lines`, and those it leaves out, in `cut`. The fixtures name the queues and the kinds
in camel case (`nextToStart`, `citesOpenBlockerWithoutBlockedState`), the constants of `Queue` and `AnomalyKind`.

**Profile keys** (R21), in the optional `workQueues` object of a profile; every key is optional, every string has at
least one character, and every list holds strings of at least one character:

| Key | Type | Rule |
|---|---|---|
| `stateQueues.integrated`, `stateQueues.toIntegrate`, `stateQueues.controlAndMonitoring`, `stateQueues.development`, `stateQueues.nextToStart`, `stateQueues.toSpecify`, `stateQueues.toDraftRequirements` | list; the object optional | the workflow states that feed each queue (R2); a state is written as in `dependencies.workflowStates` |
| `withoutState` | string, `nextToStart` | the queue of an open item without state (`product.md` R14); "to qualify" without the key |
| `leftOut` | list of strings | the labels that leave an open work item out of "To do" (R42); none without the key |
| `solvableState` | string | the state that the solvable column marks (R8, R19) |
| `dueSoonDays` | whole number of 0 or more | the due-soon window of R5, 30 without it; 0 switches its rule off (`settings.md` R8) |
| `acceptance.prefix`, `acceptance.validated`, `acceptance.inProgress`, `acceptance.toAssign` | string, the four required; the object optional | the prefix of the acceptance labels and the three values that have a queue (R2); absent, no acceptance queue |
| `importance.mustHave`, `importance.optional` | string; the object optional | the two importance labels (R20) |

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R11 | `WorkQueues.kt` | `WorkQueuesTest.kt`, `PlanOrderTest.kt`, `ConformanceReplayTest.kt` |
| R41 | `WorkQueues.kt` (`QueueRules.untold`), `PlanItems.kt` (`queueRules`) | `WorkQueuesTest.kt` |
| R42 | `PlanItems.kt` (`planItems`), `WorkQueues.kt` (`Ordering`), `Initiatives.kt`, `ReleasePlan.kt`, `Profile.kt` (`WorkQueueSettings.leftOut`), `ToDoView.kt` (`leftOut`) | `WorkQueuesTest.kt`, `ToDoPageTest.kt`, `ProductPagesTest.kt` |
| R43 | `Taken.kt`, `PlanItems.kt` (`takenItems`, `ofTaken`), `ToDoPage.kt` (`toDoModels`), `ToDoView.kt`, `LocalStore.kt`, `Taken.sq`, `17.sqm`, `BacklogEdit.kt`, `SimilarWorkPage.kt`, `SameWorkPages.kt`, `LinksPage.kt`, `Today.kt`, `LoadPage.kt`, `Insights.kt` | `TakenTest.kt`, `WorkQueuesTest.kt`, `StorageTest.kt`, `LoadTest.kt`, `FeaturesTest.kt` |
| R12 to R19 | `Initiatives.kt` | `WorkQueuesTest.kt`, `PlanOrderTest.kt`, `ConformanceReplayTest.kt` |
| R20 | `PlanItems.kt` | `WorkQueuesTest.kt` |
| R21 | `Profile.kt`, `profiles/profile.schema.json` | `ProfileTest.kt`, `ProfileFilesTest.kt` |
| Performance | `WorkQueues.kt`, `Initiatives.kt` | `WorkQueuesBudgetTest.kt` |
| R22 to R34 | `ToDoPage.kt`, `ToDoView.kt`, `RefreshRoute.kt`, `ProductLinks.kt` (`farBlocker`), `to-do.js` | `ToDoPageTest.kt`, `TakenTest.kt` |
| R35 | `Texts.kt`, `messages.properties`, `messages_fr.properties` | `TextsTest.kt`, `LaunchTest.kt` |
| R36, R37 | `ReleasePlan.kt`, `Themes.kt` (`processingOrder`) | `ReleasePlanTest.kt`, `ConformanceReplayTest.kt` |
| R38, R39 | `ToDoPage.kt`, `ToDoView.kt`, `to-do.js` | `ToDoPageTest.kt` |
| R40 | `ToDoView.kt`, `Theme.kt` (`figure`), `messages.properties`, `messages_fr.properties` | `ToDoPageTest.kt` |

### Decisions and pitfalls

- **One work item is taken, not its tracker** (owner, 2026-12-30, #461, R43): another team keeps its tracker out of the list, and the person who steers
  still takes one of its work items now and then. A label written in that tracker would say the same thing to its team, but HERMES may only read it; so
  HERMES keeps the choice, in a table of its own that no refresh empties.
- **What is taken moves nobody's share** (2026-12-30, #461, R43): with the weight of the other themes and the limit of its own tracker, one work item
  would have changed the places of every initiative. Its settings and its pace are those of another team: the page has neither.
- **What is taken is shown beyond the limit** (2026-12-30, #461, R11, R43): with no priority of the team, a request taken came last of "next to start", so under
  "+ 7 more" and in no copy: the one work item that somebody had chosen by hand was the one that the list hid.
- **A number alone is looked for in every tracker outside "To do"** (2026-12-30, #461, R43): a person knows a request by its number, and most often one tracker alone has it
  open. When several have it, HERMES does not choose.
- **The title of a request that blocks** (2026-12-30, #461, R28): its number says nothing to who does not open the other tracker. The copies take it, as the team that receives the list has no HERMES to look it up.
- **Its inconsistencies are not listed, but one** (2026-12-30, #461, R43): "no priority" and "without assignee" ask for a change in the tracker of others. One that is
  blocked without a blocker is in no queue and in no waiting group: without that line, the list would lose it.
- **A field in the panel** (2026-12-30, #461, R43): a tracker that HERMES only reads has no form for its work items (`backlog.md` R9), and may have
  neither links nor similar work: its name is then the one way.
- **Closed is said once, the rest until somebody answers** (2026-12-30, #461, R43): closed is what was hoped for. The others are what the
  person did not decide, and a page that somebody else opened first would have hidden them. Who may not write ends neither.
- **The copies say who took it** (2026-12-30, #461, R43): the team that receives the list sees work that is not from its tracker, and asks why.
- **Trackers of requests** (2026-12-30, #461, R43): one gives its work items here once HERMES reads it whole, as a list
  (decision 0024). Until then, the page "Links" has the button beside its work items and not beside its requests.
- **A label may leave a work item out of "To do"** (2026-12-29, #258, R42): a parent work item, such as an epic, moves
  with its children, and nobody starts it; two of them stood fourth and fifth of what to start next in the suite. A key
  of the profile and no rule on the parents, as another team starts its parents, and a tracker may have none.
- **It is left out of the page, not of the plan** (2026-12-29, #258, R42): without it, what waits for it would look free,
  and what it waits for would lose its urgency. Set aside: a queue of its own, which would keep it in the list.
- **The total counts it, and the summary line says so** (2026-12-29, #258, R42): the count of open work items is then that
  of the page "Work items", and whoever receives the copy sees why the queues do not add up to it. The short copy, which
  gives no total, says nothing of it.
- **`profiles/example.json` does not name the key** (2026-12-29, #258, R42), as for `refreshAfterHours`
  (`storage.md` § Decisions): a WALL-E published before would refuse it in a CI.
- **The page needs no key of the profile** (2026-12-27, #349): reopens R23 of 2026-12-19 (#86), two sentences in place
  of the page for whoever had not described their workflow in some twenty keys. Titles, due dates and assignees are
  enough for a first list, and the page says what would sort it further. Rejected: another name than "to qualify" for
  the one queue of a profile without workflow states: it holds what has no state, which is true of these items, and a
  sentence above says why they are all there.
- **What the profile cannot tell is a parameter of the planner** (2026-12-27, #349, R41): `queueRules` gives the kinds
  to leave out, none by default, so that the parity fixtures replay as they were. "Blocked state without blocker" stays
  even without heading: it is the only place of the page that names these items.
- **"Refresh" only reads** (accepted by the owner, 2026-12-26, #28): in the reference, the same button runs the whole
  synchronisation, writes included. Here the synchronisation has its own page (`dependencies.md` R30), so that a
  person can read fresh data without notifying anybody.
- **How the list is built comes first again** (owner, 2026-12-27, #317): reopens the order of 2026-12-25 (#242, #245),
  which put the list first to bring up the first line to handle, 863 px down a window of 1280 by 800. Under the whole
  list, the explanation was taken for missing: whoever reads the list looks first for the initiatives and their shares,
  where the reference has them. What it costs: the first line to handle is below the first screen again, on the page as
  in a mail. The names of the figures, above, lead to each queue, as those of "Links" lead to their list: a place on the
  page, not a second way to filter, which `backlog.md` rejected for its own figures. Rejected: a folded panel, which a
  copy would take closed or not at all; leaving the explanation out of the copy, when the team asks how the order was
  made.
- **The last column holds dependencies only** (owner, 2026-12-27, #317): it settles QUE-31. The days in the state stood
  on every line, and hid the few that wait for something. They still break a tie (R7), and "Stuck work items" lists them
  where they matter, on the page of work items (`forecast.md` R24). The planner still counts them (R8), as the parity
  fixtures ask.
- **"Blocked by" on every line that still waits** (2026-12-27, #317), as in the reference (QUE-03). The first version
  said it only for the lines that wait for work items alone: an item in progress held by a request had an empty cell,
  and was only listed among the inconsistencies.
- **Fixed queues, fed by the profile** (2026-12-19; thirteen, then fifteen on 2026-12-27, #198). The queues and their
  order are the planner's; the profile says which workflow states feed the seven queues that a state can feed. The
  parity fixtures were exported in this shape. Rejected: a free list of queues in the profile, each with its traits: no
  instance asks for it, and the page's texts and the two copies name the queues (plan, principle 3).
- **The shared notions stay in `dependencies`** (2026-12-19). The workflow states, the near-final states, the blocked
  label, the priority scale and the theme family are read where the dependency run already reads them, so a profile
  says each of them once. Rejected: copies under `workQueues`, which two domains would have to keep equal; moving them
  to a section of their own now, which would break every profile written for the dependency run for no change of
  behaviour.
- **States are compared by their whole label** (2026-12-19). The reference maps queues by the short name of a state,
  after a workflow prefix; the profile lists whole labels, as `dependencies.workflowStates` does, so no prefix rule is
  needed.
- **A blocker that names itself is ignored** (2026-12-19). The reference ignores it in the graph but shows it as an
  open blocker of the item, which then stays "cites an open blocker" for ever; the rewrite ignores it everywhere, as
  the dependency engine does (owner's rule of 2026-12-18: reference defects are fixed, not reproduced).
- **The priority is the level of the scale** (2026-12-19), as in `dependencies.md` R12, where the reference reads the
  digits of the label: the same order for a scale written from the highest level.
- **An initiative is its index** (2026-12-19). The reference counts the items of a queue per initiative name, so two
  initiatives of the same name share one count; the rewrite counts per initiative.
- **Shares round a half to the even number** (2026-12-19), as the reference's rounding does: 12.5 gives 12.
- **The moves of R16 are the reference's loop**, kept as it is: it moves the latest misplaced blocker of the first line
  that has one, then starts again. Its result depends on that order, which the fixtures pin.
- **The moves of R17 are no longer the reference's loop** (2026-12-27, #198), which put the first misplaced line after its
  blocker, then started again: two lines that wait for the same blocker came out in the opposite order. The lines are
  now taken one at a time, each time the first whose blockers are all in place, which keeps the order of the sharing.
- **What the parity replays compare** (2026-12-27, #198): the fixtures say what the reference did, and stay as they are
  (`conformance.md` § Business rules). `plan-order.md` changes the answer of three cases, which the replay names. In each
  of them, one queue of the reference has all its lines under another name, at another place: "integrated" is "almost
  finished" in `lifted-blockers-and-cycles` and `state-queues`, whose near-final state feeds it, and "next to start" is
  "after unblocking" in `deferred-after-blockers`, where it holds nothing but items that wait for others. The replay
  compares the answer of the reference with that queue renamed and put in its place, and every other case as it is, so
  that a fourth difference fails. Rejected: writing the new answer in the fixtures, which would say of the reference
  what it never did; leaving the three cases out, which would lose all that they still prove.
- **The depth of a cycle depends on the order of the items read**: the first item of a cycle met takes the greater
  depth. The connector gives the items by number (`providers.md` R1), so the plan is stable.

- **The page's texts are in a catalogue, in English** (2026-12-19, #86). Everything in the repository is in English,
  and the reference's interface is in French, which its users read; one catalogue file per language settles both
  without a second pass on the pages. Rejected: texts in the code, to be extracted later.
- **The language is a key of the profile** (2026-12-19, #169; the owner's answer to the register's question on
  the language of the interface): an installation serves one team, which reads one language, and the profile
  already holds its words. It applies at start, as every key of the profile. Rejected: the language of the
  browser (the copy for the team would change with who copies it); a choice per role.
- **French words of the reference**: "fiche" for a work item, "sujet" for a theme, "liaison" for a link,
  "jalon", "version", "demande", "lot", "arbitrage". A catalogue names no product: the trackers are "l'outil de
  suivi" and "l'outil de demandes".
- **Dates keep their form in French** (the year first): they are the tracker's (below). Numbers kept the decimal
  point too, until 2026-12-30 (#220): a French reader reads "24,0" (`application-theme.md` R25), and the code
  writes it before the number reaches the catalogue.
- **The initiative column shows only with initiatives** (2026-12-19, #86). The reference always shows it, filled with
  "other themes" on every line when no initiative is set.
- **Dates are written as the tracker gives them**, year first (2026-12-19, #86): the reference writes them the French
  way; the format of a language comes with its catalogue.
- **The settings of the page are kept per project** (2026-12-19, #86), where the reference keeps one set for the
  application: its themes belong to one project, and a second profile must not inherit them.
- **The notice of a refresh waits in memory** (2026-12-19, #86): the application has one user and one process; a
  notice lost with a restart is lost with its reason to exist. The history of the refreshes is another slice's.
- **A POST from another origin is refused** (2026-12-19, #86): the application listens on the loopback interface
  only, but a page of any site open in the same browser can still send it a form. The reference relies on its login
  for this; the rewrite has none yet.
- **No test runs the copy script** (2026-12-19, #86): the build has no browser. The page's tests prove the marks the
  script reads, and the owner's acceptance step A1 proves the copy where it matters, in the tools that receive it.
- **The capacity table is by due date** (2026-12-23, #178): the reference lists the releases of its panel in the
  order of its view, where a must-have item puts a later release first, and the cumulative rate then reads out of
  order. The panel sorts the dated releases by due date, the order in which the rate accumulates; the view keeps
  the order of the plan.
- **One order for the theme report and the plan by release** (2026-12-23, #178): `releasePlan` calls the
  `processingOrder` of `themes.md` R7, as the reference orders both with one function. A second copy of the
  comparison would drift.
- **A near-final item is an open work item that is not left to do** (2026-12-23, #178), as in the reference: it
  counts in "Open work items" and in the view, not in the rate needed, as the throughput already counted it as
  done (`forecast.md` R1).
- **The rate of a team without throughput** (2026-12-23, #178): the reference compares the rate needed with a
  cadence of 0, so that every dated release with work left is above it, and the fixture demands it. Kept: the
  sentence above the table says that the throughput is undetermined. Rejected: no chip at all, which would show a
  late plan as a quiet one.
- **The panel is folded, and its summary counts what needs attention** (2026-12-23, #178), as the panels of the
  page of work items (`backlog.md` R6, `dependencies.md` R37); the reference shows it open above the list.
- **The page starts with what it is for** (owner, 2026-12-22, approved on the preview on 2026-12-24, #204): the
  title with its buttons, the figures, then the list; the capacity, the view by release and the settings come
  after it, folded. Before, the two forms and the capacity stood above the list. The capacity panel moved under
  the view by release, and its summary lost its "Capacity: " for a title and a line.
- **The settings are one folded panel, closed even without initiative** (2026-12-24, #204): the form of the
  initiatives was open until one was kept, which put a table of blank rows above the list of a new project. The
  list itself says how it is shared ("How this list is built"), and the panel's line names what it holds.
- **The inconsistencies stay in the list only** (2026-12-24, #204): the preview drew a folded panel for them, which
  would repeat what the list holds and what both copies take (R29, R33). Not drawn twice.
- **The figures repeat the summary line of the list on purpose** (2026-12-24, #204): the line is what a copy takes,
  for the team; the card is what the page shows at a glance. The card is outside the copied block, so no copy
  changes.
- **The line of the view is the line of a theme report without its release** (2026-12-23, #178): the same marks
  and the same words (`themes.md` R8), the release being the heading. The reference adds "(development done)" to a
  near-final state; neither line of the rewrite does.

### Open questions

None.
