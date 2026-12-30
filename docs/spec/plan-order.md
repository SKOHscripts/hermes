# The plan read from top to bottom

_Role: the order of the "To do" page as a list to follow from its first line to its last: what is almost finished, what
can be taken, then what becomes possible once the lines above are done. Files covered, which
[`work-queues.md`](work-queues.md) describes for the rest:
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/queues/WorkQueues.kt` and
`core/src/commonMain/kotlin/com/skohscripts/hermes/core/queues/Initiatives.kt`, then
`app/src/jvmMain/kotlin/com/skohscripts/hermes/app/ToDoView.kt` with its texts,
`app/src/jvmMain/resources/messages.properties` and `app/src/jvmMain/resources/messages_fr.properties`. Tests:
`PlanOrderTest.kt`, `WorkQueuesBudgetTest.kt`, `ToDoPageTest.kt`, and the replay of
`conformance/fixtures/work-queues/` in `ConformanceReplayTest.kt`._

Status: implemented on 2026-12-27, for the version after 1.0.0; specified and approved by the owner on 2026-12-26. The
code waited for their verdict on the "To do" page, given on 2026-12-27 (#317). Ticket: #198.

## 1. Business need

### Problem and goal

The "To do" page sorts the open work by step (`work-queues.md` R3). In the reference and until version 1.0.0, two things
broke the reading from top to bottom:

- What only needs a last push had no place of its own: a near-final state went to the queue that the profile maps it to,
  or to "other states" when it maps it to none.
- An item that waits for other work items stood in "next to start", marked deferred. Its blocker could be in a queue
  lower on the page, or behind "+ 12 more". The page then showed as startable an item that was not, and the short copy
  sent to the team did the same.

The goal: whoever takes the lines one after the other never meets one that is still blocked by a line below, or by one
that the page does not show.

### Users and roles

Those of `work-queues.md`: whoever may read the "To do" page. No new right.

### Requirements

- **R1.** When an open item outside the blocked state has a near-final workflow state (`dependencies.nearFinalStates` of
  the profile) and no acceptance value, HERMES puts it in the queue "Almost finished", whatever queue the profile maps
  this state to. The other steps are decided as today (`work-queues.md` R2). When the queue it leaves expects an
  assignee and the item has none, it stays among the inconsistencies (`work-queues.md` R10).
- **R2.** When HERMES gives the queues, "Almost finished" is the first one and "After unblocking" the last one. The
  others keep their order between them (`work-queues.md` R3). "Almost finished" is a queue in progress: the queue limit
  never cuts it (`work-queues.md` R11).
- **R3.** When an item of the blocked state waits for work items only (`work-queues.md` R17), HERMES puts it in "After
  unblocking" if each work item it waits for stands above it in the list as shown: on a line of a queue above, or on a
  line above in the same queue. "Next to start" no longer holds any deferred item.
- **R4.** When the queue limit hides a blocker of such an item, the item goes to the waiting list, in the group of this
  blocker, whose cell says "further down its queue, not shown". With "Everything is shown", no item is there for this reason.
- **R5.** When HERMES orders "After unblocking", it shares it between the initiatives (`work-queues.md` R15), then moves
  each item under the last of its blockers that is in the same queue, chains included. An item that waits for several
  others is there once. The limit cuts the queue by its end, so a line kept never loses its blocker.
- **R6.** When an item of the blocked state waits for a request, for a work item that is not read, or for a work item
  that is itself in the waiting list, it stays in the waiting list, in the group of each of these blockers.
- **R7.** When items of the blocked state wait for each other in a circle, HERMES puts them in the waiting list as one
  group, "Circle: #a waits for #b, #b waits for #a", from the lowest number. It proposes no order between them. An item
  that waits for one of them is in the group of the one it waits for (R6).
- **R8.** When the page shows a line of "After unblocking", its column "Dependencies" says "after #a, #b", the items it
  waits for, in the order of the list.
- **R9.** When the person presses "Copy for the team", the copy has the queues in the order of the page, "Almost
  finished" first and "After unblocking" last.
- **R10.** When the person presses "Copy next developments and analyses", the copy has "next to start", "to specify",
  then the items of "After unblocking" whose blockers are all in this copy. For the others it says under the last queue
  "<n> more wait for work that is not in this list."
- **R11.** When the page explains how the list is built (`work-queues.md` R32), it says the two queues and the reason of
  the waiting list in the same words as this document.

### Business rules and data

- **What an item waits for** is unchanged: its open work-item blockers that are not in a near-final state, itself left
  out (`work-queues.md` R4). So a blocker that is almost finished blocks nothing.
- **An example**, with a limit of 10 lines. #12 is in "development", #30 waits for #12, #31 waits for #30, #40 waits for
  the request #4021, #50 and #51 wait for each other. "After unblocking" holds #30 then #31. The waiting list holds #40
  under the request, and "Circle: #50 waits for #51, #51 waits for #50".
- **Optional items** come after the others in "After unblocking" too (`work-queues.md` R15), except one that unblocks a
  more important item, which is not optional there.
- **The groups of an item that stays waiting** are those of `work-queues.md` R9, one for each blocker that is not lifted,
  a work item on a line above included.
- **A circle** goes through items of the blocked state only. Its members are in no group of one another, and stay in the
  group of whatever else they wait for. Two circles that share an item are one, with each "waits for" written.
- **What the limit cuts from "After unblocking"** stays in that queue, under "+ <h> more, in the same order.": the limit
  sends to the waiting list only what waits for a line cut from a queue above (R4). In the short copy, that count holds
  the lines cut whose blockers are all in the copy, and the sentence of R10 counts all the others. The sentence stands
  alone, without the queue, when all its lines wait for something else; the queue has its name and that count, without
  the titles of the columns, when only lines cut go in the copy.
- **No state is written in the code**: the near-final states and the blocked label come from the profile.

### Errors and edge cases

- No near-final state in the profile, or none borne: "Almost finished" is not given, as any empty queue.
- Every blocker of a chain is hidden by the limit: the whole chain is in the waiting list, each item under its own
  blocker.
- An item waits for one of the blocked state that names no blocker: it is in the waiting list, under that one, which
  stands on no line and is listed under "blocked state without blocker" (`work-queues.md` R10).
- An item outside the blocked state that names an open blocker stays in its queue, and stays listed under "cites an open
  blocker without the blocked state" (`work-queues.md` R10): the label is what is wrong. The reading from top to bottom
  is promised for the items whose label is right.

### Non-functional requirements

- **Performance**: the bound of `work-queues.md` holds with the two queues: 2,000 open work items in under 2 s on the
  JVM, a tenth of them waiting for another.
- **Stability**: the same items, on the same day and with the same limit, always give the same list.

### Success criteria

- R1, R2: a near-final item in the first queue and in no other one, also when the profile maps its state to a queue; the
  states of the profile changed, the queue follows; an item without the assignee that its queue expected; an item in
  acceptance stays in its acceptance queue (`PlanOrderTest.kt::putsWhatIsAlmostFinishedFirst`).
- R3, R5: a simple blocker, a chain, several blockers, a shared blocker listed once, an optional item that unblocks a
  must-have one (`PlanOrderTest.kt::listsWhatBecomesPossible`).
- R4, R5: a blocker hidden by the limit, then shown, a chain behind it, the queue cut by its end
  (`PlanOrderTest.kt::sendsToWaitingWhatALimitHides`).
- R3, R4, R5, R6: on 1,000 plans drawn at random, with every limit from 0 to 10, no line of "After unblocking" stands
  above one of its blockers, or without it, and an item stays waiting only when something keeps it there
  (`PlanOrderTest.kt::readsFromTopToBottom`).
- R6, R7: a request, an item not read, a circle of two and of three, an item behind a circle, two circles that share an
  item, a loop through an item outside the blocked state, which is no circle (`PlanOrderTest.kt::namesACircle`).
- R4, R7: the two cells of the waiting list on the page: `work-queues.md` R28.
- R8, R11: the column and the explanation (`ToDoPageTest.kt::saysWhatALineComesAfter`).
- R9, R10: the two copies against the page, and the count of what the short one leaves out
  (`ToDoPageTest.kt::copiesInTheOrderOfThePage`).
- Performance: `WorkQueuesBudgetTest.kt::plansTwoThousandItemsInTime`.
- The fixtures of the reference, whose answer R1 and R3 change in three cases: `work-queues.md` § Decisions, "What the
  parity replays compare".

### Out of scope / deferred

- **Dates on the lines**: when a line would be done is a forecast (`forecast.md`).
- **Several trackers in one list**: `product.md` R45, implemented on 2026-12-29 (#258), which orders the queues of this
  document on a common scale. It changes no rule of R1 to R11: a line of "After unblocking" stands under all that
  it waits for, whatever the trackers.
- **Writing the order to the tracker**: nothing here writes.

## 2. Technical solution

### Design

- `WorkQueues.kt`: `Queue` has `ALMOST_FINISHED`, first, and `AFTER_UNBLOCKING`, last; `planStep` reads the near-final
  states (R1). `Ordering.waitingGroups` groups the items it is given, the circles among them as one group each (R7):
  `WaitingKind` names what a group waits for.
- `Initiatives.kt`: `initiativePlan` gives the queues above first, cut by the limit, then places the items of R3 against
  the lines shown, then groups the rest (R4, R6, R7). An `InitiativeQueue` keeps the lines that the limit cuts, which
  tell the page what the limit hides (R4) and what the short copy leaves out (R10). `workQueues`, which the page does
  not call, has "Almost finished" and the circles, and leaves in the waiting list every item of the blocked state.
- `ToDoView.kt`: the column, the copies and the explanation; the names and the sentences are in the two catalogues. The
  parts of each copy carry the marks of `work-queues.md` R33, so the script of the copies is unchanged.

### Data model and migrations

None.

### Interfaces

No new address and no new key of the profile. `dependencies.nearFinalStates` gains a use, which the help of the key on
the page "Settings" says.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R7 | `WorkQueues.kt`, `Initiatives.kt` | `PlanOrderTest.kt`, `ConformanceReplayTest.kt` |
| R4, R7 to R11 | `ToDoView.kt`, the catalogues | `ToDoPageTest.kt` |
| Performance | `WorkQueues.kt`, `Initiatives.kt` | `WorkQueuesBudgetTest.kt` |

### Decisions and pitfalls

- **The limit decides what "after unblocking" may promise** (2026-12-26, from #198). Set aside: showing the hidden
  blocker anyway, which makes the limit longer than what the person asked for; and keeping the item with "after #a"
  while #a is not on the page, which was the fault to repair.
- **Placed against the lines shown, not against the whole queues**: the order of the computation matters. The queues
  above are cut first, then the items of R3 are placed.
- **A near-final blocker blocks nothing**: an item whose only blocker is in "Almost finished" is not in "After
  unblocking". It is in the inconsistency "blocked state without blocker", since its label can be removed.
- **An item in acceptance whose state is near-final stays in its acceptance queue** (2026-12-26, the owner's choice,
  R1): the queue says who must act. Rejected: "Almost finished" for it too, which would gather everything but hide the
  step of the acceptance.
- **A queue that only near-final states feed is no longer given** (2026-12-26, the owner's choice, R1): in the example
  profile it is "control and monitoring", fed by `state::review` alone, and "Almost finished" holds its items at the top
  of the page. Rejected: leaving to their queue the states that the profile maps to one, and to "Almost finished" only
  those mapped to none.
- **An item that stays waiting is in the group of all it waits for** (2026-12-27, R6), a work item that stands above it
  included, as `work-queues.md` R9 says and as the reference did (the fixture `deferred-after-blockers`). Rejected: the
  group of what keeps it waiting only: the row of a blocker would no longer name all that it holds.
- **A line that the limit cuts from "After unblocking" is not waiting** (2026-12-27, R4, R5): all that it waits for is on
  a line of the list, shown or cut just before it. The queue counts it under its last line, as every queue does.
- **The short copy counts apart what the limit cuts** (2026-12-27, R10): when ten lines of the copy wait for one item of
  the copy and two more do too, "2 more wait for work that is not in this list" would be false. Rejected: one count for
  all that the short copy leaves out.
- **Pitfall: the order of `work-queues.md` R7 may put an item before its blocker** (2026-12-27, R3), when both are in a
  loop that goes through an item outside the blocked state: the depth of such a loop depends on where it is entered. One
  pass in that order left such an item waiting for nothing, which the plans drawn at random showed. The items are placed
  until no other one has all its blockers above.
- **"After" is not written in red** (2026-12-27, R8): the red of "blocked by" says what is wrong (`work-queues.md` R33),
  and a line in its place is not. "After" stands for "blocked by" in that queue, never next to it.
- **A profile without near-final state is not told about "Almost finished"** (2026-12-27, R11): the sentence would speak
  of a queue that the page never shows.

### Open questions

None. The owner answered the two that were open on 2026-12-26: they are in "Decisions and pitfalls".

### Impacts on existing specs

Reported on 2026-12-27, with the code:

- [`work-queues.md`](work-queues.md): R2 and R3 (the two queues), R9 (the circles), R10 (the assignee still expected in
  "Almost finished"), R11, R16 to R18 (the items that wait for work items only leave "next to start"), R27, R28, R32,
  R33, § Interfaces and § Decisions, "What the parity replays compare". R26 and R40 say "each queue given", so they
  count the two queues without a change.
- [`product.md`](product.md): R14 (the list of the queues) and R45. [`insights.md`](insights.md): what "in progress" is.
- [`conformance.md`](conformance.md): the replay of an answer that a later spec changed.
- [`skeleton.md`](skeleton.md): R19, what the demo shows.
- [`cutover-import.md`](cutover-import.md): none; the comparison with the Python version (#28) was made on the page of
  version 1.0.0.
