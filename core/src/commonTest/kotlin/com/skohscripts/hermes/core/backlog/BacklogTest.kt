package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TODAY = "2026-03-18"
private val WORK_ITEM_LINK = Regex("""https://gitlab\.example\.org/\S+/-/(?:issues|work_items)/(\d+)""")

class BacklogTest {
    private val dependencies = parseProfile(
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
           "blockedLabel": "blocked", "priorityScale": ["priority::1", "priority::2", "priority::3"], "releaseSuffix": " - m",
           "themes": {"prefix": "theme:", "separator": ":"}}}
        """.trimIndent(),
    ).dependencies!!

    private fun item(number: Long, vararg labels: String, open: Boolean = true, milestone: String? = null, assignee: String? = null, updated: String? = "2026-03-10T08:00:00Z") =
        WorkItem(
            number = number,
            title = "Title $number",
            state = if (open) WorkItemState.OPEN else WorkItemState.CLOSED,
            webUrl = "https://gitlab.example.org/g/p/-/issues/$number",
            labels = labels.toList(),
            milestone = milestone,
            assignees = listOfNotNull(assignee),
            updatedAt = updated,
        )

    /** backlog R2: each filter keeps the items that pass it, the filters combine, and the list is by number. */
    @Test
    fun filtersTheBacklog() {
        val items = listOf(
            item(3, "theme:core", milestone = "1.0"),
            item(1, "theme:core", "bug", open = false, milestone = "1.0"),
            item(2, "bug", milestone = "1.1"),
            item(4),
        )
        // The links name #2, #3 and an item that is not in the list.
        fun numbers(filter: BacklogFilter) = filterBacklog(items, filter, setOf(2L, 3L, 9L)).map { it.number }
        assertEquals(listOf(1L, 2L, 3L, 4L), numbers(BacklogFilter()))
        assertEquals(listOf(2L, 3L, 4L), numbers(BacklogFilter(state = WorkItemState.OPEN)))
        assertEquals(listOf(1L), numbers(BacklogFilter(state = WorkItemState.CLOSED)))
        assertEquals(listOf(1L, 3L), numbers(BacklogFilter(milestone = "1.0")))
        assertEquals(listOf(1L, 2L), numbers(BacklogFilter(label = "bug")))
        assertEquals(listOf(3L), numbers(BacklogFilter(WorkItemState.OPEN, "1.0", "theme:core")))
        // Exact values: neither a part of a title nor another case.
        assertEquals(emptyList(), numbers(BacklogFilter(milestone = "1")))
        assertEquals(emptyList(), numbers(BacklogFilter(label = "Bug")))
        // The type: the items a link names, or the others; it combines with the other filters.
        assertEquals(listOf(2L, 3L), numbers(BacklogFilter(type = ItemType.TRACKED_REQUEST)))
        assertEquals(listOf(1L, 4L), numbers(BacklogFilter(type = ItemType.DEVELOPMENT)))
        assertEquals(listOf(3L), numbers(BacklogFilter(milestone = "1.0", type = ItemType.TRACKED_REQUEST)))
        assertEquals(emptyList(), filterBacklog(items, BacklogFilter(type = ItemType.TRACKED_REQUEST)).map { it.number })
        // The search: a part of the title without case, or the whole number with or without "#"; it combines too.
        val named = listOf(item(1).copy(title = "Write the build"), item(12).copy(title = "Export as CSV"), item(120).copy(title = "Build 12 pages"), item(3, open = false).copy(title = "rebuild"))
        fun search(text: String, state: WorkItemState? = null) = filterBacklog(named, BacklogFilter(state = state, search = text)).map { it.number }
        assertEquals(listOf(1L, 3L, 120L), search("BUILD"))
        assertEquals(listOf(1L, 120L), search("build", WorkItemState.OPEN))
        assertEquals(listOf(12L, 120L), search("12"))
        assertEquals(listOf(12L), search("#12"))
        assertEquals(listOf(12L), search("  export as  "))
        assertEquals(emptyList(), search("nothing"))
        assertEquals(listOf(1L, 3L, 12L, 120L), search("  "))
    }

    /** backlog R3: the list counted by state and by type, the share of the tracked requests rounded, a half to the even number. */
    @Test
    fun countsTheBacklog() {
        val items = listOf(item(1, open = false), item(2), item(3), item(4), item(5), item(6), item(7), item(8))
        assertEquals(BacklogCounters(8, 7, 1, 2, 6, 25), backlogCounters(items, setOf(1L, 2L, 99L)))
        // 1 of 8 is 12.5 %, 3 of 8 is 37.5 %: each goes to the even number.
        assertEquals(12, backlogCounters(items, setOf(1L)).trackedPercent)
        assertEquals(38, backlogCounters(items, setOf(1L, 2L, 3L)).trackedPercent)
        assertEquals(33, backlogCounters(items.take(3), setOf(1L)).trackedPercent)
        assertEquals(100, backlogCounters(items, items.map { it.number }.toSet()).trackedPercent)
        assertEquals(BacklogCounters(8, 7, 1, 0, 8, 0), backlogCounters(items, emptySet()))
        assertEquals(BacklogCounters(0, 0, 0, 0, 0, 0), backlogCounters(emptyList(), setOf(1L)))
    }

    /** product R43: the counters of several trackers are added up, and the share is that of the whole, not a mean of the shares. */
    @Test
    fun addsUpTheCounters() {
        val one = backlogCounters(listOf(item(1), item(2, open = false)), setOf(1L))
        val other = backlogCounters((1L..6L).map { item(it) }, emptySet())
        assertEquals(BacklogCounters(8, 7, 1, 1, 7, 12), listOf(one, other).total())
        assertEquals(BacklogCounters(0, 0, 0, 0, 0, 0), emptyList<BacklogCounters>().total())
    }

    /** backlog R18: an item that a link names answers a request; any other one is a development. */
    @Test
    fun tellsTheTypeOfAnItem() {
        assertEquals(ItemType.TRACKED_REQUEST, itemType(2, setOf(2L, 3L)))
        assertEquals(ItemType.DEVELOPMENT, itemType(4, setOf(2L, 3L)))
        assertEquals(ItemType.DEVELOPMENT, itemType(4, emptySet()))
    }

    /** backlog R5: one point each for a workflow state, a theme, a milestone and an assignee, among what the profile can tell; a list of states left empty names none. */
    @Test
    fun scoresCompleteness() {
        assertEquals(Completeness(4, 4, emptyList()), completeness(item(1, "State::Doing", "theme:core", milestone = "1.0", assignee = "ana"), dependencies.workflowStates, dependencies.themes))
        assertEquals(Completeness(0, 4, listOf("state", "theme", "milestone", "assignee")), completeness(item(2, "bug"), dependencies.workflowStates, dependencies.themes))
        // Several states earn one point; the blocked label is no workflow state; a label of another family is no theme.
        assertEquals(Completeness(2, 4, listOf("theme", "assignee")), completeness(item(3, "state::doing", "state::ready", "theme::other", milestone = "1.0"), dependencies.workflowStates, dependencies.themes))
        assertEquals(Completeness(1, 4, listOf("state", "milestone", "assignee")), completeness(item(4, dependencies.blockedLabel!!, "theme:core:api"), dependencies.workflowStates, dependencies.themes))
        // A profile that has no themes, or no dependencies object, cannot tell them: they are not counted.
        assertEquals(Completeness(1, 3, listOf("milestone", "assignee")), completeness(item(5, "state::doing", "theme:core"), dependencies.workflowStates, null))
        assertEquals(Completeness(1, 2, listOf("milestone")), completeness(item(6, "state::doing", assignee = "ana"), null, null))
        assertEquals(Completeness(1, 2, listOf("milestone")), completeness(item(6, "state::doing", assignee = "ana"), emptyList(), null))
        assertEquals(Completeness(1, 4, listOf("state", "milestone", "assignee")), completeness(item(7, "topic/core"), dependencies.workflowStates, ThemeSettings("topic/", "/")))
    }

    /** backlog R6: the open items without milestone, assignee or label, and the stale ones, not updated for 30 days or more. */
    @Test
    fun measuresHygiene() {
        val items = listOf(
            item(1, "bug", milestone = "1.0", assignee = "ana"),
            item(2, updated = "2026-02-16T23:59:59Z"),
            item(3, "bug", updated = "2026-02-17T00:00:00Z"),
            item(4, milestone = "1.0", updated = null),
            item(5, open = false, updated = "2025-01-01T00:00:00Z"),
            item(6, assignee = "ben", updated = "not a day"),
        )
        val hygiene = backlogHygiene(items, TODAY)
        assertEquals(Hygiene(noMilestone = 3, noAssignee = 3, noLabel = 3, staleCount = 1, stale = listOf(items[1])), hygiene)
        assertEquals(listOf(2L, 3L), backlogHygiene(items, TODAY, staleDays = 29).stale.map { it.number })
        val many = (30L downTo 1L).map { item(it, updated = "2025-12-01T00:00:00Z") }
        val cut = backlogHygiene(many, TODAY)
        assertEquals(30, cut.staleCount)
        assertEquals((1L..20L).toList(), cut.stale.map { it.number })
        assertEquals(Hygiene(0, 0, 0, 0, emptyList()), backlogHygiene(emptyList(), TODAY))
        assertEquals(0, backlogHygiene(items, "today").staleCount)
    }

    private fun export(items: List<WorkItem>): String {
        val format = dependencies.sectionFormat(WORK_ITEM_LINK, Regex("/issues/(\\d+)"))
        return csv(backlogCsvRows(items, setOf(7L)) { declaredBlockers(it.description, format) })
    }

    /** backlog R7: the header line, one line per item with its fields, quoted when needed, formulas neutralised, blockers read from the description. */
    @Test
    fun writesTheCsv() {
        val full = WorkItem(
            number = 7,
            title = "Say \"hello\"; then stop",
            state = WorkItemState.CLOSED,
            webUrl = "https://gitlab.example.org/g/p/-/issues/7",
            description = "## Blocked by\n\n#3 #4 https://requests.example.org/issues/101\n",
            labels = listOf("theme:core", "bug"),
            milestone = "1.0",
            milestoneDueDate = "2026-06-30",
            assignees = listOf("ana", "ben"),
            author = "cleo",
            createdAt = "2026-01-05T09:00:00Z",
            updatedAt = "2026-03-01T10:00:00Z",
            closedAt = "2026-03-02T11:00:00Z",
            weight = 3,
        )
        val bare = WorkItem(number = 8, title = "=1+1", state = WorkItemState.OPEN, webUrl = "", labels = listOf("-x"), milestone = "@home", author = "+ana")
        val lines = export(listOf(full, bare, bare.copy(number = 9, title = " two\nlines ", labels = emptyList(), milestone = null, author = null))).split("\r\n")
        assertEquals(
            listOf(
                "number;title;state;labels;milestone;milestone_due;assignees;author;created;closed;updated;weight;tracked_request;blocked_by_work_items;blocked_by_requests;link",
                "7;\"Say \"\"hello\"\"; then stop\";closed;theme:core bug;1.0;2026-06-30;ana ben;cleo;2026-01-05T09:00:00Z;2026-03-02T11:00:00Z;2026-03-01T10:00:00Z;3;yes;3 4;101;https://gitlab.example.org/g/p/-/issues/7",
                "8;'=1+1;open;'-x;'@home;;;'+ana;;;;;no;;;",
                "9;\" two\nlines \";open;;;;;;;;;;no;;;",
                "",
            ),
            lines,
        )
        // Without the dependencies object nothing says where the blockers are.
        assertEquals("7;\"Say \"\"hello\"\"; then stop\";closed;theme:core bug;1.0;2026-06-30;ana ben;cleo;2026-01-05T09:00:00Z;2026-03-02T11:00:00Z;2026-03-01T10:00:00Z;3;no;;;https://gitlab.example.org/g/p/-/issues/7", csv(backlogCsvRows(listOf(full), emptySet()) { null }).split("\r\n")[1])
        assertEquals(1, export(emptyList()).split("\r\n").count { it.isNotEmpty() })
    }

    /** backlog R9: the wanted themes are the ticked ones and those of the text, with their ancestors; the others go, and no other label is touched. */
    @Test
    fun plansThemeChanges() {
        val themes = dependencies.themes!!
        assertEquals(
            LabelChanges(listOf("theme:billing", "theme:billing:invoices", "theme:ops", "theme:ops:alerts", "theme:reports"), listOf("theme:old")),
            themeChanges(listOf("other", "theme:old"), listOf("billing:invoices"), "theme:reports; ops::alerts ,", themes),
        )
        // An ancestor of a kept theme stays; a label of another family written with the same prefix is no theme.
        assertEquals(LabelChanges(emptyList(), listOf("theme:legacy")), themeChanges(listOf("theme:billing", "theme:billing:invoices", "theme:legacy", "theme::scoped"), listOf("billing:invoices"), "", themes))
        assertEquals(LabelChanges(emptyList(), listOf("theme:a", "theme:a:b")), themeChanges(listOf("theme:a", "theme:a:b", "bug"), emptyList(), " ; ", themes))
        assertEquals(LabelChanges(listOf("topic/a", "topic/a/b"), emptyList()), themeChanges(emptyList(), emptyList(), "a/b", ThemeSettings("topic/", "/")))
    }

    /** backlog R9, R12: an edit becomes one change: a state and a priority replace the others, a known milestone is set, an assignee replaces, labels are added and removed. */
    @Test
    fun plansAnEdit() {
        val milestones = listOf(Milestone(11, "1.0", true), Milestone(12, "1.1", true))
        val current = item(1, "state::ready", "State::Doing", "priority::3", "theme:core", "bug", milestone = "1.0", assignee = "ana")
        fun plan(edit: ItemEdit, on: WorkItem = current) = planEdit(on, edit, dependencies, milestones)

        assertEquals(WorkItemChange(), plan(ItemEdit()))
        assertEquals(true, plan(ItemEdit()).isEmpty())
        assertEquals(WorkItemChange(addLabels = listOf("state::review"), removeLabels = listOf("state::ready", "State::Doing")), plan(ItemEdit(state = "STATE::review")))
        // The state the item already has: the other one goes, nothing is added.
        assertEquals(WorkItemChange(removeLabels = listOf("State::Doing")), plan(ItemEdit(state = "state::ready")))
        assertEquals(WorkItemChange(addLabels = listOf("priority::1"), removeLabels = listOf("priority::3")), plan(ItemEdit(priority = "priority::1")))
        // Values the profile does not know, the blocked label included, are ignored.
        assertEquals(WorkItemChange(), plan(ItemEdit(state = "blocked", priority = "urgent", milestone = "2.0")))
        assertEquals(WorkItemChange(milestoneId = 12), plan(ItemEdit(milestone = "1.1")))
        assertEquals(WorkItemChange(), plan(ItemEdit(milestone = "1.0")))
        // The change of several items can remove the milestone, of an item that has one.
        assertEquals(WorkItemChange(milestoneId = 0), plan(ItemEdit(removeMilestone = true, milestone = "1.1")))
        assertEquals(WorkItemChange(), plan(ItemEdit(removeMilestone = true), current.copy(milestone = null)))
        assertEquals(WorkItemChange(assigneeIds = listOf(7)), plan(ItemEdit(assigneeId = 7)))
        assertEquals(false, plan(ItemEdit(assigneeId = 7)).isEmpty())
        // Labels: blanks dropped, what the item has is not added, what it lacks is not removed, and an added label is never removed.
        assertEquals(
            WorkItemChange(addLabels = listOf("docs", "ux"), removeLabels = listOf("bug")),
            plan(ItemEdit(addLabels = listOf(" docs ", "", "theme:core", "ux", "docs"), removeLabels = listOf("bug", "absent", "ux"))),
        )
        assertEquals(WorkItemChange(addLabels = listOf("docs")), plan(ItemEdit(addLabels = listOf("docs", "bug"), removeLabels = listOf("docs"))))
        // A theme label typed among the labels brings its ancestors.
        assertEquals(WorkItemChange(addLabels = listOf("theme:ops:alerts", "theme:ops")), plan(ItemEdit(addLabels = listOf("theme:ops:alerts"))))
        // Themes are left alone unless the form shows them; shown, the ticked ones and the new ones are the whole set.
        assertEquals(WorkItemChange(addLabels = listOf("theme:reports"), removeLabels = listOf("theme:core")), plan(ItemEdit(themes = emptyList(), newThemes = "reports")))
        assertEquals(WorkItemChange(), plan(ItemEdit(themes = listOf("core"))))
        // Everything at once, in one change.
        assertEquals(
            WorkItemChange(addLabels = listOf("docs", "theme:ops", "state::review", "priority::2"), removeLabels = listOf("state::ready", "State::Doing", "priority::3"), milestoneId = 12, assigneeIds = listOf(8)),
            plan(ItemEdit("state::review", "priority::2", "1.1", false, 8, listOf("docs"), emptyList(), listOf("core"), "ops")),
        )
        // Without the dependencies object: no state, no priority, no theme; labels, milestone and assignee still.
        assertEquals(WorkItemChange(addLabels = listOf("docs"), milestoneId = 12), planEdit(current, ItemEdit(state = "state::review", priority = "priority::1", milestone = "1.1", addLabels = listOf("docs"), themes = emptyList()), null, milestones))
    }

    /** backlog R22: closing and reopening are a part of the change, alone or with the rest; asked for the state that the item has, that part changes nothing. */
    @Test
    fun plansAClosing() {
        val open = item(1, "state::doing")
        val closed = open.copy(state = WorkItemState.CLOSED)
        fun plan(on: WorkItem, edit: ItemEdit) = planEdit(on, edit, dependencies, emptyList())
        assertEquals(WorkItemChange(open = false), plan(open, ItemEdit(open = false)))
        assertEquals(WorkItemChange(open = true), plan(closed, ItemEdit(open = true)))
        assertEquals(false, plan(open, ItemEdit(open = false)).isEmpty())
        assertEquals(true to true, plan(open, ItemEdit(open = true)).isEmpty() to plan(closed, ItemEdit(open = false)).isEmpty())
        // The labels go only when the form says so, and in the same change.
        assertEquals(WorkItemChange(addLabels = listOf("state::review"), removeLabels = listOf("state::doing"), open = false), plan(open, ItemEdit(state = "state::review", open = false)))
    }

    /** backlog R14: the links of the item's project become the wanted blockers: one created, one in place of a "relates to", one removed, none to an item it blocks. */
    @Test
    fun plansTheBlockerLinks() {
        val item = item(1).copy(projectId = 7)
        val links = listOf(
            Link(10, 2, 7, LinkType.IS_BLOCKED_BY), Link(11, 3, 7, LinkType.IS_BLOCKED_BY), Link(12, 4, 7, LinkType.RELATES_TO),
            Link(13, 5, 7, LinkType.BLOCKS), Link(14, 6, 8, LinkType.IS_BLOCKED_BY), Link(15, 1, 7, LinkType.IS_BLOCKED_BY),
        )
        assertEquals(
            BlockerLinks(present = listOf(2), add = listOf(4L to 12L, 9L to null), remove = listOf(3L to 11L), mutual = listOf(5)),
            blockerLinks(item, links, listOf(2, 4, 5, 9, 4)),
        )
        assertEquals(BlockerLinks(emptyList(), emptyList(), listOf(2L to 10L, 3L to 11L), emptyList()), blockerLinks(item, links, emptyList()))
        assertEquals(BlockerLinks(emptyList(), listOf(6L to null), emptyList(), emptyList()), blockerLinks(item, emptyList(), listOf(6)))
    }
}
