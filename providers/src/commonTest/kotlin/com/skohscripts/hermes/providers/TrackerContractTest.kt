package com.skohscripts.hermes.providers

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.GitHubIssue
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Allowance
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.CurrentRole
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HeldTracker
import com.skohscripts.hermes.core.ReadHistory
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.providers.github.GitHubTracker
import com.skohscripts.hermes.providers.github.gitHubClient
import com.skohscripts.hermes.providers.gitlab.GitLabStub
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.respondOk
import io.ktor.http.Headers
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private const val API = "https://tracker.example.org/api/v4"
private const val PROJECT = "group/app"
private val MARKERS = Markers("<!-- STEERING:START -->", "<!-- STEERING:END -->")

/**
 * The abstraction tests (providers R16): each one runs on the GitLab connector, answered by [GitLabStub], on the GitHub
 * connector, answered by [FakeGitHub], and on the in-memory connector, from the same seed, and checks what the
 * capabilities of each allow.
 */
class TrackerContractTest {
    private val description = "Goal: ship the export\nKeep the old format\n$MARKERS_BLOCK"
    private val seed = listOf(
        item(3, "Third"),
        item(1, "First", description = description, author = "sam"),
        item(2, "Second", state = WorkItemState.CLOSED, closedAt = "2026-03-10T09:00:00.000Z"),
    )
    private val milestones = listOf(Milestone(4, "Release 1", true, "2026-03-01", "2026-06-30", "First release", "$WEB/milestones/4"))
    private val members = listOf(Member(7, "alex", "Alex Example"), Member(8, "sam", "Sam Example"))
    private val labels = listOf(Label(11, "type::feature", "#336699", true), Label(12, "shared", null, false))
    private val links = mapOf(1L to listOf(Link(21, 2, 1, LinkType.BLOCKS)))
    private val events = mapOf(1L to listOf(HistoryEvent(31, true, "2026-03-02T10:00:00.000Z", "Release 1")))

    /** Backups handed over, as (item, previous description). */
    private val backups = mutableListOf<Pair<String, String>>()
    private var backupFails = false
    private val writes = DescriptionWrites(MARKERS, listOf("Blocked by")) { id, previous ->
        if (backupFails) error("the store is full")
        backups += id to previous
    }

    /** The connectors, named, built from the seed; [regions] false builds them without managed regions. */
    private fun connectors(regions: Boolean = true): List<Pair<String, DeliveryTracker>> {
        val given = writes.takeIf { regions }
        val stub = GitLabStub(seed, labels, milestones, members, links, labelEvents = events, milestoneEvents = events)
        val seeded = Expected("github")
        val fake = FakeGitHub("token").apply {
            addRepository(PROJECT, 1, seeded.items, seeded.milestones, members, seeded.labels)
            addLink(GitHubIssue(PROJECT, 1), LinkType.BLOCKS, GitHubIssue(PROJECT, 2))
            setHistory(GitHubIssue(PROJECT, 1), seeded.events, seeded.events)
        }
        return listOf(
            "gitlab" to GitLabTracker(API, PROJECT, "token", stub.client, given),
            "in-memory" to InMemoryTracker(seed, milestones, members, given),
            "github" to GitHubTracker("https://api.github.com", PROJECT, "token", gitHubClient(fake), given),
        )
    }

    /** What a connector must read of the seed: all of it, or less what GitHub does not have (providers R34, R36). */
    private inner class Expected(name: String) {
        private val github = name == "github"
        val items = if (github) seed.map { it.copy(weight = null, projectId = 1) } else seed
        val milestones = this@TrackerContractTest.milestones.map { if (github) it.copy(startDate = null) else it }
        val labels = this@TrackerContractTest.labels.map { if (github) Label(0, it.name, it.color ?: "#cccccc", true) else it }
        val links = this@TrackerContractTest.links[1]!!.map { if (github) it.copy(linkId = 10_000_002) else it }
        val events = this@TrackerContractTest.events[1]!!.map { if (github) it.copy(id = 0) else it }
    }

    private suspend fun failure(block: suspend () -> Unit) = assertFailsWith<TrackerException> { block() }.message!!

    /** providers R1, R16, R34: every work item, sorted by number, with the fields it was seeded with. */
    @Test
    fun readsWorkItemsSortedByNumber() = runTest {
        for ((name, tracker) in connectors()) assertEquals(Expected(name).items.sortedBy { it.number }, tracker.workItems(), name)
    }

