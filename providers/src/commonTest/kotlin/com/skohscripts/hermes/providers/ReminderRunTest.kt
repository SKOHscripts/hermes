package com.skohscripts.hermes.providers

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.profile.CategorisationSettings
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ReminderSettings
import com.skohscripts.hermes.core.robot.ReminderJournal
import com.skohscripts.hermes.core.robot.ReminderRun
import com.skohscripts.hermes.core.robot.linksAround
import com.skohscripts.hermes.providers.gitlab.GitLabStub
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private const val API = "https://tracker.example.org/api/v4"
private const val PROJECT = "group/app"
private const val MARKER = "<!-- categorisation-reminder -->"

/** The reminders of WALL-E (ci-robot R8 to R17) on the GitLab connector, answered by [GitLabStub], with invented items and people. */
class ReminderRunTest {
    private val now = Instant.parse("2026-03-18T07:00:00Z")
    private val categorisation = CategorisationSettings(listOf("Priority=priority::", "Theme=theme:"), reminders = ReminderSettings("to-sort", "2026-03-01"))
    private val counts = "(criteria: Priority, Theme; reminder after 2 day(s), to the author since 2026-03-01, to the assignees before)."

    private fun item(
        number: Long,
        created: String,
        vararg labels: String,
        updated: String = created,
        author: String = "ana",
        assignees: List<String> = emptyList(),
        description: String = "",
    ) = WorkItem(
        number, "Item $number", WorkItemState.OPEN, "https://tracker.example.org/$PROJECT/-/issues/$number", description, labels.toList(),
        assignees = assignees, author = author, createdAt = created, updatedAt = updated, projectId = 1,
    )

    private fun reminded(times: Int) = MutableList(times) { Comment("@ana a reminder\n\n$MARKER") }

    private fun gitlab(stub: GitLabStub, plan: MutableList<PlannedWrite>? = null) = GitLabTracker(API, PROJECT, "token", stub.client, plan = plan)

    private fun run(tracker: DeliveryTracker, with: CategorisationSettings = categorisation) = ReminderRun(tracker, with, runSettings, GitLabTracker.WORK_ITEM_LINK, REQUEST_LINK)

    private suspend fun plan(tracker: DeliveryTracker, cap: Int = 30, force: Boolean = false, postponed: Int = 0, with: CategorisationSettings = categorisation): ReminderJournal =
        run(tracker, with).plan(tracker.workItems(), now, cap, force, postponed)

    private fun GitLabStub.sent() = writes.map { "${it.method.value} ${it.url.encodedPath.substringAfter("/issues")}" }

    private fun GitLabStub.notesRead() = requests.count { it.method.value == "GET" && it.url.encodedPath.endsWith("/notes") }

    /** ci-robot R18: a section that names a work item of another project of the profile suggests no theme of the work item of that number here. */
    @Test
    fun suggestsNoThemeOfAnotherProject() = runTest {
        val items = listOf(
            item(1, "2026-03-10T09:00:00Z", description = "Goal\n\n## Blocked by\n\nhttps://tracker.example.org/group/lib/-/issues/6 and #7"),
            item(6, "2026-03-05T09:00:00Z", "priority::low", "theme:billing:invoices"),
            item(7, "2026-03-06T09:00:00Z", "priority::low", "theme:search:ranking"),
        )
        val product = Product("team", listOf("app", "lib").map { Profile(it, deliveryTracker = DeliveryTrackerSettings("gitlab", API, "group/$it", name = it), dependencies = runSettings) }, emptyList())
        val reader = product.linksAround(product.trackers.first(), items, emptyList(), GitLabTracker.WORK_ITEM_LINK, REQUEST_LINK).reader
        val run = ReminderRun(gitlab(GitLabStub(items)), categorisation, runSettings, GitLabTracker.WORK_ITEM_LINK, REQUEST_LINK, reader)
        assertEquals("reminder to @ana: missing Priority, Theme; suggested themes: theme:search:ranking", run.plan(items, now, 30, false, 0).actions.single().text)
    }

