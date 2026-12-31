package com.skohscripts.hermes.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.learning.AdjustedVectors
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.DESCRIPTION
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.FORECAST_METHOD
import com.skohscripts.hermes.core.learning.MOVED_KINDS
import com.skohscripts.hermes.core.learning.Mention
import com.skohscripts.hermes.core.learning.MentionKind
import com.skohscripts.hermes.core.learning.MentionRules
import com.skohscripts.hermes.core.learning.RecordedComment
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.learning.RecordedMention
import com.skohscripts.hermes.core.learning.Timeline
import com.skohscripts.hermes.core.learning.TrackerHistory
import com.skohscripts.hermes.core.learning.afterHistory
import com.skohscripts.hermes.core.learning.afterRefresh
import com.skohscripts.hermes.core.learning.dayOf
import com.skohscripts.hermes.core.learning.eventsOf
import com.skohscripts.hermes.storage.learning.LearningDatabase
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val TEXTS = ListSerializer(String.serializer())

/** What a refresh added to the learning base: the work items it read, those the base saw for the first time, and the events recorded. */
data class RecordCounts(val items: Int, val added: Int, val events: Int)

/**
 * What the learning base holds: its projects, its work items, the closed ones among them, its events, the day its
 * record began, the work items that wait for the first reading of their history (machine-learning R57), the
 * comments people wrote (R39) and the mentions their texts make (R40).
 */
data class BaseCounts(
    val projects: Int,
    val items: Long,
    val closed: Long,
    val events: Long,
    val since: String?,
    val waiting: Long,
    val comments: Long = 0,
    val mentions: Long = 0,
)

/** What the learning base holds of one project: its work items, the [closed] ones among them, and those [waiting] for the first reading of their history, [waitingClosed] of which are closed. */
data class ProjectCounts(val tracker: String, val project: String, val items: Long, val closed: Long, val waiting: Long, val waitingClosed: Long)

/** What a page [said] of a [subject], a release by its title or a work item by its number, on a [day], as JSON, and its [outcome] once it is known (machine-learning R19). */
data class Prediction(val subject: String, val day: String, val said: String, val outcome: String? = null)

/** A training (machine-learning R62): its instant, how long it [took] in milliseconds, what started it, its seed, and its [report] as JSON, or why it failed. */
data class TrainingRun(val at: String, val took: Long, val cause: String, val seed: Long, val report: String?, val failure: String? = null)

/** What a training made of the texts of a project on a [day] (machine-learning R60): the [vectors] of its words, and its [trials] as JSON. */
class KeptTexts(val day: String, val vectors: AdjustedVectors, val trials: String)

/**
 * The learning base, one SQLite file apart from the cache (docs/spec/machine-learning.md R5, R41): what is known of
 * every work item of the projects recorded, open or closed, and what happened to each. Its functions are blocking,
 * as those of [LocalStore]. A tracker is its API address, a project its path on that tracker.
 */
class LearningStore private constructor(private val driver: JdbcSqliteDriver, private val database: LearningDatabase, private val key: ByteArray?) : AutoCloseable {

