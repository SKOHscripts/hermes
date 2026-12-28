package com.skohscripts.hermes.providers

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.PlanningTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.RequestContextSettings
import com.skohscripts.hermes.core.dependencies.RequestInfo
import com.skohscripts.hermes.core.dependencies.DependencyRun
import com.skohscripts.hermes.core.dependencies.RunPlan
import com.skohscripts.hermes.core.dependencies.RunText
import com.skohscripts.hermes.core.dependencies.RunTextKind
import com.skohscripts.hermes.core.dependencies.RunStep
import com.skohscripts.hermes.core.dependencies.RunWrite
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.syncedBlockers
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.LinkedTracker
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.crossLinks
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.MustHaveSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.RequestTrackerSettings
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.hermes.core.robot.linksAround
import com.skohscripts.hermes.providers.gitlab.GitLabStub
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val API = "https://tracker.example.org/api/v4"
private const val PROJECT = "group/app"
private val LINK = GitLabTracker.WORK_ITEM_LINK

/** The link to a request beside GitLab, whose text the learning base keeps (dependencies § Decisions). */
internal val REQUEST_LINK = Regex("/issues/(\\d+)")

/** The dependency settings of the run tests: invented texts, labels and markers. */
internal val runSettings = DependencySettings(
    headings = listOf("Blocked by"),
    columns = listOf("Blocker", "Source", "Version", "Status", "Blocking"),
    workItemSource = "Tracker",
    requestSource = "Request",
    liftedWords = listOf("lifted"),
    blockingWord = "**blocking**",
    openWord = "open",
    developmentFinishedWord = "development finished",
    closedWord = "closed",
    help = "_Add a work item number or a request link here._",
    tableMarkers = MarkerSettings("<!-- BLOCKERS:START -->", "<!-- BLOCKERS:END -->"),
    syncMarker = "<!-- BLOCKERS:SYNC {ids} -->",
    contextMarkers = MarkerSettings("<!-- BLOCKERS:CONTEXT {id} -->", "<!-- BLOCKERS:CONTEXT:END -->"),
    steeringMarkers = MarkerSettings("<!-- STEERING:START -->", "<!-- STEERING:END -->"),
    nearFinalStates = listOf("state::review"),
    workflowStates = listOf("state::ready", "state::doing", "state::review", "state::blocked"),
    blockedLabel = "state::blocked",
    fallbackState = "state::ready",
    priorityScale = listOf("priority::1", "priority::2", "priority::3", "priority::4"),
    releaseSuffix = " - maintenance",
    themes = ThemeSettings("theme:", ":"),
    mustHave = MustHaveSettings("scope::must-have", "Backlog"),
)

/**
 * The dependency run (dependencies R15 to R24) on the GitLab connector, answered by [GitLabStub], and on the in-memory
 * connector, with invented items of one project (ID 1).
 */
class DependencyRunTest {
    private val settings = runSettings
    private val quiet = settings.copy(blockedLabel = null, themes = null, mustHave = null)
    private val format = settings.sectionFormat(LINK, REQUEST_LINK)
    private val writes = DescriptionWrites(Markers("<!-- STEERING:START -->", "<!-- STEERING:END -->"), settings.headings) { _, _ -> }
    private val milestones = listOf(
        Milestone(40, "Backlog", true),
        Milestone(41, "v3.0 - maintenance", true),
        Milestone(42, "v2.0 - maintenance", true),
        Milestone(43, "v4.0 - maintenance", true),
    )

    private fun item(number: Long, description: String = "", labels: List<String> = emptyList(), milestone: String? = null, open: Boolean = true) =
        WorkItem(
            number, "Item $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://tracker.example.org/$PROJECT/-/issues/$number",
            description, labels, milestone, projectId = 1,
        )

    private fun section(vararg blockers: String) = "Goal of the item\n\n## Blocked by\n\n" + blockers.joinToString(" ")

    private fun stub(vararg items: WorkItem, links: Map<Long, List<Link>> = emptyMap()) = GitLabStub(items.toList(), milestones = milestones, links = links)

    private fun gitlab(stub: GitLabStub, plan: MutableList<PlannedWrite>? = null) = GitLabTracker(API, PROJECT, "token", stub.client, writes, plan = plan)

    /** The GitLab connector on the synthetic tracker, which has labels, milestones and links. */
    private fun gitlab(fake: FakeGitLab) = GitLabTracker(
        API, PROJECT, "token",
        HttpClient(
            MockEngine { request ->
                val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
                val answer = fake.handle(request.method.value, request.url.encodedPath, query, request.headers["PRIVATE-TOKEN"], (request.body as? TextContent)?.text)
                val headers = HeadersBuilder().apply {
                    answer.headers.forEach { (name, value) -> append(name, value) }
                    append("Content-Type", "application/json")
                }.build()
                respond(answer.body.encodeToByteArray(), HttpStatusCode.fromValue(answer.status), headers)
            },
        ),
        writes,
    )

    private fun run(tracker: DeliveryTracker, with: DependencySettings = settings, versions: Map<Long, String> = emptyMap()) =
        DependencyRun(tracker, with, LINK, REQUEST_LINK, versions)

    private fun List<RunWrite>.journal(step: RunStep? = null) =
        filter { step == null || it.step == step }.map { "#${it.item} ${it.step}: ${it.text}" }

