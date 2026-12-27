package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Comment
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class FakeGitLabTest {
    private val fake = FakeGitLab("test-token").apply {
        addProject("group/big", items(45))
        addProject("group/huge", items(10_001))
    }

    private fun items(count: Int) = (1L..count).map {
        WorkItem(it, "Item $it", if (it % 3 == 0L) WorkItemState.CLOSED else WorkItemState.OPEN, "https://gitlab.example.org/group/-/issues/$it")
    }

    private fun get(path: String, query: Map<String, String> = emptyMap(), token: String? = "test-token") =
        fake.handle("GET", path, query, token)

    private fun numbers(response: FakeResponse) =
        Json.parseToJsonElement(response.body).jsonArray.map { it.jsonObject["iid"]!!.jsonPrimitive.long }

    /** skeleton R18: pages of 20 by default and 100 at most, the headers of GitLab, totals left out above 10,000 items, and the state filter. */
    @Test
    fun paginatesLikeGitLab() {
        val first = get("/api/v4/projects/group%2Fbig/issues")
        assertEquals(200, first.status)
        assertEquals((1L..20L).toList(), numbers(first))
        assertEquals(mapOf("X-Page" to "1", "X-Per-Page" to "20", "X-Next-Page" to "2", "X-Total" to "45", "X-Total-Pages" to "3"), first.headers)
        val last = get("/api/v4/projects/group%2Fbig/issues", mapOf("page" to "3"))
        assertEquals((41L..45L).toList(), numbers(last))
        assertEquals("", last.headers["X-Next-Page"])
        val item = Json.parseToJsonElement(last.body).jsonArray.first().jsonObject
        assertEquals("Item 41", item["title"]!!.jsonPrimitive.content)
        assertEquals("opened", item["state"]!!.jsonPrimitive.content)
        assertEquals("https://gitlab.example.org/group/-/issues/41", item["web_url"]!!.jsonPrimitive.content)
        assertEquals(100, numbers(get("/api/v4/projects/group%2Fhuge/issues", mapOf("per_page" to "500"))).size)
        val huge = get("/api/v4/projects/group%2Fhuge/issues", mapOf("per_page" to "100", "page" to "100"))
        assertEquals("101", huge.headers["X-Next-Page"])
        assertNull(huge.headers["X-Total"])
        assertNull(huge.headers["X-Total-Pages"])
        assertEquals(listOf(3L, 6L, 9L), numbers(get("/api/v4/projects/group%2Fbig/issues", mapOf("state" to "closed"))).take(3))
        assertEquals(30, numbers(get("/api/v4/projects/group%2Fbig/issues", mapOf("state" to "opened", "per_page" to "100"))).size)
        fake.fault = Fault.EndlessPages
        assertEquals("4", get("/api/v4/projects/group%2Fbig/issues", mapOf("page" to "3")).headers["X-Next-Page"])
        assertEquals(0, fake.writeAttempts)
    }

    /** skeleton R18: only the given token is answered (401 otherwise), and an unknown project or path is 404. */
    @Test
    fun checksTheToken() {
        assertEquals(401, get("/api/v4/projects/group%2Fbig/issues", token = "other").status)
        assertEquals(401, get("/api/v4/projects/group%2Fbig/issues", token = null).status)
        assertEquals(404, get("/api/v4/projects/group%2Funknown/issues").status)
        assertEquals(404, get("/api/v4/projects").status)
        assertEquals(0, fake.writeAttempts)
    }

    /** skeleton R18: a method that a path does not take answers 405; every method other than GET counts as a write attempt. */
    @Test
    fun countsWriteAttempts() {
        get("/api/v4/projects/group%2Fbig/issues")
        assertEquals(0, fake.writeAttempts)
        for (method in listOf("POST", "PUT", "DELETE")) {
            assertEquals(405, fake.handle(method, "/api/v4/projects/group%2Fbig/issues", emptyMap(), "test-token").status)
        }
        assertEquals(405, fake.handle("DELETE", "/api/v4/projects/group%2Fbig/issues/1", emptyMap(), "test-token").status)
        assertEquals(4, fake.writeAttempts)
        assertEquals(emptyList(), fake.writes)
    }

    /** skeleton R18: with exclusive scoped labels, a PUT that adds a scoped label replaces the labels of its scope; without them it keeps both. */
    @Test
    fun replacesTheLabelsOfAScope() {
        fun labelsAfter(exclusive: Boolean, body: String): List<String> {
            val fake = FakeGitLab("test-token")
            fake.exclusiveScopedLabels = exclusive
            fake.addProject("group/app", listOf(WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("kind::bug", "state::ready", "state::step::one"))))
            assertEquals(200, fake.handle("PUT", "/api/v4/projects/group%2Fapp/issues/1", emptyMap(), "test-token", body).status)
            return fake.workItem("group/app", 1)!!.labels
        }
        assertEquals(listOf("kind::bug", "state::step::one", "state::blocked"), labelsAfter(true, """{"add_labels":"state::blocked"}"""))
        assertEquals(listOf("kind::bug", "state::ready", "state::step::two"), labelsAfter(true, """{"add_labels":"state::step::two"}"""))
        assertEquals(listOf("state::ready", "state::step::one", "kind::task"), labelsAfter(true, """{"add_labels":"kind::task","remove_labels":"kind::bug"}"""))
        // The default: a tracker without the rule keeps the labels of a scope side by side.
        assertEquals(listOf("kind::bug", "state::ready", "state::step::one", "state::blocked"), labelsAfter(false, """{"add_labels":"state::blocked"}"""))
    }

    /** skeleton R18: one item, its links and the milestones are read; a PUT, a link creation and removal are applied and recorded. */
    @Test
    fun appliesTheWritesOfTheRun() {
        val fake = FakeGitLab("test-token")
        val path = "/api/v4/projects/group%2Fapp"
        fake.addProject(
            "group/app",
            listOf(
                WorkItem(1, "One", WorkItemState.OPEN, "https://gitlab.example.org/group/app/-/issues/1", "Text", listOf("a", "b"), projectId = 7),
                WorkItem(2, "Two", WorkItemState.OPEN, "https://gitlab.example.org/group/app/-/issues/2", projectId = 7),
            ),
            listOf(Milestone(30, "Backlog", true), Milestone(31, "Old", false)),
        )
        fun send(method: String, at: String, body: String? = null) = fake.handle(method, "$path$at", emptyMap(), "test-token", body)
        val one = Json.parseToJsonElement(send("GET", "/issues/1").body).jsonObject
        assertEquals("Text", one["description"]!!.jsonPrimitive.content)
        assertEquals(7, one["project_id"]!!.jsonPrimitive.long)
        val milestones = Json.parseToJsonElement(send("GET", "/milestones").body).jsonArray
        assertEquals(listOf("active", "closed"), milestones.map { it.jsonObject["state"]!!.jsonPrimitive.content })
        assertEquals(404, send("GET", "/issues/9").status)

        assertEquals(200, send("PUT", "/issues/1", """{"description":"New","add_labels":"c","remove_labels":"a","milestone_id":30}""").status)
        assertEquals(
            WorkItem(1, "One", WorkItemState.OPEN, "https://gitlab.example.org/group/app/-/issues/1", "New", listOf("b", "c"), "Backlog", projectId = 7),
            fake.workItem("group/app", 1),
        )
        assertEquals(201, send("POST", "/issues/1/links", """{"target_project_id":"group/app","target_issue_iid":2,"link_type":"is_blocked_by"}""").status)
        assertEquals(listOf(Link(1001, 2, 7, LinkType.IS_BLOCKED_BY)), fake.links("group/app", 1))
        assertEquals(listOf(Link(1001, 1, 7, LinkType.BLOCKS)), fake.links("group/app", 2))
        val links = Json.parseToJsonElement(send("GET", "/issues/1/links").body).jsonArray.single().jsonObject
        assertEquals("is_blocked_by", links["link_type"]!!.jsonPrimitive.content)
        assertEquals(1001, links["issue_link_id"]!!.jsonPrimitive.long)
        assertEquals(404, send("DELETE", "/issues/1/links/999").status)
        assertEquals(200, send("DELETE", "/issues/1/links/1001").status)
        assertEquals(emptyList(), fake.links("group/app", 1) + fake.links("group/app", 2))
        assertEquals(listOf("PUT", "POST", "DELETE"), fake.writes.map { it.method })
        assertEquals(PlannedWrite("DELETE", "$path/issues/1/links/1001", null), fake.writes.last())
        assertEquals(4, fake.writeAttempts)
    }

    /** skeleton R18: a work item is closed, dated at the time of the request, then open again without that date; the rest of it stays. */
    @Test
    fun closesAndReopensAWorkItem() {
        val fake = FakeGitLab("test-token")
        val item = WorkItem(1, "One", WorkItemState.OPEN, "https://gitlab.example.org/group/app/-/issues/1", "Text", listOf("a"), projectId = 7)
        fake.addProject("group/app", listOf(item))
        fun ask(event: String): JsonObject {
            val answer = fake.handle("PUT", "/api/v4/projects/group%2Fapp/issues/1", emptyMap(), "test-token", """{"state_event":"$event"}""")
            assertEquals(200, answer.status)
            return Json.parseToJsonElement(answer.body).jsonObject
        }
        val started = Clock.System.now()
        val closed = ask("close")
        assertEquals("closed", closed["state"]!!.jsonPrimitive.content)
        assertTrue(Instant.parse(closed["closed_at"]!!.jsonPrimitive.content) >= started)
        // Closed again: nothing moves, its date included.
        assertEquals(closed, ask("close"))
        ask("reopen")
        assertEquals(item, fake.workItem("group/app", 1))
    }

    /** skeleton R18: a milestone is created with the next ID and changed, an empty date clearing it, the work items following its title; an unknown one is 404. */
    @Test
    fun writesMilestones() {
        val fake = FakeGitLab("test-token")
        val item = WorkItem(1, "Item 1", WorkItemState.OPEN, "https://gitlab.example.org/group/-/issues/1", milestone = "0.1")
        fake.addProject("group/app", listOf(item), listOf(Milestone(3, "0.1", true, "2026-01-01", "2026-03-31", "First")))
        val path = "/api/v4/projects/group%2Fapp/milestones"
        fun send(method: String, at: String, body: String) = fake.handle(method, "$path$at", emptyMap(), "test-token", body)
        fun titles() = Json.parseToJsonElement(fake.handle("GET", path, emptyMap(), "test-token").body).jsonArray.map { it.jsonObject["title"]!!.jsonPrimitive.content }

        val created = send("POST", "", """{"title":"0.2","due_date":"2026-06-30"}""")
        assertEquals(201, created.status)
        assertEquals("""{"id":4,"title":"0.2","state":"active","start_date":null,"due_date":"2026-06-30","description":"","web_url":""}""", created.body)
        assertEquals(listOf("0.1", "0.2"), titles())

        val changed = send("PUT", "/3", """{"title":"0.1.1","start_date":"","due_date":"2026-04-15","state_event":"close"}""")
        assertEquals("""{"id":3,"title":"0.1.1","state":"closed","start_date":null,"due_date":"2026-04-15","description":"First","web_url":""}""", changed.body)
        assertEquals("0.1.1" to "2026-04-15", fake.workItem("group/app", 1).let { it.milestone to it.milestoneDueDate })
        assertEquals("active", Json.parseToJsonElement(send("PUT", "/3", """{"state_event":"activate"}""").body).jsonObject["state"]!!.jsonPrimitive.content)
        assertEquals(404, send("PUT", "/99", """{"title":"x"}""").status)
        assertEquals(405, fake.handle("DELETE", "$path/3", emptyMap(), "test-token").status)
        assertEquals(listOf("POST", "PUT", "PUT"), fake.writes.map { it.method })
    }

    /** skeleton R18: the labels of a project are those its work items bear and those created; a label is renamed and deleted by its name, the work items following; a name taken or unknown is refused. */
    @Test
    fun writesLabels() {
        val fake = FakeGitLab("test-token")
        val item = WorkItem(1, "Item 1", WorkItemState.OPEN, "https://gitlab.example.org/group/-/issues/1", labels = listOf("theme:a", "bug"))
        fake.addProject("group/app", listOf(item, item.copy(number = 2, labels = listOf("bug"))))
        val path = "/api/v4/projects/group%2Fapp/labels"
        fun send(method: String, at: String, body: String? = null) = fake.handle(method, "$path$at", emptyMap(), "test-token", body)
        fun names() = Json.parseToJsonElement(send("GET", "").body).jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }

        assertEquals("""[{"id":1,"name":"theme:a","color":"#6699cc","is_project_label":true},{"id":2,"name":"bug","color":"#6699cc","is_project_label":true}]""", send("GET", "").body)
        val created = send("POST", "", """{"name":"theme:b","color":"#123456"}""")
        assertEquals(201 to """{"id":3,"name":"theme:b","color":"#123456","is_project_label":true}""", created.status to created.body)
        assertEquals(409, send("POST", "", """{"name":"Theme:B","color":"#123456"}""").status)

        assertEquals(200, send("PUT", "/theme%3Aa", """{"new_name":"theme:c"}""").status)
        assertEquals(listOf("theme:c", "bug"), fake.workItem("group/app", 1).labels)
        assertEquals(400, send("PUT", "/theme%3Ac", """{"new_name":"bug"}""").status)
        assertEquals(404, send("PUT", "/theme%3Aa", """{"new_name":"x"}""").status)

        assertEquals(204, send("DELETE", "/bug").status)
        assertEquals(listOf(listOf("theme:c"), emptyList()), listOf(1L, 2L).map { fake.workItem("group/app", it).labels })
        assertEquals(404, send("DELETE", "/bug").status)
        assertEquals(listOf("theme:c", "theme:b"), names())
        assertEquals(405, send("DELETE", "").status)
        // A label given to a work item exists from then on.
        fake.handle("PUT", "/api/v4/projects/group%2Fapp/issues/2", emptyMap(), "test-token", """{"add_labels":"fresh"}""")
        assertEquals(listOf("theme:c", "theme:b", "fresh"), fake.labels("group/app"))
        assertEquals(listOf("POST", "PUT", "DELETE", "PUT"), fake.writes.map { it.method })
    }

    /** skeleton R18: an upload of a project is answered as bytes at its reference, to the token only, and 404 elsewhere. */
    @Test
    fun servesTheUploadsOfAProject() {
        val fake = FakeGitLab("test-token")
        fake.addProject("group/app", emptyList())
        fake.addUpload("group/app", "/uploads/0123456789abcdef0123456789abcdef/screen shot.png", byteArrayOf(1, 2, 3))
        val path = "/api/v4/projects/group%2Fapp/uploads/0123456789abcdef0123456789abcdef"
        val answer = fake.handle("GET", "$path/screen%20shot.png", emptyMap(), "test-token")
        assertEquals(200 to listOf<Byte>(1, 2, 3), answer.status to answer.bytes?.toList())
        assertEquals(404, fake.handle("GET", "$path/other.png", emptyMap(), "test-token").status)
        assertEquals(401, fake.handle("GET", "$path/screen%20shot.png", emptyMap(), null).status)
        assertEquals(405, fake.handle("DELETE", "$path/screen%20shot.png", emptyMap(), "test-token").status)
        assertNull(fake.handle("GET", "/api/v4/projects/group%2Fapp/issues", emptyMap(), "test-token").bytes)
    }

    /** skeleton R18: the query endpoint answers the two paged queries, the work items with their parent and the issues with their last notes, by pages of 100, and an error for one set to fail. */
    @Test
    fun answersThePagedQueries() {
        val fake = FakeGitLab("test-token")
        fake.addProject("group/app", (1L..101L).map { WorkItem(it, "Item $it", if (it == 2L) WorkItemState.CLOSED else WorkItemState.OPEN, "") })
        fake.setParent("group/app", 2, 1)
        fake.setParent("group/app", 3, 7, "https://gitlab.example.org/groups/group/-/epics/7")
        fake.addTask("group/app", HierarchyItem(500, 2, "Task", WorkItemState.CLOSED, "https://gitlab.example.org/group/app/-/work_items/500"))
        fake.setNotes("group/app", 1, *(1..21).map { HumanComment("Ana Example", "Note $it", "2026-03-${it.toString().padStart(2, '0')}T10:00:00Z") to (it == 21) }.toTypedArray())
        fun ask(name: String, after: String? = null, project: String = "group/app") = Json.parseToJsonElement(
            fake.handle("POST", "/api/graphql", emptyMap(), "test-token", """{"query":"query $name(x) { y }","variables":{"fullPath":"$project","after":${after?.let { "\"$it\"" }}}}""").body,
        ).jsonObject
        fun list(answer: JsonObject, connection: String) = answer["data"]!!.jsonObject["project"]!!.jsonObject[connection]!!.jsonObject

        val first = list(ask("Hierarchy"), "workItems")
        assertEquals("""{"hasNextPage":true,"endCursor":"100"}""", first["pageInfo"].toString())
        val nodes = first["nodes"]!!.jsonArray
        assertEquals(100, nodes.size)
        assertEquals(
            """{"iid":"2","title":"Item 2","state":"CLOSED","webUrl":"https://gitlab.example.org/group/app/-/issues/2",""" +
                """"widgets":[{"type":"ASSIGNEES"},{"parent":{"iid":"1","webUrl":"https://gitlab.example.org/group/app/-/issues/1"}}]}""",
            nodes[1].toString(),
        )
        assertEquals("""{"parent":null}""", nodes[0].jsonObject["widgets"]!!.jsonArray.last().toString())
        assertEquals("""{"parent":{"iid":"7","webUrl":"https://gitlab.example.org/groups/group/-/epics/7"}}""", nodes[2].jsonObject["widgets"]!!.jsonArray.last().toString())
        val second = list(ask("Hierarchy", "100"), "workItems")
        assertEquals("""{"hasNextPage":false,"endCursor":"102"}""", second["pageInfo"].toString())
        assertEquals(
            listOf(""""101"""", """"500""""),
            second["nodes"]!!.jsonArray.map { it.jsonObject["iid"].toString() },
        )
        assertEquals("""{"parent":{"iid":"2","webUrl":"https://gitlab.example.org/group/app/-/issues/2"}}""", second["nodes"]!!.jsonArray.last().jsonObject["widgets"]!!.jsonArray.last().toString())

        // The issues, without the task, each with its 20 last notes.
        val issues = list(ask("LastComments"), "issues")
        assertEquals(100, issues["nodes"]!!.jsonArray.size)
        val notes = issues["nodes"]!!.jsonArray.first().jsonObject["notes"]!!.jsonObject["nodes"]!!.jsonArray
        assertEquals(20, notes.size)
        assertEquals("""{"system":false,"body":"Note 2","createdAt":"2026-03-02T10:00:00Z","author":{"name":"Ana Example","username":"ana example"}}""", notes.first().toString())
        assertEquals("true", notes.last().jsonObject["system"].toString())
        assertEquals(listOf(""""101""""), list(ask("LastComments", "100"), "issues")["nodes"]!!.jsonArray.map { it.jsonObject["iid"].toString() })

        assertEquals("""{"data":{"project":null}}""", ask("Hierarchy", project = "group/other").toString())
        fake.failingQueries = setOf("Hierarchy")
        assertEquals("""{"errors":[{"message":"the field of Hierarchy does not exist"}]}""", ask("Hierarchy").toString())
        assertEquals(100, list(ask("LastComments"), "issues")["nodes"]!!.jsonArray.size)
        assertEquals(0, fake.writeAttempts)
    }

    /** skeleton R18: the query endpoint answers the family a work item was given, else the work item alone, else no node; a query is no write attempt, another document is one and is refused. */
    @Test
    fun answersTheQueryEndpoint() {
        val fake = FakeGitLab("test-token")
        fake.addProject("group/app", listOf(WorkItem(1, "Item 1", WorkItemState.OPEN, "", "About 1"), WorkItem(2, "Item 2", WorkItemState.CLOSED, "")))
        fake.setFamily("group/app", WorkItemFamily(FamilyItem(1, "Item 1", "About 1", comments = listOf(HumanComment("ana", "Fine.", "2026-03-02T10:15:00Z"))), listOf(FamilyItem(101, "Task", "Do it", WorkItemState.CLOSED))))
        fun ask(project: String, number: Long, document: String = "query Family { x }", method: String = "POST") =
            fake.handle(method, "/api/graphql", emptyMap(), "test-token", """{"query":"$document","variables":{"fullPath":"$project","iid":"$number"}}""")
        fun nodes(body: String) = Json.parseToJsonElement(body).jsonObject["data"]!!.jsonObject["project"]!!.jsonObject["workItems"]!!.jsonObject["nodes"]!!.jsonArray

        assertEquals(
            """{"iid":"1","title":"Item 1","state":"OPEN","widgets":[{"description":"About 1"},""" +
                """{"discussions":{"nodes":[{"notes":{"nodes":[{"system":false,"body":"Fine.","createdAt":"2026-03-02T10:15:00Z","author":{"name":"ana","username":"ana"}}]}}]}},""" +
                """{"children":{"pageInfo":{"hasNextPage":false},"nodes":[{"iid":"101","title":"Task","state":"CLOSED","widgets":[{"description":"Do it"},{"discussions":{"nodes":[]}}]}]}}]}""",
            nodes(ask("group/app", 1).body).single().toString(),
        )
        assertEquals("""{"children":{"pageInfo":{"hasNextPage":false},"nodes":[]}}""", nodes(ask("group/app", 2).body).single().jsonObject["widgets"]!!.jsonArray.last().toString())
        assertEquals(0, nodes(ask("group/app", 9).body).size)
        assertEquals("""{"data":{"project":null}}""", ask("group/other", 1).body)
        assertEquals(0, fake.writeAttempts)
        assertEquals(401, fake.handle("POST", "/api/graphql", emptyMap(), "wrong", "{}").status)
        assertEquals(405, ask("group/app", 1, method = "GET").status)
        assertEquals("""{"errors":[{"message":"only queries are answered"}]}""", ask("group/app", 1, "mutation { x }").body)
        assertEquals(2, fake.writeAttempts)
        assertEquals(emptyList(), fake.writes)
    }

    /** skeleton R18: the label events and the milestone events of a work item are paged as the tracker gives them, empty until a test gives some. */
    @Test
    fun keepsTheHistoryOfAWorkItem() {
        val fake = FakeGitLab("test-token")
        val path = "/api/v4/projects/group%2Fapp/issues"
        fake.addProject("group/app", listOf(WorkItem(1, "One", WorkItemState.OPEN, "")))
        fun send(at: String, method: String = "GET", query: Map<String, String> = emptyMap()) = fake.handle(method, "$path$at", query, "test-token", null)
        assertEquals("[]", send("/1/resource_label_events").body)
        assertEquals("[]", send("/1/resource_milestone_events").body)
        fake.addHistory(
            "group/app", 1,
            labels = listOf(HistoryEvent(1, true, "2026-02-03T08:00:00Z", "state::ready"), HistoryEvent(2, false, "2026-02-10T08:00:00Z", "state::ready")),
            milestones = listOf(HistoryEvent(3, true, "2026-02-01T08:00:00Z", "0.2")),
        )
        val page = send("/1/resource_label_events", query = mapOf("per_page" to "1", "page" to "2"))
        assertEquals("""[{"id":2,"action":"remove","created_at":"2026-02-10T08:00:00Z","label":{"name":"state::ready"}}]""", page.body)
        assertEquals("", page.headers["X-Next-Page"])
        assertEquals("""[{"id":3,"action":"add","created_at":"2026-02-01T08:00:00Z","milestone":{"title":"0.2"}}]""", send("/1/resource_milestone_events").body)
        assertEquals(404, send("/9/resource_label_events").status)
        assertEquals(405, send("/1/resource_label_events", method = "POST").status)
        assertEquals(emptyList(), fake.writes)
    }

    /** skeleton R18: the comments of a work item are paged with their system flag, a POST adds one and is recorded, and the author of an item is answered. */
    @Test
    fun keepsTheCommentsOfAWorkItem() {
        val fake = FakeGitLab("test-token")
        val path = "/api/v4/projects/group%2Fapp/issues"
        fake.addProject("group/app", listOf(WorkItem(1, "One", WorkItemState.OPEN, "https://gitlab.example.org/group/app/-/issues/1", author = "ana")))
        fun send(method: String, at: String, body: String? = null, query: Map<String, String> = emptyMap()) = fake.handle(method, "$path$at", query, "test-token", body)
        assertEquals("ana", Json.parseToJsonElement(send("GET", "/1").body).jsonObject["author"]!!.jsonObject["username"]!!.jsonPrimitive.content)
        assertEquals("[]", send("GET", "/1/notes").body)
        fake.addComment("group/app", 1, Comment("label added", system = true))
        assertEquals(201, send("POST", "/1/notes", """{"body":"A reminder"}""").status)
        assertEquals(listOf(Comment("label added", system = true), Comment("A reminder")), fake.comments("group/app", 1))
        val page = send("GET", "/1/notes", query = mapOf("per_page" to "1", "page" to "2"))
        assertEquals("""[{"body":"A reminder","system":false}]""", page.body)
        assertEquals("", page.headers["X-Next-Page"])
        assertEquals(PlannedWrite("POST", "$path/1/notes", Json.parseToJsonElement("""{"body":"A reminder"}""").jsonObject), fake.writes.single())
        assertEquals(404, send("GET", "/9/notes").status)
        assertEquals(405, send("PUT", "/1/notes", "{}").status)
    }
}
