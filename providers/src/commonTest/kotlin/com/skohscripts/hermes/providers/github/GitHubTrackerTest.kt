package com.skohscripts.hermes.providers.github

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.conformance.GitHubIssue
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.learning.MentionKind
import com.skohscripts.hermes.core.learning.mentioning
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.runSettings
import com.skohscripts.hermes.providers.sayingTo
import com.skohscripts.hermes.providers.workItemLink
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.DurationUnit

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
        HttpClient(MockEngine { respond(body, HttpStatusCode.fromValue(status), headersOf(*headers.map { (name, value) -> name to listOf(value) }.toTypedArray())) }) { sayingTo(said) },
    )

    /** What the error output is told. */
    private val said = mutableListOf<String>()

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

    /** providers R1: the assignees come with their displayed names (product R32), in the same query; one that may be an e-mail address is left out, and no query asks for an address, nor does what is read hold the one that comes with an answer. */
    @Test
    fun readsTheNamesOfTheAssignees() = runTest {
        val item = item(1).copy(assignees = listOf("ana", "sam", "kim"), author = "zoe", assigneeNames = mapOf("ana" to "Ana Martin", "sam" to "sam@example.org"))
        fake.addRepository(PROJECT, 7, listOf(item), members = listOf(Member(3, "ana", "Ana Martin")))
        val read = tracker().workItems().single()
        assertEquals(item.copy(assigneeNames = mapOf("ana" to "Ana Martin")), read)
        assertEquals(listOf("Items"), fake.queries)
        assertTrue("@" !in "$read", "$read")
        tracker().members()
        tracker().recentComments()
        tracker().hierarchy()
        val asked = requests.map { (it.body as TextContent).text }
        assertTrue("assignees(first: 20) { nodes { login name } }" in asked.first())
        assertEquals(emptyList(), asked.filter { "mail" in it })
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

    /** providers R35, R42: each failure has its message, whether GitHub says it by its status or in its answer, for a write too; what the token may not see is left out of the rest. */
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
        // On the clock of GitHub, half an hour before the end of its limit, whatever this machine's says.
        assertEquals("${limit}it answers again in 30 min", failure { answering("", 403, "x-ratelimit-remaining" to "0", reset to "1772355600", "date" to "Sun, 01 Mar 2026 08:30:00 GMT").workItems() }.message)
        assertEquals(
            "${limit}it answers again in 2 min",
            failure { answering("""{"errors":[{"type":"RATE_LIMITED","message":"API rate limit exceeded"}]}""", 200, "x-ratelimit-remaining" to "0", reset to inTwoMinutes).workItems() }.message,
        )

        val denied = "access to $PROJECT is denied (HTTP 403)"
        assertEquals(denied, failure { answering("""{"message":"Resource not accessible"}""", 403).workItems() }.message)
        assertEquals(denied, failure { answering("""{"data":{"repository":null},"errors":[{"type":"FORBIDDEN","message":"sign in"}]}""").workItems() }.message)
        assertTrue("HTTP 502" in failure { answering("", 502).workItems() }.message!!)
        suspend fun refused(body: String, status: Int, vararg headers: Pair<String, String>) = failure { answering(body, status, *headers).createLabel("a", "#000000") }.message
        assertEquals("the token was refused (HTTP 401)", refused("", 401))
        assertEquals(denied, refused("""{"message":"Resource not accessible by personal access token"}""", 403))
        assertEquals("${limit}it answers again in 2 min", refused("", 403, "retry-after" to "61"))
        assertEquals("the tracker answered HTTP 404", refused("""{"message":"Not Found"}""", 404))
        assertEquals("unexpected answer from the tracker: not an object", refused("[]", 201))
        assertEquals("the tracker has no token, give it on the page \"Settings\"", failure { tracker(token = "").createLabel("a", "#000000") }.message)
        assertEquals(
            "unexpected answer from the tracker: the query endpoint answered: Something went wrong",
            failure { answering("""{"data":null,"errors":[{"message":"Something went wrong"}]}""").workItems() }.message,
        )
        for ((body, what) in listOf("<html>" to "a web page", "[]" to "not an object", "{}" to "no repository", "{" to "it cannot be read")) {
            assertEquals("unexpected answer from the tracker: $what", failure { answering(body).workItems() }.message)
        }
        // The words of the decoder, for the last one, go to the error output alone.
        assertTrue(said.single().startsWith("unexpected answer from the tracker: ") && "JSON" in said.single(), "$said")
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

    /**
     * providers R55, R57: one query gives the events and the comments of 50 work items, those that each gives alone; a
     * list of more than 100 goes on by its pages; one that GitHub no longer has, or with more than 2,000 events, is
     * left to be read alone, and the others stay.
     */
    @Test
    fun readsManyHistoriesInOneQuery() = runTest {
        fake.addRepository(PROJECT, 7, (1L..60L).map { item(it) })
        fun events(count: Int, name: String) = (0 until count).map { HistoryEvent(0, it % 2 == 0, "2026-01-01T10:${(it % 60).toString().padStart(2, '0')}:00Z", "$name$it") }
        fake.setHistory(GitHubIssue(PROJECT, 1), events(3, "doing"), events(2, "v"))
        fake.setHistory(GitHubIssue(PROJECT, 2), events(250, "doing"))
        fake.setHistory(GitHubIssue(PROJECT, 3), events(2_001, "doing"))
        fake.setComments(GitHubIssue(PROJECT, 1), HumanComment("Ana", "Hi", "2026-01-02T08:00:00Z") to false, HumanComment("bot", "Done", "2026-01-03T08:00:00Z") to true)

        val read = tracker().histories((1L..50L).toList() + 99, comments = true)

        assertEquals((1L..50L).toSet() - 3, read.keys)
        for (number in listOf(1L, 2L, 4L)) {
            assertEquals(tracker().milestoneEvents(number) to tracker().labelEvents(number), read.getValue(number).let { it.milestoneEvents to it.labelEvents }, "#$number")
        }
        assertEquals(tracker().family(1).parent.comments, read.getValue(1).comments)
        fake.queries.clear()
        assertNull(tracker().histories(listOf(1, 2), comments = false).getValue(1).comments)
        assertEquals(listOf("Histories", "LabelEvents", "LabelEvents"), fake.queries)
        assertEquals(emptyList(), fake.writes)
    }

    /**
     * providers R56: a query that GitHub refuses as too heavy is asked again for half as many, down to one, and the
     * number is kept; the limit of requests is not such a refusal.
     */
    @Test
    fun asksForFewerWhenTheQueryIsTooHeavy() = runTest {
        fake.addRepository(PROJECT, 7, (1L..60L).map { item(it) })
        fake.heaviest = 20
        val tracker = tracker()
        assertEquals(50, tracker.histories((1L..50L).toList(), comments = false).size)
        // 50 and 25 refused, then 12 at a time.
        assertEquals(7, fake.queries.size)
        fake.queries.clear()
        assertEquals(24, tracker.histories((1L..24L).toList(), comments = false).size)
        assertEquals(2, fake.queries.size)

        // No answer in time is such a refusal too.
        fake.heaviest = Int.MAX_VALUE
        var silent = 1
        val slow = GitHubTracker(API, PROJECT, TOKEN, HttpClient(
            MockEngine { request ->
                if (silent-- > 0) throw SocketTimeoutException("slow")
                respond(fake.handle(request.method.value, request.url.encodedPath, request.headers["Authorization"], (request.body as? TextContent)?.text).body)
            },
        ))
        fake.queries.clear()
        assertEquals(50, slow.histories((1L..50L).toList(), comments = false).size)
        assertEquals(2, fake.queries.size)

        // One work item refused too: the outage is not the size, nothing more is asked and the next call asks for 50 again.
        for (status in listOf(502, 504)) {
            val down = tracker()
            fake.fault = Fault.Status(status)
            requests.clear()
            assertEquals(emptyMap(), down.histories((1L..50L).toList(), comments = false), "$status")
            assertEquals(6, requests.size)
            fake.fault = null
            fake.queries.clear()
            assertEquals(50, down.histories((1L..50L).toList(), comments = false).size)
            assertEquals(1, fake.queries.size)
        }
        val limited = answering("""{"errors":[{"type":"RATE_LIMITED","message":"API rate limit exceeded"}]}""")
        assertEquals("the tracker's limit of requests is reached: try again later", failure { limited.histories(listOf(1), comments = false) }.message)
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

    /**
     * providers R50: the parent of each issue, its blockers and what it blocks, in the repository or in another, and the empty place of one
     * that the token may not see; an issue without any is left out, and more than 100 on a side are refused.
     */
    @Test
    fun readsTheNativeLinks() = runTest {
        fake.addRepository(PROJECT, 7, (1L..4L).map { item(it) })
        fake.addRepository("example/lib", 8, listOf(WorkItem(5, "Library", WorkItemState.CLOSED, "https://github.com/example/lib/issues/5")))
        fake.setParent(GitHubIssue(PROJECT, 2), GitHubIssue("example/lib", 5))
        fake.addLink(GitHubIssue(PROJECT, 1), LinkType.IS_BLOCKED_BY, GitHubIssue("example/lib", 5))
        fake.addLink(GitHubIssue(PROJECT, 1), LinkType.IS_BLOCKED_BY, GitHubIssue("example/private", 4))
        fake.addLink(GitHubIssue(PROJECT, 2), LinkType.BLOCKS, GitHubIssue(PROJECT, 3))
        fake.addLink(GitHubIssue(PROJECT, 4), LinkType.RELATES_TO, GitHubIssue(PROJECT, 1))
        val library = LinkedItem("https://github.com/example/lib/issues/5", "Library", WorkItemState.CLOSED)
        fun own(number: Int) = LinkedItem("https://github.com/example/app/issues/$number", "Item $number", WorkItemState.OPEN)
        assertEquals(
            listOf(
                NativeLinks(1, blockedBy = listOf(library, LinkedItem())),
                NativeLinks(2, library, blocks = listOf(own(3))),
                NativeLinks(3, blockedBy = listOf(own(2))),
            ),
            tracker().nativeLinks(),
        )
        assertEquals("NativeLinks", fake.queries.single())
        for (side in listOf("blockedBy", "blocking")) {
            val sides = listOf("blockedBy", "blocking").joinToString(",") { """"$it":{"pageInfo":{"hasNextPage":${it == side}},"nodes":[]}""" }
            val answer = """{"data":{"repository":{"issues":{"pageInfo":{"hasNextPage":false},"nodes":[{"number":3,"parent":null,$sides}]}}}}"""
            assertEquals("more than 100 links of work item #3: not supported by this version", failure { answering(answer).nativeLinks() }.message)
        }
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

    /** providers R38, R41, R54: GitHub offers every write and every capability but four; what needs one of these is refused before any request, and an empty start date asks for nothing. */
    @Test
    fun offersWhatGitHubHolds() = runTest {
        fake.addRepository(PROJECT, 7, listOf(item(1), item(2)), listOf(Milestone(1, "v1", true)))
        val tracker = tracker()
        assertEquals(setOf(Capability.RELATED_LINKS, Capability.START_DATES, Capability.ATTACHMENTS, Capability.MOVED_ITEMS), Capability.entries.toSet() - tracker.capabilities)
        assertEquals("the tracker does not support moved items", failure { tracker.movedItems() }.message)
        val lacking = "the tracker does not support "
        assertEquals("${lacking}attachments", failure { tracker.attachment("https://github.com/user-attachments/assets/1") }.message)
        assertEquals("${lacking}related links", failure { tracker.addLink(1, 2, LinkType.RELATES_TO) }.message)
        assertEquals("${lacking}start dates", failure { tracker.createMilestone(MilestoneChange("v2", "2026-03-01")) }.message)
        assertEquals("${lacking}start dates", failure { tracker.updateMilestone(1, MilestoneChange(startDate = "2026-03-01")) }.message)
        assertEquals(emptyList(), requests)
        tracker.updateMilestone(1, MilestoneChange("v1.1", startDate = ""))
        assertEquals("""{"title":"v1.1"}""", fake.writes.single().body.toString())
    }

    /** What each write of the connector asks, over the work items 1 and 2, the milestone 1 and the label "a/b: c" (providers R42). */
    private fun writes(tracker: GitHubTracker) = listOf<Pair<String, suspend () -> Any>>(
        "PATCH /issues/1" to { tracker.update(1, WorkItemChange(open = false)) },
        "POST /issues/1/dependencies/blocked_by" to { tracker.addLink(1, 2, LinkType.IS_BLOCKED_BY) },
        "DELETE /issues/1/dependencies/blocked_by/70000002" to { tracker.removeLink(1, 70_000_002) },
        "POST /issues/1/comments" to { tracker.addComment(1, "x") },
        "POST /milestones" to { tracker.createMilestone(MilestoneChange("v2")) },
        "PATCH /milestones/1" to { tracker.updateMilestone(1, MilestoneChange("v1.1")) },
        "POST /labels" to { tracker.createLabel("graphql", "#000000") },
        "PATCH /labels/a%2Fb%3A%20c" to { tracker.renameLabel("a/b: c", "a/b: d") },
        "DELETE /labels/graphql" to { tracker.deleteLabel("graphql") },
    )

    private fun FakeGitHub.addWritable() =
        addRepository(PROJECT, 7, listOf(item(1, description = "Line").copy(labels = listOf("a/b: c")), item(2)), listOf(Milestone(1, "v1", true)), listOf(Member(3, "ana", "Ana")), listOf(Label(0, "a/b: c", "#000000", true)))

    /** providers R42: each write is one request under the address of the repository, with the token, on github.com and on a server of one's own; it is sent once when the connection fails, and a redirection is not followed. */
    @Test
    fun writesUnderTheAddressOfItsRepository() = runTest {
        for (api in listOf(API, "https://github.example.org/api/v3")) {
            fake.addWritable()
            for ((expected, write) in writes(tracker(apiUrl = api))) {
                requests.clear()
                write()
                val sent = requests.single { it.url.encodedPath.substringAfterLast('/') != "graphql" || it.method != HttpMethod.Post }
                assertEquals(expected.replace(" /", " $api/repos/$PROJECT/"), "${sent.method.value} ${sent.url}")
                assertEquals("Bearer $TOKEN", sent.headers["Authorization"])
            }
        }
        assertEquals(18, fake.writes.size)

        val tried = mutableListOf<String>()
        val shaky = HttpClient(MockEngine { tried += it.method.value; throw IOException("connection refused") })
        assertEquals("cannot reach api.github.com: the connection failed", failure { GitHubTracker(API, PROJECT, TOKEN, shaky).createLabel("a", "#000000") }.message)
        assertEquals(listOf("POST"), tried)
        fake.fault = Fault.Redirect("https://api.github.com/repositories/7/labels")
        requests.clear()
        assertEquals("unexpected redirection to https://api.github.com/repositories/7/labels", failure { tracker().createLabel("a", "#000000") }.message)
        assertEquals(1, requests.size)
    }

    /** providers R42: every request that is not a query is a write for the role lock, whatever a label is called. */
    @Test
    fun locksEveryWriteItSends() = runTest {
        fake.addWritable()
        withContext(CurrentRole(emptySet())) {
            assertEquals(2, tracker().workItems().size)
            for ((name, write) in writes(tracker())) assertTrue(failure(write).message!!.startsWith("the current role may not write"), name)
        }
        assertEquals(emptyList(), fake.writes)
    }

    /** providers R43: a change is one request with its parts only, the labels as a whole list; the answer gives the work item; a pull request and a member that is not one send nothing. */
    @Test
    fun sendsAChangeInOneRequest() = runTest {
        val closed = item(3, state = WorkItemState.CLOSED).copy(closedAt = "2026-02-03T08:00:00Z", notDelivered = true)
        fake.addRepository(
            PROJECT, 7, listOf(item(1).copy(labels = listOf("Bug", "p: 1")), item(2), closed), listOf(Milestone(4, "v1", true, null, "2026-06-30")),
            listOf(Member(3, "ana", "Ana"), Member(5, "lee", "Lee")), listOf(Label(0, "Bug", "#000000", true), Label(0, "p: 1", "#000000", true)),
        )
        fake.setReason(GitHubIssue(PROJECT, 3), "NOT_PLANNED")
        fake.addPullRequest(GitHubIssue(PROJECT, 2))
        val tracker = tracker()
        suspend fun sent(number: Long, change: WorkItemChange): Pair<WorkItem, String> {
            fake.writes.clear()
            val answered = tracker.update(number, change)
            assertEquals(tracker.workItem(number), answered, "the answer is the issue as it is read afterwards")
            return answered to fake.writes.single().body.toString()
        }
        // GitHub answers the label it has, whatever the case asked, and creates the one it lacks.
        val (labelled, labels) = sent(1, WorkItemChange(addLabels = listOf("bug", "p: 2"), removeLabels = listOf("p: 1")))
        assertEquals(listOf("Bug", "p: 2") to """{"labels":["Bug","p: 2"]}""", labelled.labels to labels)
        val (set, body) = sent(1, WorkItemChange(milestoneId = 4, assigneeIds = listOf(5, 3), open = false))
        assertEquals("""{"milestone":4,"assignees":["ana","lee"],"state":"closed"}""", body)
        assertEquals(listOf("v1", "2026-06-30", listOf("ana", "lee"), WorkItemState.CLOSED, false), listOf(set.milestone, set.milestoneDueDate, set.assignees, set.state, set.notDelivered))
        assertEquals("""{"milestone":null,"assignees":[],"state":"open"}""", sent(1, WorkItemChange(milestoneId = 0, assigneeIds = emptyList(), open = true)).second)
        // One closed as not planned stays so when it is closed again, and is delivered no more than before.
        assertEquals(true, sent(3, WorkItemChange(open = false)).first.notDelivered)
        assertEquals(false, sent(3, WorkItemChange(open = true)).first.notDelivered)

        fake.writes.clear()
        assertEquals("work item #2 was not found (HTTP 404)", failure { tracker.update(2, WorkItemChange(open = false)) }.message)
        assertEquals("unexpected answer from the tracker: no member of $PROJECT has the ID 9", failure { tracker.update(1, WorkItemChange(assigneeIds = listOf(3, 9), open = false)) }.message)
        assertEquals(emptyList(), fake.writes)
    }

    /** providers R43: GitHub leaves out without a word what the token may not set: the change says it, and says nothing when the rest was all it asked. */
    @Test
    fun saysWhatGitHubLeavesOut() = runTest {
        fake.addRepository(PROJECT, 7, listOf(item(1).copy(labels = listOf("a"))), listOf(Milestone(4, "v1", true)), listOf(Member(3, "ana", "Ana")), listOf(Label(0, "a", "#000000", true)))
        fake.triages = false
        fun left(parts: String) = "unexpected answer from the tracker: GitHub did not set the $parts of work item #1, which the token may not do"
        assertEquals(left("labels, milestone, assignees"), failure { tracker().update(1, WorkItemChange(addLabels = listOf("b"), milestoneId = 4, assigneeIds = listOf(3))) }.message)
        assertEquals(left("labels"), failure { tracker().update(1, WorkItemChange(removeLabels = listOf("a"), milestoneId = 0, assigneeIds = emptyList())) }.message)
        assertEquals(WorkItemState.CLOSED, tracker().update(1, WorkItemChange(open = false)).state)
    }

    /** providers R43: a description is guarded against the live text, the files of GitHub included, and the live one is backed up; one refused sends nothing, and none is sent without the managed regions. */
    @Test
    fun guardsADescriptionAgainstTheLiveText() = runTest {
        val files = listOf(
            "https://github.com/user-attachments/assets/00000000-0000-4000-8000-000000000001", "https://github.com/user-attachments/files/12/plan.pdf",
            "https://github.com/example/app/assets/34/00000000-0000-4000-8000-000000000002", "https://github.com/example/app/files/56/old.zip", "https://user-images.githubusercontent.com/78/9-quay.png",
        )
        val read = files.joinToString("\r\n") { "See ![]($it)" } + "\r\nTeam line"
        fake.addRepository(PROJECT, 7, listOf(item(1, description = read)))
        val backups = mutableListOf<Pair<String, String>>()
        val tracker = GitHubTracker(API, PROJECT, TOKEN, client, DescriptionWrites(Markers("<!-- S -->", "<!-- E -->"), listOf("Blocked by")) { id, previous -> backups += id to previous })
        val refused = failure { tracker.update(1, WorkItemChange("Team line", open = false)) }.message!!
        assertTrue(
            refused.startsWith(
                "The description is not written, as it would lose content: attachments would disappear: " +
                    "00000000-0000-4000-8000-000000000001, 00000000-0000-4000-8000-000000000002, 9-quay.png, old.zip, plan.pdf; team lines would disappear: ",
            ),
            refused,
        )
        assertEquals(emptyList<Any>() to emptyList<Any>(), fake.writes to backups)
        val written = tracker.update(1, WorkItemChange("$read\nmore"))
        assertEquals("$read\nmore" to listOf("1" to read), written.description to backups)
        requests.clear()
        assertEquals("description writes need the managed regions of the profile", failure { tracker().update(1, WorkItemChange(read)) }.message)
        assertEquals(emptyList(), requests)
    }

    /** providers R44: a link is asked from the issue that is blocked, by the identifier of the other; a due date is noon of its day, or none; the labels and the milestones are followed by the issues; what is missing or taken is said. */
    @Test
    fun writesLinksMilestonesLabelsAndComments() = runTest {
        fake.addRepository(PROJECT, 7, listOf(item(1).copy(labels = listOf("a/b: c"), milestone = "v1"), item(2), item(3)), listOf(Milestone(1, "v1", true)), labels = listOf(Label(0, "a/b: c", "#112233", true)))
        val tracker = tracker()
        suspend fun sent(write: suspend () -> Any): String {
            fake.writes.clear()
            write()
            return fake.writes.single().let { "${it.method} ${it.path.substringAfter(PROJECT)} ${it.body}" }
        }
        fake.addLink(GitHubIssue(PROJECT, 1), LinkType.RELATES_TO, GitHubIssue(PROJECT, 2))
        assertEquals("""POST /issues/1/dependencies/blocked_by {"issue_id":70000002}""", sent { tracker.addLink(1, 2, LinkType.IS_BLOCKED_BY) })
        assertEquals("""POST /issues/3/dependencies/blocked_by {"issue_id":70000001}""", sent { tracker.addLink(1, 3, LinkType.BLOCKS) })
        assertEquals(listOf(LinkType.RELATES_TO to 2L, LinkType.BLOCKS to 3L, LinkType.IS_BLOCKED_BY to 2L), tracker.links(1).map { it.type to it.number })
        assertEquals("DELETE /issues/1/dependencies/blocked_by/70000002 null", sent { tracker.removeLink(1, tracker.links(1).first { it.type == LinkType.IS_BLOCKED_BY }.linkId) })
        assertEquals(listOf(LinkType.RELATES_TO to 2L, LinkType.BLOCKS to 3L), tracker.links(1).map { it.type to it.number })
        // Refused by GitHub: a link that is there, and an issue that does not exist.
        assertEquals("the tracker answered HTTP 422", failure { tracker.addLink(1, 3, LinkType.BLOCKS) }.message)
        assertEquals("work item #9 was not found (HTTP 404)", failure { tracker.addLink(1, 9, LinkType.IS_BLOCKED_BY) }.message)

        assertEquals("""POST /milestones {"title":"v2","due_on":"2026-09-30T12:00:00Z","description":"Second"}""", sent { tracker.createMilestone(MilestoneChange("v2", "", "2026-09-30", "Second")) })
        assertEquals("""POST /milestones {"title":"v3"}""", sent { tracker.createMilestone(MilestoneChange("v3", "", "", "")) })
        assertEquals("""PATCH /milestones/2 {"due_on":null,"description":"","state":"closed"}""", sent { tracker.updateMilestone(2, MilestoneChange(dueDate = "", description = "", open = false)) })
        assertEquals(listOf(Milestone(1, "v1", true), Milestone(2, "v2", false), Milestone(3, "v3", true)), tracker.milestones())
        assertEquals("the tracker answered HTTP 422", failure { tracker.createMilestone(MilestoneChange("v1")) }.message)
        assertEquals("milestone 9 was not found (HTTP 404)", failure { tracker.updateMilestone(9, MilestoneChange("x")) }.message)

        assertEquals(Label(0, "new", "#abcdef", true), tracker.createLabel("new", "#abcdef"))
        assertEquals("""POST /labels {"name":"other","color":"000000"}""", sent { tracker.createLabel("other", "#000000") })
        assertEquals("""PATCH /labels/a%2Fb%3A%20c {"new_name":"a/b: d"}""", sent { tracker.renameLabel("a/b: c", "a/b: d") })
        assertEquals(listOf("a/b: d"), tracker.workItem(1).labels)
        assertEquals("DELETE /labels/a%2Fb%3A%20d null", sent { tracker.deleteLabel("a/b: d") })
        assertEquals(emptyList(), tracker.workItem(1).labels)
        assertEquals("the tracker answered HTTP 422", failure { tracker.createLabel("New", "#000000") }.message)
        for (gone in listOf<suspend () -> Any>({ tracker.renameLabel("a", "b") }, { tracker.deleteLabel("a") })) assertEquals("label a was not found (HTTP 404)", failure(gone).message)

        assertEquals("""POST /issues/2/comments {"body":"Hi"}""", sent { tracker.addComment(2, "Hi") })
        assertEquals(listOf(Comment("Hi")), tracker.comments(2))
        assertEquals("work item #9 was not found (HTTP 404)", failure { tracker.addComment(9, "Hi") }.message)
    }

    /** providers R48: what the last answer to a query says is left of the limit, on the clock of GitHub; one that does not say it whole changes nothing, and a write has a limit of its own. */
    @Test
    fun knowsWhatIsLeftOfTheLimit() = runTest {
        val whole = mapOf("X-RateLimit-Limit" to "5000", "X-RateLimit-Remaining" to "4966", "X-RateLimit-Reset" to "1772355600", "Date" to "Sun, 01 Mar 2026 08:30:00 GMT")
        var headers = whole
        val tracker = GitHubTracker(API, PROJECT, TOKEN, HttpClient(MockEngine { respond("", HttpStatusCode.BadGateway, Headers.build { headers.forEach { (name, value) -> append(name, value) } }) }))
        /** The limit, what is left of it and the minutes until it starts again, once [ask] was answered. */
        suspend fun known(ask: suspend () -> Any = { tracker.workItems() }) =
            failure(ask).let { tracker.allowance?.run { Triple(limit, left, (until - Clock.System.now()).toDouble(DurationUnit.MINUTES).roundToInt()) } }

        assertNull(known { tracker.createLabel("a", "#000000") })
        assertEquals(Triple(5000L, 4966L, 30), known())
        for (missing in whole.keys - "Date") {
            headers = whole + ("X-RateLimit-Remaining" to "12") - missing
            assertEquals(Triple(5000L, 4966L, 30), known(), missing)
        }
        headers = whole + mapOf("X-RateLimit-Remaining" to "12", "X-RateLimit-Reset" to "${Clock.System.now().epochSeconds + 600}") - "Date"
        assertEquals(Triple(5000L, 12L, 10), known())
    }

    /** providers R45: after a write that GitHub refused for its limit, no other is sent, nor the read it needs, until the end it gave, one minute without one; a reading still is. */
    @Test
    fun sendsNothingUntilTheEndOfTheLimit() = runTest {
        for ((headers, minutes) in listOf(arrayOf("retry-after" to "90") to 2, emptyArray<Pair<String, String>>() to 1)) {
            var asked = 0
            val limited = GitHubTracker(API, PROJECT, TOKEN, HttpClient(MockEngine { asked++; respond("""{"message":"You have exceeded a secondary rate limit"}""", HttpStatusCode.Forbidden, headersOf(*headers.map { (name, value) -> name to listOf(value) }.toTypedArray())) }))
            failure { limited.createLabel("a", "#000000") }
            for (next in listOf<suspend () -> Any>({ limited.createLabel("b", "#000000") }, { limited.update(1, WorkItemChange(open = false)) }, { limited.addLink(1, 2, LinkType.IS_BLOCKED_BY) })) {
                assertEquals("the tracker's limit of requests is reached: it answers again in $minutes min" to 1, failure(next).message to asked)
            }
            failure { limited.labels() }
            assertEquals(2, asked)
        }
        // A limit whose end has come holds nothing back.
        var asked = 0
        val over = GitHubTracker(API, PROJECT, TOKEN, HttpClient(MockEngine { asked++; respond("", HttpStatusCode.TooManyRequests, headersOf("retry-after", "0")) }))
        repeat(2) { failure { over.createLabel("a", "#000000") } }
        assertEquals(2, asked)
    }
}
