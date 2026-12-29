package com.skohscripts.hermes.providers.gitlab

import com.skohscripts.hermes.core.Allowance
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.DELIVERY_TRACKER_WRITE
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.DescriptionWrites
import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.checkWriteLock
import com.skohscripts.hermes.core.guardDescription
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.core.product.displayedNames
import com.skohscripts.hermes.providers.allowance
import com.skohscripts.hermes.providers.decoded
import com.skohscripts.hermes.providers.forTracker
import com.skohscripts.hermes.providers.get
import com.skohscripts.hermes.providers.list
import com.skohscripts.hermes.providers.sendOrUnreachable
import com.skohscripts.hermes.providers.text
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile

/**
 * The GitLab connector (providers R1 to R15, R25, R26): reads [project] at the API address [apiUrl] and sends the writes of R10,
 * R11, R25 and R26, every description write guarded and every request locked by role. [client] brings the engine: CIO in the
 * application, Curl in WALL-E; the connector derives its own client from it, which never follows a redirection, gives
 * up on an attempt after 20 s, connection included, and retries a read up to [retries] more times (R7).
 * [descriptionWrites] gives the managed regions and the backup (R12, R13); with a [plan], writes are recorded there and
 * never sent (R15). The [token] is asked for at each request (settings R9).
 */
