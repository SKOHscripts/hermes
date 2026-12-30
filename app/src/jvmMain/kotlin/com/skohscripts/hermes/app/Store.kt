package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.latestComments
import com.skohscripts.hermes.core.backlog.CutReading
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.EntryTracking
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.backlog.KeptEvents
import com.skohscripts.hermes.core.backlog.entryTracking
import com.skohscripts.hermes.core.backlog.holding
import com.skohscripts.hermes.core.backlog.itemHistory
import com.skohscripts.hermes.core.backlog.projectHierarchy
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.StoreFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant

/** What a refresh read and removed (storage R16). */
data class RefreshCounts(val items: Int, val open: Int, val closed: Int, val pruned: Int)

/** The directory of the local store (storage R14). */
internal fun dataDirectory(env: Map<String, String>): Path {
    val data = env["XDG_DATA_HOME"]?.takeIf { it.isNotEmpty() } ?: "${env["HOME"] ?: System.getProperty("user.home")}/.local/share"
    return Path.of(data, "hermes")
}

/** Creates the data directory when it is missing, for the user only (storage R14). */
internal fun createDataDirectory(directory: Path) {
    if (Files.isDirectory(directory)) return
    if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) {
        Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    } else {
        Files.createDirectories(directory)
    }
}

/**
 * Opens the store of the data directory, created for the user only, with the [key] of the cache on an encrypted
 * installation (encryption R7); `null` after printing why it did not open (storage R14), and the copy to go back to when a newer HERMES upgraded it (storage R37).
 */
internal fun openStore(env: Map<String, String>, err: (String) -> Unit, clock: java.time.Clock = java.time.Clock.systemUTC(), key: ByteArray? = null): LocalStore? {
    val directory = dataDirectory(env)
    val file = directory.resolve(StoreFiles.CACHE)
    return try {
        createDataDirectory(directory)
        LocalStore.open(file, clock, key)
    } catch (e: Exception) {
        err("local database $file: ${e.message}")
        LocalStore.copyBefore(file, key)?.let { err("To go back to this HERMES, put the copy $it in the place of that file: what was done since that copy is lost.") }
        null
    }
}

/** How the cache follows the entry days of the work items of this profile (storage R19), [elsewhere] reading those of other projects. */
internal fun Profile.tracking(elsewhere: FarReader? = null): EntryTracking =
    entryTracking(dependencies, deliveryTracker.workItemLink, requestLink, notDelivered, elsewhere)

/** What a reading of the history that went to its end did (storage R25): the items read, the release entry days it settled, the stays it found and the items skipped. */
data class BackfillCounts(val items: Int, val releases: Int, val stays: Int, val skipped: Int)

/** The settings of a project that keep how far a reading of its history that stopped is, empty when it went to its end, and the events read (storage R25). */
private const val CUT_READING = "history.cut"
private const val CUT_EVENTS = "history.events"

/** How many work items a reading of the history asks for ahead, in one call (storage R35). */
private const val READ_AHEAD = 50

/** After how many work items a reading of the history keeps what it read, and how many refusals stop one that no work item read tells apart (storage R25). */
private const val KEPT_EVERY = 100
private const val FIRST_REFUSALS = 3

/**
 * Reads the label and milestone events of every cached work item of [settings]'s project from [tracker], by reads only, and
 * replaces the entry days and the state durations of [store] with what they settle (storage R25), telling [at] how far it is
 * before each, and whether it is about to ask the tracker. An item that the tracker refuses is skipped; what stops the reading is thrown, and [store] keeps the events
 * read, from which the next reading goes on. They go to [record] too, when there is one, with their real days (machine-learning R6).
 */
