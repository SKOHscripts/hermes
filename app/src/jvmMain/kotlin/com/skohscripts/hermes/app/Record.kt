package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.learning.copiesToKeep
import com.skohscripts.hermes.core.learning.copyIsDue
import com.skohscripts.hermes.core.learning.forecastsOf
import com.skohscripts.hermes.core.learning.recording
import com.skohscripts.hermes.core.learning.trackerHistory
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.BaseContent
import com.skohscripts.hermes.storage.BaseCopy
import com.skohscripts.hermes.storage.BaseCounts
import com.skohscripts.hermes.storage.CopyKeys
import com.skohscripts.hermes.storage.InstallationKey
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LearningCopies
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.NewerStoreException
import com.skohscripts.hermes.storage.ProjectCounts
import com.skohscripts.hermes.storage.RecordCounts
import com.skohscripts.hermes.storage.Sealed
import com.skohscripts.hermes.storage.StoreFiles
import com.skohscripts.hermes.storage.notInClear
import java.nio.file.Files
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
internal const val LEARNING_FILE = StoreFiles.LEARNING

/** The directory of the automatic copies of the learning base, in the data directory (machine-learning R42). */
internal const val COPIES_DIRECTORY = StoreFiles.COPIES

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

/** What the base holds, for the learning page (machine-learning R35): in all, project by project, and what a copy of it would hold. */
internal class BaseState(val counts: BaseCounts, val projects: List<ProjectCounts>, val content: BaseContent)

/**
 * The record of the learning base (machine-learning R38): what each refresh of the project of [profile] adds to
 * [base], and the automatic copies of the base, in `backups` of the data [directory] (R42). A demo, a profile that
 * turns the record off and a base that did not open have none.
 */
