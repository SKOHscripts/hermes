package com.skohscripts.hermes.providers.github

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
import com.skohscripts.hermes.core.guardDescription
import com.skohscripts.hermes.core.guards.DescriptionRules
import com.skohscripts.hermes.core.product.displayedNames
import com.skohscripts.hermes.providers.allowance
import com.skohscripts.hermes.providers.decoded
import com.skohscripts.hermes.providers.forTracker
import com.skohscripts.hermes.providers.get
import com.skohscripts.hermes.providers.list
import com.skohscripts.hermes.providers.secondsUntil
import com.skohscripts.hermes.providers.sendOrUnreachable
import com.skohscripts.hermes.providers.text
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The GitHub connector (providers R34 to R37, R41 to R45, R55 to R57): the issues of [project], `owner/repository`, at the API address
 * [apiUrl]. Every read is a query of the query endpoint, which leaves the pull requests out and gives the parents and the
 * links with the issues; every write is a REST request, whose address names the repository. [client] brings the engine,
 * [token] is asked for at each request and [descriptionWrites] gives what a description write needs, as for the GitLab
 * connector.
 */
class GitHubTracker(
    apiUrl: String,
    private val project: String,
    private val token: () -> String,
    client: HttpClient,
    private val descriptionWrites: DescriptionWrites? = null,
    retries: Int = 3,
) : DeliveryTracker {
    /** With a [token] that stays the same. */
    constructor(apiUrl: String, project: String, token: String, client: HttpClient, descriptionWrites: DescriptionWrites? = null, retries: Int = 3) :
        this(apiUrl, project, { token }, client, descriptionWrites, retries)

    private val reader = client.forTracker(retries, readsOnly = true)
    private val writer = client.forTracker(0)
    private val host = Url(apiUrl).host
    private val repositoryUrl = "$apiUrl/repos/$project"

    /** The end of the limit that GitHub answered to a write: no other is sent until then (R45). */
    private var limited: TimeMark? = null

    // A server of one's own answers its queries beside its REST address, github.com under its address.
    private val queryUrl = (if (apiUrl.endsWith("/api/v3")) apiUrl.removeSuffix("/v3") else apiUrl) + "/graphql"

    override val capabilities: Set<Capability> = Capability.entries.toSet() - setOf(Capability.RELATED_LINKS, Capability.START_DATES, Capability.ATTACHMENTS, Capability.MOVED_ITEMS)

    @Volatile
    override var allowance: Allowance? = null
        private set

    override suspend fun workItems(): List<WorkItem> =
        nodes(ITEMS, "issues", ITEM_PAGES, ITEM_BOUND).map(::workItem).associateBy { it.number }.values.sortedBy { it.number }

    override suspend fun workItem(number: Long): WorkItem = workItem(query(ITEM, number))

    override suspend fun labels(): List<Label> = nodes(LABELS, "labels", 10, "1,000 labels").map(::label)

    override suspend fun milestones(): List<Milestone> = nodes(MILESTONES, "milestones", 1, "100 milestones").map { milestone(it, "dueOn", "url") }

    override suspend fun members(): List<Member> =
        nodes(MEMBERS, "assignableUsers", 1, "100 members").map { Member(it.long("databaseId"), it["login"].text(), it["name"].text()) }

    override suspend fun links(number: Long): List<Link> {
        val issue = query(LINKS, number, lists = LINK_TYPES.map { it.first })
        return LINK_TYPES.flatMap { (connection, type) ->
            if (issue[connection]["pageInfo"]["hasNextPage"].text() == "true") throw TrackerException(TrackerError.TooMany("100 links of work item #$number"))
            issue[connection]["nodes"].seen().map { Link(it.long("fullDatabaseId"), it.long("number"), it["repository"].long("fullDatabaseId"), type) }
        }
    }

    override suspend fun labelEvents(number: Long): List<HistoryEvent> =
        events(number, LABEL_EVENTS, "label", "LabeledEvent", ::labelName)

    override suspend fun milestoneEvents(number: Long): List<HistoryEvent> =
        events(number, MILESTONE_EVENTS, "milestone", "MilestonedEvent", ::milestoneName)

    /** How many work items a query of [histories] names: half as many once GitHub refused one as too heavy (R56). */
    @Volatile
    private var batch = BATCH

    override suspend fun histories(numbers: List<Long>, comments: Boolean): Map<Long, ReadHistory> {
        val read = mutableMapOf<Long, ReadHistory>()
        var from = 0
        while (from < numbers.size) {
            val asked = numbers.subList(from, minOf(from + batch, numbers.size))
            try {
                read += together(asked, comments)
            } catch (e: TrackerException) {
                if (!tooHeavy(e.reason)) throw e
                // One work item refused too: the size is not the cause, and what is left is read alone (R56).
                if (asked.size == 1) {
                    batch = BATCH
                    return read
                }
                batch = asked.size / 2
                continue
            }
            from += asked.size
        }
        return read
    }

    private fun tooHeavy(reason: TrackerError) = reason is TrackerError.UnexpectedAnswer || reason is TrackerError.HttpStatus && reason.status in listOf(502, 504) ||
        reason is TrackerError.Unreachable && reason.why == NoAnswer.SILENT

    /** One query for the histories of [numbers]; one that the answer does not give whole is left out (R57). */
    private suspend fun together(numbers: List<Long>, comments: Boolean): Map<Long, ReadHistory> {
        val fields = "labels: ${timeline(LABEL_TYPES)} milestones: ${timeline(MILESTONE_TYPES)}" +
            if (comments) " comments(first: 100) { nodes { $COMMENT } }" else ""
        val issues = numbers.joinToString(" ") { "i$it: issue(number: $it) { ...History }" }
        val repository = query("query Histories(\$owner: String!, \$name: String!) { repository(owner: \$owner, name: \$name) { $issues } } fragment History on Issue { $fields }")
        return numbers.mapNotNull { number ->
            val issue = repository["i$number"] as? JsonObject ?: return@mapNotNull null
            val milestones = rest(issue["milestones"], MILESTONE_EVENTS, number) ?: return@mapNotNull null
            val labels = rest(issue["labels"], LABEL_EVENTS, number) ?: return@mapNotNull null
            val said = if (comments) issue["comments"]["nodes"] as? JsonArray ?: return@mapNotNull null else null
            number to ReadHistory(history(milestones, "MilestonedEvent", ::milestoneName), history(labels, "LabeledEvent", ::labelName), said?.let { written(it.seen()) })
        }.toMap()
    }

    /** The events of the first page [list] of a work item and of the pages after it, by the query of R8; `null` when they are not whole. */
    private suspend fun rest(list: JsonElement?, document: String, number: Long): List<JsonElement>? {
        val nodes = (list["nodes"] as? JsonArray)?.toMutableList() ?: return null
        if (list["pageInfo"]["hasNextPage"].text() == "true") {
            val after = list["pageInfo"]["endCursor"].text().ifEmpty { return null }
            try {
                nodes += nodes(document, "timelineItems", EVENT_PAGES - 1, "2,000 events", number, after)
            } catch (e: TrackerException) {
                if (e.reason is TrackerError.LimitReached) throw e
                return null
            }
        }
        return nodes.takeIf { all -> all.all { it is JsonObject } }
    }

    private fun labelName(event: JsonElement) = event["label"]["name"].text()

    private fun milestoneName(event: JsonElement) = event["milestoneTitle"].text()

    private fun history(nodes: List<JsonElement>, added: String, name: (JsonElement) -> String) =
        nodes.map { HistoryEvent(0, it["__typename"].text() == added, it["createdAt"].text(), name(it)) }.sortedBy { it.createdAt }

    override suspend fun comments(number: Long): List<Comment> =
        nodes(COMMENTS, "comments", 20, "2,000 comments of work item #$number", number).map { Comment(it["body"].text()) }

    override suspend fun family(number: Long): WorkItemFamily {
        val issue = query(FAMILY, number, lists = listOf("comments", "subIssues"))
        if (issue["subIssues"]["pageInfo"]["hasNextPage"].text() == "true") throw TrackerException(TrackerError.TooMany("100 children of work item #$number"))
        return WorkItemFamily(familyItem(issue), issue["subIssues"]["nodes"].seen().filter { it.sameRepository(issue) }.map(::familyItem))
    }

    override suspend fun hierarchy(): List<HierarchyItem> = nodes(HIERARCHY, "issues", ITEM_PAGES, ITEM_BOUND).map { issue ->
        // The number of a parent of another repository says nothing here.
        val parent = issue["parent"].takeIf { it.sameRepository(issue) }
        HierarchyItem(issue.long("number"), parent?.long("number"), issue["title"].text(), state(issue), issue["url"].text())
    }

    override suspend fun nativeLinks(): List<NativeLinks> = nodes(NATIVE_LINKS, "issues", ITEM_PAGES, ITEM_BOUND).map { issue ->
        // The empty place of an issue that the token may not see is a link too (R50).
        fun linked(other: JsonElement) = if (other is JsonObject) LinkedItem(other["url"].text(), other["title"].text(), state(other)) else LinkedItem()
        fun others(connection: String): List<LinkedItem> {
            if (issue[connection]["pageInfo"]["hasNextPage"].text() == "true") throw TrackerException(TrackerError.TooMany("100 links of work item #${issue.long("number")}"))
            return issue[connection]["nodes"].list().map(::linked)
        }
        NativeLinks(issue.long("number"), (issue["parent"] as? JsonObject)?.let(::linked), others("blockedBy"), others("blocking"))
    }.filterNot { it.isEmpty }

    override suspend fun recentComments(): Map<Long, RecentComments> = nodes(LAST_COMMENTS, "issues", ITEM_PAGES, ITEM_BOUND).associate { issue ->
        val comments = issue["comments"]["nodes"].seen()
        // Fewer comments than asked: they are all the comments of the issue.
        issue.long("number") to RecentComments(written(comments), if (comments.size < LAST) null else comments.minOf { it["createdAt"].text() })
    }

    override suspend fun attachment(url: String): ByteArray = throw TrackerException(TrackerError.NotSupported(Capability.ATTACHMENTS))

    override suspend fun movedItems(): Map<Long, String> = throw TrackerException(TrackerError.NotSupported(Capability.MOVED_ITEMS))

    override suspend fun update(number: Long, change: WorkItemChange): WorkItem {
        val rules = change.description?.let {
            val writes = descriptionWrites ?: throw TrackerException(TrackerError.NoManagedRegions())
            DescriptionRules(ATTACHMENTS, writes.steering, writes.blockedByHeadings)
        }
        checkLimit()
        // Whatever the change: the same address changes a pull request, and the labels are sent as a whole list (R43).
        val live = workItem(number)
        if (rules != null) guardDescription(number, live.description, change.description!!, rules, descriptionWrites!!.backup)
        val labels = (live.labels - change.removeLabels.toSet() + change.addLabels).distinctBy { it.lowercase() }
            .takeIf { change.addLabels.isNotEmpty() || change.removeLabels.isNotEmpty() }
        val logins = change.assigneeIds?.let { ids ->
            val members = if (ids.isEmpty()) emptyList() else members()
            ids.firstOrNull { id -> members.none { it.id == id } }?.let { throw unexpected("no member of $project has the ID $it") }
            members.filter { it.id in ids }.map { it.username }
        }
        val body = buildJsonObject {
            change.description?.let { put("body", it) }
            labels?.let { put("labels", JsonArray(it.map(::JsonPrimitive))) }
            change.milestoneId?.let { id -> put("milestone", id.takeIf { it != 0L }) }
            logins?.let { put("assignees", JsonArray(it.map(::JsonPrimitive))) }
            change.open?.let { put("state", if (it) "open" else "closed") }
        }
        val issue = send(HttpMethod.Patch, "issues/$number", body, TrackerError.WorkItemNotFound(number))
        val state = state(issue)
        val written = live.copy(
            title = issue["title"].text(),
            state = state,
            description = issue["body"].text(),
            labels = issue["labels"].list().map { it["name"].text() },
            milestone = issue["milestone"]["title"].text().ifEmpty { null },
            milestoneDueDate = day(issue["milestone"]["due_on"]),
            assignees = issue["assignees"].list().map { it["login"].text() },
            updatedAt = issue["updated_at"].text().ifEmpty { null },
            closedAt = issue["closed_at"].text().ifEmpty { null },
            commentCount = issue.long("comments").toInt(),
            notDelivered = notDelivered(state, issue["state_reason"]),
        )
        val left = listOfNotNull(
            "labels".takeIf { labels != null && labels.map { it.lowercase() }.toSet() != written.labels.map { it.lowercase() }.toSet() },
            "milestone".takeIf { change.milestoneId != null && change.milestoneId != (issue["milestone"]["number"].text().toLongOrNull() ?: 0) },
            "assignees".takeIf { logins != null && logins.toSet() != written.assignees.toSet() },
        )
        if (left.isNotEmpty()) throw unexpected("GitHub did not set the ${left.joinToString()} of work item #$number, which the token may not do")
        return written
    }

    override suspend fun addLink(number: Long, target: Long, type: LinkType) {
        val (blocked, blocker) = when (type) {
            LinkType.IS_BLOCKED_BY -> number to target
            LinkType.BLOCKS -> target to number
            LinkType.RELATES_TO -> throw TrackerException(TrackerError.NotSupported(Capability.RELATED_LINKS))
        }
        block(blocked, project, blocker)
    }

    override suspend fun linkTo(number: Long, project: String, target: Long, blocks: Boolean) {
        if (!blocks) throw TrackerException(TrackerError.NotSupported(Capability.RELATED_LINKS))
        block(number, project, target)
    }

    /** Asks that the issue [blocker] of [project] block the issue [blocked] of this repository, under whose address the write goes (R42, R44). */
    private suspend fun block(blocked: Long, project: String, blocker: Long) {
        checkLimit()
        val id = query(IDENTIFIER, blocker, project = project).long("fullDatabaseId")
        send(HttpMethod.Post, "issues/$blocked/dependencies/blocked_by", buildJsonObject { put("issue_id", id) }, TrackerError.WorkItemNotFound(blocked))
    }

    // shortcut: removes the link by which [number] is blocked, the only one that a caller removes here; read the links for their type when one removes another (R44).
    override suspend fun removeLink(number: Long, linkId: Long) {
        send(HttpMethod.Delete, "issues/$number/dependencies/blocked_by/$linkId", notFound = TrackerError.WorkItemNotFound(number))
    }

    override suspend fun createMilestone(milestone: MilestoneChange): Milestone =
        writeMilestone(HttpMethod.Post, "milestones", milestone.copy(dueDate = milestone.dueDate?.ifEmpty { null }, description = milestone.description?.ifEmpty { null }))

    override suspend fun updateMilestone(id: Long, change: MilestoneChange): Milestone =
        writeMilestone(HttpMethod.Patch, "milestones/$id", change, TrackerError.MilestoneNotFound(id))

    private suspend fun writeMilestone(method: HttpMethod, path: String, change: MilestoneChange, notFound: TrackerError? = null): Milestone {
        if (!change.startDate.isNullOrEmpty()) throw TrackerException(TrackerError.NotSupported(Capability.START_DATES))
        val body = buildJsonObject {
            change.title?.let { put("title", it) }
            // At noon: GitHub takes the first hours of a day in UTC for the day before, when it creates a milestone (R44).
            change.dueDate?.let { put("due_on", if (it.isEmpty()) null else "${it}T12:00:00Z") }
            change.description?.let { put("description", it) }
            change.open?.let { put("state", if (it) "open" else "closed") }
        }
        return milestone(send(method, path, body, notFound), "due_on", "html_url")
    }

    override suspend fun createLabel(name: String, color: String): Label =
        label(send(HttpMethod.Post, "labels", buildJsonObject { put("name", name); put("color", color.removePrefix("#")) }))

    override suspend fun renameLabel(name: String, newName: String) {
        send(HttpMethod.Patch, "labels/${name.encodeURLParameter()}", buildJsonObject { put("new_name", newName) }, TrackerError.LabelNotFound(name))
    }

    override suspend fun deleteLabel(name: String) {
        send(HttpMethod.Delete, "labels/${name.encodeURLParameter()}", notFound = TrackerError.LabelNotFound(name))
    }

    override suspend fun addComment(number: Long, body: String) {
        send(HttpMethod.Post, "issues/$number/comments", buildJsonObject { put("body", body) }, TrackerError.WorkItemNotFound(number))
    }

    /** Sends one write to [path] of the repository (R42) and answers what GitHub says of it, `null` when it says nothing. */
    private suspend fun send(method: HttpMethod, path: String, body: JsonObject? = null, notFound: TrackerError? = null): JsonElement? {
        val url = "$repositoryUrl/$path"
        checkWriteLock(method.value, Url(url).encodedPath, DELIVERY_TRACKER_WRITE, readOnlyPaths = emptyList())
        checkLimit()
        val text = try {
            answer(writer, method, url, body, notFound).second
        } catch (e: TrackerException) {
            (e.reason as? TrackerError.LimitReached)?.let { limited = TimeSource.Monotonic.markNow() + (it.seconds ?: 60).seconds }
            throw e
        }
        return if (text.isEmpty()) null else parsed(writer, text)
    }

    /** Fails while the limit that GitHub answered to a write lasts (R45): asked before the read that a write needs, too. */
    private fun checkLimit() {
        limited?.takeUnless { it.hasPassedNow() }?.let { throw TrackerException(TrackerError.LimitReached(-it.elapsedNow().inWholeSeconds)) }
    }

    private suspend fun events(number: Long, document: String, what: String, added: String, name: (JsonElement) -> String): List<HistoryEvent> =
        history(nodes(document, "timelineItems", EVENT_PAGES, "2,000 $what events of work item #$number", number), added, name)

    private fun workItem(issue: JsonElement?): WorkItem = WorkItem(
        number = issue.long("number"),
        title = issue["title"].text(),
        state = state(issue),
        webUrl = issue["url"].text(),
        description = issue["body"].text(),
        labels = issue["labels"]["nodes"].seen().map { it["name"].text() },
        milestone = issue["milestone"]["title"].text().ifEmpty { null },
        milestoneDueDate = day(issue["milestone"]["dueOn"]),
        assignees = issue["assignees"]["nodes"].seen().map { it["login"].text() },
        assigneeNames = displayedNames(issue["assignees"]["nodes"].seen().map { it["login"].text() to it["name"].text() }),
        author = issue["author"]["login"].text().ifEmpty { null },
        createdAt = issue["createdAt"].text().ifEmpty { null },
        updatedAt = issue["updatedAt"].text().ifEmpty { null },
        closedAt = issue["closedAt"].text().ifEmpty { null },
        commentCount = issue["comments"].long("totalCount").toInt(),
        projectId = issue["repository"].long("fullDatabaseId"),
        notDelivered = notDelivered(state(issue), issue["stateReason"]),
    )

    /** A reopened issue has a [reason] too, and is open. */
    private fun notDelivered(state: WorkItemState, reason: JsonElement?) = state == WorkItemState.CLOSED && reason.text().uppercase() in setOf("NOT_PLANNED", "DUPLICATE")

    private fun label(label: JsonElement?) = Label(0, label["name"].text(), "#" + label["color"].text(), projectLabel = true)

    /** A milestone, whose [due] date and [address] a query and a write name otherwise. */
    private fun milestone(milestone: JsonElement?, due: String, address: String) = Milestone(
        milestone.long("number"), milestone["title"].text(), !milestone["state"].text().equals("closed", ignoreCase = true), null, day(milestone[due]), milestone["description"].text(), milestone[address].text(),
    )

    private fun familyItem(issue: JsonElement?) =
        FamilyItem(issue.long("number"), issue["title"].text(), issue["body"].text(), state(issue), written(issue["comments"]["nodes"].seen()))

    /** The comments that people wrote, oldest first: those of the bots are left out (R37). */
    private fun written(comments: List<JsonElement>): List<HumanComment> = comments.filter { it["author"]["__typename"].text() != "Bot" }
        .sortedBy { it["createdAt"].text() }
        .map { HumanComment(it["author"]["name"].text().ifEmpty { it["author"]["login"].text() }, it["body"].text(), it["createdAt"].text()) }

    private fun state(issue: JsonElement?): WorkItemState = when (val state = issue["state"].text().uppercase()) {
        "OPEN" -> WorkItemState.OPEN
        "CLOSED" -> WorkItemState.CLOSED
        else -> throw unexpected("state $state of work item #${issue["number"].text()}")
    }

    /** GitHub gives the due date of a milestone as an instant of that day. */
    private fun day(instant: JsonElement?): String? = instant.text().take(10).ifEmpty { null }

    private fun JsonElement?.sameRepository(other: JsonElement?) = this is JsonObject && this["repository"]["fullDatabaseId"].text() == other["repository"]["fullDatabaseId"].text()

    /** The nodes of a list, without the empty places of those that the token may not see (R35). */
    private fun JsonElement?.seen(): List<JsonElement> = list().filterIsInstance<JsonObject>()

    private fun JsonElement?.long(key: String): Long = this[key].text().toLongOrNull() ?: throw unexpected("no $key")

    /**
     * Every node of [connection], of the repository or of its issue [item], page after page: more than [maxPages] is the
     * error naming [bound]. An entry the token may not see fails the read: a shorter list would pass for the whole one,
     * and a refresh would drop the rest of the cache (R35).
     */
    private suspend fun nodes(document: String, connection: String, maxPages: Int, bound: String, item: Long? = null, from: String? = null): List<JsonElement> {
        val nodes = mutableListOf<JsonElement>()
        var after = from
        repeat(maxPages) {
            val page = query(document, item, after, listOf(connection), whole = true)[connection]
            nodes += page["nodes"].list()
            after = page["pageInfo"]["endCursor"].text().takeIf { it.isNotEmpty() && page["pageInfo"]["hasNextPage"].text() == "true" } ?: return nodes
        }
        throw TrackerException(TrackerError.TooMany(bound))
    }

    /**
     * The repository as [document] asks it, or its issue [item] when it names one; every failure is an error of R35. The
     * [lists] must be in the answer, and [whole], without the empty places of what the token may not see. Another [project] is asked for a link to it (R44).
     */
    private suspend fun query(document: String, item: Long? = null, after: String? = null, lists: List<String> = emptyList(), whole: Boolean = false, project: String = this.project): JsonObject {
        val body = buildJsonObject {
            put("query", document)
            putJsonObject("variables") {
                put("owner", project.substringBefore('/'))
                put("name", project.substringAfter('/'))
                item?.let { put("number", it) }
                after?.let { put("after", it) }
            }
        }
        val (response, text) = answer(reader, HttpMethod.Post, queryUrl, body)
        fun failed(reason: TrackerError) = TrackerException(reason, ErrorDescription.Http.of(response.status.value, queryUrl, text))
        val answer = parsed(reader, text)
        val errors = answer["errors"].list()
        if (errors.any { it["type"].text().startsWith("RATE_LIMIT") }) throw failed(TrackerError.LimitReached(response.waitSeconds()))
        errors.firstOrNull { it["type"].text() !in UNSEEN }?.let { throw unexpected("the query endpoint answered: ${it["message"].text()}") }
        val denied = errors.any { it["type"].text() == "FORBIDDEN" }
        val repository = answer["data"]["repository"] as? JsonObject ?: throw when {
            errors.isEmpty() -> unexpected("no repository")
            denied -> failed(TrackerError.AccessDenied(project))
            else -> failed(TrackerError.ProjectNotFound(project))
        }
        val asked = if (item == null) repository else repository["issue"] as? JsonObject ?: throw failed(if (denied) TrackerError.AccessDenied(project) else TrackerError.WorkItemNotFound(item))
        val unread = lists.firstOrNull { list -> (asked[list]["nodes"] as? JsonArray).let { it == null || whole && it.any { node -> node !is JsonObject } } }
        if (unread != null) throw if (denied) failed(TrackerError.AccessDenied(project)) else unexpected("$unread is not whole")
        return asked
    }

    /** Sends one request with the token, by [client]; answers what GitHub answered and its text. A status outside 2xx is an error of R35, 404 being [notFound] when it is given. */
    private suspend fun answer(client: HttpClient, method: HttpMethod, url: String, body: JsonObject?, notFound: TrackerError? = null): Pair<HttpResponse, String> {
        val token = token().ifEmpty { throw TrackerException(TrackerError.NoToken()) }
        val response = client.sendOrUnreachable(host, url) {
            this.method = method
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.UserAgent, "hermes") // GitHub refuses a request without one
            if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
        }
        if (client === reader) response.allowance()?.let { allowance = it } // the writes have a limit of their own
        val status = response.status.value
        val text = response.bodyAsText()
        if (status in 200..299) return response to text
        val reason = when {
            status == 401 -> TrackerError.TokenRefused()
            // The limit may come as a refusal of access: its headers or its message tell them apart.
            status == 429 || status == 403 && (response.waitSeconds() != null || "rate limit" in text) -> TrackerError.LimitReached(response.waitSeconds())
            status == 403 -> TrackerError.AccessDenied(project)
            status == 404 && notFound != null -> notFound
            status in 300..399 -> TrackerError.Redirection(response.headers[HttpHeaders.Location] ?: "no address")
            else -> TrackerError.HttpStatus(status)
        }
        throw TrackerException(reason, ErrorDescription.Http.of(status, url, text))
    }

    private fun parsed(client: HttpClient, text: String): JsonObject =
        client.decoded(text) { Json.parseToJsonElement(it) } as? JsonObject ?: throw unexpected("not an object")

    /** How long GitHub asks to wait: said outright, or until the hour's count starts again when nothing is left of it. */
    private fun HttpResponse.waitSeconds(): Long? = headers[HttpHeaders.RetryAfter]?.toLongOrNull()
        ?: headers["x-ratelimit-reset"]?.toLongOrNull()?.takeIf { headers["x-ratelimit-remaining"] == "0" }?.let(::secondsUntil)

    private fun unexpected(detail: String) = TrackerException(TrackerError.UnexpectedAnswer(detail))

    companion object {
        /**
         * The link to an issue of one of [projects] in a text, the number in its first group: that of another repository
         * is not one (R34). The path of the repository stands before the match, where the mentions read it.
         */
        fun workItemLink(projects: Collection<String>): Regex =
            Regex("(?<=/(?:${projects.joinToString("|") { Regex.escape(it) }}))/issues/(\\d+)", RegexOption.IGNORE_CASE)

        /** The references to the files of an issue, which the description guard keeps (guards § Business rules): those that GitHub writes today, then the older ones. */
        val ATTACHMENTS: List<Regex> = listOf(Regex("(?:/user-attachments/(?:assets|files)/|/(?:assets|files)/\\d+/|user-images\\.githubusercontent\\.com/)[^\\s)\"'>\\]]+"))

        /** The errors of an answer whose rest is kept: what the token may not see is empty in it. */
        private val UNSEEN = setOf("NOT_FOUND", "FORBIDDEN")

        private const val ITEM_PAGES = 100
        private const val EVENT_PAGES = 20

        /** The work items of one query of [histories] (R55). */
        private const val BATCH = 50
        private const val ITEM_BOUND = "10,000 work items"

        /** The comments that [LAST_COMMENTS] asks of each issue. */
        private const val LAST = 20

        private val LINK_TYPES = listOf("relatesTo" to LinkType.RELATES_TO, "blocking" to LinkType.BLOCKS, "blockedBy" to LinkType.IS_BLOCKED_BY)

        /** A query named [name] of the page after `$after` of a list of the repository. */
        private fun listQuery(name: String, list: String, node: String) =
            "query $name(\$owner: String!, \$name: String!, \$after: String) { repository(owner: \$owner, name: \$name) { " +
                "$list { pageInfo { hasNextPage endCursor } nodes { $node } } } }"

        /** A query named [name] of the issue `$number`, with the variable `$after` when it reads a list page after page. */
        private fun issueQuery(name: String, fields: String) =
            "query $name(\$owner: String!, \$name: String!, \$number: Int!${if ("\$after" in fields) ", \$after: String" else ""}) { " +
                "repository(owner: \$owner, name: \$name) { issue(number: \$number) { $fields } } }"

        private fun issues(name: String, node: String) = listQuery(name, "issues(first: 100, after: \$after, orderBy: {field: CREATED_AT, direction: ASC})", node)

        private const val HOME = "repository { fullDatabaseId }"
        private const val ITEM_FIELDS = "number title state stateReason url body createdAt updatedAt closedAt author { login } assignees(first: 20) { nodes { login name } } " +
            "labels(first: 100) { nodes { name } } milestone { title dueOn } comments { totalCount } $HOME"
        private const val COMMENT = "body createdAt author { __typename login ... on User { name } }"
        private const val FAMILY_FIELDS = "number title state body $HOME comments(first: 100) { nodes { $COMMENT } }"

        private val ITEMS = issues("Items", ITEM_FIELDS)
        private val ITEM = issueQuery("Item", ITEM_FIELDS)
        private val IDENTIFIER = issueQuery("Identifier", "fullDatabaseId")
        private val LABELS = listQuery("Labels", "labels(first: 100, after: \$after)", "name color")
        private val MILESTONES = listQuery("Milestones", "milestones(first: 100, after: \$after, orderBy: {field: NUMBER, direction: ASC})", "number title state dueOn description url")
        private val MEMBERS = listQuery("Members", "assignableUsers(first: 100, after: \$after)", "databaseId login name")
        private val LINKS = issueQuery(
            "Links", LINK_TYPES.joinToString(" ") { (connection, _) -> "$connection(first: 100) { pageInfo { hasNextPage } nodes { number fullDatabaseId $HOME } }" },
        )
        /** The events of one kind: their types, the objects of the answer and the field that names what was added or removed. */
        private class Kind(val types: String, val events: List<String>, val field: String)

        private val LABEL_TYPES = Kind("LABELED_EVENT, UNLABELED_EVENT", listOf("LabeledEvent", "UnlabeledEvent"), "label { name }")
        private val MILESTONE_TYPES = Kind("MILESTONED_EVENT, DEMILESTONED_EVENT", listOf("MilestonedEvent", "DemilestonedEvent"), "milestoneTitle")

        private val LABEL_EVENTS = events("LabelEvents", LABEL_TYPES)
        private val MILESTONE_EVENTS = events("MilestoneEvents", MILESTONE_TYPES)

        /** A page of the events of [kind] of an issue, [after] naming the variable of the page it follows. */
        private fun timeline(kind: Kind, after: String = "") = "timelineItems(first: 100, ${after}itemTypes: [${kind.types}]) { pageInfo { hasNextPage endCursor } nodes { __typename " +
            kind.events.joinToString(" ") { "... on $it { createdAt ${kind.field} }" } + " } }"
        private val HIERARCHY = issues("Hierarchy", "number title state url $HOME parent { number $HOME }")
        private val NATIVE_LINKS = issues(
            "NativeLinks", "number parent { title state url } " + listOf("blockedBy", "blocking").joinToString(" ") { "$it(first: 100) { pageInfo { hasNextPage } nodes { title state url } }" },
        )
        private val LAST_COMMENTS = issues("LastComments", "number comments(last: $LAST) { nodes { $COMMENT } }")
        private val COMMENTS = issueQuery("Comments", "comments(first: 100, after: \$after) { pageInfo { hasNextPage endCursor } nodes { body } }")
        private val FAMILY = issueQuery("Family", "$FAMILY_FIELDS subIssues(first: 100) { pageInfo { hasNextPage } nodes { $FAMILY_FIELDS } }")

        private fun events(name: String, kind: Kind) = issueQuery(name, timeline(kind, "after: \$after, "))
    }
}
