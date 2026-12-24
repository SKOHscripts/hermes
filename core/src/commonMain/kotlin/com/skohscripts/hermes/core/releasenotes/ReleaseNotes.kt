package com.skohscripts.hermes.core.releasenotes

import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import kotlinx.serialization.Serializable

/** One section of a release note (release-notes R3): the work item [item] it came from, and what the owner edits. */
@Serializable
data class NoteSection(val item: Long, val heading: String, val body: String, val order: Int, val included: Boolean = true)

/**
 * A release note draft (release-notes R6): [id] and the two times, in milliseconds, are the store's; a component
 * of the header table has one text per field of [COMPONENT_FIELDS].
 */
@Serializable
data class ReleaseNote(
    val parents: List<Long>,
    val title: String,
    val sections: List<NoteSection>,
    val intro: String = "",
    val extra: String = "",
    val components: List<Map<String, String>> = emptyList(),
    val id: Long = 0,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

/**
 * What the PDF of a draft would lack (release-notes R15): the sections it has [included], and those of them
 * [withoutText], which it prints as having no content.
 */
data class DraftState(val included: Int, val withoutText: Int) {
    val ready: Boolean get() = included > 0 && withoutText == 0
}

/** The state of [note] as last saved (release-notes R15): a section left out counts for nothing. */
fun draftState(note: ReleaseNote): DraftState = DraftState(note.sections.count { it.included }, note.sections.count { it.included && it.body.isBlank() })

/** The fields of a component of the header table, in the order of its rows (release-notes R8). */
val COMPONENT_FIELDS = listOf("software", "url", "version", "type", "format", "releaseNoteUrl", "date")

/** The parent numbers typed in [values] (release-notes R1): whole numbers from 1, a "#" before them allowed, each once, in order. */
fun parentNumbers(values: List<String>): List<Long> =
    values.mapNotNull { it.trim().removePrefix("#").toLongOrNull() }.filter { it > 0 }.distinct()

/**
 * A parent work item and its children for a release note (release-notes R2): the [family] of the tracker when it
 * has children, else the [related] work items, read one by one with [item], without comments. Each read answers
 * `null` when it failed; an unreadable related item is skipped. Inline, so that a read may suspend.
 */
inline fun releaseParent(number: Long, family: (Long) -> WorkItemFamily?, item: (Long) -> WorkItem?, related: (Long) -> List<Long>?): WorkItemFamily {
    val read = family(number)
    if (read != null && read.children.isNotEmpty()) return read
    var parent = FamilyItem(number, read?.parent?.title.orEmpty(), read?.parent?.description.orEmpty())
    if (parent.title.isEmpty()) item(number)?.let { parent = FamilyItem(number, it.title, it.description) }
    return WorkItemFamily(parent, related(number).orEmpty().mapNotNull { item(it) }.map { FamilyItem(it.number, it.title, it.description, it.state) })
}

/** The text a section starts with (release-notes R3): the description, then the comments under [commentsHeading]. */
private fun body(item: FamilyItem, commentsHeading: String): String {
    val comments = item.comments.map { comment ->
        val day = comment.createdAt.take(10)
        val author = comment.author.ifEmpty { "?" }
        "${if (day.isEmpty()) author else "$author — $day"} : ${comment.body.trim()}"
    }
    return (listOfNotNull(item.description.trim().ifEmpty { null }) + (if (comments.isEmpty()) emptyList() else listOf("## $commentsHeading") + comments)).joinToString("\n\n")
}

/**
 * The sections of a new draft (release-notes R3): each parent, then its children, a work item met twice kept once,
 * numbered from 0 in that order.
 */
fun draftSections(parents: List<WorkItemFamily>, commentsHeading: String): List<NoteSection> =
    parents.flatMap { listOf(it.parent) + it.children }.distinctBy { it.number }
        .mapIndexed { order, item -> NoteSection(item.number, "#${item.number} ${item.title}".trim(), body(item, commentsHeading), order) }

/** The title of a draft created without one (release-notes R4), [name] being how a release note is called. */
fun defaultTitle(parents: List<FamilyItem>, name: String): String = when {
    parents.size == 1 && parents[0].title.isNotEmpty() -> "$name — ${parents[0].title}"
    parents.isNotEmpty() -> "$name (${parents.joinToString { "#${it.number}" }})"
    else -> name
}

/**
 * The components of the header table from the parallel lists of a form (release-notes R8): one per position, each
 * value trimmed, a component with every field empty left out; a field that is none of [COMPONENT_FIELDS] is ignored.
 */
fun componentTable(fields: Map<String, List<String>>): List<Map<String, String>> =
    (0 until (COMPONENT_FIELDS.maxOfOrNull { fields[it]?.size ?: 0 } ?: 0))
        .map { index -> COMPONENT_FIELDS.associateWith { fields[it]?.getOrNull(index).orEmpty().trim() } }
        .filter { component -> component.values.any { it.isNotEmpty() } }

/**
 * The sections of a draft after a resync (release-notes R9): a known work item keeps its heading, body, flag and
 * order; a new one comes after the last kept order, in the order of [fresh]; a section whose work item is no longer
 * in [fresh] is dropped, unless [keepMissing].
 */
fun resyncMerge(sections: List<NoteSection>, fresh: List<NoteSection>, keepMissing: Boolean = false): List<NoteSection> {
    val known = sections.associateBy { it.item }
    val kept = if (keepMissing) sections else fresh.mapNotNull { known[it.item] }
    val next = (kept.maxOfOrNull { it.order } ?: -1) + 1
    return (kept + fresh.filter { it.item !in known }.mapIndexed { index, section -> section.copy(order = next + index) }).sortedBy { it.order }
}

/**
 * [note] with the parents [families] added (release-notes R16): each joins the parents once; a work item the draft
 * already has keeps its section, and a new one comes after the last order of the draft, in the order read.
 */
fun withParents(note: ReleaseNote, families: List<WorkItemFamily>, commentsHeading: String): ReleaseNote = note.copy(
    parents = (note.parents + families.map { it.parent.number }).distinct(),
    sections = resyncMerge(note.sections, draftSections(families, commentsHeading), keepMissing = true),
)

/** An upload reference of the tracker in the address of an image: `/uploads/<32 hexadecimal digits>/<file>`. */
private val UPLOAD = Regex("/uploads/[0-9a-f]{32}/[^\\s)\"'>\\]]+")

/**
 * The addresses to try for the image reference [url] of a release note (release-notes R14), in order: an upload of
 * the tracker through the API of [project] at [trackerUrl], then its own address when it is a web one; another web
 * address as it is; none for anything else, or for an upload without tracker address.
 */
fun imageSources(url: String, trackerUrl: String, project: String): List<String> {
    val reference = url.trim()
    val web = reference.startsWith("http://") || reference.startsWith("https://")
    val upload = UPLOAD.find(reference)?.value
    return when {
        upload != null && trackerUrl.isNotEmpty() && project.isNotEmpty() ->
            listOfNotNull("${trackerUrl.trimEnd('/')}/api/v4/projects/${percentEncoded(project)}$upload", reference.takeIf { web })
        web -> listOf(reference)
        else -> emptyList()
    }
}

/** [text] with every byte but the unreserved characters of a URL percent-encoded. */
private fun percentEncoded(text: String): String = text.encodeToByteArray().joinToString("") { byte ->
    val char = byte.toInt().toChar()
    if (byte >= 0 && (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~")) "$char" else "%" + (byte.toInt() and 0xff).toString(16).uppercase().padStart(2, '0')
}
