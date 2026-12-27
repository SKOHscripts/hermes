package com.skohscripts.hermes.providers.github

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.conformance.GitHubIssue
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.MentionKind
import com.skohscripts.hermes.core.learning.mentioning
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.runSettings
import com.skohscripts.hermes.providers.workItemLink
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Clock

private const val API = "https://api.github.com"
private const val PROJECT = "example/app"
private const val TOKEN = "github_pat_RECOGNISABLE-test-token"

/** [fake] in memory behind Ktor's MockEngine: no socket; [seen] receives each request. */
internal fun gitHubClient(fake: FakeGitHub, seen: (HttpRequestData) -> Unit = {}) = HttpClient(
    MockEngine { request ->
        seen(request)
        val answer = fake.handle(request.method.value, request.url.encodedPath, request.headers["Authorization"], (request.body as? TextContent)?.text)
        val headers = HeadersBuilder().apply { answer.headers.forEach { (name, value) -> append(name, value) } }.build()
        respond(answer.body, HttpStatusCode.fromValue(answer.status), headers)
    },
)

class GitHubTrackerTest {
    private val fake = FakeGitHub(TOKEN)
    private val requests = mutableListOf<HttpRequestData>()
    private val client = gitHubClient(fake) { requests += it }

    private fun tracker(project: String = PROJECT, apiUrl: String = API, token: String = TOKEN) = GitHubTracker(apiUrl, project, token, client)

    /** A connector whose every request gets [body], with [status] and [headers]. */
    private fun answering(body: String, status: Int = 200, vararg headers: Pair<String, String>) = GitHubTracker(
        API, PROJECT, TOKEN,
        HttpClient(MockEngine { respond(body, HttpStatusCode.fromValue(status), headersOf(*headers.map { (name, value) -> name to listOf(value) }.toTypedArray())) }),
    )

    private fun item(number: Long, title: String = "Item $number", state: WorkItemState = WorkItemState.OPEN, description: String = "") =
        WorkItem(number, title, state, "https://github.com/example/app/issues/$number", description, projectId = 7)

    private suspend fun failure(read: suspend () -> Any) = assertFailsWith<TrackerException> { read() }

    /** providers R34: every issue, page after page, sorted by number, with its fields and without the pull requests; an issue without any optional field decodes. */
    @Test
    fun readsTheIssuesOfARepository() = runTest {
        val full = WorkItem(
            1, "Export", WorkItemState.CLOSED, "https://github.com/example/app/issues/1", "The body", listOf("type: feature", "domain: export"), "v1.0", "2026-06-30",
            listOf("ana", "sam"), "lee", "2026-01-02T08:00:00Z", "2026-02-03T09:00:00Z", "2026-02-03T08:59:00Z", commentCount = 3, projectId = 7,
        )
        val items = (2L..120L).map { item(it) }
        fake.addRepository(PROJECT, 7, items.reversed() + full)
        fake.addPullRequest(GitHubIssue(PROJECT, 50))

        assertEquals(listOf(full) + items.filter { it.number != 50L }, tracker().workItems())
        assertEquals(listOf("Items", "Items"), fake.queries)
        assertEquals(full, tracker().workItem(1))
        assertEquals(item(2), tracker().workItem(2))
        // Closed without being done: not planned or a duplicate, and no longer once reopened (product R12).
        for ((reason, notDelivered) in listOf("NOT_PLANNED" to true, "DUPLICATE" to true, "COMPLETED" to false)) {
            fake.setReason(GitHubIssue(PROJECT, 1), reason)
            assertEquals(notDelivered, tracker().workItem(1).notDelivered, reason)
        }
        fake.setReason(GitHubIssue(PROJECT, 2), "NOT_PLANNED")
        assertEquals(false, tracker().workItem(2).notDelivered)
        assertEquals("work item #50 was not found (HTTP 404)", failure { tracker().workItem(50) }.message)

        fake.fault = Fault.EndlessPages
        assertEquals("more than 10,000 work items: not supported by this version", failure { tracker().workItems() }.message)
    }

