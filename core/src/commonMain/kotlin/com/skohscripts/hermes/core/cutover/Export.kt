package com.skohscripts.hermes.core.cutover

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.Held
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.releasenotes.NoteSection
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.time.Instant

/**
 * The export of the reference (cutover-import R1), in this repository's names. Every key is required, and a key
 * the format does not have is refused, so that nothing rides along. Times are ISO 8601, days `YYYY-MM-DD`.
 */
@Serializable
data class Export(
    val format: Int,
    val exportedAt: String,
    val project: String,
    val links: List<ExportedLink>,
    val workbookImportedAt: String?,
    val releaseNotes: List<ExportedNote>,
    val entryDays: List<ExportedDays>,
    val stateDurations: List<ExportedDuration>,
    val descriptionBackups: ExportedBackups,
    val history: List<ExportedEntry>,
    val toDo: ExportedToDo,
    val share: ExportedShare,
    val snapshots: List<ExportedSnapshot>,
    /** Profile key, as a dotted path, to the value the reference's settings give it. */
    val settings: JsonObject,
)

/** A link as the reference kept it; [workItems] is the text as typed (cutover-import R7). */
@Serializable
data class ExportedLink(
    val request: Long,
    val workItems: String,
    val parent: Long?,
    val subject: String,
    val status: String,
    val batch: String,
    val version: String?,
    val closedAt: String?,
    val updatedAt: String?,
    val followed: Map<String, String>,
    val followedBefore: Map<String, String>,
    val error: String?,
    val syncedAt: String?,
    val reviews: Map<String, Review>,
    val arbitration: Int?,
)

@Serializable
data class ExportedNote(
    val parents: List<Long>,
    val title: String,
    val intro: String,
    val sections: List<NoteSection>,
    val components: List<Map<String, String>>,
    val extra: String,
    val createdAt: String,
    val updatedAt: String,
)

/** What the reference held of a work item, and the days it entered it (cutover-import R9). */
@Serializable
data class ExportedDays(
    val item: Long,
    val release: String?,
    val releaseSince: String?,
    val state: String?,
    val stateSince: String?,
    val blocked: Boolean,
    val blockedSince: String?,
)

@Serializable
data class ExportedDuration(val state: String, val days: Int, val recordedOn: String)

@Serializable
data class ExportedBackup(val item: Long, val description: String, val savedAt: String)

@Serializable
data class ExportedBackups(val workItems: List<ExportedBackup>, val requests: List<ExportedBackup>)

/** An entry of the reference's history; [outcome] is `ok`, `info` or `error`, [run] what its run's entries share. */
@Serializable
data class ExportedEntry(val at: String, val run: String?, val outcome: String, val request: Long?, val text: String)

@Serializable
data class ExportedToDo(val queueLimit: Int, val initiatives: List<Initiative>, val otherWeight: Int)

@Serializable
data class ExportedShare(val token: String, val base: String)

@Serializable
data class ReleaseCount(val open: Int, val closed: Int)

@Serializable
data class ExportedSnapshot(val day: String, val releases: Map<String, ReleaseCount>)

/** Why an export is refused: the path of the first key at fault, then what is wrong with it (cutover-import R2). */
class ExportException(message: String) : Exception(message)

/** The outcomes an entry of the history may have. */
val EXPORT_OUTCOMES = setOf("ok", "info", "error")