    /** dependencies R15, R23: the five steps are planned in order, each on what the earlier ones planned, and journaled. */
    @Test
    fun plansTheStepsInOrder() = runTest {
        val stub = stub(item(5, section("#6"), listOf("theme:a:b", "scope::must-have")), item(6))
        val plan = run(gitlab(stub)).plan()
        assertEquals(2, plan.items)
        assertEquals(emptyList(), plan.notes)
        assertEquals(
            listOf(
                "#5 THEMES: ancestor labels theme:a; milestone \"Backlog\"",
                "#5 LINKS: \"blocked by\" link to #6",
                "#5 LINKS: blocked-by section synchronised with the native links, normalised",
                "#5 PROPAGATION: propagation: priority priority::4 (default priority of an item in a dependency)",
                "#6 PROPAGATION: propagation: priority priority::3 (one level above #5 that it blocks)",
                "#5 DERIVED_STATES: \"state::blocked\" set",
            ),
            plan.writes.journal(),
        )
        assertEquals(emptyList(), stub.writes)
        // The items as planned: what the reminders of WALL-E read (ci-robot R8).
        assertEquals(listOf("theme:a:b", "scope::must-have", "theme:a", "priority::4", "state::blocked"), plan.planned[0].labels)
        assertEquals("Backlog" to listOf("priority::3"), plan.planned[0].milestone to plan.planned[1].labels)
        assertTrue(run(gitlab(stub)).apply(plan.writes).all { it.error == null })
        val five = stub.items.getValue(5)
        assertEquals(listOf("theme:a:b", "scope::must-have", "theme:a", "priority::4", "state::blocked"), five.labels)
        assertEquals("Backlog", five.milestone)
        assertEquals(listOf(6L), syncedBlockers(five.description, format))
        assertEquals(listOf("priority::3"), stub.items.getValue(6).labels)
        assertEquals(listOf(6L), stub.links.getValue(5).map { it.number })
    }

    /** dependencies R15: a project that cannot be read stops the run with the connector's error, before any write. */
    @Test
    fun stopsWhenTheProjectCannotBeRead() = runTest {
        val failing = HttpClient(MockEngine { respond("", HttpStatusCode.InternalServerError) })
        val error = assertFailsWith<TrackerException> { run(GitLabTracker(API, PROJECT, "token", failing, retries = 0)).plan() }
        assertEquals("the tracker answered HTTP 500", error.message)
    }

    /** dependencies R16: ancestors once and in order, closed items included, the must-have milestone set or noted missing. */
    @Test
    fun addsAncestorLabelsAndTheMustHaveMilestone() = runTest {
        val items = arrayOf(
            item(1, labels = listOf("theme:x:y:z", "theme:x"), open = false),
            item(2, labels = listOf("theme::scoped:a", "theme:a:b", "theme:c:d", "theme:a:e")),
            item(3, labels = listOf("scope::must-have"), milestone = "v2.0 - maintenance"),
            item(4, labels = listOf("scope::must-have")),
            item(5, labels = listOf("theme:q:r", "scope::must-have")),
        )
        val plan = run(gitlab(stub(*items))).plan()
        assertEquals(
            listOf(
                "#1 THEMES: ancestor labels theme:x:y",
                "#2 THEMES: ancestor labels theme:a, theme:c",
                "#4 THEMES: milestone \"Backlog\"",
                "#5 THEMES: ancestor labels theme:q; milestone \"Backlog\"",
            ),
            plan.writes.journal(),
        )
        assertEquals(WorkItemChange(addLabels = listOf("theme:q"), milestoneId = 40), plan.writes.last().change)
        val missing = run(gitlab(stub(*items)), settings.copy(mustHave = MustHaveSettings("scope::must-have", "Later"))).plan()
        assertEquals(listOf("milestone \"Later\" not found: the must-have milestone is not set"), missing.notes.map { it.english })
        assertEquals(3, missing.writes.size)
    }

    /** dependencies R17: the native links are mirrored, a mutual block noted, other projects and unreadable links left alone; a link that "relates to" stays on a tracker that cannot remove it. */
    @Test
    fun mirrorsTheNativeLinks() = runTest {
        val description = section("#11 #12") + "\n<!-- BLOCKERS:SYNC 13 -->"
        val links = mapOf(
            10L to listOf(
                Link(101, 13, 1, LinkType.IS_BLOCKED_BY),
                Link(102, 11, 1, LinkType.RELATES_TO),
                Link(103, 12, 1, LinkType.BLOCKS),
                Link(104, 14, 1, LinkType.IS_BLOCKED_BY),
                Link(105, 15, 2, LinkType.IS_BLOCKED_BY),
                Link(106, 10, 1, LinkType.IS_BLOCKED_BY),
            ),
        )
        val stub = stub(item(10, description), item(20, section("#21")), item(30, section("#31"), open = false), links = links)
        val tracker = gitlab(stub)
        // Item 20's links cannot be read.
        val flaky = object : DeliveryTracker by tracker {
            override suspend fun links(number: Long): List<Link> =
                if (number == 20L) throw TrackerException(TrackerError.HttpStatus(502)) else tracker.links(number)
        }
        val plan = run(flaky, quiet).plan()
        assertEquals(
            listOf("#10 and #12 block each other: the native link is not created", "links of #20 unreadable (the tracker answered HTTP 502): synchronisation deferred"),
            plan.notes.map { it.english },
        )
        assertEquals(
            listOf(
                "#10 LINKS: \"blocked by\" link to #11 (replaces \"relates to\")",
                "#10 LINKS: blocked-by section: +#13, +#14",
            ),
            plan.writes.journal(RunStep.LINKS),
        )
        assertEquals(102, plan.writes.first().replaces)
        val reading = object : DeliveryTracker by flaky {
            override val capabilities = tracker.capabilities - Capability.RELATED_LINKS
        }
        assertEquals("\"blocked by\" link to #11" to null, run(reading, quiet).plan().writes.first().let { it.text to it.replaces })
        val rewrite = plan.writes.single { it.item == 10L && it.change?.description != null }
        assertEquals(listOf(11L, 12L, 13L, 14L), declaredBlockers(rewrite.change!!.description, format).workItems)
        assertEquals(listOf(11L, 13L, 14L), syncedBlockers(rewrite.change!!.description, format))
        assertTrue(run(flaky, quiet).apply(plan.writes).all { it.error == null })
        assertEquals(listOf(13L, 12L, 14L, 15L, 10L, 11L), stub.links.getValue(10).map { it.number })
        assertEquals(listOf(10L, 11L, 13L, 14L), syncedBlockers(stub.items.getValue(10).description, format))
        assertEquals(emptyList(), run(gitlab(stub(item(10, description), links = links)), quiet.copy(nativeLinks = false)).plan().writes.journal(RunStep.LINKS))
    }

