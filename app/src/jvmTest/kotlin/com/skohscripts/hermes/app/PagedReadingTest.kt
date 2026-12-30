package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.FakeResponse
import com.skohscripts.hermes.conformance.RedmineChange
import com.skohscripts.hermes.conformance.RedmineIssue
import com.skohscripts.hermes.conformance.RedmineRelation
import com.skohscripts.hermes.conformance.RedmineVersion
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.LEAVING
import com.skohscripts.hermes.core.learning.SUGGESTIONS
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.providers.redmine.RedmineProject
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.html.p
import kotlinx.html.stream.createHTML
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Collections
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

private const val API = "https://requests.example.org"

/** The whole reading of a project that its tracker gives page after page, over the synthetic Redmine (storage R38). */
class PagedReadingTest {
    private val time = Time(LocalDateTime.of(2026, 5, 10, 8, 0).atZone(ZoneId.systemDefault()).toInstant())
    private val store = LocalStore.open(createTempDirectory("paged").resolve("local.db"), time)
    private val err = Collections.synchronizedList(mutableListOf<String>())
    private val waited = Collections.synchronizedList(mutableListOf<Long>())
    private val fake = FakeRedmine(TEST_TOKEN).apply {
        addProject("desk", 7)
        versions += RedmineVersion(3, "2.0", project = 7, dueDate = "2026-06-01")
        for (id in 1L..250L) put(issue(id))
    }

    /** What the server does before it answers a page of the list, by its rank; an answer of its own replaces that of the project. */
    @Volatile
    private var before: suspend (Int) -> FakeResponse? = { null }
    private var pages = 0

    private val product = parseProduct(
        """{"name": "team", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "group/app"},
            {"name": "desk", "provider": "redmine", "apiUrl": "$API", "project": "desk", "role": "requests", "history": true, "parts": ["backlog"]}]},
            "dependencies": {"headings": ["Blocked by"], "workflowStates": ["status:New", "status:In progress"]}}""",
    )
    private val profile = product.followed.single()
    private val settings = profile.deliveryTracker

    @AfterTest
    fun close() = store.close()

    private fun issue(id: Long, updated: Instant = Instant.parse("2026-03-01T08:00:00Z").plusSeconds(id * 60), subject: String = "Issue $id", parent: Long? = null) = RedmineIssue(
        id, subject, "$updated", project = 7, status = if (id % 10 == 0L) 2 else 3, version = 3, parent = parent, createdOn = "2026-02-01T08:00:00Z", closedOn = if (id % 10 == 0L) null else "2026-03-01T09:00:00Z",
    )

    private fun client() = HttpClient(MockEngine { request ->
        val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
        val listed = request.url.encodedPath == "/issues.json" && query["limit"] != "1"
        val answer = (if (listed) before(++pages) else null) ?: fake.handle(request.method.value, request.url.encodedPath, query, request.headers["X-Redmine-API-Key"])
        respond(answer.body, HttpStatusCode.fromValue(answer.status), headersOf(*answer.headers.map { (name, value) -> name to listOf(value) }.toTypedArray()))
    })

    private fun reached(hours: Int = 24, record: Record? = null) =
        Reached(profile.copy(deliveryTracker = settings.copy(refreshAfterHours = hours)), RedmineProject(API, "desk", { TEST_TOKEN }, client(), retries = 0), DryRun(store, settings), record, name = "desk")

    private fun auto(of: Reached, refreshing: Mutex = Mutex()) = AutoRefresh(listOf(of), store, err::add, listOf(refreshing), { TEST_TOKEN }, pause = { waited += it; delay(20) }) { time.now }

    private suspend fun until(what: String, holds: () -> Boolean) = assertNotNull(withTimeoutOrNull(20.seconds) { while (!holds()) delay(10) }, "$what: $err")

    /** Makes the refresh that is due, once what ran before has let the project go. */
    private suspend fun AutoRefresh.refreshes() {
        var job = start()
        until("a refresh starts") { (job ?: start().also { job = it }) != null }
        job?.join()
    }

    private fun items(): List<WorkItem> = store.workItems(API, "desk")

    private fun wasRead() = store.refreshedAt(API, "desk") != null && store.wholeReading(settings) == null

