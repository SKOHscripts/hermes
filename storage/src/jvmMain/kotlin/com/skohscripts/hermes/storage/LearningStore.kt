package com.skohscripts.hermes.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.learning.TrackerHistory
import com.skohscripts.hermes.core.learning.eventsOf
import com.skohscripts.hermes.storage.learning.LearningDatabase
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val TEXTS = ListSerializer(String.serializer())

/** What a refresh added to the learning base: the work items it read, those the base saw for the first time, and the events recorded. */
data class RecordCounts(val items: Int, val added: Int, val events: Int)

/**
 * What the learning base holds: its projects, its work items, the closed ones among them, its events, the day its
 * record began, and the work items that wait for the first reading of their history (machine-learning R57).
 */
data class BaseCounts(val projects: Int, val items: Long, val closed: Long, val events: Long, val since: String?, val waiting: Long)

/** What the learning base holds of one project: its work items, the [closed] ones among them, and those [waiting] for the first reading of their history. */
data class ProjectCounts(val tracker: String, val project: String, val items: Long, val closed: Long, val waiting: Long)

/**
 * The learning base, one SQLite file apart from the cache (docs/spec/machine-learning.md R5, R41): what is known of
 * every work item of the projects recorded, open or closed, and what happened to each. Its functions are blocking,
 * as those of [LocalStore]. A tracker is its API address, a project its path on that tracker.
 */
class LearningStore private constructor(private val driver: JdbcSqliteDriver, private val database: LearningDatabase) : AutoCloseable {

