package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmine
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.conformance.RedmineIssue
import com.skohscripts.hermes.conformance.RedmineVersion
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.io.path.createTempDirectory
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.time.measureTimedValue

/** The application started as a person starts it, on a tracker of its own and on a synthetic Redmine of tens of thousands of requests. */
class FollowedBudgetTest {
    private val env = inClear(mapOf("XDG_DATA_HOME" to createTempDirectory("followed-data").toString(), "XDG_CONFIG_HOME" to createTempDirectory("followed-config").toString()))
    private val path = createTempDirectory("followed-profile").resolve("profile.json")
    private val today = LocalDate.now()

    private val random = Random(7)
    private fun text(words: Int) = (1..words).joinToString(" ") { "w${(random.nextDouble().pow(3) * 60_000).toInt()}" }

    private fun heap() = Runtime.getRuntime().run { (totalMemory() - freeMemory()) / 1_000_000 }

    /** storage R38: what a project of 50,000 requests costs: its first reading, its base, the pages, the search of similar work and the comparison of the texts. Measured on request, as it takes minutes: `HERMES_MEASURES=1`, with `HERMES_COUNT` for another number, `HERMES_LISTED=1` for requests that are on every list, and `_JAVA_OPTIONS=-Xmx1g`: the tests have 512 MB, half of what Java takes on a machine of 4 GB. The requests that are only followed leave "To do" and "Work items" under 1 s. */
    @Test
    fun holdsTensOfThousandsOfRequests() {
        assumeTrue("measured on request: HERMES_MEASURES=1", System.getenv("HERMES_MEASURES") == "1")
        val count = System.getenv("HERMES_COUNT")?.toLong() ?: 50_000L
        val far = FakeRedmine("key").apply {
            addProject("desk", 7)
            for (n in 0L..60L) versions += RedmineVersion(n + 1, "$n.0", project = 7, dueDate = "${today.minusDays((58 - n) * 60)}", status = if (n > 57) "open" else "closed")
            val start = Instant.now().minus(Duration.ofDays(3650))
            for (n in 1L..count) {
                val open = n % 10 == 0L && n > count / 2
                val created = start.plus(Duration.ofMinutes(3650L * 24 * 60 * n / count)).minusSeconds(86_400)
                val updated = minOf(created.plus(Duration.ofDays(n % 90)), Instant.now().minusSeconds(3_600 + n))
                // One text in two names other requests, as people write them.
                val names = if (n % 2 == 0L) "" else "\n\n# See #${n / 2 + 1}, then https://requests.invalid/issues/${n / 3 + 1}\n# Try again!"
                // What comes back every week has one title.
                put(RedmineIssue(n, if (n % 25 == 0L) "Send the weekly export of the readings" else text(8), "$updated".take(19) + "Z", 7, text(120) + names, if (open) 2 else 3, n % 3 + 1, n % 2 + 1, "c${n % 12}", n * 60 / count + 1, "p${n % 200}", "p${n % 30}", createdOn = "$created".take(19) + "Z", closedOn = if (open) null else "$updated".take(19) + "Z"))
            }
        }
        val own = FakeGitLab("token").apply {
            addProject("group/app", (1L..800L).map { n ->
                val open = n % 4 == 0L
                WorkItem(n, text(8), if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.invalid/group/app/-/issues/$n", text(120), listOf(if (open) "state::doing" else "state::done"), "${n / 100}.0", createdAt = "${today.minusDays(900 - n)}T08:00:00Z", updatedAt = "${today.minusDays(800 - n)}T08:00:00Z", closedAt = if (open) null else "${today.minusDays(801 - n)}T08:00:00Z", projectId = 1)
            }, (0L..8L).map { Milestone(it + 1, "$it.0", it > 6) })
        }
        // Without it, what "We follow it" ticks: the requests are on no list.
        val listed = System.getenv("HERMES_LISTED") != null
        val search = "/work-items/similar?title=${text(8).replace(' ', '+')}"
        fun measured(what: String) = println("measure: $what")
        runBlocking {
            val (app, desk) = FakeGitLabServer.start(own) to FakeRedmineServer.start(far)
            Files.writeString(
                path,
                """{"name": "team", "product": {"trackers": [
                    {"name": "app", "provider": "gitlab", "apiUrl": "${app.apiUrl}", "project": "group/app"},
                    {"name": "desk", "provider": "redmine", "apiUrl": "${desk.apiUrl}", "project": "desk", "role": "requests", "history": true, "parts": [${if (listed) """"backlog", "queues", "releases", "report", "load", """ else ""}"links"]}]},
                    "learning": {"record": true, "enabled": true}, "categorisation": {"criteria": ["Type=type:"]},
                    "dependencies": {"headings": ["Blocked by"], "workflowStates": ["state::doing", "status:New", "status:In progress"], "blockedLabel": "state::blocked"}, "workQueues": {"stateQueues": {"development": ["state::doing", "status:In progress"]}}}""",
            )
            val err = mutableListOf<String>()
            val since = TimeSource.Monotonic.markNow()
            val running = assertIs<Launch.Running>(launch(listOf("--profile", "$path"), env + mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to "token", "HERMES_REQUEST_TRACKER_KEY" to "key"), MemoryKeyring(), {}, { err += it }) { null }, "$err")
            try {
                HttpClient {
                    install(HttpTimeout) {
                        requestTimeoutMillis = 300_000
                        socketTimeoutMillis = 300_000
                    }
                    followRedirects = false
                }.use { client ->
                    val host = "http://127.0.0.1:${running.port}"
                    suspend fun page(path: String) = client.get("$host$path").let { answer -> assertEquals(HttpStatusCode.OK, answer.status, path); answer.bodyAsText() }
                    var peak = 0L
                    var slowest = kotlin.time.Duration.ZERO
                    // The person works meanwhile: a page a second.
                    while (running.store.refreshedAt(desk.apiUrl, "desk") == null) {
                        slowest = maxOf(slowest, measureTimedValue { page("/to-do") }.duration)
                        peak = maxOf(peak, heap())
                        delay(1_000)
                    }
                    measured("first reading of $count: ${since.elapsedNow()}, slowest page meanwhile $slowest, heap at most $peak MB of ${Runtime.getRuntime().maxMemory() / 1_000_000}")
                    val compared = TimeSource.Monotonic.markNow()
                    while ("HERMES is comparing" in page(search)) delay(500)
                    while ("HERMES is comparing" in page("/product")) delay(500)
                    // The last use that is learned of a followed tracker.
                    while ("Work items that will probably not be closed soon: not measured yet" in visible(page("/learning/training")).substringAfter("Measures · desk")) delay(200)
                    measured("the texts compared and the figures learned after ${compared.elapsedNow()}")
                    if (!listed) client.submitForm("$host/to-do/taken", parameters {
                        append("item", "desk#$count")
                        append("answer", "take")
                    })
                    // One open for five years blocks a work item: "To do" says before when it will probably not be closed.
                    val waited = "desk#${count / 2 + 10}"
                    client.submitForm("$host/product/same-work", parameters {
                        for (item in listOf(waited, "app#800")) append("item", item)
                        for ((name, value) in listOf("by" to "hand", "answer" to "confirm", "as" to "blocks")) append(name, value)
                    })
                    // Beyond its bound, the search leaves out the oldest, and says so.
                    val near = "/work-items/similar?item=app%23800"
                    assertEquals(count + 800 > searchedAtMost(), "HERMES compares ${"%,d".format(Locale.US, searchedAtMost())} work items at most" in visible(page(near)), visible(page(near)))
                    for (path in listOf("/", "/work-items", search, near, "$near&state=closed", "/work-items/similar?item=desk%23${count / 2 + 10}", "/to-do", "/milestones", "/product", "/product/closest?item=app%23800", "/report", "/themes", "/load", "/insights", "/links")) {
                        val times = List(3) { measureTimedValue { page(path) } }
                        measured("$path ${times.map { it.duration }}, ${times.last().value.length / 1_000} KB")
                        if (!listed && path in setOf("/work-items", "/to-do", "/product") || "/similar?" in path) assertTrue(times.last().duration < 1.seconds, "$path: ${times.last().duration}")
                    }
                    val list = visible(page("/to-do"))
                    assertTrue(Regex("$waited.* learned Probably not closed before").containsMatchIn(list), list)
                    measured("Refresh ${measureTimedValue { client.submitForm("$host/refresh", parameters { }) }.duration}")
                    // One text that changes: all are read again beside those of before, which the page gives meanwhile.
                    far.put(RedmineIssue(count, text(8), "${Instant.now()}".take(19) + "Z", 7, text(120), createdOn = "${today.minusDays(2)}T08:00:00Z"))
                    client.submitForm("$host/refresh", parameters { })
                    peak = 0
                    slowest = kotlin.time.Duration.ZERO
                    val again = TimeSource.Monotonic.markNow()
                    while (again.elapsedNow() < 60.seconds) {
                        slowest = maxOf(slowest, measureTimedValue { page(near) }.duration)
                        peak = maxOf(peak, heap())
                        delay(500)
                    }
                    measured("the minute after a request changed: the search at most $slowest, heap at most $peak MB")
                    System.gc()
                    measured("heap after a collection ${heap()} MB")
                    for (name in listOf("hermes.db", LEARNING_FILE)) measured("$name ${Files.size(dataDirectory(env).resolve(name)) / 1_000_000} MB")
                    assertEquals(emptyList(), err)
                }
            } finally {
                running.stop()
                app.stop()
                desk.stop()
            }
        }
    }
}
