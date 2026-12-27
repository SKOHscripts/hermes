package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

private const val API = "https://gitlab.example.org/api/v4"
private const val PROJECT = "example-group/example-project"

class DependencyPanelsPageTest {
    // With the address of its own work items, for those that are not cached: that of the example counts as absent (skeleton R25).
    private val example = parseProfile(File("../profiles/example.json").readText()).let { it.copy(dependencies = it.dependencies!!.copy(workItemAddress = "https://gitlab.example.org/$PROJECT/-/issues/{id}")) }
    private val store = LocalStore.open(createTempDirectory("dependency-panels-test").resolve("hermes.db"))
    private val fake = FakeGitLab(TEST_TOKEN)
    private val tracker = GitLabTracker(API, PROJECT, TEST_TOKEN, mockClient(fake), retries = 0)

    @AfterTest
    fun close() = store.close()

    private fun item(number: Long, vararg labels: String, open: Boolean = true, release: String? = null, blockedBy: String = "", since: String? = null) = WorkItem(
        number, "Title $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/$PROJECT/-/issues/$number",
        description = if (blockedBy.isEmpty()) "" else "## Blocked by\n\n$blockedBy\n", labels = labels.toList(), milestone = release, blockedSince = since,
    )

    /** An invented project: #1 waits for #2 and a request, #3 only for what is lifted, #4 and #5 block each other, #6 waits for the cycle. */
    private val items = listOf(
        item(1, "theme:billing", "state::blocked", release = "0.2", blockedBy = "#2\n#7\n#99\nhttps://requests.example.org/issues/4321", since = "2026-03-10"),
        item(2, "theme:accounts", release = "0.10"),
        item(3, "theme:billing", blockedBy = "#7\n#8"),
        item(4, "theme:search", blockedBy = "#5"),
        item(5, "theme:exports", blockedBy = "#4"),
        item(6, "theme:reports", blockedBy = "#4"),
        item(7, "theme:accounts", "state::review"),
        item(8, open = false),
    )

    private fun cache(items: List<WorkItem> = this.items) = store.replaceProjectCache(API, PROJECT, items, emptyList())

    private fun workItems(profile: Profile = example, address: String = "/work-items", check: (String) -> Unit) = testApplication {
        application { backlogPage(profile, store, Notice()) { LocalDate.parse("2026-03-18") } }
        check(createClient { followRedirects = false }.get(address).bodyAsText())
    }

    private fun themes(profile: Profile = example, check: (String) -> Unit) = testApplication {
        application { themesPages(profile, tracker, store, Notice(), {}, writing(profile, store)) }
        check(createClient { followRedirects = false }.get("/themes").bodyAsText())
    }

    private fun panel(html: String) = html.substringAfter("<details class=\"fold\" id=\"dependencies\"><summary>Dependencies", "").substringBefore("</details>")

