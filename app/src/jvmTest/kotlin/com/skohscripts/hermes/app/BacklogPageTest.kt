package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class BacklogPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("backlog-test").resolve("hermes.db"))

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, vararg labels: String, title: String = "Title $number", open: Boolean = true, milestone: String? = null, assignees: List<String> = emptyList(), updated: String? = "2026-03-10T08:00:00Z", webUrl: String = "https://gitlab.example.org/$PROJECT/-/issues/$number") =
        WorkItem(number, title, if (open) WorkItemState.OPEN else WorkItemState.CLOSED, webUrl, labels = labels.toList(), milestone = milestone, assignees = assignees, updatedAt = updated)

    private fun cache(vararg items: WorkItem) {
        store.replaceProjectCache(API, PROJECT, items.toList(), emptyList())
    }

    private fun pages(profile: Profile = example, check: suspend (HttpClient) -> Unit) = testApplication {
        application { backlogPage(profile, store, Notice()) { LocalDate.parse("2026-03-18") } }
        check(createClient { followRedirects = false })
    }

    private fun numbers(html: String) = rows(html).mapNotNull { it.getOrNull(1)?.takeIf { cell -> cell.startsWith("#") } }

    /** backlog R1: the page shows the cached work items with its header and the refresh line; an empty cache asks for a refresh. */
    @Test
    fun showsTheCachedWorkItems() = pages { client ->
        val empty = client.get("/work-items")
        assertEquals(HttpStatusCode.OK, empty.status)
        val nothing = empty.bodyAsText()
        for (part in listOf(
            "<html lang=\"en\">", "<title>Work items · HERMES</title>", "name=\"viewport\"", "<h1>Work items</h1>",
            "<p>example-group/example-project on gitlab.example.org</p>", "<p>0 work items in the cache.</p>", "Never refreshed.",
            "<form action=\"/refresh?back=%2Fwork-items\" method=\"post\">", "<p>The cache holds no work item: refresh the backlog.</p>",
            "<a href=\"/work-items\" aria-current=\"page\">Work items</a>", "<a href=\"/to-do\">To do</a>",
        )) assertTrue(part in nothing, part)
        for (absent in listOf("<table", "action=\"/work-items\"", "work-items.csv", "<details")) assertFalse(absent in nothing, absent)

        cache(item(1))
        assertTrue("<p>1 work item in the cache.</p>" in client.get("/work-items").bodyAsText())
        cache(item(2, open = false), item(1), item(3))
        val html = client.get("/work-items").bodyAsText()
        assertTrue("<p>3 work items in the cache.</p>" in html, html)
        assertEquals(listOf("#1", "#2", "#3"), numbers(html))
        assertTrue("<caption>Work items of example-group/example-project</caption>" in html, html)
        assertTrue(Regex("Last refresh: \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}\\.").containsMatchIn(html), html)
    }

    /** backlog R2: the address filters by state, milestone and label, together; the form lists what the cache carries, and each active filter can be removed. */
    @Test
    fun filtersByTheAddress() = pages { client ->
        cache(
            item(1, "bug", "theme:core", milestone = "1.0"),
            item(2, "bug", open = false, milestone = "1.0"),
            item(3, "theme:core", milestone = "Next & <later>"),
            item(4),
        )
        suspend fun shown(query: String) = numbers(client.get("/work-items$query").bodyAsText())
        assertEquals(listOf("#1", "#2", "#3", "#4"), shown(""))
        assertEquals(listOf("#1", "#3", "#4"), shown("?state=open"))
        assertEquals(listOf("#2"), shown("?state=closed"))
        assertEquals(listOf("#1", "#2"), shown("?milestone=1.0"))
        assertEquals(listOf("#3"), shown("?milestone=Next+%26+%3Clater%3E"))
        assertEquals(listOf("#1", "#3"), shown("?label=theme:core"))
        assertEquals(listOf("#1"), shown("?state=open&milestone=1.0&label=bug"))
        // Ignored: an empty value, another state, another parameter.
        assertEquals(listOf("#1", "#2", "#3", "#4"), shown("?state=&milestone=&label=&type=dev"))
        assertEquals(listOf("#1", "#2", "#3", "#4"), shown("?state=opened"))

        val html = client.get("/work-items?state=open&milestone=1.0").bodyAsText()
        assertTrue("<form action=\"/work-items\" method=\"get\">" in html, html)
        fun options(name: String) = Regex("<option value=\"([^\"]*)\"( selected=\"selected\")?>").findAll(html.substringAfter("<select name=\"$name\">").substringBefore("</select>"))
            .map { it.groupValues[1] + if (it.groupValues[2].isEmpty()) "" else "*" }.toList()
        assertEquals(listOf("", "open*", "closed"), options("state"))
        assertEquals(listOf("", "1.0*", "Next &amp; &lt;later&gt;"), options("milestone"))
        assertEquals(listOf("", "bug", "theme:core"), options("label"))
        assertTrue(Regex("<label>State\\s").containsMatchIn(html) && Regex("<label>Milestone\\s").containsMatchIn(html) && Regex("<label>Label\\s").containsMatchIn(html), html)
        assertTrue("<a href=\"/work-items?milestone=1.0\">State: open</a>" in html, html)
        assertTrue("<a href=\"/work-items?state=open\">Milestone: 1.0</a>" in html, html)
        assertTrue("<a href=\"/work-items\">Clear all</a>" in html, html)
        assertFalse("Clear all" in client.get("/work-items").bodyAsText())
        assertTrue("<a href=\"/work-items?state=closed\">Label: theme:core</a>" in client.get("/work-items?state=closed&label=theme:core").bodyAsText())

        // A filter that nothing passes: the message, and the filter still shown to be removed.
        val none = client.get("/work-items?milestone=2.0").bodyAsText()
        assertTrue("<p>No work item passes these filters.</p>" in none, none)
        assertTrue("<a href=\"/work-items\">Milestone: 2.0</a>" in none, none)
        assertFalse("<table" in none)
        assertFalse("<details" in none)
    }

    /** backlog R3: the counters count the filtered list, and each links to its own filter only. */
    @Test
    fun countsTheFilteredList() = pages { client ->
        cache(item(1, milestone = "1.0"), item(2, open = false, milestone = "1.0"), item(3, open = false, milestone = "1.0"), item(4))
        val all = client.get("/work-items").bodyAsText()
        assertTrue("<a href=\"/work-items\">4 work items</a> · <a href=\"/work-items?state=open\">2 open</a> · <a href=\"/work-items?state=closed\">2 closed</a>" in all, all)
        val filtered = client.get("/work-items?milestone=1.0").bodyAsText()
        assertTrue("<a href=\"/work-items\">3 work items</a> · <a href=\"/work-items?state=open\">1 open</a> · <a href=\"/work-items?state=closed\">2 closed</a>" in filtered, filtered)
        val one = client.get("/work-items?milestone=1.0&state=open").bodyAsText()
        assertTrue("<a href=\"/work-items\">1 work item</a> · <a href=\"/work-items?state=open\">1 open</a> · <a href=\"/work-items?state=closed\">0 closed</a>" in one, one)
    }

    /** backlog R4, R5: one row per item, by number, with its columns and its completeness as text. */
    @Test
    fun listsEachWorkItemInARow() {
        cache(
            item(2, "state::doing", "theme:core", "bug", title = "<b>Bold</b> & co", milestone = "1.0", assignees = listOf("ana", "ben")),
            item(1, open = false, updated = null, webUrl = "javascript:alert(1)"),
            item(3, "state::Ready", "state::doing", milestone = "1.0"),
        )
        pages { client ->
            val html = client.get("/work-items").bodyAsText()
            assertEquals(
                listOf(
                    listOf("", "Item", "Title", "State", "Milestone", "Assignees", "Labels", "Completeness", "Updated", "Edit"),
                    listOf("", "#1", "Title 1", "closed", "", "", "", "0/4: no workflow state, no theme, no milestone, no assignee", "", ""),
                    listOf("", "#2", "<b>Bold</b> & co", "open", "1.0", "ana, ben", "state::doing, theme:core, bug", "4/4", "2026-03-10", "Edit #2"),
                    listOf("", "#3", "Title 3", "open", "1.0", "", "state::Ready, state::doing", "2/4: no theme, no assignee", "2026-03-10", "Edit #3"),
                ),
                rows(html),
            )
            assertTrue("<th scope=\"col\">Item</th>" in html, html)
            assertTrue("<td><a href=\"https://gitlab.example.org/$PROJECT/-/issues/2\">#2</a></td>" in html, html)
            assertTrue("<td>#1</td>" in html, html)
            assertFalse("javascript:" in html)
            assertTrue("&lt;b&gt;Bold&lt;/b&gt; &amp; co" in html)
            assertTrue("<p>Completeness counts one point for each of: workflow state, theme, milestone, assignee.</p>" in html, html)
        }
        // A profile that cannot tell a state or a theme does not count them.
        pages(example.copy(dependencies = null)) { client ->
            val html = client.get("/work-items").bodyAsText()
            assertEquals(listOf("0/2: no milestone, no assignee", "2/2", "1/2: no assignee"), rows(html).drop(1).map { it[7] })
            assertTrue("<p>Completeness counts one point for each of: milestone, assignee.</p>" in html, html)
        }
    }

    /** backlog R6: the folded panel counts the open items of the filtered list that lack a milestone, an assignee or a label, and lists the stale ones. */
    @Test
    fun showsTheHygieneOfTheOpenItems() = pages { client ->
        cache(
            item(1, "bug", milestone = "1.0", assignees = listOf("ana")),
            item(2, updated = "2026-02-16T10:00:00Z", milestone = "1.0"),
            item(3, "bug", updated = "2026-01-02T10:00:00Z"),
            item(4, open = false, updated = "2025-01-01T10:00:00Z"),
        )
        val html = client.get("/work-items").bodyAsText()
        val panel = html.substringAfter("<details>").substringBefore("</details>")
        assertFalse("<details open" in html)
        assertTrue("<summary>Backlog hygiene</summary>" in panel, html)
        assertTrue("Among the 3 open work items: 1 without milestone · 2 without assignee · 1 without label · 2 not updated for 30 days or more." in visible(panel), visible(panel))
        assertTrue("#2 Title 2 · last updated on 2026-02-16 #3 Title 3 · last updated on 2026-01-02" in visible(panel), visible(panel))
        assertTrue("<a href=\"https://gitlab.example.org/$PROJECT/-/issues/3\">#3</a>" in panel, panel)
        assertFalse("+ " in panel)

        val filtered = visible(client.get("/work-items?milestone=1.0").bodyAsText())
        assertTrue("Among the 2 open work items: 0 without milestone · 1 without assignee · 1 without label · 1 not updated for 30 days or more." in filtered, filtered)
        assertTrue("Among the 2 open work items: 1 without milestone · 1 without assignee · 0 without label · 1 not updated for 30 days or more." in visible(client.get("/work-items?label=bug").bodyAsText()))
        assertFalse("<details" in client.get("/work-items?state=closed").bodyAsText())

        cache(*(1L..23L).map { item(it, updated = "2025-12-01T00:00:00Z") }.toTypedArray())
        val many = visible(client.get("/work-items").bodyAsText())
        assertTrue("23 not updated for 30 days or more." in many, many)
        assertTrue("#20 Title 20 · last updated on 2025-12-01 + 3 more." in many, many)
    }

    /** backlog R7: the export is the filtered list as a CSV file in UTF-8 with its byte-order mark, and the page links to it with its filters. */
    @Test
    fun exportsTheFilteredListAsCsv() = pages { client ->
        cache(
            item(1, "bug", title = "Déjà vu; again", milestone = "1.0"),
            item(2, open = false, milestone = "1.0").copy(description = "## Blocked by\n\n#1\n"),
            item(3, title = "=cmd()"),
        )
        val answer = client.get("/work-items.csv?milestone=1.0")
        assertEquals(HttpStatusCode.OK, answer.status)
        assertEquals("text/csv; charset=UTF-8", answer.headers[HttpHeaders.ContentType])
        assertEquals("attachment; filename=\"work-items.csv\"", answer.headers[HttpHeaders.ContentDisposition])
        val bytes = answer.readRawBytes()
        assertContentEquals(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), bytes.take(3).toByteArray())
        assertEquals(
            listOf(
                "number;title;state;labels;milestone;milestone_due;assignees;author;created;closed;updated;weight;blocked_by_work_items;blocked_by_requests;link",
                "1;\"Déjà vu; again\";open;bug;1.0;;;;;;2026-03-10T08:00:00Z;;;;https://gitlab.example.org/$PROJECT/-/issues/1",
                "2;Title 2;closed;;1.0;;;;;;2026-03-10T08:00:00Z;;1;;https://gitlab.example.org/$PROJECT/-/issues/2",
                "",
            ),
            String(bytes.drop(3).toByteArray(), Charsets.UTF_8).split("\r\n"),
        )
        assertTrue("\r\n3;'=cmd();open;" in client.get("/work-items.csv").bodyAsText())
        assertEquals(2, client.get("/work-items.csv?state=open").bodyAsText().trim().lines().size - 1)
        assertTrue("<a href=\"/work-items.csv?state=open&amp;milestone=1.0\">Export as CSV</a>" in client.get("/work-items?state=open&milestone=1.0").bodyAsText())
        assertTrue("<a href=\"/work-items.csv\">Export as CSV</a>" in client.get("/work-items").bodyAsText())
    }

    /** skeleton R11: `/` redirects (303) to /work-items; any other path or method is 404. */
    @Test
    fun rootRedirectsAndOthersAreNotFound() = pages { client ->
        val root = client.get("/")
        assertEquals(HttpStatusCode.SeeOther, root.status)
        assertEquals("/work-items", root.headers[HttpHeaders.Location])
        assertEquals(HttpStatusCode.NotFound, client.get("/other").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/work-items/1").status)
        assertEquals(HttpStatusCode.NotFound, client.post("/work-items").status)
    }
}