/** Reads an export (cutover-import R1, R2). No value of the file is ever part of the error: the file is private. */
fun parseExport(text: String): Export {
    val root = try {
        Json.parseToJsonElement(text)
    } catch (e: SerializationException) {
        throw ExportException("$: not JSON")
    }
    if (root !is JsonObject) throw ExportException("$: a JSON object is expected")
    if ((root["format"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull != 1) throw ExportException("$.format: 1 is expected")
    val export = try {
        Json.decodeFromString(Export.serializer(), text)
    } catch (e: SerializationException) {
        throw ExportException(fault(e.message.orEmpty()))
    }
    fun time(path: String, value: String?) {
        if (value != null && runCatching { Instant.parse(value) }.isFailure) throw ExportException("$path: a time in ISO 8601 is expected")
    }
    fun day(path: String, value: String) {
        if (!isDay(value)) throw ExportException("$path: a day YYYY-MM-DD is expected")
    }
    time("$.exportedAt", export.exportedAt)
    val requests = mutableSetOf<Long>()
    export.links.forEachIndexed { i, link ->
        if (!requests.add(link.request)) throw ExportException("$.links[$i].request: given twice")
        time("$.links[$i].syncedAt", link.syncedAt)
    }
    time("$.workbookImportedAt", export.workbookImportedAt)
    export.releaseNotes.forEachIndexed { i, note ->
        time("$.releaseNotes[$i].createdAt", note.createdAt)
        time("$.releaseNotes[$i].updatedAt", note.updatedAt)
    }
    export.stateDurations.forEachIndexed { i, sample -> day("$.stateDurations[$i].recordedOn", sample.recordedOn) }
    export.descriptionBackups.workItems.forEachIndexed { i, backup -> time("$.descriptionBackups.workItems[$i].savedAt", backup.savedAt) }
    export.history.forEachIndexed { i, entry ->
        time("$.history[$i].at", entry.at)
        if (entry.outcome !in EXPORT_OUTCOMES) throw ExportException("$.history[$i].outcome: ok, info or error is expected")
    }
    export.snapshots.forEachIndexed { i, snapshot -> day("$.snapshots[$i].day", snapshot.day) }
    return export
}

/** The path and the kind of what the decoder refused, without the piece of the file that its message quotes. */
private fun fault(message: String): String {
    val path = Regex("at path: (\\S+)").find(message)?.groupValues?.get(1) ?: "$"
    Regex("Fields? \\[?'?([^'\\], ]+)").find(message)?.let { return "$path.${it.groupValues[1]}: required, and missing" }
    Regex("unknown key '([^']+)'").find(message)?.let { return "${path.removeSuffix(".${it.groupValues[1]}")}.${it.groupValues[1]}: not a key of the format" }
    return "$path: a value of another type than the format gives"
}

private fun isDay(text: String): Boolean = text.length == 10 && runCatching { LocalDate.parse(text) }.isSuccess

/**
 * The entry days the import gives to the cached work items (cutover-import R9): [days] by number, for the items
 * that take at least one; [taken] and [notTaken] count the exported days, [unknown] the exported items that
 * [cached] does not hold.
 */
data class EntryDayPlan(val days: Map<Long, EntryDays>, val taken: Int, val notTaken: Int, val unknown: Int)

/**
 * An exported day is taken when it is a calendar day, not after [today], and describes what the cache shows now by
 * [held]: the same release, the same workflow state, without case, or the blocking. The day the cache has stays
 * otherwise (cutover-import R9).
 */
fun entryDayPlan(exported: List<ExportedDays>, cached: List<WorkItem>, held: (WorkItem) -> Held, today: String): EntryDayPlan {
    val byNumber = cached.associateBy { it.number }
    val days = mutableMapOf<Long, EntryDays>()
    var taken = 0
    var notTaken = 0
    var unknown = 0
    for (entry in exported) {
        val item = byNumber[entry.item]
        if (item == null) {
            unknown++
            continue
        }
        val now = held(item)
        fun pick(day: String?, same: Boolean): String? = when {
            day == null -> null
            same && isDay(day) && day <= today -> day.also { taken++ }
            else -> null.also { notTaken++ }
        }
        val release = pick(entry.releaseSince, now.release != null && entry.release == now.release)
        val state = pick(entry.stateSince, now.workflowState != null && entry.state.equals(now.workflowState, ignoreCase = true))
        val blocked = pick(entry.blockedSince, now.blocked && entry.blocked)
        if (release != null || state != null || blocked != null) {
            days[item.number] = EntryDays(release ?: item.releaseSince, state ?: item.stateSince, blocked ?: item.blockedSince)
        }
    }
    return EntryDayPlan(days, taken, notTaken, unknown)
}
