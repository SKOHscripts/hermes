package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.history.historyRuns
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.Encrypting
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.ProtectionFile
import com.skohscripts.hermes.storage.StoreFiles
import com.skohscripts.hermes.core.product.productOf
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.install
import io.ktor.server.request.httpMethod
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.file.Path
import java.sql.DriverManager
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private val ITEMS = listOf("First", "Second").mapIndexed { index, title -> WorkItem(index + 1L, title, WorkItemState.OPEN, "") }

/** What the header and the page "Work items" say while HERMES reads by itself (storage R29), and how that page loads itself again. */
private const val CHIP = ">Reading the project</span>"
private const val FIRST = "<p>HERMES is reading the project for the first time: its work items show here once it has finished.</p>"
private const val AGAIN = "<meta content=\"5\" http-equiv=\"refresh\">"

/** What the home page says of a project that was never read, but while HERMES reads it (feature-guide R8). */
private const val UNREAD = "Nothing was read yet"

class AutoRefreshTest {
    private val dir = createTempDirectory("auto-refresh")
    private val example = parseProfile(File("../profiles/example.json").readText())

    private val morning = LocalDateTime.of(2026, 3, 10, 8, 0).atZone(ZoneId.systemDefault()).toInstant()
    private val time = Time(morning)
    private val store = LocalStore.open(dir.resolve("local.db"), time)
    private val roles = RoleStore(store, rounds = 1000)
    private val share = ShareLink(store, roles)
    private val notice = Notice()
    private val err = Collections.synchronizedList(mutableListOf<String>())
    private val refreshing = Mutex()
    private val syncing = Mutex()

    /** Completed when a form reaches the pages. */
    private val posted = CompletableDeferred<Unit>()
    private val address = "https://tracker.example.org/api/v4"

    @AfterTest
    fun close() = store.close()

    /** A tracker of [ITEMS], which counts its readings and does [before] in each of them, such as waiting or failing. */
    private class Asked(@Volatile var before: suspend () -> Unit = {}) : DeliveryTracker by InMemoryTracker(ITEMS) {
        private val readings = AtomicInteger()
        val times: Int get() = readings.get()

        override suspend fun workItems(): List<WorkItem> {
            readings.incrementAndGet()
            before()
            return ITEMS
        }
    }

    private fun failing(reason: TrackerError): suspend () -> Unit = { throw TrackerException(reason) }

    /** The project that HERMES reaches through [tracker], the only one of its product without a [name]. */
    private fun reached(tracker: DeliveryTracker, name: String? = null, hours: Int = 24) = Reached(
        example.copy(deliveryTracker = example.deliveryTracker.copy(apiUrl = address, project = "group/${name ?: "app"}", name = name.orEmpty(), refreshAfterHours = hours)),
        tracker, DryRun(store, example.deliveryTracker), name = name,
    )

    /** What HERMES reads the trackers with, which the page "Settings" may change. */
    @Volatile
    private var token = TEST_TOKEN

    private fun auto(vararg trackers: Reached) = AutoRefresh(trackers.toList(), store, err::add, listOf(refreshing, syncing), { token }) { time.now }

