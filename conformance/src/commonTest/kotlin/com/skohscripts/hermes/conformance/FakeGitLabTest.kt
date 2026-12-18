package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Link
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.PlannedWrite
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
