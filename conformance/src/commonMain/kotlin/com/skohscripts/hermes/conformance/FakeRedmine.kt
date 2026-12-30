package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A change of the attribute [name] of an issue of the synthetic Redmine, from an identifier to another, as its journal says it. */
data class RedmineChange(val at: String, val name: String, val old: Long?, val new: Long?)

/** An issue of a project of the synthetic Redmine, whose [status], [priority], [type] and [version] are identifiers of its lists. */
data class RedmineIssue(
    val id: Long, val subject: String, val updatedOn: String, val project: Long = 1, val description: String = "", val status: Long = 1, val priority: Long = 2, val type: Long = 1,
    val category: String? = null, val version: Long? = null, val author: String = "Ana Martin", val assignee: String? = null, val parent: Long? = null,
    val createdOn: String = updatedOn, val closedOn: String? = null, val dueDate: String? = null, val changes: List<RedmineChange> = emptyList(),
)

/** A relation of the synthetic Redmine, of a [type] that it names: `relates`, `blocks`, `duplicates`, `precedes`. */
data class RedmineRelation(val from: Long, val to: Long, val type: String = "relates")

/** A version of a [project] of the synthetic Redmine. */
data class RedmineVersion(val id: Long, val name: String, val project: Long = 1, val dueDate: String? = null, val status: String = "open")

/**
 * The synthetic Redmine (providers R23): answers the reads of a request, the list of the issues of a project, the change of a description and a
 * new relation the way Redmine does, over an in-memory state, only to [apiKey]. A pure handler, like [FakeGitLab]: tests call it directly or through Ktor's MockEngine.
 */
class FakeRedmine(private val apiKey: String) {
    private val requests = mutableMapOf<Long, Request>()

    /** The projects by number, each with its name in the addresses and the number of the one it is under. */
    private val projects = mutableMapOf<Long, Pair<String, Long?>>()
    private val issues = mutableMapOf<Long, RedmineIssue>()
    private var listed: List<RedmineIssue>? = null
    val versions = mutableListOf<RedmineVersion>()

    /** The relations between the issues; one more moves the time of no issue, as nothing says that it does. */
    val relations = mutableListOf<RedmineRelation>()

    /** The statuses by number, each with whether it closes an issue. */
    val statuses = mutableMapOf(1L to ("New" to false), 2L to ("In progress" to false), 3L to ("Closed" to true), 4L to ("Rejected" to true))
    private val priorities = mapOf(1L to "Low", 2L to "Normal", 3L to "High")
    private val types = mapOf(1L to "Bug", 2L to "Feature")

    /** The addresses of the lists read, in their order, each with its query. */
    val lists = mutableListOf<String>()
    private val children = mutableMapOf<Long, MutableList<Long>>()

    /** Set by a test to make every request fail one way; null answers normally. */
    var fault: Fault? = null

    /** Every request, whatever its method and its key: a tracker that must be asked nothing has 0 (settings R17). */
    var received: Int = 0
        private set

    // shortcut: not atomic, enough for tests that send one request at a time; make it atomic if a test reads concurrently.
    /** Requests with a method other than GET, accepted or not: a connector that only reads must never send one. */
    var writeAttempts: Int = 0
        private set

    /** The description of request [id] as it stands. */
    fun description(id: Long): String = requests[id]?.description ?: issues.getValue(id).description

    /** Adds or replaces [request], as a sub-request of [parent] when given. */
    fun addRequest(request: Request, parent: Long? = null) {
        requests[request.id] = request
        if (parent != null) children.getOrPut(parent) { mutableListOf() } += request.id
    }

    /** Adds the project [name] of that [number], under the project [parent] when given. */
    fun addProject(name: String, number: Long = 1, parent: Long? = null) {
        projects[number] = name to parent
    }

    /** Adds or replaces an issue of a project. */
    fun put(issue: RedmineIssue) {
        issues[issue.id] = issue
        listed = null
    }

    fun delete(id: Long) {
        issues.remove(id)
        listed = null
    }

