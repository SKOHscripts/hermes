package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.learning.forecastsOf
import com.skohscripts.hermes.core.learning.recording
import com.skohscripts.hermes.core.learning.trackerHistory
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.RecordCounts
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The file of the learning base in the data directory, apart from the cache (machine-learning R41). */
internal const val LEARNING_FILE = "learning.db"

/** The work items whose history is read from the tracker after each refresh, at most (machine-learning R57). */
internal const val FIRST_READING_LIMIT = 500

/**
 * What a first reading did (machine-learning R57): the work items whose history it [read], and what the tracker
 * [refused], which stopped it until the next refresh.
 */
internal data class FirstReading(val read: Int, val refused: String? = null)

/**
 * The label and milestone events of a work item, as the tracker gives them (providers R8), and the instant just
 * before it was asked for them, [askedAt], on the clock of the record ([Record.now]).
 */
internal class ItemEvents(val number: Long, val milestoneEvents: List<HistoryEvent>, val labelEvents: List<HistoryEvent>, val askedAt: Instant)

/**
 * The record of the learning base (machine-learning R38): what each refresh of the project of [profile] adds to
 * [base]. A demo, a profile that turns the record off and a base that did not open have none.
 */
internal class Record(private val base: LearningStore, private val profile: Profile, private val err: (String) -> Unit, private val clock: Clock = Clock.systemUTC()) : AutoCloseable {
    // Two pages may refresh at once, and the first reading writes beside them: each write reads the base's copies
    // before it writes, so they take turns.
    private val turn = Mutex()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var reading: Job? = null
    private val delivery = profile.deliveryTracker
    private val excluded = profile.learning?.excluded.orEmpty()
    private val states = profile.dependencies?.workflowStates.orEmpty()
    private val blockedLabel = profile.dependencies?.blockedLabel?.ifEmpty { null }

    private fun today() = LocalDate.now(clock.withZone(ZoneId.systemDefault())).toString()

    /** The instant on the clock of the record: the one to note before asking the tracker for a history. */
    fun now(): Instant = clock.instant()

    /**
     * Records what a refresh read (machine-learning R6): the projects that the profile excludes leave the base (R8),
     * and the [items] of the project, open and closed, enter it as they are, with the parents of the [hierarchy]
     * when the refresh read one. A base that fails stops nothing (R41): the reason goes to the error output.
     */
    suspend fun refreshed(items: List<WorkItem>, hierarchy: Hierarchy?): RecordCounts? = turn.withLock {
        withContext(Dispatchers.IO) {
            try {
                excluded.forEach { base.removeProject(delivery.apiUrl, it) }
                if (delivery.project in excluded) return@withContext null
                val parents = hierarchy?.takeIf { it.failure == null }?.parents
                val kept = items.map(recording(profile.dependencies, GitLabTracker.WORK_ITEM_LINK, parents.orEmpty()))
                base.recordRefresh(delivery.apiUrl, delivery.project, kept, today(), now().toString(), parentsRead = parents != null)
            } catch (e: Exception) {
                err("learning base: ${e.message}")
                null
            }
        }
    }

    /**
     * Records the forecast of each open release as the pages would give it now, from the cache of [store] that the
     * refresh just replaced (machine-learning R19). The forecast of a day replaces the earlier one of that day; a
     * failure is said and stops nothing (R41).
     */
    suspend fun forecasts(store: LocalStore) {
        if (delivery.project in excluded) return
        val day = today()
        val rows = try {
            val (items, milestones) = withContext(Dispatchers.IO) { store.workItems(delivery.apiUrl, delivery.project) to store.milestones(delivery.apiUrl, delivery.project) }
            val (durations, historyReadAt) = withContext(Dispatchers.IO) { store.stateDurations(delivery.apiUrl, delivery.project) to store.historyReadAt(delivery.apiUrl, delivery.project) }
            withContext(Dispatchers.Default) { releases(profile, items, milestones, kotlinx.datetime.LocalDate.parse(day), durations, historyRead = historyReadAt != null).rows }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err("learning base: ${e.message}")
            return
        }
        writing { base.recordForecasts(delivery.apiUrl, delivery.project, forecastsOf(rows, day)) }
    }

