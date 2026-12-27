package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals

class EntryDaysTest {
    private fun profile(blockedLabel: String) = parseProfile(
        """
        {"name": "example", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "g/p"},
         "dependencies": {
           "headings": ["Blocked by"], "columns": ["Blocker", "Source", "Version", "Status", "Blocking"],
           "workItemSource": "Tracker", "requestSource": "Request", "liftedWords": ["lifted"], "blockingWord": "**blocking**",
           "openWord": "open", "developmentFinishedWord": "development finished", "closedWord": "closed", "help": "_Help._",
           "tableMarkers": {"start": "<!-- B:START -->", "end": "<!-- B:END -->"}, "syncMarker": "<!-- B:SYNC {ids} -->",
           "contextMarkers": {"start": "<!-- B:CONTEXT {id} -->", "end": "<!-- B:CONTEXT:END -->"},
           "steeringMarkers": {"start": "<!-- S:START -->", "end": "<!-- S:END -->"},
           "nearFinalStates": ["state::review"], "workflowStates": ["state::ready", "state::doing", "state::review"],
           $blockedLabel "priorityScale": ["priority::1", "priority::2"], "releaseSuffix": " - m"}}
        """.trimIndent(),
    ).dependencies!!
    private val link = Regex("""https://gitlab\.example\.org/[^\s|]*/-/issues/(\d+)""")
    private val requestLink = Regex("/issues/(\\d+)")

    private val today = "2026-03-18"
    private val since = EntryDays("2026-02-01", "2026-03-01", "2026-03-05")
    private val held = Held("1.2", "review", true)

    private fun days(now: Held, previous: Held?, since: EntryDays = this.since) = entryDays(now, previous, since, "2026-01-05T09:00:00Z", "2026-03-10T15:00:00Z", today)

    /**
     * storage R24: the events of the tracker settle the day an item entered its release, its state and its blocked state, by the last
     * addition that no removal followed, and show its stays in the workflow states.
     */
    @Test
    fun readsTheHistoryOfAnItem() {
        var id = 0L
        fun added(name: String, at: String) = HistoryEvent(++id, true, at, name)
        fun removed(name: String, at: String) = HistoryEvent(++id, false, at, name)
        val states = listOf("ready", "doing", "review")
        val milestones = listOf(added("1.1", "2026-01-10T09:00:00Z"), removed("1.1", "2026-02-01T09:00:00Z"), added("1.2", "2026-02-01T09:00:01Z"))
        val labels = listOf(
            // Given out of order, and read in the order of their time; a state is read without case.
            removed("Ready", "2026-02-10T08:00:00Z"), added("ready", "2026-02-03T08:00:00Z"),
            added("doing", "2026-02-10T08:00:01Z"), removed("doing", "2026-02-24T08:00:00Z"),
            added("review", "2026-02-24T08:00:01Z"), added("Blocked", "2026-03-05T10:00:00Z"),
            // Left out: a label that is no state, a removal without addition, an event without a day.
            added("bug", "2026-02-04T08:00:00Z"), removed("review", "2026-01-01T08:00:00Z"), added("review", "soon"),
        )
        assertEquals(
            ItemHistory("2026-02-01", "2026-02-24", "2026-03-05", listOf(Stay("ready", 7, "2026-02-10"), Stay("doing", 14, "2026-02-24"))),
            itemHistory(held, milestones, labels, states, "blocked"),
        )
        // What the item does not hold has no day, and no blocked label is no blocked day.
        assertEquals(ItemHistory(stays = listOf(Stay("ready", 7, "2026-02-10"), Stay("doing", 14, "2026-02-24"))), itemHistory(Held(null, null, false), milestones, labels, states, "blocked"))
        assertEquals(null, itemHistory(held, milestones, labels, states, null).blocked)
        // Nothing conclusive: the release was removed last, the state was never added, the blocked label was removed.
        assertEquals(
            ItemHistory(),
            itemHistory(Held("1.1", "doing", true), milestones, listOf(added("blocked", "2026-03-01T08:00:00Z"), removed("blocked", "2026-03-02T08:00:00Z")), states, "blocked"),
        )
        // A state added twice is entered at the last addition; a stay ends on the day it began.
        assertEquals(
            ItemHistory(state = "2026-03-02", stays = listOf(Stay("doing", 0, "2026-03-01"))),
            itemHistory(
                Held(null, "ready", false), emptyList(),
                listOf(added("ready", "2026-02-01T08:00:00Z"), added("ready", "2026-03-02T08:00:00Z"), added("doing", "2026-03-01T08:00:00Z"), removed("doing", "2026-03-01T18:00:00Z")),
                states, null,
            ),
        )
        assertEquals(ItemHistory(), itemHistory(held, emptyList(), emptyList(), states, "blocked"))
    }

    /** storage R19: at first sight the release is entered at the creation, the state and the blocked state at the last update; what an item does not hold has no day. */
    @Test
    fun boundsTheEntryDaysAtFirstSight() {
        assertEquals(EntryDays("2026-01-05", "2026-03-10", "2026-03-10") to null, days(held, null, EntryDays()))
        assertEquals(EntryDays() to null, days(Held(null, null, false), null, EntryDays()))
        assertEquals(EntryDays(state = "2026-03-10"), days(Held(null, "review", false), null, EntryDays()).first)
        // A tracker that gives no date leaves none.
        assertEquals(EntryDays(), entryDays(held, null, EntryDays(), null, "", today).first)
    }

