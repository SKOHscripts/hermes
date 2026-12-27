package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.latestComments
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.EntryTracking
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.backlog.entryTracking
import com.skohscripts.hermes.core.backlog.holding
import com.skohscripts.hermes.core.backlog.itemHistory
import com.skohscripts.hermes.core.backlog.projectHierarchy
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.StoreFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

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
 * installation (encryption R7); `null` after printing why it did not open (storage R14).
 */
internal fun openStore(env: Map<String, String>, err: (String) -> Unit, clock: java.time.Clock = java.time.Clock.systemUTC(), key: ByteArray? = null): LocalStore? {
    val directory = dataDirectory(env)
    val file = directory.resolve(StoreFiles.CACHE)
    return try {
        createDataDirectory(directory)
        LocalStore.open(file, clock, key)
    } catch (e: Exception) {
        err("local database $file: ${e.message}")
        null
    }
}

/** The store of a demo and its temporary file, which the caller deletes (storage R15). */
internal fun openDemoStore(): Pair<LocalStore, Path> {
    val file = Files.createTempFile("hermes-demo", ".db")
    file.toFile().deleteOnExit()
    return LocalStore.open(file) to file
}

/** How the cache follows the entry days of the work items of this profile (storage R19). */
internal fun Profile.tracking(): EntryTracking = entryTracking(dependencies, deliveryTracker.workItemLink, requestLink, notDelivered)

/** What a reading of the history did (storage R25): the items read, the release entry days it settled, the stays it found, the items skipped. */
data class BackfillCounts(val items: Int, val releases: Int, val stays: Int, val skipped: Int)

/**
 * Reads the label and milestone events of every cached work item of [settings]'s project from [tracker], by reads
 * only, and replaces the entry days and the state durations of [store] with what they settle (storage R25). An
 * item whose events cannot be read is skipped; an error of the whole project is thrown, and nothing is written.
 * The events read go to [record], when there is one, with their real days (machine-learning R6).
 */
internal suspend fun backfillHistory(tracker: DeliveryTracker, store: LocalStore, settings: DeliveryTrackerSettings, dependencies: DependencySettings?, requestLink: Regex, record: Record?): BackfillCounts {
    val items = withContext(Dispatchers.IO) { store.workItems(settings.apiUrl, settings.project) }
    val held = holding(dependencies, settings.workItemLink, requestLink)
    val states = dependencies?.workflowStates.orEmpty()
    val blockedLabel = dependencies?.blockedLabel?.ifEmpty { null }
    var skipped = 0
    // shortcut: two reads an item, one item at a time, while the page waits; read several at once and show the progress with #238.
    val events = mutableListOf<ItemEvents>()
    val read = items.mapNotNull { item ->
        try {
            val asked = record?.now()
            val milestoneEvents = tracker.milestoneEvents(item.number)
            val labelEvents = tracker.labelEvents(item.number)
            if (asked != null) events += ItemEvents(item.number, milestoneEvents, labelEvents, asked)
            item to itemHistory(held(item), milestoneEvents, labelEvents, states, blockedLabel)
        } catch (e: TrackerException) {
            if (e.reason is TrackerError.Unreachable || e.reason is TrackerError.NoToken || e.reason is TrackerError.TokenNotSendable || e.reason is TrackerError.TokenRefused || e.reason is TrackerError.AccessDenied || e.reason is TrackerError.ProjectNotFound) throw e
            skipped++
            null
        }
    }
    val days = read.associate { (item, history) ->
        // With a blocked label, an item that does not bear it is not blocked, whatever was recorded.
        val blocked = if (blockedLabel == null) item.blockedSince else if (held(item).blocked) history.blocked ?: item.blockedSince else null
        item.number to EntryDays(history.release ?: item.releaseSince, history.state ?: item.stateSince, blocked)
    }
    val stays = read.filterNot { (item, _) -> item.notDelivered }.flatMap { it.second.stays }
    if (read.isNotEmpty()) withContext(Dispatchers.IO) { store.replaceHistory(settings.apiUrl, settings.project, days, stays) }
    record?.histories(events)
    return BackfillCounts(read.size, read.count { it.second.release != null }, stays.size, skipped)
}

