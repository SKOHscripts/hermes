package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.Hierarchy
import com.skohscripts.hermes.core.learning.recording
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.RecordCounts
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The file of the learning base in the data directory, apart from the cache (machine-learning R41). */
internal const val LEARNING_FILE = "learning.db"

/**
 * The record of the learning base (machine-learning R38): what each refresh of the project of [profile] adds to
 * [base]. A demo, a profile that turns the record off and a base that did not open have none.
 */
internal class Record(private val base: LearningStore, private val profile: Profile, private val err: (String) -> Unit, private val clock: Clock = Clock.systemUTC()) : AutoCloseable {
    // Two pages may refresh at once: each record reads the base's copies before it writes, so they take turns.
    private val turn = Mutex()

    /**
     * Records what a refresh read (machine-learning R6): the projects that the profile excludes leave the base (R8),
     * and the [items] of the project, open and closed, enter it as they are, with the parents of the [hierarchy]
     * when the refresh read one. A base that fails stops nothing (R41): the reason goes to the error output.
     */
    suspend fun refreshed(items: List<WorkItem>, hierarchy: Hierarchy?): RecordCounts? = turn.withLock {
        withContext(Dispatchers.IO) {
            val delivery = profile.deliveryTracker
            val excluded = profile.learning?.excluded.orEmpty()
            try {
                excluded.forEach { base.removeProject(delivery.apiUrl, it) }
                if (delivery.project in excluded) return@withContext null
                val parents = hierarchy?.takeIf { it.failure == null }?.parents
                val kept = items.map(recording(profile.dependencies, GitLabTracker.WORK_ITEM_LINK, parents.orEmpty()))
                base.recordRefresh(delivery.apiUrl, delivery.project, kept, LocalDate.now(clock.withZone(ZoneId.systemDefault())).toString(), parentsRead = parents != null)
            } catch (e: Exception) {
                err("learning base: ${e.message}")
                null
            }
        }
    }

    override fun close() = base.close()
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
