package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class FakeRedmineTest {
    private val fake = FakeRedmine("test-key").apply {
        addRequest(Request(101, "Export the report", "In progress", "Batch A", "1.2", null, "2026-03-02T10:00:00Z", "The body", mapOf("Site" to "North")))
        addRequest(Request(102, "First part", "New", "Batch A"), parent = 101)
        addRequest(Request(103, "Second part", "Closed", "Batch A", closedAt = "2026-03-05T08:00:00Z"), parent = 101)
    }

    private fun get(path: String, query: Map<String, String> = emptyMap(), key: String? = "test-key") = fake.handle("GET", path, query, key)

    private fun issue(response: FakeResponse) = Json.parseToJsonElement(response.body).jsonObject["issue"]!!.jsonObject

    /** providers R23: a request as Redmine answers it, its children only when asked and present, 401 to another key, 404, and the faults; the change of a description, 204, moves the time of the request; any other change, 422, and any other method, 405; each counted as a write attempt. */
    @Test
    fun answersTheReadsTheWayRedmineDoes() {
        val read = get("/issues/101.json")
        assertEquals(200, read.status)
        val issue = issue(read)
        assertEquals(101, issue["id"]!!.jsonPrimitive.long)
        assertEquals("Export the report", issue["subject"]!!.jsonPrimitive.content)
        assertEquals("In progress", issue["status"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("Batch A", issue["project"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("1.2", issue["fixed_version"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, issue["closed_on"])
        assertEquals("2026-03-02T10:00:00Z", issue["updated_on"]!!.jsonPrimitive.content)
        assertEquals("The body", issue["description"]!!.jsonPrimitive.content)
        assertEquals("""[{"id":1,"name":"Site","value":"North"}]""", issue["custom_fields"].toString())
        assertFalse("children" in issue)

        assertEquals(listOf(102L, 103L), issue(get("/issues/101.json", mapOf("include" to "children")))["children"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.long })
        val leaf = issue(get("/tracker/issues/102.json", mapOf("include" to "children")))
        assertFalse("children" in leaf)
        assertFalse("fixed_version" in leaf)

        assertEquals(401, get("/issues/101.json", key = "another").status)
        assertEquals(401, get("/issues/101.json", key = null).status)
        assertEquals(404, get("/issues/999.json").status)
        assertEquals(404, get("/news.json").status)
        assertEquals("""{"issues":[],"total_count":3}""", get("/issues.json").body)
        assertEquals(0, fake.writeAttempts)
        fun put(body: String, id: Long = 101) = fake.handle("PUT", "/issues/$id.json", emptyMap(), "test-key", body)
        assertEquals(204 to "", put("""{"issue": {"description": "New"}}""").let { it.status to it.body })
        val written = issue(get("/issues/101.json"))
        assertEquals("New" to "New", written["description"]!!.jsonPrimitive.content to fake.description(101))
        assertFalse(written["updated_on"]!!.jsonPrimitive.content == "2026-03-02T10:00:00Z")
        assertEquals(listOf(422, 422, 404), listOf(put("""{"issue": {"description": "New", "status_id": 5}}"""), put("{}"), put("{}", 999)).map { it.status })
        assertEquals(405, fake.handle("DELETE", "/issues/101.json", emptyMap(), "test-key").status)
        assertEquals(5, fake.writeAttempts)

        fake.fault = Fault.Status(503)
        assertEquals(503, get("/issues/101.json").status)
        fake.fault = Fault.Body("<html>")
        assertEquals("<html>", get("/issues/101.json").body)
        fake.fault = Fault.Redirect("https://elsewhere.example.net/login")
        assertEquals(302 to "https://elsewhere.example.net/login", get("/issues/101.json").let { it.status to it.headers["Location"] })
    }
}
