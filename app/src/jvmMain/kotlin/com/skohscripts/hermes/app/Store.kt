package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.EntryTracking
import com.skohscripts.hermes.core.backlog.entryTracking
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

/** Opens the store of the data directory, created for the user only; `null` after printing why it did not open (storage R14). */
internal fun openStore(env: Map<String, String>, err: (String) -> Unit): LocalStore? {
    val directory = dataDirectory(env)
    val file = directory.resolve("hermes.db")
    return try {
        createDataDirectory(directory)
        LocalStore.open(file)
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
internal fun Profile.tracking(): EntryTracking = entryTracking(dependencies, GitLabTracker.WORK_ITEM_LINK)

/**
 * Reads the project of [settings] from [tracker], by reads only, and replaces its cache in [store], where [track]
 * gives the items their entry days (storage R16, R19).
 */
suspend fun refreshCache(tracker: DeliveryTracker, store: LocalStore, settings: DeliveryTrackerSettings, track: EntryTracking): RefreshCounts {
    val items = tracker.workItems()
    val milestones = if (Capability.MILESTONES in tracker.capabilities) tracker.milestones() else emptyList()
    val pruned = withContext(Dispatchers.IO) { store.replaceProjectCache(settings.apiUrl, settings.project, items, milestones, track) }
    val open = items.count { it.state == WorkItemState.OPEN }
    return RefreshCounts(items.size, open, items.size - open, pruned)
}
