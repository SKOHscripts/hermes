package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals

class RecordRulesTest {
    private val today = "2026-03-18"
    private val link = Regex("""https://gitlab\.example\.org/[^\s|]*/-/issues/(\d+)""")

    private fun dependencies(blockedLabel: String = "") = parseProfile(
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

    private val section = "Goal\n\n## Blocked by\n\n| #7 | Tracker | - | - | **blocking** |\n| #103 | Request | - | - | lifted |\n| #104 | Request | - | - | **blocking** |"

    /**
     * machine-learning R5: the base keeps what is known of a work item, open or closed: its state and its blocked
     * state as the profile reads them, the blockers its description declares without the lifted requests, and its
     * parent; without dependencies, the release only.
     */
    @Test
    fun keepsWhatTheProfileReadsOfAnItem() {
        val item = WorkItem(
            5, "Export the report", WorkItemState.CLOSED, "https://gitlab.example.org/g/p/-/issues/5", section, listOf("State::Doing", "type::feature"),
            "1.0", null, listOf("ada"), "grace", "2026-01-05T09:00:00Z", "2026-03-10T15:00:00Z", "2026-03-09T11:00:00Z", "2026-03-31", 3,
        )
        val kept = RecordedItem(
            5, "Export the report", section, WorkItemState.CLOSED, listOf("State::Doing", "type::feature"), listOf("ada"), 3, "grace", "1.0", 2,
            "2026-01-05T09:00:00Z", "2026-03-09T11:00:00Z", "2026-03-31", "state::doing", true, listOf("#7", "request 104"),
        )
        assertEquals(kept, recording(dependencies(), link, mapOf(5L to 2L))(item))
        // With a blocked label in the profile, the label alone says whether the item is blocked; the declared blockers are kept all the same.
        assertEquals(kept.copy(blocked = false, parent = null), recording(dependencies(""""blockedLabel": "Blocked","""), link)(item))
        assertEquals(true, recording(dependencies(""""blockedLabel": "Blocked","""), link)(item.copy(labels = listOf("blocked"))).blocked)
        // Without dependencies: no workflow state, no blocked state, no blocker; a work item without milestone has no release.
        assertEquals(kept.copy(workflowState = null, blocked = false, blockers = emptyList(), parent = null), recording(null, link)(item))
        assertEquals(null, recording(null, link)(item.copy(milestone = "")).release)
    }

    /**
     * machine-learning R6: a refresh shows, dated its day and in a fixed order, what changed since the base's own
     * copy: the release, the workflow state, the blocked state, the labels, the weight, the assignees, the declared
     * blockers, then the closing or the reopening; a work item that did not change shows none.
     */
    @Test
    fun showsTheEventsOfARefresh() {
        val before = RecordedItem(
            5, "Export", "", WorkItemState.OPEN, listOf("state::ready", "type::feature"), listOf("ada", "grace"), 3, "grace", "1.0",
            workflowState = "state::ready", blockers = listOf("#7", "request 104"),
        )
        val after = before.copy(
            title = "Export the report", labels = listOf("state::doing", "team::b", "type::feature"), assignees = listOf("ada", "linus"), weight = 5,
            release = "1.1", workflowState = "state::doing", blocked = true, blockers = listOf("#7", "#9"),
        )
        fun event(kind: EventKind, value: String = "") = RecordedEvent(5, today, kind, value)
        assertEquals(
            listOf(
                event(EventKind.RELEASE_LEFT, "1.0"), event(EventKind.RELEASE_ENTERED, "1.1"),
                event(EventKind.STATE_LEFT, "state::ready"), event(EventKind.STATE_ENTERED, "state::doing"),
                event(EventKind.BLOCKED),
                event(EventKind.LABEL_REMOVED, "state::ready"), event(EventKind.LABEL_ADDED, "state::doing"), event(EventKind.LABEL_ADDED, "team::b"),
                event(EventKind.WEIGHT_CHANGED, "5"),
                event(EventKind.ASSIGNEE_REMOVED, "grace"), event(EventKind.ASSIGNEE_ADDED, "linus"),
                event(EventKind.BLOCKER_LIFTED, "request 104"), event(EventKind.BLOCKER_DECLARED, "#9"),
            ),
            eventsOf(before, after, today),
        )
        // The other way: the release and the state are left for nothing, the weight is taken away, the block lifted.
        assertEquals(
            listOf(event(EventKind.RELEASE_LEFT, "1.1"), event(EventKind.STATE_LEFT, "state::doing"), event(EventKind.UNBLOCKED), event(EventKind.LABEL_REMOVED, "state::doing"), event(EventKind.WEIGHT_CHANGED)),
            eventsOf(after, after.copy(release = null, workflowState = null, blocked = false, labels = listOf("team::b", "type::feature"), weight = null), today),
        )
        // A title or a description that changes is no event, nor is the order of the labels.
        assertEquals(emptyList(), eventsOf(before, before.copy(title = "Other", description = "Text", labels = before.labels.reversed()), today))
        assertEquals(emptyList(), eventsOf(before, before, today))
    }

    /**
     * machine-learning R6: a closing bears the day the tracker gives it, marked as the tracker's, and the day of the
     * refresh when the tracker gives none or a later one; a reopening bears the day of the refresh; at first sight
     * a closed work item shows its closing, an open one nothing.
     */
    @Test
    fun datesAClosingFromTheTracker() {
        val open = RecordedItem(5, "Export", "", WorkItemState.OPEN)
        fun closed(at: String?) = open.copy(state = WorkItemState.CLOSED, closedAt = at)
        assertEquals(listOf(RecordedEvent(5, "2026-03-09", EventKind.CLOSED, fromTracker = true)), eventsOf(open, closed("2026-03-09T11:00:00Z"), today))
        for (unknown in listOf(null, "", "soon", "2026-03-19T08:00:00Z")) {
            assertEquals(listOf(RecordedEvent(5, today, EventKind.CLOSED)), eventsOf(open, closed(unknown), today), "$unknown")
        }
        assertEquals(listOf(RecordedEvent(5, today, EventKind.REOPENED)), eventsOf(closed("2026-03-09T11:00:00Z"), open, today))
        assertEquals(listOf(RecordedEvent(5, "2019-06-03", EventKind.CLOSED, fromTracker = true)), eventsOf(null, closed("2019-06-03T10:00:00Z"), today))
        assertEquals(emptyList(), eventsOf(null, closed(null), today))
        assertEquals(emptyList(), eventsOf(null, open.copy(release = "1.0", labels = listOf("a")), today))
    }
}