    /** dry-run R6: a run planned after a related mark that is not sent yet replaces that mark once it is, and goes without it when it was refused. */
    @Test
    fun replacesAMarkPlannedWithIt() = runTest {
        for (sent in listOf(true, false)) {
            val stub = stub(item(10, section("#11")), item(11))
            val tracker = gitlab(stub)
            val planning = PlanningTracker(tracker)
            planning.addLink(10, 11, LinkType.RELATES_TO)
            val plan = run(planning, quiet).plan()
            assertEquals("#10 LINKS: \"blocked by\" link to #11 (replaces \"relates to\")", plan.writes.journal(RunStep.LINKS).first())
            assertEquals(0, stub.writes.size)

            if (sent) tracker.addLink(10, 11, LinkType.RELATES_TO)
            assertEquals(emptyList(), run(planning, quiet).apply(plan.writes, to = tracker).mapNotNull { it.error }, "$sent")
            assertEquals(listOf(11L to LinkType.IS_BLOCKED_BY), stub.links.getValue(10).map { it.number to it.type }, "$sent")
        }
    }

    /** dependencies R18, R24: priorities and releases with their causes and the release left, a cycle and a tie noted, a missing milestone noted. */
    @Test
    fun propagatesPrioritiesAndReleases() = runTest {
        val items = arrayOf(
            item(30, section("#31"), listOf("priority::2"), "v2.0 - maintenance"),
            item(31, milestone = "v3.0 - maintenance"),
            item(32, milestone = "1.5 - maintenance"),
            item(33, section("#34")),
            item(34, section("#33")),
            item(35, section("#36"), listOf("priority::1")),
            item(36, labels = listOf("priority::1")),
            item(37, section("https://requests.example.org/issues/101")),
        )
        val plan = run(gitlab(stub(*items)), quiet, mapOf(101L to "4.0")).plan()
        assertEquals(
            listOf(
                "cycle: #33, #34 keep their values",
                "#35 and its blocker #36 are both at the top priority",
                "milestone \"v1.5 - maintenance\" not found: not set on #32",
            ),
            plan.notes.map { it.english },
        )
        assertEquals(
            listOf(
                "#30 PROPAGATION: propagation: milestone \"v3.0 - maintenance\" instead of \"v2.0 - maintenance\" (release of its blocker #31)",
                "#31 PROPAGATION: propagation: priority priority::1 (one level above #30 that it blocks)",
                "#37 PROPAGATION: propagation: milestone \"v4.0 - maintenance\" (release required by a request blocker)",
            ),
            plan.writes.journal(RunStep.PROPAGATION),
        )
        assertEquals(WorkItemChange(milestoneId = 41), plan.writes.first { it.item == 30L && it.step == RunStep.PROPAGATION }.change)
        val withoutVersions = run(gitlab(stub(*items)), quiet).plan()
        assertEquals(listOf(30L, 31L), withoutVersions.writes.filter { it.step == RunStep.PROPAGATION }.map { it.item })
    }

    /** dependencies R19: a closed item is normalised, and a mirror rewrite and its normalisation are one write. */
    @Test
    fun rewritesADescriptionOnce() = runTest {
        val plan = run(gitlab(stub(item(40, section("#41"), open = false), item(41), item(42, section("#41")))), quiet).plan()
        val rewrites = plan.writes.filter { it.change?.description != null }
        assertEquals(
            listOf("#42 LINKS: blocked-by section synchronised with the native links, normalised", "#40 SECTIONS: blocked-by section normalised"),
            rewrites.journal(),
        )
        assertTrue(rewrites.all { "| #41 | Tracker | - | open | **blocking** |" in it.change!!.description!! })
        assertEquals(listOf(true, false), rewrites.map { it.syncLinks })
        assertEquals(section("#41"), rewrites.last().read)
    }

    /** dependencies R20: the blocked label is set, lifted, or lifted to the fallback state; a closed item is left alone. */
    @Test
    fun setsAndLiftsTheBlockedLabel() = runTest {
        val items = arrayOf(
            item(50, section("#51")),
            item(51),
            item(52, section("#53"), listOf("state::blocked")),
            item(53, open = false),
            item(54, section("#55"), listOf("state::blocked", "state::doing")),
            item(55, labels = listOf("state::review")),
            item(56, labels = listOf("state::blocked"), open = false),
        )
        val plan = run(gitlab(stub(*items)), settings.copy(nativeLinks = false, themes = null, mustHave = null)).plan()
        assertEquals(
            listOf(
                "#50 DERIVED_STATES: \"state::blocked\" set",
                "#52 DERIVED_STATES: \"state::blocked\" lifted, moved to \"state::ready\"",
                "#54 DERIVED_STATES: \"state::blocked\" lifted",
            ),
            plan.writes.journal(RunStep.DERIVED_STATES),
        )
        assertEquals(WorkItemChange(addLabels = listOf("state::ready"), removeLabels = listOf("state::blocked")), plan.writes.single { it.item == 52L && it.step == RunStep.DERIVED_STATES }.change)

        // The blocked label takes the labels of its scope with it, in the same change, and leaves the others.
        val scoped = arrayOf(
            item(60, section("#61"), listOf("kind::bug", "state::doing", "state::old", "priority::2")),
            item(61, labels = listOf("state::ready", "priority::1")),
            // Unblocked, and no state of the profile left: the fallback state replaces the label of its scope too.
            item(62, labels = listOf("state::blocked", "state::old", "priority::4")),
        )
        val with = settings.copy(nativeLinks = false, themes = null, mustHave = null)
        fun change(of: RunPlan, number: Long) = of.writes.single { it.item == number && it.step == RunStep.DERIVED_STATES }.change
        val planned = run(gitlab(stub(*scoped)), with).plan()
        assertEquals(WorkItemChange(addLabels = listOf("state::blocked"), removeLabels = listOf("state::doing", "state::old")), change(planned, 60))
        assertEquals(WorkItemChange(addLabels = listOf("state::ready"), removeLabels = listOf("state::blocked", "state::old")), change(planned, 62))

        // On the synthetic tracker, the run leaves the same labels with and without exclusive scoped labels.
        suspend fun labelsAfterTheRun(exclusive: Boolean): Map<Long, List<String>> {
            val fake = FakeGitLab("token")
            fake.exclusiveScopedLabels = exclusive
            fake.addProject(PROJECT, scoped.toList())
            val tracker = gitlab(fake)
            val dependencyRun = run(tracker, with)
            assertEquals(emptyList(), dependencyRun.apply(dependencyRun.plan().writes).mapNotNull { it.error })
            return scoped.associate { it.number to fake.workItem(PROJECT, it.number)!!.labels }
        }
        val exclusive = labelsAfterTheRun(true)
        assertEquals(exclusive, labelsAfterTheRun(false))
        assertEquals(listOf("kind::bug", "priority::2", "state::blocked"), exclusive.getValue(60))
        assertEquals(listOf("priority::4", "state::ready"), exclusive.getValue(62))
    }