    /** ci-robot R12, R16, R17: a run reminds, follows up, marks the exhausted item and lifts, in that order, the label before the comment, with the themes of the section and of the links. */
    @Test
    fun remindsFollowsUpAndLifts() = runTest {
        val stub = GitLabStub(
            listOf(
                item(1, "2026-03-10T09:00:00Z", description = "Goal\n\n## Blocked by\n\n#6"),
                item(2, "2026-02-10T09:00:00Z", "theme:search", assignees = listOf("ben"), description = "Goal\n\n## Blocked by\n\n#6"),
                item(3, "2026-03-02T09:00:00Z", "to-sort", author = "dan"),
                item(4, "2026-03-03T09:00:00Z", "to-sort", "to-sort-no-answer", "priority::low", "theme:search:ranking"),
                item(5, "2026-03-04T09:00:00Z", "to-sort"),
                item(6, "2026-03-05T09:00:00Z", "priority::low", "theme:billing:invoices"),
                item(7, "2026-03-06T09:00:00Z", "priority::low", "theme:search:ranking"),
                item(8, "2026-03-07T09:00:00Z", "to-sort"),
            ),
            links = mapOf(1L to listOf(Link(70, 7, 1, LinkType.RELATES_TO), Link(71, 7, 2, LinkType.RELATES_TO)), 2L to listOf(Link(72, 7, 1, LinkType.RELATES_TO))),
        )
        stub.comments[3] = reminded(1)
        stub.comments[5] = reminded(3).apply { add(Comment("added ~to-sort $MARKER", system = true)) }
        stub.comments[8] = reminded(4)
        val gitlab = gitlab(stub)
        // The links of item 2 cannot be read: it keeps the themes of its section.
        val tracker = object : DeliveryTracker by gitlab {
            override suspend fun links(number: Long) = if (number == 2L) throw TrackerException(TrackerError.AccessDenied(PROJECT)) else gitlab.links(number)
        }
        val journal = plan(tracker)
        assertEquals(listOf("Reminders: 2 work item(s) to remind, 3 possible follow-up(s), 1 marker(s) to lift $counts"), journal.lines)
        assertEquals(emptyList(), journal.problems)
        assertEquals(
            listOf(
                "#1: reminder to @ana: missing Priority, Theme; suggested themes: theme:billing:invoices, theme:search:ranking",
                "#2: reminder to @ben: missing Priority, Precise theme; suggested themes: theme:billing:invoices",
                "#3: follow-up 1/3 to @dan: missing Priority, Theme",
                "#5: follow-up 3/3 to @ana: missing Priority, Theme",
                "#8: 3 follow-up(s) without answer: label \"to-sort-no-answer\" set, nobody notified",
                "#4: marker lifted: the work item is complete",
            ),
            journal.actions.map { "#${it.item}: ${it.text}" },
        )
        assertEquals(
            listOf(
                "Coverage: 0 incomplete work item(s) left to remind (0 created since 2026-03-01, 0 earlier), 0 follow-up(s) postponed, " +
                    "0 write(s) of the dependency run postponed.",
                "Every open work item was reviewed.",
            ),
            journal.coverage,
        )
        assertEquals(emptyList(), stub.writes)

        journal.actions.forEach { assertNull(run(tracker).apply(it)) }
        assertEquals(
            listOf("PUT /1", "POST /1/notes", "PUT /2", "POST /2/notes", "POST /3/notes", "PUT /5", "POST /5/notes", "PUT /8", "PUT /4"),
            stub.sent(),
        )
        assertEquals(listOf("to-sort"), stub.items.getValue(1).labels)
        assertEquals(listOf("to-sort", "to-sort-no-answer"), stub.items.getValue(5).labels)
        assertEquals(listOf("to-sort", "to-sort-no-answer"), stub.items.getValue(8).labels)
        assertEquals(listOf("priority::low", "theme:search:ranking"), stub.items.getValue(4).labels)
        val first = stub.comments.getValue(1).single().body
        assertTrue(first.startsWith("@ana Please complete the categorisation of this work item. It misses:\n\n- **Priority**: only one `priority::…`\n"), first)
        assertTrue("\n- ~\"theme:billing:invoices\" (#6)\n- ~\"theme:search:ranking\" (#7)\n" in first && first.endsWith("\n\n$MARKER"), first)
        assertTrue("- **Precise theme**: choose a sub-theme of `theme:search:…`" in stub.comments.getValue(2).single().body)
        assertTrue(stub.comments.getValue(3).last().body.startsWith("@dan Reminder 1/3: "))
        val last = stub.comments.getValue(5).last().body
        assertTrue(last.startsWith("@ana Last reminder: ") && "No reminder follows: the work item stays flagged with the label ~\"to-sort-no-answer\"." in last, last)
        assertEquals(4, stub.comments.getValue(8).size)
        // The marker is there: no item is reminded a second time.
        assertTrue(plan(tracker).lines.single().startsWith("Reminders: 0 work item(s) to remind, "))
    }

