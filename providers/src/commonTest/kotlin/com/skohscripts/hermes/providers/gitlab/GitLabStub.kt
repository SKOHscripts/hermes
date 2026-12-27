package com.skohscripts.hermes.providers.gitlab

import com.skohscripts.hermes.conformance.opened
import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.Label
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * A stateful stub of the GitLab API subset of `providers.md`, behind Ktor's MockEngine: the GitLab side of the
 * abstraction tests, seeded from the same data as the in-memory connector. It answers like GitLab where the connector
 * looks (pages, 201 and 204 to links, 404 to an unknown item) and nowhere else.
 */
class GitLabStub(
    items: List<WorkItem>,
    val labels: List<Label> = emptyList(),
    milestones: List<Milestone> = emptyList(),
    val members: List<Member> = emptyList(),
    links: Map<Long, List<Link>> = emptyMap(),
    val labelEvents: Map<Long, List<HistoryEvent>> = emptyMap(),
    val milestoneEvents: Map<Long, List<HistoryEvent>> = emptyMap(),
) {
    val items = items.associateBy { it.number }.toMutableMap()
    val milestones = milestones.toMutableList()
    val links = links.mapValues { it.value.toMutableList() }.toMutableMap()
    val requests = mutableListOf<HttpRequestData>()

    /** The comments of each work item, oldest first; a test seeds them. */
    val comments = mutableMapOf<Long, MutableList<Comment>>()

    /** Requests with a method other than GET that reached the stub. */
    val writes get() = requests.filter { it.method.value != "GET" }

    val client = HttpClient(
        MockEngine { request ->
            requests += request
            val body = bodyOf(request)
            val page = request.url.parameters["page"]?.toInt() ?: 1
            val (status, answer, next) = handle(request.method.value, request.url.encodedPath.substringAfter("/issues"), request.url.encodedPath, body, page)
            respond(answer, HttpStatusCode.fromValue(status), headersOf("X-Next-Page", next))
        },
    )

    private fun handle(method: String, issuePath: String, path: String, body: JsonObject?, page: Int): Triple<Int, String, String> {
        val number = Regex("^/(\\d+)").find(issuePath)?.groupValues?.get(1)?.toLong()
        val item = number?.let { items[it] }
        return when {
            path.endsWith("/labels") -> paged(labels.map { label(it) }, page)
            path.endsWith("/milestones") && method == "POST" -> {
                val created = Milestone(
                    (milestones.maxOfOrNull { it.id } ?: 0) + 1, body!!["title"]!!.jsonPrimitive.content, true,
                    body["start_date"]?.jsonPrimitive?.content, body["due_date"]?.jsonPrimitive?.content, body["description"]?.jsonPrimitive?.content.orEmpty(),
                )
                milestones += created
                Triple(201, milestone(created).toString(), "")
            }
            "/milestones/" in path -> {
                val index = milestones.indexOfFirst { it.id == path.substringAfterLast("/").toLong() }
                if (index < 0) return Triple(404, """{"message":"404 Not found"}""", "")
                val old = milestones[index]
                fun text(key: String) = body!![key]?.jsonPrimitive?.content
                milestones[index] = old.copy(
                    title = text("title") ?: old.title,
                    // GitLab clears a date sent empty.
                    startDate = if ("start_date" in body!!) text("start_date")!!.ifEmpty { null } else old.startDate,
                    dueDate = if ("due_date" in body) text("due_date")!!.ifEmpty { null } else old.dueDate,
                    description = text("description") ?: old.description,
                    open = when (text("state_event")) {
                        "close" -> false
                        "activate" -> true
                        else -> old.open
                    },
                )
                for (item in items.values.toList()) {
                    if (item.milestone == old.title) items[item.number] = item.copy(milestone = milestones[index].title, milestoneDueDate = milestones[index].dueDate)
                }
                ok(milestone(milestones[index]))
            }
            path.endsWith("/milestones") -> paged(milestones.map { milestone(it) }, page)
            path.endsWith("/members/all") -> paged(members.map { member(it) }, page)
            path.endsWith("/issues") -> paged(items.values.map { issue(it) }, page)
            number != null && item == null -> Triple(404, """{"message":"404 Not found"}""", "")
            issuePath.endsWith("/resource_label_events") -> paged(labelEvents[number].orEmpty().map { event(it, "label", "name") }, page)
            issuePath.endsWith("/resource_milestone_events") -> paged(milestoneEvents[number].orEmpty().map { event(it, "milestone", "title") }, page)
            issuePath.endsWith("/links") && method == "GET" -> ok(JsonArray(links[number].orEmpty().map { link(it) }))
            issuePath.endsWith("/links") && method == "POST" -> {
                val created = Link(
                    (links.values.flatten().maxOfOrNull { it.linkId } ?: 0) + 1,
                    body!!["target_issue_iid"]!!.jsonPrimitive.long,
                    1,
                    LinkType.entries.first { it.name.lowercase() == body["link_type"]!!.jsonPrimitive.content },
                )
                links.getOrPut(number!!) { mutableListOf() } += created
                Triple(201, link(created).toString(), "")
            }
            "/links/" in issuePath && method == "DELETE" -> {
                val linkId = issuePath.substringAfterLast("/").toLong()
                if (links[number].orEmpty().none { it.linkId == linkId }) return Triple(404, """{"message":"404 Not found"}""", "")
                links[number!!]!!.removeAll { it.linkId == linkId }
                Triple(204, "", "")
            }
            issuePath.endsWith("/notes") && method == "GET" ->
                paged(comments[number].orEmpty().map { buildJsonObject { put("body", it.body); put("system", it.system) } }, page)
            issuePath.endsWith("/notes") -> {
                comments.getOrPut(number!!) { mutableListOf() } += Comment(body!!["body"]!!.jsonPrimitive.content)
                Triple(201, "{}", "")
            }
            method == "PUT" -> {
                items[number!!] = apply(item!!, body!!)
                ok(issue(items[number]!!))
            }
            else -> ok(issue(item!!))
        }
    }

    private fun apply(item: WorkItem, body: JsonObject): WorkItem {
        var updated = item
        body["description"]?.let { updated = updated.copy(description = it.jsonPrimitive.content) }
        val add = body["add_labels"]?.jsonPrimitive?.content?.split(",").orEmpty()
        val remove = body["remove_labels"]?.jsonPrimitive?.content?.split(",").orEmpty()
        updated = updated.copy(labels = (updated.labels - remove.toSet() + add).distinct())
        body["milestone_id"]?.jsonPrimitive?.long?.let { id ->
            val milestone = milestones.firstOrNull { it.id == id }
            updated = updated.copy(milestone = milestone?.title, milestoneDueDate = milestone?.dueDate)
        }
        body["assignee_ids"]?.jsonArray?.map { it.jsonPrimitive.long }?.let { ids ->
            updated = updated.copy(assignees = members.filter { it.id in ids }.map { it.username })
        }
        body["state_event"]?.let { updated = updated.opened(it.jsonPrimitive.content == "reopen") }
        return updated
    }

    private fun ok(json: JsonElement) = Triple(200, json.toString(), "")

    private fun paged(entries: List<JsonElement>, page: Int): Triple<Int, String, String> {
        val pages = (entries.size + 99) / 100
        return Triple(200, JsonArray(entries.drop((page - 1) * 100).take(100)).toString(), if (page < pages) "${page + 1}" else "")
    }

    private fun text(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull

    private fun issue(item: WorkItem) = buildJsonObject {
        put("iid", item.number)
        put("title", item.title)
        put("state", if (item.state == WorkItemState.OPEN) "opened" else "closed")
        put("web_url", item.webUrl)
        put("description", item.description)
        put("labels", JsonArray(item.labels.map(::JsonPrimitive)))
        put("milestone", item.milestone?.let { buildJsonObject { put("title", it); put("due_date", text(item.milestoneDueDate)) } } ?: JsonNull)
        put("assignees", JsonArray(item.assignees.map { buildJsonObject { put("username", it) } }))
        put("author", item.author?.let { buildJsonObject { put("username", it) } } ?: JsonNull)
        put("created_at", text(item.createdAt))
        put("updated_at", text(item.updatedAt))
        put("closed_at", text(item.closedAt))
        put("due_date", text(item.dueDate))
        put("weight", item.weight?.let(::JsonPrimitive) ?: JsonNull)
        put("user_notes_count", item.commentCount)
        put("project_id", item.projectId?.let(::JsonPrimitive) ?: JsonNull)
    }

    private fun label(label: Label) = buildJsonObject {
        put("id", label.id)
        put("name", label.name)
        put("color", text(label.color))
        put("is_project_label", label.projectLabel)
    }

    private fun milestone(milestone: Milestone) = buildJsonObject {
        put("id", milestone.id)
        put("title", milestone.title)
        put("state", if (milestone.open) "active" else "closed")
        put("start_date", text(milestone.startDate))
        put("due_date", text(milestone.dueDate))
        put("description", milestone.description)
        put("web_url", milestone.webUrl)
    }

    private fun member(member: Member) = buildJsonObject {
        put("id", member.id)
        put("username", member.username)
        put("name", member.name)
    }

    private fun link(link: Link) = buildJsonObject {
        put("iid", link.number)
        put("project_id", link.projectId?.let(::JsonPrimitive) ?: JsonNull)
        put("link_type", link.type.name.lowercase())
        put("issue_link_id", link.linkId)
    }

    private fun event(event: HistoryEvent, what: String, field: String) = buildJsonObject {
        put("id", event.id)
        put("action", if (event.added) "add" else "remove")
        put("created_at", event.createdAt)
        put(what, if (event.name.isEmpty()) JsonNull else buildJsonObject { put(field, event.name) })
    }

    companion object {
        /** The body of a request, or null. */
        fun bodyOf(request: HttpRequestData): JsonObject? =
            (request.body as? TextContent)?.text?.let { Json.parseToJsonElement(it).jsonObject }
    }
}