    /**
     * product R18: the row and the native link of a moved work item are read as the one it became: the row is written again on it, blocking
     * while it is not read, whatever the old one said, and a second run has nothing to write.
     */
    @Test
    fun writesTheRowOfAMovedItemOnWhatItBecame() = runTest {
        val lib = "https://tracker.example.org/group/lib/-/issues"
        val with = settings.copy(themes = null, mustHave = null)
        val old = "## Blocked by\n\n<!-- BLOCKERS:START -->\n<!-- BLOCKERS:SYNC 12 -->\n| Blocker | Source | Version | Status | Blocking |\n| --- | --- | --- | --- | --- |\n" +
            "| #12 | Tracker | - | closed | lifted |\n<!-- BLOCKERS:END -->"
        val stub = stub(item(12, open = false), item(50, old, listOf("state::ready")), links = mapOf(50L to listOf(Link(101, 12, 1, LinkType.IS_BLOCKED_BY))))
        fun linked(name: String, items: List<WorkItem>, moved: Map<Long, String> = emptyMap()) =
            LinkedTracker(Profile(name, deliveryTracker = DeliveryTrackerSettings("gitlab", API, "group/$name", name = name), dependencies = with), LINK, REQUEST_LINK, items, emptyList(), moved)
        fun run() = crossLinks(listOf(linked("app", stub.items.values.filter { it.number != 12L }, mapOf(12L to "$lib/7")), linked("lib", emptyList())))
            .let { DependencyRun(gitlab(stub), with, LINK, REQUEST_LINK, across = it.getValue("app")) }

        val plan = run().plan()
        assertEquals(emptyList(), run().apply(plan.writes).mapNotNull { it.error })
        val rows = stub.items.getValue(50).description.lines().filter { it.startsWith("| ") }.drop(2)
        assertEquals(listOf("| [group/lib#7]($lib/7) | Tracker | - | - | **blocking** |"), rows)
        assertEquals(emptyList(), run().plan().writes.journal())
    }

    /**
     * product R18: a blocker of another tracker of the product keeps its row, with the state that its own tracker gives it, and counts for the
     * blocked label, as one that a native link alone names; its number is not one of the project, no link between the two is created, and a
     * second run has nothing to write.
     */
    @Test
    fun countsTheBlockersOfOtherProjects() = runTest {
        val lib = "https://tracker.example.org/group/lib/-/issues"
        val with = settings.copy(themes = null, mustHave = null)
        fun linked(name: String, items: List<WorkItem>, vararg links: ItemLink) =
            LinkedTracker(Profile(name, deliveryTracker = DeliveryTrackerSettings("gitlab", API, "group/$name", name = name), dependencies = with), LINK, REQUEST_LINK, items, links.toList())
        val items = listOf(
            item(7, open = false),
            item(50, section("group/lib#7"), listOf("state::ready")),
            item(51, section("[the API]($lib/8)", "#7"), listOf("state::blocked")),
            item(52, labels = listOf("state::blocked")),
        )
        val others = listOf(item(7), item(8, labels = listOf("state::review"))).map { it.copy(webUrl = "$lib/${it.number}") }
        val stub = stub(*items.toTypedArray())
        fun run() = crossLinks(listOf(linked("app", stub.items.values.toList(), ItemLink(52, LinkKind.BLOCKED_BY, "$lib/7")), linked("lib", others)))
            .let { DependencyRun(gitlab(stub), with, LINK, REQUEST_LINK, across = it.getValue("app")) }

        val plan = run().plan()
        assertEquals(
            listOf("#50 DERIVED_STATES: \"state::blocked\" set", "#51 DERIVED_STATES: \"state::blocked\" lifted, moved to \"state::ready\""),
            plan.writes.journal(RunStep.DERIVED_STATES),
        )
        assertEquals(listOf(51L to 7L), plan.writes.mapNotNull { write -> write.link?.let { write.item to it } })
        assertEquals(emptyList(), plan.writes.filter { it.item == 7L || it.item == 52L }.journal())
        assertEquals(emptyList(), run().apply(plan.writes).mapNotNull { it.error })
        fun rows(number: Long) = stub.items.getValue(number).description.lines().filter { it.startsWith("| ") }.drop(2)
        assertEquals(listOf("| [group/lib#7]($lib/7) | Tracker | - | open | **blocking** |"), rows(50))
        assertEquals(listOf("| #7 | Tracker | - | closed | lifted |", "| [group/lib#8]($lib/8) | Tracker | - | development finished | lifted |"), rows(51))
        assertEquals(emptyList(), run().plan().writes.journal())
    }