    /** ci-robot R14: the number of a follow-up is the count of the reminder comments that people or robots wrote; none is a marker set by hand, too many an exhausted item, and unreadable comments postpone. */
    @Test
    fun numbersFollowUpsFromTheComments() = runTest {
        val stub = GitLabStub(
            listOf(
                item(1, "2026-03-02T09:00:00Z", "to-sort"),
                item(2, "2026-03-03T09:00:00Z", "to-sort"),
                item(3, "2026-03-04T09:00:00Z", "to-sort"),
                item(4, "2026-03-05T09:00:00Z", "to-sort"),
            ),
        )
        stub.comments[2] = (listOf(Comment("I will do it"), Comment("label added $MARKER", system = true)) + reminded(2) + Comment("<!-- sorted -->")).toMutableList()
        stub.comments[3] = reminded(4)
        val gitlab = gitlab(stub)
        val tracker = object : DeliveryTracker by gitlab {
            override suspend fun comments(number: Long) = if (number == 4L) throw TrackerException(TrackerError.WorkItemNotFound(4)) else gitlab.comments(number)
        }
        val journal = plan(tracker)
        assertEquals(listOf("#4: comments unreadable: work item #4 was not found (HTTP 404); follow-up postponed"), journal.problems)
        assertEquals(
            listOf(
                "Reminders: 0 work item(s) to remind, 4 possible follow-up(s), 0 marker(s) to lift $counts",
                "Slice of this run: 0 reminder(s), 0 postponed to the next run; 2 follow-up(s), 1 postponed.",
            ),
            journal.lines,
        )
        assertEquals(
            listOf(
                "#1: reminder to @ana: missing Priority, Theme",
                "#2: follow-up 2/3 to @ana: missing Priority, Theme",
                "#3: 3 follow-up(s) without answer: label \"to-sort-no-answer\" set, nobody notified",
            ),
            journal.actions.map { "#${it.item}: ${it.text}" },
        )
        // A marker set by hand: the first text, and no label to write.
        assertEquals(emptyList(), journal.actions[0].addLabels)
        assertTrue(journal.actions[0].comment!!.startsWith("@ana Please complete the categorisation"))
        assertEquals(listOf(emptyList(), listOf("to-sort-no-answer")), journal.actions.drop(1).map { it.addLabels })
        assertNull(journal.actions[2].comment)
        assertTrue(journal.coverage.first().endsWith("1 follow-up(s) postponed, 0 write(s) of the dependency run postponed."))
        // The comment marker is the profile's: with another one, item 2 counts one reminder.
        val other = categorisation.copy(reminders = categorisation.reminders!!.copy(commentMarker = "<!-- sorted -->"))
        assertEquals("follow-up 1/3 to @ana: missing Priority, Theme", plan(tracker, with = other).actions[1].text)
    }