    /** providers R8, R16, R36, R55: one work item, an unknown one, and every read its capabilities declare. */
    @Test
    fun readsWhatItsCapabilitiesAllow() = runTest {
        for ((name, tracker) in connectors()) {
            val expected = Expected(name)
            assertEquals(expected.items[1], tracker.workItem(1), name)
            assertEquals("work item #99 was not found (HTTP 404)", failure { tracker.workItem(99) }, name)
            val capabilities = tracker.capabilities
            if (Capability.MILESTONES in capabilities) assertEquals(expected.milestones, tracker.milestones(), name)
            if (Capability.ASSIGNEES in capabilities) assertEquals(members, tracker.members(), name)
            if (Capability.LABELS in capabilities) assertEquals(expected.labels, tracker.labels(), name)
            if (Capability.LINKS in capabilities) assertEquals(expected.links, tracker.links(1), name)
            if (Capability.HISTORY in capabilities) {
                assertEquals(expected.events, tracker.labelEvents(1), name)
                assertEquals(expected.events, tracker.milestoneEvents(1), name)
            }
        }
    }

    /** providers R9, R16, R26, R41, R54: GitLab declares them all; an operation needing a missing capability fails before any change. */
    @Test
    fun refusesWhatItsCapabilitiesLack() = runTest {
        val declared = mapOf(
            "gitlab" to Capability.entries.toSet(),
            "in-memory" to setOf(Capability.WRITES, Capability.DESCRIPTION_WRITES, Capability.MILESTONES, Capability.START_DATES, Capability.ASSIGNEES),
            "github" to Capability.entries.toSet() - setOf(Capability.RELATED_LINKS, Capability.START_DATES, Capability.ATTACHMENTS, Capability.MOVED_ITEMS),
        )
        for ((name, tracker) in connectors()) {
            assertEquals(declared[name], tracker.capabilities, name)
            val missing = Capability.entries - tracker.capabilities
            if (Capability.ATTACHMENTS in missing) assertEquals("the tracker does not support attachments", failure { tracker.attachment("https://example.org/a.png") }, name)
            if (Capability.HIERARCHY in missing) assertEquals("the tracker does not support hierarchy", failure { tracker.family(1) }, name)
            if (Capability.HIERARCHY in missing) assertEquals("the tracker does not support hierarchy", failure { tracker.hierarchy() }, name)
            if (Capability.COMMENTS in missing) assertEquals("the tracker does not support comments", failure { tracker.recentComments() }, name)
            if (Capability.LABELS in missing) {
                assertEquals("the tracker does not support labels", failure { tracker.labels() }, name)
                assertEquals("the tracker does not support labels", failure { tracker.createLabel("a", "#000000") }, name)
                assertEquals("the tracker does not support labels", failure { tracker.renameLabel("a", "b") }, name)
                assertEquals("the tracker does not support labels", failure { tracker.deleteLabel("a") }, name)
                assertEquals("the tracker does not support labels", failure { tracker.labelEvents(1) }, name)
                val change = WorkItemChange(description = "x", addLabels = listOf("a"), milestoneId = 4)
                assertEquals("the tracker does not support labels", failure { tracker.update(1, change) }, name)
            }
            if (Capability.LINKS in missing) {
                for (operation in listOf<suspend () -> Unit>({ tracker.links(1) }, { tracker.nativeLinks() }, { tracker.addLink(1, 2, LinkType.RELATES_TO) }, { tracker.linkTo(1, "group/other", 2, blocks = true) }, { tracker.removeLink(1, 21) })) {
                    assertEquals("the tracker does not support links", failure(operation), name)
                }
            }
            if (Capability.RELATED_LINKS in missing && Capability.LINKS in tracker.capabilities) {
                assertEquals("the tracker does not support related links", failure { tracker.addLink(1, 3, LinkType.RELATES_TO) }, name)
                assertEquals("the tracker does not support related links", failure { tracker.linkTo(1, "group/other", 3, blocks = false) }, name)
            }
            if (Capability.START_DATES in missing) {
                assertEquals("the tracker does not support start dates", failure { tracker.createMilestone(MilestoneChange("v2", "2026-03-01")) }, name)
                assertEquals("the tracker does not support start dates", failure { tracker.updateMilestone(4, MilestoneChange(startDate = "2026-03-02")) }, name)
            }
            if (Capability.MOVED_ITEMS in missing) assertEquals("the tracker does not support moved items", failure { tracker.movedItems() }, name)
            if (Capability.HISTORY in missing) assertEquals("the tracker does not support history", failure { tracker.milestoneEvents(1) }, name)
            if (Capability.COMMENTS in missing) {
                assertEquals("the tracker does not support comments", failure { tracker.comments(1) }, name)
                assertEquals("the tracker does not support comments", failure { tracker.addComment(1, "x") }, name)
            }
            assertEquals(Expected(name).items[1], tracker.workItem(1), name)
            assertTrue(backups.isEmpty(), name)
        }
    }

