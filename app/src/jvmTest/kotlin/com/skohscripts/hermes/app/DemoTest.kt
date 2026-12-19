package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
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
        val running = assertIs<Launch.Running>(launch(listOf("--demo"), emptyMap(), MemoryKeyring(), out::add, {}) { null })
        try {
            assertTrue(Regex("Demo tracker at http://127\\.0\\.0\\.1:\\d+/api/v4, project example-group/example-project, token demo-token\\.").matches(out[0]), out[0])
            assertTrue(out[1].endsWith("/work-items (profile example). Press Ctrl+C to stop."), out[1])
            HttpClient().use { client ->
                val response = client.get("http://127.0.0.1:${running.port}/work-items")
                assertEquals(HttpStatusCode.OK, response.status)
                val html = response.bodyAsText()
                assertTrue("<p>12 work items in the cache.</p>" in html, html)
                assertTrue("<p>example-group/example-project on 127.0.0.1</p>" in html, html)
                for (item in DemoData.workItems) assertTrue(">${item.title}<" in html, item.title)
            }
            assertEquals(0, running.demo!!.writeAttempts)
        } finally {
            running.stop()
        }
    }
}