    /** ci-robot R15, R17: the cap shares the run and stops the reading of comments, --force keeps everything, and the slice and the coverage say what waits. */
    @Test
    fun capsTheRemindersOfARun() = runTest {
        val stub = GitLabStub(
            (1L..4L).map { item(it, "2026-03-0${it}T09:00:00Z") } +
                listOf(item(5, "2026-02-01T09:00:00Z"), item(6, "2026-02-02T09:00:00Z")) +
                listOf(item(7, "2026-02-03T09:00:00Z", "to-sort"), item(8, "2026-02-04T09:00:00Z", "to-sort")),
        )
        stub.comments[7] = reminded(1)
        stub.comments[8] = reminded(1)
        val tracker = gitlab(stub)
        val capped = plan(tracker, cap = 3, postponed = 5)
        assertEquals("Slice of this run: 3 reminder(s), 3 postponed to the next run; 0 follow-up(s), 2 postponed.", capped.lines[1])
        assertEquals(listOf(1L, 2L, 6L), capped.actions.map { it.item })
        assertEquals(
            listOf(
                "Coverage: 3 incomplete work item(s) left to remind (2 created since 2026-03-01, 1 earlier), 2 follow-up(s) postponed, " +
                    "5 write(s) of the dependency run postponed.",
                "At 3 reminder(s) per run: about 1 more run(s) to cover them all.",
                "Warning: new work items arrive faster than they are reminded: raise --max-reminders.",
            ),
            capped.coverage,
        )
        assertEquals(2, stub.notesRead())

        // The follow-ups take the places the new items leave, and one candidate read is enough for a cap of 1.
        stub.requests.clear()
        assertEquals(listOf(6L), plan(tracker, cap = 1).actions.map { it.item })
        assertEquals(1, stub.notesRead())
        stub.requests.clear()
        assertEquals(emptyList(), plan(tracker, cap = 0).actions)
        assertEquals(0, stub.notesRead())

        val forced = plan(tracker, cap = 3, force = true, postponed = 5)
        assertEquals(1, forced.lines.size)
        assertEquals(listOf(1L, 2L, 3L, 4L, 6L, 5L, 7L, 8L), forced.actions.map { it.item })
        assertEquals(
            listOf("Coverage: 0 incomplete work item(s) left to remind (0 created since 2026-03-01, 0 earlier), 0 follow-up(s) postponed, 5 write(s) of the dependency run postponed."),
            forced.coverage,
        )
    }

    /** ci-robot R16: with a plan, the connector records the label and the comment of a reminder and sends nothing. */
    @Test
    fun plansTheWritesWithoutSendingThem() = runTest {
        val stub = GitLabStub(listOf(item(1, "2026-03-10T09:00:00Z", "priority::low")))
        val planned = mutableListOf<PlannedWrite>()
        val tracker = gitlab(stub, planned)
        val action = plan(tracker).actions.single()
        assertNull(run(tracker).apply(action))
        assertEquals(emptyList(), stub.writes)
        val path = "/api/v4/projects/group%2Fapp/issues/1"
        assertEquals(listOf("PUT $path {\"add_labels\":\"to-sort\"}", "POST $path/notes"), listOf("${planned[0].method} ${planned[0].path} ${planned[0].body}", "${planned[1].method} ${planned[1].path}"))
        assertEquals(action.comment, planned[1].body!!.getValue("body").jsonPrimitive.content)
        assertTrue("- **Theme**: at least one `theme:…`" in action.comment!!)
    }

    /** ci-robot R16: a label that cannot be written leaves its comment unsent; a comment that fails leaves the label, so it is never posted twice. */
    @Test
    fun aFailedLabelSendsNoComment() = runTest {
        val stub = GitLabStub(listOf(item(1, "2026-03-10T09:00:00Z"), item(2, "2026-03-11T09:00:00Z")))
        val gitlab = gitlab(stub)
        val tracker = object : DeliveryTracker by gitlab {
            override suspend fun update(number: Long, change: WorkItemChange) =
                if (number == 1L) throw TrackerException(TrackerError.AccessDenied(PROJECT)) else gitlab.update(number, change)

            override suspend fun addComment(number: Long, body: String) =
                if (number == 2L) throw TrackerException(TrackerError.TokenRefused()) else gitlab.addComment(number, body)
        }
        val errors = plan(tracker).actions.map { run(tracker).apply(it) }
        assertEquals(listOf(TrackerError.AccessDenied(PROJECT).message, TrackerError.TokenRefused().message), errors)
        assertEquals(listOf("PUT /2"), stub.sent())
        assertEquals(emptyMap(), stub.comments)
        assertEquals(listOf(1L), plan(tracker).actions.filter { it.addLabels == listOf("to-sort") }.map { it.item })
    }

    /** ci-robot R8: a connector without labels and comments gets no reminder, and the journal says so. */
    @Test
    fun needsLabelsAndComments() = runTest {
        val journal = plan(InMemoryTracker(listOf(item(1, "2026-03-10T09:00:00Z"))))
        assertEquals(listOf("Reminders: none, the tracker does not support labels and comments."), journal.lines)
        assertEquals(emptyList(), journal.problems + journal.actions.map { it.text } + journal.coverage)
    }
}