    /** storage R19: a day stays while what it dates stays, becomes the day when it changes or was missing, and goes when the item holds it no more. */
    @Test
    fun followsTheEntryDays() {
        assertEquals(since, days(held, held).first)
        assertEquals(EntryDays(today, today, today), days(Held("1.3", "integration", true), Held("1.2", "review", false)).first)
        assertEquals(EntryDays(today, today, today), days(held, held, EntryDays()).first)
        assertEquals(EntryDays(), days(Held(null, null, false), held).first)
        // Each of the three is followed on its own.
        assertEquals(EntryDays("2026-02-01", today, "2026-03-05"), days(held.copy(workflowState = "integration"), held).first)
        assertEquals(EntryDays("2026-02-01", "2026-03-01", null), days(held.copy(blocked = false), held).first)
    }

    /** storage R20: an item that leaves a state gives the whole days since it entered it; none at first sight, without a readable day, for a day to come, or when the state stays. */
    @Test
    fun measuresTheStateLeft() {
        assertEquals(StateDuration("review", 17), days(held.copy(workflowState = "integration"), held).second)
        assertEquals(StateDuration("review", 17), days(held.copy(workflowState = null), held).second)
        assertEquals(StateDuration("review", 0), days(held.copy(workflowState = "ready"), held, since.copy(state = today)).second)
        for (unknown in listOf(null, "", "soon", "2026-03-19")) assertEquals(null, days(held.copy(workflowState = "ready"), held, since.copy(state = unknown)).second, "$unknown")
        assertEquals(null, days(held, held).second)
        assertEquals(null, days(held, held.copy(workflowState = null)).second)
        assertEquals(null, days(held, null).second)
    }

    /** storage R19: the tracking of a profile reads the milestone, the workflow state and the blocked label, or a declared blocker without that label, of the project or of another one; without dependencies, the release only. */
    @Test
    fun readsWhatAnItemHolds() {
        val section = "Goal\n\n## Blocked by\n\n| #7 | Tracker | - | - | **blocking** |"
        fun item(vararg labels: String, description: String = "", milestone: String? = "1.0") =
            WorkItem(1, "One", WorkItemState.OPEN, "", description, labels.toList(), milestone, createdAt = "2026-01-05T09:00:00Z", updatedAt = "2026-03-10T15:00:00Z")
        fun WorkItem.days() = EntryDays(releaseSince, stateSince, blockedSince)

        val labelled = entryTracking(profile(""""blockedLabel": "Blocked","""), link, requestLink)
        val first = labelled(null, item("State::Doing", "blocked"), today)
        assertEquals(TrackedItem(item("State::Doing", "blocked").copy(releaseSince = "2026-01-05", stateSince = "2026-03-10", blockedSince = "2026-03-10")), first)
        // The state moves and the label goes: the duration of the state left, and no blocked day; a declared blocker does not count beside the label.
        val next = labelled(first.item, item("state::review", description = section), today)
        assertEquals(EntryDays("2026-01-05", today, null) to StateDuration("state::doing", 8), next.item.days() to next.left)
        // Without the label in the profile, an item is blocked when its section declares a blocker.
        val declared = entryTracking(profile(""), link, requestLink)
        assertEquals(EntryDays("2026-01-05", null, "2026-03-10"), declared(null, item("blocked", description = section), today).item.days())
        assertEquals(EntryDays(null, "2026-03-10", null), declared(null, item("state::ready", "blocked", milestone = null), today).item.days())
        val lifted = "## Blocked by\n\n| #103 | Request | - | - | lifted |"
        assertEquals(listOf("2026-03-10", null), listOf(lifted.replace("lifted", "**blocking**"), lifted).map { declared(null, item(description = it), today).item.blockedSince })
        // A blocker of another project, which the product tells, blocks as one of the project does.
        val across = entryTracking(profile(""), link, requestLink) { text -> Regex("group/lib#9").findAll(text).map { it.range to FarItem("https://gitlab.example.org/group/lib/-/issues/9") }.toList() }
        assertEquals("2026-03-10", across(null, item(description = "## Blocked by\n\ngroup/lib#9"), today).item.blockedSince)
        // Without dependencies, only the release is followed.
        val bare = entryTracking(null, link, requestLink)
        assertEquals(EntryDays("2026-01-05", null, null), bare(null, item("state::doing", "blocked", description = section), today).item.days())
        assertEquals(EntryDays(today, null, null), bare(first.item, item(milestone = "1.1"), today).item.days())
        assertEquals(item().copy(stateSince = "2026-02-02"), NO_TRACKING(first.item, item().copy(stateSince = "2026-02-02"), today).item)
    }

    /** product R12: a closed item was not done when its tracker says so, or when it bears one of the labels of the profile, whatever their case; an open one still may be; the state it left then has no duration. */
    @Test
    fun settlesWhatWasNotDelivered() {
        val track = entryTracking(profile(""), link, requestLink, listOf("Duplicate"))
        val doing = track(null, WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("state::doing", "duplicate"), createdAt = "2026-01-05T09:00:00Z", updatedAt = "2026-03-10T15:00:00Z"), today).item
        assertEquals(false, doing.notDelivered)
        val closed = doing.copy(state = WorkItemState.CLOSED, labels = emptyList())
        fun settled(item: WorkItem) = track(doing, item, today).let { it.item.notDelivered to it.left }
        assertEquals(false to StateDuration("state::doing", 8), settled(closed))
        assertEquals(true to null, settled(closed.copy(labels = listOf("duplicate"))))
        assertEquals(true to null, settled(closed.copy(notDelivered = true)))
    }
}
