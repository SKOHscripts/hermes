package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Comment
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
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.applyLabelChange
import io.ktor.http.decodeURLPart
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** An answer of [FakeGitLab] or [FakeRedmine]: status, headers other than the content type (always JSON), and body. */
class FakeResponse(val status: Int, val headers: Map<String, String> = emptyMap(), val body: String = "", val bytes: ByteArray? = null)

/** A way to make [FakeGitLab] or [FakeRedmine] answer wrong, for the error cases of the connectors (skeleton R18, providers R23). */
sealed interface Fault {
    /** Every request answers this status. */
    data class Status(val code: Int) : Fault

    /** Every request answers 200 with this body. */
    data class Body(val text: String) : Fault

    /** Every request answers 302 to this address. */
    data class Redirect(val location: String) : Fault

    /** Every page names a next page. */
    data object EndlessPages : Fault
}

/**
 * The synthetic GitLab tracker (skeleton R18): answers the reads and the writes of the dependency run and of the reminders
 * the way GitLab does, over an in-memory state, only to [token]. A pure handler: [FakeGitLabServer] serves it over HTTP, tests call it
 * directly or through Ktor's MockEngine.
 */
class FakeGitLab(private val token: String) {
    private val projects = mutableMapOf<String, MutableMap<Long, WorkItem>>()
    private val milestones = mutableMapOf<String, List<Milestone>>()
    private val members = mutableMapOf<String, List<Member>>()
    private val links = mutableMapOf<Pair<String, Long>, MutableList<Link>>()
    private val comments = mutableMapOf<Pair<String, Long>, MutableList<Comment>>()
    private val events = mutableMapOf<Triple<String, Long, String>, List<HistoryEvent>>()
    private val families = mutableMapOf<Pair<String, Long>, WorkItemFamily>()

    /** The parent of a work item: its number and, when it belongs elsewhere, its web address. */
    private val parents = mutableMapOf<Pair<String, Long>, Pair<Long, String?>>()
    private val tasks = mutableMapOf<String, MutableList<HierarchyItem>>()
    private val notes = mutableMapOf<Pair<String, Long>, List<Pair<HumanComment, Boolean>>>()
    private val native = mutableMapOf<Pair<String, Long>, NativeLinks>()

    /** The links between two projects that were asked for, which the paged query gives beside [native]. */
    private val posted = mutableListOf<Triple<Pair<String, WorkItem>, LinkType, Pair<String, WorkItem>>>()
    private val moved = mutableMapOf<Pair<String, Long>, String>()

    /** Whether a scoped label added by a PUT replaces the labels of its scope, as on a tracker that has the rule (dependencies R40). */
    var exclusiveScopedLabels: Boolean = false

    /** The names of the paged queries, "Hierarchy", "NativeLinks", "MovedItems" or "LastComments", that the query endpoint answers with an error. */
    var failingQueries: Set<String> = emptySet()
    private val uploads = mutableMapOf<Pair<String, String>, ByteArray>()

    /** The labels of each project, in the order they came: those its work items bore when it was added, then those created. */
    private val labels = mutableMapOf<String, MutableList<Label>>()
    private var lastLinkId = 1000L
    private var lastLabelId = 0L

    /** Set by a test to make every request fail one way; null answers normally. */
    var fault: Fault? = null

    /** The scope of the token (settings R20). */
    var scope: String = "api"

    /** Every request, whatever its method and its token: a tracker that must be asked nothing has 0 (settings R17). */
    var received: Int = 0
        private set

    // shortcut: not atomic, enough for tests that send one request at a time; make it atomic if a test writes concurrently.
    /** Requests with a method other than GET, answered or not (skeleton R20 expects 0 from a dry run). */
    var writeAttempts: Int = 0
        private set

    /** The writes applied, in order, as the connector's plan mode records them (method, encoded path, JSON body). */
    val writes = mutableListOf<PlannedWrite>()

    /** Adds or replaces [project] (a path such as `group/project`, or a numeric ID), its work items, oldest first, its milestones, its members and the [labels] that no work item bears. */
    fun addProject(project: String, items: List<WorkItem>, milestones: List<Milestone> = emptyList(), members: List<Member> = emptyList(), labels: List<String> = emptyList()) {
        projects[project] = items.associateByTo(LinkedHashMap()) { it.number }
        this.milestones[project] = milestones
        this.members[project] = members
        this.labels[project] = mutableListOf()
        bear(project, items.flatMap { it.labels } + labels)
    }

