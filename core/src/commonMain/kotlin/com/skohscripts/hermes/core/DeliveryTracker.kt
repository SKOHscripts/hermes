package com.skohscripts.hermes.core

import com.skohscripts.hermes.core.guards.DescriptionProblem
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.descriptionProblems
import com.skohscripts.hermes.core.guards.refusalMessage
import com.skohscripts.hermes.core.guards.writeAllowed
import kotlinx.serialization.json.JsonObject
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlin.time.Instant

/**
 * A delivery tracker: the work items of one project, what the tracker supports, and the only writes HERMES sends
 * (providers R1, R4, R8 to R11). Every function throws [TrackerException]; one whose capability the tracker lacks
 * throws it before reading or writing anything (R9).
 */
interface DeliveryTracker {
    /** What the tracker supports beyond reading work items (R9). */
    val capabilities: Set<Capability>

    /** What its last answer that says so leaves of its limit of requests, `null` while none did (R48). */
    val allowance: Allowance?

    /** Every work item of the project, open and closed, sorted by number. */
    suspend fun workItems(): List<WorkItem>

    /** What reads them page after page (R59), `null` for a tracker whose list is read at once. */
    val pages: ItemPages? get() = null

    suspend fun workItem(number: Long): WorkItem

    suspend fun labels(): List<Label>

    suspend fun milestones(): List<Milestone>

    suspend fun members(): List<Member>

    suspend fun links(number: Long): List<Link>

    /** Sorted by date, ascending. */
    suspend fun labelEvents(number: Long): List<HistoryEvent>

    /** Sorted by date, ascending. */
    suspend fun milestoneEvents(number: Long): List<HistoryEvent>

    /**
     * The histories of several work items at once, with their [comments] when asked (providers R55). One that the answer does not give is read
     * alone, as is every one of a tracker that gives none this way.
     */
    suspend fun histories(numbers: List<Long>, comments: Boolean): Map<Long, ReadHistory> = emptyMap()

    /** Sends [change] in one write, a description guarded first (R10, R12, R13); answers the work item after it. */
    suspend fun update(number: Long, change: WorkItemChange): WorkItem

    suspend fun addLink(number: Long, target: Long, type: LinkType)

    /**
     * Links work item [number] to the work item [target] of another [project] of the same address (R11): the target blocks it when it [blocks],
     * else the two are related. The write goes to this project only.
     */
    suspend fun linkTo(number: Long, project: String, target: Long, blocks: Boolean)

    /** Removes the link only: both work items stay (R11, GRD-01). */
    suspend fun removeLink(number: Long, linkId: Long)

    /** Creates a milestone from the title of [milestone] and those of its other parts that are not empty (R25). */
    suspend fun createMilestone(milestone: MilestoneChange): Milestone

    /** Sends [change] to milestone [id] in one write (R25); answers the milestone after it. */
    suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone

    /** Creates the label [name] of the project, in [color], `#rrggbb` (R27). */
    suspend fun createLabel(name: String, color: String): Label

    /** Renames the label [name] to [newName] (R27): the work items that bear it follow, in the tracker. */
    suspend fun renameLabel(name: String, newName: String)

    /** Deletes the label [name] (R27): the work items that bore it stay, without it. */
    suspend fun deleteLabel(name: String)

    /** The comments of work item [number], in the tracker's order (R26). */
    suspend fun comments(number: Long): List<Comment>

    /** Adds a comment to work item [number] (R26): the reminders of WALL-E only, never the application (GRD-12). */
    suspend fun addComment(number: Long, body: String)

    /** Work item [number] and its child work items, each with the comments people wrote (R28). */
    suspend fun family(number: Long): WorkItemFamily

    /** Every work item of the project with its parent, the tasks that [workItems] leaves out included (R31). */
    suspend fun hierarchy(): List<HierarchyItem>

