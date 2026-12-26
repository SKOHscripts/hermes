package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLabServer
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.parameters
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ProductAccessTest {
    private val dir = createTempDirectory("product-access")

    /** product R7: with a tracker that the profile gives as read-only, the default in a product, no form sends anything to it, the dry run on or off, and the page says why; the same tracker given as writable receives the write. */
    @Test
    fun sendsNoWriteToAReadOnlyTracker() = runTest {
        for (access in listOf(null, "write")) {
            val fake = DemoData.fake(TEST_TOKEN)
            val server = FakeGitLabServer.start(fake)
            val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
            val profile = buildJsonObject {
                (example - "deliveryTracker" - "requestTracker").forEach { (key, value) -> put(key, value) }
                putJsonObject("product") {
                    putJsonArray("trackers") {
                        add(
                            buildJsonObject {
                                put("name", "app")
                                put("provider", "gitlab")
                                put("apiUrl", server.apiUrl)
                                put("project", DemoData.PROJECT)
                                access?.let { put("access", it) }
                            },
                        )
                    }
                }
            }
            val file = dir.resolve("profile-$access.json").apply { writeText("$profile") }
            val env = inClear(mapOf("XDG_DATA_HOME" to "$dir/$access")) + (TOKEN_VARIABLE to TEST_TOKEN)
            val err = mutableListOf<String>()
            val running = assertIs<Launch.Running>(launch(listOf("--profile", "$file"), env, MemoryKeyring(), {}, err::add) { null }, "$err")
            try {
                HttpClient().config { followRedirects = false }.use { client ->
                    val address = "http://127.0.0.1:${running.port}"
                    suspend fun form(path: String, vararg fields: Pair<String, String>) = client.submitForm("$address$path", parameters { fields.forEach { (name, value) -> append(name, value) } })
                    form("/refresh")
                    for (dry in listOf("on", "off")) {
                        form("/sync/dry-run", "state" to dry)
                        form("/milestones", "title" to "0.9")
                        val said = visible(client.get("$address/milestones").bodyAsText())
                        assertEquals(access == null && dry == "off", "app is read-only in the profile" in said, "$access $dry: $said")
                        form("/work-items/7", "addLabels" to "seen")
                        form("/work-items/bulk", "item" to "5", "item" to "6", "addLabels" to "seen")
                        form("/categorisation/12", "label" to "priority::3")
                        form("/themes", "name" to "fresh")
                        form("/themes/delete", "theme" to "packaging", "confirm" to "yes")
                        form("/sync")
                        assertEquals(access != null && dry == "off", fake.writeAttempts > 0, "$access $dry")
                    }
                }
            } finally {
                running.stop()
                server.stop()
            }
        }
    }
}