    /** storage R38: a project is read page after page beside the refreshes, which take it once it is whole; the pages say how far it is, and nothing of it is in the cache until then. */
    @Test
    fun readsTheProjectBesideThePages() = runBlocking<Unit> {
        fake.put(issue(20, parent = 10))
        val (reachedPage, goes) = CompletableDeferred<Unit>() to CompletableDeferred<Unit>()
        before = { page -> if (page == 2) reachedPage.complete(Unit).also { goes.await() }; null }
        val one = reached()
        auto(one).use { auto ->
            assertNull(auto.start())
            until("the second page") { reachedPage.isCompleted }
            assertEquals("desk: HERMES is reading the project for the first time: 100 of 250 work items read. The pages show them once it has finished.", auto.progress())
            assertTrue(auto.reading() && auto.reading(one))
            // The line of the tracker on the home page.
            assertEquals("· 100 of 250 read", visible(createHTML().p { refreshed(null, store.firstReading(settings, "refresh.whole.short")) }).trim())
            assertEquals(emptyList(), items())
            // A refresh that somebody asks for has nothing to read yet, and says so without a failure.
            val asked = refreshProduct(listOf(one), store)
            assertTrue(asked.single().waits)
            val said = asked.said(store, err::add)
            assertEquals(auto.progress() to false, said.text to said.failed)
            goes.complete(Unit)
            until("the project is read") { wasRead() }
            until("nothing runs") { !auto.reading() }
            assertNull(auto.progress())
        }
        assertEquals((1L..250L).toList(), items().map { it.number })
        assertEquals(25, items().count { it.state == WorkItemState.OPEN })
        assertEquals(setOf("2.0" to "2026-06-01"), items().map { it.milestone to it.milestoneDueDate }.toSet())
        assertEquals(mapOf(20L to 10L), store.hierarchy(settings)?.parents)
        assertEquals(Triple(emptyList(), emptyMap(), emptyList()), store.pagesRead(API, "desk"))
        // Three pages, then what may have changed during their reading.
        assertEquals(4, pages)
        assertEquals(emptyList(), err.toList())
    }

    /** storage R38: a reading that HERMES stopped goes on where it was at the next start, and what was changed, added or deleted in between is neither lost nor there twice. */
    @Test
    fun goesOnWhereItStopped() = runBlocking<Unit> {
        val reachedPage = CompletableDeferred<Unit>()
        before = { page -> if (page == 2) reachedPage.complete(Unit).also { delay(60_000) }; null }
        auto(reached()).use { auto ->
            auto.start()
            until("the second page") { reachedPage.isCompleted }
        }
        assertEquals(100, store.wholeReading(settings)?.read)
        fake.put(issue(5, Instant.parse("2026-05-09T08:00:00Z"), "Changed"))
        fake.put(issue(251, Instant.parse("2026-05-09T09:00:00Z")))
        fake.delete(240)
        pages = 0
        val places = mutableListOf<Int>()
        before = { page -> places += page; null }
        auto(reached()).use { auto ->
            auto.start()
            until("the project is read") { wasRead() }
        }
        assertEquals(3, places.size, "the first page is not read again")
        assertEquals((1L..251L) - 240L, items().map { it.number })
        assertEquals("Changed", items().first { it.number == 5L }.title)
    }

    /** storage R38: once the project was read, a refresh asks for what changed since, and keeps the rest as it was. */
    @Test
    fun asksForWhatChanged() = runBlocking<Unit> {
        fake.put(issue(20, parent = 10))
        val one = reached()
        auto(one).use { auto ->
            auto.start()
            until("the project is read") { wasRead() }
            time += 25.hours
            fake.put(issue(20, Instant.parse("2026-05-11T06:00:00Z"), "Alone now"))
            fake.lists.clear()
            auto.refreshes()
        }
        assertEquals("Alone now", items().first { it.number == 20L }.title)
        assertEquals(250, items().size)
        assertEquals(emptyMap(), store.hierarchy(settings)?.parents)
        val lists = fake.lists.filter { it.startsWith("/issues.json") }
        assertEquals(2, lists.size, "$lists")
        assertTrue("updated_on=>=2026-03-01T11:10:00Z" in lists.first(), "$lists")
        assertEquals(RefreshCounts(250, 25, 225, 0), refreshProduct(listOf(one), store).single().counts)
    }

