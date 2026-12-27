package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review

/** The invented demo project shared by the demo, the page's tests and WALL-E's tests (skeleton R19). */
object DemoData {
    const val PROJECT = "example-group/example-project"
    const val TOKEN = "demo-token"

    private val titles = listOf(
        "Write the build specification",
        "Create the Gradle project and its seven modules",
        "Check the module dependencies in the build",
        "Define the profile format and its schema",
        "Read the work items of a GitLab project",
        "List the work items on a page",
        "Print the work items from native WALL-E in dry run",
        "Serve a synthetic tracker for the demo",
        "Package the application with its own Java runtime",
        "Release the application and WALL-E from one commit",
        "Replay the conformance fixtures on both targets",
        "Store the token of the delivery tracker in the keyring",
    )

    /** What the open items carry, in the words of the example profile: labels, assignee, due date, blocked-by section. */
    private class Steering(val labels: List<String>, val assignee: String? = null, val dueDate: String? = null, val blockedBy: String = "")

    private val steering = mapOf(
        5L to Steering(listOf("state::review", "priority::1", "theme:connector"), "ana"),
        6L to Steering(listOf("state::doing", "priority::2", "theme:pages"), "ben", dueDate = "2099-12-31"),
        // In progress without assignee: an inconsistency for the "To do" page.
        7L to Steering(listOf("state::doing", "priority::2", "theme:robot")),
        8L to Steering(listOf("state::ready", "priority::1", "theme:connector", "scope::must-have"), dueDate = "2026-01-15"),
        // Blocked by a work item only: planned after it. Blocked by a request: waiting. Item 8 holds three others, one of them by a chain (insights R1).
        9L to Steering(listOf("state::blocked", "priority::3", "theme:packaging"), blockedBy = "#8"),
        10L to Steering(listOf("state::blocked", "priority::2", "theme:packaging", "to-raise"), blockedBy = "#9\nhttps://requests.example.org/issues/4027"),
        11L to Steering(listOf("state::ready", "priority::3", "theme:robot", "scope::optional"), blockedBy = "#8"),
    )

    /** The labels that the project has and no work item bears yet, those that a synchronisation of the demo sets. */
    private val unborne = listOf("version:0.1", "version:0.2", "to-arbitrate", "priority::4")

    /** The two versions of the demo project. */
    val milestones: List<Milestone> = listOf(Milestone(1, "0.1", true), Milestone(2, "0.2", true))

    /** The three members of the demo project. */
    val members: List<Member> = listOf(Member(1, "ana", "Ana Example"), Member(2, "ben", "Ben Example"), Member(3, "cleo", "Cleo Example"))

    /** 12 work items numbered 1 to 12: the first 4 closed, the other 8 open, steered as the example profile reads them. */
    val workItems: List<WorkItem> = titles.mapIndexed { index, title ->
        val number = index + 1L
        val steered = steering[number]
        WorkItem(
            number = number,
            title = title,
            state = if (number <= 4) WorkItemState.CLOSED else WorkItemState.OPEN,
            webUrl = "https://gitlab.example.org/$PROJECT/-/issues/$number",
            description = steered?.blockedBy?.takeIf { it.isNotEmpty() }?.let { "## Blocked by\n\n$it\n" }.orEmpty(),
            labels = steered?.labels.orEmpty(),
            assignees = listOfNotNull(steered?.assignee),
            // The items of the first version, the closed ones and the two nearly done, then those of the next.
            milestone = when (number) {
                in 1..6 -> "0.1"
                in 7..10 -> "0.2"
                else -> null
            },
            createdAt = "2026-01-${(number + 4).toString().padStart(2, '0')}T09:00:00Z",
            closedAt = if (number <= 4) "2026-02-${(number + 4).toString().padStart(2, '0')}T17:00:00Z" else null,
            updatedAt = "2026-02-${(number + 4).toString().padStart(2, '0')}T09:00:00Z",
            dueDate = steered?.dueDate,
        )
    }

    /** A synthetic tracker holding the demo project, answering [token]. */
    const val REQUEST_KEY = "demo-key"

    /** The requests of the demo's request tracker (skeleton R22): 4021 with two sub-requests, 4024, resolved, and those the demo links. */
    val requests: List<Pair<Request, Long?>> = listOf(
        Request(4021, "Export the work items", "In progress", "Batch A", "0.2", updatedAt = "2026-02-10T09:00:00Z", customFields = mapOf("Customer" to "Team A")) to null,
        Request(4022, "Export the work items as CSV", "Resolved", "Batch A", "0.2", "2026-02-12T16:00:00Z", "2026-02-12T16:00:00Z", customFields = mapOf("Customer" to "Team A")) to 4021L,
        Request(4023, "Export the work items as PDF", "New", "Batch A", "0.2", updatedAt = "2026-02-09T11:00:00Z", customFields = mapOf("Customer" to "Team A")) to 4021L,
        Request(4024, "Say when the cache was refreshed", "Resolved", "Batch B", "0.1", "2026-02-05T10:00:00Z", "2026-02-05T10:00:00Z", customFields = mapOf("Customer" to "Team B")) to null,
        // Those that the demo has linked already, one for each state of a link (skeleton R19); 4021 to 4024 are free to link.
        linked(4025, "Filter the work items by release", "In progress", "Batch A", "0.2", "Team B"),
        linked(4026, "Warn before a due date", "In progress", "Batch A", "0.2", "Team A"),
        linked(4027, "Sign the release files", "New", "Batch B", "0.2", "Team B"),
        linked(4028, "Offer a French interface", "Resolved", "Batch B", "0.2", "Team A", "2026-02-11T15:00:00Z"),
        linked(4029, "Check the profile before a start", "In progress", "Batch B", "0.1", "Team B"),
        linked(4030, "Send the weekly report by mail", "New", "Batch A", null, "Team A"),
        linked(4031, "Start the project on one command", "Resolved", "Batch A", "0.1", "Team A", "2026-02-07T12:00:00Z"),
    )