    /** Answers a request: [query] holds its decoded parameters, [key] its `X-Redmine-API-Key` header, [body] its text. */
    fun handle(method: String, path: String, query: Map<String, String>, key: String?, body: String? = null): FakeResponse {
        received++
        if (method != "GET") writeAttempts++
        if (key != apiKey) return FakeResponse(401)
        when (val fault = fault) {
            is Fault.Status -> return FakeResponse(fault.code, body = """{"errors":["${fault.code}"]}""")
            is Fault.Body -> return FakeResponse(200, body = fault.text)
            is Fault.Redirect -> return FakeResponse(302, mapOf("Location" to fault.location))
            Fault.EndlessPages, null -> {}
        }
        if (method == "POST") return relate(path, body)
        if (method != "GET" && method != "PUT") return FakeResponse(405)
        if (method == "GET" && projects.isNotEmpty()) list(if (path.startsWith("/tracker/")) path.removePrefix("/tracker") else path, query)?.let { return it }
        // Without a project of its own, one is known by the name of the batch of its requests in what an address may hold (settings R20).
        PROJECT.find(path)?.let { found ->
            val held = requests.values.filter { it.batch.lowercase().replace(' ', '-') == found.groupValues[1] }
            val name = held.firstOrNull()?.batch ?: return FakeResponse(404)
            return FakeResponse(200, body = if (found.groupValues[2].isEmpty()) """{"project":{"id":1,"name":"$name"}}""" else """{"issues":[],"total_count":${held.size}}""")
        }
        if (path.endsWith("/issues.json")) return FakeResponse(200, body = """{"issues":[],"total_count":${requests.size}}""")
        val asked = ISSUE.find(path)?.let { it.groupValues[1].toLong() }
        if (method == "PUT") {
            if (asked !in requests && asked !in issues) return FakeResponse(404)
            val change = (Json.parseToJsonElement(body.orEmpty()) as? JsonObject)?.get("issue") as? JsonObject
            val description = change?.takeIf { it.keys == setOf("description") }?.get("description") as? JsonPrimitive ?: return FakeResponse(422)
            // As Redmine: no body, and a change of the description moves the time of the last update.
            val now = "2026-04-01T08:00:${(writeAttempts % 60).toString().padStart(2, '0')}Z"
            requests[asked]?.let { requests[it.id] = it.copy(description = description.content, updatedAt = now) }
            issues[asked]?.let { put(it.copy(description = description.content, updatedOn = now)) }
            return FakeResponse(204)
        }
        val request = requests[asked] ?: return FakeResponse(404)
        val below = children[request.id].orEmpty().takeIf { "children" in query["include"].orEmpty().split(',') }.orEmpty()
        val issue = buildJsonObject {
            put("id", request.id)
            put("project", named(request.batch))
            put("status", named(request.status))
            // Redmine leaves the version out of a request that has none.
            request.targetVersion?.let { put("fixed_version", named(it)) }
            put("subject", request.subject)
            put("description", request.description)
            put("closed_on", request.closedAt)
            put("updated_on", request.updatedAt)
            put("custom_fields", JsonArray(request.customFields.entries.mapIndexed { index, (name, value) ->
                buildJsonObject {
                    put("id", index + 1)
                    put("name", name)
                    put("value", value)
                }
            }))
            if (below.isNotEmpty()) put("children", JsonArray(below.map { id ->
                buildJsonObject {
                    put("id", id)
                    put("subject", requests.getValue(id).subject)
                }
            }))
            put("is_private", false) // a field the connector ignores
        }
        return FakeResponse(200, body = buildJsonObject { put("issue", issue) }.toString())
    }

    /** Adds a relation as Redmine does: "blocked" is kept the other way round, and two issues that a relation joins already get no other one. */
    private fun relate(path: String, body: String?): FakeResponse {
        val from = RELATIONS.find(path)?.let { it.groupValues[1].toLong() }?.takeIf { it in issues } ?: return FakeResponse(404)
        val asked = (Json.parseToJsonElement(body.orEmpty()) as? JsonObject)?.get("relation") as? JsonObject
        val to = (asked?.get("issue_to_id") as? JsonPrimitive)?.content?.toLongOrNull()
        val type = (asked?.get("relation_type") as? JsonPrimitive)?.content ?: "relates"
        if (to == null || to !in issues || relations.any { setOf(it.from, it.to) == setOf(from, to) }) return FakeResponse(422, body = """{"errors":["Related task is invalid"]}""")
        relations += if (type == "blocked") RedmineRelation(to, from, "blocks") else RedmineRelation(from, to, type)
        return FakeResponse(201, body = buildJsonObject { put("relation", json(relations.lastIndex)) }.toString())
    }

    private fun json(relation: Int) = buildJsonObject {
        put("id", relation + 1)
        put("issue_id", relations[relation].from)
        put("issue_to_id", relations[relation].to)
        put("relation_type", relations[relation].type)
        put("delay", null as String?)
    }

    private fun named(name: String, id: Long = 1) = buildJsonObject {
        put("id", id)
        put("name", name)
    }