    /**
     * ci-robot R18: a run that reads one tracker of several takes the state of a blocker of another one from a native link, else from its row,
     * which alone tells that its development is finished; neither saying it, the blocker blocks. Its row stays, its number is none of the project, and a second run has nothing to write.
     */
    @Test
    fun believesTheRowsOfTrackersNotRead() = runTest {
        val lib = "https://tracker.example.org/group/lib/-/issues"
        val with = settings.copy(themes = null, mustHave = null)
        val product = Product("team", listOf("app", "lib").map { Profile(it, deliveryTracker = DeliveryTrackerSettings("gitlab", API, "group/$it", name = it), dependencies = with) }, emptyList())
        fun written(number: Long, status: String, blocking: String) = "| [group/lib#$number]($lib/$number) | Tracker | - | $status | $blocking |"
        val stub = stub(
            item(3, labels = listOf("priority::4")),
            item(50, section("$lib/3"), listOf("priority::1", "state::ready")),
            item(51, section(written(4, "closed", "lifted")), listOf("priority::1", "state::blocked")),
            item(52, section(written(5, "development finished", "lifted")), listOf("priority::1", "state::blocked")),
            // Only a native link names the blocker of this one, and it knows better than the row of the next one.
            item(53, labels = listOf("priority::1", "state::blocked")),
            item(54, section(written(6, "closed", "lifted")), listOf("priority::1", "state::ready")),
            // An open link does not say that the development is finished: the row does. A closed one leaves nothing to say.
            item(55, section(written(8, "development finished", "lifted")), listOf("priority::1", "state::blocked")),
            item(56, section(written(9, "development finished", "lifted")), listOf("priority::1", "state::blocked")),
        )
        val native = listOf(53L to 7, 54L to 6, 55L to 8, 56L to 9).map { (number, blocker) ->
            NativeLinks(number, blockedBy = listOf(LinkedItem("$lib/$blocker", state = if (blocker == 9) WorkItemState.CLOSED else WorkItemState.OPEN)))
        }
        fun run() = stub.items.values.toList().let { items ->
            DependencyRun(gitlab(stub), with, LINK, REQUEST_LINK, across = product.linksAround(product.trackers.first(), items, native, LINK, REQUEST_LINK), believesRows = true) to items
        }

        val (first, items) = run()
        val plan = first.plan(items)
        assertEquals(
            listOf("set" to listOf(50L, 54), "lifted, moved to \"state::ready\"" to listOf(51L, 52, 55, 56)).flatMap { (says, items) -> items.map { it to "\"state::blocked\" $says" } }.sortedBy { it.first },
            plan.writes.filter { it.step == RunStep.DERIVED_STATES }.map { it.item to it.text },
        )
        assertEquals(emptyList(), plan.writes.filter { it.link != null || it.item == 3L || it.item == 53L }.journal())
        assertEquals(emptyList(), first.apply(plan.writes).mapNotNull { it.error })
        fun row(number: Long) = stub.items.getValue(number).description.lines().filter { it.startsWith("| ") }.drop(2).single()
        assertEquals(
            listOf(written(3, "-", "**blocking**"), written(4, "closed", "lifted"), written(5, "development finished", "lifted"), written(6, "open", "**blocking**"), written(8, "development finished", "lifted"), written(9, "closed", "lifted")),
            listOf(50L, 51, 52, 54, 55, 56).map(::row),
        )
        // The project is read by the caller alone.
        assertEquals(emptyList(), stub.requests.filter { it.method.value == "GET" && it.url.encodedPath.endsWith("/issues") })
        val (second, now) = run()
        assertEquals(emptyList(), second.plan(now).writes.journal())
    }

    /** dependencies R21: on the in-memory connector, without labels and links, only milestones and descriptions are planned. */
    @Test
    fun leavesOutWhatTheTrackerLacks() = runTest {
        val tracker = InMemoryTracker(
            listOf(item(60, section("#61"), listOf("theme:a:b", "scope::must-have"), "v1.0 - maintenance"), item(61, milestone = "v2.0 - maintenance")),
            milestones,
            descriptionWrites = writes,
        )
        val plan = run(tracker).plan()
        assertEquals(
            listOf(
                "#60 PROPAGATION: propagation: milestone \"v2.0 - maintenance\" instead of \"v1.0 - maintenance\" (release of its blocker #61)",
                "#60 SECTIONS: blocked-by section normalised",
            ),
            plan.writes.journal(),
        )
        assertTrue(run(tracker).apply(plan.writes).all { it.error == null })
        assertEquals("v2.0 - maintenance", tracker.workItem(60).milestone)
        assertEquals(plan.writes.last().change!!.description, tracker.workItem(60).description)
    }

    /** dependencies R22, R23: a failed write keeps its error and the next ones are sent; the marker records the links present. */
    @Test
    fun appliesEachWriteOnItsOwn() = runTest {
        val stub = stub(item(70, labels = listOf("theme:a:b")), item(71, labels = listOf("theme:c:d")), item(72, section("#73")), item(73))
        val tracker = gitlab(stub)
        val failing = object : DeliveryTracker by tracker {
            override suspend fun update(number: Long, change: WorkItemChange) =
                if (number == 70L) throw TrackerException(TrackerError.HttpStatus(500)) else tracker.update(number, change)

            override suspend fun addLink(number: Long, target: Long, type: LinkType) = throw TrackerException(TrackerError.HttpStatus(409))
        }
        val plan = run(failing, settings.copy(blockedLabel = null, mustHave = null)).plan()
        val results = run(failing, settings.copy(blockedLabel = null, mustHave = null)).apply(plan.writes)
        assertEquals(
            listOf(
                "#70 THEMES: ancestor labels theme:a" to "the tracker answered HTTP 500",
                "#71 THEMES: ancestor labels theme:c" to null,
                "#72 LINKS: \"blocked by\" link to #73" to "the tracker answered HTTP 409",
                "#72 LINKS: blocked-by section synchronised with the native links, normalised" to null,
                "#72 PROPAGATION: propagation: priority priority::4 (default priority of an item in a dependency)" to null,
                "#73 PROPAGATION: propagation: priority priority::3 (one level above #72 that it blocks)" to null,
            ),
            results.map { "#${it.write.item} ${it.write.step}: ${it.write.text}" to it.error },
        )
        assertEquals(listOf("theme:a:b"), stub.items.getValue(70).labels)
        assertEquals(listOf("theme:c:d", "theme:c"), stub.items.getValue(71).labels)
        // The link failed, so the marker records none, and the next run tries it again.
        assertEquals(emptyList(), syncedBlockers(stub.items.getValue(72).description, format))
        assertEquals("#72 LINKS: \"blocked by\" link to #73", run(tracker, quiet).plan().writes.journal(RunStep.LINKS).first())
    }

    /** dependencies R22: a link that the tracker refuses at every run is tried again, and the description is not sent again when its marker was all that differed. */
    @Test
    fun sendsNoDescriptionForARefusedLinkAlone() = runTest {
        val stub = stub(item(72, section("#73")), item(73))
        val tracker = gitlab(stub)
        val refusing = object : DeliveryTracker by tracker {
            override suspend fun addLink(number: Long, target: Long, type: LinkType) = throw TrackerException(TrackerError.HttpStatus(409))
        }
        suspend fun pass() = run(refusing, quiet).let { it.apply(it.plan().writes) }.map { it.error }
        // The first pass also writes the section and the two priorities.
        assertEquals(listOf("the tracker answered HTTP 409", null, null, null), pass())
        val sent = stub.writes.size
        assertEquals(listOf<String?>("the tracker answered HTTP 409"), pass())
        assertEquals(sent, stub.writes.size)
    }