    /** The parent and the blocking links of each work item that has some, in the project or elsewhere (R50). */
    suspend fun nativeLinks(): List<NativeLinks>

    /** The web address of what each moved work item became, by number (R54): one that the token may not see is left out. */
    suspend fun movedItems(): Map<Long, String>

    /** The comments people wrote among the last notes of each work item, by number (R32). */
    suspend fun recentComments(): Map<Long, RecentComments>

    /** The bytes of the file at the web address [url] (R29), read with the token only when the address is the tracker's. */
    suspend fun attachment(url: String): ByteArray
}

/** The work items of a project that may hold tens of thousands of them, those whose last change is the oldest first (providers R59). */
interface ItemPages {
    /** The work items that stand after [place], which an earlier page gave, or the first ones. */
    suspend fun page(place: String? = null): ItemPage

    /** How many work items the project holds now, open and closed. */
    suspend fun count(): Int

    /** The milestones that the work items of those [projects] may be in, beside those of the tracker's own. */
    suspend fun milestones(projects: Set<Long>): List<Milestone>
}

/**
 * A page of the work items of a project (providers R59), with the number of the [parents] of those that have one and the other native [links] of those
 * that have some (R62): [left] stand after it. [next] is the place of the next page; after the last one, it is the one from which to ask, later, for
 * what changed since. A work item may come twice.
 */
class ItemPage(val items: List<WorkItem>, val parents: Map<Long, Long>, val next: String, val left: Int, val links: List<NativeLinks> = emptyList())

/** What is [left] of the [limit] of requests of a tracker (providers R48), which it counts again from nothing at [until], on the clock of this machine. */
data class Allowance(val limit: Long, val left: Long, val until: Instant)

/**
 * A milestone to create, or the change of one (providers R25): `null` leaves that part out, and in a change an empty
 * text clears it; [open] reopens or closes.
 */
data class MilestoneChange(
    val title: String? = null,
    val startDate: String? = null,
    val dueDate: String? = null,
    val description: String? = null,
    val open: Boolean? = null,
)

/** What a tracker supports beyond reading work items (decision 0005, providers R9). */
enum class Capability(val label: String) {
    DESCRIPTION_WRITES("description writes"),
    LABELS("labels"),
    MILESTONES("milestones"),

    /** The start date of a milestone, which GitHub does not have (providers R41). */
    START_DATES("start dates"),
    ASSIGNEES("assignees"),
    LINKS("links"),

    /** To add and to remove a link "relates to", which GitHub gives to read only (providers R41). */
    RELATED_LINKS("related links"),
    HISTORY("history"),
    COMMENTS("comments"),
    HIERARCHY("hierarchy"),
    ATTACHMENTS("attachments"),

    /** The destination of a work item that moved to another project (providers R54). */
    MOVED_ITEMS("moved items"),

    /** Any write: a tracker that HERMES only reads does not offer it (product R7). */
    WRITES("writes"),

    /** The links alone, native or in a description, of a tracker without [WRITES] (providers R62). */
    LINK_WRITES("link writes"),
}

/** Whether HERMES may write to this tracker (product R7). */
val DeliveryTracker.writes: Boolean get() = Capability.WRITES in capabilities

/** Whether it may write a link at least (product R24, R77). */
val Set<Capability>.writeLinks: Boolean get() = Capability.WRITES in this || Capability.LINK_WRITES in this
val DeliveryTracker.writesLinks: Boolean get() = capabilities.writeLinks

/**
 * A change of a work item (providers R10): `null` and an empty list leave that part out. [milestoneId] 0 removes the
 * milestone; [assigneeIds] replaces the assignees, an empty list removing them all; [open] reopens or closes, and
 * leaves the rest as it is. There is no weight (GRD-08).
 */
data class WorkItemChange(
    val description: String? = null,
    val addLabels: List<String> = emptyList(),
    val removeLabels: List<String> = emptyList(),
    val milestoneId: Long? = null,
    val assigneeIds: List<Long>? = null,
    val open: Boolean? = null,
)

