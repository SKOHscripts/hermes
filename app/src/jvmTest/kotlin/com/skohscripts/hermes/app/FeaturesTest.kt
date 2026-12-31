package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.conformance.InMemoryRequestTracker
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.core.product.NAMED_TRACKERS
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.PROFILE_RULES
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.parameters
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.lang.module.ModuleDescriptor.Version
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** What the catalogue names, as the pages, the profile, the commands and the site have it; what the page "Features" makes of it is in FeaturesPageTest. */
class FeaturesTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val bare = parseProfile("""{"name": "bare", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/example-project"}}""")
    private val reading = giving(Capability.entries.toSet() - Capability.WRITES)
    private val reader = Viewer("reader", setOf(Permission.DELIVERY_READ, Permission.LINKS_READ), open = false)

    /**
     * feature-guide R3: the first reason that holds, the start before the tracker, the tracker before the profile and the right last, in
     * the words of the page that has some; and, for whoever may change it, the field of "Settings" to change.
     */
    @Test
    fun saysTheFirstReason() {
        fun reason(id: String, here: Here, viewer: Viewer? = null) = here.refuses(FEATURES.single { it.id == id }, viewer)?.let { it.text to it.settings }
        assertEquals(listOf("take-one", "load"), FEATURES.filter { installation(severalTrackers = true).refuses(it, null) != null }.map { it.id })
        // With one tracker, the page "Product" is refused, and its feature is not listed at all (product R2).
        assertEquals("The profile has one delivery tracker" to null, reason("product", installation()))
        assertEquals("Every tracker of the profile is in “To do” with all its work items" to null, reason("take-one", installation(severalTrackers = true)))
        assertEquals(listOf("one-list", "take-one", "subjects", "product", "product-release", "past-releases", "product-dates", "same-work", "people"), FEATURES.map { it.id } - installation().listed(FEATURES).map { it.id }.toSet())

        // Each installation has what the one above lacks, and lacks the rest.
        val steering = "steering-block"
        assertEquals("Not in a demo" to null, reason(steering, installation(bare, reading, demo = true)))
        assertEquals("HERMES only reads this tracker, as the profile gives it no access \"write\"" to null, reason(steering, installation(bare, reading)))
        assertEquals("The profile names no request tracker" to "/settings#has:requestTracker", reason(steering, installation(bare)))
        assertEquals("The profile has no dependencies" to "/settings#has:dependencies", reason(steering, installation(example.copy(dependencies = null))))
        // The right to open the page, as the navigation says it, then the right to do what the feature says.
        assertEquals("Needs the right: Own settings" to null, reason(steering, installation(), reader))
        assertEquals("Needs the right: Settings and roles" to null, reason(steering, installation(), Viewer("reader", setOf(Permission.OWN_SETTINGS), open = false)))
        // Whoever may not change the settings gets the reason without the link.
        assertEquals("The profile names no request tracker" to null, reason("links", installation(bare), reader))

        assertEquals("Only in the window of the installed HERMES, on Linux" to null, reason("menu-entry", installation(menu = false)))
        val withoutHistory = installation(tracker = giving(setOf(Capability.WRITES)))
        assertEquals("The gitlab connector does not give the history" to null, reason("read-history", withoutHistory))
        val noHeadings = example.copy(dependencies = example.dependencies!!.copy(headings = emptyList()))
        assertEquals("The profile has no dependencies.headings" to "/settings#v:dependencies.headings", reason("blockers", installation(noHeadings)))
        val noThemes = example.copy(dependencies = example.dependencies!!.copy(themes = null))
        assertEquals("The profile has no dependencies.themes" to "/settings#has:dependencies.themes", reason("themes", installation(noThemes)))
        // The box of the object around the key, when the profile leaves this object out (settings R10).
        assertEquals("The profile has no dependencies.themes" to "/settings#has:dependencies", reason("themes", installation(bare)))
        assertEquals(null, reason("queues", installation(bare)))
        assertEquals("The record is off" to "/settings#v:learning.record", reason("record", installation(example.copy(learning = example.learning!!.copy(record = false)))))
        assertEquals("The profile has no learning.load" to "/settings#v:learning.load", reason("load", installation()))
        assertEquals(null, reason("load", installation(example.copy(learning = example.learning!!.copy(load = true)))))
        assertEquals("No key for the request tracker" to "/settings#secrets", reason("sync-requests", installation(requests = null)))
        assertEquals("The key of the request tracker is stored, and HERMES uses it once it restarts." to "/settings#secrets", reason("sync-requests", installation(requests = null, keyWaits = true)))
        assertEquals("Needs the right: Work items: write" to null, reason("edit-item", installation(), reader))
        assertEquals("HERMES only reads this tracker, as the profile gives it no access \"write\"" to null, reason("edit-item", installation(tracker = reading), reader))

        // A profile that lists its trackers has the same form, and its trackers in a place of their own.
        val listed = parseProduct("""{"name": "listed", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/example-project", "access": "write"}]}}""").trackers.single()
        assertEquals(null, reason("holidays", installation(listed)))
        assertEquals("/settings/trackers/app#v:refreshAfterHours" to "/settings#v:forecast.holidayCountry", listOf("auto-refresh", "holidays").map { id -> installation(listed).placeOf(FEATURES.single { it.id == id }) }.let { it[0] to it[1] })
        assertEquals(null, reason("tracker-parts", installation(listed)))
        assertEquals("The profile names no request tracker" to "/settings#trackers", reason("links", installation(listed)))
    }

    /** product R51: with several trackers, a feature is available when one of them gives it, and the trackers that do not are named with the reason; when none does, these are the reason. What the product lacks as a whole comes first. */
    @Test
    fun saysWhichTrackersGiveAFeature() {
        fun one(name: String, of: Profile = example, tracker: DeliveryTracker = giving(Capability.entries.toSet()), parts: Set<Part> = Part.entries.toSet()) =
            TrackerHere(of.copy(deliveryTracker = of.deliveryTracker.copy(name = name, parts = parts)), tracker)
        fun feature(id: String) = FEATURES.single { it.id == id }
        val readOnly = "HERMES only reads this tracker, as the profile gives it no access \"write\""
        val here = Here(listOf(one("app"), one("lib", tracker = reading), one("site", example.copy(dependencies = null), reading, setOf(Part.BACKLOG)), one("desk", parts = setOf(Part.LINKS))), InMemoryRequestTracker(emptyList()))
        for ((id, others) in mapOf(
            "edit-item" to listOf("Not for lib, site: $readOnly.", "Not for desk: the profile leaves this tracker out of the page."),
            "themes" to listOf("Not for site: the profile has no dependencies.themes.", "Not for desk: the profile leaves this tracker out of the page."),
            "queues" to listOf("Not for site, desk: the profile leaves this tracker out of the page."),
            // They read every tracker, wherever their button stands.
            "refresh" to emptyList(), "read-history" to emptyList(),
            "similar-work" to listOf("Not for desk: the profile leaves this tracker out of the page."),
        )) assertEquals(null to others, here.refuses(feature(id), null)?.text to here.notFor(feature(id)), id)
        // The past of requests that are read whole is searched whatever their parts (R77).
        val asked = one("asked", example.copy(deliveryTracker = example.deliveryTracker.copy(followed = true)), parts = setOf(Part.LINKS))
        assertEquals(emptyList(), Here(listOf(one("app"), asked)).notFor(feature("similar-work")))
        // The right is asked once a tracker gives the feature.
        assertEquals("Needs the right: Work items: write", here.refuses(feature("edit-item"), reader)?.text)

        val read = Here(listOf(one("app", tracker = reading), one("lib", tracker = reading)))
        assertEquals("Not for app, lib: $readOnly.", read.refuses(feature("edit-item"), null)?.text)
        assertEquals("No key for the request tracker", read.refuses(feature("sync-requests"), null)?.text)
        assertEquals(emptyList(), installation(tracker = reading).notFor(feature("edit-item")))
    }

    /** What HERMES serves and that is no feature, with the reason (feature-guide, "What a feature is"). */
    private val noFeature = mapOf(
        "the home page" to setOf("GET /"),
        "the table itself" to setOf("GET /features"),
        "the guided tour" to setOf("POST /features/tour"),
        "the tips" to setOf("POST /features/tips"),
        "signing in and out" to setOf("GET /login", "POST /login", "POST /login/setup", "POST /logout"),
        "opening an encrypted installation" to setOf("GET /unlock", "POST /unlock"),
        "the files of the theme, and those that follow the colours of the window" to setOf("GET /assets/{...}", "GET /assets/tokens.css", "GET /assets/app.css"),
        "stopping HERMES, and starting it again" to setOf("POST /quit", "GET /restart", "POST /restart"),
        // Its feature is the command of the demo, which the button stands for (feature-guide R25).
        "the button of the demo" to setOf("POST /demo"),
    )

    /** feature-guide R6, R25: every address that HERMES serves, with a window and without, belongs to a feature of the catalogue or to the list above; and the catalogue names no other. */
    @Test
    fun everyAddressHasItsFeature() = runTest {
        val env = inClear(mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "XDG_DATA_HOME" to "${createTempDirectory("features-data")}", "XDG_CONFIG_HOME" to "${createTempDirectory("features-config")}"))
        val err = mutableListOf<String>()
        val served = listOf(emptyList(), listOf("--no-window")).flatMap { options ->
            val machine = Machine(Path.of("/opt/hermes/bin/hermes"), window = { FakeWindow() }) { }
            val running = assertIs<Launch.Running>(launch(listOf("--profile", exampleProfile()) + options, env + DISPLAY, MemoryKeyring(), {}, err::add, machine) { null }, "$err")
            running.addresses().also { running.stop() }
        }.toSet()
        val named = FEATURES.filter { it.command == null }.flatMap { it.others + "GET ${it.page}" + it.action }.toSet()
        val others = noFeature.values.flatten().toSet()
        assertEquals(emptySet(), served - named - others, "no feature of the catalogue has it")
        assertEquals(emptySet(), named + others - served, "HERMES does not serve it")
        assertEquals(emptySet(), named intersect others)
    }

    /** feature-guide R6: the catalogue names no key that the profile does not have, and no command that HERMES or WALL-E does not know. */
    @Test
    fun everyKeyAndCommandExists() {
        val keys = PROFILE_RULES.map { it.key }.toSet()
        assertEquals(emptySet(), FEATURES.mapNotNull { it.key }.toSet() + Need.entries.mapNotNull { it.key } - keys)
        val wallE = File("../wall-e/src/linuxX64Main/kotlin/com/skohscripts/hermes/walle/Main.kt").readText().substringAfter("const val USAGE = ").substringBefore("\"\"\"\n")
        for (command in FEATURES.mapNotNull { it.command }) {
            val (program, option) = command.split(' ', limit = 2)
            assertTrue(Regex("(usage:|\n) +$program .*${Regex.escape(option)}").containsMatchIn(" ${if (program == "hermes") USAGE else wallE}"), command)
        }
    }

    private inline fun inEachLanguage(check: (language: String) -> Unit) = try {
        for (language in listOf("en", "fr")) {
            useLanguage(language)
            check(language)
        }
    } finally {
        useLanguage("en")
    }

    /** feature-guide R7: in each language, a name has 40 characters at most, a sentence 140 and the text of a step 240; two features do not have the same name, and no sentence says "always" or "never". */
    @Test
    fun theTextsKeepTheirBounds() {
        inEachLanguage { language ->
            assertEquals(emptyList(), FEATURES.filter { it.name.length > 40 || it.what.length > 140 }.map { it.id }, language)
            assertEquals(FEATURES.size, FEATURES.map { it.name }.toSet().size, language)
            // The sentences of the tips, their figures at three digits.
            val tips = listOf("dry-run", "workbook", "initiatives").map { message("tip.$it", 999) } + message("tip.release-note", "10.0.0", 999) + message("tip.ended")
            assertEquals(emptyList(), tips.filter { it.length > 140 }, language)
            assertEquals(emptyList(), STEPS.filter { it.text.length > 240 }.map { it.id }, language)
            assertEquals(emptyList(), FEATURES.filter { Regex("\\b(always|never|toujours|jamais)\\b", RegexOption.IGNORE_CASE).containsMatchIn("${it.name} ${it.what}") }.map { it.id }, language)
        }
        assertEquals(FEATURES.size, FEATURES.map { it.id }.toSet().size)
    }

    /** feature-guide R7: the features of 1.0.0 are 57 and have no version; each one that came later names the version that brought it, X.Y.0, which is not after the one in preparation. */
    @Test
    fun aNewFeatureHasItsVersion() {
        assertEquals(57, FEATURES.count { it.since == null }, "a feature that comes after 1.0.0 names its version")
        for (feature in FEATURES) {
            val since = feature.since ?: continue
            assertTrue(Regex("\\d+\\.\\d+\\.0").matches(since) && Version.parse(since) > Version.parse("1.0.0") && Version.parse(since) <= Version.parse(HermesBuild.VERSION), "${feature.id}: $since")
        }
    }

    /** What the site says that a feature needs: the application, which knows the installation, says what is lacking instead. */
    private fun needed(need: Need): String? = when (need) {
        Need.NOT_A_DEMO -> "your own project (not the demo)"
        Need.MENU -> message("feature.lacks.menu").removePrefix("Only in ")
        Need.WRITES -> "a tracker that HERMES may write to"
        Need.ANY_WRITES -> "a tracker or a request tracker that HERMES may write to"
        Need.HISTORY -> "a tracker that gives its history (GitLab and GitHub do)"
        Need.REQUESTS -> "a request tracker"
        Need.DEPENDENCIES, Need.HEADINGS, Need.THEMES, Need.CRITERIA, Need.LOAD -> "`${need.key}`"
        Need.RECORD -> "the record of the history (on by default)"
        Need.REQUEST_KEY -> "an API key for the request tracker"
        Need.TAKEN_ONLY -> "a delivery tracker whose `parts` leave `queues` out"
        Need.SEVERAL_TRACKERS -> "several delivery trackers in the profile"
    }

    /** feature-guide R9: the page "Features" of the site has the features of the catalogue and no other, with the same texts, versions, keys and commands, and what each one needs, under the same headings and in the same order. */
    @Test
    fun theTableOfTheSiteIsTheCatalogue() {
        fun line(feature: Feature): String {
            val since = feature.since?.let { " (${message("features.version", it)})" }.orEmpty()
            val under = listOfNotNull(
                feature.key?.let { "Key: `$it`." },
                feature.command?.let { "Command: `$it`." },
                feature.needs.sorted().mapNotNull(::needed).joinToString().ifEmpty { null }?.let { "Needs: $it." },
            ).joinToString(" ")
            return "- **${feature.name}**$since: ${feature.what}" + if (under.isEmpty()) "" else "\\\n  $under"
        }
        val table = FEATURES.groupBy { it.heading }.flatMap { (heading, features) -> listOf("## ${message(PAGE_NAMES[heading] ?: "features.$heading")}") + features.map(::line) }
        val site = File("../docs/about/features.md").readLines().dropWhile { !it.startsWith("## ") }.filter { it.isNotBlank() }
        assertEquals(table.joinToString("\n"), site.joinToString("\n"), "docs/about/features.md")
    }

    /** Runs [check] on HERMES started with [profile], or on the demo without one, once the project is read, a request linked and a release note drafted. */
    private suspend fun started(profile: String?, machine: Machine = Machine(appPath = null) { }, filled: Boolean = true, check: suspend (page: suspend (String) -> String) -> Unit) {
        val dir = createTempDirectory("features-start")
        val args = if (profile == null) listOf("--demo") else listOf("--profile", "${dir.resolve("profile.json").apply { writeText(profile) }}")
        val env = inClear(mapOf("XDG_DATA_HOME" to "$dir/data", "XDG_CONFIG_HOME" to "$dir/config")) + DISPLAY + (TOKEN_VARIABLE to TEST_TOKEN) + (REQUEST_KEY_VARIABLE to DemoData.REQUEST_KEY)
        val err = mutableListOf<String>()
        val running = assertIs<Launch.Running>(launch(args, env, MemoryKeyring(), {}, err::add, machine) { null }, "$err")
        try {
            HttpClient().config { followRedirects = false }.use { client ->
                val address = "http://127.0.0.1:${running.port}"
                val entries = listOf("/links" to mapOf("request" to "4021", "workItems" to "5"), "/release-notes" to mapOf("parents" to "1"))
                for ((form, fields) in listOf("/refresh" to emptyMap<String, String>()) + entries.takeIf { filled }.orEmpty()) {
                    client.submitForm("$address$form", parameters { fields.forEach { (name, value) -> append(name, value) } })
                }
                check { client.get("$address$it").bodyAsText() }
            }
        } finally {
            running.stop()
        }
    }

    /** What a page says when the installation does not have what it shows: its first feature has no other place than the page. */
    private val nothingToShow = mapOf(
        "/categorisation" to listOf(message("categorise.none")), "/themes" to listOf("names no theme labels"),
        "/links" to listOf(message("links.noTracker")), "/learning" to listOf(message("learning.record.off")),
    )

    /** What a page opens, whose folded panels are those of its features too. */
    private val opened = mapOf(
        "/work-items" to listOf("/work-items?milestone=0.2", "/work-items/5/edit"), "/themes" to listOf("/themes/packaging"),
        "/release-notes" to listOf("/release-notes/1"), "/sync" to listOf("/sync/preview"),
    )

    /**
     * feature-guide R2, R3, R6: for the administrator, a page has the place of a feature when the table leads there, and does not when the
     * table gives a reason, on a tracker that HERMES writes to, on one that it only reads, on a profile that has the required keys only, on
     * one whose `dependencies` are empty and in a demo, whose lists of links and of drafts are empty; every key of the profile is in the form of "Settings", whatever it needs, but for those of a tracker in a profile that lists them; and each folded panel of a page is one of its
     * features.
     */
    @Test
    fun theTableAndThePagesAgree() = runTest(timeout = 2.minutes) {
        val gitLab = FakeGitLabServer.start(DemoData.fake(TEST_TOKEN))
        val redmine = FakeRedmineServer.start(DemoData.fakeRequests())
        val project = """"provider": "gitlab", "apiUrl": "${gitLab.apiUrl}", "project": "${DemoData.PROJECT}""""
        val keys = Json.parseToJsonElement(File("../profiles/example.json").readText()).jsonObject
        fun with(vararg changed: Pair<String, String>) = "${JsonObject(keys - "deliveryTracker" - "requestTracker" + changed.map { (key, json) -> key to Json.parseToJsonElement(json) })}"
        val image = Machine(Path.of("/opt/hermes/bin/hermes"), window = { FakeWindow() }) { }
        val installations = listOf(
            Triple("a tracker that HERMES writes to", with("deliveryTracker" to "{$project}", "requestTracker" to """{"provider": "redmine", "apiUrl": "${redmine.apiUrl}"}"""), image),
            Triple("a tracker that HERMES only reads", with("product" to """{"trackers": [{"name": "app", $project}]}"""), Machine(appPath = null) { }),
            Triple("the required keys only", """{"name": "bare", "deliveryTracker": {$project}}""", Machine(appPath = null) { }),
            Triple("empty dependencies", """{"name": "short", "deliveryTracker": {$project}, "dependencies": {}}""", Machine(appPath = null) { }),
            Triple("the demo", null, image),
        )
        try {
            for ((name, profile, machine) in installations) started(profile, machine, filled = profile != null) { page ->
                val table = page("/features")
                val pages = FEATURES.map { it.page }.filter { it.isNotEmpty() }.distinct().associateWith { page(it) }
                val wrong = FEATURES.filter { it.page.isNotEmpty() }.mapNotNull { feature ->
                    val html = pages.getValue(feature.page)
                    val leads = "<dt><a href=\"${feature.place}\">" in table.replace(Regex(">\\s+<"), "><")
                    val there = if (feature.element != null) " id=\"${feature.element}\"" in html else nothingToShow[feature.page].orEmpty().none { it in visible(html) }
                    val expected = if (feature.key != null) " id=\"profile\"" in pages.getValue("/settings") && (feature.key.substringBefore('.') !in NAMED_TRACKERS || "\"product\"" !in profile!!) else leads
                    "${feature.id}: the table ${if (leads) "leads there" else "gives a reason"}, the page ${if (there) "has it" else "does not"}".takeIf { there != expected }
                }
                assertEquals(emptyList(), wrong, name)
                val fields = Regex("href=\"/settings#([^\"]+)\"").findAll(table).map { it.groupValues[1] }.toSet()
                assertEquals(emptySet(), fields.filterNot { " id=\"$it\"" in pages.getValue("/settings") }.toSet(), "$name: a link to a field that Settings does not have")
                // Folded too: the end of a list, where a figure comes from, and what is there only once the project has some of it, whose feature leads to its page.
                val others = listOf("-done\"", "-more\"", " id=\"origin", " id=\"new-release-note-") +
                    listOf("figures", "insights-outcomes", "small-groups", "past-releases", "new-product-release").map { " id=\"$it\"" }
                val unknown = pages.flatMap { (root, html) ->
                    // The runs of "History" and the sections of "Settings" are folded too, and are no features.
                    if (root == "/history" || root == "/settings") return@flatMap emptyList()
                    val panels = (listOf(html) + opened[root].orEmpty().map { page(it) }).flatMap { Regex("<details class=\"fold[^\"]*\"([^>]*)>").findAll(it) }.map { it.groupValues[1] }
                    // A page of a product has one for each tracker.
                    val known = FEATURES.filter { it.page == root }.flatMap { listOf(" id=\"${it.element}\"", " id=\"${it.element}-") } + others
                    panels.filterNot { attributes -> known.any { it in attributes } }.map { root to it }
                }
                assertEquals(emptyList(), unknown, "$name: a folded panel is no feature")
            }
        } finally {
            gitLab.stop()
            redmine.stop()
        }
    }

    /** feature-guide R7: the words that a text of the guide puts in quotation marks are on the page that it speaks of, in both languages. */
    @Test
    fun theQuotedWordsAreOnThePage() = runTest {
        started(profile = null) { page ->
            inEachLanguage { language ->
                val texts = FEATURES.filter { it.page.isNotEmpty() }.map { it.page to "${it.name} ${it.what}" } + ("/work-items" to message("features.neverRead")) +
                    STEPS.map { it.page to it.text } + (FEATURES_PAGE to message("tour.over")) + listOf("/" to message("tip.initiatives", 20), FEATURES_PAGE to message("tip.ended"))
                for ((address, text) in texts) for (quoted in Regex("\"([^\"]+)\"|«\\p{Z}*([^»]+?)\\p{Z}*»").findAll(text).map { it.groupValues[1] + it.groupValues[2] }) {
                    assertTrue(quoted in visible(page(address)), "$language $address: $quoted")
                }
            }
        }
    }
}
