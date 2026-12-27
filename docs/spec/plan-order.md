# The plan read from top to bottom

_Role: the order of the "To do" page as a list to follow from its first line to its last: what is almost finished, what
can be taken, then what becomes possible once the lines above are done. Files covered: none yet; § Design names the
planned ones. Tests: none yet; § Success criteria names them._

Status: specified and approved by the owner on 2026-12-26, not implemented. Their verdict on the "To do" page, which the
code waited for, was given on 2026-12-27 (#317): it comes after version 1.0.0. Ticket: #198.

## 1. Business need

### Problem and goal

The "To do" page sorts the open work by step (`work-queues.md` R3). Two things break the reading from top to bottom:

- What only needs a last push has no place of its own: a near-final state goes to the queue that the profile maps it to,
  or to "other states" when it maps it to none.
- An item that waits for other work items stands in "next to start", marked deferred (`work-queues.md` R17). Its blocker
  may be in a queue lower on the page, or behind "+ 12 more". The page then shows as startable an item that is not, and
  the short copy sent to the team does the same.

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
  blocker, whose cell says "not in the list shown". With "Everything is shown", no item is there for this reason.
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
- **No state is written in the code**: the near-final states and the blocked label come from the profile.

### Errors and edge cases

- No near-final state in the profile, or none borne: "Almost finished" is not given, as any empty queue.
- Every blocker of a chain is hidden by the limit: the whole chain is in the waiting list, each item under its own
  blocker.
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
  must-have one (`PlanOrderTest.kt::listsWhatBecomesPossible`); on 1,000 plans drawn at random, with every limit from 0
  to 10, no line of "After unblocking" stands above one of its blockers, or without it
  (`PlanOrderTest.kt::readsFromTopToBottom`).
- R4: a blocker hidden by the limit, then shown (`PlanOrderTest.kt::sendsToWaitingWhatALimitHides`).
- R6, R7: a request, an item not read, a circle of two and of three, an item behind a circle
  (`PlanOrderTest.kt::namesACircle`).
- R8, R11: the column and the explanation (`ToDoPageTest.kt::saysWhatALineComesAfter`).
- R9, R10: the two copies against the page, and the count of what the short one leaves out
  (`ToDoPageTest.kt::copiesInTheOrderOfThePage`).

### Out of scope / deferred

- **Dates on the lines**: when a line would be done is a forecast (`forecast.md`).
- **Several trackers in one list**: `product.md` R45, which orders the queues of this document on a common scale.
- **Writing the order to the tracker**: nothing here writes.

## 2. Technical solution

### Design

- `core/queues/WorkQueues.kt`: `Queue` gains `ALMOST_FINISHED`, first, and `AFTER_UNBLOCKING`, last; `planStep` reads
  the near-final states (R1).
- `core/queues/Initiatives.kt`: the plan shared between initiatives gives the queues above first, cut by the limit, then
  places the items of R3 against the lines shown, then the rest in the waiting list (R4, R6, R7). `PlannedQueue` keeps
  its form; a waiting group gains the kind "circle".
- `app/ToDoView.kt` and `app/ToDoPage.kt`: the names of the two queues, the column, the copies and the explanation, in
  the two catalogues.

### Data model and migrations

None.

### Interfaces

No new address and no new key of the profile. `dependencies.nearFinalStates` gains a use, which the help of the key on
the page "Settings" says.

### Traceability

| Req. | Code | Tests |
|------|------|-------|
| R1 to R7 | `WorkQueues.kt`, `Initiatives.kt` | `PlanOrderTest.kt` |
| R8 to R11 | `ToDoView.kt`, `ToDoPage.kt`, the catalogues | `ToDoPageTest.kt` |

### Decisions and pitfalls

- **The limit decides what "after unblocking" may promise** (2026-12-26, from #198). Set aside: showing the hidden
  blocker anyway, which makes the limit longer than what the person asked for; and keeping the item with "after #a"
  while #a is not on the page, which is today's fault.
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

### Open questions

None. The owner answered the two that were open on 2026-12-26: they are in "Decisions and pitfalls".

### Impacts on existing specs

- [`work-queues.md`](work-queues.md): R2 and R3 (the two queues), R10 (the assignee still expected in "Almost
  finished"), R11, R16 to R18 (the deferred items leave "next to start"), R26, R27, R28, R32, R33, R40.
- [`product.md`](product.md): R14 (the list of the queues) and R45.
- [`cutover-import.md`](cutover-import.md): none; the comparison with the Python version (#28) is made on today's page.