/**
 * What a description write needs from its caller (providers R12, R13): the managed regions of the profile (the
 * steering markers and the accepted spellings of the blocked-by heading, none for no section), and the [backup] that
 * receives the work item's number in decimal and its previous description.
 */
class DescriptionWrites(
    val steering: Markers,
    val blockedByHeadings: List<String>,
    val backup: suspend (itemId: String, previous: String) -> Unit,
)

/**
 * The capabilities of the role of the interactive request being served (providers R14), set by the caller with
 * `withContext(CurrentRole(…))` for the length of the request; absent anywhere else, where writes pass.
 */
class CurrentRole(val capabilities: Set<String>) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<CurrentRole>
}

/** The capabilities a write to a delivery tracker requires, one of them enough (providers R14). */
val DELIVERY_TRACKER_WRITE: Set<String> = setOf("workItems.write", "project.manage")

/** A write recorded instead of sent, for the shadow run (providers R15): the shape of the conformance journal. */
data class PlannedWrite(val method: String, val path: String, val body: JsonObject?)

/** What the history and the per-request badge of later slices show of a failure (providers R6, PRV-17). */
sealed interface ErrorDescription {
    val url: String

    /** An HTTP status; [body] is trimmed, its line breaks are spaces, and it is cut at 300 characters with "…". */
    data class Http(val status: Int, override val url: String, val body: String) : ErrorDescription {
        companion object {
            fun of(status: Int, url: String, body: String): Http {
                val flat = body.trim().replace("\n", " ")
                return Http(status, url, if (flat.length > 300) flat.take(300) + "…" else flat)
            }
        }
    }

    /** A failure before any answer: [error] is "timeout" or "connect", [detail] the engine's message. */
    data class Network(val error: String, override val url: String, val detail: String) : ErrorDescription {
        /** The certificate was refused: the text shown tells the user what to do about it (R46). Java writes "PKIX". */
        val tlsHint: Boolean get() = detail.uppercase().let { text -> listOf("CERTIFICATE", "SSL", "PKIX").any { it in text } }
    }
}

/** Why nothing answered (providers R5), in the [words] of the message. */
enum class NoAnswer(internal val words: String) {
    UNKNOWN_NAME("no machine has this name"),
    UNTRUSTED_CERTIFICATE("its certificate is not trusted on this machine"),
    WRONG_CERTIFICATE("its certificate is out of date or made for another name"),
    SILENT("it did not answer in time"),
    FAILED("the connection failed"),
}

/** The proxy that leads to a tracker, [address] being `host:port`, and the [variable] that names it (providers R30). */
data class TrackerProxy(val address: String, val variable: String)

/**
 * Why a tracker could not be read or refused a write (providers R5, R9, R12, R14, R20, R21). The messages never hold the
 * token, nor the words of the HTTP engine or of the decoder, which name classes: a page shows them.
 */