internal suspend fun backfillHistory(
    tracker: DeliveryTracker, store: LocalStore, settings: DeliveryTrackerSettings, dependencies: DependencySettings?, requestLink: Regex, record: Record?,
    at: (read: Int, items: Int, asks: Boolean) -> Unit = { _, _, _ -> },
): BackfillCounts {
    // In the order of the reading, the last one at the end.
    val events = withContext(Dispatchers.IO) { store.kept<List<KeptEvents>>(settings, CUT_EVENTS) }.orEmpty().associateByTo(mutableMapOf()) { it.number }
    val held = holding(dependencies, settings.workItemLink, requestLink)
    val states = dependencies?.workflowStates.orEmpty()
    val blockedLabel = dependencies?.blockedLabel?.ifEmpty { null }
    // What the base could not take when it was read, comments included: the refresh is still to be recorded there (machine-learning R57).
    val missed = mutableMapOf<Long, ItemEvents>()
    // Each with whether it is for good: refused once, which may be a failure in passing, a work item is asked for again after the others.
    val refused = mutableMapOf<Long, Boolean>()
    val patience = Patience()
    var items = emptyList<WorkItem>()
    var left = emptyList<WorkItem>()

    // shortcut: every event is written again each time; give the events a table of their own once projects of tens of thousands of work items are read.
    fun keep(cut: CutReading?) = store.transaction {
        store.saveSetting(settings.apiUrl, settings.project, CUT_READING, cut?.let { Json.encodeToString(it) }.orEmpty())
        store.saveSetting(settings.apiUrl, settings.project, CUT_EVENTS, Json.encodeToString(events.values.toList()))
    }

    /** Looks at the cache again for what is [left] to read; with nothing left, writes what the events settle and gives the counts. */
    // A duration does not name its work item: those of a part of the project would replace those of the rest.
    fun settle(): BackfillCounts? = store.transaction {
        // The history of tens of thousands of closed work items is a request for each: only the open ones are read (R38).
        items = store.workItems(settings.apiUrl, settings.project).filter { tracker.pages == null || it.state == WorkItemState.OPEN }
        val current = items.associate { it.number to dependencies.seen(it) }
        events.values.removeIf { current[it.number] != it.seen }
        left = items.filter { it.number !in events && refused[it.number] != true }.sortedByDescending { it.closedAt }
        if (left.isNotEmpty()) return@transaction null
        val read = items.mapNotNull { item -> events[item.number]?.let { item to itemHistory(held(item), it.milestones, it.labels, states, blockedLabel) } }
        val days = read.associate { (item, history) ->
            // With a blocked label, an item that does not bear it is not blocked, whatever was recorded.
            val blocked = if (blockedLabel == null) item.blockedSince else if (held(item).blocked) history.blocked ?: item.blockedSince else null
            item.number to EntryDays(history.release ?: item.releaseSince, history.state ?: item.stateSince, blocked)
        }
        val stays = read.filterNot { (item, _) -> item.notDelivered }.flatMap { it.second.stays }
        if (items.isNotEmpty()) {
            // Without the stays of the closed ones, those that the refreshes saw say more.
            store.replaceHistory(settings.apiUrl, settings.project, days, stays.takeIf { tracker.pages == null })
            keep(null)
        }
        BackfillCounts(read.size, read.count { it.second.release != null }, stays.size, items.size - read.size)
    }

    // What a call brought of the work items to come (R35).
    val brought = mutableMapOf<Long, ItemEvents>()

    suspend fun bring(next: List<WorkItem>) {
        val asked = record?.now() ?: Instant.now()
        try {
            val read = patience.read { tracker.histories(next.map { it.number }, comments = record?.readsComments == true) }
            for ((number, history) in read) brought[number] = ItemEvents(number, history.milestoneEvents, history.labelEvents, asked, history.comments)
        } catch (e: TrackerException) {
            // Each is then read alone, which says what is wrong.
            if (e.reason is TrackerError.LimitReached) throw e
        }
    }

    suspend fun read(item: WorkItem) {
        val asked = record?.now() ?: Instant.now()
        val read = brought.remove(item.number)
            ?: patience.read { ItemEvents(item.number, tracker.milestoneEvents(item.number), tracker.labelEvents(item.number), asked) }
        events[item.number] = KeptEvents(item.number, dependencies.seen(item), read.milestoneEvents, read.labelEvents)
        missed -= item.number
        try {
            record?.recordHistory(tracker, read)?.let { missed[item.number] = it }
        } catch (_: TrackerException) {
            // Its older comments were refused: the work item still waits in the base, which asks for them again (machine-learning R57).
        }
    }

    /** Whether the tracker still gives the events of a work item that it gave, one of the last read that it still has; what it says otherwise is thrown. */
    suspend fun stillGives(): Boolean {
        for (number in events.keys.toList().takeLast(FIRST_REFUSALS).asReversed()) {
            try {
                patience.read { tracker.labelEvents(number) }
                return true
            } catch (e: TrackerException) {
                if (e.reason !is TrackerError.WorkItemNotFound) throw e
            }
        }
        return false
    }

    try {
        while (true) {
            val asked = record?.now() ?: Instant.now()
            withContext(Dispatchers.IO) { settle() }?.let { counts ->
                // Nothing of these changed until now: what was read of them stands as if it were asked now.
                record?.recordMissed(missed.values.filter { it.number in events }.map { it.copy(askedAt = asked) })
                return counts
            }
            for ((index, item) in left.withIndex()) {
                val ahead = index % READ_AHEAD == 0
                at(events.size, items.size, ahead || item.number !in brought)
                if (ahead) bring(left.subList(index, minOf(index + READ_AHEAD, left.size)))
                try {
                    read(item)
                } catch (e: TrackerException) {
                    // It is this work item that is refused, unless the tracker no longer gives what it gave before: what it says then stops the reading.
                    if (e.reason is TrackerError.LimitReached || !stillGives() && (refused.size + 1 >= FIRST_REFUSALS || index == left.lastIndex)) throw e
                    refused[item.number] = item.number in refused || e.reason is TrackerError.WorkItemNotFound
                }
                if ((index + 1) % KEPT_EVERY == 0) withContext(Dispatchers.IO) { keep(CutReading(events.size, items.size)) }
            }
        }
    } catch (e: Throwable) {
        // Whatever stops the reading, HERMES that stops included.
        if (items.isNotEmpty()) withContext(NonCancellable + Dispatchers.IO) { keep(CutReading(events.size, items.size)) }
        throw e
    }
}