class GitLabTracker(
    private val apiUrl: String,
    private val project: String,
    private val token: () -> String,
    client: HttpClient,
    private val descriptionWrites: DescriptionWrites? = null,
    retries: Int = 3,
    private val plan: MutableList<PlannedWrite>? = null,
) : DeliveryTracker {
    /** With a [token] that stays the same, as in one run of a command. */
    constructor(apiUrl: String, project: String, token: String, client: HttpClient, descriptionWrites: DescriptionWrites? = null, retries: Int = 3, plan: MutableList<PlannedWrite>? = null) :
        this(apiUrl, project, { token }, client, descriptionWrites, retries, plan)

    private val client = client.forTracker(retries)
    private val host = Url(apiUrl).host
    private val projectUrl = "$apiUrl/projects/${project.encodeURLParameter()}"
    private val queryUrl = apiUrl.trimEnd('/').removeSuffix("/v4") + "/graphql"

    override val capabilities: Set<Capability> = Capability.entries.toSet()

    @Volatile
    override var allowance: Allowance? = null
        private set

    override suspend fun workItems(): List<WorkItem> {
        val byNumber = mutableMapOf<Long, WorkItem>() // a duplicate number keeps the item read last
        for (body in pages("$projectUrl/issues?state=all&order_by=created_at&sort=asc", 100, "10,000 work items")) {
            for (item in decode(ListSerializer(GitLabIssue.serializer()), body)) byNumber[item.iid] = item.toWorkItem()
        }
        return byNumber.values.sortedBy { it.number }
    }

    override suspend fun workItem(number: Long): WorkItem =
        decode(GitLabIssue.serializer(), send(HttpMethod.Get, itemUrl(number), notFound = itemNotFound(number))!!.bodyAsText()).toWorkItem()

    override suspend fun labels(): List<Label> = pages("$projectUrl/labels", 10, "1,000 labels")
        .flatMap { decode(ListSerializer(GitLabLabel.serializer()), it) }
        .mapNotNull { label -> label.name?.let { Label(label.id, it, label.color, label.isProjectLabel) } }

    override suspend fun milestones(): List<Milestone> = pages("$projectUrl/milestones", 1, "100 milestones")
        .flatMap { decode(ListSerializer(GitLabMilestone.serializer()), it) }
        .map { it.toMilestone() }

    override suspend fun members(): List<Member> = pages("$projectUrl/members/all", 1, "100 members")
        .flatMap { decode(ListSerializer(GitLabMember.serializer()), it) }
        .mapNotNull { member -> member.username?.takeIf { it.isNotEmpty() }?.let { Member(member.id, it, member.name) } }

    override suspend fun links(number: Long): List<Link> {
        val body = send(HttpMethod.Get, "${itemUrl(number)}/links", notFound = itemNotFound(number))!!.bodyAsText()
        return decode(ListSerializer(GitLabLink.serializer()), body).mapNotNull { link ->
            link.iid?.let { Link(link.linkId, it, link.projectId, LINK_TYPES[link.linkType] ?: LinkType.RELATES_TO) }
        }
    }

    override suspend fun labelEvents(number: Long): List<HistoryEvent> =
        events(number, "resource_label_events", "label") { it.label?.name }

    override suspend fun milestoneEvents(number: Long): List<HistoryEvent> =
        events(number, "resource_milestone_events", "milestone") { it.milestone?.title }

    override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
        val live = change.description?.let { new ->
            val writes = descriptionWrites ?: throw TrackerException(TrackerError.NoManagedRegions())
            val rules = DescriptionRules(ATTACHMENTS, writes.steering, writes.blockedByHeadings)
            // The live text, not a cache, is what the guard protects (GRD-02).
            workItem(number).also { guardDescription(number, it.description, new, rules, writes.backup.takeIf { plan == null }) }
        }
        val body = buildJsonObject {
            change.description?.let { put("description", it) }
            if (change.addLabels.isNotEmpty()) put("add_labels", change.addLabels.joinToString(","))
            if (change.removeLabels.isNotEmpty()) put("remove_labels", change.removeLabels.joinToString(","))
            change.milestoneId?.let { put("milestone_id", it) }
            change.assigneeIds?.let { ids -> put("assignee_ids", JsonArray(ids.map(::JsonPrimitive))) }
            change.open?.let { put("state_event", if (it) "reopen" else "close") }
        }
        val response = send(HttpMethod.Put, itemUrl(number), body, itemNotFound(number)) ?: return live ?: workItem(number)
        return decode(GitLabIssue.serializer(), response.bodyAsText()).toWorkItem()
    }

    override suspend fun createMilestone(milestone: MilestoneChange): Milestone {
        fun given(text: String?) = text?.takeIf { it.isNotEmpty() }
        val body = buildJsonObject {
            put("title", milestone.title.orEmpty())
            given(milestone.startDate)?.let { put("start_date", it) }
            given(milestone.dueDate)?.let { put("due_date", it) }
            given(milestone.description)?.let { put("description", it) }
        }
        // With a plan nothing is created: the milestone that would be sent, without an ID.
        val response = send(HttpMethod.Post, "$projectUrl/milestones", body)
            ?: return Milestone(0, milestone.title.orEmpty(), true, given(milestone.startDate), given(milestone.dueDate), milestone.description.orEmpty())
        return decode(GitLabMilestone.serializer(), response.bodyAsText()).toMilestone()
    }

    override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone {
        val body = buildJsonObject {
            change.title?.let { put("title", it) }
            change.startDate?.let { put("start_date", it) }
            change.dueDate?.let { put("due_date", it) }
            change.description?.let { put("description", it) }
            change.open?.let { put("state_event", if (it) "activate" else "close") }
        }
        val notFound = TrackerError.MilestoneNotFound(id)
        val response = send(HttpMethod.Put, "$projectUrl/milestones/$id", body, notFound)
            ?: return milestones().firstOrNull { it.id == id } ?: throw TrackerException(notFound)
        return decode(GitLabMilestone.serializer(), response.bodyAsText()).toMilestone()
    }

    override suspend fun createLabel(name: String, color: String): Label {
        val body = buildJsonObject {
            put("name", name)
            put("color", color)
        }
        // With a plan nothing is created: the label that would be sent, without an ID.
        val response = send(HttpMethod.Post, "$projectUrl/labels", body) ?: return Label(0, name, color, true)
        val label = decode(GitLabLabel.serializer(), response.bodyAsText())
        return Label(label.id, label.name ?: name, label.color, label.isProjectLabel)
    }

    override suspend fun renameLabel(name: String, newName: String) {
        send(HttpMethod.Put, labelUrl(name), buildJsonObject { put("new_name", newName) }, TrackerError.LabelNotFound(name))
    }

    override suspend fun deleteLabel(name: String) {
        send(HttpMethod.Delete, labelUrl(name), notFound = TrackerError.LabelNotFound(name))
    }

    override suspend fun addLink(number: Long, target: Long, type: LinkType) = link(number, project, target, type, itemNotFound(number))

    // GitLab answers 404 for a project that the token may not see.
    override suspend fun linkTo(number: Long, project: String, target: Long, blocks: Boolean) =
        link(number, project, target, if (blocks) LinkType.IS_BLOCKED_BY else LinkType.RELATES_TO, TrackerError.ProjectNotFound(project))

    private suspend fun link(number: Long, project: String, target: Long, type: LinkType, notFound: TrackerError) {
        val body = buildJsonObject {
            put("target_project_id", project)
            put("target_issue_iid", target)
            put("link_type", LINK_TYPES.entries.first { it.value == type }.key)
        }
        send(HttpMethod.Post, "${itemUrl(number)}/links", body, notFound)
    }

    override suspend fun removeLink(number: Long, linkId: Long) {
        send(HttpMethod.Delete, "${itemUrl(number)}/links/$linkId", notFound = itemNotFound(number))
    }

    override suspend fun comments(number: Long): List<Comment> =
        pages("${itemUrl(number)}/notes", 20, "2,000 comments of work item #$number", itemNotFound(number))
            .flatMap { decode(ListSerializer(GitLabNote.serializer()), it) }
            .map { Comment(it.body.orEmpty(), it.system) }

    override suspend fun addComment(number: Long, body: String) {
        send(HttpMethod.Post, "${itemUrl(number)}/notes", buildJsonObject { put("body", body) }, itemNotFound(number))
    }

    override suspend fun family(number: Long): WorkItemFamily {
        val data = query(FAMILY_QUERY, buildJsonObject { put("fullPath", project); put("iid", "$number") })
        val node = data["project"]["workItems"]["nodes"].list().firstOrNull() ?: throw TrackerException(itemNotFound(number))
        val children = node["widgets"].list().firstNotNullOfOrNull { it["children"] }
        if (children["pageInfo"]["hasNextPage"].text() == "true") throw TrackerException(TrackerError.TooMany("100 children of work item #$number"))
        return WorkItemFamily(familyItem(node, number), children["nodes"].list().map { familyItem(it, 0) })
    }

    override suspend fun hierarchy(): List<HierarchyItem> = queryPages(HIERARCHY_QUERY, "workItems").mapNotNull { node ->
        val number = node["iid"].text().toLongOrNull() ?: return@mapNotNull null
        val address = node["webUrl"].text()
        val parent = node["widgets"].list().firstNotNullOfOrNull { it["parent"] as? JsonObject }
        val parentAddress = parent["webUrl"].text()
        // A parent of another project or of a group has a number that says nothing here: its address tells it apart.
        val own = address.isEmpty() || parentAddress.isEmpty() || address.substringBefore("/-/") == parentAddress.substringBefore("/-/")
        HierarchyItem(
            number,
            parent["iid"].text().toLongOrNull()?.takeIf { own },
            node["title"].text(),
            state(node),
            address,
        )
    }

    override suspend fun nativeLinks(): List<NativeLinks> = queryPages(NATIVE_LINKS_QUERY, "workItems").mapNotNull { node ->
        val number = node["iid"].text().toLongOrNull() ?: return@mapNotNull null
        val widgets = node["widgets"].list()
        // A work item that the token may not read is a link too (R50).
        fun linked(other: JsonElement?) = if (other is JsonObject) LinkedItem(other["webUrl"].text(), other["title"].text(), state(other)) else LinkedItem()
        if (widgets.any { it["linkedItems"]["pageInfo"]["hasNextPage"].text() == "true" }) throw TrackerException(TrackerError.TooMany("100 links of work item #$number"))
        val links = widgets.flatMap { it["linkedItems"]["nodes"].list() }.groupBy({ LINK_TYPES[it["linkType"].text()] }, { linked(it["workItem"]) })
        val parent = widgets.firstNotNullOfOrNull { it["parent"] as? JsonObject }?.let(::linked)
        NativeLinks(number, parent, links[LinkType.IS_BLOCKED_BY].orEmpty(), links[LinkType.BLOCKS].orEmpty(), links[LinkType.RELATES_TO].orEmpty()).takeUnless { it.isEmpty }
    }

    /** Whether a [node] of the query endpoint is closed: it writes the state in capitals. */
    private fun state(node: JsonElement?) = if (node["state"].text().equals("closed", ignoreCase = true)) WorkItemState.CLOSED else WorkItemState.OPEN

    override suspend fun movedItems(): Map<Long, String> = queryPages(MOVED_QUERY, "issues").mapNotNull { node ->
        val number = node["iid"].text().toLongOrNull() ?: return@mapNotNull null
        node["movedTo"]["webUrl"].text().takeIf { it.isNotEmpty() }?.let { number to it }
    }.toMap()

    override suspend fun recentComments(): Map<Long, RecentComments> = queryPages(LAST_COMMENTS_QUERY, "issues").mapNotNull { node ->
        val number = node["iid"].text().toLongOrNull() ?: return@mapNotNull null
        val notes = node["notes"]["nodes"].list()
        // By their date; among equal dates, as the tracker lists them: the sort keeps that order.
        val written = notes.filter { it["system"].text() != "true" }.sortedBy { it["createdAt"].text() }
            .map { HumanComment(it["author"]["name"].text().ifEmpty { it["author"]["username"].text() }, it["body"].text(), it["createdAt"].text()) }
        // Fewer notes than asked: they are all the notes of the work item.
        number to RecentComments(written, if (notes.size < LAST_NOTES) null else notes.minOf { it["createdAt"].text() })
    }.toMap()

    /** Every node of the list [connection] of the project, page after page of 100, up to 10,000 (R31, R32). */
    private suspend fun queryPages(document: String, connection: String): List<JsonElement> {
        val nodes = mutableListOf<JsonElement>()
        var after: String? = null
        repeat(QUERY_PAGES) {
            val page = query(document, buildJsonObject { put("fullPath", project); put("after", after) })["project"][connection]
            nodes += page["nodes"].list()
            after = page["pageInfo"]["endCursor"].text().takeIf { it.isNotEmpty() && page["pageInfo"]["hasNextPage"].text() == "true" } ?: return nodes
        }
        throw TrackerException(TrackerError.TooMany("10,000 work items"))
    }

    override suspend fun attachment(url: String): ByteArray {
        val address = Url(url)
        val tracker = Url(apiUrl)
        // The token goes to the tracker only (R3): another address is read without it.
        val own = address.protocol == tracker.protocol && address.host == tracker.host && address.port == tracker.port
        return send(HttpMethod.Get, url, notFound = TrackerError.HttpStatus(404), withToken = own)!!.bodyAsBytes()
    }

    private fun familyItem(node: JsonElement, number: Long): FamilyItem {
        val widgets = node["widgets"].list()
        // shortcut: the comments of the first 100 discussions only, read the next pages when a release note misses one.
        val notes = widgets.flatMap { it["discussions"]["nodes"].list() }.flatMap { it["notes"]["nodes"].list() }
        return FamilyItem(
            node["iid"].text().toLongOrNull() ?: number,
            node["title"].text(),
            widgets.firstNotNullOfOrNull { it["description"] }.text(),
            state(node),
            notes.filter { it["system"].text() != "true" }
                .map { HumanComment(it["author"]["name"].text().ifEmpty { it["author"]["username"].text() }, it["body"].text(), it["createdAt"].text()) },
        )
    }

    /**
     * Asks the query endpoint (R28). It is the connector's one read-only path for the role lock (R14), which trusts
     * the path alone: only a query goes there, and a [document] that is none is refused before it is sent.
     */
    internal suspend fun query(document: String, variables: JsonObject): JsonElement? {
        require(document.trimStart().startsWith("query")) { "only a query goes to the query endpoint" }
        val body = buildJsonObject { put("query", document); put("variables", variables) }
        val answer = decode(JsonObject.serializer(), send(HttpMethod.Post, queryUrl, body, TrackerError.HttpStatus(404), read = true)!!.bodyAsText())
        answer["errors"].list().firstOrNull()?.let { throw unexpected("the query endpoint answered: ${it["message"].text()}") }
        return answer["data"]
    }

    private fun itemUrl(number: Long) = "$projectUrl/issues/$number"

    /** GitLab names a label in a path by its ID or by its encoded name. */
    private fun labelUrl(name: String) = "$projectUrl/labels/${name.encodeURLParameter()}"

    private fun itemNotFound(number: Long) = TrackerError.WorkItemNotFound(number)

    private suspend fun events(number: Long, kind: String, what: String, name: (GitLabEvent) -> String?): List<HistoryEvent> =
        pages("${itemUrl(number)}/$kind", 20, "2,000 $what events of work item #$number", itemNotFound(number))
            .flatMap { decode(ListSerializer(GitLabEvent.serializer()), it) }
            .map { HistoryEvent(it.id, it.action == "add", it.createdAt, name(it).orEmpty()) }
            .sortedBy { it.createdAt }

    /** The bodies of every page of [url], at most [maxPages] of 100 entries; more is the error naming [bound] (R2). */
    private suspend fun pages(url: String, maxPages: Int, bound: String, notFound: TrackerError? = null): List<String> {
        val bodies = mutableListOf<String>()
        var page = 1
        while (true) {
            val separator = if ('?' in url) '&' else '?'
            val response = send(HttpMethod.Get, "$url${separator}per_page=100&page=$page", notFound = notFound)!!
            bodies += response.bodyAsText()
            // Only X-Next-Page: GitLab leaves out its totals above 10,000 items.
            val next = response.headers["X-Next-Page"]
            if (next.isNullOrEmpty()) return bodies
            val nextPage = next.toIntOrNull() ?: throw unexpected("X-Next-Page $next")
            if (page == maxPages) throw TrackerException(TrackerError.TooMany(bound))
            if (nextPage <= page) throw unexpected("page $nextPage follows page $page")
            page = nextPage
        }
    }

    /**
     * Every request goes through here (R3, R5, R6, R14, R15): the role write lock first, then a write is recorded in
     * the [plan] (answer `null`) or sent with the token; any answer outside 2xx is an error. A [read] sent with
     * another method than GET, the query of R28, is never planned.
     */
    internal suspend fun send(
        method: HttpMethod,
        url: String,
        body: JsonObject? = null,
        notFound: TrackerError? = null,
        read: Boolean = false,
        withToken: Boolean = true,
    ): HttpResponse? {
        val path = Url(url).encodedPath
        checkWriteLock(method.value, path, DELIVERY_TRACKER_WRITE, READ_ONLY_PATHS)
        if (method != HttpMethod.Get && !read && plan != null) {
            plan += PlannedWrite(method.value, path, body)
            return null
        }
        val token = if (withToken) token().ifEmpty { throw TrackerException(TrackerError.NoToken()) } else null
        val response = client.sendOrUnreachable(Url(url).host, url) {
            this.method = method
            token?.let { header("PRIVATE-TOKEN", it) }
            if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
        }
        if (withToken) response.allowance()?.let { allowance = it }
        val status = response.status.value
        if (status in 200..299) return response
        val reason = when (status) {
            // An address that got no token says nothing of the token nor of the project.
            401 -> if (withToken) TrackerError.TokenRefused() else TrackerError.HttpStatus(status)
            403 -> if (withToken) TrackerError.AccessDenied(project) else TrackerError.HttpStatus(status)
            404 -> notFound ?: TrackerError.ProjectNotFound(project)
            in 300..399 -> TrackerError.Redirection(response.headers[HttpHeaders.Location] ?: "no address")
            429 -> TrackerError.LimitReached(response.headers[HttpHeaders.RetryAfter]?.toLongOrNull())
            else -> TrackerError.HttpStatus(status)
        }
        throw TrackerException(reason, ErrorDescription.Http.of(status, url, response.bodyAsText()))
    }

    private fun <T> decode(deserializer: DeserializationStrategy<T>, body: String): T = client.decoded(body) { json.decodeFromString(deserializer, it) }

    private fun GitLabMilestone.toMilestone() = Milestone(id, title, state != "closed", startDate, dueDate, description.orEmpty(), webUrl)

    private fun GitLabIssue.toWorkItem(): WorkItem {
        val state = when (state) {
            "opened" -> WorkItemState.OPEN
            "closed" -> WorkItemState.CLOSED
            else -> throw unexpected("state $state of work item #$iid")
        }
        return WorkItem(
            iid, title, state, webUrl, description.orEmpty(), labels, milestone?.title, milestone?.dueDate,
            assignees.mapNotNull { it.username?.takeIf(String::isNotEmpty) }, author?.username, createdAt, updatedAt, closedAt,
            dueDate, weight, commentCount, projectId, assigneeNames = displayedNames(assignees.map { it.username to it.name }),
        )
    }

    private fun unexpected(detail: String) = TrackerException(TrackerError.UnexpectedAnswer(detail))

    /** The fields read of a GitLab issue (R1); the others are ignored. */
    @Serializable
    private class GitLabIssue(
        val iid: Long,
        val title: String,
        val state: String,
        @SerialName("web_url") val webUrl: String,
        val description: String? = null,
        val labels: List<String> = emptyList(),
        val milestone: GitLabMilestoneRef? = null,
        val assignees: List<GitLabUser> = emptyList(),
        val author: GitLabUser? = null,
        @SerialName("created_at") val createdAt: String? = null,
        @SerialName("updated_at") val updatedAt: String? = null,
        @SerialName("closed_at") val closedAt: String? = null,
        @SerialName("due_date") val dueDate: String? = null,
        val weight: Int? = null,
        @SerialName("user_notes_count") val commentCount: Int = 0,
        @SerialName("project_id") val projectId: Long? = null,
    )

    @Serializable
    private class GitLabUser(val username: String? = null, val name: String? = null)

    @Serializable
    private class GitLabNote(val body: String? = null, val system: Boolean = false)

    @Serializable
    private class GitLabMilestoneRef(val title: String? = null, @SerialName("due_date") val dueDate: String? = null)

    @Serializable
    private class GitLabLabel(
        val id: Long,
        val name: String? = null,
        val color: String? = null,
        @SerialName("is_project_label") val isProjectLabel: Boolean = true,
    )

    @Serializable
    private class GitLabMilestone(
        val id: Long,
        val title: String = "",
        val state: String = "",
        @SerialName("start_date") val startDate: String? = null,
        @SerialName("due_date") val dueDate: String? = null,
        val description: String? = null,
        @SerialName("web_url") val webUrl: String = "",
    )

    @Serializable
    private class GitLabMember(val id: Long, val username: String? = null, val name: String = "")

    @Serializable
    private class GitLabLink(
        val iid: Long? = null,
        @SerialName("project_id") val projectId: Long? = null,
        @SerialName("link_type") val linkType: String? = null,
        @SerialName("issue_link_id") val linkId: Long = 0,
    )

    @Serializable
    private class GitLabEvent(
        val id: Long = 0,
        val action: String = "",
        @SerialName("created_at") val createdAt: String = "",
        val label: GitLabNamed? = null,
        val milestone: GitLabNamed? = null,
    )

    @Serializable
    private class GitLabNamed(val name: String? = null, val title: String? = null)

    companion object {
        /**
         * GitLab's attachment references for the description guard (R12, `guards.md` § Business rules): an upload
         * path, compared whole.
         */
        val ATTACHMENTS: List<Regex> = listOf(Regex("/uploads/[0-9a-f]{32}/[^\\s)\"'>\\]]+"))

        /**
         * GitLab's link to a work item of a description, the number in its first group (dependencies § Business rules):
         * an issue's or a work item's path.
         */
        val WORK_ITEM_LINK: Regex = Regex("/-/(?:issues|work_items)/(\\d+)")

        /** The query endpoint, where [query] sends queries only: a request there is a read for the lock (R14, R28). */
        val READ_ONLY_PATHS: List<String> = listOf("/api/graphql")

        /** A work item, its comments, and its children with theirs (R28); the tracker gives 100 children at most. */
        /** Pages of 100 that a paged query reads at most (R31, R32): the bound of the read of the work items. */
        private const val QUERY_PAGES = 100

        /** The notes that [LAST_COMMENTS_QUERY] asks of each work item. */
        private const val LAST_NOTES = 20

        internal val HIERARCHY_QUERY = """
            query Hierarchy(${'$'}fullPath: ID!, ${'$'}after: String) {
              project(fullPath: ${'$'}fullPath) {
                workItems(first: 100, after: ${'$'}after) {
                  pageInfo { hasNextPage endCursor }
                  nodes {
                    iid title state webUrl
                    widgets { ... on WorkItemWidgetHierarchy { parent { iid webUrl } } }
                  }
                }
              }
            }
        """.trimIndent()

        // Every link with its word, that of the REST API, not two lists by the argument filter: the free edition refuses the values of the blocking links.
        internal val NATIVE_LINKS_QUERY = """
            query NativeLinks(${'$'}fullPath: ID!, ${'$'}after: String) {
              project(fullPath: ${'$'}fullPath) {
                workItems(first: 100, after: ${'$'}after) {
                  pageInfo { hasNextPage endCursor }
                  nodes {
                    iid
                    widgets {
                      ... on WorkItemWidgetHierarchy { parent { title state webUrl } }
                      ... on WorkItemWidgetLinkedItems {
                        linkedItems(first: 100) { pageInfo { hasNextPage } nodes { linkType workItem { title state webUrl } } }
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        // The notes of the issues, not the notes widget of the work items: older trackers answer the first only.
        internal val LAST_COMMENTS_QUERY = """
            query LastComments(${'$'}fullPath: ID!, ${'$'}after: String) {
              project(fullPath: ${'$'}fullPath) {
                issues(first: 100, after: ${'$'}after) {
                  pageInfo { hasNextPage endCursor }
                  nodes {
                    iid
                    notes(last: $LAST_NOTES) { nodes { system body createdAt author { name username } } }
                  }
                }
              }
            }
        """.trimIndent()

        // Alone in its query (R54): a tracker without the field refuses this read and no other.
        internal val MOVED_QUERY = """
            query MovedItems(${'$'}fullPath: ID!, ${'$'}after: String) {
              project(fullPath: ${'$'}fullPath) {
                issues(first: 100, after: ${'$'}after) {
                  pageInfo { hasNextPage endCursor }
                  nodes { iid movedTo { webUrl } }
                }
              }
            }
        """.trimIndent()

        internal val FAMILY_QUERY = """
            query Family(${'$'}fullPath: ID!, ${'$'}iid: String!) {
              project(fullPath: ${'$'}fullPath) {
                workItems(iid: ${'$'}iid) {
                  nodes {
                    iid title state
                    widgets {
                      ... on WorkItemWidgetDescription { description }
                      ... on WorkItemWidgetNotes { discussions { nodes { notes { nodes { system body createdAt author { name username } } } } } }
                      ... on WorkItemWidgetHierarchy {
                        children(first: 100) {
                          pageInfo { hasNextPage }
                          nodes {
                            iid title state
                            widgets {
                              ... on WorkItemWidgetDescription { description }
                              ... on WorkItemWidgetNotes { discussions { nodes { notes { nodes { system body createdAt author { name username } } } } } }
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        private val LINK_TYPES = mapOf("relates_to" to LinkType.RELATES_TO, "blocks" to LinkType.BLOCKS, "is_blocked_by" to LinkType.IS_BLOCKED_BY)
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true // a null where a default exists takes the default (no labels, no comments)
        }
    }
}