    /** providers R34: a link names a work item when it is that of an issue of the repository, or of a followed one for the mentions; never a pull request, another repository or a request. */
    @Test
    fun readsTheLinksOfItsRepository() {
        val settings = DeliveryTrackerSettings("github", API, PROJECT)
        val text = "See https://github.com/Example/App/issues/2#issuecomment-1, https://github.com/example/app/pull/3, " +
            "https://github.com/example/lib/issues/4, https://github.com/example/app-old/issues/5 and https://requests.example.org/issues/6"
        assertEquals(listOf("2"), settings.workItemLink.findAll(text).map { it.groupValues[1] }.toList())

        val profile = Profile("app", deliveryTracker = settings, requestTracker = RequestTrackerSettings("redmine", "https://requests.example.org"))
        val followed = mentioning(PROJECT, setOf("example/lib"), settings.workItemLink(listOf("example/lib", PROJECT)), profile.requestLink)
        assertEquals(
            listOf(Triple(MentionKind.WORK_ITEM, PROJECT, 2L), Triple(MentionKind.WORK_ITEM, "example/lib", 4L), Triple(MentionKind.REQUEST, "", 6L)),
            followed(1, text.replace("Example/App", PROJECT)).map { Triple(it.kind, it.project, it.number) },
        )
    }

    /** dependencies R45: beside a repository, a link names a request when it is under an address of the profile, the one of its request tracker or the one that it writes, by either scheme and in any case; without an address, no link does. */
    @Test
    fun namesARequestByAnAddressOfTheProfile() {
        val text = "See https://github.com/example/lib/issues/4, http://Requests.example.org/issues/6 and https://desk.example.org/show?id=7"
        fun requests(tracker: String?, address: String?) = Profile(
            "app", deliveryTracker = DeliveryTrackerSettings("github", API, PROJECT), dependencies = runSettings.copy(requestAddress = address),
            requestTracker = tracker?.let { RequestTrackerSettings("redmine", it) },
        ).requestLink.findAll(text).map { it.groupValues[1] }.toList()
        val here = "https://requests.example.org"
        val desk = "http://desk.example.org/show?id={id}"
        assertEquals(listOf(listOf("6"), listOf("7"), listOf("6", "7"), emptyList()), listOf(requests(here, null), requests(null, desk), requests(here, desk), requests(null, null)))
    }

    /** providers R35: one query for each read, with the token, to the query endpoint of the configured address; tried again when the connection fails; a redirection is not followed. */
    @Test
    fun sendsQueriesOnly() = runTest {
        fake.addRepository(PROJECT, 7, listOf(item(1)))
        tracker().workItem(1)
        tracker(apiUrl = "https://github.example.org/api/v3").workItem(1)
        assertEquals(listOf("https://api.github.com/graphql", "https://github.example.org/api/graphql"), requests.map { it.url.toString() })
        for (request in requests) {
            assertEquals(HttpMethod.Post to "Bearer $TOKEN", request.method to request.headers["Authorization"])
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertTrue(body.getValue("query").jsonPrimitive.content.startsWith("query Item("))
            assertEquals("""{"owner":"example","name":"app","number":1}""", body.getValue("variables").toString())
        }

        var tries = 0
        val shaky = HttpClient(MockEngine { if (++tries < 3) throw IOException("connection refused") else respond("""{"data":{"repository":{"labels":{"nodes":[]}}}}""") })
        assertEquals(emptyList(), GitHubTracker(API, PROJECT, TOKEN, shaky).labels())
        assertEquals(3, tries)

        requests.clear()
        fake.fault = Fault.Redirect("https://elsewhere.example.org/graphql")
        assertTrue("https://elsewhere.example.org/graphql" in failure { tracker().workItem(1) }.message!!)
        assertEquals(1, requests.size)
    }

