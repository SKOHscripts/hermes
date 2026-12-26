package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.core.WorkItemState
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ProductAccessTest {
    private val dir = createTempDirectory("product-access")

    /** Runs [check] on HERMES, started on the demo project as the one tracker of a product, whose access is [access]. */
    private suspend fun started(access: String?, check: suspend (page: suspend (String) -> HttpResponse, form: suspend (String, List<Pair<String, String>>) -> Unit, fake: FakeGitLab) -> Unit) {
        val fake = DemoData.fake(TEST_TOKEN)
        val server = FakeGitLabServer.start(fake)
        val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
        val tracker = """{"name": "app", "provider": "gitlab", "apiUrl": "${server.apiUrl}", "project": "${DemoData.PROJECT}"${access?.let { """, "access": "$it"""" }.orEmpty()}}"""
        val product = Json.parseToJsonElement("""{"trackers": [$tracker]}""")
        val file = dir.resolve("profile-$access.json").apply { writeText("${JsonObject(example - "deliveryTracker" - "requestTracker" + ("product" to product))}") }
        val env = inClear(mapOf("XDG_DATA_HOME" to "$dir/$access")) + (TOKEN_VARIABLE to TEST_TOKEN)
        val err = mutableListOf<String>()
        val out = mutableListOf<String>()
        val running = assertIs<Launch.Running>(launch(listOf("--profile", "$file"), env, MemoryKeyring(), out::add, err::add) { null }, "$err")
        // The dry run of a new installation is on: it is said for a tracker that it holds back, not for one that HERMES only reads.
        assertEquals(access != null, "Dry run: nothing is written to the tracker." in out, "$out")
        try {
            HttpClient().config { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                val form: suspend (String, List<Pair<String, String>>) -> Unit = { path, fields -> client.submitForm("$address$path", parameters { fields.forEach { (name, value) -> append(name, value) } }) }
                form("/refresh", emptyList())
                check({ client.get("$address$it") }, form, fake)
            }
        } finally {
            running.stop()
            server.stop()
        }
    }

    /** product R7: with a tracker that the profile gives as read-only, the default in a product, no form sends anything to it, the dry run on or off, and the page says why; the same tracker given as writable receives the write. */
    @Test
    fun sendsNoWriteToAReadOnlyTracker() = runTest {
        for (access in listOf(null, "write")) started(access) { page, form, fake ->
            for (dry in listOf("on", "off")) {
                form("/sync/dry-run", listOf("state" to dry))
                form("/milestones", listOf("title" to "0.9"))
                val said = visible(page("/milestones").bodyAsText())
                assertEquals(access == null, "app is read-only in the profile" in said, "$access $dry: $said")
                form("/work-items/7", listOf("addLabels" to "seen"))
                form("/work-items/bulk", listOf("item" to "5", "item" to "6", "addLabels" to "seen"))
                form("/categorisation/12", listOf("label" to "priority::3"))
                form("/themes", listOf("name" to "fresh"))
                form("/themes/delete", listOf("theme" to "packaging", "confirm" to "yes"))
                form("/sync", emptyList())
                assertEquals(access != null && dry == "off", fake.writeAttempts > 0, "$access $dry")
            }
        }
    }

    /** product R7: the pages show no form that would write to a read-only tracker, nor a link to one, and still show its work items; their header and the start leave the dry run out; the same pages of a writable tracker show them all. */
    @Test
    fun hidesTheFormsThatWrite() = runTest {
        val writing = mapOf(
            "/work-items" to listOf("/work-items/bulk", "/work-items/#/edit"), "/categorisation" to listOf("/categorisation/#"),
            "/milestones" to listOf("/milestones", "/milestones/#"), "/themes" to listOf("/themes", "/themes/rename", "/themes/delete", "/work-items/#/edit"),
        )
        for (access in listOf(null, "write")) started(access) { page, _, _ ->
            for ((address, forms) in writing) {
                val html = page(address).bodyAsText()
                assertEquals(access != null, "Dry run" in html, "$access $address")
                // Every form that posts and every link to an edit, the numbers left out.
                val shown = (Regex("<form action=\"([^\"]+)\" method=\"post\"").findAll(html) + Regex("<a href=\"([^\"]+/edit[^\"]*)\"").findAll(html))
                    .map { it.groupValues[1].substringBefore('?').replace(Regex("\\d+"), "#") }.toSet() - setOf("/refresh", "/refresh/history")
                assertEquals(if (access == null) emptySet() else forms.toSet(), shown, "$access $address")
                if (address == "/work-items") assertEquals(access != null, "name=\"item\"" in html, "$access: the boxes of the selection")
            }
            val open = DemoData.workItems.filter { it.state == WorkItemState.OPEN }
            assertEquals(emptyList(), open.filterNot { it.title in visible(page("/work-items").bodyAsText()) }, "$access")
            assertEquals(if (access == null) HttpStatusCode.NotFound else HttpStatusCode.OK, page("/work-items/7/edit").status)
        }
    }
}
