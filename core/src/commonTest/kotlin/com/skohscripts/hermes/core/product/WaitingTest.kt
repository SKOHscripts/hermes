package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.dependencies.DeclaredBlockers
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class WaitingTest {
    private val today = LocalDate.parse("2026-03-18")

    private fun item(number: Long, since: String? = null, state: WorkItemState = WorkItemState.OPEN) = WorkItem(number, "Item $number", state, "", blockedSince = since)

    private fun blocker(tracker: String?, number: Long, status: BlockerStatus = BlockerStatus.OPEN) =
        FarItem("https://example.org/$tracker/$number", "Blocker", status, tracker?.let { ItemRef(it, number) })

    private fun tracker(name: String, vararg items: Pair<WorkItem, List<FarItem>>) =
        WaitingTracker(name, items.map { it.first }, items.associate { it.first.number to DeclaredBlockers(emptyList(), emptyList(), emptyList(), it.second) })

    private fun said(vararg trackers: WaitingTracker) = waitingElsewhere(trackers.toList(), today).map { "${it.tracker}#${it.item.number} ${it.blocker.ref} ${it.days}" }

    /** product R26: the longest wait first, the unknown ones last, then the order of the trackers, the numbers and the blockers; the same number in two trackers stays two items. */
    @Test
    fun ordersTheLongestWaitFirst() = assertEquals(
        listOf("lib#2 app#1 12", "app#1 lib#1 3", "app#3 lib#1 3", "app#2 lib#4 null", "app#2 site#1 null", "lib#1 app#2 null"),
        said(
            tracker(
                "app",
                item(3, "2026-03-15") to listOf(blocker("lib", 1)),
                item(2) to listOf(blocker("site", 1), blocker("lib", 4, BlockerStatus.UNREAD)),
                item(1, "2026-03-15T09:00:00Z") to listOf(blocker("lib", 1)),
            ),
            tracker("lib", item(1) to listOf(blocker("app", 2)), item(2, "2026-03-06") to listOf(blocker("app", 1))),
            tracker("site"),
        ),
    )

    /** product R26: a closed work item waits for nothing; a blocker that is closed, near-final, of the same tracker or outside the product is no row. */
    @Test
    fun leavesOutWhatIsLifted() = assertEquals(
        emptyList(),
        said(
            tracker(
                "app",
                item(1, state = WorkItemState.CLOSED) to listOf(blocker("lib", 1)),
                item(2) to listOf(blocker("lib", 2, BlockerStatus.CLOSED), blocker("lib", 3, BlockerStatus.DEVELOPMENT_FINISHED), blocker("app", 1), blocker(null, 4)),
            ),
        ),
    )
}