    /** providers R35: each failure has its message, whether GitHub says it by its status or in its answer; what the token may not see is left out of the rest. */
    @Test
    fun mapsEveryError() = runTest {
        fake.addRepository(PROJECT, 7, listOf(item(1)))
        assertEquals("the token was refused (HTTP 401)", failure { tracker(token = "another").workItems() }.message)
        val missing = failure { tracker("example/none").workItems() }
        assertEquals("project example/none was not found (HTTP 404)", missing.message)
        assertTrue("Could not resolve to a Repository" in (missing.description as ErrorDescription.Http).body)
        assertEquals("work item #9 was not found (HTTP 404)", failure { tracker().comments(9) }.message)

        val limit = "the tracker's limit of requests is reached: "
        val reset = "x-ratelimit-reset"
        val inTwoMinutes = "${Clock.System.now().epochSeconds + 90}"
        assertEquals("${limit}it answers again in 1 min", failure { answering("", 403, "retry-after" to "5").workItems() }.message)
        assertEquals("${limit}it answers again in 2 min", failure { answering("", 429, "retry-after" to "61").workItems() }.message)
        assertEquals("${limit}it answers again in 2 min", failure { answering("", 403, "x-ratelimit-remaining" to "0", reset to inTwoMinutes).workItems() }.message)
        assertEquals("${limit}it answers again in 1 min", failure { answering("", 403, "x-ratelimit-remaining" to "0", reset to "1").workItems() }.message)
        assertEquals("${limit}try again later", failure { answering("""{"message":"You have exceeded a secondary rate limit"}""", 403, "x-ratelimit-remaining" to "9", reset to inTwoMinutes).workItems() }.message)
        assertEquals(
            "${limit}it answers again in 2 min",
            failure { answering("""{"errors":[{"type":"RATE_LIMITED","message":"API rate limit exceeded"}]}""", 200, "x-ratelimit-remaining" to "0", reset to inTwoMinutes).workItems() }.message,
        )

        val denied = "access to $PROJECT is denied (HTTP 403)"
        assertEquals(denied, failure { answering("""{"message":"Resource not accessible"}""", 403).workItems() }.message)
        assertEquals(denied, failure { answering("""{"data":{"repository":null},"errors":[{"type":"FORBIDDEN","message":"sign in"}]}""").workItems() }.message)
        assertTrue("HTTP 502" in failure { answering("", 502).workItems() }.message!!)
        assertEquals(
            "unexpected answer from the tracker: the query endpoint answered: Something went wrong",
            failure { answering("""{"data":null,"errors":[{"message":"Something went wrong"}]}""").workItems() }.message,
        )
        for ((body, detail) in listOf("<html>" to "not an object", "{}" to "no repository")) {
            assertEquals("unexpected answer from the tracker: $detail", failure { answering(body).workItems() }.message)
        }
        assertTrue(failure { answering("{").workItems() }.message!!.startsWith("unexpected answer from the tracker: "))
        assertEquals(
            "unexpected answer from the tracker: no number",
            failure { answering("""{"data":{"repository":{"issues":{"nodes":[{"title":"x","state":"OPEN"}]}}}}""").workItems() }.message,
        )

        // A list of the repository that is not whole fails: a refresh would take what it hides for deleted.
        val forbidden = """"errors":[{"type":"FORBIDDEN","message":"no access"}]"""
        for (issues in listOf("""{"nodes":[null]}""", "null")) {
            assertEquals(denied, failure { answering("""{"data":{"repository":{"issues":$issues}},$forbidden}""").workItems() }.message)
            assertEquals("unexpected answer from the tracker: issues is not whole", failure { answering("""{"data":{"repository":{"issues":$issues}}}""").workItems() }.message)
        }
        assertEquals(denied, failure { answering("""{"data":{"repository":{"issue":null}},$forbidden}""").workItem(1) }.message)
        assertEquals(denied, failure { answering("""{"data":{"repository":{"issue":{"relatesTo":null}}},$forbidden}""").links(1) }.message)

        // The link to an issue that the token does not show is an empty place in the list, with an error beside.
        fake.addLink(GitHubIssue(PROJECT, 1), LinkType.IS_BLOCKED_BY, GitHubIssue("example/private", 4))
        assertEquals(emptyList(), tracker().links(1))
        val partial = """{"data":{"repository":{"issue":{"relatesTo":{"nodes":[null]},"blocking":{"nodes":[]},"blockedBy":{"nodes":[]}}}},$forbidden}"""
        assertEquals(emptyList(), answering(partial).links(1))
    }

