package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.CutReading
import com.skohscripts.hermes.core.backlog.NO_TRACKING
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.util.Collections
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ProductRefreshTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("product-refresh").resolve("local.db"))
    private val err = Collections.synchronizedList(mutableListOf<String>())

    @AfterTest
    fun close() = store.close()

    private val address = "https://tracker.example.org/api/v4"

    private fun items(count: Int) = (1L..count).map { WorkItem(it, "Item $it", if (it == 1L) WorkItemState.CLOSED else WorkItemState.OPEN, "") }

    /** A tracker of [count] work items that first does [before], such as failing or waiting. */
    private fun tracker(count: Int, before: suspend () -> Unit = {}) = object : DeliveryTracker by InMemoryTracker(items(count)) {
        override suspend fun workItems(): List<WorkItem> {
            before()
            return items(count)
        }
    }

    private fun failing(reason: TrackerError) = tracker(0) { throw TrackerException(reason) }

    /** The tracker [name] of the product, which HERMES reaches through [tracker]. */
    private fun reached(name: String, tracker: DeliveryTracker) =
        Reached(example.copy(deliveryTracker = example.deliveryTracker.copy(apiUrl = address, project = "group/$name", name = name)), tracker, DryRun(store, example.deliveryTracker), name = name)

    /** Waits for what a refresh does in the background, 20 s at most of the real clock. */
    private suspend fun until(what: String, reached: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeoutOrNull(20.seconds) { while (!reached()) delay(20.milliseconds) } ?: fail("not seen: $what")
    }

    private fun cached(name: String) = store.workItems(address, "group/$name").size

    /** product R8: a tracker that fails keeps the data of its last reading and stops no other; the page says it once, and the standard error too. */
    @Test
    fun keepsTheLastReadingOfAFailedTracker() = runTest {
        val first = refreshProduct(listOf(reached("app", tracker(3)), reached("lib", tracker(2))), store)
        assertEquals("Refreshed: 5 work items read, 3 open, 2 closed, 0 no longer listed." to false, first.said(store, err::add).let { it.text to it.failed })
        assertEquals(emptyList(), err)
        val again = listOf(reached("app", tracker(4)), reached("lib", failing(TrackerError.HttpStatus(500))), reached("new", failing(TrackerError.TokenRefused())), reached("site", tracker(1)))
        val day = store.refreshTime(again[1].profile.deliveryTracker)
        val notice = Notice()
        testApplication {
            application { refreshRoute(again, store, notice, err::add) }
            client.post("/refresh")
        }
        val unread = listOf("lib could not be read: the tracker answered HTTP 500. Its data is from $day.", "new could not be read: the token was refused (HTTP 401). It was never read.")
        val said = notice.take()!!
        assertEquals("Refreshed: 5 work items read, 3 open, 2 closed, 0 no longer listed. ${unread.joinToString(" ")}" to true, said.text to said.failed)
        assertEquals(unread.map { "refresh: $it" }, err)
        assertEquals(listOf(4, 2, 0, 1), listOf("app", "lib", "new", "site").map(::cached))
    }

    /** product R8: the history of every tracker that has one, each for its own work items; one that fails, or that its limit cuts, keeps the days it had and stops no other, and the page says it once. */
    @Test
    fun readsTheHistoryOfEveryTracker() = runTest {
        /** The tracker [name], whose work items are in the release 1.0 [since] a day, or which answers [error] when asked for the history of [from] or of a later one. */
        fun recording(name: String, since: String, error: TrackerError? = null, from: Long = 1) = reached(name, object : DeliveryTracker by InMemoryTracker(emptyList()) {
            override val capabilities = setOf(Capability.HISTORY)
            override suspend fun milestoneEvents(number: Long) = if (error != null && number >= from) throw TrackerException(error) else listOf(HistoryEvent(1, true, "${since}T08:00:00Z", "1.0"))
            override suspend fun labelEvents(number: Long) = emptyList<HistoryEvent>()
        })
        /** What the reading of the histories of [trackers] leaves for the next page. */
        suspend fun said(trackers: List<Reached>): Pair<String, Boolean> {
            val notice = Notice()
            testApplication {
                application { refreshRoute(trackers, store, notice, err::add) }
                assertEquals("/milestones", client.post("/refresh/history").headers[HttpHeaders.Location])
            }
            return notice.take()!!.let { it.text to it.failed }
        }
        val app = recording("app", "2026-02-01")
        val failed = listOf(recording("lib", "2026-02-02", TrackerError.TokenRefused()), recording("new", "2026-02-03", TrackerError.NoToken()))
        // A tracker in memory has no history: it is not asked for one, and none of its work items counts as skipped.
        val site = recording("site", "2026-02-10")
        val names = listOf("app", "lib", "new", "notes", "site")
        for (name in names) store.replaceProjectCache(address, "group/$name", listOf(WorkItem(1, "One of $name", WorkItemState.OPEN, "", milestone = "1.0")), emptyList())
        val unread = listOf("lib could not be read: the token was refused (HTTP 401).", "new: no token, not read.")
        assertEquals(
            "History read for 2 work items: 2 release entry days settled, no stay in a state found, 0 skipped. ${unread.joinToString(" ")}" to true,
            said(listOf(app) + failed + reached("notes", tracker(1)) + site),
        )
        // Read side by side, they may stop in any order.
        assertEquals(unread.map { "history: $it" }, err.sorted())
        assertEquals(listOf("2026-02-01", null, null, null, "2026-02-10"), names.map { store.workItems(address, "group/$it").single().releaseSince })

        // One that its limit stops says until when, beside the counts of the one read to its end (storage R26).
        store.replaceProjectCache(address, "group/large", (1L..3L).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "", milestone = "1.0") }, emptyList())
        val large = recording("large", "2026-02-04", TrackerError.LimitReached(3600), from = 2)
        val (sentence, incomplete) = said(listOf(app, large))
        val counted = Regex.escape("History read for 1 work item: 1 release entry day settled, no stay in a state found, 0 skipped. large asks to wait until ")
        assertTrue(incomplete && Regex("$counted[-0-9]{10} [:0-9]{5}\\.").matches(sentence), sentence)
        assertEquals(CutReading(1, 3), store.cutReading(large.profile.deliveryTracker))
        assertEquals(listOf(null, null, null), store.workItems(address, "group/large").map { it.releaseSince })

        // Nothing was read: the page says why, and no count.
        assertEquals(unread.joinToString(" ") to true, said(failed))
        for (name in names) store.replaceProjectCache(address, "group/$name", emptyList(), emptyList())
        assertEquals("No work item is cached: refresh first." to false, said(listOf(app, site)))
    }

    /** product R8: four trackers at once at most, each kept as soon as it is read, whatever the others still read. */
    @Test
    fun readsFourTrackersAtOnce() = runTest {
        var now = 0
        var most = 0
        val slow = tracker(1) { while (cached("t6") == 0) delay(10) }
        val others = (1..6).map { reached("t$it", tracker(1) { most = maxOf(most, ++now); delay(100); now-- }) }
        val read = refreshProduct(listOf(reached("slow", slow)) + others, store)
        assertEquals(7, read.count { it.counts != null })
        assertEquals(3, most) // the slow one holds the fourth place
    }

    /**
     * storage R34: the links read replace those of the last reading; a tracker that refuses them keeps those of its items still listed, with
     * the reason, and the rest of its refresh goes on; so do those of a refresh that does not read them, after a write. One alone in its
     * product, or that takes no part in the links, is not asked for them (product R2, R18, R48).
     */
    @Test
    fun keepsTheLastLinks() = runTest {
        var asked = 0
        fun linked(count: Int, links: () -> List<NativeLinks>) = object : DeliveryTracker by InMemoryTracker(items(count)) {
            override val capabilities = setOf(Capability.LINKS)
            override suspend fun workItems() = items(count)
            override suspend fun nativeLinks(): List<NativeLinks> {
                asked++
                return links()
            }
        }
        val app = reached("app", tracker(0)).profile.deliveryTracker
        fun kept() = store.itemLinks(address, "group/app").map { it.number to it.kind }
        /** The links kept, and why they could not be read, after a refresh of [count] work items that gives [links]. */
        suspend fun refreshed(count: Int, links: () -> List<NativeLinks>): Pair<List<Pair<Long, LinkKind>>, String?> {
            assertEquals(listOf(count, 2), refreshProduct(listOf(reached("app", linked(count, links)), reached("lib", tracker(2))), store).map { it.counts?.items })
            return kept() to store.linksFailure(app)
        }
        val other = LinkedItem("https://tracker.example.org/group/lib/-/issues/1", "Item 1", WorkItemState.OPEN)
        assertEquals(listOf(2L to LinkKind.PARENT, 3L to LinkKind.BLOCKED_BY) to null, refreshed(3) { listOf(NativeLinks(2, other), NativeLinks(3, blockedBy = listOf(other))) })
        assertEquals(listOf(2L to LinkKind.PARENT) to "the tracker answered HTTP 500", refreshed(2) { throw TrackerException(TrackerError.HttpStatus(500)) })
        refreshCache(linked(2) { emptyList() }, store, app, NO_TRACKING, null)
        assertEquals(listOf(2L to LinkKind.PARENT), kept())
        assertEquals(listOf(1L to LinkKind.BLOCKS) to null, refreshed(3) { listOf(NativeLinks(1, blocks = listOf(other))) })
        assertEquals(3, asked)

        val alone = reached("app", linked(3) { emptyList() }).let { Reached(it.profile, it.tracker, it.dryRun) }
        val apart = reached("app", linked(3) { emptyList() }).let { Reached(it.profile.copy(deliveryTracker = app.copy(parts = setOf(Part.BACKLOG))), it.tracker, it.dryRun, name = "app") }
        for (trackers in listOf(listOf(alone), listOf(apart, reached("lib", tracker(2))))) assertEquals(3, refreshProduct(trackers, store).first().counts?.items)
        assertEquals(3, asked)
    }

    /**
     * product R11: in a product of several trackers, a closed work item that moved to one of them is not cached, nor a task of its parent,
     * nor a parent, whatever the parts of its tracker; a refused query keeps the last moves, and so does a refresh after a write. One
     * alone in its product asks nothing.
     */
    @Test
    fun dropsTheMovedItems() = runTest {
        var asked = 0
        val items = items(4).map { if (it.number == 3L) it.copy(state = WorkItemState.CLOSED) else it }
        val there = "https://tracker.example.org/group/lib/-/issues/9"
        fun moving(moves: () -> Map<Long, String>) = object : DeliveryTracker by InMemoryTracker(items) {
            override val capabilities = setOf(Capability.MOVED_ITEMS, Capability.HIERARCHY)
            override suspend fun workItems() = items
            override suspend fun hierarchy() = items.map { HierarchyItem(it.number, mapOf(1L to 2L, 4L to 1L)[it.number], it.title, it.state, "") }
            override suspend fun movedItems(): Map<Long, String> {
                asked++
                return moves()
            }
        }
        // 1 and 3 are closed: 3 went outside. 2 is open, whatever the tracker says.
        val told = { mapOf(1L to there, 2L to there, 3L to "https://tracker.example.org/other/tool/-/issues/1") }
        val app = reached("app", tracker(0)).profile.deliveryTracker
        fun numbers() = store.workItems(address, "group/app").map { it.number }.sorted()
        suspend fun refreshed(one: Reached) = refreshProduct(listOf(one, reached("lib", tracker(2))), store).first().counts!!
        assertEquals(4, refreshed(reached("app", moving { emptyMap() })).items)
        val apart = reached("app", tracker(0)).profile.copy(deliveryTracker = app.copy(parts = setOf(Part.BACKLOG)))
        val counts = refreshed(Reached(apart, moving(told), DryRun(store, app), name = "app"))
        assertEquals(listOf(3, 1, 1), listOf(counts.items, counts.closed, counts.pruned))
        assertEquals(listOf(2L, 3L, 4L), numbers())
        assertEquals(store.hierarchy(app)!!.let { it.parents to it.tasks }, emptyMap<Long, Long>() to emptyMap())

        assertEquals(3, refreshed(reached("app", moving { throw TrackerException(TrackerError.HttpStatus(500)) })).items)
        assertEquals(listOf(2L, 3L, 4L), numbers())
        val kept = store.keptMoves(app.let { reached("app", tracker(0)).profile }, listOf(reached("app", tracker(0)).profile, reached("lib", tracker(0)).profile))
        assertEquals(mapOf(1L to there), kept)
        refreshCache(moving { emptyMap() }, store, app, NO_TRACKING, null, moved = { kept })
        assertEquals(listOf(2L, 3L, 4L), numbers())
        assertEquals(3, asked)

        refreshProduct(listOf(Reached(reached("app", tracker(0)).profile, moving(told), DryRun(store, app))), store)
        assertEquals(listOf(1L, 2L, 3L, 4L), numbers())
        assertEquals(3, asked)
    }

    /** product R9: the wait the tracker asks for, then the same read again, 60 s at most in all for one refresh or one reading of the history; beyond, it stops and says until when. */
    @Test
    fun waitsAsTheTrackerAsks() = runTest {
        /** What a refresh of a tracker that asks for each of [waits] in turn says, and the seconds it lasted. */
        suspend fun refreshed(name: String, vararg waits: Long?): Pair<Refreshed, Long> {
            val asked = waits.toMutableList()
            val start = currentTime
            val read = refreshProduct(listOf(reached(name, tracker(2) { if (asked.isNotEmpty()) throw TrackerException(TrackerError.LimitReached(asked.removeAt(0))) })), store).single()
            return read to (currentTime - start) / 1000
        }
        assertEquals(2 to 60L, refreshed("app", 20, 40).let { (read, seconds) -> read.counts?.items to seconds })
        assertEquals(2 to 1L, refreshed("app", 0).let { (read, seconds) -> read.counts?.items to seconds })

        val before = Instant.now()
        val (stopped, seconds) = refreshed("lib", 40, 30)
        assertEquals(40L, seconds)
        val until = Regex("lib asks to wait until (.*)\\. It was never read\\.").matchEntire(stopped.unread(store)!!)!!.groupValues[1]
        assertTrue(until in listOf(before, Instant.now()).map { localTime(it.plusSeconds(30)) }, until)

        val (unsaid, none) = refreshed("lib", null)
        assertEquals("lib could not be read: the tracker's limit of requests is reached: try again later. It was never read." to 0L, unsaid.unread(store) to none)
        assertEquals("The refresh failed: the tracker's limit of requests is reached: try again later. The cache is as it was.", Refreshed(unsaid.of.let { Reached(it.profile, it.tracker, it.dryRun) }, error = unsaid.error).unread(store))

        // The reading of a history waits the same way, for one work item after the other.
        val waits = mutableListOf(20L, 40L, 5L)
        val limited = object : DeliveryTracker by InMemoryTracker(emptyList()) {
            override suspend fun milestoneEvents(number: Long) = emptyList<HistoryEvent>()
            override suspend fun labelEvents(number: Long) = if (number > 1 && waits.isNotEmpty()) throw TrackerException(TrackerError.LimitReached(waits.removeAt(0))) else emptyList<HistoryEvent>()
        }
        val history = reached("history", limited).profile
        store.replaceProjectCache(address, "group/history", items(3), emptyList())
        suspend fun reading() = backfillHistory(limited, store, history.deliveryTracker, history.dependencies, history.requestLink, null).items
        val from = currentTime
        assertEquals(5, assertIs<TrackerError.LimitReached>(assertFailsWith<TrackerException> { reading() }.reason).seconds)
        assertEquals(3, reading())
        assertEquals(60, (currentTime - from) / 1000)
    }

    /** product R6, R8: each tracker of a product is reached with its own token and no other, a learning source with that of the first; they share one learning base, which keeps their equal numbers apart, and whose copy of the day waits for them all. */
    @Test
    fun reachesEachTrackerWithItsToken() = runTest {
        val names = listOf("app", "lib", "site")
        fun listed(name: String, host: String = name) = """{"name": "$name", "provider": "gitlab", "apiUrl": "https://$host.example.org/api/v4", "project": "group/$name"}"""
        fun product(trackers: String) = parseProduct("""{"name": "team", "learning": {"sources": ["group/library", "group/lib"]}, "product": {"trackers": [$trackers]}}""")
        val keyring = MemoryKeyring().apply { for (name in listOf("app", "lib")) set("team/trackers/$name", "token-$name") }
        // Each fake refuses every token but its own, and all of them have a work item 1.
        val fakes = names.associateWith { name -> FakeGitLab("token-$name").apply { addProject("group/$name", listOf(WorkItem(1, "One of $name", WorkItemState.OPEN, ""))) } }
        fakes.getValue("app").addProject("group/library", items(2))

        val product = product(names.joinToString { listed(it) })
        val tokens = names.map { LiveSecret(resolveToken(mapOf("HERMES_TOKEN_SITE" to "token-site"), keyring, product, it)) }
        openRecord(product.recorded().first(), createTempDirectory("product-record"), err::add)!!.use { record ->
            val dryRuns = product.trackers.map { DryRun(store, it.deliveryTracker) }
            val trackers = reach(product, tokens, dryRuns, Stores(store, record, emptyList())) { address -> mockClient(fakes.getValue(Url(address).host.substringBefore('.'))) }
            // "group/lib" is no project of the first tracker: only the source that exists is asked for below.
            assertEquals(listOf(listOf("group/library", "group/lib"), emptyList(), emptyList()), trackers.map { it.record!!.sources })
            assertEquals(listOf(1, 1, 1), refreshProduct(trackers, store).map { it.counts?.items })
            assertEquals(names.map { listOf("One of $it") }, product.trackers.map { one -> store.workItems(one.deliveryTracker.apiUrl, one.deliveryTracker.project).map { it.title } })

            // The refresh alone starts the copy and the first readings: nothing here does.
            until("the copy of the day") { record.copy(record.day()) != null }
            assertTrue(record.copy(record.day())!!.content!!.items >= 3, "the copy waits for every tracker")
            until("the learning source, then the refusal of the other") { record.state().projects.size == 4 && err.isNotEmpty() }
            assertEquals(
                setOf("app" to "group/app", "app" to "group/library", "lib" to "group/lib", "site" to "group/site"),
                record.state().projects.map { Url(it.tracker).host.substringBefore('.') to it.project }.toSet(),
            )
        }
        assertEquals(listOf("learning base: the source group/lib could not be read: project group/lib was not found (HTTP 404)"), err.distinct())

        // A project of the product has its own record: it is no learning source of its neighbour.
        assertEquals(listOf(listOf("group/library"), emptyList()), product("${listed("app")}, ${listed("lib", host = "app")}").recorded().map { it.learning!!.sources })
    }

    /** product R6: a tracker without its secret is not read, and the others are. */
    @Test
    fun skipsATrackerWithoutToken() = runTest {
        val said = refreshProduct(listOf(reached("app", tracker(2)), reached("lib", failing(TrackerError.NoToken()))), store).said(store, err::add)
        assertEquals("Refreshed: 2 work items read, 1 open, 1 closed, 0 no longer listed. lib: no token, not read." to true, said.text to said.failed)
        assertEquals(listOf(2, 0), listOf("app", "lib").map(::cached))
    }
}
