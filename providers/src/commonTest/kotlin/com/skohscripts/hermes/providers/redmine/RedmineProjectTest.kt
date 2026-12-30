package com.skohscripts.hermes.providers.redmine

import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.RedmineChange
import com.skohscripts.hermes.conformance.RedmineIssue
import com.skohscripts.hermes.conformance.RedmineRelation
import com.skohscripts.hermes.conformance.RedmineVersion
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.writes
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val KEY = "key"
private const val API = "https://requests.example.org/tracker"

/** The Redmine connector of a whole project, over the synthetic one: never a real Redmine. */
class RedmineProjectTest {
    private val fake = FakeRedmine(KEY).apply {
        addProject("billing", 7)
        addProject("billing-api", 8, parent = 7)
        addProject("other", 9)
        versions += RedmineVersion(3, "2.0", project = 7, dueDate = "2026-05-01")
        versions += RedmineVersion(4, "API 1", project = 8, dueDate = "2026-06-01", status = "closed")
    }
    private val tracker = RedmineProject(API, "billing", { KEY }, redmineClient(fake))

    /** The second [n] of a day. */
    private fun at(n: Int) = "2026-03-01T${"${n / 3600}".padStart(2, '0')}:${"${n / 60 % 60}".padStart(2, '0')}:${"${n % 60}".padStart(2, '0')}Z"

    private fun issue(id: Long, updated: String = at(id.toInt()), subject: String = "Issue $id") = RedmineIssue(id, subject, updated, project = 7)

    /** Reads the pages that follow [place], [between] being done after each; gives what they held, by number, and the place to begin again from. */
    private suspend fun read(place: String? = null, between: (Int) -> Unit = {}): Pair<Map<Long, WorkItem>, String> {
        val items = mutableMapOf<Long, WorkItem>()
        var next = place
        var pages = 0
        do {
            val page = tracker.page(next)
            for (item in page.items) items[item.number] = item
            next = page.next
            between(++pages)
        } while (page.left > 0)
        return items to next
    }

    /** providers R58: an issue of the project, or of one under it, is a work item: its status, its priority, its tracker and its category are labels, its version is its milestone, and its status says whether it is closed. */
    @Test
    fun isAWorkItem() = runTest {
        fake.put(RedmineIssue(12, "Print the invoice", at(5), project = 7, description = "On two pages.", status = 2, priority = 3, category = "Paper", version = 3, assignee = "Léa Petit", createdOn = at(1), dueDate = "2026-04-02", parent = 13))
        // Opened again: Redmine keeps the day it was closed.
        fake.put(RedmineIssue(13, "Send the invoice", at(6), project = 8, version = 4, type = 2, author = "sam@example.org", createdOn = at(2), closedOn = at(4)))
        fake.put(RedmineIssue(14, "Lose the invoice", at(7), project = 7, status = 4, createdOn = at(3), closedOn = at(7)))
        fake.put(RedmineIssue(15, "Of another project", at(8), project = 9))
        assertEquals(
            listOf(
                WorkItem(
                    12, "Print the invoice", WorkItemState.OPEN, "$API/issues/12", "On two pages.", listOf("status:In progress", "priority:High", "type:Bug", "category:Paper"), "2.0", "2026-05-01",
                    listOf("Léa Petit"), "Ana Martin", at(1), at(5), dueDate = "2026-04-02", projectId = 7,
                ),
                WorkItem(13, "Send the invoice", WorkItemState.OPEN, "$API/issues/13", "", listOf("status:New", "priority:Normal", "type:Feature"), "API 1", "2026-06-01", author = "user 1", createdAt = at(2), updatedAt = at(6), projectId = 8),
                WorkItem(14, "Lose the invoice", WorkItemState.CLOSED, "$API/issues/14", "", listOf("status:Rejected", "priority:Normal", "type:Bug"), author = "Ana Martin", createdAt = at(3), updatedAt = at(7), closedAt = at(7), projectId = 7),
            ),
            tracker.workItems(),
        )
        assertEquals(tracker.workItems().first(), tracker.workItem(12))
        assertEquals(mapOf(12L to 13L), tracker.hierarchy().filter { it.parent != null }.associate { it.number to it.parent })
        assertEquals(listOf("2.0" to true, "API 1" to false), tracker.milestones(setOf(8)).map { it.title to it.open })
        assertIs<TrackerError.WorkItemNotFound>(assertFailsWith<TrackerException> { tracker.workItem(99) }.reason)
        assertEquals("project gone was not found (HTTP 404)", assertFailsWith<TrackerException> { RedmineProject(API, "gone", { KEY }, redmineClient(fake)).workItems() }.message)
    }

