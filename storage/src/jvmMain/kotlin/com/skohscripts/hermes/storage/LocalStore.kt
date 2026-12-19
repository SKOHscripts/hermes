package com.skohscripts.hermes.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.storage.db.HermesDatabase
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** A description as it was before a rewrite (docs/spec/storage.md R7). */
data class DescriptionBackup(val text: String, val savedAt: Instant)

/** Labels and assignees are one column each, a JSON array of texts (storage.md § Decisions). */
private val TEXTS = ListSerializer(String.serializer())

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
     * Replaces the cache of a project with what a refresh read, in one transaction, records the time of the refresh,
     * and returns the number of cached items that are no longer listed (storage R9 to R12). A number or identifier
     * listed twice fails the table's key, which rolls the whole replacement back.
     */
    fun replaceProjectCache(tracker: String, project: String, items: List<WorkItem>, milestones: List<Milestone>): Int {
        val q = database.cacheQueries
        return database.transactionWithResult {
            val before = q.workItemNumbers(tracker, project).executeAsList()
            q.deleteWorkItems(tracker, project)
            for (item in items) insert(tracker, project, item)
            q.deleteMilestones(tracker, project)
            for (m in milestones) {
                q.insertMilestone(tracker, project, m.id, m.title, if (m.open) 1 else 0, m.startDate, m.dueDate, m.description, m.webUrl)
            }
            q.setRefreshedAt(tracker, project, clock.instant().toEpochMilli())
            (before.toSet() - items.map { it.number }.toSet()).size
        }
    }

    /** Replaces the cached work item of [item]'s number, or adds it; the rest of the cache stays (storage R18). */
    fun saveWorkItem(tracker: String, project: String, item: WorkItem) {
        database.transaction {
            database.cacheQueries.deleteWorkItem(tracker, project, item.number)
            insert(tracker, project, item)
        }
    }

    private fun insert(tracker: String, project: String, item: WorkItem) {
        database.cacheQueries.insertWorkItem(
            tracker, project, item.number, item.title, item.state.name, item.webUrl, item.description,
            Json.encodeToString(TEXTS, item.labels), item.milestone, item.milestoneDueDate,
            Json.encodeToString(TEXTS, item.assignees), item.author, item.createdAt, item.updatedAt, item.closedAt,
            item.dueDate, item.weight?.toLong(), item.commentCount.toLong(), item.projectId,
        )
    }

    /** The cached work items of a project, by number, with every field a refresh handed (storage R9, R13). */
    fun workItems(tracker: String, project: String): List<WorkItem> =
        database.cacheQueries.workItems(tracker, project) { number, title, state, webUrl, description, labels, milestone,
                                                             milestoneDueDate, assignees, author, createdAt, updatedAt, closedAt, dueDate, weight, commentCount, projectId ->
            WorkItem(
                number, title, WorkItemState.valueOf(state), webUrl, description, Json.decodeFromString(TEXTS, labels), milestone,
                milestoneDueDate, Json.decodeFromString(TEXTS, assignees), author, createdAt, updatedAt, closedAt, dueDate,
                weight?.toInt(), commentCount.toInt(), projectId,
            )
        }.executeAsList()

    /** The cached milestones of a project, by identifier (storage R9, R13). */
    fun milestones(tracker: String, project: String): List<Milestone> =
        database.cacheQueries.milestones(tracker, project) { id, title, open, startDate, dueDate, description, webUrl ->
            Milestone(id, title, open != 0L, startDate, dueDate, description, webUrl)
        }.executeAsList()

    /** The time of the last refresh of a project, or `null` when it was never refreshed (storage R12). */
    fun refreshedAt(tracker: String, project: String): Instant? =
        database.cacheQueries.refreshedAt(tracker, project).executeAsOneOrNull()?.let(Instant::ofEpochMilli)

    /** The text kept under [key] for a project, or `null` (storage R17). */
    fun setting(tracker: String, project: String, key: String): String? =
        database.settingQueries.valueOf(tracker, project, key).executeAsOneOrNull()

    /** Keeps [value] under [key] for a project, in place of the text kept before (storage R17). */
    fun saveSetting(tracker: String, project: String, key: String, value: String) {
        database.settingQueries.save(tracker, project, key, value)
    }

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