    /** providers R36: the labels, the milestones, the members, the links of each type and both histories, with the bounds of their lists. */
    @Test
    fun readsWhatSurroundsAnIssue() = runTest {
        val labels = listOf(Label(0, "type: feature", "#336699", true), Label(0, "deferred", "#cccccc", true))
        val milestones = listOf(Milestone(1, "v1.0", false, null, "2026-06-30", "First", "https://github.com/example/app/milestone/1"), Milestone(2, "v2.0", true))
        val members = listOf(Member(71, "ana", "Ana Example"), Member(72, "sam", ""))
        fake.addRepository(PROJECT, 7, listOf(item(1), item(2), item(3)), milestones, members, labels)
        fake.addRepository("example/lib", 8, listOf(WorkItem(5, "Library", WorkItemState.OPEN, "https://github.com/example/lib/issues/5")))
        assertEquals(labels, tracker().labels())
        assertEquals(milestones, tracker().milestones())
        assertEquals(members, tracker().members())

        fake.addLink(GitHubIssue(PROJECT, 1), LinkType.BLOCKS, GitHubIssue(PROJECT, 2))
        fake.addLink(GitHubIssue(PROJECT, 1), LinkType.RELATES_TO, GitHubIssue(PROJECT, 3))
        fake.addLink(GitHubIssue("example/lib", 5), LinkType.BLOCKS, GitHubIssue(PROJECT, 1))
        assertEquals(
            listOf(Link(70_000_003, 3, 7, LinkType.RELATES_TO), Link(70_000_002, 2, 7, LinkType.BLOCKS), Link(80_000_005, 5, 8, LinkType.IS_BLOCKED_BY)),
            tracker().links(1),
        )
        assertEquals(listOf(Link(70_000_001, 1, 7, LinkType.IS_BLOCKED_BY)), tracker().links(2))

        val labelled = (1..101).map { HistoryEvent(0, it % 2 == 1, "2026-01-01T00:00:${"$it".padStart(3, '0')}Z", "deferred") }
        val planned = listOf(HistoryEvent(0, true, "2026-01-02T00:00:00Z", "v1.0"), HistoryEvent(0, false, "2026-01-03T00:00:00Z", "v1.0"))
        fake.setHistory(GitHubIssue(PROJECT, 1), labelled, planned)
        assertEquals(labelled, tracker().labelEvents(1))
        assertEquals(planned, tracker().milestoneEvents(1))
        assertEquals(emptyList(), tracker().labelEvents(2))

        fake.fault = Fault.EndlessPages
        val bounds = listOf<Pair<String, suspend () -> Any>>(
            "1,000 labels" to { tracker().labels() },
            "100 milestones" to { tracker().milestones() },
            "100 members" to { tracker().members() },
            "100 links of work item #1" to { tracker().links(1) },
            "2,000 label events of work item #1" to { tracker().labelEvents(1) },
            "2,000 milestone events of work item #1" to { tracker().milestoneEvents(1) },
            "2,000 comments of work item #1" to { tracker().comments(1) },
            "100 children of work item #1" to { tracker().family(1) },
        )
        for ((bound, read) in bounds) assertEquals("more than $bound: not supported by this version", failure(read).message)
    }

