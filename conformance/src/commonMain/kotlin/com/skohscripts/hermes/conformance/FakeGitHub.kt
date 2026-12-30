package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import io.ktor.http.decodeURLPart
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** The work item [number] of [project], `owner/repository`, as the links, the parents and the comments of [FakeGitHub] name it. */
data class GitHubIssue(val project: String, val number: Long)

/**
 * The synthetic GitHub (providers § Design): answers the queries of the GitHub connector by their name, over an
 * in-memory state, only to [token], and applies its writes as GitHub was seen to (providers § Decisions). An issue is
 * answered with every field the queries read, whatever the query asks. A pure handler, like [FakeGitLab]: tests call it
 * directly or through Ktor's MockEngine.
 */
class FakeGitHub(private val token: String) {
    private class Repository(val id: Long, val items: MutableMap<Long, WorkItem>, val milestones: MutableList<Milestone>, val members: List<Member>, val labels: MutableList<Label>)

    private val repositories = LinkedHashMap<String, Repository>()
    private val pullRequests = mutableSetOf<GitHubIssue>()
    private val links = mutableListOf<Triple<GitHubIssue, LinkType, GitHubIssue>>()
    private val parents = mutableMapOf<GitHubIssue, GitHubIssue>()
    private val reasons = mutableMapOf<GitHubIssue, String>()
    private val comments = mutableMapOf<GitHubIssue, List<Pair<HumanComment, Boolean>>>()
    private val events = mutableMapOf<Pair<GitHubIssue, String>, List<HistoryEvent>>()

    /** Set by a test to make every request fail one way; null answers normally. */
    var fault: Fault? = null

    /** The work items that a query of several may name at most: one more and it is refused as too heavy (providers R56). */
    var heaviest = Int.MAX_VALUE

    /** The names of the queries answered, in order. */
    val queries = mutableListOf<String>()

    /** The writes applied, in order: method, encoded path, JSON body. */
    val writes = mutableListOf<PlannedWrite>()

    /** Whether the token may set the labels, the milestone and the assignees of an issue: GitHub leaves them as they were, without a word, when it may not. */
    var triages = true

    /** Adds or replaces the repository [project], of number [id], and its issues, oldest first. */
    fun addRepository(
        project: String, id: Long, items: List<WorkItem>, milestones: List<Milestone> = emptyList(), members: List<Member> = emptyList(), labels: List<Label> = emptyList(),
    ) {
        repositories[project] = Repository(id, items.associateByTo(LinkedHashMap()) { it.number }, milestones.toMutableList(), members, labels.toMutableList())
    }

    /** The issue [issue] as it stands. */
    fun workItem(issue: GitHubIssue): WorkItem = repositories.getValue(issue.project).items.getValue(issue.number)

    /** The names of the labels of [project] as they stand. */
    fun labels(project: String): List<String> = repositories.getValue(project).labels.map { it.name }

    /** What [issue] is linked to as they stand, each with how. */
    fun links(issue: GitHubIssue): List<Pair<LinkType, GitHubIssue>> = links.filter { it.first == issue }.map { it.second to it.third }

    /** The comments of [issue] as they stand, oldest first. */
    fun comments(issue: GitHubIssue): List<HumanComment> = comments[issue].orEmpty().map { it.first }

    /** Makes [issue] a pull request, which GitHub numbers with the issues and never answers as one. */
    fun addPullRequest(issue: GitHubIssue) {
        pullRequests += issue
    }

    /** Links [from] to [to], in the same repository or not, as `from [type] to`; the other side sees it too. */
    fun addLink(from: GitHubIssue, type: LinkType, to: GitHubIssue) {
        links += Triple(from, type, to)
        links += Triple(to, OTHER_SIDE.getValue(type), from)
    }

    fun setParent(child: GitHubIssue, parent: GitHubIssue) {
        parents[child] = parent
    }

    /** Gives [issue] its comments, oldest first, each with whether a bot wrote it. */
    fun setComments(issue: GitHubIssue, vararg comments: Pair<HumanComment, Boolean>) {
        this.comments[issue] = comments.toList()
    }

