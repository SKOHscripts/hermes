package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import io.ktor.http.decodeURLPart
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

/** An answer of [FakeGitLab]: status, headers other than the content type (always JSON), and body. */
class FakeResponse(val status: Int, val headers: Map<String, String> = emptyMap(), val body: String = "")

/** A way to make [FakeGitLab] answer wrong, for the error cases of the connector (skeleton R18). */
sealed interface Fault {
    /** Every request answers this status. */
    data class Status(val code: Int) : Fault

    /** Every request answers 200 with this body. */
    data class Body(val text: String) : Fault

    /** Every request answers 302 to this address. */
    data class Redirect(val location: String) : Fault

    /** Every page names a next page. */
    data object EndlessPages : Fault
}

/**
 * The synthetic GitLab tracker (skeleton R18): answers the reads of work items the way GitLab does, over an
 * in-memory state, only to [token]. A pure handler: [FakeGitLabServer] serves it over HTTP, tests call it directly
 * or through Ktor's MockEngine.
 */
class FakeGitLab(private val token: String) {
    private val projects = mutableMapOf<String, List<WorkItem>>()

    /** Set by a test to make every request fail one way; null answers normally. */
    var fault: Fault? = null

    /** Requests with a method other than GET (skeleton R20 expects 0). */
    // shortcut: not atomic, enough for tests that write nothing; make it atomic if a test sends writes concurrently.
    var writeAttempts: Int = 0
        private set

    /** Adds or replaces [project] (a path such as `group/project`, or a numeric ID) and its work items, oldest first. */
    fun addProject(project: String, items: List<WorkItem>) {
        projects[project] = items
    }

    /** Answers a request: [path] is still URL-encoded, [query] holds its decoded parameters, [privateToken] its `PRIVATE-TOKEN` header. */
    fun handle(method: String, path: String, query: Map<String, String>, privateToken: String?): FakeResponse {
        if (method != "GET") {
            writeAttempts++
            return error(405, "405 Method Not Allowed")
        }
        if (privateToken != token) return error(401, "401 Unauthorized")
        when (val fault = fault) {
            is Fault.Status -> return error(fault.code, "${fault.code}")
            is Fault.Body -> return FakeResponse(200, body = fault.text)
            is Fault.Redirect -> return FakeResponse(302, mapOf("Location" to fault.location))
            Fault.EndlessPages, null -> {}
        }
        val project = issuesPath.find(path)?.groupValues?.get(1)?.decodeURLPart() ?: return error(404, "404 Not Found")
        val all = projects[project] ?: return error(404, "404 Project Not Found")
        val items = when (query["state"]) {
            "opened" -> all.filter { it.state == WorkItemState.OPEN }
            "closed" -> all.filter { it.state == WorkItemState.CLOSED }
            else -> all
        }
        val perPage = query["per_page"]?.toIntOrNull()?.takeIf { it >= 1 }?.coerceAtMost(100) ?: 20
        val page = query["page"]?.toIntOrNull()?.takeIf { it >= 1 } ?: 1
        val pages = (items.size + perPage - 1) / perPage
        val headers = mutableMapOf(
            "X-Page" to "$page",
            "X-Per-Page" to "$perPage",
            "X-Next-Page" to if (page < pages || fault == Fault.EndlessPages) "${page + 1}" else "",
        )
        // GitLab leaves the totals out above 10,000 items.
        if (items.size <= 10_000) {
            headers["X-Total"] = "${items.size}"
            headers["X-Total-Pages"] = "$pages"
        }
        val body = buildJsonArray {
            for (item in items.drop((page - 1) * perPage).take(perPage)) {
                addJsonObject {
                    put("iid", item.number)
                    put("title", item.title)
                    put("state", if (item.state == WorkItemState.OPEN) "opened" else "closed")
                    put("web_url", item.webUrl)
                    put("labels", buildJsonArray { add("example") }) // a field the connector ignores
                }
            }
        }
        return FakeResponse(200, headers, body.toString())
    }

    private fun error(status: Int, message: String) = FakeResponse(status, body = """{"message":"$message"}""")

    private companion object {
        val issuesPath = Regex("/projects/([^/]+)/issues$")
    }
}
