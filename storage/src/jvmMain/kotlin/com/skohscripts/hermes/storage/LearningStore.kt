package com.skohscripts.hermes.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.learning.eventsOf
import com.skohscripts.hermes.storage.learning.LearningDatabase
import java.nio.file.Path
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val TEXTS = ListSerializer(String.serializer())

/** What a refresh added to the learning base: the work items it read, those the base saw for the first time, and the events recorded. */
data class RecordCounts(val items: Int, val added: Int, val events: Int)

/** What the learning base holds: its projects, its work items, the closed ones among them, its events, and the day its record began. */
data class BaseCounts(val projects: Int, val items: Long, val closed: Long, val events: Long, val since: String?)

/**
 * The learning base, one SQLite file apart from the cache (docs/spec/machine-learning.md R5, R41): what is known of
 * every work item of the projects recorded, open or closed, and what happened to each. Its functions are blocking,
 * as those of [LocalStore]. A tracker is its API address, a project its path on that tracker.
 */
class LearningStore private constructor(private val driver: JdbcSqliteDriver, private val database: LearningDatabase) : AutoCloseable {

    /**
     * Records what a refresh of [day], `YYYY-MM-DD`, read of a project, in one transaction (machine-learning R5,
     * R6): each work item as it is now, and the events that the base's own copy of it shows. A work item that the
     * refresh no longer lists keeps what the base holds of it (R8). When the refresh did not read the parents
     * ([parentsRead] false), each item keeps the parent the base knew.
     */
    fun recordRefresh(tracker: String, project: String, items: List<RecordedItem>, day: String, parentsRead: Boolean = true): RecordCounts = database.transactionWithResult {
        val q = database.learningQueries
        if (q.meta(SINCE).executeAsOneOrNull() == null) q.saveMeta(SINCE, day)
        val before = items(tracker, project).associateBy { it.number }
        var events = 0
        for (read in items) {
            val known = before[read.number]
            val item = if (parentsRead) read else read.copy(parent = known?.parent)
            for (event in eventsOf(known, item, day)) {
                q.insertEvent(tracker, project, event.number, event.day, event.kind.name, event.value, if (event.fromTracker) 1 else 0)
                events++
            }
            val labels = Json.encodeToString(TEXTS, item.labels)
            val assignees = Json.encodeToString(TEXTS, item.assignees)
            val blockers = Json.encodeToString(TEXTS, item.blockers)
            val blocked = if (item.blocked) 1L else 0L
            if (known == null) {
                q.insertItem(
                    tracker, project, item.number, item.title, item.description, item.state.name, labels, assignees, item.weight?.toLong(),
                    item.author, item.release, item.parent, item.createdAt, item.closedAt, item.dueDate, item.workflowState, blocked, blockers, day,
                )
            } else if (known != item) {
                q.updateItem(
                    item.title, item.description, item.state.name, labels, assignees, item.weight?.toLong(), item.author, item.release, item.parent,
                    item.createdAt, item.closedAt, item.dueDate, item.workflowState, blocked, blockers, tracker, project, item.number,
                )
            }
        }
        RecordCounts(items.size, items.count { it.number !in before }, events)
    }

    /** The work items the base holds for a project, by number (machine-learning R5). */
    fun items(tracker: String, project: String): List<RecordedItem> =
        database.learningQueries.itemsOfProject(tracker, project) { number, title, description, state, labels, assignees, weight, author, release, parent, createdAt, closedAt, dueDate, workflowState, blocked, blockers ->
            RecordedItem(
                number, title, description, WorkItemState.valueOf(state), Json.decodeFromString(TEXTS, labels), Json.decodeFromString(TEXTS, assignees),
                weight?.toInt(), author, release, parent, createdAt, closedAt, dueDate, workflowState, blocked != 0L, Json.decodeFromString(TEXTS, blockers),
            )
        }.executeAsList()

    /** The events of a project, in the order they were recorded (machine-learning R5). */
    fun events(tracker: String, project: String): List<RecordedEvent> =
        database.learningQueries.eventsOfProject(tracker, project) { number, day, kind, value, fromTracker ->
            RecordedEvent(number, day, EventKind.valueOf(kind), value, fromTracker != 0L)
        }.executeAsList()

    /** Takes a project out of the base, with its events (machine-learning R8); the number of work items it held. */
    fun removeProject(tracker: String, project: String): Int = database.transactionWithResult {
        val held = database.learningQueries.itemsOfProject(tracker, project).executeAsList().size
        database.learningQueries.deleteEventsOfProject(tracker, project)
        database.learningQueries.deleteItemsOfProject(tracker, project)
        held
    }

    /** What the base holds, for the learning page (machine-learning R35). */
    fun counts(): BaseCounts {
        val q = database.learningQueries
        return BaseCounts(q.projects().executeAsList().size, q.countItems().executeAsOne(), q.countClosedItems().executeAsOne(), q.countEvents().executeAsOne(), q.meta(SINCE).executeAsOneOrNull())
    }

    override fun close() = driver.close()

    companion object {
        /** The day the record began, kept in the base itself. */
        private const val SINCE = "recordSince"

        /**
         * Opens [file], creating it or upgrading its schema in one transaction, or refuses it without writing: a
         * base of a newer HERMES, or a file that is no learning base (the rules of [LocalStore.open], storage R1 to R4).
         */
        fun open(file: Path): LearningStore {
            val driver = JdbcSqliteDriver("jdbc:sqlite:$file")
            try {
                val database = LearningDatabase(driver)
                val schema = LearningDatabase.Schema
                database.transaction {
                    val version = driver.long("PRAGMA user_version")
                    when {
                        version > schema.version -> throw StoreOpenException(
                            "The learning base $file has schema version $version, newer than version ${schema.version} " +
                                "that this HERMES knows: open it with a newer HERMES.",
                        )
                        version == 0L && driver.long("SELECT count(*) FROM sqlite_master") > 0 -> throw StoreOpenException(
                            "The file $file is not a learning base of HERMES: it holds tables but no schema version.",
                        )
                        version < schema.version -> {
                            schema.migrate(driver, version, schema.version)
                            driver.execute(null, "PRAGMA user_version = ${schema.version}", 0)
                        }
                    }
                }
                return LearningStore(driver, database)
            } catch (e: Throwable) {
                driver.close()
                throw e
            }
        }

        private fun JdbcSqliteDriver.long(sql: String): Long =
            executeQuery(null, sql, { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L) }, 0).value
    }
}
