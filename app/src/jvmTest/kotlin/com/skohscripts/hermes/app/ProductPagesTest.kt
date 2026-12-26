package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pages over a product of three trackers, app and lib, which HERMES writes to, and site, which it reads; each has a work item 12. */
class ProductPagesTest {
    private val store = LocalStore.open(createTempDirectory("product-pages").resolve("local.db"))
    private val err = mutableListOf<String>()
    private val notice = Notice()
    private val names = listOf("app", "lib", "site")
    private val product = run {
        val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
        fun tracker(name: String, more: String) = """{"name": "$name", "provider": "gitlab", "apiUrl": "https://$name.example.org/api/v4", "project": "group/$name"$more}"""
        val lib = """, "access": "write", "context": {"dependencies": {"workflowStates": ["todo", "doing"]}, "workQueues": {"solvableState": "todo"}}"""
        val trackers = listOf(tracker("app", """, "access": "write""""), tracker("lib", lib), tracker("site", ""))
        parseProduct("${JsonObject(example - "deliveryTracker" - "requestTracker" + ("product" to Json.parseToJsonElement("""{"trackers": $trackers}""")))}")
    }
    private val fakes = names.associateWith { name ->
        val items = listOf(WorkItem(12, "Twelve of $name", WorkItemState.OPEN, ""), WorkItem(13, "Thirteen of $name", WorkItemState.OPEN, ""))
        val milestones = if (name == "app") listOf(Milestone(1, "0.1", true)) else listOf(Milestone(1, "2.0", true))
        store.replaceProjectCache("https://$name.example.org/api/v4", "group/$name", items, milestones)
        FakeGitLab("token-$name").apply { addProject("group/$name", items, milestones) }
    }
    private val dryRuns = product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }
    private val trackers = reach(product, names.map { "token-$it" }, dryRuns, Stores(store, null, emptyList())) { mockClient(fakes.getValue(Url(it).host.substringBefore('.'))) }

    @AfterTest
    fun close() = store.close()

    private fun pages(check: suspend (HttpClient) -> Unit) = testApplication {
        application {
            backlogEdit(trackers, store, notice, err::add)
            dryRunPages(trackers, store, notice)
        }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>): HttpResponse =
        post(path) { setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } })) }

    /** The labels that the cache and the tracker of that name give its work item. */
    private fun labels(name: String, number: Long): List<String> = store.workItems("https://$name.example.org/api/v4", "group/$name").single { it.number == number }.labels

    private fun writes() = names.map { fakes.getValue(it).writeAttempts }

    /** product R4: the edit of a work item is at the address of its tracker, in the words of that tracker, and reaches no other; a number alone, and a tracker that HERMES only reads, have none. */
    @Test
    fun writesToTheTrackerOfTheItem() = pages { client ->
        val html = client.get("/work-items/lib/12/edit").bodyAsText()
        assertTrue("<h1>lib#12 Twelve of lib</h1>" in html, html)
        assertTrue("<form action=\"/work-items/lib/12\" method=\"post\">" in html, html)
        for (own in listOf("todo", "doing", "2.0")) assertTrue("<option value=\"$own\">" in html, own)
        for (other in product.trackers.first().dependencies!!.workflowStates + "0.1") assertFalse("<option value=\"$other\">" in html, other)

        assertEquals(HttpStatusCode.SeeOther, client.form("/work-items/lib/12", "state" to "doing").status)
        assertEquals("lib#12 changed.", notice.take()?.text)
        assertEquals(listOf(0, 1, 0), writes())
        assertEquals(listOf(emptyList(), listOf("doing"), emptyList()), names.map { labels(it, 12) })

        for (address in listOf("/work-items/12", "/work-items/other/12", "/work-items/lib/99")) {
            assertEquals(HttpStatusCode.NotFound, client.get("$address/edit").status, address)
            assertEquals(HttpStatusCode.NotFound, client.form(address, "addLabels" to "seen").status, address)
        }
        assertEquals(HttpStatusCode.NotFound, client.get("/work-items/site/12/edit").status)
        client.form("/work-items/site/12", "addLabels" to "seen")
        assertEquals("The change of site#12 failed: site is read-only in the profile.", notice.take()?.text)
        assertEquals(listOf(0, 1, 0), writes())
    }

    /** product R4: the change of several work items is written to the tracker of each, with its own milestones; what a tracker lacks is said, and a number alone selects nothing. */
    @Test
    fun changesTheItemsOfSeveralTrackers() = pages { client ->
        val both = arrayOf("item" to "app#12", "item" to "lib#12")
        assertEquals("/work-items", client.form("/work-items/bulk", *both, "item" to "13", "addLabels" to "seen").headers[HttpHeaders.Location])
        assertEquals("Changed: 2. Already as asked: 0." to false, notice.take()?.let { it.text to it.failed })
        assertEquals(listOf(1, 1, 0), writes())
        assertEquals(listOf(listOf("seen"), listOf("seen"), emptyList()), names.map { labels(it, 12) })
        assertEquals(listOf(emptyList(), emptyList(), emptyList<String>()), names.map { labels(it, 13) })

        // "0.1" is a milestone of app: lib says that it has none of that name, and its item is not "already as asked".
        client.form("/work-items/bulk", *both, "milestone" to "0.1")
        assertEquals("Changed: 1. Already as asked: 0. lib has no milestone 0.1." to true, notice.take()?.let { it.text to it.failed })
        client.form("/work-items/bulk", *both, "item" to "site#12", "addLabels" to "late")
        assertEquals("Changed: 2. Already as asked: 0. Failed: site#12 (site is read-only in the profile)." to true, notice.take()?.let { it.text to it.failed })
        assertEquals(listOf("edit: site#12: site is read-only in the profile"), err)
        assertEquals(listOf(3, 2, 0), writes())
    }

    /** product R4: each tracker follows its own dry run; the page of what was held back has a block for each one that held its writes, and says what the others received. */
    @Test
    fun holdsTheWritesOfEachTracker() = pages { client ->
        dryRuns[1].turn(true)
        val both = arrayOf("item" to "app#12", "item" to "lib#12", "addLabels" to "seen")
        assertEquals(HELD_PAGE, client.form("/work-items/bulk", *both).headers[HttpHeaders.Location])
        assertEquals(listOf(1, 0, 0), writes())
        val one = visible(client.get(HELD_PAGE).bodyAsText())
        assertTrue("Changed: 1. Already as asked: 0." in one, one)
        assertTrue("lib#12 Twelve of lib" in one, one)
        assertFalse("Twelve of app" in one, one)

        dryRuns[0].turn(true)
        client.form("/work-items/bulk", "item" to "app#13", "item" to "lib#13", "addLabels" to "seen")
        val all = visible(client.get(HELD_PAGE).bodyAsText())
        for (row in listOf("app group/app on app.example.org", "app#13 Thirteen of app", "lib group/lib on lib.example.org", "lib#13 Thirteen of lib")) assertTrue(row in all, "$row\n$all")
        assertFalse("Changed:" in all, all)

        // The last operation alone is shown, whichever tracker held it.
        dryRuns[0].turn(false)
        client.form("/work-items/bulk", "item" to "lib#12", "addLabels" to "later")
        assertFalse("Thirteen" in visible(client.get(HELD_PAGE).bodyAsText()))
        assertEquals(listOf(1, 0, 0), writes())
    }
}