    /** providers R59: the issues are read by pages of 100, those changed last at the end, with how many are left, and the place where the last page ends gives what changed since. */
    @Test
    fun readsPageAfterPage() = runTest {
        for (id in 1L..250L) fake.put(issue(id, at(10_000 + id.toInt())))
        val left = mutableListOf<Int>()
        val (items, place) = read { left += it }
        assertEquals((1L..250L).toList(), items.keys.sorted())
        assertEquals(listOf(1, 2, 3), left)
        assertEquals(listOf(150, 100), listOf(tracker.page().left, tracker.count() - 150))
        assertTrue(fake.lists.filter { it.startsWith("/issues.json") }.all { "status_id=*" in it && "subproject_id=*" in it })

        fake.put(issue(7, at(20_000), subject = "Changed"))
        fake.put(issue(251, at(20_001)))
        fake.delete(8)
        val (since) = read(place)
        assertEquals("Changed", since.getValue(7).title)
        assertTrue(251L in since)
        assertEquals(250, tracker.count())
        assertEquals(0, RedmineProject(API, "other", { KEY }, redmineClient(fake)).page().let { it.items.size + it.left })
    }

    /** providers R59: what changes, is added or is deleted while the pages are read makes them lose nothing, and neither do hundreds of issues changed in the same second. */
    @Test
    fun losesNothingMeanwhile() = runTest {
        for (id in 1L..450L) fake.put(issue(id, if (id in 50L..380L) at(9_000) else at(id.toInt() * 40)))
        val (items) = read { page ->
            if (page == 1) {
                fake.delete(2)
                fake.put(issue(3, at(80_000), subject = "Changed"))
                fake.put(issue(451, at(80_001)))
            }
        }
        assertEquals((1L..451L).toSet(), items.keys)
        assertEquals("Changed", items.getValue(3).title)
    }

    /** providers R59: a server that does not give the issues in the order asked for is refused, as some would be lost without a word. */
    @Test
    fun refusesAnotherOrder() = runTest {
        val bodies = mapOf(
            "billing.json" to """{"project": {"id": 7}}""", "issue_statuses.json" to """{"issue_statuses": []}""",
            "issues.json" to """{"issues": [{"id": 1, "updated_on": "${at(2)}"}, {"id": 2, "updated_on": "${at(1)}"}], "total_count": 2}""",
        )
        val client = HttpClient(MockEngine { request -> respond(bodies.getValue(request.url.encodedPath.substringAfterLast('/')), HttpStatusCode.OK) })
        val refused = assertFailsWith<TrackerException> { RedmineProject(API, "billing", { KEY }, client).page() }
        assertEquals("unexpected answer from the tracker: the issues of billing are not in the order of their last change", refused.message)
    }