    /** storage R38: the relations come with the pages, whatever the parts of the tracker; one that is taken away leaves both ends as soon as one of them comes again, and the others stay. */
    @Test
    fun replacesTheRelations() = runBlocking<Unit> {
        fake.relations += listOf(RedmineRelation(1, 2, "blocks"), RedmineRelation(3, 4))
        fun kept() = store.itemLinks(API, "desk").map { Triple(it.number, it.kind, it.other.substringAfterLast('/').toLong()) }.toSet()
        val related = setOf(Triple(3L, LinkKind.RELATED, 4L), Triple(4L, LinkKind.RELATED, 3L))
        // Those of one tracker are its own business: only what blocks is kept.
        val one = reached()
        auto(one).use { auto ->
            auto.start()
            until("the project is read") { wasRead() }
            assertEquals(setOf(Triple(1L, LinkKind.BLOCKS, 2L), Triple(2L, LinkKind.BLOCKED_BY, 1L)), kept() - related)
            time += 25.hours
            fake.relations.removeAt(0)
            fake.relations += RedmineRelation(5, 2, "blocks")
            fake.put(issue(2, Instant.parse("2026-05-11T06:00:00Z")))
            auto.refreshes()
        }
        assertEquals(setOf(Triple(2L, LinkKind.BLOCKED_BY, 5L)), kept() - related)
    }

    /** storage R38: a work item deleted in the tracker leaves with the next whole reading, which comes 7 days after the last one when the tracker counts another number of them, and after 30 days in any case; the pages do not say it. */
    @Test
    fun findsWhatWasDeleted() = runBlocking<Unit> {
        val one = reached()
        auto(one).use { auto ->
            auto.start()
            until("the project is read") { wasRead() }
            fake.delete(7)
            time += 25.hours
            auto.refreshes()
            assertEquals(250, items().size)
            assertTrue(!store.wholeDue(settings, dayOf(time.now)))
            time += 6.days
            assertTrue(store.wholeDue(settings, dayOf(time.now)))
            auto.start()
            assertNull(auto.progress())
            until("the deleted one left") { items().size == 249 && wasRead() }
        }
        assertTrue(!store.wholeDue(settings, dayOf(time.now + java.time.Duration.ofDays(29))))
        assertTrue(store.wholeDue(settings, dayOf(time.now + java.time.Duration.ofDays(30))))
    }

    /** storage R38: a whole reading waits as long as a busy tracker asks, then goes on; one that keeps refusing stops it for a while, said once, and it goes on from there. */
    @Test
    fun waitsAsTheTrackerAsks() = runBlocking<Unit> {
        before = { page -> if (page in 2..4) FakeResponse(429, mapOf("Retry-After" to "7")) else null }
        auto(reached()).use { auto ->
            auto.start()
            until("the project is read") { wasRead() }
            assertEquals(listOf(7L, 7L, 7L), waited.toList())
            assertEquals(emptyList(), err.toList())
        }
    }

    /** storage R38: a whole reading that fails says so once and goes on by itself after its rest. */
    @Test
    fun startsAgainAfterAFailure() = runBlocking<Unit> {
        before = { page -> if (page == 2) FakeResponse(500) else null }
        val one = reached()
        auto(one).use { auto ->
            auto.start()
            until("the failure is said") { err.isNotEmpty() }
            assertEquals(listOf("refresh: desk could not be read: the tracker answered HTTP 500"), err.map { it.substringBefore(".") })
            assertEquals(100, store.wholeReading(settings)?.read)
            // Its rest is not over.
            assertNull(auto.start())
            assertEquals(2, pages)
            time += 1.hours
            auto.start()
            until("the project is read") { wasRead() }
        }
        assertEquals(1, err.size)
    }

    /** storage R38: a tracker that HERMES does not refresh by itself is read when somebody asks, and not before. */
    @Test
    fun startsWhenAsked() = runBlocking<Unit> {
        val one = reached(hours = 0)
        auto(one).use { auto ->
            assertNull(auto.start())
            assertNull(auto.progress())
            val asked = refreshProduct(listOf(one), store)
            assertEquals("desk: Its work items are read for the first time beside the pages, which show them once it has finished.", asked.said(store, err::add).text)
            auto.asked(asked)
            until("the project is read") { wasRead() }
        }
        assertEquals(250, items().size)
    }