    /** dependencies R44: with its option and a day, the run creates a missing release once, due in working days, and sets it on every item that needs it; a creation refused leaves the milestone out and sends the rest. */
    @Test
    fun createsTheMissingReleases() = runTest {
        val items = listOf(item(32, milestone = "1.5 - maintenance"), item(33, section("#32")), item(34, milestone = "1.6 - maintenance"))
        val creating = quiet.copy(createMissingReleases = true, newReleaseDays = 5, nativeLinks = false)
        fun tracker(refused: Boolean = false): DeliveryTracker {
            val inner = gitlab(FakeGitLab("token").apply { addProject(PROJECT, items, milestones) })
            return object : DeliveryTracker by inner {
                override suspend fun createMilestone(milestone: MilestoneChange) =
                    if (refused) throw TrackerException(TrackerError.HttpStatus(403)) else inner.createMilestone(milestone)
            }
        }
        // Monday 2 March 2026: five working days later is the next Monday.
        fun run(on: DeliveryTracker, with: DependencySettings = creating, today: LocalDate? = LocalDate(2026, 3, 2)) = DependencyRun(on, with, LINK, REQUEST_LINK, today = today)

        val tracker = tracker()
        val plan = run(tracker).plan()
        assertEquals(emptyList(), plan.notes)
        assertEquals(
            listOf(
                "#32 PROPAGATION: milestone \"v1.5 - maintenance\" created, due 2026-03-09",
                "#32 PROPAGATION: propagation: milestone \"v1.5 - maintenance\" instead of \"1.5 - maintenance\" (version prefix added); priority priority::3 (one level above #33 that it blocks)",
                "#33 PROPAGATION: propagation: milestone \"v1.5 - maintenance\" (release of its blocker #32); priority priority::4 (default priority of an item in a dependency)",
                "#34 PROPAGATION: milestone \"v1.6 - maintenance\" created, due 2026-03-09",
                "#34 PROPAGATION: propagation: milestone \"v1.6 - maintenance\" instead of \"1.6 - maintenance\" (version prefix added)",
            ),
            plan.writes.journal(RunStep.PROPAGATION),
        )
        assertEquals(milestones, tracker.milestones())
        assertEquals(emptyList(), run(tracker).apply(plan.writes).filter { it.error != null })
        assertEquals(listOf("v1.5 - maintenance" to "2026-03-09", "v1.6 - maintenance" to "2026-03-09"), (tracker.milestones() - milestones.toSet()).map { it.title to it.dueDate })
        assertEquals(listOf("v1.5 - maintenance", "v1.5 - maintenance", "v1.6 - maintenance"), tracker.workItems().map { it.milestone })
        assertEquals(emptyList(), run(tracker).plan().writes)

        val refusing = tracker(refused = true)
        val refused = run(refusing).plan().let { run(refusing).apply(it.writes) }.filter { it.write.step == RunStep.PROPAGATION }.map { it.error }
        val left = "the milestone was not created, so it is not set"
        assertEquals(listOf("the tracker answered HTTP 403", left, left, "the tracker answered HTTP 403", left), refused)
        assertEquals(listOf("1.5 - maintenance", null, "1.6 - maintenance"), refusing.workItems().map { it.milestone })
        assertEquals(listOf(listOf("priority::3"), listOf("priority::4"), emptyList()), refusing.workItems().map { it.labels })

        // Without the option, or without a day as WALL-E, the milestone is noted and nothing is created.
        for (other in listOf(run(tracker(), creating.copy(createMissingReleases = false)), run(tracker(), today = null))) {
            val noted = other.plan()
            assertEquals(3, noted.notes.count { it.kind == RunTextKind.RELEASE_MILESTONE_MISSING })
            assertTrue(noted.writes.none { it.milestone != null })
        }
    }

    /** dependencies R22: a description changed since it was read is not rewritten, and the change waits for the next run. */
    @Test
    fun defersAChangedDescription() = runTest {
        val stub = stub(item(80, section("#81"), open = false), item(81))
        val plan = run(gitlab(stub), quiet).plan()
        stub.items[80] = stub.items.getValue(80).copy(description = section("#81", "#82"))
        val result = run(gitlab(stub), quiet).apply(plan.writes).single()
        assertEquals("the description changed since it was read: rewrite deferred to the next run", result.error)
        assertEquals(section("#81", "#82"), stub.items.getValue(80).description)
        assertEquals(emptyList(), stub.writes)
    }

    /** dependencies R22: the connector in plan mode records the requests that the real run sends, and sends nothing. */
    @Test
    fun plansTheSameWritesInPlanMode() = runTest {
        fun seed() = stub(
            item(90, section("#91"), listOf("theme:a:b", "priority::2"), open = true),
            item(91, labels = listOf("state::doing"), milestone = "v3.0 - maintenance"),
            item(92, section("#91"), open = false),
        )
        val dry = seed()
        val recorded = mutableListOf<PlannedWrite>()
        val planned = run(gitlab(dry, recorded), settings.copy(nativeLinks = false)).let { it.apply(it.plan().writes) }
        assertTrue(planned.all { it.error == null })
        assertEquals(emptyList(), dry.writes)
        val real = seed()
        run(gitlab(real), settings.copy(nativeLinks = false)).let { it.apply(it.plan().writes) }
        assertEquals(recorded, real.writes.map { PlannedWrite(it.method.value, it.url.encodedPath, GitLabStub.bodyOf(it)) })
        assertEquals(6, recorded.size)
    }

    private val known = mapOf(
        900L to RequestInfo("2.0", "Resolved", done = true, subject = "Export", batch = "Batch A"),
        901L to RequestInfo("3.0", "New", subject = "Import", batch = "Batch B"),
    )
    private val contextTexts = RequestContextSettings("**Request {link}** (context)", listOf("Field", "Value"), listOf("Subject", "Status", "Target version", "Batch"))