    /** Gives [issue] its history: the events of its labels and of its milestones. */
    fun setHistory(issue: GitHubIssue, labels: List<HistoryEvent> = emptyList(), milestones: List<HistoryEvent> = emptyList()) {
        events[issue to "LabelEvents"] = labels
        events[issue to "MilestoneEvents"] = milestones
    }

    /** Gives [issue] the [reason] of its state, "NOT_PLANNED", "DUPLICATE" or "REOPENED"; a closed issue without one was completed. */
    fun setReason(issue: GitHubIssue, reason: String) {
        reasons[issue] = reason
    }

    /** Answers a request: [path] is still URL-encoded, [authorization] is its `Authorization` header, [body] the JSON of the query and its variables, or of the write. */
    fun handle(method: String, path: String, authorization: String?, body: String?): FakeResponse {
        if (authorization != "Bearer $token") return FakeResponse(401, body = """{"message":"Bad credentials"}""")
        when (val fault = fault) {
            is Fault.Status -> return FakeResponse(fault.code, body = """{"message":"${fault.code}"}""")
            is Fault.Body -> return FakeResponse(200, body = fault.text)
            is Fault.Redirect -> return FakeResponse(302, mapOf("Location" to fault.location))
            Fault.EndlessPages, null -> {}
        }
        // A label may be called "graphql" too.
        if (path != "/graphql" && path != "/api/graphql") {
            val sent = body?.let { Json.parseToJsonElement(it).jsonObject }
            return written(method, path, sent ?: JsonObject(emptyMap())).also { if (it.status in 200..299) writes += PlannedWrite(method, path, sent) }
        }
        if (method != "POST") return refused(404, "Not Found")
        val asked = Json.parseToJsonElement(body.orEmpty()).jsonObject
        val name = NAME.find(asked.getValue("query").jsonPrimitive.content)?.groupValues?.get(1) ?: return failed("", "only queries are answered")
        queries += name
        val variables = asked.getValue("variables").jsonObject
        val project = "${variables.getValue("owner").jsonPrimitive.content}/${variables.getValue("name").jsonPrimitive.content}"
        val repository = repositories[project] ?: return failed("NOT_FOUND", "Could not resolve to a Repository with the name '$project'.", buildJsonObject { put("repository", JsonNull) })
        val from = (variables["after"] as? JsonPrimitive)?.intOrNull ?: 0
        fun list(connection: String, nodes: List<JsonObject>) = buildJsonObject { put(connection, page(nodes, from)) }
        fun issues() = repository.items.values.filter { GitHubIssue(project, it.number) !in pullRequests }.map { issue(project, it, deep = true) }
        val number = (variables["number"] as? JsonPrimitive)?.longOrNull
        if (name == "Histories") return histories(project, repository, asked.getValue("query").jsonPrimitive.content)
        val answer = when (name) {
            "Items", "Hierarchy", "NativeLinks", "LastComments" -> list("issues", issues())
            "Project" -> return FakeResponse(
                200, mapOf("X-OAuth-Scopes" to "read:org, repo"),
                """{"data":{"repository":{"nameWithOwner":"$project","viewerPermission":"WRITE","issues":{"totalCount":${issues().size}}}}}""",
            )
            "Labels" -> list("labels", repository.labels.map(::label))
            "Milestones" -> list("milestones", repository.milestones.map { milestone(it, "dueOn", "url", "OPEN" to "CLOSED") })
            "Members" -> list("assignableUsers", repository.members.map { member -> buildJsonObject { put("databaseId", member.id); put("login", member.username); put("name", member.name) } })
            else -> {
                val wanted = GitHubIssue(project, number!!)
                val item = repository.items[number]?.takeIf { wanted !in pullRequests }
                    ?: return failed("NOT_FOUND", "Could not resolve to an Issue with the number of $number.", buildJsonObject { putJsonObject("repository") { put("issue", JsonNull) } })
                val issue = issue(project, item, deep = true).toMutableMap()
                if (name == "Comments") issue["comments"] = page(comments[wanted].orEmpty().map(::comment), from)
                if (name.endsWith("Events")) issue["timelineItems"] = page(events[wanted to name].orEmpty().map { event(it, name) }, from)
                buildJsonObject { put("issue", JsonObject(issue)) }
            }
        }
        return FakeResponse(200, body = buildJsonObject { putJsonObject("data") { put("repository", answer) } }.toString())
    }