    /** dry-run R1: in front of any connector, the lock refuses every write before the connector does anything, answers the reads, and is asked again at each write. */
    @Test
    fun holdsEveryWriteBack() = runTest {
        val refusal = "the dry run is on: nothing is written to the trackers"
        for ((name, tracker) in connectors()) {
            var on = true
            val held = HeldTracker(tracker) { on }
            val writes = listOf<suspend () -> Unit>(
                { held.update(1, WorkItemChange(description = "x", milestoneId = 4)) }, { held.update(1, WorkItemChange(open = false)) },
                { held.addLink(1, 2, LinkType.RELATES_TO) }, { held.linkTo(1, "group/other", 2, blocks = true) }, { held.removeLink(1, 21) },
                { held.createMilestone(MilestoneChange(title = "v2")) }, { held.updateMilestone(4, MilestoneChange(title = "v2")) },
                { held.createLabel("a", "#000000") }, { held.renameLabel("shared", "b") }, { held.deleteLabel("shared") }, { held.addComment(1, "x") },
            )
            for (write in writes) assertEquals(refusal, failure(write), name)
            assertEquals(tracker.capabilities, held.capabilities, name)
            val expected = Expected(name)
            assertEquals(expected.items.sortedBy { it.number } to expected.items[1], held.workItems() to held.workItem(1), name)
            assertEquals(expected.milestones to members, held.milestones() to held.members(), name)
            if (Capability.LABELS in held.capabilities) assertEquals(expected.labels to expected.links, held.labels() to held.links(1), name)
            if (Capability.HISTORY in held.capabilities) assertEquals(expected.events to expected.events, held.labelEvents(1) to held.milestoneEvents(1), name)
            // What a connector reads of several work items at once passes too (R55).
            val histories = mapOf(1L to ReadHistory(emptyList(), emptyList()))
            val many = object : DeliveryTracker by tracker {
                override suspend fun histories(numbers: List<Long>, comments: Boolean) = histories
            }
            assertEquals(histories to histories, HeldTracker(many) { on }.histories(listOf(1), false) to PlanningTracker(many).histories(listOf(1), false), name)
            // The reads that the stub does not answer: the family, which GitLab reads with a POST, the comments and a file.
            val family = WorkItemFamily(FamilyItem(1, "First", "", WorkItemState.OPEN))
            val others = HeldTracker(object : DeliveryTracker by tracker {
                override suspend fun family(number: Long) = family
                override suspend fun comments(number: Long) = emptyList<Comment>()
                override suspend fun attachment(url: String) = byteArrayOf(1)
                override suspend fun hierarchy() = listOf(HierarchyItem(2, 1))
                override suspend fun recentComments() = mapOf(1L to RecentComments(listOf(HumanComment("ana", "Hi"))))
                override suspend fun nativeLinks() = listOf(NativeLinks(2, LinkedItem("https://tracker.example.org/1")))
            }) { on }
            assertEquals(Triple(family, emptyList<Comment>(), 1), Triple(others.family(1), others.comments(1), others.attachment("https://example.org/a.png").size), name)
            assertEquals(listOf(HierarchyItem(2, 1)) to mapOf(1L to RecentComments(listOf(HumanComment("ana", "Hi")))), others.hierarchy() to others.recentComments(), name)
            assertEquals(listOf(NativeLinks(2, LinkedItem("https://tracker.example.org/1"))), others.nativeLinks(), name)
            assertTrue(backups.isEmpty(), name)

            on = false
            assertEquals("Release 1", held.update(1, WorkItemChange(milestoneId = 4)).milestone, name)
            on = true
            assertEquals(refusal, failure { held.update(1, WorkItemChange(milestoneId = 0)) }, name)
            assertEquals("Release 1", held.workItem(1).milestone, name)
        }
    }

    /** providers R48: what a tracker says is left of its limit is known through the lock of the dry run and through a plan; the in-memory one has no limit. */
    @Test
    fun saysWhatIsLeftThroughItsFronts() {
        val tracker = object : DeliveryTracker by InMemoryTracker(emptyList()) {
            override val allowance = Allowance(5000, 12, Instant.parse("2026-03-01T09:00:00Z"))
        }
        assertEquals(List(2) { tracker.allowance }, listOf(HeldTracker(tracker) { true }, PlanningTracker(tracker)).map { it.allowance })
        assertNull(InMemoryTracker(emptyList()).allowance)
    }