    private fun written(vararg rows: String, marker: String? = null, context: List<String> = emptyList(), goal: String = "Goal of the item") = (
        listOf(goal, "", "## Blocked by", "", "<!-- BLOCKERS:START -->") + listOfNotNull(marker) +
            listOf("| Blocker | Source | Version | Status | Blocking |", "| --- | --- | --- | --- | --- |") + rows + context +
            listOf("<!-- BLOCKERS:END -->", "", "_Add a work item number or a request link here._")
        ).joinToString("\n")

    /** dependencies R26, R27: the rows of known requests follow them, a resolved one lifted, with the release a version requires, the context table of a request entered by hand and the blocked label that follows. */
    @Test
    fun followsTheRequests() = runTest {
        val rows = "| #900 | Request | 0.9 | New | **blocking** |\n| #901 | Request | - | New | **blocking** |\n| #902 | Request | 2.0 | Old | lifted |"
        val stub = stub(item(50, section(rows), listOf("state::doing")), item(51, section("| #900 | Request | 0.9 | New | **blocking** |"), listOf("state::blocked")))
        val with = settings.copy(themes = null, mustHave = null, requestContext = contextTexts)
        fun run() = DependencyRun(gitlab(stub), with, LINK, REQUEST_LINK, requests = known, linked = mapOf(50L to listOf(901L)))
        val plan = run().plan()
        // Request 900 is resolved: its row is lifted, which lifts #51, and its version is still the release required.
        assertEquals(emptyList(), plan.notes)
        assertEquals(
            listOf(
                "#50 LINKS: blocked-by section synchronised with the native links, normalised",
                "#51 LINKS: blocked-by section synchronised with the native links, normalised",
                "#50 PROPAGATION: propagation: milestone \"v3.0 - maintenance\" (release required by a request blocker)",
                "#51 PROPAGATION: propagation: milestone \"v2.0 - maintenance\" (release required by a request blocker)",
                "#50 DERIVED_STATES: \"state::blocked\" set",
                "#51 DERIVED_STATES: \"state::blocked\" lifted, moved to \"state::ready\"",
            ),
            plan.writes.journal(),
        )
        val context = listOf(
            "", "<!-- BLOCKERS:CONTEXT 900 -->", "**Request #900** (context)", "", "| Field | Value |", "| --- | --- |",
            "| Subject | Export |", "| Status | Resolved |", "| Target version | 2.0 |", "| Batch | Batch A |", "<!-- BLOCKERS:CONTEXT:END -->",
        )
        assertEquals(
            // 901 is linked to #50: no context table; 902 is not known: its row stays.
            written(
                "| #900 | Request | 2.0 | Resolved | lifted |", "| #901 | Request | 3.0 | New | **blocking** |", "| #902 | Request | 2.0 | Old | lifted |",
                marker = "<!-- BLOCKERS:SYNC  -->", context = context,
            ),
            plan.writes.first { it.item == 50L }.change!!.description,
        )
        assertEquals(emptyList(), run().apply(plan.writes).mapNotNull { it.error })
        assertEquals(emptyList(), run().plan().writes.journal())
        // The request is reopened: its row blocks again, and so does the item.
        val reopened = DependencyRun(gitlab(stub), with, LINK, REQUEST_LINK, requests = known + (900L to RequestInfo("2.0", "Reopened")), linked = mapOf(50L to listOf(901L))).plan()
        assertEquals("#51 DERIVED_STATES: \"state::blocked\" set", reopened.writes.journal(RunStep.DERIVED_STATES).single())
        assertTrue("| #900 | Request | 2.0 | Reopened | **blocking** |" in reopened.writes.first { it.item == 51L }.change!!.description!!)
    }

    /** dependencies R45: a request that a person links in a section keeps its row through two runs, whatever the profile says of the request tracker, and a number alone stays a work item. */
    @Test
    fun keepsTheRequestsOfTheProfile() = runTest {
        val row = Regex("^\\| (\\S+) \\| (Tracker|Request) \\|", RegexOption.MULTILINE)
        fun profile(requests: String?, address: String?) = Profile(
            "app", deliveryTracker = DeliveryTrackerSettings("gitlab", API, PROJECT), dependencies = quiet.copy(requestAddress = address),
            requestTracker = requests?.let { RequestTrackerSettings("redmine", it) },
        )
        /** The blockers of the section that held [links], once written, then read again and left as they are. */
        suspend fun kept(profile: Profile, vararg links: String): List<String> {
            val stub = stub(item(70, section("#71", *links)), item(71))
            fun run() = DependencyRun(gitlab(stub), profile.dependencies!!, LINK, profile.requestLink)
            assertEquals(emptyList(), run().let { it.apply(it.plan().writes) }.mapNotNull { it.error })
            assertEquals(emptyList(), run().plan().writes.journal())
            return row.findAll(stub.items.getValue(70).description).map { "${it.groupValues[2]} ${it.groupValues[1]}" }.toList()
        }
        val here = "https://requests.example.org"
        val links = arrayOf("$here/issues/901", "http://Old.example.org/desk/Issues/902")
        // What a pipeline may have: no request tracker, and no address.
        assertEquals(listOf("Request #901", "Request #902", "Tracker #71"), kept(profile(null, null), *links))
        assertEquals(listOf("Request [#901]($here/issues/901)", "Request [#902]($here/issues/902)", "Tracker #71"), kept(profile(here, "$here/issues/{id}"), *links))
        // The profile writes another shape than the connector's: its rows are read back.
        val desk = "https://desk.example.org/show?id="
        assertEquals(listOf("Request [#901](${desk}901)", "Request [#902](${desk}902)", "Request [#903](${desk}903)", "Tracker #71"), kept(profile(here, "$desk{id}"), *links, "http://DESK.example.org/show?id=903"))
        // The usual pattern keeps its text, and an address that is a number alone adds nothing: it would name every work item.
        assertEquals(List(3) { REQUEST_LINK.pattern }, listOf(profile(null, null), profile(here, "$here/issues/{id}"), profile(null, "#{id}")).map { it.requestLink.pattern })
    }

