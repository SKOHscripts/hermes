package com.skohscripts.hermes.providers

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.FakeResponse
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.providers.github.gitHubClient
import com.skohscripts.hermes.providers.redmine.redmineClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val TOKEN = "RECOGNISABLE-test-token"
private const val GITLAB = "https://gitlab.example.org/api/v4"
private const val APP = "example-group/app"

class TrackerProbeTest {
    private val asked = mutableListOf<HttpRequestData>()

    private fun answering(answer: (HttpRequestData) -> FakeResponse) = HttpClient(
        MockEngine { request ->
            asked += request
            val said = answer(request)
            respond(said.body, HttpStatusCode.fromValue(said.status), headersOf(*said.headers.map { (name, value) -> name to listOf(value) }.toTypedArray()))
        },
    )

    private fun gitLab(fake: FakeGitLab) = answering { fake.handle(it.method.value, it.url.encodedPath, emptyMap(), it.headers["PRIVATE-TOKEN"]) }

    private suspend fun refusal(client: HttpClient, provider: String = "gitlab", api: String = GITLAB, project: String = APP, token: String = TOKEN) =
        assertFailsWith<TrackerException> { client.probe(provider, api, project, token) }.message

    /** settings R20: one test says the name of the project, how many work items it holds and what the token may do, for each provider, and writes nothing. */
    @Test
    fun readsATrackerOnce() = runTest {
        val lab = FakeGitLab(TOKEN).apply { addProject(APP, List(3) { WorkItem(it + 1L, "Item", WorkItemState.OPEN, webUrl = "") }) }
        assertEquals(TrackerProbe("example-group / app", 3, TokenRights.WRITES), gitLab(lab).probe("gitlab", "$GITLAB/", APP, TOKEN))
        lab.scope = "read_api"
        assertEquals(TokenRights.READS, gitLab(lab).probe("gitlab", GITLAB, APP, TOKEN).rights)
        assertEquals(0, lab.writeAttempts)

        val hub = FakeGitHub(TOKEN).apply { addRepository("example-org/site", 1, listOf(WorkItem(1, "Item", WorkItemState.OPEN, webUrl = ""))) }
        assertEquals(TrackerProbe("example-org/site", 1, TokenRights.WRITES), gitHubClient(hub) { asked += it }.probe("github", "https://api.github.com", "example-org/site", TOKEN))

        val desk = FakeRedmine(TOKEN).apply { for (id in 1L..2) addRequest(Request(id, "Request", "New", "Help desk")) }
        val redmine = redmineClient(desk) { asked += it }
        assertEquals(TrackerProbe("Help desk", 2, TokenRights.UNSAID), redmine.probe("redmine", "https://requests.example.org", "help-desk", TOKEN))
        assertEquals(TrackerProbe(null, 2, TokenRights.UNSAID), redmine.probe("redmine", "https://requests.example.org", "", TOKEN))
        assertEquals(0, desk.writeAttempts)
        assertEquals(setOf("gitlab.example.org", "api.github.com", "requests.example.org"), asked.map { it.url.host }.toSet())
    }

    /** settings R20: what a tracker does not say of its token or of its size is left out, and does not fail the test. */
    @Test
    fun saysOnlyWhatTheTrackerSays() = runTest {
        val silent = answering { if (it.url.encodedPath.endsWith("app")) FakeResponse(200, body = """{"name_with_namespace":"Example / App","permissions":{"project_access":null}}""") else FakeResponse(403) }
        assertEquals(TrackerProbe("Example / App", null, TokenRights.UNSAID), silent.probe("gitlab", GITLAB, APP, TOKEN))
        fun gitHub(permission: String, vararg headers: Pair<String, String>) =
            answering { FakeResponse(200, headers.toMap(), """{"data":{"repository":{"nameWithOwner":"example-org/site","viewerPermission":"$permission","issues":{"totalCount":12000}}}}""") }
        suspend fun rights(client: HttpClient) = client.probe("github", "https://github.example.org/api/v3", "example-org/site", TOKEN).rights
        // A token limited to some projects gives no scope: the right that comes back is that of the person.
        assertEquals(listOf(TokenRights.UNSAID, TokenRights.READS, TokenRights.READS), listOf(rights(gitHub("ADMIN")), rights(gitHub("READ")), rights(gitHub("ADMIN", "X-OAuth-Scopes" to "read:org"))))
        assertEquals("https://github.example.org/api/graphql", "${asked.last().url}")
    }

    /** settings R20, R17: a test that fails gives the error of the connectors; without a token nothing is asked, and a redirection is never followed with it. */
    @Test
    fun saysWhyItCannotRead() = runTest {
        val lab = FakeGitLab(TOKEN).apply { addProject(APP, emptyList()) }
        assertEquals("the token was refused (HTTP 401)", refusal(gitLab(lab), token = "other"))
        for ((provider, project) in listOf("gitlab" to "example-group/none", "redmine" to "none")) {
            assertEquals("project $project was not found (HTTP 404)", refusal(answering { FakeResponse(404) }, provider, project = project))
        }
        asked.clear()
        assertEquals("the tracker has no token, give it on the page \"Settings\"", refusal(gitLab(lab), token = ""))
        assertEquals(emptyList(), asked)
        for (provider in listOf("gitlab", "github", "redmine")) {
            asked.clear()
            refusal(answering { FakeResponse(302, mapOf("Location" to "https://other.example.org/")) }, provider)
            assertEquals(listOf("gitlab.example.org"), asked.map { it.url.host })
        }
        lab.fault = Fault.Body("<html>")
        refusal(gitLab(lab))
        val limited = answering { FakeResponse(200, body = """{"errors":[{"type":"RATE_LIMITED"}]}""") }
        refusal(limited, "github")
    }
}
