package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.profile.parseProfile
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class RecordRulesTest {
    private val today = "2026-03-18"
    private val link = Regex("""https://gitlab\.example\.org/[^\s|]*/-/issues/(\d+)""")
    private val requestLink = Regex("/issues/(\\d+)")

    private fun dependencies(blockedLabel: String = "") = parseProfile(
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

    private val section = "Goal\n\n## Blocked by\n\n| #7 | Tracker | - | - | **blocking** |\n| #103 | Request | - | - | lifted |\n| #104 | Request | - | - | **blocking** |"

    /**
     * machine-learning R5: the base keeps what is known of a work item, open or closed: its state and its blocked
     * state as the profile reads them, the blockers its description declares without the lifted requests, those of other
     * projects by their path, its parent, and whether it was closed without being done, by the tracker or by a label of the
     * profile; without dependencies, the release only.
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
        assertEquals(kept, recording(dependencies(), link, requestLink, mapOf(5L to 2L))(item))
        // With a blocked label in the profile, the label alone says whether the item is blocked; the declared blockers are kept all the same.
        assertEquals(kept.copy(blocked = false, parent = null), recording(dependencies(""""blockedLabel": "Blocked","""), link, requestLink)(item))
        assertEquals(true, recording(dependencies(""""blockedLabel": "Blocked","""), link, requestLink)(item.copy(labels = listOf("blocked"))).blocked)
        // The blocker of another project, which the product tells, has its path: its number is none of the project.
        val far = "https://gitlab.example.org/g/lib/-/issues/9"
        val across = recording(dependencies(), link, requestLink) { text -> Regex(Regex.escape(far)).findAll(text).map { it.range to FarItem(it.value) }.toList() }
        assertEquals(listOf("#7", "g/lib#9", "request 104"), across(item.copy(description = "$section\n| $far | Tracker | - | - | **blocking** |")).blockers)
        // Without dependencies: no workflow state, no blocked state, no blocker; a work item without milestone has no release.
        assertEquals(kept.copy(workflowState = null, blocked = false, blockers = emptyList(), parent = null), recording(null, link, requestLink)(item))
        assertEquals(null, recording(null, link, requestLink)(item.copy(milestone = "")).release)
        // Closed without being done: the tracker says it, or a label of the profile on a closed work item.
        assertEquals(true, recording(null, link, requestLink)(item.copy(notDelivered = true)).notDelivered)
        fun refused(item: WorkItem) = recording(null, link, requestLink, notDelivered = listOf("Refused"))(item).notDelivered
        assertEquals(listOf(false, true, false), listOf(item, item.copy(labels = listOf("refused")), item.copy(state = WorkItemState.OPEN, labels = listOf("refused"))).map(::refused))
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

    /**
     * machine-learning R6: the history of the tracker gives each event with its real day, oldest first: the
     * releases, the labels, the workflow states and the blocked state read in them; it leaves out what it cannot
     * date or name and what came after the last refresh, and replaces only the kinds it gives.
     */
    @Test
    fun readsTheEventsOfTheTrackersHistory() {
        val states = listOf("state::ready", "state::doing", "state::review")
        val until = "2026-03-10T10:00:00Z"
        val milestones = listOf(
            HistoryEvent(5, true, "2026-02-01T08:00:00Z", "0.1"), HistoryEvent(6, false, "2026-02-12T08:00:00Z", "0.1"),
            HistoryEvent(7, true, "2026-02-12T08:00:00Z", "0.2"),
            // The tracker lost the name of the milestone: left out.
            HistoryEvent(8, false, "2026-02-13T08:00:00Z", ""),
        )
        val labels = listOf(
            HistoryEvent(1, true, "2026-02-03T08:00:00Z", "state::ready"), HistoryEvent(2, false, "2026-02-12T09:00:00Z", "state::ready"),
            HistoryEvent(3, true, "2026-02-12T09:00:01Z", "State::Doing"), HistoryEvent(4, true, "2026-02-14T08:00:00Z", "Blocked"),
            HistoryEvent(9, true, "2026-02-15T08:00:00Z", "type::feature"), HistoryEvent(10, false, "2026-02-16T08:00:00Z", "blocked"),
            // No day to read: left out.
            HistoryEvent(11, true, "yesterday", "state::review"),
            // The same instant as the refresh, written in another offset: kept. One second later: the next refresh shows it.
            HistoryEvent(12, false, "2026-03-10T12:00:00+02:00", "type::feature"), HistoryEvent(13, true, "2026-03-10T10:00:01Z", "state::review"),
        )
        fun event(day: String, kind: EventKind, value: String = "") = RecordedEvent(4, day, kind, value, fromTracker = true)
        val releases = listOf(
            event("2026-02-01", EventKind.RELEASE_ENTERED, "0.1"), event("2026-02-12", EventKind.RELEASE_LEFT, "0.1"), event("2026-02-12", EventKind.RELEASE_ENTERED, "0.2"),
        )
        val all = TrackerHistory(
            listOf(
                releases[0],
                event("2026-02-03", EventKind.LABEL_ADDED, "state::ready"), event("2026-02-03", EventKind.STATE_ENTERED, "state::ready"),
                // The releases of a day before its labels.
                releases[1], releases[2],
                event("2026-02-12", EventKind.LABEL_REMOVED, "state::ready"), event("2026-02-12", EventKind.STATE_LEFT, "state::ready"),
                // The label as the tracker writes it, the workflow state as the profile does.
                event("2026-02-12", EventKind.LABEL_ADDED, "State::Doing"), event("2026-02-12", EventKind.STATE_ENTERED, "state::doing"),
                event("2026-02-14", EventKind.LABEL_ADDED, "Blocked"), event("2026-02-14", EventKind.BLOCKED),
                event("2026-02-15", EventKind.LABEL_ADDED, "type::feature"),
                event("2026-02-16", EventKind.LABEL_REMOVED, "blocked"), event("2026-02-16", EventKind.UNBLOCKED),
                event("2026-03-10", EventKind.LABEL_REMOVED, "type::feature"),
            ),
            setOf(
                EventKind.RELEASE_LEFT, EventKind.RELEASE_ENTERED, EventKind.STATE_LEFT, EventKind.STATE_ENTERED, EventKind.LABEL_REMOVED, EventKind.LABEL_ADDED,
                EventKind.BLOCKED, EventKind.UNBLOCKED,
            ),
        )
        assertEquals(all, trackerHistory(4, milestones, labels, states, "blocked", until))

        // Without a blocked label, an item is blocked by what its description declares: the history says nothing of it.
        val plain = trackerHistory(4, milestones, labels, states, null, until)
        assertEquals(all.events.filter { it.kind != EventKind.BLOCKED && it.kind != EventKind.UNBLOCKED }, plain.events)
        assertEquals(all.replaced - setOf(EventKind.BLOCKED, EventKind.UNBLOCKED), plain.replaced)

        // A history that gives no label replaces no label, and one that gives nothing replaces nothing.
        assertEquals(TrackerHistory(releases, setOf(EventKind.RELEASE_LEFT, EventKind.RELEASE_ENTERED)), trackerHistory(4, milestones, emptyList(), states, "blocked", until))
        assertEquals(TrackerHistory(emptyList(), emptySet()), trackerHistory(4, emptyList(), labels.takeLast(1), states, "blocked", until))
        // A refresh whose instant cannot be read is compared by its day.
        assertEquals(listOf("2026-02-01"), trackerHistory(4, milestones, emptyList(), states, null, "2026-02-11").events.map { it.day })
    }

    /**
     * machine-learning R19: the base keeps, for each open release, the ends of its current forecast, its work
     * items, the done ones, its due date and its corrected dates when there are any; a closed release gives nothing, and
     * a release that only work items name counts as open.
     */
    @Test
    fun keepsTheForecastOfEachOpenRelease() {
        fun row(release: String, milestone: Milestone?, open: Int, closed: Int, done: Int, due: String? = null, vararg ends: String?) = Readiness(
            release, milestone, open, closed, done, remainingEffort = open.toDouble(), progressPercent = 0, breakdown = emptyList(),
            dueDate = due?.let(LocalDate::parse), daysRemaining = null, projectedFrom = LocalDate.parse(today), projectedEnd = null, projectedEndWithScopeMargin = null,
            forecastP50 = ends.getOrNull(0)?.let(LocalDate::parse), forecastP85 = ends.getOrNull(1)?.let(LocalDate::parse), forecastP95 = ends.getOrNull(2)?.let(LocalDate::parse),
            onTimeChance = null, risk = Risk.OK,
        )
        val rows = listOf(
            row("0.2", Milestone(2, "0.2", true), 5, 3, 4, "2026-06-30", "2026-05-11", "2026-06-01", "2026-06-22"),
            row("0.1", Milestone(1, "0.1", false), 0, 7, 7, "2026-03-01"),
            // Without a sample, no end; without a milestone, no due date.
            row("Later", null, 2, 0, 0),
        )
        assertEquals(
            listOf(
                RecordedForecast("0.2", today, "2026-05-11", "2026-06-01", "2026-06-22", scope = 8, done = 4, dueDate = "2026-06-30"),
                RecordedForecast("Later", today, null, null, null, scope = 2, done = 0, dueDate = null),
            ),
            forecastsOf(rows, today),
        )
        assertEquals(emptyList(), forecastsOf(emptyList(), today))
        val corrected = CorrectedDates(LocalDate(2026, 7, 6), LocalDate(2026, 11, 2), null, Standing(8, 0, 1), Correction(emptyList(), 0), LocalDate(2026, 3, 18))
        val both = forecastsOf(rows, today) { row -> corrected.takeIf { row.release == "0.2" } }
        assertEquals(listOf("2026-07-06" to "2026-11-02", null to null), both.map { it.correctedP50 to it.correctedP85 })
    }
}