sealed class TrackerError(val message: String) {
    class Unreachable(val host: String, val why: NoAnswer, val proxy: TrackerProxy? = null) :
        TrackerError("cannot reach $host${proxy?.let { " through the proxy ${it.address} (${it.variable})" }.orEmpty()}: ${why.words}")
    /** HERMES has no token for the tracker, and asks it nothing (skeleton R8, product R6). */
    class NoToken : TrackerError("the tracker has no token, give it on the page \"Settings\"")
    /** A token was stored since the start and serves at the next one (settings R9): HERMES asks nothing, neither the tracker nor for a token. */
    class TokenWaits : TrackerError("the token is stored, restart HERMES to use it")
    /** The token was given for another address than that of the tracker (settings R17): HERMES asks nothing. No address here, as any role may read it. */
    class TokenElsewhere : TrackerError("the token was given for another address, give it again on the page \"Settings\"")
    /** The token holds a character that the header of a request cannot carry: HERMES asks nothing (providers R5, R20). */
    class TokenNotSendable : TrackerError("the token holds a line break or another character that a request cannot carry, copy it again")
    class TokenRefused : TrackerError("the token was refused (HTTP 401)")
    class AccessDenied(project: String) : TrackerError("access to $project is denied (HTTP 403)")
    class ProjectNotFound(val project: String) : TrackerError("project $project was not found (HTTP 404)")
    class WorkItemNotFound(number: Long) : TrackerError("work item #$number was not found (HTTP 404)")
    class MilestoneNotFound(id: Long) : TrackerError("milestone $id was not found (HTTP 404)")
    class LabelNotFound(name: String) : TrackerError("label $name was not found (HTTP 404)")
    class RequestNotFound(id: Long) : TrackerError("request #$id was not found (HTTP 404)")
    class Redirection(location: String) : TrackerError("unexpected redirection to $location")
    /** [seconds] is how long the tracker asks to wait, `null` when it does not say (providers R35). */
    class LimitReached(val seconds: Long?) : TrackerError(
        "the tracker's limit of requests is reached: " +
            if (seconds == null) "try again later" else "it answers again in ${maxOf(1, (seconds + 59) / 60)} min",
    )
    class HttpStatus(val status: Int) : TrackerError("the tracker answered HTTP $status")
    class UnexpectedAnswer(what: String) : TrackerError("unexpected answer from the tracker: $what")
    /** A web page came in place of the answer: the sign-in page of a proxy or of a public network, most often. */
    class WebPage : TrackerError("unexpected answer from the tracker: a web page")
    class TooMany(bound: String) : TrackerError("more than $bound: not supported by this version")
    class NotSupported private constructor(capability: String) : TrackerError("the tracker does not support $capability") {
        constructor(capability: Capability) : this(capability.label)
        constructor(capability: RequestCapability) : this(capability.label)
    }
    class NoManagedRegions : TrackerError("description writes need the managed regions of the profile")
    class DescriptionRefused(val problems: List<DescriptionProblem>) : TrackerError(refusalMessage(problems))
    class RoleLacksCapability(required: Set<String>) : TrackerError(
        "the current role may not write to the tracker: it has none of the capabilities " +
            required.sorted().joinToString(", ") + ". The personal token does not change this: the role is at fault.",
    )
    /** The profile gives [tracker] the access "read" (product R7). */
    class ReadOnly(tracker: String) : TrackerError("$tracker is read-only in the profile")
    class DryRun : TrackerError("the dry run is on: nothing is written to the trackers")
}

/** A failed tracker operation; [description] is set for a failure of the request itself (providers R6). */
class TrackerException(val reason: TrackerError, val description: ErrorDescription? = null) : Exception(reason.message)

/**
 * Refuses a request the current role may not send (providers R14), through the role write lock of `guards.md` R11:
 * [required] are the capabilities a write to this tracker needs, one of them enough.
 */
suspend fun checkWriteLock(method: String, path: String, required: Set<String>, readOnlyPaths: List<String>) {
    if (!writeAllowed(method, path, required, coroutineContext[CurrentRole]?.capabilities, readOnlyPaths)) {
        throw TrackerException(TrackerError.RoleLacksCapability(required))
    }
}

/**
 * Guards the rewrite of work item [number] from its [live] description to [new] (providers R12), then, when the text
 * changes, hands the live one to [backup] (R13, GRD-15): a backup that fails never blocks the write; `null` takes none.
 */
suspend fun guardDescription(
    number: Long,
    live: String,
    new: String,
    rules: DescriptionRules,
    backup: (suspend (itemId: String, previous: String) -> Unit)?,
) {
    val problems = descriptionProblems(live, new, rules)
    if (problems.isNotEmpty()) throw TrackerException(TrackerError.DescriptionRefused(problems))
    if (backup == null || live == new) return
    try {
        backup(number.toString(), live)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
    }
}