    private fun linked(id: Long, subject: String, status: String, batch: String, version: String?, team: String, closedAt: String? = null) =
        Request(id, subject, status, batch, version, closedAt, closedAt ?: "2026-02-10T09:00:00Z", customFields = mapOf("Customer" to team)) to null

    /** What each linked request has: its work items, the ratings of the stakeholders of the example profile, and the arbitration. */
    private class Rated(val workItems: List<Long>, val ratings: Map<String, Int>, val arbitration: Int? = null)

    private val rated = mapOf(
        // Ratings far apart and nobody decided: it waits for an arbitration.
        4025L to Rated(listOf(6), mapOf("amy" to 0, "bo" to 3, "cy" to 2)),
        // Its work item is past its due date: late.
        4026L to Rated(listOf(8), mapOf("amy" to 1, "bo" to 1, "cy" to 2)),
        4027L to Rated(listOf(10), mapOf("amy" to 2, "bo" to 1)),
        // Resolved while its work item is open: to close.
        4028L to Rated(listOf(9), mapOf("amy" to 2, "cy" to 2)),
        // Its work items are closed while it is not resolved: reopened.
        4029L to Rated(listOf(3, 4), mapOf("amy" to 1, "bo" to 2)),
        // Ratings far apart, decided; no work item yet.
        4030L to Rated(emptyList(), mapOf("amy" to 0, "bo" to 3), arbitration = 0),
        // Resolved and its work items closed: done.
        4031L to Rated(listOf(1, 2), mapOf("amy" to 1, "bo" to 1)),
    )

    /** The links that the demo keeps from its start, as a synchronisation would have left them. */
    val links: List<RequestLink> = requests.mapNotNull { (request, _) ->
        rated[request.id]?.let { link ->
            RequestLink(
                request.id, link.workItems, subject = request.subject, status = request.status, batch = request.batch,
                version = request.targetVersion, closedAt = request.closedAt, updatedAt = request.updatedAt, followed = request.customFields,
                syncedAt = "2026-02-13T09:00:00Z", reviews = link.ratings.mapValues { Review(it.value) }, arbitration = link.arbitration,
            )
        }
    }

    fun fakeRequests(key: String = REQUEST_KEY): FakeRedmine = FakeRedmine(key).apply { for ((request, parent) in requests) addRequest(request, parent) }

    /** Work item 1 as a release note reads it: an image, a comment, and two tasks that are not in the backlog. */
    val family = WorkItemFamily(
        FamilyItem(
            1, workItems[0].title, "What the first version delivers.\n\n<img src=\"$UPLOAD\" alt=\"A blue band\" width=\"240\" height=\"24\">", WorkItemState.CLOSED,
            listOf(HumanComment("Ana Example", "Checked on the demo.", "2026-02-05T10:00:00Z")),
        ),
        listOf(
            FamilyItem(101, "Describe the installation", "The steps to install the application.", WorkItemState.CLOSED),
            FamilyItem(102, "List the known limits", "", WorkItemState.OPEN, listOf(HumanComment("Ben Example", "Two limits so far.", "2026-02-06T15:30:00Z"))),
        ),
    )

    fun fake(token: String = TOKEN): FakeGitLab = FakeGitLab(token).apply {
        addProject(PROJECT, workItems, milestones, members, unborne)
        setFamily(PROJECT, family)
        // The same family as the hierarchy of the project reads it, and one item of the backlog under another.
        for (task in family.children) addTask(PROJECT, HierarchyItem(task.number, family.parent.number, task.title, task.state))
        setNotes(PROJECT, family.parent.number, *family.parent.comments.map { it to false }.toTypedArray())
        setParent(PROJECT, 3, 2)
        addUpload(PROJECT, UPLOAD, PIXEL.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
    }

    /** The upload reference of the image of work item 1, for the PDF of a release note. */
    const val UPLOAD = "/uploads/0123456789abcdef0123456789abcdef/band.png"

    /** A PNG of one blue pixel, in hexadecimal. */
    private const val PIXEL =
        "89504e470d0a1a0a0000000d4948445200000001000000010802000000907753de0000" +
            "000c49444154789c6390f7ab0400017600e7b68f53560000000049454e44ae426082"
}