    /** Serves the pages of [trackers], which HERMES reads by itself with [auto]. */
    private fun pages(auto: AutoRefresh, vararg trackers: Reached, tour: Tour? = null, check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            install(RoleGate) {
                roles = this@AutoRefreshTest.roles
                share = this@AutoRefreshTest.share
                reading = auto::reading
                unread = { auto.tell() }
                this.tour = tour
            }
            intercept(ApplicationCallPipeline.Plugins) { if (context.request.httpMethod == HttpMethod.Post) posted.complete(Unit) }
            themeAssets()
            val here = { installation(neverRead = store.refreshedAt(address, "group/app") == null) }
            homePage({ here() }, notice)
            featuresPage { here() }
            refreshRoute(trackers.toList(), store, notice, err::add, refreshing, auto)
            backlogPage(trackers.toList(), store, notice)
            historyPage(trackers.first().profile, store)
            settingsPage(productOf(trackers.first().profile), null, null, emptyMap(), null, notice)
            autoRefresh(auto, HistoryReading(trackers.toList(), store, err::add))
        }
        startApplication()
        check(createClient { followRedirects = false })
    }

    /** Waits for what happens in the background, 20 s at most. */
    private suspend fun until(what: String, seen: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeoutOrNull(20.seconds) { while (!seen()) delay(10.milliseconds) } ?: fail("not seen: $what, $err")
    }

    /** Waits until HERMES no longer reads by itself, and holds nothing. */
    private suspend fun ended(auto: AutoRefresh) = until("the end of the reading") { !auto.reading() && !refreshing.isLocked && !syncing.isLocked }

    /** What the page [html] says at its top that HERMES could not read by itself (storage R29). */
    private fun unreadOf(html: String) = Regex("<main id=\"content\"[^>]*>\\s*$FAILED_NOTICE([^<]*)<").find(html)?.groupValues?.get(1)

    /** The entries of the history, by run, the last run first. */
    private fun runs(project: String = "group/app") = historyRuns(store.history(address, project, 100)).map { run -> run.source to run.entries.map { it.outcome to it.text } }

    /**
     * storage R28: a tracker is due when it was never read, when its data is as old as its profile says and, up to 24
     * hours, when its data is of an earlier day; with 0, never. Each tracker follows its own key.
     */
    @Test
    fun readsWhatIsDue() = runBlocking {
        /** Whether HERMES reads by itself a tracker of [hours], whose data is [age] old, or that was never read. */
        suspend fun due(hours: Int, age: Duration?): Boolean {
            val tracker = Asked()
            val one = reached(tracker, "every-$hours", hours)
            if (age != null) {
                time.now = morning
                store.replaceProjectCache(address, "group/every-$hours", emptyList(), emptyList())
                time += age
            }
            auto(one).start()?.join()
            return tracker.times == 1
        }
        assertEquals(listOf(true, true, true, false), listOf(24, 2, 48, 0).map { due(it, null) })
        // Once a day by default, from midnight on, whatever the hour of the last one.
        assertEquals(listOf(false, true), listOf(16.hours - 1.minutes, 16.hours).map { due(24, it) })
        assertEquals(listOf(false, true), listOf(2.hours - 1.minutes, 2.hours).map { due(2, it) })
        assertEquals(listOf(false, true), listOf(48.hours - 1.minutes, 48.hours).map { due(48, it) })
        assertFalse(due(0, 1000.hours))

        time.now = morning
        val trackers = listOf(24, 2, 0).map { hours -> Asked().let { it to reached(it, "each-$hours", hours) } }
        for ((_, one) in trackers) store.replaceProjectCache(address, one.profile.deliveryTracker.project, emptyList(), emptyList())
        time += 3.hours
        auto(*trackers.map { it.second }.toTypedArray()).start()!!.join()
        assertEquals(listOf(0, 1, 0), trackers.map { it.first.times })
    }

    /** product R52: HERMES says which of the trackers it is reading by itself: those that are due, until all of them are read. */
    @Test
    fun saysWhichTrackerItReads() = runBlocking {
        val answered = CompletableDeferred<Unit>()
        val app = reached(Asked(), "app")
        val lib = reached(Asked { answered.await() }, "lib")
        store.replaceProjectCache(address, "group/app", emptyList(), emptyList())
        val auto = auto(app, lib)
        fun read() = listOf(null, app, lib).map { auto.reading(it) }
        assertEquals(listOf(false, false, false), read())
        val started = auto.start()!!
        assertEquals(listOf(true, false, true), read())
        answered.complete(Unit)
        started.join()
        assertEquals(listOf(false, false, false), read())
    }

    /** storage R29: the page "Work items" that fills does not load itself again while it shows the card of the guided tour, whose buttons would lose the focus. */
    @Test
    fun doesNotLoadAgainOverTheTour() = runBlocking {
        val answered = CompletableDeferred<Unit>()
        val tracker = Asked { answered.await() }
        val one = reached(tracker)
        val auto = auto(one)
        store.saveSetting("", "", "guide:", """{"step":"work-items","day":"${java.time.LocalDate.now()}"}""")
        pages(auto, one, tour = Tour(store, { installation() })) { client ->
            auto.start()
            val html = client.get("/work-items").bodyAsText()
            assertTrue("Guided tour, step 1 of 7" in html && FIRST in html, html)
            assertFalse(AGAIN in html, html)
            answered.complete(Unit)
            ended(auto)
        }
    }

    /** storage R28: neither the start nor a page waits for the tracker that HERMES reads by itself; a stop ends the reading, of which nothing is kept. */
    @Test
    fun makesNoPageWait() {
        val tracker = Asked { awaitCancellation() }
        val one = reached(tracker)
        pages(auto(one), one) { client ->
            assertEquals(HttpStatusCode.OK, client.get("/work-items").status)
            until("the reading") { tracker.times == 1 }
            assertTrue(CHIP in client.get("/").bodyAsText())
        }
        assertEquals(1, tracker.times)
        assertNull(store.refreshedAt(address, "group/app"))
        assertEquals(emptyList(), runs())
        assertEquals(emptyList(), err)
        assertFalse(refreshing.isLocked || syncing.isLocked)
    }

    /**
     * storage R28: a page makes HERMES read what is due when somebody who may refresh opens it, never for a shared
     * view, somebody who is not signed in, another role or a file of the theme; a shared view does not say that it reads.
     */
    @Test
    fun readsForWhoMayRefresh() {
        store.replaceProjectCache(address, "group/app", ITEMS, emptyList())
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "Past" to roles.role(listOf(Permission.HISTORY_READ), "past-password")))
        share.create()
        val gate = CompletableDeferred<Unit>()
        val tracker = Asked { gate.await() }
        val one = reached(tracker)
        val auto = auto(one)
        pages(auto, one) { client ->
            suspend fun open(path: String, cookie: String?) = client.get(path) { cookie?.let { header(HttpHeaders.Cookie, it) } }
            val (admin, past) = listOf("Admin", "Past").map { "$SESSION_COOKIE=${roles.cookie(it)}" }
            val shared = "$SHARED_COOKIE=${share.cookie()}"
            // The pages open on data of this morning: nothing is due yet.
            assertEquals(HttpStatusCode.OK, open("/work-items", admin).status)
            assertEquals(false to 0, auto.reading() to tracker.times)
            time += 1.days
            val refused = listOf("/work-items" to null, "/work-items" to shared, "/" to shared, "/history" to past, "/work-items" to past, "/assets/tokens.css" to admin)
            assertEquals(listOf(303, 200, 200, 200, 403, 200), refused.map { (path, cookie) -> open(path, cookie).status.value })
            assertEquals(false to 0, auto.reading() to tracker.times)

            assertTrue(CHIP in open(FEATURES_PAGE, admin).bodyAsText())
            assertFalse(CHIP in open("/work-items", shared).bodyAsText())
            gate.complete(Unit)
            ended(auto)
            assertEquals(1, tracker.times)
        }
    }

    /**
     * storage R28: HERMES reads nothing by itself while a refresh or a synchronisation runs;
     * "Refresh" asked while it reads waits, takes what it read and reads the other trackers only.
     */
    @Test
    fun readsBesideNothing() = runBlocking {
        val app = Asked()
        val lib = Asked()
        val trackers = arrayOf(reached(app, "app"), reached(lib, "lib", hours = 0))
        val auto = auto(*trackers)
        for (lock in listOf(refreshing, syncing)) {
            lock.withLock { assertNull(auto.start()) }
            assertFalse(refreshing.isLocked || syncing.isLocked)
        }
        assertEquals(0, app.times)

        val gate = CompletableDeferred<Unit>()
        app.before = { gate.await() }
        pages(auto, *trackers) { client ->
            until("the reading") { app.times == 1 }
            assertTrue(refreshing.isLocked && syncing.isLocked)
            coroutineScope {
                val refresh = async { client.post("/refresh?back=/work-items") }
                posted.await()
                delay(300.milliseconds)
                assertFalse(refresh.isCompleted)
                gate.complete(Unit)
                assertEquals("/work-items", refresh.await().headers[HttpHeaders.Location])
            }
            assertEquals(listOf(1, 1), listOf(app.times, lib.times))
            assertEquals("Refreshed: 4 work items read, 4 open, 0 closed, 0 no longer listed.", noticeOf(client.get("/work-items").bodyAsText()))
        }
    }

    /** desktop R13: a restart cuts what HERMES reads by itself, which keeps nothing and starts no more, but not the synchronisation that waited for this reading; a restart refused leaves the reading to the next page. */
    @Test
    fun makesWayForARestart() = runBlocking {
        val tracker = Asked { awaitCancellation() }
        val auto = auto(reached(tracker))
        val restart = Restart(CompletableDeferred())
        restart.syncing = syncing
        restart.auto = auto
        auto.start()
        until("the reading") { tracker.times == 1 }
        val gate = CompletableDeferred<Unit>()
        val synchronisation = launch(start = CoroutineStart.UNDISPATCHED) { syncing.withLock { gate.await() } }
        assertEquals("HERMES did not restart: a synchronisation is not over. Try again once it ends.", restart.ask())
        gate.complete(Unit)
        synchronisation.join()

        auto.start()
        until("the reading of the next page") { tracker.times == 2 }
        assertNull(restart.ask())
        assertFalse(auto.reading())
        assertNull(auto.start())
        assertNull(store.refreshedAt(address, "group/app"))
    }

    /** storage R28: HERMES asks a tracker that it could not read nothing by itself for 15 minutes, or for as long as the tracker asks it to wait; after a "Refresh" that failed too. Another token ends this wait, and without any it asks nothing. */
    @Test
    fun leavesAFailedTrackerAlone() {
        val tracker = Asked(failing(TrackerError.HttpStatus(500)))
        val one = reached(tracker)
        val auto = auto(one)
        /** Checks that HERMES leaves the tracker alone until [wait] has passed, then reads it. */
        suspend fun leftAlone(wait: Duration) {
            time += wait - 1.seconds
            assertNull(auto.start())
            time += 1.seconds
            auto.start()!!.join()
        }
        pages(auto, one) { client ->
            ended(auto)
            assertEquals(1, tracker.times)
            tracker.before = failing(TrackerError.LimitReached(3600))
            leftAlone(15.minutes)
            // What nobody foresaw is a failure too, and frees what it held.
            tracker.before = { throw IllegalStateException() }
            leftAlone(60.minutes)
            // Its class is for the standard error alone.
            assertEquals(listOf("refresh: The refresh failed: an unexpected error. The cache is as it was.", "refresh: java.lang.IllegalStateException"), err.takeLast(2))
            tracker.before = failing(TrackerError.HttpStatus(500))
            time += 14.minutes
            client.post("/refresh")
            leftAlone(15.minutes)
            assertEquals(5, tracker.times)
            assertFalse(refreshing.isLocked || syncing.isLocked)

            // Without token nothing is asked; another one is tried at once, and its failure is news.
            token = ""
            time += 24.hours
            assertNull(auto.start())
            for (other in listOf("another", "a third")) {
                token = other
                auto.start()!!.join()
                assertTrue(auto.tell() != null)
                assertNull(auto.start())
            }
            assertEquals(7, tracker.times)
        }
    }

    /**
     * storage R28, R30: HERMES reads what is due once its pages open, at its start or at its unlock, before any page is
     * asked, then the history of what it read; without token it asks nothing, and a demo reads its project once, before
     * it listens, and no history.
     */
    @Test
    fun readsOnceThePagesOpen() = runBlocking {
        val server = FakeGitLabServer.start(DemoData.fake(TEST_TOKEN))
        val profile = dir.resolve("profile.json").apply {
            writeText(File("../profiles/example.json").readText().replace("https://gitlab.example.org/api/v4", server.apiUrl).replace("example-group/example-project", DemoData.PROJECT))
        }
        val token = mapOf(TOKEN_VARIABLE to TEST_TOKEN)

        /** Starts HERMES with [env], checks it, then stops it. */
        suspend fun started(env: Map<String, String>, vararg args: String = arrayOf("--profile", "$profile"), check: suspend (Launch.Running) -> Unit) {
            val running = assertIs<Launch.Running>(launch(args.toList(), env, MemoryKeyring(), {}, err::add, invented = ::smallProject) { null }, "$err")
            try {
                check(running)
            } finally {
                running.stop()
            }
        }

        fun Launch.Running.read() = store.refreshedAt(server.apiUrl, DemoData.PROJECT) != null && store.historyReadAt(server.apiUrl, DemoData.PROJECT) != null
        try {
            HttpClient { followRedirects = false }.use { client ->
                started(inClear(mapOf("XDG_DATA_HOME" to "$dir/clear")) + token) { running -> until("the reading of the start", running::read) }
                assertEquals(emptyList(), err)

                val locked = mapOf("XDG_DATA_HOME" to "$dir/locked") + token
                val folder = dataDirectory(locked).also(::createDataDirectory)
                val (protection, key) = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000)
                Encrypting(folder).encrypt(protection, key)
                started(locked) { running ->
                    assertTrue(running.locked)
                    client.submitForm("http://127.0.0.1:${running.port}/unlock", parameters { append("passphrase", "correct horse battery") })
                    until("the reading of the unlock") { !running.locked && running.read() }
                }
                assertEquals(emptyList(), err)

                started(inClear(mapOf("XDG_DATA_HOME" to "$dir/none"))) { running ->
                    assertFalse(CHIP in client.get("http://127.0.0.1:${running.port}/").bodyAsText())
                    assertFalse(running.read())
                }
                assertTrue(err.single().startsWith("no token for the delivery tracker"), "$err")

                val before = demoStores()
                started(emptyMap(), "--demo") { running ->
                    // As if the project of the demo had never been read.
                    DriverManager.getConnection("jdbc:sqlite:${(demoStores() - before).single()}").use { file -> file.createStatement().use { it.execute("DELETE FROM cache_refresh") } }
                    val page = client.get("http://127.0.0.1:${running.port}/work-items").bodyAsText()
                    assertTrue("never refreshed" in page && CHIP !in page, page)
                    // Its history is read once, as its dates need it (demo R9).
                    until("the history of the demo") { "The history of the tracker was never read" !in client.get("http://127.0.0.1:${running.port}/milestones").bodyAsText() }
                }
            }
        } finally {
            server.stop()
        }
    }

    private fun demoStores(): Set<Path> = Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("hermes-demo*").map { it.resolve("hermes/${StoreFiles.CACHE}") }.toSet()

    /**
     * storage R29: while HERMES reads by itself, every page says so in its header, and the page "Work items" with
     * nothing to show says that it fills and loads itself again; what was read is said by the history, by no notice.
     */
    @Test
    fun saysThatItReads() {
        val gate = CompletableDeferred<Unit>()
        val app = Asked { gate.await() }
        val trackers = arrayOf(reached(app, "app"), reached(Asked(), "lib"))
        val auto = auto(*trackers)
        pages(auto, *trackers) { client ->
            suspend fun page(path: String) = client.get(path).bodyAsText()
            until("the first tracker kept") { store.refreshedAt(address, "group/lib") != null }
            // The work items of one tracker are there: the page shows them, and does not load itself again.
            val part = page("/work-items")
            assertTrue(CHIP in part && "First" in part, part)
            assertFalse(FIRST in part || AGAIN in part, part)
            store.replaceProjectCache(address, "group/lib", emptyList(), emptyList())
            val empty = page("/work-items")
            for (said in listOf(CHIP, FIRST, AGAIN)) assertTrue(said in empty, "$said\n$empty")
            assertFalse("The cache holds no work item" in empty, empty)
            // A notice would go with the page.
            notice.set("Saved.")
            val noted = page("/work-items")
            assertTrue(FIRST in noted && noticeOf(noted) == "Saved.", noted)
            assertFalse(AGAIN in noted, noted)
            val home = page("/")
            assertTrue(CHIP in home, home)
            assertFalse(AGAIN in home || UNREAD in home, home)

            gate.complete(Unit)
            ended(auto)
            val read = page("/work-items")
            assertTrue("First" in read, read)
            assertFalse(CHIP in read || AGAIN in read, read)
            assertNull(noticeOf(read))
            val counts = "Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed."
            for (project in listOf("group/app", "group/lib")) assertEquals(listOf("refresh" to listOf(Outcome.OK to counts)), runs(project), project)
            assertTrue("refresh by HERMES itself" in page("/history"))
        }
        assertEquals(emptyList(), err)

        // A reading that ends while the page is made: the page has what it read.
        testApplication {
            application {
                install(RoleGate) {
                    roles = this@AutoRefreshTest.roles
                    reading = { (store.refreshedAt(address, "group/late") == null).also { store.replaceProjectCache(address, "group/late", ITEMS, emptyList()) } }
                }
                backlogPage(listOf(reached(Asked(), "late")), store, notice)
            }
            val late = client.get("/work-items").bodyAsText()
            assertTrue("First" in late, late)
        }
    }

    /**
     * work-queues R24: while HERMES reads by itself, "To do" says so of a project that was never read, beside the plan of another and
     * the sentence of an empty one, and does not load itself again; a reading that ends while the page is made is in the page.
     */
    @Test
    fun saysThatThePlanIsBeingRead() {
        store.replaceProjectCache(address, "group/lib", ITEMS, emptyList())
        store.replaceProjectCache(address, "group/site", emptyList(), emptyList())
        var ends = {}
        testApplication {
            application {
                install(RoleGate) {
                    roles = this@AutoRefreshTest.roles
                    reading = { true.also { ends() } }
                }
                toDoPage(listOf("app", "lib", "site").map { reached(Asked(), it) }, store, notice)
            }
            val first = FIRST.replace("<p>", "<p>app: ")
            val plan = client.get("/to-do").bodyAsText()
            for (said in listOf(first, "First", "<p>site: The project has no open work item")) assertTrue(said in plan, "$said\n$plan")
            assertFalse(AGAIN in plan || "refresh the backlog" in plan, plan)
            ends = { store.replaceProjectCache(address, "group/app", ITEMS, emptyList()) }
            assertFalse(first in client.get("/to-do").bodyAsText())
        }
    }

    /**
     * storage R29: a tracker that HERMES could not read by itself is said once, at the top of the next page that somebody
     * who may refresh opens, on the standard error and in the history; nobody else is told, and a page that loads itself
     * again leaves it to the next one. The same failure is said again after a success only, another one at once, one that
     * was read since no more, and one that "Refresh" waited for in its notice alone. What stopped several trackers without
     * being the error of one is said once.
     */
    @Test
    fun saysAFailureOnce() {
        roles.save(mapOf("Admin" to roles.role(Permission.entries, "admin-password"), "Past" to roles.role(listOf(Permission.HISTORY_READ), "past-password")))
        share.create()
        val app = Asked(failing(TrackerError.HttpStatus(500)))
        val trackers = arrayOf(reached(app, "app"), reached(Asked(), "lib", hours = 0))
        val auto = auto(*trackers)
        pages(auto, *trackers) { client ->
            val admin = "$SESSION_COOKIE=${roles.cookie("Admin")}"
            suspend fun open(path: String, cookie: String = admin) = client.get(path) { header(HttpHeaders.Cookie, cookie) }.bodyAsText()
            /** What the next two pages say, the first of which may make HERMES read. */
            suspend fun said() = listOf("/work-items", "/settings").mapNotNull { path -> unreadOf(open(path)).also { ended(auto) } }
            suspend fun later(): List<String> {
                time += 15.minutes
                return said()
            }
            val down = "app could not be read: the tracker answered HTTP 500. It was never read."
            val refused = "app could not be read: the token was refused (HTTP 401). It was never read."
            ended(auto)
            assertEquals(1, app.times)

            // A role that may not refresh, a shared view and a file leave it to somebody who may read it.
            for ((path, cookie) in listOf("/" to "$SESSION_COOKIE=${roles.cookie("Past")}", "/" to "$SHARED_COOKIE=${share.cookie()}", "/work-items.csv" to admin)) {
                assertFalse("HTTP 500" in open(path, cookie), "$path $cookie")
            }
            // So does a page that loads itself again, while HERMES tries once more.
            val gate = CompletableDeferred<Unit>()
            app.before = { gate.await(); throw TrackerException(TrackerError.HttpStatus(500)) }
            time += 15.minutes
            val filling = open("/work-items")
            assertTrue(AGAIN in filling && "HTTP 500" !in filling, filling)
            gate.complete(Unit)
            ended(auto)

            notice.set("Saved.")
            val home = open("/")
            assertEquals("Saved." to down, noticeOf(home) to unreadOf(home))
            // What to do about it follows, as after "Refresh" (providers R46).
            assertTrue("$down<br>app: The tracker has a problem of its own. Try again later.</p>" in home, home)
            // Nothing was read, and HERMES rests: "Refresh" is what fills the pages.
            assertTrue(UNREAD in home, home)
            assertEquals(emptyList(), said())
            assertEquals(emptyList(), later())
            assertEquals(3, app.times)
            app.before = failing(TrackerError.TokenRefused())
            assertEquals(listOf(refused), later())
            assertEquals(listOf(down, refused).map { "refresh: $it" }, err)
            assertEquals(listOf(refused, down).map { "refresh" to listOf(Outcome.ERROR to it) }, runs())

            app.before = {}
            val read = localTime(time.now + 15.minutes.toJavaDuration())
            assertEquals(emptyList(), later())
            time += 1.days
            app.before = failing(TrackerError.TokenRefused())
            assertEquals(listOf("app could not be read: the token was refused (HTTP 401). Its data is from $read."), said())

            // Read since, by a synchronisation for example: nothing is left to say.
            app.before = failing(TrackerError.HttpStatus(503))
            time += 15.minutes
            auto.start()!!.join()
            time += 1.minutes
            store.replaceProjectCache(address, "group/app", ITEMS, emptyList())
            assertEquals(emptyList(), said())

            // "Refresh", asked while HERMES reads, says itself what that reading could not read.
            val again = CompletableDeferred<Unit>()
            app.before = { again.await(); throw TrackerException(TrackerError.HttpStatus(503)) }
            val since = localTime(time.now)
            time += 1.days
            coroutineScope {
                open("/history")
                assertTrue(auto.reading())
                val refresh = async { client.post("/refresh?back=/work-items") { header(HttpHeaders.Cookie, admin) } }
                posted.await()
                delay(300.milliseconds)
                again.complete(Unit)
                refresh.await()
            }
            assertEquals(8, app.times)
            val shown = open("/work-items")
            assertEquals(
                "failed: Refreshed: 2 work items read, 2 open, 0 closed, 0 no longer listed. app could not be read: the tracker answered HTTP 503. Its data is from $since." to null,
                noticeOf(shown) to unreadOf(shown),
            )
            assertEquals(emptyList(), said())

            // Words that name no tracker are said once, whichever readings they stopped.
            val both = listOf("first", "second").map { reached(Asked { throw IllegalStateException("broken") }, it) }.toTypedArray()
            val alone = auto(*both)
            store.replaceProjectCache(address, "group/second", ITEMS, emptyList())
            repeat(2) {
                alone.start()!!.join()
                time += 1.days
            }
            assertEquals("The refresh failed: broken. The cache is as it was.", alone.tell()?.text)
        }
    }
}
