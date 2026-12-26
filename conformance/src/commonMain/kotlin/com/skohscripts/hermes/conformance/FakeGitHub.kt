package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** The work item [number] of [project], `owner/repository`, as the links, the parents and the comments of [FakeGitHub] name it. */
data class GitHubIssue(val project: String, val number: Long)

/**
 * The synthetic GitHub (providers § Design): answers the queries of the GitHub connector by their name, over an
 * in-memory state, only to [token]. An issue is answered with every field the queries read, whatever the query asks. A
 * pure handler, like [FakeGitLab]: tests call it directly or through Ktor's MockEngine.
 */
class FakeGitHub(private val token: String) {
    private class Repository(val id: Long, val items: Map<Long, WorkItem>, val milestones: List<Milestone>, val members: List<Member>, val labels: List<Label>)

    private val repositories = LinkedHashMap<String, Repository>()
    private val pullRequests = mutableSetOf<GitHubIssue>()
    private val links = mutableListOf<Triple<GitHubIssue, LinkType, GitHubIssue>>()
    private val parents = mutableMapOf<GitHubIssue, GitHubIssue>()
    private val reasons = mutableMapOf<GitHubIssue, String>()
    private val comments = mutableMapOf<GitHubIssue, List<Pair<HumanComment, Boolean>>>()
    private val events = mutableMapOf<Pair<GitHubIssue, String>, List<HistoryEvent>>()

    /** Set by a test to make every request fail one way; null answers normally. */
    var fault: Fault? = null

    /** The names of the queries answered, in order. */
    val queries = mutableListOf<String>()

    /** Adds or replaces the repository [project], of number [id], and its issues, oldest first. */
    fun addRepository(
        project: String, id: Long, items: List<WorkItem>, milestones: List<Milestone> = emptyList(), members: List<Member> = emptyList(), labels: List<Label> = emptyList(),
    ) {
        repositories[project] = Repository(id, items.associateBy { it.number }, milestones, members, labels)
    }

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

    /** Answers a request: [authorization] is its `Authorization` header, [body] the JSON of the query and its variables. */
    fun handle(method: String, path: String, authorization: String?, body: String?): FakeResponse {
        if (authorization != "Bearer $token") return FakeResponse(401, body = """{"message":"Bad credentials"}""")
        when (val fault = fault) {
            is Fault.Status -> return FakeResponse(fault.code, body = """{"message":"${fault.code}"}""")
            is Fault.Body -> return FakeResponse(200, body = fault.text)
            is Fault.Redirect -> return FakeResponse(302, mapOf("Location" to fault.location))
            Fault.EndlessPages, null -> {}
        }
        if (method != "POST" || !path.endsWith("/graphql")) return FakeResponse(404, body = """{"message":"Not Found"}""")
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
        val answer = when (name) {
            "Items", "Hierarchy", "LastComments" -> list("issues", issues())
            "Labels" -> list("labels", repository.labels.map { label -> buildJsonObject { put("name", label.name); put("color", label.color.orEmpty().removePrefix("#")) } })
            "Milestones" -> list("milestones", repository.milestones.map(::milestone))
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
        fun login(name: String) = buildJsonObject { put("__typename", "User"); put("login", name) }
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

    private fun milestone(milestone: Milestone) = buildJsonObject {
        put("number", milestone.id)
        put("title", milestone.title)
        put("state", if (milestone.open) "OPEN" else "CLOSED")
        put("dueOn", milestone.dueDate?.let { "${it}T00:00:00Z" })
        put("description", milestone.description)
        put("url", milestone.webUrl)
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

    private fun failed(type: String, message: String, data: JsonObject? = null) = FakeResponse(
        200,
        body = buildJsonObject {
            data?.let { put("data", it) }
            putJsonArray("errors") { addJsonObject { put("type", type); put("message", message) } }
        }.toString(),
    )

    private companion object {
        val NAME = Regex("^query (\\w+)\\(")
        val CONNECTIONS = listOf("relatesTo" to LinkType.RELATES_TO, "blocking" to LinkType.BLOCKS, "blockedBy" to LinkType.IS_BLOCKED_BY)
        val OTHER_SIDE = mapOf(LinkType.RELATES_TO to LinkType.RELATES_TO, LinkType.BLOCKS to LinkType.IS_BLOCKED_BY, LinkType.IS_BLOCKED_BY to LinkType.BLOCKS)
    }
}