    /** providers R10, R16, R43: a milestone and assignees are set, read back, then removed with 0 and an empty list; a work item closed, then reopened, is back as it was. */
    @Test
    fun appliesAChange() = runTest {
        for ((name, tracker) in connectors()) {
            val seed = Expected(name).items
            val set = tracker.update(2, WorkItemChange(milestoneId = 4, assigneeIds = listOf(7, 8)))
            val expected = seed[2].copy(milestone = "Release 1", milestoneDueDate = "2026-06-30", assignees = listOf("alex", "sam"))
            assertEquals(expected, set, name)
            assertEquals(expected, tracker.workItem(2), name)
            assertEquals(seed[2], tracker.update(2, WorkItemChange(milestoneId = 0, assigneeIds = emptyList())), name)
            val closed = tracker.update(3, WorkItemChange(open = false))
            assertEquals(seed[0].copy(state = WorkItemState.CLOSED, closedAt = assertNotNull(closed.closedAt, name)), closed, name)
            assertEquals(closed, tracker.workItem(3), name)
            assertEquals(seed[0], tracker.update(3, WorkItemChange(open = true)), name)
            // One that is closed already keeps its date.
            assertEquals(seed[2], tracker.update(2, WorkItemChange(open = false)), name)
            if (Capability.LABELS in tracker.capabilities) {
                assertEquals(listOf("type::feature", "shared"), tracker.update(3, WorkItemChange(addLabels = listOf("type::feature", "shared"))).labels, name)
                assertEquals(listOf("type::feature"), tracker.update(3, WorkItemChange(removeLabels = listOf("shared"))).labels, name)
            }
        }
    }

    /** providers R25, R44: a milestone is created with the next ID, changed, read back and followed by the items that carry it; a missing one is named. */
    @Test
    fun createsAndChangesAMilestone() = runTest {
        for ((name, tracker) in connectors()) {
            assertEquals(Milestone(5, "Release 2", true, null, "2026-09-30", "Second"), tracker.createMilestone(MilestoneChange("Release 2", "", "2026-09-30", "Second")), name)
            assertEquals(listOf("Release 1", "Release 2"), tracker.milestones().map { it.title }, name)
            tracker.update(2, WorkItemChange(milestoneId = 4))
            val changed = tracker.updateMilestone(4, MilestoneChange("Release 1.1", "", "2026-07-15", "", open = false))
            assertEquals(milestones[0].copy(title = "Release 1.1", open = false, startDate = null, dueDate = "2026-07-15", description = ""), changed, name)
            assertEquals(changed, tracker.milestones().first(), name)
            assertEquals("Release 1.1" to "2026-07-15", tracker.workItem(2).let { it.milestone to it.milestoneDueDate }, name)
            // What a change does not give stays.
            assertEquals(changed.copy(open = true), tracker.updateMilestone(4, MilestoneChange(open = true)), name)
            assertEquals("milestone 99 was not found (HTTP 404)", failure { tracker.updateMilestone(99, MilestoneChange("x")) }, name)
        }
    }

    /** providers R12, R16, R43: an erased or a lost line is refused against the live text and nothing of the change is written. */
    @Test
    fun refusesADescriptionThatLosesContent() = runTest {
        for ((name, tracker) in connectors()) {
            val erased = failure { tracker.update(1, WorkItemChange(description = " ", milestoneId = 4)) }
            assertEquals("The description is not written, as it would lose content: the whole description would be erased", erased, name)
            val lost = failure { tracker.update(1, WorkItemChange(description = "Goal: ship the export\n$MARKERS_BLOCK")) }
            assertEquals("The description is not written, as it would lose content: team lines would disappear: \"Keep the old format\"", lost, name)
            assertEquals(Expected(name).items[1], tracker.workItem(1), name)
            assertTrue(backups.isEmpty(), name)
        }
        for ((name, tracker) in connectors(regions = false)) {
            assertEquals("description writes need the managed regions of the profile", failure { tracker.update(1, WorkItemChange(description = description)) }, name)
        }
    }

