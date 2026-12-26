package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.request.post
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProductRefreshTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("product-refresh").resolve("local.db"))
    private val err = mutableListOf<String>()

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
        Reached(example.copy(deliveryTracker = example.deliveryTracker.copy(apiUrl = address, project = "group/$name", name = name)), tracker)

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
            application { refreshRoute(again[0].profile, again[0].tracker, store, notice, err::add, trackers = again) }
            client.post("/refresh")
        }
        val unread = listOf("lib could not be read: the tracker answered HTTP 500. Its data is from $day.", "new could not be read: the token was refused (HTTP 401). It was never read.")
        val said = notice.take()!!
        assertEquals("Refreshed: 5 work items read, 3 open, 2 closed, 0 no longer listed. ${unread.joinToString(" ")}" to true, said.text to said.failed)
        assertEquals(unread.map { "refresh: $it" }, err)
        assertEquals(listOf(4, 2, 0, 1), listOf("app", "lib", "new", "site").map(::cached))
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

    /** product R9: the wait the tracker asks for, then the same read again, 60 s at most in all for one refresh; beyond, it stops and says until when. */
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
        val until = Regex("lib asks to wait until (.*)\\. It was never read\\.").matchEntire(stopped.unread(store, alone = false)!!)!!.groupValues[1]
        assertTrue(until in listOf(before, Instant.now()).map { localTime(it.plusSeconds(30)) }, until)

        val (unsaid, none) = refreshed("lib", null)
        assertEquals("lib could not be read: the tracker's limit of requests is reached: try again later. It was never read." to 0L, unsaid.unread(store, alone = false) to none)
        assertEquals("The refresh failed: the tracker's limit of requests is reached: try again later. The cache is as it was.", unsaid.unread(store, alone = true))
    }

    /** product R6: a tracker without its secret is not read, and the others are. */
    @Test
    fun skipsATrackerWithoutToken() = runTest {
        val said = refreshProduct(listOf(reached("app", tracker(2)), reached("lib", failing(TrackerError.NoToken()))), store).said(store, err::add)
        assertEquals("Refreshed: 2 work items read, 1 open, 1 closed, 0 no longer listed. lib: no token, not read." to true, said.text to said.failed)
        assertEquals(listOf(2, 0), listOf("app", "lib").map(::cached))
    }
}