    /** GitLab creates the label a work item is given when the project has none of that name. */
    private fun bear(project: String, names: List<String>) {
        val known = labels.getValue(project)
        for (name in names) if (known.none { it.name == name }) known += Label(++lastLabelId, name, "#6699cc", true)
    }

    /** Adds [link] to work item [number] of [project], as GitLab answers it, without its other side. */
    fun addLink(project: String, number: Long, link: Link) {
        links.getOrPut(project to number) { mutableListOf() } += link
    }

    /** Gives [project] the file [bytes] at the upload reference [path], `/uploads/<32 hexadecimal digits>/<name>`. */
    fun addUpload(project: String, path: String, bytes: ByteArray) {
        uploads[project to path] = bytes
    }

    /** Gives work item [family]'s parent of [project] its children and its comments, for the query endpoint. */
    fun setFamily(project: String, family: WorkItemFamily) {
        families[project to family.parent.number] = family
    }

    /**
     * What the query endpoint answers for work item [number] of [project] (`providers.md` R28): the family it was
     * given, else the work item alone, else no node; no project when it is unknown.
     */
    private fun family(project: String, number: Long): JsonObject {
        val items = projects[project] ?: return buildJsonObject { put("data", buildJsonObject { put("project", JsonNull) }) }
        val family = families[project to number] ?: items[number]?.let { WorkItemFamily(FamilyItem(it.number, it.title, it.description, it.state)) }
        fun node(item: FamilyItem, children: List<FamilyItem>?): JsonObject = buildJsonObject {
            put("iid", "${item.number}")
            put("title", item.title)
            put("state", if (item.state == WorkItemState.CLOSED) "CLOSED" else "OPEN")
            putJsonArray("widgets") {
                addJsonObject { put("description", item.description) }
                addJsonObject {
                    putJsonObject("discussions") {
                        putJsonArray("nodes") {
                            for (comment in item.comments) {
                                addJsonObject {
                                    putJsonObject("notes") {
                                        putJsonArray("nodes") {
                                            addJsonObject {
                                                put("system", false)
                                                put("body", comment.body)
                                                put("createdAt", comment.createdAt)
                                                putJsonObject("author") { put("name", comment.author); put("username", comment.author) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (children != null) {
                    addJsonObject {
                        putJsonObject("children") {
                            putJsonObject("pageInfo") { put("hasNextPage", false) }
                            putJsonArray("nodes") { for (child in children) add(node(child, null)) }
                        }
                    }
                }
            }
        }
        return buildJsonObject {
            putJsonObject("data") { putJsonObject("project") { putJsonObject("workItems") { putJsonArray("nodes") { if (family != null) add(node(family.parent, family.children)) } } } }
        }
    }

    /** Gives work item [number] of [project] the parent [parent]; [parentAddress] is its web address when it belongs to another project or to a group. */
    fun setParent(project: String, number: Long, parent: Long, parentAddress: String? = null) {
        parents[project to number] = parent to parentAddress
    }

    /** Adds a task to [project]: a work item that the hierarchy lists and that the list of the work items leaves out. */
    fun addTask(project: String, task: HierarchyItem) {
        tasks.getOrPut(project) { mutableListOf() } += task
    }

    /** Gives work item [number] of [project] its notes as the paged query reads them, in the tracker's order: each a comment and whether the tracker wrote it. */
    fun setNotes(project: String, number: Long, vararg notes: Pair<HumanComment, Boolean>) {
        this.notes[project to number] = notes.toList()
    }

    /** Gives a work item of [project] its native [links] as the paged query reads them (`providers.md` R50): one with an empty address is hidden from the token. */
    fun setNativeLinks(project: String, links: NativeLinks) {
        native[project to links.number] = links
    }

    /** Says that work item [number] of [project] moved to the work item at [to] (`providers.md` R54); an empty address for none. */
    fun setMoved(project: String, number: Long, to: String) {
        moved[project to number] = to
    }

    /** A work item as the query endpoint names it at the end of a link, `null` when the token may not read it. */
    private fun linked(other: LinkedItem?): JsonElement = if (other == null || other.url.isEmpty()) JsonNull else buildJsonObject {
        put("title", other.title)
        put("state", if (other.state == WorkItemState.CLOSED) "CLOSED" else "OPEN")
        put("webUrl", other.url)
    }

    /**
     * What the query endpoint answers a paged query of [project] (`providers.md` R31, R32): a page of 100 nodes of
     * the list [connection] after the cursor [after], which is the count of the nodes already given.
     */
    private fun paged(project: String, name: String, connection: String, after: String?): JsonObject {
        val items = projects[project] ?: return buildJsonObject { put("data", buildJsonObject { put("project", JsonNull) }) }
        val address = { number: Long -> "https://gitlab.example.org/$project/-/issues/$number" }
        val nodes: List<JsonObject> = if (name == "MovedItems") {
            items.keys.sorted().map { number ->
                buildJsonObject {
                    put("iid", "$number")
                    val to = moved[project to number].orEmpty()
                    if (to.isEmpty()) put("movedTo", JsonNull) else putJsonObject("movedTo") { put("webUrl", to) }
                }
            }
        } else if (name == "NativeLinks") {
            items.keys.sorted().map { number ->
                val links = native[project to number]
                val between = posted.flatMap { (one, type, other) -> listOf(Triple(one, type, other), Triple(other, REVERSE.getValue(type), one)) }
                    .filter { (here) -> here.first == project && here.second.number == number }
                    .map { (_, type, there) -> LINK_TYPES.entries.first { it.value == type }.key to there.second.let { LinkedItem(it.webUrl, it.title, it.state) } }
                val linked = links?.blockedBy.orEmpty().map { "is_blocked_by" to it } + links?.blocks.orEmpty().map { "blocks" to it } +
                    links?.relatesTo.orEmpty().map { "relates_to" to it } + between
                buildJsonObject {
                    put("iid", "$number")
                    putJsonArray("widgets") {
                        addJsonObject { put("parent", linked(links?.parent)) }
                        addJsonObject {
                            putJsonObject("linkedItems") {
                                putJsonObject("pageInfo") { put("hasNextPage", false) }
                                putJsonArray("nodes") { for ((type, other) in linked) addJsonObject { put("linkType", type); put("workItem", linked(other)) } }
                            }
                        }
                    }
                }
            }
        } else if (connection == "workItems") {
            (items.values.map { HierarchyItem(it.number, null, it.title, it.state, it.webUrl) } + tasks[project].orEmpty()).sortedBy { it.number }.map { item ->
                val parent = parents[project to item.number] ?: item.parent?.let { it to null }
                buildJsonObject {
                    put("iid", "${item.number}")
                    put("title", item.title)
                    put("state", if (item.state == WorkItemState.CLOSED) "CLOSED" else "OPEN")
                    put("webUrl", item.webUrl.ifEmpty { address(item.number) })
                    putJsonArray("widgets") {
                        addJsonObject { put("type", "ASSIGNEES") }
                        addJsonObject {
                            if (parent == null) put("parent", JsonNull) else putJsonObject("parent") { put("iid", "${parent.first}"); put("webUrl", parent.second ?: address(parent.first)) }
                        }
                    }
                }
            }
        } else {
            items.values.sortedBy { it.number }.map { item ->
                buildJsonObject {
                    put("iid", "${item.number}")
                    putJsonObject("notes") {
                        putJsonArray("nodes") {
                            for ((comment, system) in notes[project to item.number].orEmpty().takeLast(20)) {
                                addJsonObject {
                                    put("system", system)
                                    put("body", comment.body)
                                    put("createdAt", comment.createdAt)
                                    putJsonObject("author") { put("name", comment.author); put("username", comment.author.lowercase()) }
                                }
                            }
                        }
                    }
                }
            }
        }
        val from = after?.toIntOrNull() ?: 0
        val to = minOf(from + 100, nodes.size)
        return buildJsonObject {
            putJsonObject("data") {
                putJsonObject("project") {
                    putJsonObject(connection) {
                        putJsonObject("pageInfo") { put("hasNextPage", to < nodes.size || fault == Fault.EndlessPages); put("endCursor", "$to") }
                        putJsonArray("nodes") { for (node in nodes.subList(minOf(from, nodes.size), to)) add(node) }
                    }
                }
            }
        }
    }

    /** Adds [comment] to work item [number] of [project], after the others. */
    fun addComment(project: String, number: Long, comment: Comment) {
        comments.getOrPut(project to number) { mutableListOf() } += comment
    }

    /** Gives work item [number] of [project] its history: the events of its labels and of its milestones, as the tracker keeps them. */
    fun addHistory(project: String, number: Long, labels: List<HistoryEvent> = emptyList(), milestones: List<HistoryEvent> = emptyList()) {
        events[Triple(project, number, "label")] = labels
        events[Triple(project, number, "milestone")] = milestones
    }

    /** The comments of work item [number] of [project] as they stand, oldest first. */
    fun comments(project: String, number: Long): List<Comment> = comments[project to number].orEmpty()

    /** The names of the labels of [project] as they stand. */
    fun labels(project: String): List<String> = labels.getValue(project).map { it.name }

    /** The work item [number] of [project] as it stands. */
    fun workItem(project: String, number: Long): WorkItem = projects.getValue(project).getValue(number)

    /** The links of work item [number] of [project] as they stand. */
    fun links(project: String, number: Long): List<Link> = links[project to number].orEmpty()

    /**
     * Answers a request: [path] is still URL-encoded, [query] holds its decoded parameters, [privateToken] its
     * `PRIVATE-TOKEN` header, [body] the JSON body of a write.
     */
    fun handle(method: String, path: String, query: Map<String, String>, privateToken: String?, body: String? = null): FakeResponse {
        received++
        // The query endpoint reads when its document is a query: only another one is a write attempt.
        val asked = if (path.endsWith("/api/graphql") && method == "POST") runCatching { Json.parseToJsonElement(body.orEmpty()).jsonObject } .getOrNull() else null
        val document = (asked?.get("query") as? JsonPrimitive)?.content.orEmpty().trimStart()
        if (method != "GET" && !document.startsWith("query")) writeAttempts++
        if (privateToken != token) return error(401, "401 Unauthorized")
        when (val fault = fault) {
            is Fault.Status -> return error(fault.code, "${fault.code}")
            is Fault.Body -> return FakeResponse(200, body = fault.text)
            is Fault.Redirect -> return FakeResponse(302, mapOf("Location" to fault.location))
            Fault.EndlessPages, null -> {}
        }
        if (path.endsWith("/api/graphql")) {
            if (method != "POST") return error(405, "405 Method Not Allowed")
            if (!document.startsWith("query")) return FakeResponse(200, body = """{"errors":[{"message":"only queries are answered"}]}""")
            val variables = asked?.get("variables") as? JsonObject
            fun variable(name: String) = (variables?.get(name) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
            val paged = mapOf("Hierarchy" to "workItems", "NativeLinks" to "workItems", "MovedItems" to "issues", "LastComments" to "issues").entries.firstOrNull { document.startsWith("query ${it.key}(") }
            if (paged != null && paged.key in failingQueries) return FakeResponse(200, body = """{"errors":[{"message":"the field of ${paged.key} does not exist"}]}""")
            if (paged != null) return FakeResponse(200, body = paged(variable("fullPath").orEmpty(), paged.key, paged.value, variable("after")).toString())
            return FakeResponse(200, body = family(variable("fullPath").orEmpty(), variable("iid")?.toLongOrNull() ?: 0).toString())
        }
        if (path.endsWith("/personal_access_tokens/self") && method == "GET") return FakeResponse(200, body = """{"scopes":["$scope"]}""")
        val route = routes.firstNotNullOfOrNull { (name, regex) -> regex.find(path)?.let { name to it.groupValues } }
        val allowed = when (route?.first) {
            "item" -> setOf("GET", "PUT")
            "links", "notes" -> setOf("GET", "POST")
            "label events", "milestone events" -> setOf("GET")
            "link" -> setOf("DELETE")
            "milestones", "labels" -> setOf("GET", "POST")
            "milestone" -> setOf("PUT")
            "label" -> setOf("PUT", "DELETE")
            else -> setOf("GET")
        }
        if (method !in allowed) return error(405, "405 Method Not Allowed")
        if (route == null) return error(404, "404 Not Found")
        val project = route.second[1].decodeURLPart()
        val items = projects[project] ?: return error(404, "404 Project Not Found")
        if (route.first == "upload") return uploads[project to "/uploads/${route.second[2].decodeURLPart()}"]?.let { FakeResponse(200, bytes = it) } ?: error(404, "404 Not Found")
        // The rights of the token and the size of a project (settings R20).
        if (route.first == "project") return FakeResponse(200, body = """{"id":1,"name_with_namespace":"${project.replace("/", " / ")}","permissions":{"project_access":{"access_level":30},"group_access":null}}""")
        if (route.first == "statistics") return FakeResponse(200, body = """{"statistics":{"counts":{"all":${items.size}}}}""")
        if (route.first == "issues") return page(items.values.filter { query["state"] == null || query["state"] == "all" || state(it) == query["state"] }, query) { issue(it) }
        if (route.first == "milestones" && method == "GET") return page(milestones.getValue(project), query) { milestone(it) }
        if (route.first == "milestones" || route.first == "milestone") {
            val sent = Json.parseToJsonElement(body!!).jsonObject
            fun text(key: String) = sent[key]?.jsonPrimitive?.content
            val all = milestones.getValue(project)
            val old = if (route.first == "milestones") null else all.firstOrNull { it.id == route.second[2].toLong() } ?: return error(404, "404 Not found")
            val changed = Milestone(
                id = old?.id ?: ((all.maxOfOrNull { it.id } ?: 0) + 1),
                title = text("title") ?: old!!.title,
                open = when (text("state_event")) {
                    "close" -> false
                    "activate" -> true
                    else -> old?.open ?: true
                },
                // An empty date clears it, as GitLab does.
                startDate = if ("start_date" in sent) text("start_date")!!.ifEmpty { null } else old?.startDate,
                dueDate = if ("due_date" in sent) text("due_date")!!.ifEmpty { null } else old?.dueDate,
                description = text("description") ?: old?.description.orEmpty(),
                webUrl = old?.webUrl.orEmpty(),
            )
            milestones[project] = all.filter { it.id != changed.id } + changed
            // The work items name their milestone by its title.
            if (old != null) for (item in items.values.toList()) if (item.milestone == old.title) items[item.number] = item.copy(milestone = changed.title, milestoneDueDate = changed.dueDate)
            writes += PlannedWrite(method, path, sent)
            return FakeResponse(if (old == null) 201 else 200, body = milestone(changed).toString())
        }
        if (route.first == "members") return page(members.getValue(project), query) { member(it) }
        if (route.first == "labels" || route.first == "label") {
            val known = labels.getValue(project)
            if (method == "GET") return page(known, query, ::label)
            val sent = body?.let { Json.parseToJsonElement(it).jsonObject }
            fun text(key: String) = sent?.get(key)?.jsonPrimitive?.content.orEmpty()
            // GitLab holds one label of a name, compared without case.
            fun taken(name: String) = known.any { it.name.equals(name, ignoreCase = true) }
            val response = if (route.first == "labels") {
                if (taken(text("name"))) return error(409, "Label already exists")
                val created = Label(++lastLabelId, text("name"), text("color"), true)
                known += created
                FakeResponse(201, body = label(created).toString())
            } else {
                val name = route.second[2].decodeURLPart()
                val index = known.indexOfFirst { it.name == name }
                if (index < 0) return error(404, "404 Label Not Found")
                val renamed = if (method == "PUT") text("new_name") else null
                if (renamed != null && renamed != name && taken(renamed)) return error(400, "Title has already been taken")
                if (renamed == null) known.removeAt(index) else known[index] = known[index].copy(name = renamed)
                // The work items follow: they bear the new name, or the label no more.
                for (item in items.values.toList()) if (name in item.labels) items[item.number] = item.copy(labels = item.labels.mapNotNull { if (it == name) renamed else it })
                if (renamed == null) FakeResponse(204, body = "") else FakeResponse(200, body = label(known[index]).toString())
            }
            writes += PlannedWrite(method, path, sent)
            return response
        }
        val number = route.second[2].toLong()
        val item = items[number] ?: return error(404, "404 Not found")
        val json = body?.let { Json.parseToJsonElement(it).jsonObject }
        if (route.first == "notes" && method == "GET") return page(comments(project, number), query, ::note)
        if (route.first.endsWith(" events")) {
            val kind = route.first.substringBefore(' ')
            return page(events[Triple(project, number, kind)].orEmpty(), query) { event ->
                buildJsonObject {
                    put("id", event.id)
                    put("action", if (event.added) "add" else "remove")
                    put("created_at", event.createdAt)
                    putJsonObject(kind) { put(if (kind == "label") "name" else "title", event.name) }
                }
            }
        }
        val response = when (route.first) {
            "notes" -> {
                val added = Comment(json!!["body"]!!.jsonPrimitive.content)
                addComment(project, number, added)
                FakeResponse(201, body = note(added).toString())
            }
            "item" -> {
                val updated = if (json == null) item else update(project, item, json)
                items[number] = updated
                FakeResponse(200, body = issue(updated).toString())
            }
            "links" -> if (method == "GET") {
                FakeResponse(200, body = JsonArray(links(project, number).map(::link)).toString())
            } else {
                val target = json!!["target_issue_iid"]!!.jsonPrimitive.long
                val elsewhere = json["target_project_id"]!!.jsonPrimitive.content
                val other = projects[elsewhere]?.get(target) ?: return error(404, "404 Not found")
                // GitLab holds one link between two work items, whatever its type.
                if (links(project, number).any { it.number == target && it.projectId == other.projectId }) return error(409, "Issue(s) already assigned")
                val type = LINK_TYPES.getValue(json["link_type"]!!.jsonPrimitive.content)
                val id = ++lastLinkId
                addLink(project, number, Link(id, target, other.projectId, type))
                // GitLab answers the link from the other side too.
                addLink(elsewhere, target, Link(id, number, item.projectId, REVERSE.getValue(type)))
                if (elsewhere != project) posted += Triple(project to item, type, elsewhere to other)
                FakeResponse(201, body = "{}")
            }
            else -> {
                val id = route.second[3].toLong()
                if (links(project, number).none { it.linkId == id }) return error(404, "404 Not found")
                val gone = links(project, number).first { it.linkId == id }
                posted.removeAll { (one, _, other) -> listOf(one to other, other to one).any { (here, there) -> here.first == project && here.second.number == number && there.second.number == gone.number && there.second.projectId == gone.projectId } }
                links.values.forEach { list -> list.removeAll { it.linkId == id } }
                FakeResponse(200, body = "{}")
            }
        }
        if (method != "GET") writes += PlannedWrite(method, path, json)
        return response
    }

    /** [item] with the description, labels, milestone, assignees and state of a PUT [body] applied, as GitLab does. */
    private fun update(project: String, item: WorkItem, body: JsonObject): WorkItem {
        fun names(key: String) = body[key]?.jsonPrimitive?.content?.split(",").orEmpty()
        val milestoneId = body["milestone_id"]?.jsonPrimitive?.long
        val milestone = milestones.getValue(project).firstOrNull { it.id == milestoneId }
        bear(project, names("add_labels"))
        val changed = item.copy(
            description = body["description"]?.jsonPrimitive?.content ?: item.description,
            labels = if (exclusiveScopedLabels) {
                applyLabelChange(item.labels, names("add_labels"), names("remove_labels"))
            } else {
                (item.labels - names("remove_labels").toSet() + names("add_labels")).distinct()
            },
            // 0 removes the milestone, as GitLab does.
            milestone = if (milestoneId == null) item.milestone else milestone?.title,
            milestoneDueDate = if (milestoneId == null) item.milestoneDueDate else milestone?.dueDate,
            assignees = (body["assignee_ids"] as? JsonArray)?.mapNotNull { id -> members.getValue(project).firstOrNull { it.id == id.jsonPrimitive.long }?.username } ?: item.assignees,
        )
        return body["state_event"]?.let { changed.opened(it.jsonPrimitive.content == "reopen") } ?: changed
    }

    /** One page of [entries] with GitLab's headers: 20 by default, 100 at most. */
    private fun <T> page(entries: List<T>, query: Map<String, String>, json: (T) -> JsonObject): FakeResponse {
        val perPage = query["per_page"]?.toIntOrNull()?.takeIf { it >= 1 }?.coerceAtMost(100) ?: 20
        val page = query["page"]?.toIntOrNull()?.takeIf { it >= 1 } ?: 1
        val pages = (entries.size + perPage - 1) / perPage
        val headers = mutableMapOf(
            "X-Page" to "$page",
            "X-Per-Page" to "$perPage",
            "X-Next-Page" to if (page < pages || fault == Fault.EndlessPages) "${page + 1}" else "",
        )
        // GitLab leaves the totals out above 10,000 entries.
        if (entries.size <= 10_000) {
            headers["X-Total"] = "${entries.size}"
            headers["X-Total-Pages"] = "$pages"
        }
        return FakeResponse(200, headers, JsonArray(entries.drop((page - 1) * perPage).take(perPage).map(json)).toString())
    }

    private fun state(item: WorkItem) = if (item.state == WorkItemState.OPEN) "opened" else "closed"

    private fun issue(item: WorkItem) = buildJsonObject {
        put("iid", item.number)
        put("title", item.title)
        put("state", state(item))
        put("web_url", item.webUrl)
        put("description", item.description)
        put("labels", JsonArray(item.labels.map(::JsonPrimitive)))
        put("milestone", item.milestone?.let { title -> buildJsonObject { put("title", title); put("due_date", item.milestoneDueDate) } } ?: JsonNull)
        // The addresses are what a connector must leave alone (product R32).
        fun user(username: String) = buildJsonObject { put("username", username); put("name", item.assigneeNames[username]); put("public_email", "$username@people.example.org") }
        put("assignees", JsonArray(item.assignees.map(::user)))
        put("author", item.author?.let(::user) ?: JsonNull)
        put("created_at", item.createdAt)
        put("updated_at", item.updatedAt)
        put("closed_at", item.closedAt)
        put("due_date", item.dueDate)
        put("project_id", item.projectId)
        put("confidential", false) // a field the connector ignores
    }

    private fun milestone(milestone: Milestone) = buildJsonObject {
        put("id", milestone.id)
        put("title", milestone.title)
        put("state", if (milestone.open) "active" else "closed")
        put("start_date", milestone.startDate)
        put("due_date", milestone.dueDate)
        put("description", milestone.description)
        put("web_url", milestone.webUrl)
    }

    private fun label(label: Label) = buildJsonObject {
        put("id", label.id)
        put("name", label.name)
        put("color", label.color)
        put("is_project_label", label.projectLabel)
    }

    private fun member(member: Member) = buildJsonObject {
        put("id", member.id)
        put("username", member.username)
        put("name", member.name)
    }

    private fun note(comment: Comment) = buildJsonObject {
        put("body", comment.body)
        put("system", comment.system)
    }

    private fun link(link: Link) = buildJsonObject {
        put("iid", link.number)
        put("project_id", link.projectId)
        put("link_type", LINK_TYPES.entries.first { it.value == link.type }.key)
        put("issue_link_id", link.linkId)
    }

    private fun error(status: Int, message: String) = FakeResponse(status, body = """{"message":"$message"}""")

    private companion object {
        val routes = listOf(
            "issues" to Regex("/projects/([^/]+)/issues$"),
            "item" to Regex("/projects/([^/]+)/issues/(\\d+)$"),
            "links" to Regex("/projects/([^/]+)/issues/(\\d+)/links$"),
            "link" to Regex("/projects/([^/]+)/issues/(\\d+)/links/(\\d+)$"),
            "upload" to Regex("/projects/([^/]+)/uploads/([0-9a-f]{32}/.+)$"),
            "notes" to Regex("/projects/([^/]+)/issues/(\\d+)/notes$"),
            "label events" to Regex("/projects/([^/]+)/issues/(\\d+)/resource_label_events$"),
            "milestone events" to Regex("/projects/([^/]+)/issues/(\\d+)/resource_milestone_events$"),
            "milestones" to Regex("/projects/([^/]+)/milestones$"),
            "milestone" to Regex("/projects/([^/]+)/milestones/(\\d+)$"),
            "labels" to Regex("/projects/([^/]+)/labels$"),
            "label" to Regex("/projects/([^/]+)/labels/([^/]+)$"),
            "members" to Regex("/projects/([^/]+)/members/all$"),
            "project" to Regex("/projects/([^/]+)$"),
            "statistics" to Regex("/projects/([^/]+)/issues_statistics$"),
        )
        val LINK_TYPES = mapOf("relates_to" to LinkType.RELATES_TO, "blocks" to LinkType.BLOCKS, "is_blocked_by" to LinkType.IS_BLOCKED_BY)
        val REVERSE = mapOf(LinkType.RELATES_TO to LinkType.RELATES_TO, LinkType.BLOCKS to LinkType.IS_BLOCKED_BY, LinkType.IS_BLOCKED_BY to LinkType.BLOCKS)
    }
}