/**
 * Reads the project of [settings] from [tracker], by reads only, and replaces its cache in [store], where [track]
 * gives the items their entry days (storage R16, R19); then [record], when there is one, adds what was read to the
 * learning base (machine-learning R6), starts its copy of the day (R42), the replay of its past (R64) and its first reading (R57).
 */
internal suspend fun refreshCache(
    tracker: DeliveryTracker, store: LocalStore, settings: DeliveryTrackerSettings, track: EntryTracking, record: Record?,
    moved: (List<WorkItem>) -> Map<Long, String> = { emptyMap() },
): RefreshCounts {
    val since = store.reading()
    return readProject(tracker, forRecord = record?.readsComments == true, moved = { _, items -> moved(items) }).keep(store, settings, track, record, since).also {
        record?.backUp()
        record?.replay()
        record?.catchUp(tracker, store)
    }
}

/** The links that a tracker gave of its work items, or its [failure] (product R18). */
internal class LinksRead(val native: List<NativeLinks>, val failure: String? = null)

/**
 * What a refresh read of a project, nothing of it kept yet: [hierarchy] is `null` on a tracker without one, [comments] what it read of
 * them, and [links] `null` when it was not to read them. [moved] gives, by number, where each work item that left the [items] went
 * (product R11).
 */
internal class ProjectRead(
    val items: List<WorkItem>, val milestones: List<Milestone>, val hierarchy: Hierarchy?, val comments: CommentsRead, val links: LinksRead?,
    val moved: Map<Long, String> = emptyMap(),
    /** How it was read page after page (storage R38), `null` for a list read at once. */
    val pages: PagesRead? = null,
)

/** Reads the project of [tracker], by reads only, waiting as it asks when its limit of requests is reached (product R9); its links only [withLinks] (R18). A tracker read page
 * after page gives what changed since what is [held] (storage R38). */
internal suspend fun readProject(
    tracker: DeliveryTracker, forRecord: Boolean, withLinks: Boolean = false, held: Held? = null,
    moved: suspend (Patience, List<WorkItem>) -> Map<Long, String> = { _, _ -> emptyMap() },
): ProjectRead {
    val patience = Patience()
    if (held != null) return readChanges(tracker.pages!!, held, patience, withLinks)
    val listed = patience.read { tracker.workItems() }
    val milestones = if (Capability.MILESTONES in tracker.capabilities) patience.read { tracker.milestones() } else emptyList()
    // After what a refresh cannot do without: the wait that this one may take is what is left.
    val gone = moved(patience, listed)
    val items = if (gone.isEmpty()) listed else listed.filter { it.number !in gone }
    val (hierarchy, comments) = readHierarchy(tracker, patience, items.map { it.number }.toSet(), forRecord, gone.keys)
    return ProjectRead(items, milestones, hierarchy, comments, if (withLinks) readLinks(tracker, patience) else null, gone)
}

/** The native links of the project (providers R50); a tracker that refuses them stops nothing. */
private suspend fun readLinks(tracker: DeliveryTracker, patience: Patience): LinksRead = try {
    LinksRead(if (Capability.LINKS in tracker.capabilities) patience.read { tracker.nativeLinks() } else emptyList())
} catch (e: TrackerException) {
    LinksRead(emptyList(), e.message.orEmpty())
}

/**
 * Keeps what was read of the project of [settings] in the cache, then in the learning base (the second half of
 * [refreshCache]); nothing of it when a reading that began after this one, of rank [since], was kept already (storage R16).
 * [andLinks] keeps the links of a tracker of a product of several (R34).
 */
