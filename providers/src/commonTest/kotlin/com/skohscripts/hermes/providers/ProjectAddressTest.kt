package com.skohscripts.hermes.providers

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProjectAddressTest {
    /** settings R20: the address of a project, or of a page of it, says its provider, the address of its API and its project, with a doubt only where a GitLab may be under a path. */
    @Test
    fun readsTheAddressOfAProject() {
        fun first(text: String) = projectAddresses(text).firstOrNull()?.let { listOf(it.provider, it.apiUrl, it.project) }
        val app = listOf("gitlab", "https://gitlab.example.org/api/v4", "example-group/app")
        for (address in listOf(
            "https://gitlab.example.org/example-group/app",
            "  gitlab.example.org/example-group/app/  ",
            "https://gitlab.example.org/example-group/app.git",
            "https://gitlab.example.org/example-group/app/-/issues?state=opened#top",
            "https://gitlab.example.org/example-group/app/-/boards/12",
        )) {
            assertEquals(app, first(address), address)
            assertEquals(1, projectAddresses(address).size, address)
        }
        assertEquals(listOf("gitlab", "http://gitlab.example.org:8443/api/v4", "Group/sub-group/été"), first("http://gitlab.example.org:8443/Group/sub-group/%C3%A9t%C3%A9/-/issues"))
        assertEquals(
            listOf("https://dev.example.org/api/v4" to "gitlab/group/app", "https://dev.example.org/gitlab/api/v4" to "group/app"),
            projectAddresses("https://dev.example.org/gitlab/group/app/-/issues").map { it.apiUrl to it.project },
        )
        val site = listOf("github", "https://api.github.com", "example-org/site")
        for (address in listOf("https://github.com/example-org/site", "www.github.com/example-org/site.git", "https://GitHub.com/example-org/site/issues/12")) assertEquals(site, first(address), address)
        assertEquals(listOf("github", "https://github.example.org/api/v3", "example-org/site"), first("https://github.example.org/example-org/site/issues"))
        val desk = listOf("redmine", "https://requests.example.org", "desk")
        for (address in listOf("https://requests.example.org/projects/desk", "https://requests.example.org/projects/desk/issues?set_filter=1")) {
            assertEquals(desk, first(address), address)
            assertEquals(1, projectAddresses(address).size, address)
        }
        assertEquals(listOf("redmine", "https://dev.example.org/tracker", "desk"), first("https://dev.example.org/tracker/projects/desk/issues"))
        // Nothing that names a project; and a password never goes further than the page.
        for (address in listOf("", "app", "group/app", "https://gitlab.example.org", "https://gitlab.example.org/app", "https://github.com/example-org", "ftp://gitlab.example.org/group/app", "https://gitlab.example.org/a group/app", "https://me:secret@gitlab.example.org/group/app")) {
            assertEquals(null, first(address), address)
        }
    }

    /** settings R20: where the text leaves a doubt, the server that says it is a GitLab settles it, asked without a token; the likeliest stays when none does. */
    @Test
    fun asksTheServerWhereItsPathEnds() = runTest {
        val asked = mutableListOf<HttpRequestData>()
        fun server(vararg gitlabs: String) = HttpClient(
            MockEngine { request ->
                asked += request
                val own = gitlabs.any { request.url.toString() == "$it/api/v4/version" }
                respond(if (own) """{"message":"401 Unauthorized"}""" else "<html>", if (own) HttpStatusCode.Unauthorized else HttpStatusCode.NotFound, headersOf("Content-Type", "application/json"))
            },
        )
        suspend fun HttpClient.found(text: String) = projectAddress(text)?.let { "${it.provider} ${it.apiUrl} ${it.project}" }
        val under = "https://dev.example.org/gitlab"
        assertEquals("gitlab $under/api/v4 group/app", server(under).found("$under/group/app"))
        assertEquals("gitlab https://dev.example.org/api/v4 gitlab/group/app", server("https://dev.example.org").found("$under/group/app"))
        assertEquals("gitlab https://dev.example.org/api/v4 gitlab/group/app", server().found("$under/group/app"))
        // A group of a GitLab may be called "projects", which is what a Redmine has too.
        assertEquals("gitlab https://dev.example.org/api/v4 team/projects/app", server("https://dev.example.org").found("https://dev.example.org/team/projects/app"))
        assertEquals("redmine https://dev.example.org/team app", server().found("https://dev.example.org/team/projects/app"))
        assertTrue(asked.none { request -> request.headers.names().any { it in setOf("PRIVATE-TOKEN", "Authorization", "X-Redmine-API-Key") } })
        asked.clear()
        assertEquals("gitlab https://dev.example.org/api/v4 group/app", server().found("https://dev.example.org/group/app"))
        assertEquals(emptyList(), asked)
    }
}