    /** The histories of the work items that [query] names by aliases (providers R55): data and errors together for one that is not there. */
    private fun histories(project: String, repository: Repository, query: String): FakeResponse {
        val wanted = ALIAS.findAll(query).map { it.groupValues[1].toLong() }.toList()
        if (wanted.size > heaviest) return failed("RESOURCE_LIMITS_EXCEEDED", "Resource limits for this query exceeded.")
        val missing = mutableListOf<Long>()
        val data = buildJsonObject {
            putJsonObject("repository") {
                for (number in wanted) {
                    val self = GitHubIssue(project, number)
                    if (number !in repository.items || self in pullRequests) {
                        missing += number
                        put("i$number", JsonNull)
                        continue
                    }
                    putJsonObject("i$number") {
                        for ((alias, name) in listOf("labels" to "LabelEvents", "milestones" to "MilestoneEvents")) put(alias, page(events[self to name].orEmpty().map { event(it, name) }, 0))
                        if ("comments(" in query) put("comments", page(comments[self].orEmpty().map(::comment), 0))
                    }
                }
            }
        }
        return FakeResponse(
            200,
            body = buildJsonObject {
                put("data", data)
                if (missing.isNotEmpty()) putJsonArray("errors") {
                    for (number in missing) addJsonObject { put("type", "NOT_FOUND"); put("message", "Could not resolve to an Issue with the number of $number.") }
                }
            }.toString(),
        )
    }