    /** providers R37: the parents inside the repository, the last 20 comments of each issue without those of the bots, every comment of one, and a family. */
    @Test
    fun readsTheHierarchyAndTheComments() = runTest {
        fake.addRepository(PROJECT, 7, listOf(item(1, description = "Parent body"), item(2, state = WorkItemState.CLOSED), item(3), item(4)))
        fake.addRepository("example/lib", 8, listOf(WorkItem(5, "Library", WorkItemState.OPEN, "https://github.com/example/lib/issues/5")))
        fake.setParent(GitHubIssue(PROJECT, 2), GitHubIssue(PROJECT, 1))
        fake.setParent(GitHubIssue(PROJECT, 3), GitHubIssue("example/lib", 5))
        fake.setParent(GitHubIssue("example/lib", 5), GitHubIssue(PROJECT, 1))
        assertEquals(
            listOf(1L to null, 2L to 1L, 3L to null, 4L to null).map { (number, parent) ->
                HierarchyItem(number, parent, "Item $number", if (number == 2L) WorkItemState.CLOSED else WorkItemState.OPEN, "https://github.com/example/app/issues/$number")
            },
            tracker().hierarchy(),
        )

        fun said(day: Int, author: String = "Ana") = HumanComment(author, "Comment $day", "2026-01-${"$day".padStart(2, '0')}T08:00:00Z")
        val gone = said(2, author = "")
        fake.setComments(GitHubIssue(PROJECT, 1), said(1) to false, gone to false, said(3, "release-bot") to true)
        fake.setComments(GitHubIssue(PROJECT, 2), *(1..25).map { said(it) to false }.toTypedArray())
        assertEquals(
            mapOf(
                1L to RecentComments(listOf(said(1), gone)),
                2L to RecentComments((6..25).map { said(it) }, "2026-01-06T08:00:00Z"),
                3L to RecentComments(emptyList()),
                4L to RecentComments(emptyList()),
            ),
            tracker().recentComments(),
        )
        assertEquals((1..3).map { Comment("Comment $it") }, tracker().comments(1))
        assertEquals(25, tracker().comments(2).size)

        fake.setComments(GitHubIssue(PROJECT, 2), said(4) to false)
        assertEquals(
            WorkItemFamily(
                FamilyItem(1, "Item 1", "Parent body", WorkItemState.OPEN, listOf(said(1), gone)),
                listOf(FamilyItem(2, "Item 2", "", WorkItemState.CLOSED, listOf(said(4)))),
            ),
            tracker().family(1),
        )
    }

    /** providers R38: the capabilities say that it only reads, and each write, or the read of a file, fails before any request. */
    @Test
    fun refusesEveryWrite() = runTest {
        val tracker = tracker()
        assertEquals(setOf(Capability.WRITES, Capability.DESCRIPTION_WRITES, Capability.START_DATES, Capability.RELATED_LINKS, Capability.ATTACHMENTS), Capability.entries.toSet() - tracker.capabilities)
        val writes = listOf<suspend () -> Any>(
            { tracker.update(1, WorkItemChange(description = "x")) }, { tracker.update(1, WorkItemChange(open = false)) }, { tracker.addComment(1, "x") },
            { tracker.addLink(1, 2, LinkType.BLOCKS) }, { tracker.removeLink(1, 2) },
            { tracker.createMilestone(MilestoneChange(title = "v2")) }, { tracker.updateMilestone(1, MilestoneChange(title = "v2")) },
            { tracker.createLabel("a", "#000000") }, { tracker.renameLabel("a", "b") }, { tracker.deleteLabel("a") },
        )
        for (write in writes) assertEquals("the tracker does not support writes", failure(write).message)
        assertEquals("the tracker does not support attachments", failure { tracker.attachment("https://github.com/user-attachments/assets/1") }.message)
        assertEquals(emptyList(), requests)
    }
}