    /** providers R60: the connectors to one Redmine ask one thing at a time between them, and what a busy server says of when to come back is kept. */
    @Test
    fun asksOneThingAtATime() = runTest {
        fake.put(issue(1))
        var now = 0
        var most = 0
        val client = HttpClient(MockEngine { request ->
            most = maxOf(most, ++now)
            delay(10)
            now--
            val answer = fake.handle("GET", request.url.encodedPath, request.url.parameters.names().associateWith { request.url.parameters[it]!! }, KEY)
            respond(answer.body, HttpStatusCode.fromValue(answer.status))
        })
        val (project, requests) = RedmineProject(API, "billing", { KEY }, client) to RedmineTracker(API, KEY, client)
        listOf(async { project.workItems() }, async { project.count() }, async { requests.request(1) }).awaitAll()
        assertEquals(1, most)

        for ((status, seconds) in listOf(429 to "120", 503 to "120", 429 to null)) {
            val busy = HttpClient(MockEngine { respond("", HttpStatusCode.fromValue(status), if (seconds == null) headersOf() else headersOf("Retry-After", seconds)) })
            assertEquals(seconds?.toLong(), assertIs<TrackerError.LimitReached>(assertFailsWith<TrackerException> { RedmineProject(API, "billing", { KEY }, busy).count() }.reason).seconds)
        }
        val down = HttpClient(MockEngine { respond("", HttpStatusCode.ServiceUnavailable) })
        assertEquals("the tracker answered HTTP 503", assertFailsWith<TrackerException> { RedmineProject(API, "billing", { KEY }, down).count() }.message)
    }

    /** providers R60: a server that did not make a page in time is asked for a smaller one the next time. */
    @Test
    fun asksASlowServerForLess() = runTest {
        for (id in 1L..60L) fake.put(issue(id))
        val asked = mutableListOf<Int>()
        val client = HttpClient(MockEngine { request ->
            val limit = request.url.parameters["limit"]?.toInt()
            if (limit != null) asked += limit
            if (limit != null && limit > 50) throw HttpRequestTimeoutException(request)
            val answer = fake.handle("GET", request.url.encodedPath, request.url.parameters.names().associateWith { request.url.parameters[it]!! }, KEY)
            respond(answer.body, HttpStatusCode.fromValue(answer.status))
        })
        val slow = RedmineProject(API, "billing", { KEY }, client)
        assertIs<TrackerError.Unreachable>(assertFailsWith<TrackerException> { slow.page() }.reason)
        assertEquals(60, slow.workItems().size)
        assertEquals(listOf(100, 50, 50), asked)
    }

    /** providers R61: the journals of an issue say when its status, its priority, its tracker and its version changed, and its creation says what it held first. */
    @Test
    fun readsTheHistory() = runTest {
        fake.put(RedmineIssue(
            12, "Print the invoice", at(50), project = 7, status = 2, priority = 3, version = 3, createdOn = at(1),
            changes = listOf(RedmineChange(at(20), "status_id", 1, 2), RedmineChange(at(30), "fixed_version_id", null, 3), RedmineChange(at(40), "assigned_to_id", null, 5)),
        ))
        val history = tracker.histories(listOf(12), comments = false).getValue(12)
        assertEquals(
            listOf("+status:New ${at(1)}", "+priority:High ${at(1)}", "+type:Bug ${at(1)}", "-status:New ${at(20)}", "+status:In progress ${at(20)}"),
            history.labelEvents.map { (if (it.added) "+" else "-") + it.name + " " + it.createdAt },
        )
        assertEquals(listOf("2.0" to at(30)), history.milestoneEvents.map { it.name to it.createdAt })
        assertEquals(history.labelEvents, tracker.labelEvents(12))
        assertEquals(history.milestoneEvents, tracker.milestoneEvents(12))
    }