    /** What the REST address does of a write (providers R43, R44). */
    private fun written(method: String, path: String, sent: JsonObject): FakeResponse {
        val (route, found) = ROUTES.firstNotNullOfOrNull { (name, regex) -> regex.find(path)?.let { name to it.groupValues } } ?: return refused(404, "Not Found")
        val project = found[1]
        val repository = repositories[project] ?: return refused(404, "Not Found")
        val named = found[2].decodeURLPart()
        fun text(key: String) = (sent[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        if (route == "milestones") {
            val old = if (named.isEmpty()) null else repository.milestones.firstOrNull { it.id == named.toLong() } ?: return refused(404, "Not Found")
            if (method != (if (old == null) "POST" else "PATCH")) return refused(404, "Not Found")
            if (repository.milestones.any { it.id != old?.id && it.title == text("title") }) return refused(422, "Validation Failed")
            val changed = Milestone(
                old?.id ?: ((repository.milestones.maxOfOrNull { it.id } ?: 0) + 1),
                text("title") ?: old!!.title,
                text("state")?.let { it == "open" } ?: old?.open ?: true,
                null,
                if ("due_on" in sent) text("due_on")?.let { due ->
                    // At a creation, the first hours of a day in UTC are the day before; a change keeps the day.
                    LocalDate.parse(due.take(10)).let { if (old == null && due.substring(11, 13).toInt() < 7) it.minus(1, DateTimeUnit.DAY) else it }.toString()
                } else old?.dueDate,
                text("description") ?: old?.description.orEmpty(),
                old?.webUrl.orEmpty(),
            )
            if (old == null) repository.milestones += changed else repository.milestones[repository.milestones.indexOf(old)] = changed
            // The issues name their milestone by its title.
            if (old != null) for (item in repository.items.values.toList()) if (item.milestone == old.title) repository.items[item.number] = item.copy(milestone = changed.title, milestoneDueDate = changed.dueDate)
            return FakeResponse(if (old == null) 201 else 200, body = milestone(changed, "due_on", "html_url", "open" to "closed").toString())
        }
        if (route == "labels") {
            // GitHub finds a label whatever its case.
            fun index(name: String?) = repository.labels.indexOfFirst { it.name.equals(name, ignoreCase = true) }
            if (named.isEmpty()) {
                if (method != "POST") return refused(404, "Not Found")
                if (index(text("name")) >= 0) return refused(422, "Validation Failed")
                val created = repository.bear(text("name")!!, "#" + text("color"))
                return FakeResponse(201, body = label(created).toString())
            }
            val at = index(named)
            if (at < 0 || method !in setOf("PATCH", "DELETE")) return refused(404, "Not Found")
            val old = repository.labels[at].name
            val renamed = if (method == "PATCH") text("new_name")!! else null
            if (renamed != null && index(renamed) !in setOf(-1, at)) return refused(422, "Validation Failed")
            if (renamed == null) repository.labels.removeAt(at) else repository.labels[at] = repository.labels[at].copy(name = renamed)
            // The issues follow: they bear the new name, or the label no more.
            for (item in repository.items.values.toList()) if (old in item.labels) repository.items[item.number] = item.copy(labels = item.labels.mapNotNull { if (it == old) renamed else it })
            return if (renamed == null) FakeResponse(204, body = "") else FakeResponse(200, body = label(repository.labels[at]).toString())
        }
        val self = GitHubIssue(project, named.toLong())
        val item = repository.items[self.number] ?: return refused(404, "Not Found")
        return when ("$method $route") {
            // GitHub changes a pull request by this address too.
            "PATCH issue" -> {
                val milestone = (sent["milestone"] as? JsonPrimitive)?.longOrNull?.let { id -> repository.milestones.firstOrNull { it.id == id } ?: return refused(422, "Validation Failed") }
                val logins = sent["assignees"]?.jsonArray?.map { it.jsonPrimitive.content }
                if (logins != null && logins.any { login -> repository.members.none { it.username == login } }) return refused(422, "Validation Failed")
                var changed = item.copy(description = text("body") ?: item.description)
                if (triages) {
                    // A label that the repository lacks is created, in grey.
                    sent["labels"]?.jsonArray?.map { it.jsonPrimitive.content }?.let { names -> changed = changed.copy(labels = names.map { name -> repository.bear(name, "#ededed").name }) }
                    if ("milestone" in sent) changed = changed.copy(milestone = milestone?.title, milestoneDueDate = milestone?.dueDate)
                    logins?.let { changed = changed.copy(assignees = it) }
                }
                text("state")?.let { state ->
                    val open = state == "open"
                    if (open != (item.state == WorkItemState.OPEN)) if (open) reasons[self] = "REOPENED" else reasons -= self
                    changed = changed.opened(open)
                }
                repository.items[self.number] = changed
                FakeResponse(200, body = written(self, changed).toString())
            }
            "POST blocked_by" -> {
                val blocker = sent.getValue("issue_id").jsonPrimitive.long.let { id -> repositories.flatMap { (name, one) -> one.items.keys.map { GitHubIssue(name, it) } }.firstOrNull { databaseId(it) == id } }
                    ?: return refused(404, "Not Found")
                if (links(self).any { it.second == blocker && it.first != LinkType.RELATES_TO }) return refused(422, "Validation failed")
                addLink(self, LinkType.IS_BLOCKED_BY, blocker)
                FakeResponse(201, body = written(self, item).toString())
            }
            // Removing a link that is not there is no error.
            "DELETE blocked_by" -> {
                fun named(issue: GitHubIssue) = issue.project in repositories && databaseId(issue) == found[3].toLong()
                links.removeAll { (one, type, other) -> one == self && type == LinkType.IS_BLOCKED_BY && named(other) || other == self && type == LinkType.BLOCKS && named(one) }
                FakeResponse(200, body = written(self, item).toString())
            }
            "POST comments" -> {
                comments[self] = comments[self].orEmpty() + (HumanComment("Token", text("body").orEmpty(), "2026-12-27T12:00:00Z") to false)
                FakeResponse(201, body = "{}")
            }
            else -> refused(404, "Not Found")
        }
    }

    /** The label [name] of this repository, created in [color] when it has none of that name. */
    private fun Repository.bear(name: String, color: String): Label =
        labels.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: Label(0, name, color, true).also { labels += it }

    /** The issue [item], as the REST address answers it: other names and other cases than the query endpoint's. */
    private fun written(self: GitHubIssue, item: WorkItem) = buildJsonObject {
        val query = issue(self.project, item)
        put("id", databaseId(self))
        put("number", item.number)
        put("title", item.title)
        put("state", if (item.state == WorkItemState.CLOSED) "closed" else "open")
        put("state_reason", query["stateReason"]?.let { (it as? JsonPrimitive)?.takeIf { reason -> reason !is JsonNull }?.content?.lowercase() })
        put("html_url", item.webUrl)
        put("body", item.description.ifEmpty { null })
        put("created_at", item.createdAt)
        put("updated_at", item.updatedAt)
        put("closed_at", item.closedAt)
        put("comments", maxOf(item.commentCount, comments[self].orEmpty().size))
        putJsonArray("labels") { for (name in item.labels) addJsonObject { put("name", name) } }
        putJsonArray("assignees") { for (name in item.assignees) addJsonObject { put("login", name) } }
        val milestone = repositories.getValue(self.project).milestones.firstOrNull { it.title == item.milestone }
        put("milestone", milestone?.let { milestone(it, "due_on", "html_url", "open" to "closed") } ?: JsonNull)
    }

    /** The page of 100 [nodes] after the first [from], whose cursor is the count of the nodes given. */
    private fun page(nodes: List<JsonObject>, from: Int): JsonObject {
        val to = minOf(from + 100, nodes.size)
        return buildJsonObject {
            putJsonObject("pageInfo") { put("hasNextPage", to < nodes.size || fault == Fault.EndlessPages); put("endCursor", "$to") }
            putJsonArray("nodes") { for (node in nodes.subList(minOf(from, nodes.size), to)) add(node) }
        }
    }

    /** The issue [item] of [project]; [deep] gives its links, its parent and its sub-issues too, which name other issues. */
    private fun issue(project: String, item: WorkItem, deep: Boolean = false): JsonObject {
        val self = GitHubIssue(project, item.number)
        // The address is what a connector must leave alone (product R32).
        fun login(name: String) = buildJsonObject { put("__typename", "User"); put("login", name); put("name", item.assigneeNames[name]); put("email", "$name@people.example.org") }
        return buildJsonObject {
            put("number", item.number)
            put("fullDatabaseId", "${databaseId(self)}") // a big number, which GitHub writes as a text
            put("title", item.title)
            put("state", if (item.state == WorkItemState.CLOSED) "CLOSED" else "OPEN")
            put("stateReason", reasons[self] ?: if (item.state == WorkItemState.CLOSED) "COMPLETED" else null)
            put("url", item.webUrl)
            put("body", item.description)
            put("createdAt", item.createdAt)
            put("updatedAt", item.updatedAt)
            put("closedAt", item.closedAt)
            put("author", item.author?.let(::login) ?: JsonNull)
            putJsonObject("repository") { put("fullDatabaseId", "${repositories.getValue(project).id}") }
            putJsonObject("assignees") { putJsonArray("nodes") { for (name in item.assignees) add(login(name)) } }
            putJsonObject("labels") { putJsonArray("nodes") { for (name in item.labels) addJsonObject { put("name", name) } } }
            if (item.milestone == null) put("milestone", JsonNull) else putJsonObject("milestone") { put("title", item.milestone); put("dueOn", item.milestoneDueDate?.let { "${it}T00:00:00Z" }) }
            val written = comments[self].orEmpty()
            putJsonObject("comments") {
                put("totalCount", maxOf(item.commentCount, written.size))
                putJsonArray("nodes") { for (one in written.takeLast(20)) add(comment(one)) }
            }
            if (!deep) return@buildJsonObject
            put("parent", parents[self]?.let(::known) ?: JsonNull)
            put("subIssues", page(parents.filterValues { it == self }.keys.map { known(it) }.filterIsInstance<JsonObject>(), 0))
            for ((connection, type) in CONNECTIONS) {
                putJsonObject(connection) {
                    putJsonObject("pageInfo") { put("hasNextPage", fault == Fault.EndlessPages) }
                    put("nodes", JsonArray(links.filter { it.first == self && it.second == type }.map { known(it.third) }))
                }
            }
        }
    }

    /** The issue [wanted] as another one names it: an empty place when it is in no repository known here, as for one the token may not see. */
    private fun known(wanted: GitHubIssue) = repositories[wanted.project]?.items?.get(wanted.number)?.let { issue(wanted.project, it) } ?: JsonNull

    private fun databaseId(issue: GitHubIssue) = repositories.getValue(issue.project).id * 10_000_000 + issue.number

    /** A milestone as the query endpoint or the REST address answers it: they name its [due] date, its [address] and its two [states] otherwise. */
    private fun milestone(milestone: Milestone, due: String, address: String, states: Pair<String, String>) = buildJsonObject {
        put("number", milestone.id)
        put("title", milestone.title)
        put("state", if (milestone.open) states.first else states.second)
        put(due, milestone.dueDate?.let { "${it}T00:00:00Z" })
        put("description", milestone.description)
        put(address, milestone.webUrl)
    }

    private fun label(label: Label) = buildJsonObject {
        put("name", label.name)
        put("color", label.color.orEmpty().removePrefix("#"))
    }

    private fun comment(comment: Pair<HumanComment, Boolean>) = buildJsonObject {
        put("body", comment.first.body)
        put("createdAt", comment.first.createdAt)
        // A deleted account has no author.
        if (comment.first.author.isEmpty()) put("author", JsonNull) else putJsonObject("author") {
            put("__typename", if (comment.second) "Bot" else "User")
            put("login", comment.first.author.lowercase())
            if (!comment.second) put("name", comment.first.author)
        }
    }

    private fun event(event: HistoryEvent, name: String) = buildJsonObject {
        val kind = if (name == "LabelEvents") "Labeled" to "Unlabeled" else "Milestoned" to "Demilestoned"
        put("__typename", (if (event.added) kind.first else kind.second) + "Event")
        put("createdAt", event.createdAt)
        if (name == "LabelEvents") putJsonObject("label") { put("name", event.name) } else put("milestoneTitle", event.name)
    }

    private fun refused(status: Int, message: String) = FakeResponse(status, body = """{"message":"$message"}""")

    private fun failed(type: String, message: String, data: JsonObject? = null) = FakeResponse(
        200,
        body = buildJsonObject {
            data?.let { put("data", it) }
            putJsonArray("errors") { addJsonObject { put("type", type); put("message", message) } }
        }.toString(),
    )

    private companion object {
        val NAME = Regex("^query (\\w+)\\(")

        /** The work items that a query of several names. */
        val ALIAS = Regex("i\\d+: issue\\(number: (\\d+)\\)")

        /** The writes, by what they are sent to: the repository, then what is named, then the link to remove. */
        val ROUTES = listOf(
            "issue" to Regex("/repos/([^/]+/[^/]+)/issues/(\\d+)$"),
            "blocked_by" to Regex("/repos/([^/]+/[^/]+)/issues/(\\d+)/dependencies/blocked_by(?:/(\\d+))?$"),
            "comments" to Regex("/repos/([^/]+/[^/]+)/issues/(\\d+)/comments$"),
            "milestones" to Regex("/repos/([^/]+/[^/]+)/milestones(?:/(\\d+))?$"),
            "labels" to Regex("/repos/([^/]+/[^/]+)/labels(?:/([^/]+))?$"),
        )
        val CONNECTIONS = listOf("relatesTo" to LinkType.RELATES_TO, "blocking" to LinkType.BLOCKS, "blockedBy" to LinkType.IS_BLOCKED_BY)
        val OTHER_SIDE = mapOf(LinkType.RELATES_TO to LinkType.RELATES_TO, LinkType.BLOCKS to LinkType.IS_BLOCKED_BY, LinkType.IS_BLOCKED_BY to LinkType.BLOCKS)
    }
}