    /** providers R13, R16, R43: the live text is backed up when it changes, not when it stays, and a failed backup blocks nothing. */
    @Test
    fun backsUpThePreviousDescription() = runTest {
        for ((name, tracker) in connectors()) {
            backups.clear()
            backupFails = false
            val rewritten = description.replace("old block", "new block")
            assertEquals(rewritten, tracker.update(1, WorkItemChange(description = rewritten)).description, name)
            assertEquals(listOf("1" to description), backups, name)
            tracker.update(1, WorkItemChange(description = rewritten))
            assertEquals(1, backups.size, name)
            backupFails = true
            val third = rewritten.replace("new block", "third block")
            assertEquals(third, tracker.update(1, WorkItemChange(description = third)).description, name)
        }
    }

    /** providers R5: without a token, no request leaves for the tracker, whichever it is. */
    @Test
    fun asksNothingWithoutToken() = runTest {
        var asked = 0
        val client = HttpClient(MockEngine { asked++; respondOk() })
        for (tracker in listOf(GitLabTracker(API, PROJECT, "", client), GitHubTracker("https://api.github.com", PROJECT, "", client))) {
            assertEquals("the tracker has no token, give it on the page \"Settings\"", failure { tracker.workItems() })
        }
        assertEquals(0, asked)
    }

    /** providers R3, R5: a connector asks for its token at each request, so one that changes serves at once, and one that is refused sends nothing. */
    @Test
    fun asksForItsTokenAtEachRequest() = runTest {
        val sent = mutableListOf<String?>()
        val client = HttpClient(MockEngine { request -> sent += request.headers["PRIVATE-TOKEN"] ?: request.headers["Authorization"]; respondError(HttpStatusCode.Unauthorized) })
        var token = ""
        val given = { if (token == "later") throw TrackerException(TrackerError.TokenWaits()) else token }
        for (tracker in listOf(GitLabTracker(API, PROJECT, given, client), GitHubTracker("https://api.github.com", PROJECT, given, client))) {
            val answers = listOf("", "one", "two", "later").map { now -> token = now; failure { tracker.workItems() } }
            assertEquals(
                listOf("the tracker has no token, give it on the page \"Settings\"", "the token was refused (HTTP 401)", "the token was refused (HTTP 401)", "the token is stored, restart HERMES to use it"),
                answers,
            )
        }
        assertEquals(listOf<String?>("one", "two", "Bearer one", "Bearer two"), sent)
    }

    /** providers R5: a token that the header of a request cannot carry is refused before any request, by a sentence that holds nothing of it. */
    @Test
    fun sendsNoTokenThatARequestCannotCarry() = runTest {
        var asked = 0
        val client = HttpClient(MockEngine { asked++; respondOk() })
        for (inside in listOf("\r", "\n", "\u0000")) {
            val token = "left${inside}right"
            for (tracker in listOf(GitLabTracker(API, PROJECT, token, client), GitHubTracker("https://api.github.com", PROJECT, token, client))) {
                val refused = assertFailsWith<TrackerException> { tracker.workItems() }
                assertEquals("the token holds a line break or another character that a request cannot carry, copy it again", refused.message)
                assertNull(refused.cause)
                assertNull(refused.description)
            }
        }
        assertEquals(0, asked)
    }

    /** providers R14, R16, R42: a role lacking both capabilities is refused; one capability, or no role at all, passes. */
    @Test
    fun locksWritesTheRoleLacks() = runTest {
        val refusal = "the current role may not write to the tracker: it has none of the capabilities project.manage, " +
            "workItems.write. The personal token does not change this: the role is at fault."
        for ((name, tracker) in connectors()) {
            val seed = Expected(name).items
            for (role in listOf(setOf("links.write"), emptySet())) {
                withContext(CurrentRole(role)) {
                    assertEquals(seed[2], tracker.workItem(2), name) // reads pass
                    assertEquals(refusal, failure { tracker.update(2, WorkItemChange(milestoneId = 4)) }, name)
                    assertEquals(refusal, failure { tracker.update(2, WorkItemChange(open = true)) }, name)
                }
            }
            assertEquals(seed[2], tracker.workItem(2), name)
            withContext(CurrentRole(setOf("project.manage"))) { tracker.update(2, WorkItemChange(milestoneId = 4)) }
            assertEquals("Release 1", tracker.workItem(2).milestone, name)
            assertEquals(seed[2], tracker.update(2, WorkItemChange(milestoneId = 0)), name)
        }
    }