    /**
     * Records what a refresh of [day], `YYYY-MM-DD`, read of a project at the instant [at], in ISO 8601, in one
     * transaction (machine-learning R5, R6): each work item as it is now, and the events that the base's own copy
     * of it shows. A work item that the refresh no longer lists keeps what the base holds of it (R8). When the
     * refresh did not read the parents ([parentsRead] false), each item keeps the parent the base knew.
     */
    fun recordRefresh(tracker: String, project: String, items: List<RecordedItem>, day: String, at: String, parentsRead: Boolean = true): RecordCounts = database.transactionWithResult {
        val q = database.learningQueries
        if (q.meta(SINCE).executeAsOneOrNull() == null) q.saveMeta(SINCE, day)
        q.saveMeta(LAST, day)
        changed()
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
                    item.author, item.release, item.parent, item.createdAt, item.closedAt, item.dueDate, item.workflowState, blocked, blockers, day, at,
                )
            } else if (known != item) {
                q.updateItem(
                    item.title, item.description, item.state.name, labels, assignees, item.weight?.toLong(), item.author, item.release, item.parent,
                    item.createdAt, item.closedAt, item.dueDate, item.workflowState, blocked, blockers, tracker, project, item.number,
                )
            }
        }
        // The variables of one statement are bounded: the work items the refresh listed are marked by groups.
        items.map { it.number }.chunked(500).forEach { q.markSeen(at, tracker, project, it) }
        RecordCounts(items.size, items.count { it.number !in before }, events)
    }

    /**
     * The work items of a project that wait for the first reading of their history, [limit] at most: the closed ones
     * first, the last closed first, then the open ones (machine-learning R57).
     */
    fun waiting(tracker: String, project: String, limit: Int): List<Long> =
        database.learningQueries.waiting(tracker, project, limit.toLong()).executeAsList()

    /**
     * Records what the history of the tracker gives for a work item, read on [day], in one transaction
     * (machine-learning R6): [history] receives the instant of the last refresh that listed the work item, and its
     * events, with their real days, replace every event of the kinds it names, those a refresh dated and those of an
     * earlier reading. The work item no longer waits. False, and nothing recorded, for a work item the base does not
     * hold and when [history] gives nothing to record, `null`.
     */
    fun recordHistory(tracker: String, project: String, number: Long, day: String, history: (seenAt: String) -> TrackerHistory?): Boolean = database.transactionWithResult {
        val q = database.learningQueries
        val seenAt = q.seenAt(tracker, project, number).executeAsOneOrNull() ?: return@transactionWithResult false
        val read = history(seenAt) ?: return@transactionWithResult false
        if (read.replaced.isNotEmpty()) q.deleteEventsOfKinds(tracker, project, number, read.replaced.map { it.name })
        for (event in read.events) q.insertEvent(tracker, project, number, event.day, event.kind.name, event.value, if (event.fromTracker) 1 else 0)
        q.markRead(day, tracker, project, number)
        changed()
        true
    }

    /** The work item no longer waits for its history, which the tracker no longer has: its events stay as they are. */
    fun skipHistory(tracker: String, project: String, number: Long, day: String) = database.transaction {
        database.learningQueries.markRead(day, tracker, project, number)
        changed()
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
        database.learningQueries.deleteForecastsOfProject(tracker, project)
        database.learningQueries.deleteItemsOfProject(tracker, project)
        if (held > 0) changed()
        held
    }

    /**
     * Records the forecasts of the releases of a project on a day, in one transaction (machine-learning R19): the
     * forecast of a release replaces the one the base held for the same day.
     */
    fun recordForecasts(tracker: String, project: String, forecasts: List<RecordedForecast>) = database.transaction {
        for (f in forecasts) database.learningQueries.saveForecast(tracker, project, f.release, f.day, f.p50, f.p85, f.p95, f.scope.toLong(), f.done.toLong(), f.dueDate)
        if (forecasts.isNotEmpty()) changed()
    }

    /** The forecasts recorded for a project, by release then by day. */
    fun forecasts(tracker: String, project: String): List<RecordedForecast> =
        database.learningQueries.forecastsOfProject(tracker, project) { release, day, p50, p85, p95, scope, done, dueDate ->
            RecordedForecast(release, day, p50, p85, p95, scope.toInt(), done.toInt(), dueDate)
        }.executeAsList()

    /** What the base holds, for the learning page (machine-learning R35). */
    fun counts(): BaseCounts {
        val q = database.learningQueries
        return BaseCounts(
            q.projects().executeAsList().size, q.countItems().executeAsOne(), q.countClosedItems().executeAsOne(), q.countEvents().executeAsOne(),
            q.meta(SINCE).executeAsOneOrNull(), q.countWaiting().executeAsOne(),
        )
    }

    /** What the base holds of each project, by tracker then by project, for the learning page (machine-learning R35). */
    fun projects(): List<ProjectCounts> = database.learningQueries.projectCounts(::ProjectCounts).executeAsList()

    /**
     * Forgets what was learned (machine-learning R8): every work item, event and forecast, and what the base says of
     * itself, then the file is written again without them. The base is then an empty one, which the next refresh
     * starts again, and which no copy is owed to.
     */
    fun forget() {
        database.transaction {
            database.learningQueries.deleteAllEvents()
            database.learningQueries.deleteAllForecasts()
            database.learningQueries.deleteAllItems()
            database.learningQueries.deleteAllMeta()
        }
        compact()
    }

    /**
     * Writes the file again without what was deleted from it (machine-learning R8): SQLite keeps the rows it
     * deleted in the pages it freed, readable in the file, until a `VACUUM`. It keeps the version of the format.
     */
    fun compact() {
        driver.execute(null, "VACUUM", 0)
    }

    /** What the base holds of what cannot be computed again, compared with a copy of it (machine-learning R42, R44). */
    fun content(): BaseContent {
        val q = database.learningQueries
        return BaseContent(
            q.countItems().executeAsOne(), q.countEvents().executeAsOne(), q.countForecasts().executeAsOne(),
            q.meta(SINCE).executeAsOneOrNull(), q.meta(LAST).executeAsOneOrNull(),
        )
    }

    /**
     * Writes the base as it is now into the file [into], which must not exist, without stopping its readers
     * (machine-learning R42): SQLite's `VACUUM INTO`, which keeps the version of the format. The caller lets no
     * write run meanwhile, so that what the snapshot says it holds is what the file holds. A snapshot that fails
     * leaves no file.
     */
    fun snapshot(into: Path): BaseSnapshot {
        val taken = BaseSnapshot(into, content(), revision())
        try {
            driver.execute(null, "VACUUM INTO ?", 1) { bindString(0, into.toString()) }
        } catch (e: Exception) {
            // What a full disk left of the snapshot is no copy.
            Files.deleteIfExists(into)
            throw e
        }
        return taken
    }

    /**
     * Writes what the base holds to [out] as a stream of rows, read between two writes (encryption R12); the rows
     * written, by table. The caller closes [out].
     */
    fun writeRows(out: OutputStream): Map<String, Long> = database.transactionWithResult {
        val connection = driver.getConnection()
        try {
            Rows.write(connection, out)
        } finally {
            driver.closeConnection(connection)
        }
    }

    /** Notes that the base was copied as it was at [revision], the one of the snapshot kept (machine-learning R42). */
    fun copied(revision: Long) = database.learningQueries.saveMeta(COPIED, revision.toString())

    /** Whether a write changed the base since its last copy; a base that never held anything did not change. */
    fun changedSinceCopy(): Boolean = revision() != (database.learningQueries.meta(COPIED).executeAsOneOrNull()?.toLongOrNull() ?: 0L)

    private fun revision(): Long = database.learningQueries.meta(REVISION).executeAsOneOrNull()?.toLongOrNull() ?: 0L

    /** Counts one more write, inside its transaction: what [changedSinceCopy] reads. */
    private fun changed() = database.learningQueries.saveMeta(REVISION, (revision() + 1).toString())

    override fun close() = driver.close()

    companion object {
        /** The day the record began, kept in the base itself. */
        private const val SINCE = "recordSince"

        /** The day of the last refresh recorded. */
        private const val LAST = "recordedOn"

        /** The count of the writes of the base, and its value at the last copy kept. */
        private const val REVISION = "revision"
        private const val COPIED = "copiedRevision"

        /**
         * Opens [file], creating it or upgrading its schema in one transaction, or refuses it without writing: a
         * base of a newer HERMES ([NewerStoreException]), a file that is no learning base (the rules of
         * [LocalStore.open], storage R1 to R4), or a base that fails the check of SQLite (machine-learning R43). With
         * a [key], 32 bytes, the file is encrypted with it, and only so (encryption R7).
         */
        fun open(file: Path, key: ByteArray? = null): LearningStore {
            val driver = storeDriver(file, key)
            try {
                val database = LearningDatabase(driver)
                val schema = LearningDatabase.Schema
                database.transaction {
                    val version = driver.long("PRAGMA user_version")
                    when {
                        version > schema.version -> throw NewerStoreException(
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
                // SQLite's own check of the file, which reads it once: a quarter of a second for 100,000 work items.
                val check = driver.text("PRAGMA quick_check(1)")
                if (check != "ok") throw StoreOpenException("The learning base $file fails the check of SQLite: $check")
                return LearningStore(driver, database)
            } catch (e: Throwable) {
                driver.close()
                throw e
            }
        }

        /**
         * Writes a learning base into [file], which must not exist, from the stream of [rows] that another base
         * wrote ([writeRows]), encrypted with [key] when there is one, and opens it (encryption R12, R13). The
         * tables and the columns are those of the schema version the stream names: a stream that names another one
         * is refused, and so is a base that a newer HERMES wrote ([NewerStoreException]). A failure leaves no file.
         */
        fun fromRows(file: Path, rows: InputStream, key: ByteArray? = null): LearningStore {
            check(!Files.exists(file)) { "the file $file exists" }
            try {
                val driver = storeDriver(file, key)
                try {
                    val database = LearningDatabase(driver)
                    val schema = LearningDatabase.Schema
                    database.transaction {
                        val connection = driver.getConnection()
                        try {
                            Rows.read(
                                rows,
                                begin = { version ->
                                    if (version > schema.version) throw NewerStoreException("This base was saved by a newer HERMES (schema version $version, and this HERMES knows version ${schema.version}).")
                                    if (version < 1) throw RowsException("this is not the content of a learning base of HERMES")
                                    schema.migrate(driver, 0, version)
                                    driver.execute(null, "PRAGMA user_version = $version", 0)
                                },
                                table = { name, columns ->
                                    // The names come from a file: only those of the schema enter a statement.
                                    if (name !in Rows.tables(connection) || !Rows.columns(connection, name).containsAll(columns)) throw RowsException("this is not the content of a learning base of HERMES")
                                    val insert = connection.prepareStatement("INSERT INTO \"$name\" (${columns.joinToString { "\"$it\"" }}) VALUES (${columns.joinToString { "?" }})")
                                    val take: (Array<Any?>) -> Unit = { values ->
                                        values.forEachIndexed { index, value -> insert.setObject(index + 1, value) }
                                        insert.executeUpdate()
                                    }
                                    take
                                },
                            )
                        } finally {
                            driver.closeConnection(connection)
                        }
                    }
                } finally {
                    driver.close()
                }
                return open(file, key)
            } catch (e: Throwable) {
                for (suffix in listOf("", "-journal", "-wal", "-shm")) Files.deleteIfExists(file.resolveSibling(file.fileName.toString() + suffix))
                throw e
            }
        }

        private fun JdbcSqliteDriver.long(sql: String): Long =
            executeQuery(null, sql, { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L) }, 0).value

        private fun JdbcSqliteDriver.text(sql: String): String =
            executeQuery(null, sql, { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getString(0).orEmpty() else "") }, 0).value
    }
}