    /** providers R58, R62: the connector of a project writes the links alone: no other field of an issue, whatever is asked, and no description without what guards it. */
    @Test
    fun writesNothingElse() = runTest {
        fake.put(issue(1))
        assertTrue(!tracker.writes)
        assertTrue(Capability.DESCRIPTION_WRITES !in tracker.capabilities)
        fun refusal(what: suspend () -> Unit): suspend () -> String? = { assertFailsWith<TrackerException> { what() }.message }
        assertEquals("the tracker does not support description writes", refusal { tracker.update(1, WorkItemChange(description = "x")) }())
        for (change in listOf(WorkItemChange(open = false), WorkItemChange(description = "x", milestoneId = 3), WorkItemChange(assigneeIds = listOf(1)), WorkItemChange()))
            assertEquals("the tracker does not support writes", refusal { writing.update(1, change) }(), "$change")
        assertEquals("the tracker does not support writes", refusal { writing.removeLink(1, 1) }())
        assertEquals("the tracker does not support comments", refusal { tracker.comments(1) }())
        assertEquals(0, fake.writeAttempts)
    }

    private val copies = mutableListOf<Pair<String, String>>()
    private val writing = RedmineProject(API, "billing", { KEY }, redmineClient(fake), descriptionWrites = DescriptionWrites(Markers("<!-- S -->", "<!-- /S -->"), listOf("Blocked by")) { id, old -> copies += id to old })

    /** providers R62: the relations come with the issues, each as what it is for the issue that holds it, whichever end the server names first; one of another kind is a relation too. */
    @Test
    fun readsTheRelations() = runTest {
        for (id in 1L..5L) fake.put(issue(id))
        fake.relations += listOf(RedmineRelation(1, 2, "blocks"), RedmineRelation(3, 1), RedmineRelation(4, 1, "duplicates"))
        fun at(vararg numbers: Long) = numbers.map { LinkedItem("$API/issues/$it") }
        val links = listOf(NativeLinks(1, blocks = at(2), relatesTo = at(3, 4)), NativeLinks(2, blockedBy = at(1)), NativeLinks(3, relatesTo = at(1)), NativeLinks(4, relatesTo = at(1)))
        assertEquals(links, tracker.page().links)
        assertEquals(links, tracker.nativeLinks())
        assertEquals(listOf(Link(1, 2, null, LinkType.BLOCKS), Link(2, 3, null, LinkType.RELATES_TO), Link(3, 4, null, LinkType.RELATES_TO)), tracker.links(1))
        assertEquals(listOf(Link(1, 1, null, LinkType.IS_BLOCKED_BY)), tracker.links(2))
        assertEquals(emptyList(), tracker.links(5))
    }

    /** providers R62: two issues are related, or one blocks the other, by a relation; the description is guarded, and a copy of the one before is kept; a role that may not write sends nothing. */
    @Test
    fun writesTheLinks() = runTest {
        for (id in 1L..3L) fake.put(issue(id).copy(description = "Goal !plan.png!"))
        writing.linkTo(1, "billing", 2, blocks = false)
        writing.linkTo(1, "billing", 3, blocks = true)
        assertEquals(listOf(RedmineRelation(1, 2, "relates"), RedmineRelation(3, 1, "blocks")), fake.relations)
        // Redmine refuses a second relation between two issues.
        assertIs<TrackerError.HttpStatus>(assertFailsWith<TrackerException> { writing.linkTo(2, "billing", 1, blocks = false) }.reason)

        assertEquals("Goal !plan.png!\n\nRelated", writing.update(1, WorkItemChange(description = "Goal !plan.png!\n\nRelated")).description)
        assertEquals("Goal !plan.png!\n\nRelated", fake.description(1))
        assertEquals(listOf("1" to "Goal !plan.png!"), copies)
        val sent = fake.writeAttempts
        assertFailsWith<TrackerException> { writing.update(1, WorkItemChange(description = "Goal\n\nRelated")) }
        withContext(CurrentRole(setOf("project.view"))) {
            assertFailsWith<TrackerException> { writing.linkTo(2, "billing", 3, blocks = false) }
            assertFailsWith<TrackerException> { writing.update(2, WorkItemChange(description = "Goal !plan.png! x")) }
        }
        assertEquals(sent, fake.writeAttempts)
        assertEquals(1, copies.size)
    }
}