    /**
     * Records what the history of the tracker gives for work items (machine-learning R6): each event with its real
     * day, in place of those a refresh dated, up to the last refresh that listed the work item. A work item that
     * the base does not hold is passed over, and so is one that a refresh listed after the tracker was asked: the
     * history read may lack what that refresh recorded, so the work item waits for another reading. A base that
     * fails stops nothing (R41).
     */
    suspend fun histories(read: List<ItemEvents>) = writing {
        for (item in read) {
            base.recordHistory(delivery.apiUrl, delivery.project, item.number, today()) { seenAt ->
                if (Instant.parse(seenAt) > item.askedAt) null else trackerHistory(item.number, item.milestoneEvents, item.labelEvents, states, blockedLabel, seenAt)
            }
        }
    }

    /** Runs [write] on the base in its turn, off the caller's thread, unless the project is excluded; a failure is said and stops nothing. */
    private suspend fun writing(write: () -> Unit) {
        if (delivery.project in excluded) return
        turn.withLock {
            withContext(Dispatchers.IO) {
                try {
                    write()
                } catch (e: Exception) {
                    err("learning base: ${e.message}")
                }
            }
        }
    }

    /**
     * The first reading (machine-learning R57): reads from [tracker], by reads only, the history of the work items
     * that wait for it, [limit] at most, the closed ones first, and records each as it is read. What the tracker
     * refuses stops the reading until the next refresh, and is said on the error output; a work item that the
     * tracker no longer has stops waiting, with the events it had. A tracker without history is not asked.
     */
    suspend fun readWaiting(tracker: DeliveryTracker, limit: Int = FIRST_READING_LIMIT): FirstReading {
        if (Capability.HISTORY !in tracker.capabilities || delivery.project in excluded) return FirstReading(0)
        val waiting = try {
            turn.withLock { withContext(Dispatchers.IO) { base.waiting(delivery.apiUrl, delivery.project, limit) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err("learning base: ${e.message}")
            return FirstReading(0)
        }
        var read = 0
        for (number in waiting) {
            try {
                val asked = now()
                histories(listOf(ItemEvents(number, tracker.milestoneEvents(number), tracker.labelEvents(number), asked)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? TrackerException)?.reason !is TrackerError.WorkItemNotFound) {
                    err("learning base: the reading of the history stopped at work item #$number: ${e.message}")
                    return FirstReading(read, e.message)
                }
                writing { base.skipHistory(delivery.apiUrl, delivery.project, number, today()) }
            }
            read++
        }
        return FirstReading(read)
    }

    /**
     * Starts the first reading in the background, unless one is running, and answers its job: no page waits for it
     * (machine-learning R57).
     */
    fun catchUp(tracker: DeliveryTracker): Job = synchronized(this) {
        reading?.takeIf { it.isActive } ?: background.launch { readWaiting(tracker) }.also { reading = it }
    }

    /** Stops the first reading, then closes the base. */
    override fun close() {
        runBlocking { background.coroutineContext[Job]!!.cancelAndJoin() }
        base.close()
    }
}

/**
 * Opens the record of [profile] in the data [directory] (machine-learning R38, R41): `null` for a profile that turns
 * the record off, whose base is then left as it is, and, after printing why, when the base does not open.
 */
internal fun openRecord(profile: Profile, directory: Path, err: (String) -> Unit, clock: Clock = Clock.systemUTC()): Record? {
    if (profile.learning?.record == false) return null
    val file = directory.resolve(LEARNING_FILE)
    return try {
        createDataDirectory(directory)
        Record(LearningStore.open(file), profile, err, clock)
    } catch (e: Exception) {
        err("learning base $file: ${e.message}")
        err("The history of the work items is not recorded during this run.")
        null
    }
}