    /** dependencies R28: a linked request that is known, not resolved and not declared is added to the section first, in the item's own write; the later rewrite is planned on its result. */
    @Test
    fun addsTheRequestBlockersOfTheLinks() = runTest {
        val stub = stub(item(60, "Goal"), item(61, section("| #901 | Request | - | New | **blocking** |")), item(63, "Closed goal", open = false))
        // 900 is resolved, 903 is not known, 901 is declared by #61; #99 is not in the project.
        val linked = mapOf(60L to listOf(901L, 900L, 903L, 901L), 61L to listOf(901L), 63L to listOf(901L), 99L to listOf(901L))
        fun run() = DependencyRun(gitlab(stub), quiet, LINK, REQUEST_LINK, requests = known, linked = linked)
        val plan = run().plan()
        assertEquals(
            listOf("#60 REQUESTS: request blockers from the links: +#901", "#63 REQUESTS: request blockers from the links: +#901"),
            plan.writes.journal(RunStep.REQUESTS),
        )
        assertEquals(listOf(RunStep.REQUESTS, RunStep.REQUESTS), plan.writes.take(2).map { it.step })
        val first = plan.writes.first()
        val added = written("| #901 | Request | - | - | **blocking** |", goal = "Goal") + "\n"
        assertEquals("Goal" to added, first.read to first.change!!.description)
        // The later rewrite of #60 expects the description that the first write leaves.
        val later = plan.writes.last { it.item == 60L && it.change?.description != null }
        assertEquals(added, later.read)
        assertEquals(written("| #901 | Request | 3.0 | New | **blocking** |", marker = "<!-- BLOCKERS:SYNC  -->", goal = "Goal"), later.change!!.description)
        assertEquals(emptyList(), run().apply(plan.writes).mapNotNull { it.error })
        assertEquals(emptyList(), run().plan().writes.journal())
        // A first write that fails defers the later one (R22): nothing of the addition is lost.
        val other = stub(item(60, "Goal"))
        val again = DependencyRun(gitlab(other), quiet, LINK, REQUEST_LINK, requests = known, linked = linked)
        val results = again.apply(again.plan().writes.filter { it.step != RunStep.REQUESTS })
        assertEquals(listOf("the description changed since it was read: rewrite deferred to the next run"), results.filter { it.write.change?.description != null }.map { it.error })
    }

    /**
     * dependencies R47: an object without any key reads no link and writes nothing, whatever the project holds; a key left
     * out, or given empty, takes away what rests on it and nothing else.
     */
    @Test
    fun writesNothingForAKeyLeftOut() = runTest {
        // A section, a blocked label without blocker, a release without its prefix, a native link without section and a request of the links.
        fun project() = stub(
            item(1, section("#2"), milestone = "v1.0 - maintenance"), item(2, milestone = "v2.0 - maintenance"), item(3, labels = listOf("state::blocked")),
            item(4, milestone = "3.0 - maintenance"), item(5), item(6),
            links = mapOf(5L to listOf(Link(1, 2, 1, LinkType.IS_BLOCKED_BY))),
        )
        fun run(on: GitLabStub, with: DependencySettings) = DependencyRun(gitlab(on), with, LINK, REQUEST_LINK, requests = known, linked = mapOf(6L to listOf(901L)))
        suspend fun writes(with: DependencySettings) = run(project(), with).plan().writes.journal()
        fun GitLabStub.linksRead() = requests.count { it.url.encodedPath.endsWith("/links") }

        val short = project()
        val plan = run(short, DependencySettings()).plan()
        assertEquals(emptyList(), plan.writes.journal() + plan.notes.map { it.english })
        assertEquals(0, short.linksRead())

        val whole = settings.copy(themes = null, mustHave = null)
        val all = writes(whole)
        assertEquals(
            listOf(
                "#6 REQUESTS: request blockers from the links: +#901",
                "#1 LINKS: \"blocked by\" link to #2",
                "#1 LINKS: blocked-by section synchronised with the native links, normalised",
                "#5 LINKS: blocked-by section: +#2, normalised",
                "#6 LINKS: blocked-by section synchronised with the native links, normalised",
                "#1 PROPAGATION: propagation: milestone \"v2.0 - maintenance\" instead of \"v1.0 - maintenance\" (release of its blocker #2); priority priority::4 (default priority of an item in a dependency)",
                "#2 PROPAGATION: propagation: priority priority::3 (one level above #1, #5 that it blocks)",
                "#4 PROPAGATION: propagation: milestone \"v3.0 - maintenance\" instead of \"3.0 - maintenance\" (version prefix added)",
                "#5 PROPAGATION: propagation: milestone \"v2.0 - maintenance\" (release of its blocker #2); priority priority::4 (default priority of an item in a dependency)",
                "#6 PROPAGATION: propagation: milestone \"v3.0 - maintenance\" (release required by a request blocker)",
                "#1 DERIVED_STATES: \"state::blocked\" set",
                "#3 DERIVED_STATES: \"state::blocked\" lifted, moved to \"state::ready\"",
                "#5 DERIVED_STATES: \"state::blocked\" set",
                "#6 DERIVED_STATES: \"state::blocked\" set",
            ),
            all,
        )
        // No section, no link and no blocked label; the release of #4 owes them nothing.
        val without = project()
        assertEquals(all.filter { it.startsWith("#4 ") }, run(without, whole.copy(headings = emptyList())).plan().writes.journal())
        assertEquals(0, without.linksRead())
        assertEquals(all.filterNot { it.startsWith("#2 ") }.map { it.substringBefore("; priority ") }, writes(whole.copy(priorityScale = emptyList())))
        val milestone = Regex("milestone \"[^\"]+\"( instead of \"[^\"]+\")? \\([^)]+\\)(; )?")
        assertEquals(all.map { it.replace(milestone, "") }.filterNot { it.endsWith("propagation: ") }, writes(whole.copy(releaseSuffix = "")))
        assertEquals(all.map { it.substringBefore(", moved to ") }, writes(whole.copy(workflowStates = emptyList())))
    }

    /** dependencies R32: a note fills its sentence in one pass, so a value that looks like a placeholder is kept as written. */
    @Test
    fun fillsTheSentenceOfANoteOnce() {
        assertEquals("links of #20 unreadable (unexpected {0} in {1}): synchronisation deferred", RunText(RunTextKind.LINKS_UNREADABLE, 20, "unexpected {0} in {1}").english)
    }
}
