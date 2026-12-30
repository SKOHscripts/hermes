package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Allowance
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.ItemPage
import com.skohscripts.hermes.core.ItemPages
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.ReadHistory
import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.CutReading
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant

class HistoryReadingTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val address = "https://tracker.example.org/api/v4"
    private val elsewhere = "https://other.example.org/api/v4"
    private val time = Time(LocalDateTime.of(2026, 3, 10, 8, 0).atZone(ZoneId.systemDefault()).toInstant())
    private val store = LocalStore.open(createTempDirectory("history-reading").resolve("local.db"), time)
    private val roles = RoleStore(store, rounds = 1000)
    private val share = ShareLink(store, roles)
    private val err = Collections.synchronizedList(mutableListOf<String>())

    @AfterTest
    fun close() = store.close()

    /** A work item of the release 0.2, ready, and [changed] at that time. */
    private fun item(number: Long, changed: String = "2026-03-01T08:00:00Z") =
        WorkItem(number, "Item $number", WorkItemState.OPEN, "", labels = listOf("state::ready"), milestone = "0.2", createdAt = "2026-01-05T09:00:00Z", updatedAt = changed)

    /**
     * A tracker of [items] with their past: each entered its release on 1 February and was in "state::doing" from the 2nd, for as
     * many days as its number. It does [before] at each request for the history of a work item, such as waiting or refusing, and
     * notes the work items it gave the history of in [given]. It does [listing] before it gives them all to a refresh.
     */
    private class Past(@Volatile var items: List<WorkItem>, @Volatile var before: suspend (Long) -> Unit = {}) : DeliveryTracker by InMemoryTracker(emptyList()) {
        val given: MutableList<Long> = Collections.synchronizedList(mutableListOf())
        override val capabilities = setOf(Capability.HISTORY)

        @Volatile
        override var allowance: Allowance? = null
        override var pages: ItemPages? = null

        /** Whether it gives the histories of several work items at once, noted in [given] too. */
        @Volatile
        var together: (() -> Unit)? = null
        override suspend fun histories(numbers: List<Long>, comments: Boolean): Map<Long, ReadHistory> {
            val asked = together ?: return emptyMap()
            asked()
            return numbers.associateWith { ReadHistory(milestoneEvents(it), labelEvents(it)) }
        }

        @Volatile
        var listing: suspend () -> Unit = {}
        override suspend fun workItems(): List<WorkItem> {
            listing()
            return items
        }

        override suspend fun milestoneEvents(number: Long): List<HistoryEvent> {
            before(number)
            return listOf(HistoryEvent(1, true, "2026-02-01T08:00:00Z", "0.2"))
        }

        override suspend fun labelEvents(number: Long): List<HistoryEvent> {
            before(number)
            given += number
            val left = "${LocalDate.of(2026, 2, 2).plusDays(number)}T08:00:00Z"
            return listOf(HistoryEvent(2, true, "2026-02-02T08:00:00Z", "state::doing"), HistoryEvent(3, false, left, "state::doing"), HistoryEvent(4, true, left, "state::ready"))
        }
    }

    /** The project that HERMES reaches through [tracker] at [api], the only one of its product when it has no [name]. */
    private fun reached(tracker: DeliveryTracker, hours: Int = 24, name: String? = null, api: String = address) = Reached(
        example.copy(deliveryTracker = example.deliveryTracker.copy(apiUrl = api, project = "group/${name ?: "app"}", refreshAfterHours = hours)), tracker, DryRun(store, example.deliveryTracker), name = name,
    )

    /** The same, once a refresh read the work items of [past]. */
    private fun refreshed(past: Past, hours: Int = 24, name: String? = null, api: String = address) = reached(past, hours, name, api).also { one ->
        one.profile.deliveryTracker.let { store.replaceProjectCache(it.apiUrl, it.project, past.items, emptyList(), one.profile.tracking()) }
    }

    /** The tracker of [past] counts [limit] requests an hour, [left] of them left in the one that runs; two of them read a work item, each after [before]. */
    private fun counting(past: Past, left: Long, limit: Long = 100, before: suspend (Long) -> Unit = {}) {
        fun hour(left: Long) = Allowance(limit, left, time.now.plusSeconds(3600).toKotlinInstant())
        past.allowance = hour(left)
        past.before = { number ->
            before(number)
            past.allowance = past.allowance!!.let { if (it.until.toJavaInstant() <= time.now) hour(limit - 1) else it.copy(left = it.left - 1) }
        }
    }

    private fun reading(vararg ones: Reached, pause: suspend (Long) -> Unit = { awaitCancellation() }) = HistoryReading(ones.toList(), store, err::add, pause = pause) { time.now }

    /** Serves the pages of [ones], the first of which HERMES refreshes by itself. */
    private fun pages(vararg ones: Reached, check: suspend (HttpClient, HistoryReading) -> Unit) = testApplication {
        val history = reading(*ones)
        application {
            install(RoleGate) {
                roles = this@HistoryReadingTest.roles
                share = this@HistoryReadingTest.share
            }
            val notice = Notice()
            val refreshing = Mutex()
            val auto = AutoRefresh(ones.take(1), store, err::add, listOf(refreshing), token = { TEST_TOKEN }) { time.now }
            refreshRoute(ones.toList(), store, notice, err::add, refreshing, auto, history)
            milestonesPage(ones.toList(), store, notice, err::add, history = history) { "2026-03-10" }
            autoRefresh(auto, history)
        }
        startApplication()
        check(createClient { followRedirects = false }, history)
    }

    /** Waits for what happens in the background, 20 s at most. */
    private suspend fun until(what: String, seen: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeoutOrNull(20.seconds) { while (!seen()) delay(10.milliseconds) } ?: fail("not seen: $what, $err")
    }

    private fun readAt(project: String = "group/app", api: String = address) = store.historyReadAt(api, project)

    /** What the figures rest on: the days that each work item entered its release and its state, and the days of the stays. */
    private fun figures() = store.workItems(address, "group/app").map { Triple(it.number, it.releaseSince, it.stateSince) } to store.stateDurations(address, "group/app")

    /** The same, once the history of [numbers] was read. */
    private fun settled(vararg numbers: Long) =
        numbers.map { Triple(it, "2026-02-01", "${LocalDate.of(2026, 2, 2).plusDays(it)}") } to numbers.map { StateDuration("state::doing", it.toInt()) }

    /**
     * machine-learning R19, R50: once the whole history was read, the forecasts of the day are recorded again, and the dates are compared
     * with those of that day on; a project that no refresh read that day gets no forecast of it.
     */
    @Test
    fun recordsTheForecastsOfTheDayAgain() = runTest {
        val past = Past((1L..3L).map(::item))
        val (profile, other) = listOf("app", "lib").map { name -> reached(past, name = name).profile }
        openRecord(profile, createTempDirectory("history-reading"), err::add, time)!!.use { record ->
            val ones = listOf(Reached(profile, past, DryRun(store, profile.deliveryTracker), record), Reached(other, past, DryRun(store, other.deliveryTracker), record.of(other)))
            suspend fun refresh(one: Reached) = refreshCache(past, store, one.profile.deliveryTracker, one.profile.tracking(), one.record)
            ones.forEach { refresh(it) }
            time += 1.days
            refresh(ones.first())
            assertEquals("2026-03-10", record.timeline?.since)
            assertEquals("2026-03-10", record.timeline?.dayFor(null))
            HistoryReading(ones, store, err::add) { time.now }.use {
                it.ask()
                until("the forecasts of the day, again") { record.timeline?.since == "2026-03-11" }
            }
            assertEquals(null, ones.last().record!!.timeline?.dayFor(null))
        }
        assertEquals(emptyList(), err)
    }

    /** product R37: the dates wait for a history that is still to be read, and no longer once the tracker refuses it; an answer that may come later keeps them waiting. */
    @Test
    fun aRefusedHistoryIsNotAwaited() = runTest {
        val past = Past((1L..3L).map(::item))
        val profile = reached(past).profile
        val delivery = profile.deliveryTracker
        openRecord(profile, createTempDirectory("history-reading"), err::add, time)!!.use { record ->
            val one = Reached(profile, past, DryRun(store, delivery), record)
            record.waitsForHistory { store.historyReadAt(delivery.apiUrl, delivery.project) == null }
            refreshCache(past, store, delivery, profile.tracking(), record)
            fun awaited() = record.past?.past?.reading?.unread?.map { it.project }
            for ((error, expected) in listOf(TrackerError.WebPage() to listOf(delivery.project), TrackerError.AccessDenied(delivery.project) to emptyList())) {
                past.before = { throw TrackerException(error) }
                reading(one).use { history ->
                    history.ask()
                    until("the refusal") { history.of(one)?.error == error.message }
                }
                record.replay().join()
                assertEquals(expected, awaited())
            }
        }
    }

    /**
     * storage R30: once HERMES has refreshed a project for the first time, it reads its history by itself, before any page is asked;
     * then nothing more for 30 days, after which it asks for what changed only.
     */
    @Test
    fun readsBehindTheRefresh() {
        val past = Past((1L..3L).map(::item))
        pages(reached(past)) { client, _ ->
            until("the history") { readAt() != null }
            assertEquals(listOf(1L, 2L, 3L), past.given)
            assertEquals(settled(1, 2, 3), figures())

            val first = readAt()
            past.items = listOf(item(1), item(2, "2026-03-20T08:00:00Z"), item(3))
            time += 29.days
            client.get("/milestones")
            until("the refresh") { store.refreshedAt(address, "group/app") == time.now }
            client.get("/milestones")
            delay(200.milliseconds)
            assertEquals(first, readAt())
            // The 30th day counts whole, as on the page.
            time += 1.days - 1.hours
            client.get("/milestones")
            until("the history again") { readAt() == time.now }
            assertEquals(listOf(1L, 2L, 3L, 2L), past.given)
            assertEquals(settled(1, 2, 3), figures())
        }
        assertEquals(emptyList(), err)
    }

    /**
     * storage R30: after a month without HERMES, it reads the history of what the refresh brings, however long that takes: once what a stop had left was
     * read beside that refresh, and when the history had been read to its end.
     */
    @Test
    fun readsWhatAMonthAwayChanged() {
        val past = Past((1L..3L).map(::item)) { if (it == 3L) awaitCancellation() }
        pages(reached(past)) { _, _ -> until("the third work item") { past.given == listOf(1L, 2L) } }
        past.before = {}
        for ((changed, left) in listOf("2026-04-20T08:00:00Z" to listOf(3L), "2026-06-01T08:00:00Z" to emptyList())) {
            val gate = CompletableDeferred<Unit>()
            past.listing = { gate.await() }
            past.items = listOf(item(1), item(2, changed), item(3))
            past.given.clear()
            time += 45.days
            val one = reached(past)
            pages(one) { _, history ->
                until("what was left") { past.given == left && history.of(one) == null }
                delay(200.milliseconds)
                gate.complete(Unit)
                until("what changed by $changed") { past.given == left + 2L }
            }
        }
        assertEquals(emptyList(), err)
    }

    /** storage R26: whoever asks makes a reading go on from the very moment when it comes to rest, here 100 times: the try that ends answers for nobody else. */
    @Test
    fun goesOnFromTheMomentItRests() = runBlocking {
        val tries = AtomicInteger()
        val past = Past(listOf(item(1))) { tries.incrementAndGet(); throw TrackerException(TrackerError.LimitReached(3600)) }
        val one = refreshed(past)
        reading(one).use { history ->
            fun rests() = history.of(one)?.until?.let { it > time.now } == true
            repeat(100) {
                time += 2.hours
                history.start()
                withTimeout(20.seconds) { while (!rests()) yield() }
                val before = tries.get()
                history.ask()
                until("another try") { tries.get() > before && rests() }
            }
        }
    }

    /** storage R30: with `refreshAfterHours` at 0, HERMES reads the history only behind a refresh asked since it started. */
    @Test
    fun waitsForTheRefreshAskedFor() = runBlocking {
        val past = Past(listOf(item(1)))
        val one = refreshed(past, hours = 0)
        time += 1.minutes
        reading(one).use { history ->
            history.start()
            delay(200.milliseconds)
            assertEquals(emptyList(), past.given)
            time += 1.minutes
            refreshed(past, hours = 0)
            history.start()
            until("the history") { readAt() != null }
        }
        assertEquals(listOf(1L), past.given)
    }

    /**
     * storage R30: a reading that the tracker stops goes on from there by itself, without a page: after the wait that the tracker
     * asks for, one minute when its limit names none, 15 minutes after another failure or a try that read nothing, unless the tracker
     * asks for longer. The standard error says what stopped it, once when the next try stops for the same reason.
     */
    @Test
    fun goesOnByItself() = runBlocking {
        val down = TrackerError.Unreachable("tracker.example.org", NoAnswer.FAILED)
        // What the tracker answers to each request, in turn: two for a work item, then nothing but answers.
        val answers = ArrayDeque(
            listOf(
                null, null, TrackerError.LimitReached(3600),
                null, null, TrackerError.LimitReached(null),
                TrackerError.LimitReached(null),
                // The tracker refuses a work item, then the one it gave before: it is the tracker.
                null, null, TrackerError.HttpStatus(500), down,
                TrackerError.LimitReached(5000),
            ),
        )
        val past = Past((1L..6L).map(::item)) { answers.removeFirstOrNull()?.let { throw TrackerException(it) } }
        val waited = Collections.synchronizedList(mutableListOf<Long>())
        val one = refreshed(past)
        val before = figures()
        reading(one) { seconds ->
            assertEquals(before to null, figures() to readAt())
            waited += seconds
            time += seconds.seconds
        }.use { history ->
            history.start()
            until("the end") { readAt() != null && history.of(one) == null }
        }
        assertEquals(listOf(3600L, 60L, 900L, 900L, 5000L), waited)
        assertEquals((1L..6L).toList(), past.given)
        assertEquals(settled(1, 2, 3, 4, 5, 6), figures())
        val limit = "the tracker's limit of requests is reached:"
        assertEquals(
            listOf("$limit it answers again in 60 min", "$limit try again later", down.message, "$limit it answers again in 84 min")
                .map { "history: The history could not be read: $it. Nothing was changed." },
            err,
        )
    }

    /**
     * storage R30: when HERMES stops, the reading stops and keeps what it read; the next start goes on from there. So does a page
     * opened once a wait is over, when the machine slept through it.
     */
    @Test
    fun goesOnAfterAStop() = runBlocking {
        val past = Past((1L..5L).map(::item)) { if (it == 3L) awaitCancellation() }
        val one = refreshed(past)
        val before = figures()
        reading(one).use { history ->
            history.start()
            until("the third work item") { history.of(one)?.read == 2 }
        }
        assertEquals(CutReading(2, 5), store.cutReading(one.profile.deliveryTracker))
        assertEquals(before to null, figures() to readAt())

        past.before = { if (it == 4L) throw TrackerException(TrackerError.LimitReached(3600)) }
        reading(one).use { history ->
            history.start()
            until("the wait") { history.of(one)?.until != null }
            past.before = {}
            time += 59.minutes
            history.start()
            delay(200.milliseconds)
            assertEquals(listOf(1L, 2L, 3L), past.given)
            time += 1.minutes
            history.start()
            until("the end") { readAt() != null }
        }
        assertEquals((1L..5L).toList(), past.given)
        assertEquals(settled(1, 2, 3, 4, 5), figures())
        assertNull(store.cutReading(one.profile.deliveryTracker))
    }

    /**
     * storage R32: a reading that HERMES started by itself leaves a fifth of the limit of the tracker to the other tools of the person, or what a
     * synchronisation can take there, here 30 open work items and a tenth of 30, when that is more and the limit can hold it: it rests until the
     * tracker counts again, then goes on, without a page and without an error.
     */
    @Test
    fun leavesAFifthOfTheLimit() = runBlocking {
        val past = Past((1L..30L).map(::item))
        counting(past, left = 47, limit = 200)
        val limits = listOf(50L, 30L, 200L).iterator()
        val waited = Collections.synchronizedList(mutableListOf<Pair<Long, Int>>())
        val one = refreshed(past)
        // Another address has a limit of its own.
        reading(one, refreshed(Past(past.items), name = "far", api = elsewhere)) { seconds ->
            waited += seconds to past.given.size
            time += seconds.seconds
            limits.next().let { counting(past, left = it, limit = it) }
        }.use { history ->
            history.start()
            until("the end") { readAt() != null && history.of(one) == null }
        }
        // 40 are left of 200, 33 of 50, and 6 of 30, too few for a synchronisation.
        assertEquals(listOf(3601L to 4, 3601L to 13, 3601L to 25), waited)
        assertEquals((1L..30L).toList(), past.given)
        assertEquals(emptyList(), err)
    }

    /** storage R32, R35: what a request already brought is used, whatever it left of the limit: the reading rests before the next one. */
    @Test
    fun usesWhatItBroughtBeforeItRests() = runBlocking {
        val past = Past((1L..60L).map(::item))
        past.together = { counting(past, left = 1, limit = 200) }
        val waited = Collections.synchronizedList(mutableListOf<Int>())
        val one = refreshed(past)
        reading(one) { seconds ->
            waited += past.given.size
            time += seconds.seconds
            past.allowance = null
        }.use { history ->
            history.start()
            until("the end") { readAt() != null && history.of(one) == null }
        }
        assertEquals(listOf(50), waited)
        assertEquals((1L..60L).toList(), past.given)
    }

    /**
     * storage R26, R32: a reading that a person asked for, one that ran or rested by itself included, leaves a tenth of the limit, or what a
     * synchronisation can take, here 12 open work items and a tenth of 12, and that through its rests, until it ends. The page says why it rests,
     * and no notice does.
     */
    @Test
    fun goesFurtherWhenAsked() {
        val gate = CompletableDeferred<Unit>()
        val past = Past((1L..12L).map(::item))
        counting(past, left = 23) { if (it == 2L) gate.await() }
        val one = reached(past)
        pages(one) { client, history ->
            suspend fun rests(read: Int, given: Int) {
                until("the rest after $given") { past.given.size == given && history.of(one)?.until != null }
                val page = client.get("/milestones").bodyAsText()
                val sentence = "The history of the tracker was read for $read of 12 work items: HERMES leaves the last requests that the tracker allows to your " +
                    "other tools, and goes on by itself at ${localTime(time.now.plusSeconds(3601))}."
                assertTrue(sentence in page && noticeOf(page) == null, page)
            }

            until("the second work item") { history.of(one)?.read == 1 }
            client.post("/refresh/history")
            gate.complete(Unit)
            rests(read = 5, given = 5)
            time += 3601.seconds
            counting(past, left = 19, limit = 50)
            client.get("/milestones")
            rests(read = 8, given = 8)
            time += 3601.seconds
            counting(past, left = 100)
            client.get("/milestones")
            until("the end") { readAt() != null && history.of(one) == null }

            // The next one is HERMES's own again, until somebody asks.
            past.items = (1L..12L).map { item(it, "2026-04-01T08:00:00Z") }
            time += 30.days
            counting(past, left = 25, limit = 200)
            client.get("/milestones")
            rests(read = 0, given = 12)
            client.post("/refresh/history")
            rests(read = 3, given = 15)
        }
        assertEquals(emptyList(), err)
    }

    /**
     * storage R26, R33: the trackers at one address are read one after the other, beside that of another address. The page says that a tracker waits
     * for its turn, which comes once the reading before it ends or rests; and HERMES stops while one is read and another one waits.
     */
    @Test
    fun takesTurnsAtAnAddress() {
        val gate = CompletableDeferred<Unit>()
        val app = Past((1L..3L).map(::item))
        counting(app, left = 23) { if (it == 2L) gate.await() }
        val lib = Past(listOf(item(1)))
        val far = Past(listOf(item(1)))
        val first = reached(app, name = "app")
        val second = reached(lib, name = "lib")
        pages(first, second, reached(far, name = "far", api = elsewhere)) { client, history ->
            until("the second work item of app") { history.of(first)?.read == 1 }
            refreshed(lib, name = "lib")
            refreshed(far, name = "far", api = elsewhere)
            client.get("/milestones")
            until("the end of far") { readAt("group/far", elsewhere) != null }
            until("the wait of lib") { history.of(second)?.queued == true }
            val page = client.get("/milestones").bodyAsText()
            assertTrue("The history of the tracker waits for its turn: HERMES reads the trackers at one address one after the other." in page && "was never read" !in page, page)
            assertEquals(emptyList(), lib.given)

            // One that rests keeps nobody waiting.
            gate.complete(Unit)
            until("the end of lib") { readAt("group/lib") != null && history.of(second) == null }
            assertTrue(history.of(first)?.until != null)

            for (past in listOf(app, lib)) past.before = { awaitCancellation() }
            client.post("/refresh/history")
            until("one of the two that waits") { listOf(first, second).count { history.of(it)?.queued == true } == 1 }
        }
        assertEquals(CutReading(2, 3), store.cutReading(first.profile.deliveryTracker))
        assertEquals(emptyList(), err)
    }

    /** storage R25, R28: "Refresh" does not wait for a reading of the history, which reads what changed or came meanwhile before it writes anything. */
    @Test
    fun letsTheRefreshPass() {
        val gate = CompletableDeferred<Unit>()
        val past = Past((1L..3L).map(::item)) { if (it == 3L) gate.await() }
        pages(reached(past)) { client, history ->
            until("the third work item") { store.refreshedAt(address, "group/app") != null && past.given == listOf(1L, 2L) }
            past.items = listOf(item(1, "2026-03-09T08:00:00Z"), item(3), item(4))
            assertEquals("/milestones", client.post("/refresh?back=/milestones").headers[HttpHeaders.Location])
            assertEquals(listOf(1L, 3L, 4L), store.workItems(address, "group/app").map { it.number })
            assertNull(readAt())
            gate.complete(Unit)
            until("the end") { readAt() != null }
            assertEquals(listOf(1L, 2L, 3L, 1L, 4L), past.given)
            assertEquals(settled(1, 3, 4), figures())
        }
        assertEquals(emptyList(), err)
    }

    /** storage R26: the home page says after the last refresh how far the first reading of the history is, of the open work items alone for a tracker read page after page, and nothing once it has ended, nor when it starts again. */
    @Test
    fun saysTheFirstReadingElsewhere() = testApplication {
        val gate = CompletableDeferred<Unit>()
        val whole = Past((1L..3L).map(::item)) { if (it == 3L) gate.await() }
        val open = Past(listOf(item(1), item(2), item(3).copy(state = WorkItemState.CLOSED))) { if (it == 2L) gate.await() }.apply {
            pages = object : ItemPages {
                override suspend fun page(place: String?): ItemPage = fail("no page is read")
                override suspend fun count() = 3
                override suspend fun milestones(projects: Set<Long>) = emptyList<Milestone>()
            }
        }
        val ones = listOf(refreshed(whole), refreshed(open, name = "desk", api = elsewhere))
        val history = reading(*ones.toTypedArray())
        application {
            val first = ones.first()
            homePage({ installation() }, today = Today(ones, store, LinkSync(first.profile, store, first.dryRun, tracker = first.tracker), Insights(ones, store), err::add, history))
        }
        assertEquals(listOf(null, null), ones.map(history::progress))
        history.start()
        until("the third and the second") { history.of(ones[0])?.read == 2 && history.of(ones[1])?.read == 1 }
        client.get("/").bodyAsText().let { for (part in listOf("past read for 2 of its 3 work items, about ", "past read for 1 of its 2 open work items, about ")) assertTrue(part in it, "$part, $it") }
        gate.complete(Unit)
        until("the end of both") { ones.all { history.of(it) == null } }
        assertTrue("past read" !in client.get("/").bodyAsText())
        whole.before = { awaitCancellation() }
        withTimeoutOrNull(100) { history.ask() }
        until("the second reading") { history.of(ones[0]) != null }
        assertNull(history.progress(ones[0]))
        history.close()
    }

    /**
     * storage R26: the page "Milestones" says how far the reading is and how long it still takes, then when it goes on, with what
     * stopped it for whoever may refresh and not for a shared view, then when the history was read. "Read the history" joins a reading
     * that runs, whose end no notice waits for, and makes one that stopped go on at once.
     */
    @Test
    fun saysWhereItStands() {
        share.create()
        val gate = CompletableDeferred<Unit>()
        var refusal: TrackerError? = TrackerError.LimitReached(3600)
        val past = Past((1L..3L).map(::item)) { number ->
            if (number == 3L) {
                gate.await()
                refusal?.let { throw TrackerException(it) }
            }
        }
        val one = reached(past)
        pages(one) { client, history ->
            suspend fun page(cookie: String? = null) = client.get("/milestones") { cookie?.let { header(HttpHeaders.Cookie, it) } }.bodyAsText()
            fun line(page: String) = Regex("<p(?: class=\"muted\")?>([^<]*[Hh]istory of the tracker[^<]*)</p>").find(page)?.groupValues?.get(1).orEmpty()
            until("the third work item") { history.of(one)?.read == 2 }
            val running = Regex("HERMES is reading the history of the tracker: 2 of 3 work items read, about \\d+ s left\\. The figures use it once it is read to its end\\.")
            assertTrue(running.matches(line(page())), line(page()))
            assertEquals("/milestones", client.post("/refresh/history").headers[HttpHeaders.Location])
            page().let { assertTrue(noticeOf(it) == null && running.matches(line(it)), it) }

            gate.complete(Unit)
            until("the wait") { history.of(one)?.until != null }
            val waits = "The history of the tracker was read for 2 of 3 work items: HERMES goes on by itself at ${localTime(time.now.plusSeconds(3600))}."
            assertEquals("$waits What stopped it: the tracker's limit of requests is reached: it answers again in 60 min.", line(page()))
            // A shared view exists beside roles only.
            roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password")))
            assertEquals(waits, line(page("$SHARED_COOKIE=${share.cookie()}")))
            roles.save(emptyMap())

            refusal = null
            client.post("/refresh/history")
            page().let {
                assertEquals("History read for 3 work items: 3 release entry days settled, 3 stays in a state found, 0 skipped.", noticeOf(it))
                assertEquals("History of the tracker read on ${localTime(time.now)}.", line(it))
            }
            assertEquals(listOf(1L, 2L, 3L), past.given)

            // Asked again once it was read to its end: every work item.
            client.post("/refresh/history")
            assertEquals(listOf(1L, 2L, 3L, 1L, 2L, 3L), past.given)
        }
    }
}