    /**
     * dependencies R37: the folded panel lists the open items that declare a blocker, over the whole cache, with what
     * still blocks, what is lifted, the day and the status; nothing without such an item or without the profile's object.
     */
    @Test
    fun listsTheBlockedItemsInAFoldedPanel() {
        cache()
        workItems(address = "/work-items?label=theme:accounts") { html ->
            val panel = panel(html)
            assertContains(panel, " <span class=\"muted\">4 blocked items · cycle</span></summary>")
            assertContains(panel, "Read from the &quot;Blocked by&quot; section of the open work items.")
            assertContains(panel, "<caption>5 open work items with blockers</caption>")
            val rows = rows(panel)
            assertEquals(listOf("Item", "Title", "Themes", "Still blocking", "Lifted", "Blocked since", "Status"), rows.first())
            assertEquals(
                listOf(
                    listOf("#1", "Title 1", "billing", "#2 , #99 (not in the cache), request #4321", "#7", "2026-03-10", "blocked"),
                    listOf("#3", "Title 3", "billing", "", "#7 , #8", "", "can be unblocked"),
                    listOf("#4", "Title 4", "search", "#5", "", "", "blocked"),
                    listOf("#5", "Title 5", "exports", "#4", "", "", "blocked"),
                    listOf("#6", "Title 6", "reports", "#4", "", "", "blocked"),
                ),
                rows.drop(1),
            )
            // Each number leads to its item, an unread one by the address of the profile, a request by its own; a comma between two.
            assertContains(panel, "#7</a>, <a href=")
            assertContains(panel, "<a href=\"https://gitlab.example.org/$PROJECT/-/issues/2\">#2</a>")
            assertContains(panel, "<a href=\"https://gitlab.example.org/example-group/example-project/-/issues/99\">#99</a> (not in the cache)")
            assertContains(panel, "<a href=\"https://requests.example.org/issues/4321\">request #4321</a>")
            // A blocked item needs attention: its word is in a chip.
            assertContains(panel, "<td><span class=\"chip chip-watch\">blocked</span></td>")
            assertContains(panel, "<td>can be unblocked</td>")
            // The work items page gives no order.
            assertFalse("Recommended order" in panel)
        }
        // Without the themes of the profile, no column for them; without its dependencies, no panel.
        workItems(example.copy(dependencies = example.dependencies!!.copy(themes = null))) { html ->
            assertEquals(listOf("Item", "Title", "Still blocking", "Lifted", "Blocked since", "Status"), rows(panel(html)).first())
        }
        workItems(example.copy(dependencies = null)) { html -> assertEquals("", panel(html)) }
        // No open item declares a blocker: no panel.
        cache(listOf(item(1, "theme:billing"), item(2, open = false, blockedBy = "#1")))
        workItems { html -> assertEquals("", panel(html)) }
        themes { html -> assertEquals("", panel(html)) }
    }

    /**
     * dependencies R38: the page of the themes adds the order to treat them in, each theme linked to its report with
     * its counts, and both pages name the themes of a cycle.
     */
    @Test
    fun givesTheOrderOfTheThemesOnTheirPage() {
        cache()
        themes { html ->
            val panel = panel(html)
            assertContains(panel, "These themes block each other, so no order holds for them: exports, search.")
            assertContains(panel, "<h3>Recommended order</h3>")
            val order = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL).findAll(panel.substringAfter("<ol>").substringBefore("</ol>")).map { visible(it.groupValues[1]) }.toList()
            assertEquals(listOf("accounts · blocks 1 time", "billing · 1 item waiting", "reports · 1 item waiting"), order)
            assertContains(panel, "<a href=\"/themes/accounts\">accounts</a>")
            assertContains(panel, "<caption>5 open work items with blockers</caption>")
        }
        workItems { html -> assertContains(panel(html), "These themes block each other, so no order holds for them: exports, search.") }
        // Without a cycle, neither the word nor the sentence; without a dependency between themes, no order.
        cache(listOf(item(1, "theme:billing", blockedBy = "#2"), item(2, "theme:billing")))
        themes { html ->
            val panel = panel(html)
            assertContains(panel, " <span class=\"muted\">1 blocked item</span></summary>")
            assertFalse("block each other" in panel)
            assertFalse("Recommended order" in panel)
            assertContains(panel, "<caption>1 open work item with blockers</caption>")
        }
    }

    /**
     * dependencies R39: the work items page warns of each open item whose open blocker has a later release, both linked
     * with their titles and releases; nothing without one, and nothing on the page of the themes.
     */
    @Test
    fun warnsOfABlockerPlannedForALaterRelease() {
        cache()
        workItems { html ->
            assertContains(html, "<h2>1 work item blocked by a later release</h2>")
            val table = html.substringAfter("<h2>1 work item blocked by a later release</h2>").substringBefore("</table>")
            assertContains(table, "An open work item cannot be delivered in its release while one of its open blockers is planned for a later one.")
            assertEquals(listOf(listOf("Blocked item", "Its release", "Blocked by", "Release of the blocker"), listOf("#1 Title 1", "0.2", "#2 Title 2", "0.10")), rows(table))
        }
        themes { html -> assertFalse("blocked by a later release" in html) }
        cache(listOf(item(1, release = "0.2", blockedBy = "#2"), item(2, release = "0.2")))
        workItems { html -> assertFalse("blocked by a later release" in html) }
    }
}