internal suspend fun ProjectRead.keep(store: LocalStore, settings: DeliveryTrackerSettings, track: EntryTracking, record: Record?, since: Long, andLinks: () -> Unit = {}): RefreshCounts {
    val pruned = withContext(Dispatchers.IO) {
        store.replaceProjectCache(settings.apiUrl, settings.project, items, milestones, track, since)?.also {
            if (hierarchy != null) store.saveRead(settings.apiUrl, settings.project, HIERARCHY_SETTING, Json.encodeToString(hierarchy))
            andLinks()
            // Last: a stop before it makes the next refresh ask for a little more.
            pages?.let { store.keepPlace(settings, it) }
        }
    }
    if (pruned != null) {
        record?.refreshed(items, hierarchy, comments)
        record?.forecasts(store)
    }
    val open = items.count { it.state == WorkItemState.OPEN }
    return RefreshCounts(items.size, open, items.size - open, pruned ?: 0)
}

/**
 * Reads the hierarchy, with the last comments, and the recent comments of the project (backlog R19). A tracker that
 * refuses either read stops nothing: what it said stands in their place. A tracker without hierarchy is not asked for it, and the
 * comments are then read only [forRecord], for the learning base (machine-learning R39): one request serves both.
 */
private suspend fun readHierarchy(tracker: DeliveryTracker, patience: Patience, cached: Set<Long>, forRecord: Boolean, moved: Set<Long>): Pair<Hierarchy?, CommentsRead> {
    val withHierarchy = Capability.HIERARCHY in tracker.capabilities
    val withComments = Capability.COMMENTS in tracker.capabilities
    var failure: String? = null
    val nodes = if (!withHierarchy) null else try {
        // A moved work item is no task of its parent, and no parent.
        patience.read { tracker.hierarchy() }.filter { it.number !in moved }
    } catch (e: TrackerException) {
        failure = e.message.orEmpty()
        null
    }
    val comments = when {
        !withComments -> CommentsRead.None
        nodes == null && !forRecord -> CommentsRead.NotAsked
        else -> try {
            CommentsRead.Read(patience.read { tracker.recentComments() } - moved)
        } catch (e: TrackerException) {
            CommentsRead.Refused(e.message.orEmpty())
        }
    }
    if (!withHierarchy) return null to comments
    val last = if (withComments) (comments as? CommentsRead.Read)?.recent?.let(::latestComments) else emptyMap()
    return (if (nodes == null) Hierarchy(failure = failure) else projectHierarchy(cached, nodes, last, (comments as? CommentsRead.Refused)?.why)) to comments
}

private const val HIERARCHY_SETTING = "hierarchy"

/** The events kept of the last reading of the history (storage R25), of the work items of [numbers] for which they stand [at] an instant, noted before this looks at the cache. */
internal fun LocalStore.keptHistory(settings: DeliveryTrackerSettings, dependencies: DependencySettings?, numbers: Set<Long>, at: Instant): List<ItemEvents> {
    val events = if (numbers.isEmpty()) emptyList() else kept<List<KeptEvents>>(settings, CUT_EVENTS).orEmpty().filter { it.number in numbers }
    if (events.isEmpty()) return emptyList()
    val current = workItems(settings.apiUrl, settings.project).associate { it.number to dependencies.seen(it) }
    return events.filter { current[it.number] == it.seen }.map { ItemEvents(it.number, it.milestones, it.labels, at) }
}

/** What was read of the history of a work item stands as long as this is the same: a renamed milestone or label leaves the time of change alone. */
private fun DependencySettings?.seen(item: WorkItem) =
    "${item.updatedAt} ${item.milestone} ${item.labels.sorted()} ${this?.workflowStates.orEmpty()} ${this?.blockedLabel?.ifEmpty { null }}"

/** Forgets the events read: the next reading of the history asks for every work item (storage R26). */
internal fun LocalStore.forgetHistory(settings: DeliveryTrackerSettings) = saveSetting(settings.apiUrl, settings.project, CUT_EVENTS, "")

/** What the last refresh read of the hierarchy of the project (backlog R19); `null` when none read it, or when what is kept cannot be read. */
internal fun LocalStore.hierarchy(settings: DeliveryTrackerSettings): Hierarchy? = kept(settings, HIERARCHY_SETTING)

/** How far the last reading of the history of the project is, when it stopped (storage R25); `null` when it went to its end, or when none was started. */
internal fun LocalStore.cutReading(settings: DeliveryTrackerSettings): CutReading? = kept(settings, CUT_READING)

/** What the setting [key] of the project holds; `null` when it holds nothing, or what cannot be read. */
private inline fun <reified T> LocalStore.kept(settings: DeliveryTrackerSettings, key: String): T? =
    setting(settings.apiUrl, settings.project, key)?.let { runCatching { Json.decodeFromString<T>(it) }.getOrNull() }
