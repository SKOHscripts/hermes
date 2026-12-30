package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.Fault
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.Member
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleasePart
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.install
import io.ktor.server.testing.testApplication
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val TODAY = "2026-03-18"
private const val DUE = "2026-05-08"
private const val LIB_WORK = "https://gitlab.example.org/group/lib/-/issues"

/** The releases of the product that hold too much (insights K4), over two trackers, app and lib. */
class LateProductReleasesPageTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val profiles = listOf("app", "lib").map { example.copy(deliveryTracker = example.deliveryTracker.copy(name = it, project = "group/$it")) }
    private val notice = Notice()
    private val errors = mutableListOf<String>()
    private val clock = Clock.fixed(Instant.parse("${TODAY}T09:00:00Z"), ZoneOffset.UTC)

    private var day = LocalDate.parse(TODAY)
    private val fakes = mutableMapOf<String, FakeGitLab>()

    private fun weeksAgo(weeks: Int) = "${LocalDate.parse(TODAY).minusWeeks(weeks.toLong())}"
    private fun part(name: String, number: Long, title: String, kind: PartKind = PartKind.MILESTONE) = ReleasePart(example.deliveryTracker.apiUrl, "group/$name", kind, number, title)

    /**
     * An application on a product whose release Spring is made of 1.0 in app, with [app] work items to do, and in lib, with [lib], due on the [dues] of each, or [by] hand on another day; only app has a
     * release that follows, 1.1. HERMES only reads the trackers [readOnly], and work item 8 of app waits for one of lib of a later release when it [waits]. Each tracker did a work item of no release a week, and those of its [releases], [aWeek] of them for [weeks]; the ones of the same rank, for those [delivered], make a
     * release of the product.
     */
    private fun pages(
        app: Int = 8, lib: Int = 2, dues: List<String> = listOf(DUE, DUE), by: String? = null, delivered: List<Int> = (1..23 step 2).toList(), releases: Int = 24, weeks: (Int) -> Int = { 10 },
        aWeek: (Int) -> Int = { 1 }, more: List<ReleasePart> = emptyList(), roles: (LocalStore) -> RoleStore? = { null }, readOnly: Set<String> = emptySet(), waits: Boolean = false, follows: Set<String> = emptySet(),
        check: suspend (HttpClient, Insights, LocalStore) -> Unit,
    ) {
        val dir = createTempDirectory("late-product-releases-test")
        val store = LocalStore.open(dir.resolve("hermes.db"), clock)
        val record = openRecord(profiles[0], dir, errors::add, clock, milestones = store::milestones)!!
        fun item(number: Long, open: Boolean, release: String?, created: String, closed: String? = null) = WorkItem(
            number, "Work $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "https://gitlab.example.org/i/$number", labels = if (open) listOf("state::ready") else emptyList(),
            milestone = release, createdAt = "${created}T08:00:00Z", closedAt = closed?.let { "${it}T09:00:00Z" },
        )
        val trackers = profiles.map { one -> one.deliveryTracker.let { if (it.name in follows) one.copy(deliveryTracker = it.copy(parts = it.parts - Part.QUEUES)) else one } }.zip(listOf(app, lib)).mapIndexed { index, (profile, left) ->
            val ends = (0 until releases).runningFold(1) { week, one -> week + weeks(one) }
            val done = (1 until ends.last()).flatMap { week ->
                val release = ends.indexOfLast { it <= week }
                listOf(item(1000L + week, false, null, weeksAgo(900), weeksAgo(week))) + (1..aWeek(release)).map { item(10_000L * it + week, false, "0.${100 - release}", weeksAgo(900), weeksAgo(week)) }
            }
            val open = (1L..left).map { item(it, true, "1.0", TODAY).copy(milestoneDueDate = dues[index]) } + listOfNotNull(item(500, true, "2.0", TODAY).copy(milestoneDueDate = "2026-12-18", webUrl = "$LIB_WORK/500").takeIf { waits && index == 1 })
            val milestones = (0 until releases).map { Milestone(100L - it, "0.${100 - it}", false, weeksAgo(ends[it + 1] - 1), null) } + Milestone(300, "1.0", true, null, dues[index], "What it holds") +
                listOfNotNull(Milestone(301, "1.1", true, null, "2027-06-30").takeIf { index == 0 }, Milestone(302, "2.0", true, "2026-10-01", "2026-12-18").takeIf { waits && index == 1 })
            val delivery = profile.deliveryTracker
            val fake = FakeGitLab(TEST_TOKEN).apply { addProject(delivery.project, done + open, milestones, listOf(Member(1, "ana", "Ana Example"))) }
            val connector = GitLabTracker(delivery.apiUrl, delivery.project, TEST_TOKEN, mockClient(fake), descriptionWrites(profile, store), retries = 0)
            val tracker = if (delivery.name in readOnly) object : DeliveryTracker by connector { override val capabilities = connector.capabilities - Capability.WRITES } else connector
            fakes[delivery.name] = fake
            Reached(profile, tracker, writing(profile, store), if (index == 0) record else record.of(profile), delivery.name)
        }
        for (one in delivered) store.saveProductRelease(ProductRelease(0, "Old ${100 - one}", listOf("app", "lib").map { part(it, 100L - one, "0.${100 - one}") }))
        store.saveProductRelease(ProductRelease(0, "Spring", listOf("app", "lib").map { part(it, 300, "1.0") } + more, by))
        record.products = { store.releaseBook(trackers)?.counts.orEmpty() }
        val insights = Insights(trackers, store) { day }
        val kept = roles(store)
        testApplication {
            application {
                kept?.let { install(RoleGate) { this.roles = it } }
                insightsPage(insights, store, notice)
                backlogEdit(trackers, store, notice, errors::add)
                milestonesPage(trackers, store, notice, errors::add, insights = insights, today = { TODAY })
                backlogPage(trackers, store, notice) { LocalDate.parse(TODAY) }
                productPage(trackers, store, notice, insights, errors::add) { LocalDate.parse(TODAY) }
            }
            for (one in trackers) refreshCache(one.tracker, store, one.profile.deliveryTracker, one.tracking(), one.record)
            // The first readings end with a replay, which would draw the signs again at any moment.
            for (one in trackers) one.record!!.catchUp(one.tracker, store).join()
            if (waits) store.replaceItemLinks(example.deliveryTracker.apiUrl, "group/app", listOf(ItemLink(8, LinkKind.BLOCKED_BY, "$LIB_WORK/500")))
            insights.signs.compute()
            check(createClient { followRedirects = false }, insights, store)
        }
        record.close()
        store.close()
        assertEquals(emptyList(), errors)
    }

    private suspend fun HttpClient.page(path: String = "/insights", cookie: String? = null) = get(path) { if (cookie != null) header(HttpHeaders.Cookie, cookie) }.bodyAsText()

    private suspend fun HttpClient.form(path: String, vararg fields: Pair<String, String>) = submitForm(path, Parameters.build { fields.forEach { (name, value) -> append(name, value) } })

    /** The addresses of the forms that the buttons of a page open. */
    private fun opened(html: String) = Regex("name=\"open\" value=\"([^\"]*)\"").findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.toList()

    private fun assertParts(html: String, vararg parts: String) = visible(html).let { text -> parts.forEach { assertTrue(it in text, "missing: $it\n$text") } }

    /** The answers of the check of the releases, before those of the other signs. */
    private fun checked(html: String) = visible(html).substringAfterLast("The release holds too much").substringAfter("for a chance of 85 %. ").substringBefore(" The open work grows")

    private val late = "The product release Spring has a chance of 45 % to be done by its due date, 2026-05-08."

    /**
     * insights R18: a release of the product that will probably be late is pointed out as one of a tracker is, with what to move in each of its trackers, to the release that follows there. What it
     * promises is what "What if" of its page answers for the same work items, and it says on which releases it was measured.
     */
    @Test
    fun saysWhatToMoveInEachTracker() = pages { client, _, _ ->
        val html = client.page()
        assertParts(
            html, "$late As planned, its cautious date is 2026-05-18, 10 days late. Move app#6 , app#7 , app#8 to 1.1 · app. Take lib#1 , lib#2 out of Spring. Its chance becomes 100 %. Or move its due date to 2026-05-18.",
            "Right 52 times of 100 on public projects; without this sign, the same came true 34 times of 100: not measured here yet, measured on releases of one tracker, not of a product",
            "Compare Spring with this change",
        )
        val whatIf = Regex("href=\"(/product/releases/[0-9]+[?]without[^\"]*)\"").find(html)!!.groupValues[1].replace("&amp;", "&")
        assertParts(client.page(whatIf), "Without these 5 work items: 13 days earlier, 100 % chance to be on time instead of 45 %.")
    }

    /** insights R18: the sentences of a release of the product in French. */
    @Test
    fun saysItInFrench() = try {
        useLanguage("fr")
        pages { client, _, _ ->
            // A French text has spaces that do not break.
            val text = visible(client.page()).replace(Regex("\\p{Z}+"), " ")
            for (part in listOf(
                "La version du produit Spring a 45 % de chances d’être finie à l’échéance, le 2026-05-08. Telle quelle, sa date prudente est le 2026-05-18, soit 10 jours de retard.",
                "Déplacez app#6 , app#7 , app#8 vers 1.1 · app. Sortez lib#1 , lib#2 de Spring. Elle passe à 100 % de chances. Ou repoussez son échéance au 2026-05-18.",
                "pas encore mesuré ici, mesuré sur des versions d’un seul outil de suivi, pas d’un produit",
            )) assertTrue(part in text, "missing: $part\n$text")
        }
    } finally {
        useLanguage("en")
    }

    /** insights R13: a release of the product is followed once work left it in one of its trackers, with its own chance, and is judged on what is left in all of them on its due date. */
    @Test
    fun saysWhatCameOfAProductRelease() = pages { client, insights, store ->
        suspend fun told() = client.page().substringAfter("id=\"insights-outcomes\"").substringBefore("</details>")
        suspend fun change(change: (WorkItem) -> WorkItem) = profiles.map { it.deliveryTracker }.forEach { of -> store.replaceProjectCache(of.apiUrl, of.project, store.workItems(of.apiUrl, of.project).map(change), store.milestones(of.apiUrl, of.project)) }
        val html = client.page()
        client.form("/insights/answer", "insight" to Regex("name=\"insight\" value=\"([^\"]*)\"").find(html)!!.groupValues[1], "answer" to "applied", "open" to opened(html).first())
        change { if (it.milestone == "1.0" && it.number > 5) it.copy(milestone = "1.1", milestoneDueDate = "2027-06-30") else it }
        insights.signs.compute()
        insights.outcomes.follow()
        val chance = insights.signs.now().first!!.productChances.values.max()
        assertTrue(chance > 45, "$chance")
        assertParts(told(), "$late As planned, its cautious date is 2026-05-18, 10 days late. 3 work items had left it on 2026-03-18. Its chance was then $chance %.")
        change { if (it.milestone == "1.0" && it.number > 1) it.copy(state = WorkItemState.CLOSED, closedAt = "2026-05-02T09:00:00Z") else it }
        day = LocalDate.parse(DUE).plusDays(1)
        insights.outcomes.follow()
        assertParts(told(), "Followed: 0 of 1.", "On its due date, 2026-05-08, 2 work items were left in it. Not as hoped.")
    }

    /** insights R18, R6: what a parent brings to a release of the product stays in it, as soon as the hierarchy is read, and what the chance of 85 % does without stays in its tracker. */
    @Test
    fun leavesWhatAParentBrings() {
        pages(app = 12, lib = 12, dues = listOf("2026-05-22", "2026-05-22")) { client, _, _ ->
            assertParts(client.page(), "Take lib#2 , lib#3 , lib#4 , lib#5 , lib#6 and 6 more out of it: its chance becomes 100 %. Or move its due date to 2026-06-05.")
        }
        pages(more = listOf(part("app", 1001, "Work 1001", PartKind.PARENT))) { client, insights, store ->
            store.saveRead(example.deliveryTracker.apiUrl, "group/app", "hierarchy", """{"parents": {"7": 1001, "8": 1001}}""")
            for (name in listOf("app", "lib")) store.saveRead(example.deliveryTracker.apiUrl, "group/$name", "links.failure", "")
            store.saveRead(example.deliveryTracker.apiUrl, "group/lib", "hierarchy", """{"parents": {}}""")
            insights.signs.compute()
            assertParts(client.page(), "Move app#4 , app#5 , app#6 to 1.1 · app. Take lib#1 , lib#2 out of Spring. Its chance becomes 100 %.")
        }
    }

    /**
     * insights R15: a release of the product keeps its chance when one of its trackers is only followed, whose work items HERMES does not suggest to move; the releases of this one alone are not looked
     * for, and the page says why.
     */
    @Test
    fun movesNothingOfAFollowedTracker() = pages(follows = setOf("lib")) { client, _, _ ->
        val html = client.page()
        assertParts(html, "$late As planned, its cautious date is 2026-05-18, 10 days late. Move app#4 , app#5 , app#6 , app#7 , app#8 to 1.1 · app: its chance becomes 100 %. Or move its due date to 2026-05-18.", "lib: Not looked for: this tracker is not in “To do”, and only the team that works in it could act.")
        assertFalse("Take lib#" in visible(html), visible(html))
    }

    /** insights R10: each tracker has its button, on its own list, then the form that holds the due dates: that of its milestones, or that of the release of the product when it was given by hand and no other moves, which comes back to the insights. */
    @Test
    fun fillsTheFormsOfEachTracker() {
        pages { client, _, store ->
            val html = client.page()
            assertParts(html, "Move 3 work items to 1.1 · app", "Take 2 work items out of 1.0 · lib", "Move the due dates of Spring to 2026-05-18")
            assertEquals(
                listOf(
                    "/work-items?milestone=1.0&tracker=app&from=insights&select=app%236&select=app%237&select=app%238&fill-milestone=1.1#bulk-edit",
                    "/work-items?milestone=1.0&tracker=lib&from=insights&select=lib%231&select=lib%232&fill-milestone=-#bulk-edit",
                    "/product/releases/${store.productReleases().single { it.name == "Spring" }.id}?from=insights&fill-dueDate=2026-05-18#dates",
                ), opened(html),
            )
        }
        pages(by = "2026-05-01") { client, _, store ->
            val html = client.page()
            assertParts(html, "Move the due date of Spring to 2026-05-18")
            val address = opened(html).single()
            val release = store.productReleases().single { it.name == "Spring" }
            assertEquals("/product/releases/${release.id}?from=insights&fill-dueDate=2026-05-18#change", address)
            fun form(html: String) = html.substringAfter(" id=\"change\"").substringBefore("</form>")
            val form = form(client.page(address))
            assertParts(form, "HERMES filled this form in: nothing is written until you save.")
            assertTrue("name=\"dueDate\" value=\"2026-05-18\"" in form && form.substringBefore(">").contains("open"), form)
            for (other in listOf("?fill-dueDate=2026-05-18", "?from=insights&fill-dueDate=soon")) assertTrue("value=\"2026-05-01\"" in form(client.page("/product/releases/${release.id}$other")), other)
            val sent = Regex("action=\"([^\"]*)\"").find(form)!!.groupValues[1].replace("&amp;", "&")
            val parts = Regex("name=\"part\" value=\"([^\"]*)\"[^>]*checked").findAll(form).map { "part" to it.groupValues[1] }.toList()
            assertEquals("/insights", client.form(sent, "name" to "Spring", "dueDate" to "2026-05-18", *parts.toTypedArray()).headers[HttpHeaders.Location])
            assertEquals(release.copy(dueDate = "2026-05-18"), store.productReleases().single { it.name == "Spring" })
            assertParts(client.page(), "Nothing to point out.")
        }
    }

    /** The form of the due dates in a page: its address, and its fields as it shows them. */
    private fun dates(html: String): Pair<String, List<Pair<String, String>>> {
        val form = html.substringAfter(" id=\"dates\"").substringBefore("</form>")
        fun fields(pattern: String) = Regex(pattern).findAll(form).map { it.groupValues[1] to it.groupValues[2] }.toList()
        return Regex("action=\"([^\"]*)\"").find(form)!!.groupValues[1] to fields("name=\"(move)\" value=\"([^\"]*)\" checked") + fields("name=\"(due-[^\"]*)\" value=\"([^\"]*)\"")
    }

    private fun LocalStore.due(name: String) = milestones(example.deliveryTracker.apiUrl, "group/$name").single { it.title == "1.0" }

    /**
     * insights R10: the due dates of the milestones that hold a release of the product move in one press, and nothing else of them; HERMES then has nothing left to point out, and the page
     * of the release says on time. One given by hand moves with them, and a milestone due before that is late by itself goes to its own cautious date (product R68).
     */
    @Test
    fun movesEveryDateAtOnce() {
        pages { client, insights, store ->
            val before = listOf("app", "lib").associateWith { store.due(it) }
            val html = client.page(opened(client.page()).last())
            assertParts(html, "Move the due dates of Spring HERMES filled this form in: nothing is written until you save.", "1.0 · app, due on 2026-05-08: move it to", "1.0 · lib, due on 2026-05-08: move it to")
            val (address, fields) = dates(html)
            assertEquals(HttpStatusCode.Forbidden, client.submitForm(address, Parameters.build { append("move", "hand") }) { header(HttpHeaders.Origin, "https://elsewhere.example.org") }.status)
            assertEquals(HttpStatusCode.NotFound, client.form("/product/releases/999/dates", *fields.toTypedArray()).status)
            for ((wrong, said) in listOf(
                fields.filter { it.first != "move" } to "No date is ticked: nothing was changed.", fields.map { if (it.first == "move") it else it.first to "soon" } to "A date is written YYYY-MM-DD.",
                listOf("move" to "MILESTONE 7", "due-MILESTONE%207" to "2026-05-18") to "A release of the form is no longer offered: nothing was changed.",
            )) {
                assertEquals("/insights", client.form(address, *wrong.toTypedArray()).headers[HttpHeaders.Location])
                assertEquals(said, notice.take()?.text)
            }
            assertEquals(before, before.mapValues { store.due(it.key) })

            assertEquals("/insights", client.form(address, *fields.toTypedArray()).headers[HttpHeaders.Location])
            assertEquals("app: Release 1.0 changed. lib: Release 1.0 changed.", notice.take()?.text)
            assertEquals(before.mapValues { it.value.copy(dueDate = "2026-05-18") }, before.mapValues { store.due(it.key) })
            insights.signs.compute()
            assertParts(client.page(), "Nothing to point out.")
            val page = visible(client.page(address.removeSuffix("/dates")))
            assertTrue("on time" in page && "does not hold" !in page && " d late" !in page, page)
        }
        pages(by = DUE) { client, insights, store ->
            val (address, fields) = dates(client.page(opened(client.page()).last()))
            assertEquals(3, fields.count { it.first == "move" })
            client.form(address, *fields.toTypedArray())
            assertEquals("The due date of Spring is 2026-05-18, in HERMES. app: Release 1.0 changed. lib: Release 1.0 changed.", notice.take()?.text)
            assertEquals("2026-05-18", store.productReleases().single { it.name == "Spring" }.dueDate)
            insights.signs.compute()
            assertParts(client.page(), "Nothing to point out.")
        }
        pages(dues = listOf("2026-04-20", DUE)) { client, insights, store ->
            val own = insights.current().insights.map { it.insight.release!! }.single { it.product == null }.date
            val html = client.page()
            val (address, fields) = dates(client.page(opened(html).single { "/product/releases/" in it }))
            client.form(address, *fields.toTypedArray())
            assertEquals(listOf("$own", "2026-05-18"), listOf("app", "lib").map { store.due(it).dueDate })
            insights.signs.compute()
            assertParts(client.page(), "Nothing to point out.")
        }
    }

    /** insights R10: a milestone of a tracker that HERMES only reads has no box, and the insight and the form say what to ask for; what fails or is held back in a tracker stops nothing in the others, and the notice says each. */
    @Test
    fun asksForTheDatesItCannotChange() {
        val ask = "HERMES cannot change the due date of 1.0 · lib: ask its team to move it to 2026-05-18."
        pages(readOnly = setOf("lib")) { client, _, store ->
            val html = client.page()
            assertParts(html, ask)
            val form = client.page(opened(html).last())
            assertParts(form.substringAfter(" id=\"dates\"").substringBefore("</section>"), ask)
            val (address, fields) = dates(form)
            assertEquals(1, fields.count { it.first == "move" })
            client.form(address, *fields.toTypedArray())
            assertEquals(listOf("2026-05-18", DUE), listOf("app", "lib").map { store.due(it).dueDate })
        }
        pages(readOnly = setOf("app", "lib")) { client, _, _ -> client.page().let { html -> assertTrue(opened(html).isEmpty() && "Open Spring" in visible(html), visible(html)) } }
        pages { client, _, store ->
            val (address, fields) = dates(client.page(opened(client.page()).last()))
            fakes.getValue("app").fault = Fault.Status(500)
            writing(profiles[1], store).turn(true)
            client.form(address, *fields.toTypedArray())
            val said = notice.take()!!
            assertTrue(said.failed && said.text.startsWith("app: The release could not be saved: ") && " lib: " in said.text && "2026-05-18" in said.text, said.text)
            assertEquals(listOf(DUE, DUE), listOf("app", "lib").map { store.due(it).dueDate })
            assertEquals(1, errors.size)
            errors.clear()
        }
    }

    /** insights R18: the suggestion names the work item that waits for a later release of another tracker, which no date of this one holds; the page of the release gives its dates and its chance as the best case (product R36). */
    @Test
    fun namesTheWorkThatWaits() = pages(waits = true) { client, insights, _ ->
        assertParts(client.page(), "Or move its due date to 2026-05-18. On that day, app#8 would still wait for another tracker: move it to a later release too.")
        val (address, fields) = dates(client.page(opened(client.page()).last()))
        client.form(address, *fields.toTypedArray())
        val waits = "Neither the due date nor the cautious date holds: app#8 Work 8 waits for lib#500 Work 500, planned on "
        insights.signs.compute()
        val page = visible(client.page(address.removeSuffix("/dates")))
        assertTrue(waits in page && "At most " in page && "they are the best case" in page, page)
        assertFalse("on time" in page.substringBefore("What if"), page)
    }

    /** insights R10: the due date of a release of the product given by hand asks for the right to change the work items, as its own form does; that of a tracker asks for the right on its releases. */
    @Test
    fun givesTheButtonsOfTheRole() {
        for ((by, buttons) in listOf(null to 2, "2026-05-01" to 1)) {
            lateinit var kept: RoleStore
            val planner = listOf(Permission.DELIVERY_READ, Permission.WORK_ITEMS_WRITE)
            pages(by = by, roles = { store -> RoleStore(store, rounds = 1).also { kept = it }.apply { save(mapOf("Admin" to role(Permission.entries, "a"), "Planner" to role(planner, "p"), "Reader" to role(listOf(Permission.DELIVERY_READ), "r"))) } }) { client, _, _ ->
                assertEquals(listOf(buttons, 0), listOf("Planner", "Reader").map { opened(client.page(cookie = "$SESSION_COOKIE=${kept.cookie(it)}")).size })
            }
        }
    }

    /** insights R18: a release of a tracker says nothing beside the release of the product that is made of it and due on the same day, and its page shows the insight of that one; due on another day, both are said. */
    @Test
    fun saysTheSameTroubleOnce() {
        suspend fun late(insights: Insights) = insights.current().insights.map { it.insight.release!! }.map { it.title to it.tracker }.toSet()
        pages { client, insights, _ ->
            assertEquals(setOf<Pair<String, String?>>("Spring" to null), late(insights))
            for (path in listOf("/milestones", "/milestones/app/1.0", "/milestones/lib/1.0", "/product", "/product/releases/${insights.current().insights.single().insight.release!!.product!!.id}")) assertParts(client.page(path), late)
            assertFalse(late in visible(client.page("/milestones/app/1.1")))
            // The go/no-go of a part says it too.
            assertParts(client.page("/milestones/lib/1.0").substringAfter("Go / no-go</h2>"), "Beside these checks, HERMES sees: $late")
        }
        pages(dues = listOf("2026-04-20", DUE)) { _, insights, _ -> assertEquals(setOf("Spring" to null, "1.0" to "app"), late(insights)) }
    }

    /** insights R6: it leaves at once when the work left in it, in any of its trackers, or its due date is no longer the same, or when it is set aside, before the signs are drawn again. */
    @Test
    fun leavesWhenItChanges() {
        pages { client, _, _ ->
            client.form("/work-items/bulk", "item" to "lib#2", "milestone" to "-")
            assertParts(client.page(), "Nothing to point out.")
        }
        for (change in listOf<ProductRelease.() -> ProductRelease>({ copy(dueDate = "2026-05-07") }, { copy(aside = true) })) pages { client, _, store ->
            store.saveProductRelease(store.productReleases().single { it.name == "Spring" }.change())
            assertParts(client.page(), "Nothing to point out.")
        }
    }

    /** insights R7, R17: the page says why the releases of the product are not checked, and what the kind was worth on their past where it is hidden, whatever it is worth in the trackers. */
    @Test
    fun saysWhyTheyAreNotChecked() {
        pages(delivered = emptyList()) { client, _, _ ->
            assertTrue(checked(client.page()).endsWith("None now. The product releases are not checked: there is no past one to learn from yet, of 8 work items at least done over 14 days at least. The chance to hold a date comes with the first one."), checked(client.page()))
        }
        // Its big releases were done in four weeks and the small ones in twenty.
        pages(releases = 60, delivered = (0 until 60).toList(), weeks = { if (it < 48) 4 else 20 }, aWeek = { if (it < 48) 20 else 1 }) { client, _, _ ->
            assertTrue(checked(client.page()).endsWith("those of 50 % or more 34 times. Product releases: Not shown: right 11 times of 23 here, less than once in two."), checked(client.page()))
        }
    }

    /**
     * insights R17: a release of the product that is due and that HERMES cannot count whole is named, with the reason of each tracker, beside the other reason of the kind; one whose due date has passed
     * is not, nor one that is set aside.
     */
    @Test
    fun namesThoseThatAreNotCountedWhole() {
        val unread = "The product releases that HERMES cannot count whole are not checked: "
        val parent = part("app", 1001, "Work 1001", PartKind.PARENT)
        pages(more = listOf(parent)) { client, insights, store ->
            suspend fun said(failure: String): String {
                store.saveRead(example.deliveryTracker.apiUrl, "group/lib", "hierarchy", """{"parents": {}$failure}""")
                insights.signs.compute()
                return checked(client.page())
            }
            store.saveRead(example.deliveryTracker.apiUrl, "group/app", "hierarchy", """{"parents": {"7": 1001, "8": 1001}}""")
            for (name in listOf("app", "lib")) store.saveRead(example.deliveryTracker.apiUrl, "group/$name", "links.failure", "")
            for (aside in listOf(false, true)) store.saveProductRelease(ProductRelease(0, "Summer", listOf(part("app", 300, "1.0"), parent), if (aside) null else "2026-03-17", aside))
            said("").let { assertFalse(unread in it, it) }
            // As a refresh leaves it when the tracker refuses the parents of its work items.
            said(""", "failure": "403"""").let { assertTrue(it.endsWith("None now. ${unread}Spring. lib: the last refresh did not read the parents of its work items."), it) }
        }
        // One that is whole and has no past, and one with a part in a project that the profile no longer lists.
        pages(delivered = emptyList()) { client, insights, store ->
            store.saveProductRelease(ProductRelease(0, "Autumn", listOf(part("app", 301, "1.1"), part("gone", 5, "3.0"))))
            insights.signs.compute()
            val said = checked(client.page())
            assertParts(said, "The product releases are not checked: there is no past one to learn from yet, of 8 work items at least done over 14 days at least.", unread + "Autumn. ", "3.0", "the profile no longer lists its tracker.")
        }
    }
}