/**
 * Reads the project of [settings] from [tracker], by reads only, and replaces its cache in [store], where [track]
 * gives the items their entry days (storage R16, R19); then [record], when there is one, adds what was read to the
 * learning base (machine-learning R6), starts its copy of the day (R42) and its first reading (R57).
 */
internal suspend fun refreshCache(tracker: DeliveryTracker, store: LocalStore, settings: DeliveryTrackerSettings, track: EntryTracking, record: Record?): RefreshCounts =
    readProject(tracker, forRecord = record?.readsComments == true).keep(store, settings, track, record).also {
        record?.backUp()
        record?.catchUp(tracker)
    }

/** What a refresh read of a project, nothing of it kept yet: [hierarchy] is `null` on a tracker without one, and [comments] what it read of them. */
internal class ProjectRead(val items: List<WorkItem>, val milestones: List<Milestone>, val hierarchy: Hierarchy?, val comments: CommentsRead)

/** Reads the project of [tracker], by reads only, waiting as it asks when its limit of requests is reached (product R9). */
internal suspend fun readProject(tracker: DeliveryTracker, forRecord: Boolean): ProjectRead {
    val patience = Patience()
    val items = patience.read { tracker.workItems() }
    val milestones = if (Capability.MILESTONES in tracker.capabilities) patience.read { tracker.milestones() } else emptyList()
    return readHierarchy(tracker, patience, items.map { it.number }.toSet(), forRecord).let { (hierarchy, comments) -> ProjectRead(items, milestones, hierarchy, comments) }
}

/** Keeps what was read of the project of [settings] in the cache, then in the learning base (the second half of [refreshCache]). */
internal suspend fun ProjectRead.keep(store: LocalStore, settings: DeliveryTrackerSettings, track: EntryTracking, record: Record?): RefreshCounts {
    val pruned = withContext(Dispatchers.IO) {
        store.replaceProjectCache(settings.apiUrl, settings.project, items, milestones, track).also {
            if (hierarchy != null) store.saveSetting(settings.apiUrl, settings.project, HIERARCHY_SETTING, Json.encodeToString(hierarchy))
        }
    }
    record?.refreshed(items, hierarchy, comments)
    record?.forecasts(store)
    val open = items.count { it.state == WorkItemState.OPEN }
    return RefreshCounts(items.size, open, items.size - open, pruned)
}

/**
 * Reads the hierarchy, with the last comments, and the recent comments of the project (backlog R19). A tracker that
 * refuses either read stops nothing: what it said stands in their place. A tracker without hierarchy is not asked for it, and the
 * comments are then read only [forRecord], for the learning base (machine-learning R39): one request serves both.
 */
private suspend fun readHierarchy(tracker: DeliveryTracker, patience: Patience, cached: Set<Long>, forRecord: Boolean): Pair<Hierarchy?, CommentsRead> {
    val withHierarchy = Capability.HIERARCHY in tracker.capabilities
    val withComments = Capability.COMMENTS in tracker.capabilities
    var failure: String? = null
    val nodes = if (!withHierarchy) null else try {
        patience.read { tracker.hierarchy() }
    } catch (e: TrackerException) {
        failure = e.message.orEmpty()
        null
    }
    val comments = when {
        !withComments -> CommentsRead.None
        nodes == null && !forRecord -> CommentsRead.NotAsked
        else -> try {
            CommentsRead.Read(patience.read { tracker.recentComments() })
        } catch (e: TrackerException) {
            CommentsRead.Refused(e.message.orEmpty())
        }
    }
    if (!withHierarchy) return null to comments
    val last = if (withComments) (comments as? CommentsRead.Read)?.recent?.let(::latestComments) else emptyMap()
    return (if (nodes == null) Hierarchy(failure = failure) else projectHierarchy(cached, nodes, last, (comments as? CommentsRead.Refused)?.why)) to comments
}

private const val HIERARCHY_SETTING = "hierarchy"

/** What the last refresh read of the hierarchy of the project (backlog R19); `null` when none read it, or when what is kept cannot be read. */
internal fun LocalStore.hierarchy(settings: DeliveryTrackerSettings): Hierarchy? =
    setting(settings.apiUrl, settings.project, HIERARCHY_SETTING)?.let { kept -> runCatching { Json.decodeFromString<Hierarchy>(kept) }.getOrNull() }