    private companion object {
        const val WEB = "https://tracker.example.org/group/app"
        val MARKERS_BLOCK = "<!-- STEERING:START -->\n| Steering | old block |\n<!-- STEERING:END -->"

        fun item(
            number: Long,
            title: String,
            state: WorkItemState = WorkItemState.OPEN,
            description: String = "",
            author: String? = null,
            closedAt: String? = null,
        ) = WorkItem(
            number, title, state, "$WEB/-/issues/$number", description,
            author = author, createdAt = "2026-03-0${number}T09:00:00.000Z", closedAt = closedAt, weight = number.toInt(),
            commentCount = 2,
        )
    }

    /**
     * providers R11: a work item is linked to one of another project, by the connector of its own: what blocks it, whose number is that of another
     * of its project, or what it is related to where the provider lets it. Both projects read the link, the write goes to the one, a plan refuses it,
     * and the errors name what the tracker does not find, or a link that is there already.
     */
    @Test
    fun linksToAnotherProject() = runTest {
        fun items(project: String, id: Long, address: String) = (1L..3L).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "$address/$it", projectId = id) }
        val gitLab = FakeGitLab("token").apply { for ((project, id) in listOf("group/app" to 5L, "group/lib" to 6L)) addProject(project, items(project, id, "https://gitlab.example.org/$project/-/issues"), emptyList()) }
        val gitHub = FakeGitHub("token").apply { for ((project, id) in listOf("group/app" to 5L, "group/lib" to 6L)) addRepository(project, id, items(project, id, "https://github.com/$project/issues")) }
        val client = HttpClient(MockEngine { request ->
            val answer = gitLab.handle(request.method.value, request.url.encodedPath, request.url.parameters.names().associateWith { request.url.parameters[it]!! }, request.headers["PRIVATE-TOKEN"], (request.body as? TextContent)?.text)
            respond(answer.body, HttpStatusCode.fromValue(answer.status), Headers.build { answer.headers.forEach { (name, value) -> append(name, value) } })
        })
        val connectors = listOf<Triple<String, (String) -> DeliveryTracker, () -> List<String>>>(
            Triple("gitlab", { GitLabTracker("https://gitlab.example.org/api/v4", it, "token", client) }, { gitLab.writes.map { it.path } }),
            Triple("github", { GitHubTracker("https://api.github.com", it, "token", gitHubClient(gitHub)) }, { gitHub.writes.map { it.path } }),
        )
        for ((name, tracker, writes) in connectors) {
            val app = tracker("group/app")
            val lib = tracker("group/lib")
            app.linkTo(1, "group/lib", 2, blocks = true)
            fun List<Link>.said() = map { Triple(it.type, it.projectId, it.number) }
            assertEquals(listOf(Triple(LinkType.IS_BLOCKED_BY, lib.workItem(2).projectId, 2L)), app.links(1).said(), name)
            assertEquals(listOf(Triple(LinkType.BLOCKS, app.workItem(1).projectId, 1L)), lib.links(2).said(), name)
            assertEquals(listOf(emptyList(), emptyList()), listOf(app.links(2), lib.links(1)), name)
            assertEquals(listOf(NativeLinks(1, blockedBy = listOf(LinkedItem(lib.workItem(2).webUrl, "Item 2", WorkItemState.OPEN)))), app.nativeLinks(), name)
            assertEquals(listOf(NativeLinks(2, blocks = listOf(LinkedItem(app.workItem(1).webUrl, "Item 1", WorkItemState.OPEN)))), lib.nativeLinks(), name)
            if (Capability.RELATED_LINKS in app.capabilities) {
                app.linkTo(3, "group/lib", 3, blocks = false)
                assertEquals(listOf(Triple(LinkType.RELATES_TO, lib.workItem(3).projectId, 3L)), app.links(3).said(), name)
                assertEquals(listOf(app.workItem(3).webUrl), lib.nativeLinks().single { it.number == 3L }.relatesTo.map { it.url }, name)
            }
            assertTrue(writes().isNotEmpty() && writes().none { "lib" in it }, "$name ${writes()}")
            val sent = writes().size
            assertEquals("the tracker answered HTTP ${if (name == "github") 422 else 409}", failure { app.linkTo(1, "group/lib", 2, blocks = true) }, name)
            assertTrue("was not found (HTTP 404)" in failure { app.linkTo(1, "group/lib", 99, blocks = true) }, name)
            assertEquals("project group/none was not found (HTTP 404)", failure { app.linkTo(1, "group/none", 1, blocks = true) }, name)
            assertFailsWith<UnsupportedOperationException>(name) { PlanningTracker(app).linkTo(2, "group/lib", 1, blocks = true) }
            assertEquals(sent, writes().size, name)
        }
    }
}