    /** storage R38: the days when the closed work items were created and closed come with the list, so when a work item is closed (machine-learning R20) is learned from them though their history is not read. */
    @Test
    fun learnsWhenItsWorkItemsAreClosed() = runBlocking<Unit> {
        // An open one has left a state, whose stay is known.
        fake.put(issue(20).copy(changes = listOf(RedmineChange("2026-04-02T08:00:00Z", "status_id", 1, 2))))
        openRecord(profile.copy(learning = LearningSettings(enabled = true)), createTempDirectory("paged-learning"), err::add, time)!!.use { record ->
            record.isPaged()
            val one = reached(record = record)
            auto(one).use { auto ->
                auto.start()
                until("the project is read") { wasRead() }
                record.replay().join()
                until("the days are learned") { record.remaining?.second != null }
            }
            // 25 of the 250 are open.
            assertEquals(225, record.remaining!!.second!!.curve(null).ended)
            // The stays of the open ones alone would make each state longer than it is.
            backfillHistory(one.tracker, store, settings, profile.dependencies, profile.requestLink, record)
            record.replay().join()
            assertNull(record.remaining!!.first)
            assertEquals("not measured, as HERMES does not ask this tracker for the past of its closed work items.", waits(one, LEAVING))
            assertEquals("none for this tracker, whose work items HERMES only reads.", waits(one, SUGGESTIONS))
            // The rest of the past is not awaited, as nobody reads it.
            assertEquals(emptySet(), record.past!!.waits)
        }
    }

    /** storage R38: the history of a project read page after page is that of its open work items; the stays that the refreshes saw are left as they are. */
    @Test
    fun readsThePastOfTheOpenOnes() = runBlocking<Unit> {
        fake.put(issue(20).copy(changes = listOf(RedmineChange("2026-04-02T08:00:00Z", "status_id", 1, 2))))
        val one = reached()
        auto(one).use { auto ->
            auto.start()
            until("the project is read") { wasRead() }
        }
        val counts = backfillHistory(one.tracker, store, one.profile.deliveryTracker, one.profile.dependencies, one.profile.requestLink, null)
        assertEquals(25, counts.items)
        assertEquals("2026-04-02", items().first { it.number == 20L }.stateSince)
    }

    /** machine-learning R57: a base that missed the past of the open work items, which nothing asks for again, takes it from what HERMES keeps before the replay of the start, and the tracker is asked for nothing. */
    @Test
    fun takesThePastThatTheBaseMissed() = runBlocking<Unit> {
        fake.put(issue(20).copy(changes = listOf(RedmineChange("2026-04-02T08:00:00Z", "status_id", 1, 2))))
        val one = reached()
        auto(one).use { auto ->
            auto.start()
            until("the project is read") { wasRead() }
        }
        // The base is not there when the past is read.
        backfillHistory(one.tracker, store, settings, profile.dependencies, profile.requestLink, null)
        val directory = createTempDirectory("paged-missed")
        fun <T> base(read: (LearningStore) -> T) = LearningStore.open(directory.resolve(LEARNING_FILE)).use(read)
        fun waiting() = base { it.waiting(API, "desk", 500).size }
        openRecord(product.recorded().first(), directory, err::add, time)!!.use { record ->
            val asked = HttpClient(MockEngine { error("nothing is asked") })
            val desk = reach(product, product.read.map { LiveSecret(TEST_TOKEN) }, product.read.map { DryRun(store, it.deliveryTracker) }, Stores(store, record, emptyList())) { asked }.last().record!!
            desk.refreshed(items(), null)
            assertEquals(250, waiting())
            record.replay().join()
            // The closed ones wait for ever.
            assertEquals(225, waiting())
            assertEquals(setOf("2026-02-01", "2026-04-02"), base { it.events(API, "desk") }.filter { it.number == 20L && it.kind == EventKind.STATE_ENTERED && it.fromTracker }.map { it.day }.toSet())
        }
        assertEquals(emptyList(), err.toList())
    }
}
