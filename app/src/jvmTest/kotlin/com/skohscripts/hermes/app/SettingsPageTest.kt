package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.learning.selection
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.PROFILE_RULES
import com.skohscripts.hermes.core.profile.RETIRED_KEYS
import com.skohscripts.hermes.core.profile.SteeringBlockSettings
import com.skohscripts.hermes.core.profile.ValueType
import com.skohscripts.hermes.core.profile.at
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.core.product.NAMED_TRACKERS
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.product.productOf
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsPageTest {
    private val text = File("../profiles/example.json").readText()
    private val example = parseProfile(text)
    private val folder = createTempDirectory("settings-test")
    private val file: Path = folder.resolve("profile.json").also { Files.writeString(it, text) }
    private val keyring = MemoryKeyring()

    private fun pages(
        file: Path? = this.file, env: Map<String, String> = emptyMap(), keyring: Keyring = this.keyring, live: Map<String, LiveSecret> = emptyMap(), restarts: Boolean = false,
        product: Product = productOf(example), serve: (LearningSettings?) -> Unit = {}, check: suspend (HttpClient) -> Unit,
    ) = testApplication {
        application { settingsPage(product, file, folder, env, keyring.takeIf { file != null }, Notice(), live = live, restarts = restarts, serve = serve) }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, fields: List<Pair<String, String>>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice() = noticeOf(get("/settings").bodyAsText())

    private fun assertParts(html: String, vararg parts: String) = parts.forEach { assertTrue(it in html, "missing: $it\n$html") }

    private fun stored() = Json.parseToJsonElement(Files.readString(file)).jsonObject

    /** The form as the page shows it for [json]: the value of each key, and the box of each optional object it has. */
    private fun shown(json: JsonObject): List<Pair<String, String>> = PROFILE_RULES.mapNotNull { rule ->
        if (rule.type != ValueType.OBJECT) {
            "v:${rule.key}" to fieldValue(json, rule)
        } else {
            ("has:${rule.key}" to "on").takeIf { rule.key.split('.').fold<String, Any?>(json) { node, part -> (node as? JsonObject)?.get(part) } != null }
        }
    }

    /** The form of [json] with some fields changed; `null` leaves a field out, as a box that is not ticked. */
    private fun edited(json: JsonObject, vararg changes: Pair<String, String?>): List<Pair<String, String>> =
        shown(json).filterNot { field -> changes.any { it.first == field.first } } + changes.mapNotNull { (name, value) -> value?.let { name to it } }

    /** label-words R2: "Profile" starts with the link to the page of the labels, that of a profile that lists its trackers too. */
    @Test
    fun leadsToTheLabels() {
        val link = "<a href=\"/settings/labels\">Say what your labels mean</a>"
        for (content in listOf(text, listed)) {
            Files.writeString(file, content)
            pages { client -> assertParts(client.get("/settings").bodyAsText().replace(Regex(">\\s+<"), "><").replace(Regex("<p>The file still holds.*?</p>"), ""), "Profile</h2><p id=\"labels\">$link") }
        }
    }

    /** settings R4: in a window, the page offers to restart HERMES as long as what was saved waits, whatever was said since, and no more once the file is the profile that runs again, nor when it cannot be read, nor beside a form that was refused, which a restart would lose; without a window it never does. */
    @Test
    fun offersToRestart() {
        for (window in listOf(true, false)) pages(live = mapOf("token" to LiveSecret()), restarts = window) { client ->
            val button = "<form action=\"/restart\" method=\"post\""
            suspend fun offered() = button in client.get("/settings").bodyAsText()
            assertFalse(offered())
            client.form("/settings/profile", edited(stored(), "v:language" to "fr"))
            assertEquals("Settings saved: restart HERMES to apply them.", client.notice())
            assertEquals(window, offered())
            Files.writeString(file, "{")
            assertFalse(offered())
            Files.writeString(file, text)
            assertFalse(offered())
            // The profile was refused, and the token that came with it waits.
            val refused = client.form("/settings/profile", edited(stored(), "v:deliveryTracker.apiUrl" to "other.example.org", "token" to "token-2"))
            assertEquals(HttpStatusCode.BadRequest to false, refused.status to (button in refused.bodyAsText()))
            assertEquals(window, offered())
        }
    }

    /** The form of a profile that lists its trackers, as the page shows it for [json] with some fields changed. */
    private fun shared(json: JsonObject, vararg changes: Pair<String, String?>) =
        edited(json, *changes).filterNot { (name) -> name.substringAfter(':').substringBefore('.') in NAMED_TRACKERS } + ("listed" to "yes")

    /** settings R2, R3: a profile that lists its trackers has the form of every key but those that name one, its secrets among them; a save changes what the form says, keeps the trackers word for word and the keys in their order, and is refused as a start would refuse it, with a link to the trackers for what is wrong there. */
    @Test
    fun changesTheRestOfAProduct() {
        listProduct()
        val was = stored()
        pages { client ->
            val html = client.get("/settings").bodyAsText()
            for (rule in PROFILE_RULES) {
                val named = rule.key.substringBefore('.') in NAMED_TRACKERS
                val field = if (rule.type != ValueType.OBJECT) "id=\"v:${rule.key}\"" else "id=\"has:${rule.key}\"".takeIf { !rule.required } ?: continue
                assertEquals(!named, field in html, rule.key)
            }
            val form = html.substringAfter("<form action=\"/settings/profile\"").substringBefore("</form>")
            assertParts(form, "name=\"token:app\"", "name=\"requestKey\"", "name=\"v:requestTracker.apiUrl\" value=\"https://redmine.example.org\"")
            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", shared(was, "v:forecast.sampleWeeks" to "30", "has:learning" to "on", "v:learning.load" to "true", "for:token:lib" to "8 (https://gitlab.example.org/api/v4)", "token:lib" to "lib-1")).status)
            assertEquals("Settings saved: restart HERMES to apply them. Secrets: 1 stored, 0 cleared.", client.notice())
            assertEquals(was.keys.toList() + "learning", stored().keys.toList())
            assertEquals(was["product"], stored()["product"])
            assertEquals(listOf("30", "true"), listOf("forecast.sampleWeeks", "learning.load").map { "${stored().at(it)}" })
            val saved = Files.readString(file)
            client.form("/settings/profile", shared(stored()))
            assertEquals("Nothing was changed." to saved, client.notice() to Files.readString(file))

            // What the shared keys make wrong in the context of a tracker.
            Files.writeString(file, saved.replaceFirst("\"workQueues\": {}", "\"priorityRanks\": {\"high\": 1}"))
            val refused = client.form("/settings/profile", shared(stored(), "v:forecast.sampleWeeks" to "0"))
            assertEquals(HttpStatusCode.BadRequest, refused.status)
            assertParts(refused.bodyAsText(), "href=\"#v:forecast.sampleWeeks\"")
            assertParts(client.form("/settings/profile", shared(stored())).bodyAsText(), "href=\"#trackers\"", "not a priority of dependencies.priorityScale")
        }
    }

    /** settings R2: the form of a profile of one tracker, sent once the file lists its trackers, answers 409 and changes nothing, as the other one does the other way round. */
    @Test
    fun keepsEachFormForItsProfile() {
        val example = Json.parseToJsonElement(text).jsonObject
        listProduct()
        pages { client ->
            assertEquals(HttpStatusCode.Conflict, client.form("/settings/profile", shown(example)).status)
            assertEquals(listed, Files.readString(file))
            Files.writeString(file, text)
            assertEquals(HttpStatusCode.Conflict, client.form("/settings/profile", shared(example)).status)
            assertEquals(text, Files.readString(file))
        }
    }

    private val listed = """{"name": "team-1", "forecast": {"sampleWeeks": 20}, "product": {"trackers": [
        {"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "7", "context": {"workQueues": {}}},
        {"name": "lib", "parts": ["links", "backlog"], "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "8", "access": "write"},
        {"name": "desk", "role": "requests", "provider": "redmine", "apiUrl": "https://redmine.example.org", "project": "5"}]},
        "dependencies": {"requestLink": "/desk/(\\d+)"}}"""

    private val every = Part.entries.map { it.key }

    /** The boxes of the parts as ticked for each tracker, with the names that the form names. */
    private fun boxes(app: List<String> = every, lib: List<String> = listOf("backlog", "links"), desk: List<String> = listOf("links")) =
        listOf("app" to app, "lib" to lib, "desk" to desk).flatMap { (name, parts) -> listOf("tracker" to name) + parts.map { "parts:$name" to it } }

    /** A profile that lists two delivery trackers and a request tracker. */
    private fun listProduct() = Files.writeString(file, listed)

    private fun tracker(index: Int) = stored().getValue("product").jsonObject.getValue("trackers").jsonArray[index].jsonObject

    /** settings R14: a profile that lists its trackers has one line for each, request trackers included, with a box for each part, ticked as the profile says or as its role says, that of a part its connector cannot feed greyed with its reason; a list that cannot be read has none, and the page says so. */
    @Test
    fun showsTheBoxesOfTheParts() {
        listProduct()
        pages { client ->
            val html = client.get("/settings").bodyAsText().replace(Regex(">\\s+<"), "><")
            val form = html.substringAfter("<form action=\"/settings/parts\" method=\"post\"").substringBefore("</form>")
            fun ticked(name: String, state: String) = Regex("<input [^>]*>").findAll(form).map { it.value }
                .filter { "name=\"parts:$name\"" in it && "$state=\"$state\"" in it }.map { it.substringAfter("value=\"").substringBefore('"') }.toList()
            assertEquals(listOf(every, listOf("backlog", "links"), listOf("links")), listOf("app", "lib", "desk").map { ticked(it, "checked") })
            assertEquals(listOf(emptyList(), emptyList(), every - "links"), listOf("app", "lib", "desk").map { ticked(it, "disabled") })
            assertParts(form, "Save the parts", "cannot feed", "value=\"desk\"", "To do")
            Files.writeString(file, listed.replace("\"requests\"", "\"other\""))
            val broken = client.get("/settings").bodyAsText()
            assertParts(broken, "HERMES cannot read the trackers of the key product: correct them in the file.", "Save the settings")
            assertFalse("/settings/parts" in broken, broken)
        }
    }

    /** settings R14: the form changes the parts of the trackers and nothing else in the file, not the order of its keys nor one it no longer uses; a tracker whose boxes are those of its role gets no parts key, one whose set does not change keeps what it wrote; the file is read again with the same trackers, the file before is kept, and sending the same boxes again writes nothing. */
    @Test
    fun savesTheParts() {
        listProduct()
        val before = Files.readString(file)
        val was = stored()
        pages { client ->
            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/parts", boxes()).status)
            assertEquals("Nothing was changed.", client.notice())
            assertEquals(before, Files.readString(file))

            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/parts", boxes(app = listOf("queues", "backlog"), lib = every)).status)
            assertEquals("Settings saved: restart HERMES to apply them.", client.notice())
            assertEquals(before, Files.readString(folder.resolve("profile.json.bak")))
            assertEquals(was.keys.toList(), stored().keys.toList())
            assertEquals(JsonObject(was - "product"), JsonObject(stored() - "product"))
            assertEquals(listOf("name", "provider", "apiUrl", "project", "context", "parts"), tracker(0).keys.toList())
            assertEquals(Json.parseToJsonElement("""["backlog", "queues"]"""), tracker(0)["parts"])
            assertEquals(listOf("name", "provider", "apiUrl", "project", "access"), tracker(1).keys.toList())
            assertEquals(listOf("name", "role", "provider", "apiUrl", "project"), tracker(2).keys.toList())
            val read = parseProduct(Files.readString(file))
            assertEquals(listOf("app", "lib", "desk"), (read.trackers.map { it.deliveryTracker.name } + read.requestTrackers.map { it.name }))
            assertEquals(setOf(Part.BACKLOG, Part.QUEUES), read.trackers[0].deliveryTracker.parts)

            // A key that writes the parts of the role leaves with the next press.
            Files.writeString(file, listed.replace("\"links\", \"backlog\"", every.joinToString { "\"$it\"" }))
            client.form("/settings/parts", boxes(lib = every))
            assertFalse("parts" in tracker(1))
        }
    }

    /** settings R14: a greyed part sent all the same is refused as the reading of the profile refuses it, so is a tracker without any box, and so are boxes that a start would refuse (product R50); the file stays as it is, and the form comes back as sent with the problem under its tracker and a link to it. */
    @Test
    fun refusesParts() {
        listProduct()
        val before = Files.readString(file)
        pages { client ->
            val refused = client.form("/settings/parts", boxes(app = emptyList(), desk = listOf("links", "queues")))
            assertEquals(HttpStatusCode.BadRequest, refused.status)
            val html = refused.bodyAsText().replace(Regex(">\\s+<"), "><")
            assertParts(html, "Nothing was saved: 2 settings are refused.", "the redmine connector does not give queues", "must hold at least 1 item(s)", "href=\"#v:product.trackers[0].parts\"", "id=\"v:product.trackers[0].parts\"")
            assertFalse(Regex("<input [^>]*name=\"parts:app\"[^>]*checked").containsMatchIn(html), html)
            assertEquals(before, Files.readString(file))

            val alone = client.form("/settings/parts", boxes(app = listOf("backlog"), lib = listOf("backlog")))
            assertEquals(HttpStatusCode.BadRequest, alone.status)
            assertParts(alone.bodyAsText().replace(Regex(">\\s+<"), "><"), "no delivery tracker takes part in the links, which the requests of desk need", "href=\"#v:product\"", "id=\"v:product\"")
            assertEquals(before, Files.readString(file))
        }
    }

    /** settings R14: a form sent from another site is refused, and one of a file that changed meanwhile, whose trackers are no longer those of the form or are listed no more, answers 409; nothing is written. A profile without "product" has no such form. */
    @Test
    fun keepsThePartsForItsFile() {
        listProduct()
        val before = Files.readString(file)
        pages { client ->
            assertEquals(HttpStatusCode.Forbidden, client.form("/settings/parts", boxes(app = listOf("links")), origin = "https://elsewhere.example.org").status)
            assertEquals(HttpStatusCode.Conflict, client.form("/settings/parts", boxes() + ("tracker" to "site")).status)
            assertEquals(before, Files.readString(file))
            Files.writeString(file, text)
            assertFalse("/settings/parts" in client.get("/settings").bodyAsText())
            assertEquals(HttpStatusCode.Conflict, client.form("/settings/parts", boxes()).status)
            assertEquals(text, Files.readString(file))
        }
    }

    /** settings R2, R3: a key that HERMES no longer uses is named under "Profile" with what replaces it and the WALL-E that needs it, for both forms of the profile; a save leaves it out, and the copy keeps it. */
    @Test
    fun leavesOutAKeyNoLongerUsed() {
        assertEquals(RETIRED_KEYS.map { "settings.retired.$it" }.toSet(), messageKeys().filter { it.startsWith("settings.retired.") }.toSet())
        val said = "<h2>Profile</h2><p>The file still holds dependencies.requestLink, which is no longer used: "
        val key = "\"requestLink\": \"/desk/(\\\\d+)\""
        val old = text.replaceFirst("\"dependencies\": {", "\"dependencies\": {$key,")
        Files.writeString(file, old)
        pages { client ->
            suspend fun page() = client.get("/settings").bodyAsText().replace(Regex(">\\s+<"), "><")
            assertParts(page(), said, "fill in dependencies.requestAddress. WALL-E 1.0.0 still needs the key: ", "update WALL-E before you save.</p><p id=\"labels\">")
            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", shown(stored())).status)
            assertEquals(Json.parseToJsonElement(text), stored())
            assertEquals(old, Files.readString(folder.resolve("profile.json.bak")))
            assertFalse("no longer used" in page())

            // A product, whose tracker holds the key in its context.
            val tracker = """{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "7", "context": {"dependencies": {$key}}}"""
            val shared = JsonObject(stored() - "deliveryTracker" - "requestTracker" + ("product" to Json.parseToJsonElement("""{"trackers": [$tracker]}""")))
            Files.writeString(file, "$shared")
            assertParts(page(), said)
        }
    }

    /** application-theme R28: "Save the settings" stands in a bar after the form of the settings, which it names, so that it stays in sight from the top of the page; it is the one button of that form, which holds the secrets too (settings R5). */
    @Test
    fun keepsSaveInSight() = pages { client ->
        val html = client.get("/settings").bodyAsText().replace(Regex(">\\s+<"), "><")
        assertTrue("</form><p class=\"stay\"><button type=\"submit\" class=\"button-primary\" form=\"profile\">Save the settings</button></p>" in html, html)
        // One form bears that name, the one of the profile, and the bar is not inside it: a bar in a form shows only once the form is reached.
        assertEquals(1, Regex(" id=\"profile\"").findAll(html).count())
        val form = html.substringAfter("<form action=\"/settings/profile\" method=\"post\" id=\"profile\">").substringBefore("</form>")
        assertFalse("class=\"stay\"" in form || "<button" in form, form)
        assertTrue("name=\"token\"" in form && "name=\"v:name\"" in form && "/settings/secrets" !in html, html)
    }

    /** settings R1, R2: the page says where the settings live, and shows the profile as one field per key, by sections, a list as one text per line, a box for an object the profile may leave out; a demo has no form. */
    @Test
    fun showsTheSettings() {
        pages { client ->
            val html = client.get("/settings").bodyAsText()
            assertParts(
                html, "<h1>Settings</h1>", "<p>What you save here applies once HERMES restarts. A token or a key serves at once.</p>", "<p>The profile is the file $file; the data folder is $folder.</p>",
                "<form action=\"/settings/profile\" method=\"post\" id=\"profile\">", "<details class=\"fold\" open=\"open\">", "<summary>General</summary>", "<summary>deliveryTracker</summary>", "<summary>priorities</summary>",
                "<label for=\"v:name\"><code>name</code> <span class=\"qualifier\">(required)</span></label>",
                "<input type=\"text\" name=\"v:name\" value=\"example\" size=\"70\" id=\"v:name\" aria-describedby=\"help:name\">",
                "<select id=\"v:deliveryTracker.provider\" name=\"v:deliveryTracker.provider\" aria-describedby=\"help:deliveryTracker.provider\"><option value=\"gitlab\" selected=\"selected\">gitlab</option><option value=\"github\">github</option></select>",
                "<textarea rows=\"4\" cols=\"70\" id=\"v:priorities.stakeholders\" name=\"v:priorities.stakeholders\" aria-describedby=\"help:priorities.stakeholders\">amy=Amy Lind*2\nbo=Bo Chen\ncy=Cy Moreau</textarea>",
                "<input type=\"checkbox\" name=\"has:priorities.steeringBlock\" id=\"has:priorities.steeringBlock\" checked=\"checked\" aria-describedby=\"help:priorities.steeringBlock\"> <code>priorities.steeringBlock</code> present",
                "<input type=\"checkbox\" name=\"has:forecast\"", "<a href=\"/roles\">Roles</a>",
            )
            assertEquals(1, Regex("<details class=\"fold\" open").findAll(html).count())
            assertEquals(PROFILE_RULES.count { it.type != ValueType.OBJECT }, Regex("name=\"v:").findAll(html).count())
            // A key that is true or false has three choices.
            assertTrue(Regex("<select id=\"v:requestTracker.relatedLinks\" name=\"v:requestTracker.relatedLinks\" aria-describedby=\"help:requestTracker.relatedLinks\"><option value=\"\"( selected=\"selected\")?>default</option><option value=\"true\"( selected=\"selected\")?>yes</option><option value=\"false\"( selected=\"selected\")?>no</option></select>").containsMatchIn(html), html)
        }
        pages(file = null) { client ->
            val html = client.get("/settings").bodyAsText()
            assertParts(html, "<p>The demo has no settings to change.</p>")
            assertFalse("<form" in html)
            assertEquals(HttpStatusCode.NotFound, client.form("/settings/profile", emptyList()).status)
            assertEquals(HttpStatusCode.NotFound, client.form("/settings/secrets", emptyList()).status)
        }
    }

    /** settings R7: every key of the profile, and no other, has a sentence in both languages, which its field or its box names as its description; the words of the steering block and of the blocked-by section say the text that applies when they are blank. */
    @Test
    fun saysWhatEachSettingIsFor() {
        assertEquals(PROFILE_RULES.map { "settings.help.${it.key}" }.toSet(), messageKeys().filter { it.startsWith("settings.help.") }.toSet())
        val defaults = Json { encodeDefaults = true }
        val words = defaults.encodeToJsonElement(SteeringBlockSettings.serializer(), SteeringBlockSettings()).jsonObject.mapKeys { "priorities.steeringBlock.${it.key}" } +
            defaults.encodeToJsonElement(DependencySettings.serializer(), DependencySettings()).jsonObject.mapKeys { "dependencies.${it.key}" }
        /** The texts of a default: a word, those of a list, the two marks around a table; a switch and a number have none. */
        fun texts(value: JsonElement): List<String> = when (value) {
            is JsonArray -> value.flatMap(::texts)
            is JsonObject -> value.values.flatMap(::texts)
            is JsonPrimitive -> listOfNotNull(value.content.takeIf { value.isString })
        }
        pages { client ->
            for ((language, address) in listOf(
                "en" to "Address of a work item, its number in place of {id}, for the links written in the descriptions. Blank, or that of the example: the number alone.",
                "fr" to "Adresse d’une fiche, son numéro à la place de {id}, pour les liens écrits dans les descriptions. Vide, ou celle de l’exemple\u202F: le numéro seul.",
            )) {
                try {
                    useLanguage(language)
                    val html = client.get("/settings").bodyAsText()
                    assertParts(html, "<small id=\"help:dependencies.workItemAddress\">$address</small>")
                    // The address of the API, an example for each provider.
                    val help = html.substringAfter("<small id=\"help:deliveryTracker.apiUrl\">").substringBefore("</small>")
                    assertTrue("https://gitlab.example.org/api/v4" in help && "https://api.github.com" in help, help)
                    for (rule in PROFILE_RULES) {
                        assertEquals(1, Regex(Regex.escape("<small id=\"help:${rule.key}\">")).findAll(html).count(), rule.key)
                        // An object that a profile must hold has neither field nor box.
                        val fields = if (rule.type == ValueType.OBJECT && rule.required) 0 else 1
                        assertEquals(fields, Regex(Regex.escape("aria-describedby=\"help:${rule.key}\"")).findAll(html).count(), rule.key)
                    }
                    for ((key, value) in words) for (text in texts(value)) assertTrue(text in settingHelp(key), "$language $key")
                } finally {
                    useLanguage("en")
                }
            }
        }
    }

    /** settings R3: an address that is that of web pages is saved all the same, and the notice says what to write in its place, with a link to its field. */
    @Test
    fun saysWhatToWriteForTheAddressOfWebPages() = pages { client ->
        for ((address, said) in listOf(
            "https://gitlab.example.org/example-group/example-project" to "https://gitlab.example.org/api/v4",
            "https://gitlab.example.org/api/v4" to null,
        )) {
            client.form("/settings/profile", edited(stored(), "v:deliveryTracker.apiUrl" to address))
            assertEquals(address, parseProfile(Files.readString(file)).deliveryTracker.apiUrl)
            // The second is the address that runs.
            val notice = said?.let { "Settings saved: restart HERMES to apply them.<br>The address of the tracker is that of its web pages, not of its API. Write $it in its place. <a href=\"/settings#v:deliveryTracker.apiUrl\">Settings</a>" }
                ?: "Settings saved, and in use."
            assertParts(client.get("/settings").bodyAsText(), "<p role=\"status\">$notice</p>")
        }
    }

    /** settings R2, R3, R4: the form sent back as shown gives the same profile; a change is checked as a profile at start, written in one move with the file before kept as ".bak", and said to apply at the next start; with a problem nothing is saved, the top of the page counts the settings refused and links to their fields, and each problem is under its field, its section opened. */
    @Test
    fun savesTheProfile() = pages { client ->
        val before = stored()
        assertEquals(before, profileOf(Parameters.build { shown(before).forEach { (name, value) -> append(name, value) } }))

        val changed = edited(
            before, "has:priorities.steeringBlock" to null, "v:deliveryTracker.project" to "example-group/other", "v:weeklyReport.flagLabel" to "", "v:priorities.owner" to " ",
            "v:priorities.divergenceThreshold" to " 3 ", "v:requestTracker.relatedLinks" to "false",
        )
        val saved = client.form("/settings/profile", changed)
        assertEquals(HttpStatusCode.SeeOther to "/settings", saved.status to saved.headers[HttpHeaders.Location])
        assertEquals("Settings saved: restart HERMES to apply them.", client.notice())
        val after = parseProfile(Files.readString(file))
        assertEquals("example-group/other", after.deliveryTracker.project)
        assertEquals(listOf(null, null, 3, false), listOf(after.priorities!!.steeringBlock, after.priorities!!.owner, after.priorities!!.divergenceThreshold, after.requestTracker!!.relatedLinks))
        // An object whose box stays ticked with no key filled is written empty.
        assertTrue(after.weeklyReport != null && "\"weeklyReport\": {}" in Files.readString(file).replace(Regex("\\{\\s+}"), "{}"), Files.readString(file))
        assertEquals(text, Files.readString(folder.resolve("profile.json.bak")))
        assertEquals(listOf("profile.json", "profile.json.bak"), Files.list(folder).use { all -> all.map { it.fileName.toString() }.sorted().toList() })

        // Problems: nothing is saved, and the form comes back as it was sent.
        val kept = Files.readString(file)
        val wrong = edited(stored(), "v:name" to "Not A Name", "v:deliveryTracker.apiUrl" to "ftp://nowhere", "v:priorities.divergenceThreshold" to "many", "v:priorities.owner" to "zed")
        val refused = client.form("/settings/profile", wrong)
        assertEquals(HttpStatusCode.BadRequest, refused.status)
        val html = refused.bodyAsText()
        val written = "expected lower-case letters, digits and hyphens only, as my-product"
        assertParts(
            html, "value=\"Not A Name\"", "value=\"ftp://nowhere\"", "name=\"v:priorities.divergenceThreshold\" value=\"many\"",
            "<p role=\"alert\">name: $written</p>", "<p role=\"alert\">deliveryTracker.apiUrl: expected an address ", "<p role=\"alert\">priorities.divergenceThreshold: expected a whole number",
        )
        assertEquals(3, Regex("<details class=\"fold\" open").findAll(html).count())
        assertEquals(kept, Files.readString(file))
        // It starts with how many settings are refused, then a link to the field of each and how to write it.
        val top = html.substringAfter("<h1>Settings</h1>").substringBefore("A setting saved here").replace(Regex(">\\s+<"), "><")
        assertTrue("${FAILED_NOTICE}Nothing was saved: 3 settings are refused.</p><ul><li><a href=\"#v:name\"><code>name</code></a>: $written</li>" in top, top)
        val fields = Regex("href=\"#([^\"]+)\"").findAll(top).map { it.groupValues[1] }.toList()
        assertEquals(listOf("v:name", "v:deliveryTracker.apiUrl", "v:priorities.divergenceThreshold"), fields)
        for (field in fields) assertEquals(1, Regex(" id=\"${Regex.escape(field)}\"").findAll(html).count(), field)
        // The script shows the page from there after a form, instead of where it was left (application-theme R6).
        for (page in listOf(html, client.get("/settings").bodyAsText())) assertParts(page, "<main id=\"content\" data-top=\"true\">")

        // A problem that the rule table cannot say comes alone, once the others are gone; that of an object leads to its box.
        val alone = client.form("/settings/profile", edited(stored(), "v:priorities.owner" to "zed")).bodyAsText()
        assertParts(alone, "${FAILED_NOTICE}Nothing was saved: 1 setting is refused.</p>", "<p role=\"alert\">priorities.owner: no stakeholder has the ID zed</p>")
        val block = client.form("/settings/profile", edited(stored(), "has:priorities.steeringBlock" to "on", "has:dependencies" to null)).bodyAsText()
        assertParts(block, "<a href=\"#has:priorities.steeringBlock\"><code>priorities.steeringBlock</code></a>: needs dependencies.steeringMarkers</li>", " id=\"has:priorities.steeringBlock\"")
        // The items of a list that are refused are one setting, said once.
        val days = client.form("/settings/profile", edited(stored(), "v:forecast.extraHolidays" to "15/05/2027\n2027-05-15\n16/05/2027")).bodyAsText()
        assertParts(
            days, "Nothing was saved: 1 setting is refused.", "<code>forecast.extraHolidays</code></a>: expected a day, as 2027-05-15</li>",
            "<p role=\"alert\">forecast.extraHolidays[2]: expected a day, as 2027-05-15</p>",
        )
        assertEquals(kept, Files.readString(file))
        assertEquals(HttpStatusCode.Forbidden, client.form("/settings/profile", shown(stored()), origin = "https://evil.example").status)

        // A folder that cannot be written.
        folder.toFile().setWritable(false)
        try {
            val blocked = client.form("/settings/profile", edited(stored(), "v:language" to "fr") + ("token" to "typed"))
            assertEquals(HttpStatusCode.BadRequest, blocked.status)
            assertParts(blocked.bodyAsText(), "${FAILED_NOTICE}The profile file $file cannot be written: ", ". Secrets: 1 stored, 0 cleared.</p>")
            assertEquals("typed", keyring.secrets["example/delivery-tracker"])
        } finally {
            folder.toFile().setWritable(true)
        }
        assertEquals(kept, Files.readString(file))
    }

    /** settings R3, R5: one press saves the profile and stores the secrets typed, and the notice says both; what is refused, by the check or by the keyring, does not hold back the rest, and comes first, in French too; a form that says what the file says leaves the file and its copy. */
    @Test
    fun savesAllInOnePress() = pages { client ->
        suspend fun press(vararg changes: Pair<String, String?>) = client.form("/settings/profile", edited(stored(), *changes))
        assertEquals(HttpStatusCode.SeeOther, press("v:deliveryTracker.project" to "example-group/other", "token" to "glpat-secret-1").status)
        assertEquals("Settings saved: restart HERMES to apply them. Secrets: 1 stored, 0 cleared.", client.notice())
        assertEquals("example-group/other", parseProfile(Files.readString(file)).deliveryTracker.project)
        assertEquals(mapOf("example/delivery-tracker" to "glpat-secret-1"), keyring.secrets)

        // A secret alone: the copy still holds the profile before the last change.
        val saved = Files.readString(file)
        press("token" to "", "requestKey" to "key-2")
        assertEquals("Settings saved: restart HERMES to apply them. Secrets: 1 stored, 0 cleared.", client.notice())
        assertEquals(listOf(saved, text), listOf(file, folder.resolve("profile.json.bak")).map(Files::readString))
        press()
        assertEquals("Nothing was changed.", client.notice())

        // The profile is refused: the page never sends a secret back, so it is stored.
        val refused = press("v:name" to "Not A Name", "token" to "glpat-secret-3", "clear:requestKey" to "on")
        assertEquals(HttpStatusCode.BadRequest, refused.status)
        val html = refused.bodyAsText()
        assertParts(html, "${FAILED_NOTICE}The profile was not saved: 1 setting is refused. Secrets: 1 stored, 1 cleared.</p>", "defined in the keyring")
        assertFalse("glpat" in html, html)
        assertEquals(saved, Files.readString(file))
        assertEquals(mapOf("example/delivery-tracker" to "glpat-secret-3"), keyring.secrets)

        // The keyring refuses: the profile is saved.
        keyring.failure = "no Secret Service"
        val kept = "1 secret was not changed, the keyring refused: no Secret Service. To do without the keyring, quit HERMES and start it with the variable HERMES_DELIVERY_TRACKER_TOKEN set."
        assertEquals(HttpStatusCode.SeeOther, press("v:deliveryTracker.project" to "example-group/third", "token" to "glpat-secret-4").status)
        assertEquals("failed: $kept Settings saved: restart HERMES to apply them.", client.notice())
        assertEquals("example-group/third", parseProfile(Files.readString(file)).deliveryTracker.project)
        assertParts(press("v:name" to "Not A Name", "token" to "glpat-secret-4").bodyAsText(), "${FAILED_NOTICE}Nothing was saved: 1 setting is refused. $kept</p>")
        useLanguage("fr")
        try {
            val french = press("v:name" to "Not A Name", "v:forecast.extraHolidays" to "15/05/2027", "token" to "a", "requestKey" to "b").bodyAsText()
            assertParts(french, "Rien n’a été enregistré${colon()}2 réglages sont refusés. 2 secrets n’ont pas été modifiés, le trousseau a refusé${colon()}no Secret Service. Pour vous passer du trousseau, quittez HERMES et relancez-le en définissant les variables HERMES_DELIVERY_TRACKER_TOKEN, HERMES_REQUEST_TRACKER_KEY.</p>")
        } finally {
            useLanguage("en")
        }
    }

    /** settings R2: a list that the profile must hold and that may be empty is saved empty when its field is blank, and no "(required)" stands beside it; a list that needs an item keeps both; a key of `dependencies` that is blank is left out, and takes its default. */
    @Test
    fun savesAnEmptyList() = pages { client ->
        val key = "categorisation.criteria"
        assertEquals(listOf(key), PROFILE_RULES.filter { it.type == ValueType.STRINGS && it.required && it.minItems == 0 }.map { it.key })
        val html = client.get("/settings").bodyAsText()
        assertParts(html, "<label for=\"v:$key\"><code>$key</code></label>")
        assertParts(html, "<code>dependencies.requestContext.columns</code> <span class=\"qualifier\">(required)</span>")
        val short = PROFILE_RULES.map { it.key }.filter { it.startsWith("dependencies.") }
        val blank = edited(stored(), "v:$key" to " \n", *short.map { "v:$it" to "" }.toTypedArray(), *short.map { "has:$it" to null }.toTypedArray())
        assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", blank).status)
        val saved = parseProfile(Files.readString(file))
        assertEquals(emptyList<String>() to DependencySettings(), saved.categorisation!!.criteria to saved.dependencies)
        assertParts(client.get("/settings").bodyAsText(), "<code>dependencies.headings</code></label>")
        Files.writeString(file, text)
        assertParts(client.form("/settings/profile", edited(stored(), "v:dependencies.requestContext.columns" to "")).bodyAsText(), "<p role=\"alert\">dependencies.requestContext.columns: required key missing</p>")
    }

    /** settings R4: what the dates learn from and the switch of learning serve at once (machine-learning R1, R67), whatever is saved with them: they are given to the record, and only another change waits for a restart. */
    @Test
    fun usesTheSelectionAtOnce() {
        val given = mutableListOf<LearningSettings?>()
        pages(serve = given::add, restarts = true) { client ->
            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", edited(stored(), "v:learning.unselected" to "tracker.example.com/group/lib\n", "v:learning.datesReach" to "tracker")).status)
            assertEquals("Settings saved, and in use.", client.notice())
            assertFalse("action=\"/restart\"" in client.get("/settings").bodyAsText())
            for (wrong in listOf(arrayOf("v:learning.unselected" to "lib"), arrayOf("v:learning.enabled" to "true", "v:learning.record" to "false"))) {
                assertEquals(HttpStatusCode.BadRequest, client.form("/settings/profile", edited(stored(), *wrong)).status)
            }
            client.form("/settings/profile", edited(stored(), "v:learning.enabled" to "true"))
            assertEquals("Settings saved, and in use.", client.notice())
            client.form("/settings/profile", edited(stored(), "v:learning.datesReach" to "", "v:learning.backupDays" to "3"))
            assertEquals("Settings saved: restart HERMES to apply them.", client.notice())
        }
        val left = setOf("tracker.example.com/group/lib")
        assertEquals(listOf(Selection(left, Reach.TRACKER) to false, Selection(left, Reach.TRACKER) to true, Selection(left) to true), given.map { it.selection() to it!!.enabled })
    }

    /** settings R2: a list whose texts are known is typed one by line as any other, and a text that is not one of them is refused with those that are. */
    @Test
    fun typesAListOfKnownTexts() = pages { client ->
        val key = "insights.hidden"
        val field = "<textarea rows=\"2\" cols=\"70\" id=\"v:$key\" name=\"v:$key\" aria-describedby=\"help:$key\">"
        assertParts(client.get("/settings").bodyAsText(), "$field</textarea>")
        assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", edited(stored(), "has:insights" to "on", "v:$key" to "K3\nK1\n")).status)
        assertEquals(listOf("K3", "K1"), parseProfile(Files.readString(file)).insights.hidden)
        assertParts(client.get("/settings").bodyAsText(), "${field.replace("rows=\"2\"", "rows=\"3\"")}K3\nK1</textarea>")
        assertParts(client.form("/settings/profile", edited(stored(), "v:$key" to "K1\nK11")).bodyAsText(), "$key[1]: must be one of: K1, K2, K3, K4, K5, K6, K7, K8, K10")
    }

    /** settings R1: the page shows the secrets, the profile, the entry of the menu, the encryption, then the link to the roles; a profile that lists its trackers has them first, and a file that cannot be read has no form of the profile. */
    @Test
    fun ordersThePage() = LocalStore.open(folder.resolve("hermes.db")).use { store ->
        val product = """{"name": "team-1", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "7"}]}}"""
        for (content in listOf(text, product, "{")) {
            Files.writeString(file, content)
            testApplication {
                application {
                    val door = Door(folder, DoorState.Undecided, keyring, { }, elsewhere = { false }) { null }
                    settingsPage(productOf(example), file, folder, emptyMap(), keyring, Notice(), door, MenuOffer(LinuxEntry(Path.of("/opt/hermes/bin/hermes"), folder), store))
                }
                val html = client.get("/settings").bodyAsText()
                assertEquals(listOfNotNull("Trackers".takeIf { content == product }, "Secrets", "Profile", "Applications menu", "Encryption"), Regex("<h2[^>]*>([^<]*)</h2>").findAll(html).map { it.groupValues[1] }.toList(), content)
                assertTrue("<a href=\"/roles\">" in html.substringAfter(">Encryption</h2>"), html)
                // One form holds what its button saves: nothing else is sent, nor loses what was typed.
                assertEquals(if (content == "{") 1 else 0, Regex("Save the secrets").findAll(html).count(), html)
            }
        }
    }

    /** settings R3, R5, R13: a profile saved under another name takes its secrets with it, the former entry deleted once the copy is read back, and a secret typed afterwards, or in the same form, is filed under that name; an account that holds a secret keeps it. */
    @Test
    fun keepsTheSecretsOfARenamedProfile() {
        // As the keyring of the system, which throws for a secret it does not have.
        val system = object : Keyring by keyring {
            override fun get(account: String) = keyring.get(account) ?: throw KeyringException("no secret of $account")
        }
        pages(keyring = system) { client ->
            suspend fun rename(name: String) = assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", edited(stored(), "v:name" to name)).status)
            client.form("/settings/secrets", listOf("token" to "first"))
            rename("my-product")
            val kept = mapOf("my-product/delivery-tracker" to "first")
            assertEquals(kept, keyring.secrets)
            assertParts(client.get("/settings").bodyAsText(), "Token of the delivery tracker<br><span class=\"qualifier\">defined in the keyring</span>")

            client.form("/settings/secrets", listOf("token" to "second"))
            assertEquals(kept + ("my-product/delivery-tracker" to "second"), keyring.secrets)
            keyring.secrets["other/delivery-tracker"] = "of another installation"
            rename("other")
            assertEquals("of another installation", keyring.secrets["other/delivery-tracker"])
            assertEquals("second", keyring.secrets["my-product/delivery-tracker"])

            // Typed or cleared in the same press as the name.
            keyring.secrets["last/delivery-tracker"] = "of another installation"
            client.form("/settings/profile", edited(stored(), "v:name" to "last", "token" to "third"))
            assertEquals(listOf(null, "third"), listOf("other", "last").map { keyring.secrets["$it/delivery-tracker"] })
            client.form("/settings/profile", edited(stored(), "v:name" to "end", "clear:token" to "on"))
            assertEquals(listOf(null, null), listOf("last", "end").map { keyring.secrets["$it/delivery-tracker"] })
            // A key typed while its tracker leaves the profile is kept for its return.
            client.form("/settings/profile", edited(stored(), "has:requestTracker" to null, "requestKey" to "key-2"))
            assertEquals("key-2", keyring.secrets["end/request-tracker"])
        }
        // A copy that cannot be written: the former entry stays.
        val refusing = object : Keyring by system {
            override fun set(account: String, secret: String) =
                if (account.startsWith("renamed/")) throw KeyringException("read only") else keyring.set(account, secret)
        }
        keyring.secrets.clear()
        pages(keyring = refusing) { client ->
            client.form("/settings/secrets", listOf("token" to "first"))
            val former = keyring.secrets.toMap()
            client.form("/settings/profile", edited(stored(), "v:name" to "renamed"))
            assertEquals(former, keyring.secrets)
        }
    }

    /** The profile of the example, whose delivery tracker is on [host]. */
    private fun on(host: String) = text.replace("https://gitlab.example.org/api/v4", "https://$host/api/v4")

    /** settings R17: a secret that was given for another address than that of the profile says both beside its field, in the form of a product too; given again, it says nothing more. */
    @Test
    fun saysForWhichAddressASecretWasGiven() {
        fun alert(name: String, given: String, now: String) = "<p role=\"alert\">$name: given for $given, while the profile says $now. HERMES sends it nowhere. Check the address, then give it again.</p>"
        Files.writeString(file, on("b.example.com"))
        keyring.secrets += mapOf(
            "example/delivery-tracker" to "token-1", "example/delivery-tracker/address" to "https://a.example.com/api/v4 (gitlab)",
            "example/request-tracker" to "key-1", "example/request-tracker/address" to "https://requests.example.com (redmine)",
        )
        val token = alert("Token of the delivery tracker", "https://a.example.com/api/v4 (gitlab)", "https://b.example.com/api/v4 (gitlab)")
        val key = alert("Key of the request tracker", "https://requests.example.com (redmine)", "https://requests.example.org (redmine)")
        pages { client ->
            suspend fun shown() = client.get("/settings").bodyAsText().replace(Regex(">\\s+<"), "><")
            assertParts(shown(), token, key)
            // The page of a form that is refused shows its own values: there the token is at its address again.
            val refused = client.form("/settings/profile", edited(stored(), "v:deliveryTracker.apiUrl" to "https://A.example.com/api/v4/", "v:requestTracker.apiUrl" to "nowhere")).bodyAsText()
            assertFalse("Token of the delivery tracker: given for" in refused, refused)
            assertTrue("Key of the request tracker: given for https://requests.example.com (redmine), while the profile says nowhere (redmine)." in refused, refused)

            client.form("/settings/secrets", listOf("token" to "token-2"))
            val html = shown()
            assertFalse("Token of the delivery tracker: given for" in html, html)
            assertParts(html, key)
        }
        Files.writeString(file, several("app" to "group/app", "lib" to "group/lib"))
        keyring.secrets += mapOf("team/trackers/lib" to "lib-1", "team/trackers/lib/address" to "https://a.example.com/api/v4 (gitlab)", "team/trackers/app" to "app-1")
        pages(product = parseProduct(Files.readString(file))) { client ->
            val html = client.get("/settings").bodyAsText()
            assertParts(html, alert("Token of lib", "https://a.example.com/api/v4 (gitlab)", "https://gitlab.example.org/api/v4 (gitlab)"))
            assertFalse("Token of app: given for" in html, html)
        }
    }

    /**
     * settings R18: a secret typed is kept with the address of the form that it came in, whatever the file says by then; it follows the profile that takes another name, and leaves with its secret.
     * A keyring that refuses the address alone is told, and the secret serves.
     */
    @Test
    fun keepsTheAddressOfASecret() {
        fun entries(name: String = "example") = listOf("", "/address").map { keyring.secrets["$name/delivery-tracker$it"] }
        fun at(host: String) = "https://$host/api/v4 (gitlab)"
        // As the keyring of the system, which throws for an entry that it does not have.
        var refuses = false
        val system = object : Keyring by keyring {
            override fun get(account: String) = keyring.get(account) ?: throw KeyringException("no secret of $account")
            override fun set(account: String, secret: String) = if (refuses && account.endsWith("/address")) throw KeyringException("read only") else keyring.set(account, secret)
            override fun delete(account: String) = if (account in keyring.secrets) keyring.delete(account) else throw KeyringException("no secret of $account")
        }
        Files.writeString(file, on("a.example.com"))
        val runs = parseProduct(on("a.example.com"))
        val live = LiveSecret()
        pages(keyring = system, live = mapOf("token" to live), product = runs) { client ->
            suspend fun press(vararg changes: Pair<String, String?>) = client.form("/settings/profile", edited(stored(), *changes)).status
            client.type("token" to "token-1")
            assertEquals(listOf<String?>("token-1", at("a.example.com")) to "token-1", entries() to live.value)
            press("v:deliveryTracker.apiUrl" to "https://b.example.com/api/v4", "token" to "token-2")
            assertEquals(listOf<String?>("token-2", at("b.example.com")) to "token-1", entries() to live.value)
            press("v:deliveryTracker.apiUrl" to "https://a.example.com/api/v4", "v:name" to "renamed", "token" to "token-4")
            assertEquals(listOf<String?>("token-4", at("a.example.com")) to "token-4", entries("renamed") to live.value)
            press("v:name" to "again")
            assertEquals(listOf(listOf(null, null), listOf<String?>("token-4", at("a.example.com"))), listOf(entries("renamed"), entries("again")))
            // Of an address that was refused there is none to keep; the profile saved next gives it.
            assertEquals(HttpStatusCode.BadRequest, press("v:deliveryTracker.apiUrl" to "a.example.com", "token" to "token-5"))
            assertEquals(listOf<String?>("token-5", null), entries("again"))
            press()
            assertEquals(listOf<String?>("token-5", at("a.example.com")) to "token-5", entries("again") to live.value)
            // Once it has that of another tracker, it is not for the one that runs.
            press("v:deliveryTracker.apiUrl" to "b.example.com", "token" to "token-6")
            press("v:deliveryTracker.apiUrl" to "https://b.example.com/api/v4")
            press("v:deliveryTracker.apiUrl" to "https://a.example.com/api/v4")
            assertEquals(listOf<String?>("token-6", at("b.example.com")) to "token-5", entries("again") to live.value)

            press("clear:token" to "on")
            assertEquals(listOf(null, null), entries("again"))
            assertEquals("Settings saved: restart HERMES to apply them. Secrets: 0 stored, 1 cleared.", client.notice())

            refuses = true
            assertEquals(
                "failed: 1 secret was stored without the address that it is for, the keyring refused: read only. After a change of address, give it again. Settings saved: restart HERMES to apply them. Secrets: 1 stored, 0 cleared.",
                client.type("token" to "token-7"),
            )
            assertEquals(listOf<String?>("token-7", null) to "token-7", entries("again") to live.value)
        }

        // The example is nobody's, and web pages answer no request: there is no address to keep yet.
        for ((apiUrl, address) in mapOf("https://gitlab.example.org/api/v4/" to null, "https://gitlab.com/group/app" to null, "https://gitlab.com/api/v4" to "https://gitlab.com/api/v4 (gitlab)")) {
            assertEquals(address, tokenOf(productOf(example.copy(deliveryTracker = example.deliveryTracker.copy(apiUrl = apiUrl))), "").kept, apiUrl)
        }

        // The form of the secrets alone, shown before the file gave another address: the token is for the one that was shown.
        refuses = false
        fun product(host: String) = """{"name": "team", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "https://$host/api/v4", "project": "group/app"}]}}"""
        Files.writeString(file, product("a.example.com"))
        val alone = LiveSecret()
        pages(keyring = system, live = mapOf("token" to alone), product = parseProduct(product("a.example.com"))) { client ->
            val shown = client.get("/settings").bodyAsText()
            Files.writeString(file, product("b.example.com"))
            client.type("token" to "token-8", page = shown)
            assertEquals(listOf<String?>("token-8", at("a.example.com")) to "", entries("team") to alone.value)
            assertParts(client.get("/settings").bodyAsText(), "Token of the delivery tracker: given for ${at("a.example.com")}, while the profile says ${at("b.example.com")}.")
            Files.writeString(file, product("a.example.com"))
            client.type("token" to "token-9")
            assertEquals(listOf<String?>("token-9", at("a.example.com")) to "token-9", entries("team") to alone.value)
        }
    }

    /** settings R12: a secret that the keyring refuses names the variable that gives it. */
    @Test
    fun namesTheVariableWhenTheKeyringRefuses() = pages { client ->
        keyring.failure = "no Secret Service"
        suspend fun press(vararg fields: Pair<String, String>): String? {
            client.form("/settings/secrets", fields.toList())
            return client.notice()
        }
        val refused = "failed: 1 secret was not changed, the keyring refused: no Secret Service."
        val without = "To do without the keyring, quit HERMES and start it with"
        assertEquals("$refused $without the variable HERMES_DELIVERY_TRACKER_TOKEN set.", press("token" to "t"))
        assertEquals("$refused $without the variable HERMES_REQUEST_TRACKER_KEY set.", press("requestKey" to "k"))
        assertEquals(
            "failed: 2 secrets were not changed, the keyring refused: no Secret Service. $without the variables HERMES_DELIVERY_TRACKER_TOKEN, HERMES_REQUEST_TRACKER_KEY set.",
            press("token" to "t", "requestKey" to "k"),
        )
        assertEquals(refused, press("clear:token" to "on"))
    }

    /** settings R5: each secret says where it comes from and is never shown, and the token what to create in the tracker; the form stores what is typed, without the white space around it, deletes what is ticked and leaves the rest; what the keyring refuses is said. */
    @Test
    fun keepsTheSecrets() {
        pages(env = mapOf(REQUEST_KEY_VARIABLE to "from-the-environment")) { client ->
            val html = client.get("/settings").bodyAsText()
            assertParts(
                html, "Token of the delivery tracker<br><span class=\"qualifier\">not defined</span></span> <input type=\"password\" name=\"token\" autocomplete=\"new-password\" aria-describedby=\"token-scope\">",
                "<p class=\"note\" id=\"token-scope\">The token is a personal access token: one of GitLab with the scope &quot;api&quot;, or a fine-grained one of GitHub with the permission &quot;Issues&quot; on the repository, to read, or to read and write if HERMES is to write there.</p>",
                "Key of the request tracker<br><span class=\"qualifier\">given by the variable HERMES_REQUEST_TRACKER_KEY</span></span> <input type=\"password\" name=\"requestKey\" autocomplete=\"new-password\">",
                "<input type=\"checkbox\" name=\"clear:token\"> Clear",
            )
            assertFalse("from-the-environment" in html)
        }
        pages { client ->
            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/secrets", listOf("token" to " glpat-secret-1\r\n", "requestKey" to "")).status)
            assertEquals(mapOf("example/delivery-tracker" to "glpat-secret-1"), keyring.secrets)
            val html = client.get("/settings").bodyAsText()
            assertParts(html, "<p role=\"status\">Settings saved, and in use. Secrets: 1 stored, 0 cleared.</p>", "Token of the delivery tracker<br><span class=\"qualifier\">defined in the keyring</span>", "Key of the request tracker<br><span class=\"qualifier\">not defined</span>")
            assertFalse("glpat" in html)

            client.form("/settings/secrets", listOf("token" to "", "requestKey" to "key-2"))
            assertEquals(mapOf("example/delivery-tracker" to "glpat-secret-1", "example/request-tracker" to "key-2"), keyring.secrets)
            client.form("/settings/secrets", listOf("token" to "ignored", "clear:token" to "on"))
            assertEquals(mapOf("example/request-tracker" to "key-2"), keyring.secrets)
            assertEquals("Settings saved, and in use. Secrets: 0 stored, 1 cleared.", client.notice())
            client.form("/settings/secrets", listOf("token" to "", "requestKey" to " \n"))
            assertEquals("Nothing was changed.", client.notice())
            assertEquals(HttpStatusCode.Forbidden, client.form("/settings/secrets", listOf("token" to "x"), origin = "https://evil.example").status)

            keyring.failure = "no Secret Service"
            client.form("/settings/secrets", listOf("token" to "glpat-secret-3"))
            val refused = client.get("/settings").bodyAsText()
            assertParts(refused, "${FAILED_NOTICE}1 secret was not changed, the keyring refused: no Secret Service. To do without the keyring, quit HERMES and start it with the variable HERMES_DELIVERY_TRACKER_TOKEN set.</p>", "Token of the delivery tracker<br><span class=\"qualifier\">not defined - the keyring answered: no Secret Service</span>")
            assertFalse("glpat" in refused)
        }
    }

    /** settings R4, R9: a secret stored or cleared serves at once, for as long as the file names the tracker that runs; one typed for another tracker, or with a profile that is refused, waits, until a save that names the one that runs; one that a variable gives stays. */
    @Test
    fun usesASecretAtOnce() {
        val live = mapOf("token" to LiveSecret(), REQUEST_KEY to LiveSecret("key-1"))
        fun given() = live.values.map { secret -> runCatching { secret.give() }.getOrElse { it.message } }
        val waiting = "the token is stored, restart HERMES to use it"
        val address = example.deliveryTracker.apiUrl
        pages(live = live) { client ->
            suspend fun press(vararg changes: Pair<String, String?>) = client.form("/settings/profile", edited(stored(), *changes)).status
            // Both go with the address they were typed for, which the file does not name yet, or which was refused.
            press("v:deliveryTracker.apiUrl" to "https://other.example.org/api/v4", "v:requestTracker.apiUrl" to "https://other.example.org", "token" to "token-2", "requestKey" to "key-2")
            assertEquals(listOf<String?>(waiting, "key-1"), given())
            assertEquals("Settings saved: restart HERMES to apply them. Secrets: 2 stored, 0 cleared.", client.notice())
            assertEquals(HttpStatusCode.BadRequest, press("v:deliveryTracker.apiUrl" to "other.example.org", "token" to "token-3"))
            assertEquals(listOf<String?>(waiting, "key-1"), given())
            // The file names the trackers that run again: what waits is for them, although this form holds no secret.
            // The key that waits was given for the other address (R17): the one that runs stays.
            press("v:deliveryTracker.apiUrl" to address, "v:requestTracker.apiUrl" to example.requestTracker!!.apiUrl)
            assertEquals(listOf<String?>("token-3", "key-1"), given())
            assertEquals("Settings saved, and in use.", client.notice())
            // Another key of the profile keeps nothing back.
            press("v:language" to "fr", "token" to "token-4", "clear:requestKey" to "on")
            assertEquals(listOf<String?>("token-4", ""), given())
            assertEquals("Settings saved: restart HERMES to apply them. Secrets: 1 stored, 1 cleared.", client.notice())
            keyring.failure = "no Secret Service"
            press("token" to "token-5")
            assertEquals(listOf<String?>("token-4", ""), given())
            keyring.failure = null
        }
        // The next start would take the one of the variable too.
        pages(env = mapOf(TOKEN_VARIABLE to "token-4"), live = live) { client ->
            client.form("/settings/secrets", listOf("token" to "token-6"))
            client.form("/settings/secrets", listOf("clear:token" to "on"))
            assertEquals(listOf<String?>("token-4", ""), given())
        }
        // Another address, project or provider, in the same save as the token: the tracker that runs never gets it.
        for (change in listOf("v:deliveryTracker.apiUrl" to "https://other.example.org/api/v4", "v:deliveryTracker.project" to "group/other", "v:deliveryTracker.provider" to "github")) {
            Files.writeString(file, text)
            val token = LiveSecret()
            pages(live = mapOf("token" to token)) { client ->
                assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", edited(stored(), change, "token" to "token-7")).status, "$change")
                assertEquals(true to "", token.waits to token.value, "$change")
            }
        }
    }

    /** The profile of a product of these trackers, by name and project, all of one address. */
    private fun several(vararg trackers: Pair<String, String>): String {
        val listed = trackers.joinToString { (name, project) -> """{"name": "$name", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "$project"}""" }
        return """{"name": "team", "product": {"trackers": [$listed]}}"""
    }

    /** The secrets that HERMES runs [product] with, by field. */
    private fun running(product: Product) = secretsOf(product).associate { it.field to LiveSecret("runs") }

    /** What the page asks of the tokens and what it says of each, and the form that a browser sends with these [typed]. */
    private suspend fun HttpClient.type(vararg typed: Pair<String, String>, page: String? = null): String? {
        val shown = page ?: get("/settings").bodyAsText()
        val hidden = Regex("<input type=\"hidden\" name=\"((?:for|v):[^\"]*)\" value=\"([^\"]*)\">").findAll(shown).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals(HttpStatusCode.SeeOther, form("/settings/secrets", hidden + typed).status)
        return notice()
    }

    /** settings R16: with several trackers, the page asks for the token of each under its name, with its project and its address, in the order of the profile; each goes to its own account and serves its own tracker at once. */
    @Test
    fun asksForTheTokenOfEachTracker() {
        Files.writeString(file, several("app" to "group/app", "lib" to "group/lib"))
        val product = parseProduct(Files.readString(file))
        val live = running(product)
        keyring.set("team/trackers/lib", "lib-1")
        pages(live = live, product = product) { client ->
            val html = client.get("/settings").bodyAsText()
            val fields = listOf("Token of app", "group/app (https://gitlab.example.org/api/v4) · not defined", "name=\"token:app\"", "Token of lib", "group/lib (https://gitlab.example.org/api/v4) · defined in the keyring", "name=\"token:lib\"")
            assertEquals(fields, fields.sortedBy { html.indexOf(it) })
            assertParts(html, *fields.toTypedArray(), "</label> <label><input type=\"checkbox\" name=\"clear:token:app\"")
            assertEquals("Settings saved, and in use. Secrets: 1 stored, 0 cleared.", client.type("token:app" to "app-2"))
            assertEquals(listOf("app-2", "runs"), live.values.map(LiveSecret::give))
            assertEquals(mapOf("team/trackers/lib" to "lib-1", "team/trackers/app" to "app-2"), keyring.secrets.toMap())
            client.type("clear:token:lib" to "on")
            assertEquals(listOf("app-2", ""), live.values.map(LiveSecret::give))
        }
    }

    /**
     * settings R16: whatever the file changes while HERMES runs with several trackers, a token typed serves at once the tracker of its name when this one is still at the same address, and no
     * other: not the one that had the name, nor the one at its former place in the list. One typed on a page shown before the change is not stored.
     */
    @Test
    fun sendsNoTokenToAnotherTracker() {
        val started = several("app" to "group/app", "lib" to "group/lib")
        val product = parseProduct(started)

        /** Runs with [started] while the file says [now], types the token of [field], and gives what each tracker that runs has, then what the keyring holds. */
        fun typed(now: String, field: String, from: Product = product, page: String? = null, notice: String = "Settings saved: restart HERMES to apply them. Secrets: 1 stored, 0 cleared."): Pair<List<String>, Map<String, String>> {
            Files.writeString(file, now)
            keyring.secrets.clear()
            val live = running(from)
            pages(live = live, product = from) { client -> assertEquals(notice, client.type(field to "new", page = page), now) }
            return live.values.map { it.value } to keyring.secrets.toMap()
        }
        val kept = listOf("runs", "runs")
        // Another order: each keeps its own.
        assertEquals(listOf("new", "runs") to mapOf("team/trackers/app" to "new"), typed(several("lib" to "group/lib", "app" to "group/app"), "token:app"))
        // A new address, two names exchanged, a new name: the trackers that run get nothing.
        assertEquals(kept to mapOf("team/trackers/app" to "new"), typed(several("app" to "group/other", "lib" to "group/lib"), "token:app"))
        assertEquals(kept to mapOf("team/trackers/app" to "new"), typed(several("app" to "group/lib", "lib" to "group/app"), "token:app"))
        assertEquals(kept to mapOf("team/trackers/desk" to "new"), typed(several("desk" to "group/app", "lib" to "group/lib"), "token:desk"))
        // From several trackers to one, and back: neither place is the other's.
        val one = """{"name": "team", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "group/app"}}"""
        assertEquals(kept to mapOf("team/delivery-tracker" to "new"), typed(one, "token"))
        assertEquals(listOf("runs") to mapOf("team/trackers/app" to "new"), typed(started, "token:app", from = parseProduct(one)))
        // A file that cannot be read says nothing of the tracker: the token waits for the next start.
        assertEquals(kept to mapOf("team/trackers/app" to "new"), typed("{", "token:app"))

        // The page was shown before the file gave app another address.
        Files.writeString(file, started)
        var page = ""
        pages(product = product) { client -> page = client.get("/settings").bodyAsText() }
        val refused = "The profile gives another address since this page was shown, so the token typed was not stored: app. Check the address, then give the token again."
        assertEquals(kept to emptyMap(), typed(several("app" to "group/lib", "lib" to "group/app"), "token:app", page = page, notice = "failed: $refused"))
    }
}
