package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.profile.PROFILE_RULES
import com.skohscripts.hermes.core.profile.RETIRED_KEYS
import com.skohscripts.hermes.core.profile.SteeringBlockSettings
import com.skohscripts.hermes.core.profile.ValueType
import com.skohscripts.hermes.core.profile.parseProfile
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

    private fun pages(file: Path? = this.file, env: Map<String, String> = emptyMap(), keyring: Keyring = this.keyring, check: suspend (HttpClient) -> Unit) = testApplication {
        application { settingsPage(example, file, folder, env, keyring.takeIf { file != null }, Notice()) }
        check(createClient { followRedirects = false })
    }

    private suspend fun HttpClient.form(path: String, fields: List<Pair<String, String>>, origin: String? = null): HttpResponse = post(path) {
        if (origin != null) header(HttpHeaders.Origin, origin)
        setBody(FormDataContent(Parameters.build { fields.forEach { (name, value) -> append(name, value) } }))
    }

    private suspend fun HttpClient.notice() = Regex("<p role=\"status\">([^<]*)</p>").find(get("/settings").bodyAsText())?.groupValues?.get(1)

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

    /** settings R2: the profile of a product has no form, and a form sent all the same changes nothing: it would drop the list of the trackers (product R1). */
    @Test
    fun leavesAProductToItsFile() {
        val product = """{"name": "team-1", "product": {"trackers": [{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "7"}]}}"""
        Files.writeString(file, product)
        pages { client ->
            val html = client.get("/settings").bodyAsText()
            assertParts(html, "This profile lists its trackers in its product key: change it in the file.", "Save the secrets")
            assertFalse("Save the profile" in html, html)
            assertEquals(HttpStatusCode.Conflict, client.form("/settings/profile", shown(Json.parseToJsonElement(text).jsonObject)).status)
            assertEquals(product, Files.readString(file))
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
            assertParts(page(), said, "fill in dependencies.requestAddress. WALL-E 1.0.0 still needs the key: ", "update WALL-E before you save.</p><form ")
            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", shown(stored())).status)
            assertEquals(Json.parseToJsonElement(text), stored())
            assertEquals(old, Files.readString(folder.resolve("profile.json.bak")))
            assertFalse("no longer used" in page())

            // A product, whose tracker holds the key in its context.
            val tracker = """{"name": "app", "provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "7", "context": {"dependencies": {$key}}}"""
            val shared = JsonObject(stored() - "deliveryTracker" - "requestTracker" + ("product" to Json.parseToJsonElement("""{"trackers": [$tracker]}""")))
            Files.writeString(file, "$shared")
            assertParts(page(), said, "</p><p>This profile lists its trackers in its product key: change it in the file.</p>")
        }
    }

    /** application-theme R28: "Save the profile" stands in a bar after the form of the profile, which it names, so that it stays in sight from the top of the page; the secrets keep their own button. */
    @Test
    fun keepsSaveInSight() = pages { client ->
        val html = client.get("/settings").bodyAsText().replace(Regex(">\\s+<"), "><")
        assertTrue("</form><p class=\"stay\"><button type=\"submit\" class=\"button-primary\" form=\"profile\">Save the profile</button></p>" in html, html)
        // One form bears that name, the one of the profile, and the bar is not inside it: a bar in a form shows only once the form is reached.
        assertEquals(1, Regex(" id=\"profile\"").findAll(html).count())
        val form = html.substringAfter("<form action=\"/settings/profile\" method=\"post\" id=\"profile\">").substringBefore("</form>")
        assertFalse("class=\"stay\"" in form || "<button" in form, form)
        assertTrue("<button type=\"submit\">Save the secrets</button>" in html.substringBefore(" id=\"profile\""), html)
    }

    /** settings R1, R2: the page says where the settings live, and shows the profile as one field per key, by sections, a list as one text per line, a box for an object the profile may leave out; a demo has no form. */
    @Test
    fun showsTheSettings() {
        pages { client ->
            val html = client.get("/settings").bodyAsText()
            assertParts(
                html, "<h1>Settings</h1>", "<p>A setting saved here applies at the next start of HERMES.</p>", "<p>The profile is the file $file; the data folder is $folder.</p>",
                "<form action=\"/settings/profile\" method=\"post\" id=\"profile\">", "<details class=\"fold\" open=\"open\">", "<summary>General</summary>", "<summary>deliveryTracker</summary>", "<summary>priorities</summary>",
                "<label for=\"v:name\"><code>name</code> <span class=\"qualifier\">(required)</span></label>",
                "<input type=\"text\" name=\"v:name\" value=\"example\" size=\"70\" id=\"v:name\" aria-describedby=\"help:name\">",
                "<select id=\"v:deliveryTracker.provider\" name=\"v:deliveryTracker.provider\" aria-describedby=\"help:deliveryTracker.provider\"><option value=\"gitlab\" selected=\"selected\">gitlab</option><option value=\"github\">github</option></select>",
                "<textarea rows=\"4\" cols=\"70\" id=\"v:priorities.stakeholders\" name=\"v:priorities.stakeholders\" aria-describedby=\"help:priorities.stakeholders\">amy=Amy Lind*2\nbo=Bo Chen\ncy=Cy Moreau</textarea>",
                "<input type=\"checkbox\" name=\"has:priorities.steeringBlock\" checked=\"checked\" aria-describedby=\"help:priorities.steeringBlock\"> <code>priorities.steeringBlock</code> present",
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

    /** settings R7: every key of the profile, and no other, has a sentence in both languages, which its field or its box names as its description; the words of the steering block say the text that applies when they are blank. */
    @Test
    fun saysWhatEachSettingIsFor() {
        assertEquals(PROFILE_RULES.map { "settings.help.${it.key}" }.toSet(), messageKeys().filter { it.startsWith("settings.help.") }.toSet())
        val words = Json { encodeDefaults = true }.encodeToJsonElement(SteeringBlockSettings.serializer(), SteeringBlockSettings()).jsonObject
        pages { client ->
            for ((language, address) in listOf(
                "en" to "Address of a work item, its number in place of {id}, for the links written in the descriptions. Blank: the number alone.",
                "fr" to "Adresse d’une fiche, son numéro à la place de {id}, pour les liens écrits dans les descriptions. Vide\u202F: le numéro seul.",
            )) {
                try {
                    useLanguage(language)
                    val html = client.get("/settings").bodyAsText()
                    assertParts(html, "<small id=\"help:dependencies.workItemAddress\">$address</small>")
                    for (rule in PROFILE_RULES) {
                        assertEquals(1, Regex(Regex.escape("<small id=\"help:${rule.key}\">")).findAll(html).count(), rule.key)
                        // An object that a profile must hold has neither field nor box.
                        val fields = if (rule.type == ValueType.OBJECT && rule.required) 0 else 1
                        assertEquals(fields, Regex(Regex.escape("aria-describedby=\"help:${rule.key}\"")).findAll(html).count(), rule.key)
                    }
                    for ((word, text) in words) assertTrue(text.jsonPrimitive.content in settingHelp("priorities.steeringBlock.$word"), "$language $word")
                } finally {
                    useLanguage("en")
                }
            }
        }
    }

    /** settings R2, R3, R4: the form sent back as shown gives the same profile; a change is checked as a profile at start, written in one move with the file before kept as ".bak", and said to apply at the next start; with a problem nothing is saved and each problem is under its field, its section opened. */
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
        assertParts(
            html, "value=\"Not A Name\"", "value=\"ftp://nowhere\"", "name=\"v:priorities.divergenceThreshold\" value=\"many\"",
            "<p role=\"alert\">name: expected lower-case letters, digits and hyphens only, as my-product</p>", "<p role=\"alert\">deliveryTracker.apiUrl: expected an address ", "<p role=\"alert\">priorities.divergenceThreshold: expected a whole number",
        )
        assertEquals(3, Regex("<details class=\"fold\" open").findAll(html).count())
        assertEquals(kept, Files.readString(file))
        // A problem that the rule table cannot say comes alone, once the others are gone.
        val alone = client.form("/settings/profile", edited(stored(), "v:priorities.owner" to "zed"))
        assertParts(alone.bodyAsText(), "<p role=\"alert\">priorities.owner: no stakeholder has the ID zed</p>")
        assertEquals(kept, Files.readString(file))
        assertEquals(HttpStatusCode.Forbidden, client.form("/settings/profile", shown(stored()), origin = "https://evil.example").status)

        // A folder that cannot be written.
        folder.toFile().setWritable(false)
        try {
            val blocked = client.form("/settings/profile", shown(stored()))
            assertEquals(HttpStatusCode.BadRequest, blocked.status)
            assertParts(blocked.bodyAsText(), "The profile file $file cannot be written: ")
        } finally {
            folder.toFile().setWritable(true)
        }
        assertEquals(kept, Files.readString(file))
    }

    /** settings R2: a list that the profile must hold and that may be empty is saved empty when its field is blank, and no "(required)" stands beside it; a list that needs an item keeps both. */
    @Test
    fun savesAnEmptyList() = pages { client ->
        val lists = listOf("dependencies.nearFinalStates", "dependencies.workflowStates", "categorisation.criteria")
        assertEquals(lists, PROFILE_RULES.filter { it.type == ValueType.STRINGS && it.required && it.minItems == 0 }.map { it.key })
        val html = client.get("/settings").bodyAsText()
        for (key in lists) assertParts(html, "<label for=\"v:$key\"><code>$key</code></label>")
        assertParts(html, "<code>dependencies.headings</code> <span class=\"qualifier\">(required)</span>")
        assertEquals(HttpStatusCode.SeeOther, client.form("/settings/profile", edited(stored(), *lists.map { "v:$it" to " \n" }.toTypedArray())).status)
        val saved = parseProfile(Files.readString(file))
        assertEquals(List(3) { emptyList<String>() }, listOf(saved.dependencies!!.nearFinalStates, saved.dependencies!!.workflowStates, saved.categorisation!!.criteria))
        assertParts(client.form("/settings/profile", edited(stored(), "v:dependencies.headings" to "")).bodyAsText(), "<p role=\"alert\">dependencies.headings: required key missing</p>")
    }

    /** settings R3, R5: a profile saved under another name takes its secrets with it, and a secret typed afterwards is filed under that name; an account that holds a secret keeps it. */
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
            val kept = mapOf("example/delivery-tracker" to "first", "my-product/delivery-tracker" to "first")
            assertEquals(kept, keyring.secrets)
            assertParts(client.get("/settings").bodyAsText(), "Token of the delivery tracker<br><span class=\"qualifier\">defined in the keyring</span>")

            client.form("/settings/secrets", listOf("token" to "second"))
            assertEquals(kept + ("my-product/delivery-tracker" to "second"), keyring.secrets)
            keyring.secrets["other/delivery-tracker"] = "of another installation"
            rename("other")
            assertEquals("of another installation", keyring.secrets["other/delivery-tracker"])
        }
    }

    /** settings R5: each secret says where it comes from and is never shown; the form stores what is typed, without the white space around it, deletes what is ticked and leaves the rest; what the keyring refuses is said. */
    @Test
    fun keepsTheSecrets() {
        pages(env = mapOf(REQUEST_KEY_VARIABLE to "from-the-environment")) { client ->
            val html = client.get("/settings").bodyAsText()
            assertParts(
                html, "<form action=\"/settings/secrets\" method=\"post\">", "Token of the delivery tracker<br><span class=\"qualifier\">not defined</span></span> <input type=\"password\" name=\"token\" autocomplete=\"off\">",
                "Key of the request tracker<br><span class=\"qualifier\">given by the variable HERMES_REQUEST_TRACKER_KEY</span></span> <input type=\"password\" name=\"requestKey\" autocomplete=\"off\">",
                "<input type=\"checkbox\" name=\"clear:token\"> Clear",
            )
            assertFalse("from-the-environment" in html)
        }
        pages { client ->
            assertEquals(HttpStatusCode.SeeOther, client.form("/settings/secrets", listOf("token" to " glpat-secret-1\r\n", "requestKey" to "")).status)
            assertEquals(mapOf("example/delivery-tracker" to "glpat-secret-1"), keyring.secrets)
            val html = client.get("/settings").bodyAsText()
            assertParts(html, "<p role=\"status\">Secrets: 1 stored, 0 cleared: restart HERMES to apply.</p>", "Token of the delivery tracker<br><span class=\"qualifier\">defined in the keyring</span>", "Key of the request tracker<br><span class=\"qualifier\">not defined</span>")
            assertFalse("glpat" in html)

            client.form("/settings/secrets", listOf("token" to "", "requestKey" to "key-2"))
            assertEquals(mapOf("example/delivery-tracker" to "glpat-secret-1", "example/request-tracker" to "key-2"), keyring.secrets)
            client.form("/settings/secrets", listOf("token" to "ignored", "clear:token" to "on"))
            assertEquals(mapOf("example/request-tracker" to "key-2"), keyring.secrets)
            assertEquals("Secrets: 0 stored, 1 cleared: restart HERMES to apply.", client.notice())
            client.form("/settings/secrets", listOf("token" to "", "requestKey" to " \n"))
            assertEquals("No secret was typed or cleared: nothing was changed.", client.notice())
            assertEquals(HttpStatusCode.Forbidden, client.form("/settings/secrets", listOf("token" to "x"), origin = "https://evil.example").status)

            keyring.failure = "no Secret Service"
            client.form("/settings/secrets", listOf("token" to "glpat-secret-3"))
            val refused = client.get("/settings").bodyAsText()
            assertParts(refused, "${FAILED_NOTICE}The keyring refused: no Secret Service</p>", "Token of the delivery tracker<br><span class=\"qualifier\">not defined - the keyring answered: no Secret Service</span>")
            assertFalse("glpat" in refused)
        }
    }
}
