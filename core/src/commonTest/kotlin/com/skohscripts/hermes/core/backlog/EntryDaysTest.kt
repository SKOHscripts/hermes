package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals

class EntryDaysTest {
    private val today = "2026-03-18"
    private val since = EntryDays("2026-02-01", "2026-03-01", "2026-03-05")
    private val held = Held("1.2", "review", true)

    private fun days(now: Held, previous: Held?, since: EntryDays = this.since) = entryDays(now, previous, since, "2026-01-05T09:00:00Z", "2026-03-10T15:00:00Z", today)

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

    /** storage R19: the tracking of a profile reads the milestone, the workflow state and the blocked label, or a declared blocker without that label; without dependencies, the release only. */
    @Test
    fun readsWhatAnItemHolds() {
        fun profile(blockedLabel: String) = parseProfile(
            """
            {"name": "example", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "g/p"},
             "dependencies": {
               "headings": ["Blocked by"], "columns": ["Blocker", "Source", "Version", "Status", "Blocking"],
               "workItemSource": "Tracker", "requestSource": "Request", "liftedWords": ["lifted"], "blockingWord": "**blocking**",
               "openWord": "open", "developmentFinishedWord": "development finished", "closedWord": "closed", "help": "_Help._",
               "tableMarkers": {"start": "<!-- B:START -->", "end": "<!-- B:END -->"}, "syncMarker": "<!-- B:SYNC {ids} -->",
               "contextMarkers": {"start": "<!-- B:CONTEXT {id} -->", "end": "<!-- B:CONTEXT:END -->"},
               "steeringMarkers": {"start": "<!-- S:START -->", "end": "<!-- S:END -->"}, "requestLink": "/issues/(\\d+)",
               "nearFinalStates": ["state::review"], "workflowStates": ["state::ready", "state::doing", "state::review"],
               $blockedLabel "priorityScale": ["priority::1", "priority::2"], "releaseSuffix": " - m"}}
            """.trimIndent(),
        ).dependencies!!
        val link = Regex("""https://gitlab\.example\.org/[^\s|]*/-/issues/(\d+)""")
        val section = "Goal\n\n## Blocked by\n\n| #7 | Tracker | - | - | **blocking** |"
        fun item(vararg labels: String, description: String = "", milestone: String? = "1.0") =
            WorkItem(1, "One", WorkItemState.OPEN, "", description, labels.toList(), milestone, createdAt = "2026-01-05T09:00:00Z", updatedAt = "2026-03-10T15:00:00Z")
        fun WorkItem.days() = EntryDays(releaseSince, stateSince, blockedSince)

        val labelled = entryTracking(profile(""""blockedLabel": "Blocked","""), link)
        val first = labelled(null, item("State::Doing", "blocked"), today)
        assertEquals(TrackedItem(item("State::Doing", "blocked").copy(releaseSince = "2026-01-05", stateSince = "2026-03-10", blockedSince = "2026-03-10")), first)
        // The state moves and the label goes: the duration of the state left, and no blocked day; a declared blocker does not count beside the label.
        val next = labelled(first.item, item("state::review", description = section), today)
        assertEquals(EntryDays("2026-01-05", today, null) to StateDuration("state::doing", 8), next.item.days() to next.left)
        // Without the label in the profile, an item is blocked when its section declares a blocker.
        val declared = entryTracking(profile(""), link)
        assertEquals(EntryDays("2026-01-05", null, "2026-03-10"), declared(null, item("blocked", description = section), today).item.days())
        assertEquals(EntryDays(null, "2026-03-10", null), declared(null, item("state::ready", "blocked", milestone = null), today).item.days())
        val lifted = "## Blocked by\n\n| #103 | Request | - | - | lifted |"
        assertEquals(listOf("2026-03-10", null), listOf(lifted.replace("lifted", "**blocking**"), lifted).map { declared(null, item(description = it), today).item.blockedSince })
        // Without dependencies, only the release is followed.
        val bare = entryTracking(null, link)
        assertEquals(EntryDays("2026-01-05", null, null), bare(null, item("state::doing", "blocked", description = section), today).item.days())
        assertEquals(EntryDays(today, null, null), bare(first.item, item(milestone = "1.1"), today).item.days())
        assertEquals(item().copy(stateSince = "2026-02-02"), NO_TRACKING(first.item, item().copy(stateSince = "2026-02-02"), today).item)
    }
}
