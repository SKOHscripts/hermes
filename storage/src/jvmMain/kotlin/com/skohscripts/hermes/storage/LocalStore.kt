package com.skohscripts.hermes.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.storage.db.HermesDatabase
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/** A description as it was before a rewrite (docs/spec/storage.md R7). */
data class DescriptionBackup(val text: String, val savedAt: Instant)

/** A milestone of the cache: the store's own type while the core has none (storage.md § Open questions). */
data class CachedMilestone(val id: Long, val title: String, val dueDate: LocalDate?)

/** Why a file was not opened (storage R3, R4). */
class StoreOpenException(message: String) : Exception(message)

/**
 * The local store, one SQLite file (docs/spec/storage.md). Its functions are blocking: a caller in a coroutine runs
 * them on `Dispatchers.IO`. A tracker is its API address, a project its path on that tracker (storage § Business rules).
 */
class LocalStore private constructor(
    private val driver: JdbcSqliteDriver,
    private val database: HermesDatabase,
    private val clock: Clock,
) : AutoCloseable {

    /** Saves [previous] before a rewrite and keeps the item's [BACKUPS_KEPT] newest backups (storage R5, R6, R8). */
    fun saveDescriptionBackup(tracker: String, project: String, item: String, previous: String) {
        val q = database.descriptionBackupQueries
        database.transaction {
            q.insert(tracker, project, item, previous, clock.instant().toEpochMilli())
            q.deleteBeyond(tracker, project, item, BACKUPS_KEPT.toLong())
        }
    }

    /** The backups of an item, newest first (storage R7). */
    fun descriptionBackups(tracker: String, project: String, item: String): List<DescriptionBackup> =
        database.descriptionBackupQueries.ofItem(tracker, project, item) { text, savedAt ->
            DescriptionBackup(text, Instant.ofEpochMilli(savedAt))
        }.executeAsList()

    /**
     * Replaces the cache of a project with what a refresh read, in one transaction, and returns the number of cached
     * items that are no longer listed (storage R9 to R11). A number or identifier listed twice fails the table's key,
     * which rolls the whole replacement back.
     */
    fun replaceProjectCache(tracker: String, project: String, items: List<WorkItem>, milestones: List<CachedMilestone>): Int {
        val q = database.cacheQueries
        return database.transactionWithResult {
            val before = q.workItems(tracker, project).executeAsList().map { it.number }
            q.deleteWorkItems(tracker, project)
            items.forEach { q.insertWorkItem(tracker, project, it.number, it.title, it.state.name, it.webUrl) }
            q.deleteMilestones(tracker, project)
            milestones.forEach { q.insertMilestone(tracker, project, it.id, it.title, it.dueDate?.toString()) }
            (before.toSet() - items.map { it.number }.toSet()).size
        }
    }

    /** The cached work items of a project, by number (storage R9). */
    fun workItems(tracker: String, project: String): List<WorkItem> =
        database.cacheQueries.workItems(tracker, project) { number, title, state, webUrl ->
            WorkItem(number, title, WorkItemState.valueOf(state), webUrl)
        }.executeAsList()

    /** The cached milestones of a project, by identifier (storage R9). */
    fun milestones(tracker: String, project: String): List<CachedMilestone> =
        database.cacheQueries.milestones(tracker, project) { id, title, dueDate ->
            CachedMilestone(id, title, dueDate?.let(LocalDate::parse))
        }.executeAsList()

    override fun close() = driver.close()

    companion object {
        /** Backups kept per item, as in the reference (GRD-07, GRD-14). */
        const val BACKUPS_KEPT = 20

        /**
         * Opens [file], creating it or upgrading its schema in one transaction (storage R1, R2), or refuses it
         * without writing (R3, R4). The version is read here, not by the driver's schema constructor, which would
         * open a newer file silently (storage § Decisions).
         */
        fun open(file: Path, clock: Clock = Clock.systemUTC()): LocalStore {
            val driver = JdbcSqliteDriver("jdbc:sqlite:$file")
            try {
                val database = HermesDatabase(driver)
                val schema = HermesDatabase.Schema
                database.transaction {
                    val version = driver.long("PRAGMA user_version")
                    when {
                        version > schema.version -> throw StoreOpenException(
                            "The local database $file has schema version $version, newer than version ${schema.version} " +
                                "that this HERMES knows: open it with a newer HERMES.",
                        )
                        version == 0L && driver.long("SELECT count(*) FROM sqlite_master") > 0 -> throw StoreOpenException(
                            "The file $file is not a HERMES database: it holds tables but no schema version.",
                        )
                        version < schema.version -> {
                            schema.migrate(driver, version, schema.version)
                            driver.execute(null, "PRAGMA user_version = ${schema.version}", 0)
                        }
                    }
                }
                return LocalStore(driver, database, clock)
            } catch (e: Throwable) {
                driver.close()
                throw e
            }
        }

        private fun JdbcSqliteDriver.long(sql: String): Long =
            executeQuery(null, sql, { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L) }, 0).value
    }
}
