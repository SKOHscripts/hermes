package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.GitHubIssue
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.parameters
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

private const val PROJECT = "example/app"

/** The pages over a repository of GitHub. */
class GitHubPagesTest {
    private val dir = createTempDirectory("github-pages")
    private val errors = mutableListOf<String>()
    private val issue = GitHubIssue(PROJECT, 1)

    /** Three issues, of which 1 "relates to" 2. */
    private fun repository() = FakeGitHub(TEST_TOKEN).apply {
        addRepository(PROJECT, 7, (1L..3L).map { WorkItem(it, "Item $it", WorkItemState.OPEN, "https://github.com/$PROJECT/issues/$it", "Goal of $it", projectId = 7) }, listOf(Milestone(1, "Backlog", true)))
        addLink(issue, LinkType.RELATES_TO, GitHubIssue(PROJECT, 2))
    }

    /** Runs [check] on the pages over [fake], which the profile names by its key [key] and [trackers], with the conventions of the example profile. */
    private fun pages(key: String, trackers: String, fake: FakeGitHub, check: suspend (HttpClient) -> Unit) = testApplication {
        val example = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
        val conventions = example - setOf("deliveryTracker", "requestTracker") + ("dependencies" to JsonObject(example.getValue("dependencies").jsonObject - "workItemAddress"))
        val product = parseProduct("${JsonObject(conventions + (key to Json.parseToJsonElement(trackers)))}")
        LocalStore.open(dir.resolve("$key.db")).use { store ->
            val of = reach(product, listOf(LiveSecret(TEST_TOKEN)), product.trackers.map { DryRun(store, it.deliveryTracker, byDefault = false) }, Stores(store, null, emptyList())) { mockClient(fake) }.single()
            application {
                val notice = Notice()
                refreshRoute(listOf(of), store, notice, errors::add)
                backlogEdit(listOf(of), store, notice, errors::add)
                milestonesPage(listOf(of), store, notice, errors::add)
                syncPage(listOf(of), store, notice, LinkSync(of.profile, store, of.dryRun, null, errors::add, of.tracker), errors::add, patience = Duration.INFINITE)
            }
            check(createClient { followRedirects = false })
        }
    }

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>) = submitForm(path, parameters { fields.forEach { (name, value) -> append(name, value) } })

    /**
     * providers R41: a repository of GitHub is written to only when the product gives it the access "write", not by the short form of a profile, whose
     * pages say why (product R1, R7). A blocker is added beside the link that relates the two issues (backlog R14), a milestone is created by a form
     * without start date (backlog R15), and the second synchronisation writes nothing (dependencies R22).
     */
    @Test
    fun writesToARepositoryGivenAsWritable() {
        val address = """"provider": "github", "apiUrl": "https://api.github.com", "project": "$PROJECT""""
        suspend fun HttpClient.change() {
            form("/refresh")
            form("/work-items/1", "manageBlockers" to "1", "addBlockers" to "2", "addLabels" to "theme:export:csv")
            form("/milestones", "title" to "1.1", "dueDate" to "2026-06-30")
        }

        val read = repository()
        pages("deliveryTracker", "{$address}", read) { client ->
            client.change()
            val milestones = client.get("/milestones").bodyAsText()
            assertTrue("$PROJECT is read-only in the profile" in milestones, milestones)
            assertTrue("name=\"dueDate\"" !in milestones, milestones)
            client.form("/sync")
        }
        assertEquals(emptyList(), read.writes)
        errors.clear()

        val written = repository()
        pages("product", """{"trackers": [{"name": "app", "access": "write", $address}]}""", written) { client ->
            client.change()
            assertEquals(listOf(LinkType.RELATES_TO to 2L, LinkType.IS_BLOCKED_BY to 2L), written.links(issue).map { (type, other) -> type to other.number })
            val milestones = client.get("/milestones").bodyAsText()
            assertTrue("1.1" in visible(milestones) && "name=\"dueDate\"" in milestones && "name=\"startDate\"" !in milestones, milestones)
            val before = written.writes.size
            client.form("/sync")
            val after = written.writes.size
            assertEquals(listOf("theme:export:csv", "theme:export", "priority::4", "state::blocked"), written.workItem(issue).labels)
            client.form("/sync")
            assertEquals(true to after, (after > before) to written.writes.size, "${written.writes}")
        }
        assertEquals(emptyList(), errors)
    }
}