    /** What Redmine answers of its projects, of its lists and of the issues of a project; `null` for another address. */
    private fun list(path: String, query: Map<String, String>): FakeResponse? {
        fun answer(key: String, all: List<JsonObject>, more: JsonObjectBuilder.() -> Unit = {}) = FakeResponse(200, body = buildJsonObject {
            put(key, JsonArray(all))
            more()
        }.toString())
        ISSUE.find(path)?.let { found ->
            val issue = issues[found.groupValues[1].toLong()] ?: return null
            return FakeResponse(200, body = buildJsonObject { put("issue", json(issue, journals = "journals" in query["include"].orEmpty().split(','), related = "relations" in query["include"].orEmpty().split(','))) }.toString())
        }
        lists += path + query.entries.joinToString("&", "?") { "${it.key}=${it.value}" }.takeIf { query.isNotEmpty() }.orEmpty()
        return when {
            path == "/issue_statuses.json" -> answer("issue_statuses", statuses.map { (id, one) -> JsonObject(named(one.first, id) + ("is_closed" to JsonPrimitive(one.second))) })
            path == "/enumerations/issue_priorities.json" -> answer("issue_priorities", priorities.map { (id, name) -> named(name, id) })
            path == "/trackers.json" -> answer("trackers", types.map { (id, name) -> named(name, id) })
            path == "/issues.json" -> {
                // It wants the number of the project, never its name; without one, it gives those of every project.
                val asked = query["project_id"]
                val project = asked?.let { given -> given.toLongOrNull()?.takeIf { it in projects } ?: return FakeResponse(404) }
                val under = generateSequence(setOfNotNull(project)) { above -> projects.filterValues { it.second in above }.keys.ifEmpty { null } }.flatten().toSet()
                val among = if (project == null) projects.keys else if (query["subproject_id"] == "!*") setOf(project) else under
                val since = query["updated_on"]?.removePrefix(">=")
                if (query["sort"] !in listOf(null, "updated_on,id")) return FakeResponse(422)
                val sorted = listed ?: issues.values.sortedWith(compareBy({ it.updatedOn }, { it.id })).also { listed = it }
                val found = sorted.filter { it.project in among && (query["status_id"] == "*" || !statuses.getValue(it.status).second) && (since == null || it.updatedOn >= since) }
                val offset = query["offset"]?.toInt() ?: 0
                val limit = minOf(query["limit"]?.toInt() ?: 25, 100)
                answer("issues", found.drop(offset).take(limit).map { json(it, related = query["include"] == "relations") }) {
                    put("total_count", found.size)
                    put("offset", offset)
                    put("limit", limit)
                }
            }
            else -> {
                val (name, rest) = PROJECT.matchEntire(path)?.destructured ?: return null
                val (number) = projects.entries.firstOrNull { (id, one) -> name == "$id" || name == one.first } ?: return FakeResponse(404)
                if (rest.isEmpty()) return FakeResponse(200, body = buildJsonObject { put("project", named(projects.getValue(number).first, number)) }.toString())
                if (rest == "/issues") return list("/issues.json", query + ("project_id" to "$number"))
                answer("versions", versions.filter { it.project == number }.map { version ->
                    buildJsonObject {
                        put("id", version.id)
                        put("name", version.name)
                        put("status", version.status)
                        put("due_date", version.dueDate)
                    }
                })
            }
        }
    }

    private fun json(issue: RedmineIssue, journals: Boolean = false, related: Boolean = false) = buildJsonObject {
        put("id", issue.id)
        put("project", named(projects.getValue(issue.project).first, issue.project))
        put("tracker", named(types.getValue(issue.type), issue.type))
        put("status", named(statuses.getValue(issue.status).first, issue.status))
        put("priority", named(priorities.getValue(issue.priority), issue.priority))
        put("author", named(issue.author))
        issue.assignee?.let { put("assigned_to", named(it)) }
        issue.category?.let { put("category", named(it)) }
        issue.version?.let { of -> put("fixed_version", named(versions.first { it.id == of }.name, of)) }
        issue.parent?.let { put("parent", buildJsonObject { put("id", it) }) }
        put("subject", issue.subject)
        put("description", issue.description)
        put("due_date", issue.dueDate)
        put("created_on", issue.createdOn)
        put("updated_on", issue.updatedOn)
        put("closed_on", issue.closedOn)
        if (related) put("relations", JsonArray(relations.indices.filter { issue.id in listOf(relations[it].from, relations[it].to) }.map(::json)))
        if (journals) put("journals", JsonArray(issue.changes.mapIndexed { index, change ->
            buildJsonObject {
                put("id", index + 1)
                put("created_on", change.at)
                put("details", JsonArray(listOf(buildJsonObject {
                    put("property", "attr")
                    put("name", change.name)
                    put("old_value", change.old?.toString())
                    put("new_value", change.new?.toString())
                })))
            }
        }))
    }

    private companion object {
        val ISSUE = Regex("/issues/(\\d+)\\.json$")
        val RELATIONS = Regex("/issues/(\\d+)/relations\\.json$")
        val PROJECT = Regex("/projects/([^/]+?)(/versions|/issues)?\\.json$")
    }
}
