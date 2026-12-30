package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpMethod
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds

/** How long HERMES leaves alone a tracker that it could not read, unless the tracker asks for longer (storage R28, R30). */
internal const val REST_SECONDS = 15 * 60L

/** The age, in hours, up to which data of an earlier day is due too (storage R28). */
private const val DAY_HOURS = 24

/** The seconds after which what a whole reading brought is taken again, when something else was reading or writing. */
private const val TAKEN_AGAIN = 30L

/** The source of its runs in the history (history R1). */
private const val SOURCE = "refresh"

/**
 * The refreshes that HERMES starts by itself (storage R28, R29): it reads those of the [trackers] whose data is due, in
 * the background, while it holds the [locks] of all that reads or writes the project.
 */
internal class AutoRefresh(
    private val trackers: List<Reached>,
    private val store: LocalStore,
    private val err: (String) -> Unit,
    private val locks: List<Mutex>,
    /** What HERMES reads a tracker with now, empty without token: the page "Settings" may change it (settings R9). */
    private val token: (Reached) -> String,
    private val pause: suspend (seconds: Long) -> Unit = { delay(it.seconds) },
    private val now: () -> Instant = Instant::now,
) : AutoCloseable {
    /**
     * A tracker that could not be read: [why], [until] when it is left alone, the time of its [data] then, which a refresh that
     * succeeds moves, the [token] that did not read it, and the sentence that says so, [unsaid] until somebody has it.
     */
    private class Unread(val why: KClass<*>, val until: Instant, val data: Instant?, val token: String, val unsaid: AtomicReference<Said?>)

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val unread = ConcurrentHashMap<Reached, Unread>()

    /** The trackers that HERMES is reading by itself now (storage R29, product R52). */
    @Volatile
    private var underWay: List<Reached> = emptyList()

    /** The whole readings that run beside the [locks], those of the trackers read page after page (storage R38), and those that somebody asked for. */
    private val whole = ConcurrentHashMap<Reached, Job>()
    private val wanted: MutableSet<Reached> = ConcurrentHashMap.newKeySet()

    /** Whether HERMES is reading by itself now, or whether it is reading this [one]: of the whole readings, the first one alone, as the pages show the last data meanwhile. */
    fun reading(one: Reached? = null): Boolean =
        if (one == null) underWay.isNotEmpty() || whole.keys.any(::first) else one in underWay || first(one)

    private fun first(one: Reached) = whole[one]?.isActive == true && dataOf(one) == null

    /** How far the first readings are that run now, `null` when none does (storage R38). */
    fun progress(): String? = whole.keys.filter(::first).mapNotNull { one -> store.firstReading(one.profile.deliveryTracker)?.let(one::said) }.takeIf { it.isNotEmpty() }?.joinToString(" ")

    /** What the last of its readings gave, another list each time: "Refresh" takes the one that ended while it waited (storage R28). */
    @Volatile
    var last: List<Refreshed> = emptyList()
        private set

    /** Starts to read what is due and gives that reading; `null` when nothing is, or while something else reads or writes. It blocks for a look at [store] only. */
    fun start(): Job? {
        for (one in trackers) if (wholeDue(one)) readWhole(one)
        if (due().isEmpty()) return null
        val held = locks.takeWhile { it.tryLock() }
        var started: Job? = null
        try {
            // Looked at again: what held the locks until now may have read it.
            val due = if (held.size == locks.size) due() else emptyList()
            if (due.isNotEmpty()) {
                underWay = due
                started = background.launch { read(due) }
            }
        } finally {
            if (started == null) held.forEach { it.unlock() }
        }
        started?.invokeOnCompletion {
            underWay = emptyList()
            held.forEach { it.unlock() }
        }
        return started
    }

    /** Takes note of what "Refresh" [read], which says itself what it could not read: HERMES neither says it again nor asks at once. A whole reading that is due starts, even of a tracker that HERMES does not refresh by itself (storage R38). */
    fun asked(read: List<Refreshed>) {
        for (one in read) {
            if (one.error != null) rests(one.of, one.error, said = null)
            else if (one.of.tracker.pages != null && store.wholeDue(one.of.profile.deliveryTracker, dayOf(now()))) readWhole(one.of.also(wanted::add))
        }
    }

    /** What HERMES could not read, to say now: once, and no more when it was read since (storage R29). */
    fun tell(): Said? = trackers.mapNotNull { one -> unread[one]?.let { left -> left.unsaid.getAndSet(null)?.takeIf { left.data == dataOf(one) && left.token == token(one) } } }
        .distinctBy { it.text }.takeIf { it.isNotEmpty() }?.let { all -> Said(all.joinToString(" ") { it.text }, failed = true, all.flatMap { it.advice }) }

    /** Whether the tracker [one] refused the token that HERMES has now, the last time that it was read (settings R19). */
    fun refused(one: Reached): Boolean = unread[one]?.let { it.why == TrackerError.TokenRefused::class && it.data == dataOf(one) && it.token == token(one) } == true

    /** Ends the reading, if any, for a restart (desktop R13): a page starts it again. */
    suspend fun cut() = background.coroutineContext.job.children.forEach { it.cancelAndJoin() }

    /** Ends the reading, before the stores close: what it had not kept yet is not kept (storage R28). */
    override fun close() = runBlocking { background.coroutineContext.job.cancelAndJoin() }

    private fun journal(of: Reached) = Journal(store, of.profile, now)

    private fun dataOf(one: Reached): Instant? = one.profile.deliveryTracker.let { store.refreshedAt(it.apiUrl, it.project) }

    private fun due(): List<Reached> = trackers.filter { one ->
        val hours = one.profile.deliveryTracker.refreshAfterHours
        val data = dataOf(one)
        val at = now()
        when {
            token(one).isEmpty() || resting(one) -> false
            // What a whole reading brought waits for the refresh that takes it, and before the first one there is nothing to refresh (storage R38).
            one.tracker.pages != null && store.wholeReading(one.profile.deliveryTracker)?.done == true -> true
            hours == 0 || one.tracker.pages != null && data == null -> false
            data == null -> true
            else -> at >= data.plus(hours.toLong(), ChronoUnit.HOURS) || (hours <= DAY_HOURS && dayOf(data) < dayOf(at))
        }
    }

    private fun resting(one: Reached): Boolean = unread[one]?.let { it.data == dataOf(one) && it.token == token(one) && now() < it.until } == true

    private fun wholeDue(one: Reached): Boolean = one.tracker.pages != null && token(one).isNotEmpty() && !resting(one) &&
        (one.profile.deliveryTracker.refreshAfterHours != 0 || one in wanted) && store.wholeDue(one.profile.deliveryTracker, dayOf(now()))

    /** Reads [one] whole beside the locks, unless it is being read, then makes a refresh take what it brought. */
    private fun readWhole(one: Reached): Job = whole.compute(one) { _, running ->
        running?.takeIf { it.isActive } ?: background.launch {
            try {
                readWhole(one.tracker.pages!!, store, one.profile.deliveryTracker, pause)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val why = (e as? TrackerException)?.reason
                val said = if (why != null) Said(one.unread(why), failed = true, listOfNotNull(one.whatToDo(why)))
                else Said(one.said(message("refresh.failed", e.message ?: message("error.unexpected"))), failed = true)
                if (rests(one, why ?: e, said)) {
                    journal(one).let { listOf(it) }.record(SOURCE) { runs -> runs.forEach { it.error(said.text) } }
                    err("refresh: ${said.text}")
                }
                // Not at the next page only: nobody may open one for hours.
                background.launch {
                    pause(restOf(why))
                    start()
                }
                return@launch
            }
            wanted -= one
            while (true) {
                start()?.join()
                if (store.wholeReading(one.profile.deliveryTracker) == null) return@launch
                // Something else holds the locks, or this refresh failed.
                pause(TAKEN_AGAIN)
            }
        }
    }!!

    /** The seconds that a tracker is left alone after [why]. */
    private fun restOf(why: Any?) = maxOf(REST_SECONDS, (why as? TrackerError.LimitReached)?.seconds ?: 0)

    private suspend fun read(due: List<Reached>) {
        try {
            val read = refreshProduct(due, store, trackers)
            last = read
            // A failure that was said already is no news.
            val news = read.map { it to listOf(it).said(store) {} }.filter { (one, said) -> one.error == null || rests(one.of, one.error, said) }
            if (news.isEmpty()) return
            // A run for each tracker, as a synchronisation has (product R43).
            news.map { (one) -> journal(one.of) }.record(SOURCE) { runs -> for ((said, run) in news.map { it.second }.zip(runs)) if (said.failed) run.error(said.text) else run.ok(said.text) }
            for ((_, said) in news) if (said.failed) err("refresh: ${said.text}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Nobody waits for this reading: what stopped it is said as the failure of a tracker is.
            val said = Said(message("refresh.failed", e.message ?: message("error.unexpected")), failed = true)
            if (due.count { rests(it, e, said) } == 0) return
            err("refresh: ${said.text}")
            if (e.message == null) err("refresh: $e")
            due.map(::journal).record(SOURCE) { runs -> runs.forEach { it.error(said.text) } }
        }
    }

    /**
     * Leaves [one] alone for a while, as it could not be read: [why] is the reason that its tracker gave, or what nobody foresaw,
     * and [said] says so, `null` when somebody has it. Whether it is news: not the same kind of reason again since its data was read,
     * with the same token.
     */
    private fun rests(one: Reached, why: Any, said: Said?): Boolean {
        val data = dataOf(one)
        val token = token(one)
        val before = unread[one]?.takeIf { it.why == why::class && it.data == data && it.token == token }
        unread[one] = Unread(why::class, now().plusSeconds(restOf(why)), data, token, if (said == null) AtomicReference() else before?.unsaid ?: AtomicReference(said))
        return before == null
    }
}

/**
 * Makes HERMES read by itself what is due (storage R28), then the [history] of what was refreshed (R30): as the pages open, then at each
 * page that somebody who may refresh opens, until the application stops. The gate of the roles stands before.
 */
internal fun Application.autoRefresh(auto: AutoRefresh, history: HistoryReading) {
    fun start() {
        auto.start()?.invokeOnCompletion { stopped -> if (stopped == null) history.start() }
        history.start()
    }
    install(
        createApplicationPlugin("AutoRefresh") {
            onCall { call ->
                // A call that a gate has answered is no page, nor is one that asks for nobody, such as a file of the theme.
                if (call.response.isCommitted || call.request.httpMethod != HttpMethod.Get || asksForNobody(true, call.request.path())) return@onCall
                if (call.viewer?.mayRefresh == true) withContext(Dispatchers.IO) { start() }
            }
        },
    )
    monitor.subscribe(ApplicationStopped) { auto.close() }
    start()
}