    /**
     * Records what a refresh of [day], `YYYY-MM-DD`, read of a project at the instant [at], in ISO 8601, in one
     * transaction (machine-learning R5, R6): each work item as it is now, and the events that the base's own copy
     * of it shows. A work item that the refresh no longer lists keeps what the base holds of it (R8). When the
     * refresh did not read the parents ([parentsRead] false), each item keeps the parent the base knew. With
     * [mentions], the mentions of a description are read when the work item enters the base and when its
     * description changes (R40), and those of every description when the rule no longer reads as it did: a mention
     * keeps the day it was first read on, the day of the refresh, or the day the work item was created for one
     * that enters or is read again. A project that a profile follows is marked [followed]; a learning source (R7)
     * is not, and its reading is not the last refresh the base says it recorded.
     */
    fun recordRefresh(
        tracker: String,
        project: String,
        items: List<RecordedItem>,
        day: String,
        at: String,
        parentsRead: Boolean = true,
        mentions: MentionRules? = null,
        followed: Boolean = true,
    ): RecordCounts = database.transactionWithResult {
        val q = database.learningQueries
        val read = "$DESCRIPTIONS_READ $tracker $project"
        val again = mentions != null && q.meta(read).executeAsOneOrNull() != mentions.signature
        if (q.meta(SINCE).executeAsOneOrNull() == null) q.saveMeta(SINCE, day)
        if (followed) {
            q.saveMeta(LAST, day)
            q.saveMeta("$FOLLOWED $tracker $project", day)
        }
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
            val undone = if (item.notDelivered) 1L else 0L
            if (known == null) {
                q.insertItem(
                    tracker, project, item.number, item.title, item.description, item.state.name, labels, assignees, item.weight?.toLong(),
                    item.author, item.release, item.parent, item.createdAt, item.closedAt, item.dueDate, item.workflowState, blocked, blockers, undone, day, at,
                )
            } else if (known != item) {
                q.updateItem(
                    item.title, item.description, item.state.name, labels, assignees, item.weight?.toLong(), item.author, item.release, item.parent,
                    item.createdAt, item.closedAt, item.dueDate, item.workflowState, blocked, blockers, undone, tracker, project, item.number,
                )
            }
            if (mentions != null && (again || known == null || known.description != item.description)) {
                describe(tracker, project, item, mentions, if (again || known == null) dayOf(item.createdAt, day) else day)
            }
        }
        if (again) q.saveMeta(read, mentions!!.signature)
        // The variables of one statement are bounded: the work items the refresh listed are marked by groups.
        items.map { it.number }.chunked(500).forEach { q.markSeen(at, tracker, project, it) }
        RecordCounts(items.size, items.count { it.number !in before }, events)
    }

    /** Replaces the mentions of the description of [item] by those [rules] read in it now; one already kept keeps its day, a new one bears [day]. */
    private fun describe(tracker: String, project: String, item: RecordedItem, rules: MentionRules, day: String) {
        val q = database.learningQueries
        val held = q.descriptionMentionsOfItem(tracker, project, item.number) { kept, kind, targetProject, target, sentence ->
            kept to Mention(MentionKind.valueOf(kind), targetProject, target, sentence)
        }.executeAsList()
        val now = rules.read(item.number, item.description)
        if (held.map { it.second } == now) return
        val days = held.associate { (kept, mention) -> Triple(mention.kind, mention.project, mention.number) to kept }
        q.deleteDescriptionMentionsOfItem(tracker, project, item.number)
        for (mention in now) {
            q.insertMention(tracker, project, item.number, DESCRIPTION, days[Triple(mention.kind, mention.project, mention.number)] ?: day, mention.kind.name, mention.project, mention.number, mention.sentence)
        }
    }

    /**
     * Records the comments that a refresh of [day] read among the last notes of the work items of a project, in one
     * transaction (machine-learning R39): for each work item the base holds, what [afterRefresh] gives, with the
     * mentions [mentions] reads in each comment (R40), dated the day of the comment. When the rule no longer reads
     * as it did, the mentions of every comment of the project are read again. The work items whose comments changed.
     */
    fun recordComments(tracker: String, project: String, recent: Map<Long, RecentComments>, day: String, mentions: MentionRules? = null): Int = database.transactionWithResult {
        val q = database.learningQueries
        val known = q.numbersOfProject(tracker, project).executeAsList().toSet()
        val held = comments(tracker, project)
        val read = "$COMMENTS_READ $tracker $project"
        val again = mentions != null && q.meta(read).executeAsOneOrNull() != mentions.signature
        var changed = 0
        for (number in (held.keys + recent.keys).sorted()) {
            if (number !in known) continue
            val before = held[number].orEmpty()
            val now = recent[number]?.let { afterRefresh(before, it) } ?: before
            if (now != before) changed++
            if (now != before || again) replaceComments(tracker, project, number, now, day, mentions)
        }
        if (again) q.saveMeta(read, mentions!!.signature)
        if (changed > 0 || again) changed()
        changed
    }

    /**
     * Records the comments of a work item that were [read] with its history, in one transaction (machine-learning
     * R39, R57): what [afterHistory] gives, with their mentions. Whether the comments of the work item changed; false, and
     * nothing recorded, for a work item the base does not hold: it was emptied or replaced while the tracker was read (R8).
     */
    fun recordOlderComments(tracker: String, project: String, number: Long, read: List<HumanComment>, day: String, mentions: MentionRules? = null): Boolean = database.transactionWithResult {
        val q = database.learningQueries
        if (q.seenAt(tracker, project, number).executeAsOneOrNull() == null) return@transactionWithResult false
        val before = q.commentsOfItem(tracker, project, number, ::RecordedComment).executeAsList()
        val now = afterHistory(before, read)
        if (now == before) return@transactionWithResult false
        replaceComments(tracker, project, number, now, day, mentions)
        changed()
        true
    }

    private fun replaceComments(tracker: String, project: String, number: Long, comments: List<RecordedComment>, day: String, mentions: MentionRules?) {
        val q = database.learningQueries
        q.deleteCommentsOfItem(tracker, project, number)
        q.deleteCommentMentionsOfItem(tracker, project, number)
        for (comment in comments) {
            q.insertComment(tracker, project, number, comment.at, comment.body)
            for (mention in mentions?.read?.invoke(number, comment.body).orEmpty()) {
                q.insertMention(tracker, project, number, comment.at, dayOf(comment.at, day), mention.kind.name, mention.project, mention.number, mention.sentence)
            }
        }
    }

    /**
     * Takes the comments of a project out of the base, with the mentions they made (machine-learning R39): what a
     * profile that no longer reads the comments leaves. The comments deleted.
     */
    fun removeComments(tracker: String, project: String): Long = database.transactionWithResult {
        val q = database.learningQueries
        val held = q.countCommentsOfProject(tracker, project).executeAsOne()
        if (held > 0) {
            q.deleteCommentsOfProject(tracker, project)
            q.deleteCommentMentionsOfProject(tracker, project)
            q.deleteMeta("$COMMENTS_READ $tracker $project")
            // What was learned from the texts holds traces of the comments (R60).
            q.deleteTextsOfProject(tracker, project)
            changed()
        }
        held
    }

    /** The comments the base holds for the work items of these [numbers], by work item (machine-learning R39, R60). */
    fun comments(tracker: String, project: String, numbers: List<Long>): Map<Long, List<RecordedComment>> = database.transactionWithResult {
        numbers.associateWith { database.learningQueries.commentsOfItem(tracker, project, it, ::RecordedComment).executeAsList() }
    }

    /** The comments the base holds for a project, by work item, each list in the order of the comments (machine-learning R39). */
    fun comments(tracker: String, project: String): Map<Long, List<RecordedComment>> =
        database.learningQueries.commentsOfProject(tracker, project) { number, at, body -> number to RecordedComment(at, body) }.executeAsList().groupBy({ it.first }, { it.second })

    /** The mentions the base holds for a project, by work item then in the order they were recorded (machine-learning R40). */
    fun mentions(tracker: String, project: String): List<RecordedMention> =
        database.learningQueries.mentionsOfProject(tracker, project) { number, origin, day, kind, targetProject, target, sentence ->
            RecordedMention(number, origin, day, Mention(MentionKind.valueOf(kind), targetProject, target, sentence))
        }.executeAsList()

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

    /** Runs [work], several writes, in one transaction: each alone waits for the disk. */
    fun together(work: () -> Unit) = database.transaction { work() }

    /** The work item no longer waits for its history, which the tracker no longer has: its events stay as they are. */
    fun skipHistory(tracker: String, project: String, number: Long, day: String) = database.transaction {
        database.learningQueries.markRead(day, tracker, project, number)
        changed()
    }

    /** The work items the base holds for a project, by number (machine-learning R5). */
    fun items(tracker: String, project: String): List<RecordedItem> =
        database.learningQueries.itemsOfProject(tracker, project) { number, title, description, state, labels, assignees, weight, author, release, parent, createdAt, closedAt, dueDate, workflowState, blocked, blockers, notDelivered ->
            RecordedItem(
                number, title, description, WorkItemState.valueOf(state), Json.decodeFromString(TEXTS, labels), Json.decodeFromString(TEXTS, assignees),
                weight?.toInt(), author, release, parent, createdAt, closedAt, dueDate, workflowState, blocked != 0L, Json.decodeFromString(TEXTS, blockers), notDelivered != 0L,
            )
        }.executeAsList()

    /** The work items of a project as the forecasts read them, without those that left the tracker nor, unless [refused], those closed without being done (machine-learning R20, R64). */
    fun flow(tracker: String, project: String, refused: Boolean = false): List<FlowItem> =
        database.learningQueries.flowOfProject(tracker, project, if (refused) 1 else 0) { number, state, closedAt, workflowState, release, createdAt ->
            FlowItem(number, WorkItemState.valueOf(state) == WorkItemState.OPEN, closedAt, workflowState, release = release, createdAt = createdAt)
        }.executeAsList()

    /** The events of a project of these [kinds], in the order they were recorded (machine-learning R5). */
    fun events(tracker: String, project: String, kinds: Collection<EventKind> = EventKind.entries): List<RecordedEvent> =
        database.learningQueries.eventsOfProject(tracker, project, kinds.map { it.name }) { number, day, kind, value, fromTracker ->
            RecordedEvent(number, day, EventKind.valueOf(kind), value, fromTracker != 0L)
        }.executeAsList()

    /** Takes a project out of the base, with its events (machine-learning R8); the number of work items it held. */
    fun removeProject(tracker: String, project: String): Int = database.transactionWithResult {
        val held = database.learningQueries.itemsOfProject(tracker, project).executeAsList().size
        database.learningQueries.deleteEventsOfProject(tracker, project)
        database.learningQueries.deleteForecastsOfProject(tracker, project)
        database.learningQueries.deletePredictionsOfProject(tracker, project)
        database.learningQueries.deleteTrainingsOfProject(tracker, project)
        database.learningQueries.deleteTextsOfProject(tracker, project)
        database.learningQueries.deleteCommentsOfProject(tracker, project)
        database.learningQueries.deleteMentionsOfProject(tracker, project)
        database.learningQueries.deleteMeta("$DESCRIPTIONS_READ $tracker $project")
        database.learningQueries.deleteMeta("$COMMENTS_READ $tracker $project")
        database.learningQueries.deleteMeta("$FOLLOWED $tracker $project")
        database.learningQueries.deleteMeta("$ALONE $tracker $project")
        database.learningQueries.deleteMeta("$APART $tracker $project")
        database.learningQueries.deleteMeta("$METHOD $tracker $project")
        database.learningQueries.deleteItemsOfProject(tracker, project)
        if (held > 0) {
            // What was measured with the project names it, and it is new if it comes back (R67, R68).
            val seen = database.learningQueries.metaKeys("$SEEN ").executeAsList().filter { it.endsWith(" $tracker $project") || it.startsWith("$SEEN $tracker $project ") }
            for (key in seen + database.learningQueries.metaKeys("$MEASURE ").executeAsList()) database.learningQueries.deleteMeta(key)
            changed()
        }
        held
    }

    /**
     * The learning sources that the profile of the project [owner] had read into the base, with the day of the last
     * reading of each (machine-learning R7), by path.
     */
    fun sources(tracker: String, owner: String): Map<String, String> {
        val prefix = "$SOURCE $tracker $owner "
        return database.learningQueries.metaKeys(prefix).executeAsList().associate { key -> key.removePrefix(prefix) to database.learningQueries.meta(key).executeAsOne() }
    }

    /** Notes that the learning [source] of the profile of [owner] was read on [day] (machine-learning R7). */
    fun markSource(tracker: String, owner: String, source: String, day: String) = database.learningQueries.saveMeta("$SOURCE $tracker $owner $source", day)

    /**
     * Forgets that [source] was a learning source of the profile of [owner], and takes the project out of the base
     * (machine-learning R7, R8) unless a profile follows it or another one lists it as a source. The work items
     * that left.
     */
    fun removeSource(tracker: String, owner: String, source: String): Int = database.transactionWithResult {
        val q = database.learningQueries
        q.deleteMeta("$SOURCE $tracker $owner $source")
        val followed = q.meta("$FOLLOWED $tracker $source").executeAsOneOrNull() != null
        val listed = q.metaKeys("$SOURCE $tracker ").executeAsList().any { it.endsWith(" $source") }
        if (followed || listed) 0 else removeProject(tracker, source)
    }

    /** The last measure of what each project brings to [project] (machine-learning R68), as it was given to [saveMeasure]; `null` before the first one. */
    fun measure(tracker: String, project: String): String? = database.learningQueries.meta("$MEASURE $tracker $project").executeAsOneOrNull()

    /** Keeps the [measure] of what each project brings to [project], in place of the one before (machine-learning R68). */
    fun saveMeasure(tracker: String, project: String, measure: String) = database.transaction {
        database.learningQueries.saveMeta("$MEASURE $tracker $project", measure)
        changed()
    }

    /** The day since when [project], a tracker of a product, learns from its own past alone (product R39); `null` when it learns from the others. */
    fun aloneSince(tracker: String, project: String): String? = database.learningQueries.meta("$ALONE $tracker $project").executeAsOneOrNull()

    /** Notes on [day] whether [project] learns [alone] (product R39): the first day of a time that lasts is kept. */
    fun learnsAlone(tracker: String, project: String, alone: Boolean, day: String) = database.transaction {
        if (alone == (aloneSince(tracker, project) != null)) return@transaction
        if (alone) database.learningQueries.saveMeta("$ALONE $tracker $project", day) else database.learningQueries.deleteMeta("$ALONE $tracker $project")
        changed()
    }

    /** Whether the releases of [project] were not among the uses of its tracker when a profile last listed it (product R37): they teach nothing, also once it is taken out. */
    fun isApart(tracker: String, project: String): Boolean = database.learningQueries.meta("$APART $tracker $project").executeAsOneOrNull() != null

    /** Notes whether the releases of [project] are [apart] (product R37), as the profile that lists it says. */
    fun keepApart(tracker: String, project: String, apart: Boolean) = database.transaction {
        if (apart == isApart(tracker, project)) return@transaction
        if (apart) database.learningQueries.saveMeta("$APART $tracker $project", "") else database.learningQueries.deleteMeta("$APART $tracker $project")
        changed()
    }

    /** The projects that the base held when the profile of the project [owner] last saved its selection (machine-learning R67), empty before the first time. */
    fun seen(tracker: String, owner: String): Set<BaseProject> {
        val prefix = "$SEEN $tracker $owner "
        return database.learningQueries.metaKeys(prefix).executeAsList().map { it.removePrefix(prefix) }.mapTo(mutableSetOf()) { BaseProject(it.substringBefore(' '), it.substringAfter(' ')) }
    }

    /** Notes on [day] that the profile of the project [owner] saved its selection among the projects that the base holds (machine-learning R67). */
    fun markSeen(tracker: String, owner: String, day: String) = database.transaction {
        for (one in projects()) database.learningQueries.saveMeta("$SEEN $tracker $owner ${one.tracker} ${one.project}", day)
        changed()
    }

    /**
     * Records the forecasts of the releases of a project on a day, in one transaction (machine-learning R19): the
     * forecast of a release replaces the one the base held for the same day. The base keeps since when they are counted as they
     * are now (R50), which starts again once with the [historyRead] whole: the dates counted before were counted on less.
     */
    fun recordForecasts(tracker: String, project: String, forecasts: List<RecordedForecast>, historyRead: Boolean = false) = database.transaction {
        for (f in forecasts) database.learningQueries.saveForecast(tracker, project, f.release, f.day, f.p50, f.p85, f.p95, f.scope.toLong(), f.done.toLong(), f.dueDate, f.correctedP50, f.correctedP85)
        if (forecasts.isEmpty()) return@transaction
        val kept = database.learningQueries.meta("$METHOD $tracker $project").executeAsOneOrNull()?.split(' ').orEmpty()
        if (kept.firstOrNull() != "$FORECAST_METHOD" || historyRead && READ !in kept) {
            database.learningQueries.saveMeta("$METHOD $tracker $project", "$FORECAST_METHOD ${forecasts.first().day}" + if (historyRead) " $READ" else "")
        }
        changed()
    }

    /**
     * What the base holds of a project over time, for what moved (machine-learning R50), from its first forecast on: only the work items
     * that something happened to since. `null` without a forecast, or before the first one whose dates are counted as they are now.
     */
    fun timeline(tracker: String, project: String): Timeline? = database.transactionWithResult {
        val since = database.learningQueries.meta("$METHOD $tracker $project").executeAsOneOrNull()?.split(' ')?.takeIf { it.first() == "$FORECAST_METHOD" }?.get(1)
        val forecasts = forecasts(tracker, project)
        val first = forecasts.minOfOrNull { it.day }
        if (since == null || first == null) return@transactionWithResult null
        val events = events(tracker, project, MOVED_KINDS).filter { it.day > first }
        val moved = events.map { it.number }.toSet()
        val done = flow(tracker, project).map { it.id }.toSet()
        val items = flow(tracker, project, refused = true).filter { it.id in moved || it.createdAt.orEmpty().take(10) > first }
        Timeline(forecasts, since, items, events, items.map { it.id }.toSet() - done, database.learningQueries.blockedOfProject(tracker, project).executeAsList().toSet())
    }

    /** The forecasts recorded for a project, by release then by day. */
    fun forecasts(tracker: String, project: String): List<RecordedForecast> =
        database.learningQueries.forecastsOfProject(tracker, project) { release, day, p50, p85, p95, scope, done, dueDate, correctedP50, correctedP85 ->
            RecordedForecast(release, day, p50, p85, p95, scope.toInt(), done.toInt(), dueDate, correctedP50, correctedP85)
        }.executeAsList()

    /** Records what a page [said] of a [subject] on a [day] by a learned [use], as JSON, unless the base holds what it said first that day (machine-learning R19). */
    fun recordPrediction(tracker: String, project: String, use: String, subject: String, day: String, said: String) = database.transaction {
        database.learningQueries.insertPrediction(tracker, project, use, subject, day, said)
        if (database.learningQueries.changes().executeAsOne() > 0) changed()
    }

    /** What the pages said by a [use] for a project, by day (machine-learning R19). */
    fun predictions(tracker: String, project: String, use: String): List<Prediction> = database.learningQueries.predictionsOfUse(tracker, project, use, ::Prediction).executeAsList()

    /** Notes on the day [on] what happened to what the pages said by a [use] (machine-learning R19): [settled] holds each prediction with its outcome. */
    fun settle(tracker: String, project: String, use: String, settled: List<Prediction>, on: String) = database.transaction {
        for (one in settled) database.learningQueries.settlePrediction(one.outcome, on, tracker, project, use, one.subject, one.day)
        if (settled.isNotEmpty()) changed()
    }

    /**
     * Records a [training] of a [use] for a project (machine-learning R62). The base keeps the last one that ended on each of the
     * [TRAINING_DAYS] most recent days, and the last one that failed until another ends.
     */
    fun recordTraining(tracker: String, project: String, use: String, training: TrainingRun) = database.transaction {
        val days = mutableSetOf(training.at.take(10))
        for (one in trainings(tracker, project, use)) {
            val goes = if (training.failure != null) one.failure != null else one.failure != null || !days.add(one.at.take(10)) || days.size > TRAINING_DAYS
            if (goes) database.learningQueries.deleteTraining(tracker, project, use, one.at)
        }
        database.learningQueries.insertTraining(tracker, project, use, training.at, training.took, training.cause, training.seed, training.report, training.failure)
        changed()
    }

    /** The trainings of a [use] for a project that the base keeps, the last first (machine-learning R62). */
    fun trainings(tracker: String, project: String, use: String): List<TrainingRun> = database.learningQueries.trainingsOfUse(tracker, project, use, ::TrainingRun).executeAsList()

    /** Keeps what a training made of the texts of a project, in place of the one before (machine-learning R60). No copy is owed to it: none holds it. */
    fun saveTexts(tracker: String, project: String, texts: KeptTexts) {
        val words = ByteBuffer.allocate(texts.vectors.seeds.size * Long.SIZE_BYTES).also { it.asLongBuffer().put(texts.vectors.seeds) }.array()
        database.learningQueries.saveTexts(tracker, project, texts.day, words, texts.vectors.vectors, texts.vectors.start.toDouble(), texts.trials)
    }

    /** What the last training made of the texts of a project (machine-learning R60), `null` before the first one. */
    fun texts(tracker: String, project: String): KeptTexts? = database.learningQueries.textsOfProject(tracker, project) { day, words, vectors, start, trials ->
        KeptTexts(day, AdjustedVectors(LongArray(words.size / Long.SIZE_BYTES).also { ByteBuffer.wrap(words).asLongBuffer().get(it) }, vectors, start.toFloat()), trials)
    }.executeAsOneOrNull()

    /** What the base holds, for the learning page (machine-learning R35). */
    fun counts(): BaseCounts {
        val q = database.learningQueries
        return BaseCounts(
            q.projects().executeAsList().size, q.countItems().executeAsOne(), q.countClosedItems().executeAsOne(), q.countEvents().executeAsOne(),
            q.meta(SINCE).executeAsOneOrNull(), q.countWaiting().executeAsOne(), q.countComments().executeAsOne(), q.countMentions().executeAsOne(),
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
            database.learningQueries.deleteAllPredictions()
            database.learningQueries.deleteAllTrainings()
            database.learningQueries.deleteAllTexts()
            database.learningQueries.deleteAllComments()
            database.learningQueries.deleteAllMentions()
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
            q.meta(SINCE).executeAsOneOrNull(), q.meta(LAST).executeAsOneOrNull(), q.countComments().executeAsOne(), q.countPredictions().executeAsOne(),
        )
    }

    /**
     * Writes the base as it is now into the file [into], which must not exist, without stopping its readers
     * (machine-learning R42): SQLite's `VACUUM INTO`, which keeps the version of the format. The caller lets no
     * write run meanwhile, so that what the snapshot says it holds is what the file holds. What was learned from the
     * texts is not in it (R60): it is learned again. A snapshot that fails leaves no file.
     */
    fun snapshot(into: Path): BaseSnapshot {
        val taken = BaseSnapshot(into, content(), revision())
        try {
            driver.execute(null, "VACUUM INTO ?", 1) { bindString(0, into.toString()) }
            storeDriver(into, key).use { copy ->
                if (copy.long("SELECT count(*) FROM learning_texts") > 0) {
                    copy.execute(null, "DELETE FROM learning_texts", 0)
                    copy.execute(null, "VACUUM", 0)
                }
            }
        } catch (e: Exception) {
            // What a full disk left of the snapshot is no copy.
            SavedBase.deleteStore(into)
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
        /** The most recent days that keep their training (machine-learning R62). */
        private const val TRAINING_DAYS = 730

        /** The day the record began, kept in the base itself. */
        private const val SINCE = "recordSince"

        /** The day of the last refresh recorded. */
        private const val LAST = "recordedOn"

        /** The count of the writes of the base, and its value at the last copy kept. */
        private const val REVISION = "revision"
        private const val COPIED = "copiedRevision"

        /** What the mentions of the descriptions, and of the comments, of a project were last read with: the key ends with the tracker and the project. */
        private const val DESCRIPTIONS_READ = "descriptionMentions"
        private const val COMMENTS_READ = "commentMentions"

        // The day of the last refresh of a project that a profile follows, by tracker and project.
        private const val FOLLOWED = "followed"

        // The day a learning source was last read, by tracker, project of the profile that lists it, and source.
        private const val SOURCE = "source"

        // The last measure of what each project brings (machine-learning R68), by tracker and project that learns.
        private const val MEASURE = "contributions"

        // The day since when a tracker of a product learns from its own past alone (product R39), by tracker and project.
        private const val ALONE = "aloneSince"

        // That the releases of a tracker teach nothing, as they are not among its uses (product R37), by tracker and project.
        private const val APART = "releasesApart"

        // The way the dates of the forecasts are counted, the day since when, and [READ] once the history is whole (machine-learning R50), by tracker and project.
        private const val METHOD = "forecastMethod"
        private const val READ = "read"

        // The day a selection was last saved while the base held a project, by tracker and project of the profile, then tracker and project (machine-learning R67).
        private const val SEEN = "selectionSeen"

        /**
         * Opens [file], creating it or upgrading its schema in one transaction, or refuses it without writing: a
         * base of a newer HERMES ([NewerStoreException]), a file that is no learning base (the rules of
         * [LocalStore.open], storage R1 to R4), or a base that fails the check of SQLite (machine-learning R43). With
         * a [key], 32 bytes, the file is encrypted with it, and only so (encryption R7).
         *
         * The base of the installation is opened on the day [keeps]: a copy of what an older version held is kept before its
         * upgrade (R41), and a base that is sound but cannot be copied or upgraded is left as it is ([NotUpgradedException]).
         */
        fun open(file: Path, key: ByteArray? = null, keeps: LocalDate? = null): LearningStore {
            val driver = storeDriver(file, key)
            try {
                val database = LearningDatabase(driver)
                val schema = LearningDatabase.Schema
                val held = driver.long("PRAGMA user_version")
                val copy = if (keeps != null && held in 1 until schema.version) {
                    // Damaged, it is set aside (R43): it is not one that waits for room on the disk.
                    driver.check(file)
                    UpgradeCopies.keep(file, held, key, keeps)
                } else {
                    null
                }
                fun upgraded() = database.transaction {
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
                try {
                    upgraded()
                } catch (e: Exception) {
                    if (copy == null) throw e
                    throw NotUpgradedException("The learning base $file was not upgraded: ${e.message ?: e::class.java.simpleName}. Nothing was changed in it, and the copy $copy holds the same.")
                }
                driver.check(file)
                if (copy != null) UpgradeCopies.prune(file, copy)
                return LearningStore(driver, database, key)
            } catch (e: Throwable) {
                driver.close()
                throw e
            }
        }

        /** The copy that this HERMES can go back to when a newer one upgraded the base [file] (machine-learning R41); `null` when none did, or no copy is left. */
        fun copyBefore(file: Path, key: ByteArray? = null): Path? = UpgradeCopies.before(file, LearningDatabase.Schema.version, key)

        /** SQLite's own check of the [file], which reads it once: a quarter of a second for 100,000 work items. */
        private fun JdbcSqliteDriver.check(file: Path) {
            val check = text("PRAGMA quick_check(1)")
            if (check != "ok") throw StoreOpenException("The learning base $file fails the check of SQLite: $check")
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
