package com.skohscripts.hermes.providers.redmine

import com.skohscripts.hermes.core.Allowance
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.ItemPage
import com.skohscripts.hermes.core.ItemPages
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.ReadHistory
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.checkWriteLock
import com.skohscripts.hermes.core.dated
import com.skohscripts.hermes.core.guardDescription
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.core.product.STATUS
import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.encodeURLPathPart
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** The work items that one request asks for, the most that Redmine gives, and the fewest that a slow server is asked for. */
private const val PAGE = 100
private const val SMALL_PAGE = 10

/** How far before the last change it saw a reading of the changes begins (providers R59): a change is seen once it is written, a little after its time. */
private val OVERLAP = 1.hours

/** The place of an empty project, before any change. */
private const val BEFORE_ALL = "1970-01-01T00:00:00Z"

/**
 * The Redmine connector of a whole project (providers R58 to R62), read as the work items of a delivery tracker: the issues of [project] and of
 * those under it at the address [apiUrl], page after page. The status, the priority, the tracker and the category of an issue are labels, and its
 * version is its milestone. It writes two things: a relation between two issues, and the description of one when [descriptionWrites] is given.
 */
class RedmineProject(
    private val apiUrl: String, private val project: String, apiKey: () -> String, client: HttpClient, retries: Int = 3, private val descriptionWrites: DescriptionWrites? = null,
) : DeliveryTracker, ItemPages {
    private val api = RedmineApi(apiUrl, apiKey, client, retries)

    /** The names of what an issue holds, by identifier. */
    private class Names(val statuses: Map<Long, String>, val priorities: Map<Long, String>, val types: Map<Long, String>)

    private var projectId: Long? = null
    private var closing: Set<Long>? = null
    private var names: Names? = null
    private val versions = mutableMapOf<Long, String>()
    private val versionsRead = mutableSetOf<Long>()

    // shortcut: kept for the run of HERMES; keep it with the project if a server stays that slow.
    private var asked = PAGE

    override val capabilities: Set<Capability> = setOfNotNull(
        Capability.MILESTONES, Capability.HISTORY, Capability.HIERARCHY, Capability.LINKS, Capability.RELATED_LINKS, Capability.LINK_WRITES,
        Capability.DESCRIPTION_WRITES.takeIf { descriptionWrites != null },
    )
    override val allowance: Allowance? = null
    override val pages: ItemPages get() = this

    override suspend fun page(place: String?): ItemPage {
        // A status may close the issues since the last reading.
        if (place == null || closing == null) statuses()
        val since = place?.substringBefore(' ')
        val offset = place?.substringAfter(' ', "")?.toIntOrNull() ?: 0
        val answer = listed("sort=updated_on,id&offset=$offset&limit=$asked" + since?.let { "&updated_on=" + ">=$it".encodeURLParameter() }.orEmpty())
        val issues = answer.objects("issues")
        val times = issues.map { issue -> text(issue["updated_on"]).also { runCatching { Instant.parse(it) }.getOrNull() ?: throw unexpected("the time of the last change of an issue of $project") } }
        // An order that is not the one asked for would lose work items without a word.
        if (times.zipWithNext().any { (one, next) -> next < one }) throw unexpected("the issues of $project are not in the order of their last change")
        val left = if (issues.isEmpty()) 0 else maxOf(0, total(answer) - offset - issues.size)
        val last = times.lastOrNull() ?: since
        val next = when {
            left == 0 -> last?.let { "${Instant.parse(it) - OVERLAP}" } ?: BEFORE_ALL
            // Many issues may have changed in the same second.
            last == since || last == null -> "${since ?: BEFORE_ALL} ${offset + issues.size}"
            else -> last
        }
        return ItemPage(issues.map(::workItem), issues.mapNotNull { issue -> id(issue["parent"])?.let { number(issue) to it } }.toMap(), next, left, issues.map(::native).filterNot { it.isEmpty })
    }

    override suspend fun count(): Int = total(listed("limit=1"))

    override suspend fun milestones(projects: Set<Long>): List<Milestone> = (setOf(own()) + projects).flatMap { of ->
        read("/projects/$of/versions.json", TrackerError.ProjectNotFound(project)).objects("versions").map { version ->
            val number = id(version) ?: throw unexpected("a version of $project has no ID")
            Milestone(number, text(version["name"]), text(version["status"]) != "closed", dueDate = text(version["due_date"]).ifEmpty { null }, description = text(version["description"]), webUrl = "$apiUrl/versions/$number")
        }
        // A version that several projects share comes with each.
    }.distinctBy { it.id }.also { all ->
        all.associateTo(versions) { it.id to it.title }
        versionsRead += projects
    }

    override suspend fun milestones(): List<Milestone> = milestones(emptySet())

    override suspend fun workItems(): List<WorkItem> = whole().items

    override suspend fun hierarchy(): List<HierarchyItem> = whole().let { all -> all.items.map { HierarchyItem(it.number, all.parents[it.number], it.title, it.state, it.webUrl) } }

    override suspend fun nativeLinks(): List<NativeLinks> = whole().links

    override suspend fun links(number: Long): List<Link> = relations(issue(number, "?include=relations"))

    override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
        val new = change.description?.takeIf { change == WorkItemChange(description = it) } ?: no(Capability.WRITES)
        val writes = descriptionWrites ?: no(Capability.DESCRIPTION_WRITES)
        val path = "/issues/$number.json"
        // Before the read: a role that may not write saves no copy either.
        lock(HttpMethod.Put, path)
        guardDescription(number, text(issue(number)["description"]), new, DescriptionRules(RedmineTracker.ATTACHMENTS, writes.steering, writes.blockedByHeadings), writes.backup)
        api.send(HttpMethod.Put, path, "work item #$number", TrackerError.WorkItemNotFound(number), buildJsonObject { putJsonObject("issue") { put("description", new) } })
        return workItem(number)
    }

    override suspend fun addLink(number: Long, target: Long, type: LinkType) =
        if (type == LinkType.IS_BLOCKED_BY) relate(target, number, "blocks") else relate(number, target, if (type == LinkType.BLOCKS) "blocks" else "relates")

    // Its numbers are those of the whole server.
    override suspend fun linkTo(number: Long, project: String, target: Long, blocks: Boolean) = addLink(number, target, if (blocks) LinkType.IS_BLOCKED_BY else LinkType.RELATES_TO)

    private suspend fun relate(from: Long, to: Long, type: String) {
        val path = "/issues/$from/relations.json"
        lock(HttpMethod.Post, path)
        api.send(HttpMethod.Post, path, "work item #$from", TrackerError.WorkItemNotFound(from), buildJsonObject {
            putJsonObject("relation") {
                put("issue_to_id", to)
                put("relation_type", type)
            }
        })
    }

    private suspend fun lock(method: HttpMethod, path: String) = checkWriteLock(method.value, Url(apiUrl + path).encodedPath, RedmineTracker.REQUEST_TRACKER_WRITE, emptyList())

    override suspend fun workItem(number: Long): WorkItem {
        if (closing == null) statuses()
        return workItem(issue(number)).let { item -> if (item.milestone == null) item else listOf(item).dated(milestones(setOfNotNull(item.projectId))).single() }
    }

    override suspend fun labelEvents(number: Long): List<HistoryEvent> = history(number).labelEvents

    override suspend fun milestoneEvents(number: Long): List<HistoryEvent> = history(number).milestoneEvents

    // One request for each: Redmine gives the changes of one issue at a time.
    override suspend fun histories(numbers: List<Long>, comments: Boolean): Map<Long, ReadHistory> = numbers.associateWith { history(it) }

    override suspend fun labels(): List<Label> = no(Capability.LABELS)
    override suspend fun members(): List<Member> = no(Capability.ASSIGNEES)
    override suspend fun movedItems(): Map<Long, String> = no(Capability.MOVED_ITEMS)
    override suspend fun comments(number: Long): List<Comment> = no(Capability.COMMENTS)
    override suspend fun recentComments(): Map<Long, RecentComments> = no(Capability.COMMENTS)
    override suspend fun family(number: Long): WorkItemFamily = no(Capability.COMMENTS)
    override suspend fun attachment(url: String): ByteArray = no(Capability.ATTACHMENTS)
    override suspend fun removeLink(number: Long, linkId: Long) = no(Capability.WRITES)
    override suspend fun createMilestone(milestone: MilestoneChange): Milestone = no(Capability.WRITES)
    override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone = no(Capability.WRITES)
    override suspend fun createLabel(name: String, color: String): Label = no(Capability.WRITES)
    override suspend fun renameLabel(name: String, newName: String) = no(Capability.WRITES)
    override suspend fun deleteLabel(name: String) = no(Capability.WRITES)
    override suspend fun addComment(number: Long, body: String) = no(Capability.WRITES)

    private fun no(capability: Capability): Nothing = throw TrackerException(TrackerError.NotSupported(capability))

    /** Every work item, by number, as one page. */
    private suspend fun whole(): ItemPage {
        val (items, parents, links) = Triple(mutableMapOf<Long, WorkItem>(), mutableMapOf<Long, Long>(), mutableMapOf<Long, NativeLinks>())
        var place: String? = null
        do {
            val page = page(place)
            for (item in page.items) items[item.number] = item
            val read = page.items.map { it.number }.toSet()
            parents.keys -= read
            links.keys -= read
            parents += page.parents
            links += page.links.associateBy { it.number }
            place = page.next
        } while (page.left > 0)
        val milestones = milestones(items.values.filter { it.milestone != null }.mapNotNull { it.projectId }.toSet())
        return ItemPage(items.values.sortedBy { it.number }.dated(milestones), parents, place, 0, links.values.toList())
    }

    private suspend fun read(path: String, missing: TrackerError = TrackerError.ProjectNotFound(project)) = api.read(path, project, missing)

    /** What the list [key] of the whole Redmine holds. */
    private suspend fun objects(key: String, path: String = key) = read("/$path.json").objects(key)

    /** The number of the project, which the list of the issues asks for. */
    private suspend fun own(): Long = projectId
        ?: (id(read("/projects/${project.encodeURLPathPart()}.json")["project"]) ?: throw unexpected("project $project has no ID")).also { projectId = it }

    /** The issues of the project and of those under it, open and closed, by the rest of the [query]. */
    private suspend fun listed(query: String): JsonObject = try {
        read("/issues.json?project_id=${own()}&subproject_id=*&status_id=*&include=relations&$query")
    } catch (e: TrackerException) {
        // Fewer are asked for the next time: a page that a server cannot make in time would never be read.
        if ((e.reason as? TrackerError.Unreachable)?.why == NoAnswer.SILENT) asked = maxOf(asked / 2, SMALL_PAGE)
        throw e
    }

    private fun total(answer: JsonObject): Int = text(answer["total_count"]).toIntOrNull() ?: throw unexpected("no count of the issues of $project")

    private suspend fun issue(number: Long, include: String = ""): JsonObject =
        api.read("/issues/$number.json$include", "work item #$number", TrackerError.WorkItemNotFound(number))["issue"] as? JsonObject ?: throw unexpected("no issue in the answer for work item #$number")

    private fun number(issue: JsonObject): Long = id(issue) ?: throw unexpected("an issue of $project has no ID")

    private fun workItem(issue: JsonObject): WorkItem {
        val number = number(issue)
        val closed = id(issue["status"]) in closing.orEmpty()
        return WorkItem(
            number = number,
            title = text(issue["subject"]),
            state = if (closed) WorkItemState.CLOSED else WorkItemState.OPEN,
            webUrl = "$apiUrl/issues/$number",
            description = text(issue["description"]),
            labels = LABELLED.mapNotNull { (key, prefix) -> name(issue[key])?.ifEmpty { null }?.let { prefix + it } },
            milestone = name(issue["fixed_version"])?.ifEmpty { null },
            assignees = listOfNotNull(person(issue["assigned_to"])),
            author = person(issue["author"]),
            createdAt = text(issue["created_on"]).ifEmpty { null },
            updatedAt = text(issue["updated_on"]).ifEmpty { null },
            // It stays on an issue that was opened again.
            closedAt = text(issue["closed_on"]).ifEmpty { null }.takeIf { closed },
            dueDate = text(issue["due_date"]).ifEmpty { null },
            projectId = id(issue["project"]),
        )
    }

    /** The relations of an issue, each as what it is for it (providers R62): one that is neither a block nor "relates to" is a relation all the same. */
    private fun relations(issue: JsonObject): List<Link> {
        val number = number(issue)
        return issue.objects("relations").mapNotNull { relation ->
            val (from, to) = (id(relation, "issue_id") ?: return@mapNotNull null) to (id(relation, "issue_to_id") ?: return@mapNotNull null)
            val type = when (text(relation["relation_type"])) {
                "blocks" -> if (from == number) LinkType.BLOCKS else LinkType.IS_BLOCKED_BY
                "blocked" -> if (from == number) LinkType.IS_BLOCKED_BY else LinkType.BLOCKS
                else -> LinkType.RELATES_TO
            }
            Link(id(relation) ?: 0, if (from == number) to else from, null, type)
        }
    }

    private fun native(issue: JsonObject): NativeLinks {
        val all = relations(issue)
        fun of(type: LinkType) = all.filter { it.type == type }.map { LinkedItem("$apiUrl/issues/${it.number}") }
        return NativeLinks(number(issue), blockedBy = of(LinkType.IS_BLOCKED_BY), blocks = of(LinkType.BLOCKS), relatesTo = of(LinkType.RELATES_TO))
    }

    /** A person by the displayed name, the one that Redmine gives; one that may be an e-mail address is left out, for the number of the account (product R32). */
    private fun person(value: JsonElement?): String? = name(value)?.ifEmpty { null }?.let { if ('@' in it) "user ${id(value)}" else it }

    private suspend fun statuses(): List<JsonObject> = objects("issue_statuses").also { all -> closing = all.filter { text(it["is_closed"]) == "true" }.mapNotNull(::id).toSet() }

    private suspend fun names(): Names {
        fun named(all: List<JsonObject>) = all.mapNotNull { one -> id(one)?.let { it to text(one["name"]) } }.toMap()
        return names ?: Names(named(statuses()), named(objects("issue_priorities", "enumerations/issue_priorities")), named(objects("trackers"))).also { names = it }
    }

    /** What the journals of an issue say of its status, its priority, its tracker and its version, from its creation (providers R61). */
    private suspend fun history(number: Long): ReadHistory {
        val names = names()
        val issue = issue(number, "?include=journals")
        id(issue["project"])?.let { of -> if (of !in versionsRead) milestones(setOf(of)) }
        val changes = issue.objects("journals").flatMap { journal -> journal.objects("details").filter { text(it["property"]) == "attr" }.map { text(journal["created_on"]) to it } }

        /** The events of the attribute [key], which holds [now]: [name] gives the name of what an identifier is. */
        fun events(key: String, now: Long?, name: (Long) -> String?): List<HistoryEvent> {
            val own = changes.filter { (_, change) -> text(change["name"]) == key }
            // What it held first is what its first change took away, or what it still holds.
            val first = if (own.isEmpty()) now else text(own.first().second["old_value"]).toLongOrNull()
            return listOf(Triple(text(issue["created_on"]), first, true)).plus(own.flatMap { (at, change) ->
                listOf(Triple(at, text(change["old_value"]).toLongOrNull(), false), Triple(at, text(change["new_value"]).toLongOrNull(), true))
            }).mapNotNull { (at, of, added) -> of?.let { HistoryEvent(0, added, at, name(it).orEmpty()) } }
        }
        return ReadHistory(
            milestoneEvents = numbered(events("fixed_version_id", id(issue["fixed_version"]), versions::get)),
            labelEvents = numbered(
                events("status_id", id(issue["status"])) { of -> names.statuses[of]?.let { "status:$it" } } +
                    events("priority_id", id(issue["priority"])) { of -> names.priorities[of]?.let { "priority:$it" } } +
                    events("tracker_id", id(issue["tracker"])) { of -> names.types[of]?.let { "type:$it" } },
            ),
        )
    }

    /** The [events] by date, each with its rank for identifier: Redmine gives none to what an issue held first. */
    private fun numbered(events: List<HistoryEvent>) = events.sortedBy { it.createdAt }.mapIndexed { rank, event -> event.copy(id = rank + 1L) }

    companion object {
        /** What of an issue is a label, and how the label starts (providers R58). */
        private val LABELLED = listOf("status" to STATUS, "priority" to "priority:", "tracker" to "type:", "category" to "category:")

        /** The link to an issue in a text of the Redmine at [apiUrl], its number in the first group: its address there, or `#12`. */
        fun workItemLink(apiUrl: String): Regex = Regex("(?:${Regex.escape(apiUrl.substringAfter("://"))}/issues/|(?<![\\w/&#])#)(\\d+)", RegexOption.IGNORE_CASE)
    }
}