internal class Record(
    private val base: LearningStore,
    private val profile: Profile,
    private val directory: Path,
    private val err: (String) -> Unit,
    private val clock: Clock = Clock.systemUTC(),
    /** The keys of an encrypted installation, which its copies are written with (encryption R12). */
    keys: CopyKeys? = null,
) : AutoCloseable {
    // Two pages may refresh at once, and the first reading writes beside them: each write reads the base's copies
    // before it writes, so they take turns.
    private val turn = Mutex()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var reading: Job? = null
    private var copying: Job? = null
    private val copies = LearningCopies(directory.resolve(COPIES_DIRECTORY), keys)
    private val keeps = profile.learning ?: LearningSettings()

    /** Why the last automatic copy failed, for the learning page; `null` once a copy went well (machine-learning R42). */
    @Volatile
    var copyFailure: String? = null
        private set

    // Whether the last refresh could not be recorded: its reason is said, and a copy would only say it again.
    @Volatile
    private var failing = false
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
                // What left the base leaves its file too (R8).
                if (excluded.sumOf { base.removeProject(delivery.apiUrl, it) } > 0) base.compact()
                failing = false
                if (delivery.project in excluded) return@withContext null
                val parents = hierarchy?.takeIf { it.failure == null }?.parents
                val kept = items.map(recording(profile.dependencies, GitLabTracker.WORK_ITEM_LINK, parents.orEmpty()))
                base.recordRefresh(delivery.apiUrl, delivery.project, kept, today(), now().toString(), parentsRead = parents != null)
            } catch (e: Exception) {
                failing = true
                err("learning base: ${e.message}")
                null
            }
        }
    }

    /**
     * Records the forecast of each open release as the pages would give it now, from the cache of [store] that the
     * refresh just replaced (machine-learning R19). The forecast of a day replaces the earlier one of that day; a
     * failure is said and stops nothing (R41). A refresh that could not be recorded records no forecast either: what
     * failed is already said.
     */
    suspend fun forecasts(store: LocalStore) {
        if (failing || delivery.project in excluded) return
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

    /**
     * The automatic copy of the day (machine-learning R42): written when the day has none, the profile would keep
     * it and the base changed since its last copy; the base is read between two writes, and compressed and checked
     * beside them. The copies that the profile does not keep are then deleted, unless a base set aside waits
     * (R43). A copy that fails is said, leaves no
     * file and deletes no other; the record goes on (R41). A base whose last refresh could not be recorded is not
     * copied, and no copy is deleted: what failed is already said.
     */
    suspend fun copyOfTheDay(): BaseCopy? {
        if (failing) return null
        val day = today()
        return try {
            var written: BaseCopy? = null
            if (copyIsDue(io { copies.list() }.map { it.day }, day, keeps.backupDays, keeps.backupWeeks)) {
                val snapshot = turn.withLock { io { if (base.changedSinceCopy()) base.snapshot(copies.snapshotFile(day)) else null } }
                if (snapshot != null) {
                    // A copy stopped before it is written leaves no snapshot behind.
                    written = try {
                        io { copies.write(day, snapshot) }
                    } catch (e: CancellationException) {
                        Files.deleteIfExists(snapshot.file)
                        throw e
                    }
                    turn.withLock { io { base.copied(snapshot.revision) } }
                }
            }
            // A base set aside waits: its copies are what it can be restored from, and none is deleted (R43).
            io { if (basesSetAside(directory).isEmpty()) copies.prune(copiesToKeep(copies.list().map { it.day }, keeps.backupDays, keeps.backupWeeks)) }
            copyFailure = null
            written
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            copyFailure = "the copy of $day failed: ${e.message}"
            err("learning base: $copyFailure")
            null
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    /** Starts the automatic copy of the day in the background, unless one is running, and answers its job: no page waits for it. */
    fun backUp(): Job = synchronized(this) {
        copying?.takeIf { it.isActive } ?: background.launch { copyOfTheDay() }.also { copying = it }
    }

    /** What the base holds now (machine-learning R35); a base that cannot be read throws. */
    suspend fun state(): BaseState = io { BaseState(base.counts(), base.projects(), base.content()) }

    /**
     * Forgets what was learned (machine-learning R8): the base is emptied and its file written again without its
     * texts, and the automatic copies are deleted with what an unfinished copy left, a base set aside or not; the
     * number of copies deleted. The first reading and the copy that run are stopped first, so that neither writes
     * again what is forgotten. The record goes on: the next refresh starts the base again.
     */
    suspend fun forget(): Int {
        synchronized(this) { listOfNotNull(reading, copying) }.forEach { it.cancelAndJoin() }
        val deleted = turn.withLock {
            io {
                base.forget()
                copies.clear().size
            }
        }
        copyFailure = null
        return deleted
    }

    /** Stops the first reading and the copy, then closes the base. */
    override fun close() {
        runBlocking { background.coroutineContext[Job]!!.cancelAndJoin() }
        base.close()
    }
}

/** The name a damaged base is set aside under, with its day, in the data directory (machine-learning R43). */
internal const val DAMAGED_PREFIX = StoreFiles.ASIDE

/**
 * The bases set aside in the data [directory], which wait for the administrator (machine-learning R43): as they
 * were, or sealed when the installation was encrypted after them (encryption R8).
 */
internal fun basesSetAside(directory: Path): List<Path> {
    if (!Files.isDirectory(directory)) return emptyList()
    return Files.list(directory).use { files -> files.toList() }
        .filter { it.fileName.toString().let { name -> name.startsWith(DAMAGED_PREFIX) && (name.endsWith(".db") || name.endsWith(".db" + StoreFiles.SEALED)) } }.sorted()
}

/**
 * Sets the base [file] aside under a name of the [day] that no file bears; the new name (machine-learning R43). A
 * journal or a write-ahead log that SQLite left beside it goes with it: SQLite deletes the stale ones itself, and
 * one it kept would be replayed into the base that replaces this one. On an encrypted installation, a file that is
 * in clear, put there from outside HERMES, is sealed with the key [seal] of the copies, so that nothing of it stays
 * readable (encryption R7); the base that HERMES encrypted is kept as it is.
 */
private fun setAside(file: Path, day: String, seal: ByteArray? = null): Path {
    val directory = file.parent
    val sealed = seal != null && !notInClear(file)
    val end = if (sealed) ".db" + StoreFiles.SEALED else ".db"
    val aside = generateSequence(1) { it + 1 }.map { directory.resolve(DAMAGED_PREFIX + day + (if (it == 1) "" else "-$it") + end) }.first { !Files.exists(it) }
    fun put(from: Path, to: Path) {
        if (sealed) {
            Sealed.output(Files.newOutputStream(to), seal!!).use { Files.copy(from, it) }
            Files.delete(from)
        } else {
            Files.move(from, to)
        }
    }
    put(file, aside)
    for (suffix in StoreFiles.BESIDE) {
        val beside = directory.resolve(file.fileName.toString() + suffix)
        if (Files.exists(beside)) put(beside, directory.resolve(aside.fileName.toString().removeSuffix(end) + ".db" + suffix + if (sealed) StoreFiles.SEALED else ""))
    }
    return aside
}

/**
 * Opens the record of [profile] in the data [directory] (machine-learning R38, R41, R43): `null` for a profile that
 * turns the record off, whose base is then left as it is. A base that a newer HERMES wrote is left as it is too,
 * and nothing is recorded during the run. A base that does not open otherwise, or that fails its check, is set
 * aside, unchanged, and an empty one records in its place. Each case is said on the error output. On an encrypted
 * installation the base opens with its key, drawn from the [key] of the installation, and a base set aside stays
 * encrypted as it was (encryption R7).
 */
internal fun openRecord(profile: Profile, directory: Path, err: (String) -> Unit, clock: Clock = Clock.systemUTC(), key: InstallationKey? = null): Record? {
    if (profile.learning?.record == false) return null
    val file = directory.resolve(LEARNING_FILE)
    fun notRecorded(e: Exception): Record? {
        err("learning base $file: ${e.message}")
        err("The history of the work items is not recorded during this run.")
        return null
    }
    val baseKey = key?.of(KeyUse.LEARNING)
    val base = try {
        createDataDirectory(directory)
        LearningStore.open(file, baseKey)
    } catch (e: NewerStoreException) {
        return notRecorded(e)
    } catch (e: Exception) {
        if (!Files.isRegularFile(file)) return notRecorded(e)
        try {
            val aside = setAside(file, LocalDate.now(clock.withZone(ZoneId.systemDefault())).toString(), key?.of(KeyUse.COPIES))
            err("learning base $file: ${e.message}")
            err("The base was set aside as ${aside.fileName}, and an empty one records again; the copies of $COPIES_DIRECTORY/ are kept until it is dealt with.")
            LearningStore.open(file, baseKey)
        } catch (second: Exception) {
            return notRecorded(e)
        }
    }
    return Record(base, profile, directory, err, clock, key?.let { CopyKeys(it.of(KeyUse.LEARNING), it.of(KeyUse.COPIES)) })
}
