package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DemoTest {
    /** skeleton R14, R19, R20: `hermes --demo` serves the twelve demo work items over HTTP, read from the synthetic tracker on loopback with the token "demo-token", and writes nothing. */
    @Test
    fun demoServesTheDemoProjectOverHttp() = runTest {
        val out = mutableListOf<String>()
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), emptyMap(), MemoryKeyring(), out::add, {}, invented = ::smallProject) { null })
        try {
            assertTrue(Regex("Demo tracker at http://127\\.0\\.0\\.1:\\d+/api/v4, project example-group/example-project, token demo-token\\.").matches(out[0]), out[0])
            assertTrue(out[2].endsWith("/work-items (profile example). Press Ctrl+C to stop."), out[2])
            HttpClient().use { client ->
                // The page opens on the open items (backlog R2) and counts them among those of the cache (R3).
                val first = client.get("http://127.0.0.1:${running.port}/work-items").bodyAsText()
                assertTrue("8 of 12 work items · 4 tracked requests (50 %)" in visible(first), visible(first))
                val response = client.get("http://127.0.0.1:${running.port}/work-items?state=all")
                assertEquals(HttpStatusCode.OK, response.status)
                val html = response.bodyAsText()
                assertTrue("12 work items · " in visible(html), html)
                assertTrue("<p class=\"muted\">example-group/example-project on 127.0.0.1 · last refresh " in html, html)
                // A title is followed by its line under it, or by the block of its folded values.
                for (item in DemoData.workItems) assertTrue(Regex(">\\s*" + Regex.escape(item.title) + "\\s*<").containsMatchIn(html), item.title)
            }
            assertEquals(0, running.demo!!.writeAttempts)
        } finally {
            running.stop()
        }
    }

    /** skeleton R25: the demo runs on the example on purpose: none of its pages says that a word comes from the example, nor that its project lacks a label (dry-run R4, R8), whether it writes or holds back. */
    @Test
    fun saysNoWordOfTheExample() = runTest {
        for (options in listOf(emptyList(), listOf("--dry-run"))) {
            val running = assertIs<Launch.Running>(launch(listOf("--demo") + options, emptyMap(), MemoryKeyring(), {}, {}, invented = ::smallProject) { null })
            try {
                HttpClient { followRedirects = false }.use { client ->
                    val address = "http://127.0.0.1:${running.port}"
                    client.submitForm("$address/links", parameters { append("request", "4021"); append("workItems", "5,11") })
                    client.submitForm("$address/links", parameters { append("request", "4024"); append("workItems", "7") })
                    val preview = visible(client.get("$address/sync/preview").bodyAsText())
                    assertTrue("Labels added: version:0.2" in preview, preview)
                    client.submitForm("$address/sync")
                    while (client.get("$address/sync/progress").status != HttpStatusCode.SeeOther) Thread.sleep(20)
                    for (page in listOf("/sync", "/sync/preview", "/sync/held", "/links", "/milestones", "/work-items?milestone=0.2", "/report")) {
                        val html = visible(client.get("$address$page").bodyAsText())
                        for (part in listOf("the example", "not in the project", "in the project: the tracker")) assertTrue(part !in html, "$page: $part\n$html")
                    }
                }
            } finally {
                running.stop()
            }
        }
    }

    /** skeleton R19, R34: the demo starts with links whose states differ; "To do" names the request that blocks a work item; nothing is written. */
    @Test
    fun demoShowsItsLinks() = runTest {
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), emptyMap(), MemoryKeyring(), {}, {}, invented = ::smallProject) { null })
        try {
            HttpClient().use { client ->
                val address = "http://127.0.0.1:${running.port}"
                val figures = visible(client.get("$address/links").bodyAsText())
                for (part in listOf("links 7 to synchronise 0", "arbitrated, mean 1", "Batch A: 4 links", "Batch B: 3 links", "to close", "reopened", "without work item 1")) {
                    assertTrue(part in figures, "$part\n$figures")
                }
                val toDo = visible(client.get("$address/to-do").bodyAsText())
                assertTrue("#4027" in toDo, toDo)
                // skeleton R34: every page says that it is the demo.
                for (page in listOf("", "links", "to-do", "features")) assertTrue("This is the demo" in client.get("$address/$page").bodyAsText(), page)
            }
            assertEquals(0, running.demo!!.writeAttempts)
        } finally {
            running.stop()
        }
    }

    /** skeleton R22: the demo serves a synthetic request tracker with the key "demo-key", so that a link is recorded, its sub-requests discovered and its requests read. */
    @Test
    fun demoSynchronisesALink() = runTest {
        val out = mutableListOf<String>()
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), emptyMap(), MemoryKeyring(), out::add, {}, invented = ::smallProject) { null })
        try {
            assertTrue(Regex("Demo request tracker at http://127\\.0\\.0\\.1:\\d+, requests 4021 to 4031, key demo-key\\.").matches(out[1]), out[1])
            HttpClient().use { client ->
                val address = "http://127.0.0.1:${running.port}/links"
                assertEquals(HttpStatusCode.SeeOther, client.submitForm(address, parameters { append("request", "4021"); append("workItems", "5") }).status)
                assertTrue("Link of request #4021 recorded. Sub-requests linked: #4022, #4023." in client.get(address).bodyAsText())
                assertEquals(HttpStatusCode.SeeOther, client.submitForm("$address/sync").status)
                val html = visible(client.get(address).bodyAsText())
                for (part in listOf(
                    "Synchronised: 10 requests read, 0 failed, 0 sub-requests discovered. Work items: 9 changed, 0 failed; related marks added: 2.", "Batch A: 7 links", "#4021 Export the work items In progress 0.2 Customer: Team A",
                    "#4022 Export the work items as CSV sub-request of #4021 Resolved", "#4023 Export the work items as PDF sub-request of #4021 New",
                )) assertTrue(part in html, "$part\n$html")
            }
            // The demo profile gives a prefix to the version labels: the sync wrote the one of the requests.
            assertEquals(listOf("version:0.2"), running.demo!!.workItem(DemoData.PROJECT, 5).labels.filter { it.startsWith("version:") })
        } finally {
            running.stop()
        }
    }
}
