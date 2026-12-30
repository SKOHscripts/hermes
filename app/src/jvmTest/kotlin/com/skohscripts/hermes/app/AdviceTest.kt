package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerProxy
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.PROXY
import com.skohscripts.hermes.providers.github.GitHubTracker
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.server.testing.testApplication
import kotlinx.html.DIV
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import java.io.File
import java.nio.channels.UnresolvedAddressException
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val WEB = "https://gitlab.example.org"
private const val API_ADDRESS = "$WEB/api/v4"
private const val ON_THE_NETWORK = "https://skohscripts.github.io/hermes/about/use/#on-a-company-network"
private const val TOKEN_FIELD = "/settings#secrets"
private const val ADDRESS_FIELD = "/settings#v:deliveryTracker.apiUrl"
private const val PROJECT_FIELD = "/settings#v:deliveryTracker.project"

/** A line of the table of providers R46: what the page adds, in [english] and in [french], and where its [link] leads, for what the tracker at [address] answers. */
private class Line(
    val english: String,
    val french: String,
    val link: String?,
    val address: String = API_ADDRESS,
    val token: String = TEST_TOKEN,
    val proxy: TrackerProxy? = null,
    val answer: MockRequestHandler,
)

private fun status(code: Int, body: String = ""): MockRequestHandler = { respond(body, HttpStatusCode.fromValue(code)) }

private fun redirected(to: String): MockRequestHandler = { respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, to)) }

private fun failed(words: String): MockRequestHandler = { throw IllegalStateException(words) }

private val LINES = listOf(
    Line("HERMES has no token for the tracker. Give it one.", "HERMES n'a pas de jeton pour l'outil de suivi. Donnez-lui-en un.", TOKEN_FIELD, token = "", answer = status(200)),
    Line(
        "The tracker does not accept this token: it may have expired, or lost a character when it was copied. Give another one.",
        "L'outil de suivi n'accepte pas ce jeton : il a peut-être expiré, ou perdu un caractère à la copie. Donnez-en un autre.",
        TOKEN_FIELD, answer = status(401),
    ),
    Line(
        "The tracker does not accept this token: it may have expired, or lost a character when it was copied. Give another one.",
        "L'outil de suivi n'accepte pas ce jeton : il a peut-être expiré, ou perdu un caractère à la copie. Donnez-en un autre.",
        TOKEN_FIELD, token = "left\nright", answer = status(200),
    ),
    Line(
        "This computer does not know the authority that signed the certificate of gitlab.example.org. On the network of a company, give the file of that authority in the variable SSL_CERT_FILE, then quit HERMES and start it again.",
        "Cet ordinateur ne connaît pas l'autorité qui a signé le certificat de gitlab.example.org. Sur le réseau d'une entreprise, donnez le fichier de cette autorité dans la variable SSL_CERT_FILE, puis quittez HERMES et lancez-le de nouveau.",
        ON_THE_NETWORK, proxy = TrackerProxy("proxy.example.org:3128", "https_proxy"),
        answer = failed("PKIX path building failed: sun.security.provider.certpath.SunCertPathBuilderException: unable to find valid certification path to requested target"),
    ),
    Line(
        "gitlab.example.org shows a certificate that is out of date, or made for another name. Check the address, then the date of this computer.",
        "gitlab.example.org présente un certificat périmé, ou fait pour un autre nom. Vérifiez l'adresse, puis la date de cet ordinateur.",
        ADDRESS_FIELD, answer = failed("No server host: gitlab.example.org in the server certificate. Provided in certificate: other.example.org"),
    ),
    Line(
        "HERMES did not reach the tracker through the proxy proxy.example.org:3128. Check the variable https_proxy, then quit HERMES and start it again.",
        "HERMES n'a pas pu joindre l'outil de suivi par le proxy proxy.example.org:3128. Vérifiez la variable https_proxy, puis quittez HERMES et lancez-le de nouveau.",
        ON_THE_NETWORK, proxy = TrackerProxy("proxy.example.org:3128", "https_proxy"), answer = failed("Can not establish tunnel connection"),
    ),
    Line(
        "No machine named gitlab.example.org was found. Check that this computer is on the network, then that the name is right.",
        "Aucune machine du nom de gitlab.example.org n'a été trouvée. Vérifiez que cet ordinateur est connecté au réseau, puis que le nom est exact.",
        ADDRESS_FIELD, answer = { throw UnresolvedAddressException() },
    ),
    Line(
        "gitlab.example.org did not answer in time. Try again; if it lasts, check the network of this computer.",
        "gitlab.example.org n'a pas répondu à temps. Réessayez ; si cela dure, vérifiez le réseau de cet ordinateur.",
        null, answer = { throw HttpRequestTimeoutException(it.url.toString(), 20_000) },
    ),
    Line(
        "gitlab.example.org refused the connection, or cut it. Check the network of this computer, then the address.",
        "gitlab.example.org a refusé la connexion, ou l'a coupée. Vérifiez le réseau de cet ordinateur, puis l'adresse.",
        ADDRESS_FIELD, answer = failed("Connection refused (connect failed)"),
    ),
    Line("The tracker asks HERMES to wait. Try again later.", "L'outil de suivi demande à HERMES d'attendre. Réessayez plus tard.", null, answer = status(429)),
    Line("The tracker has a problem of its own. Try again later.", "L'outil de suivi a un problème de son côté. Réessayez plus tard.", null, WEB, answer = status(502, "<html>")),
    Line(
        "The address of the tracker is that of its web pages, not of its API. Write $API_ADDRESS in its place.",
        "L'adresse de l'outil de suivi est celle de ses pages web, pas de son API. Écrivez $API_ADDRESS à la place.",
        ADDRESS_FIELD, "$WEB/acme/intranet", answer = redirected("$WEB/users/sign_in"),
    ),
    Line(
        "The address of the tracker is that of its web pages, not of its API. Write https://api.github.com in its place.",
        "L'adresse de l'outil de suivi est celle de ses pages web, pas de son API. Écrivez https://api.github.com à la place.",
        ADDRESS_FIELD, "https://github.com", answer = status(404),
    ),
    Line(
        "The token may not read this project. Create one with the scope api in the tracker, then give it to HERMES.",
        "Le jeton n'a pas le droit de lire ce projet. Créez-en un avec la portée api dans l'outil de suivi, puis donnez-le à HERMES.",
        TOKEN_FIELD, answer = status(403),
    ),
    Line(
        "The token may not read this project. Create one that may read it in the tracker, then give it to HERMES.",
        "Le jeton n'a pas le droit de lire ce projet. Créez-en un qui l'a dans l'outil de suivi, puis donnez-le à HERMES.",
        TOKEN_FIELD, "https://api.github.com", answer = status(403),
    ),
    Line(
        "The tracker has no project acme/intranet, or hides it from this token. Write the project as in its web address, such as group/project, or give a token that sees it.",
        "L'outil de suivi n'a pas de projet acme/intranet, ou le cache à ce jeton. Écrivez le projet comme dans son adresse web, par exemple groupe/projet, ou donnez un jeton qui le voit.",
        PROJECT_FIELD, answer = status(404),
    ),
    Line(
        "The tracker sends HERMES elsewhere: its address or the project has changed. Check both.",
        "L'outil de suivi renvoie HERMES ailleurs : son adresse ou le projet a changé. Vérifiez les deux.",
        ADDRESS_FIELD, answer = redirected("$API_ADDRESS/projects/81"),
    ),
    Line(
        "A web page came in place of the answer of the tracker: this network probably asks to sign in. Open a browser, sign in, then try again.",
        "Une page web est arrivée à la place de la réponse de l'outil de suivi : ce réseau demande sans doute de s'identifier. Ouvrez un navigateur, identifiez-vous, puis réessayez.",
        null, answer = status(200, "<!DOCTYPE html><title>Sign in</title>"),
    ),
    Line(
        "HERMES does not understand what this address answers. Check that it is that of the API of the tracker.",
        "HERMES ne comprend pas ce que répond cette adresse. Vérifiez que c'est bien celle de l'API de l'outil de suivi.",
        ADDRESS_FIELD, answer = status(200, "{}"),
    ),
    Line(
        "HERMES does not understand what this address answers. Check that it is that of the API of the tracker.",
        "HERMES ne comprend pas ce que répond cette adresse. Vérifiez que c'est bien celle de l'API de l'outil de suivi.",
        ADDRESS_FIELD, answer = status(400),
    ),
)

class AdviceTest {
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val store = LocalStore.open(createTempDirectory("advice").resolve("local.db"))

    @AfterTest
    fun close() {
        useLanguage("en")
        store.close()
    }

    /** The tracker of [line], and the profile that leads to it. */
    private fun reached(line: Line, name: String? = null): Reached {
        val github = "github.com" in line.address
        val settings = DeliveryTrackerSettings(if (github) "github" else "gitlab", line.address, "acme/intranet", name = name.orEmpty())
        val client = HttpClient(MockEngine(line.answer)) { install("proxy") { line.proxy?.let { attributes.put(PROXY, it) } } }
        val tracker = if (github) GitHubTracker(line.address, settings.project, line.token, client, retries = 0) else GitLabTracker(line.address, settings.project, line.token, client, retries = 0)
        return Reached(example.copy(deliveryTracker = settings), tracker, DryRun(store, settings), name = name)
    }

    /** providers R46: after the message of a refresh that failed, the page says what happened and the one thing to do, by the first line that holds, in the language of the profile, with a link to the place that does it. */
    @Test
    fun saysWhatToDoForEachFailure() {
        for (line in LINES) for ((language, sentence) in listOf("en" to line.english, "fr" to frenchTypography(line.french))) {
            useLanguage(language)
            val of = reached(line)
            val notice = Notice()
            testApplication {
                application {
                    refreshRoute(listOf(of), store, notice, {})
                    toDoPage(of.profile, store, notice)
                }
                client.post("/refresh")
                val html = client.get("/to-do").bodyAsText()
                val (before, after) = if (language == "en") "The refresh failed: " to "The cache is as it was." else "Le rafraîchissement a échoué" to "Le cache est resté tel quel."
                val label = if (line.link == ON_THE_NETWORK) "Documentation" else if (language == "en") "Settings" else "Réglages"
                val link = line.link?.let { " <a href=\"$it\">$label</a>" }.orEmpty()
                val shown = Regex("<p role=\"alert\">.*?</p>", RegexOption.DOT_MATCHES_ALL).find(html)?.value.orEmpty()
                assertEquals("$sentence$link</p>", shown.substringAfter("$after<br>"), "$language: $shown")
                assertEquals(true, before in shown, shown)
                assertFalse("Exception" in html || "tunnel" in html || "JSON" in html, shown)
            }
        }
    }

    /** providers R46: in a product of several trackers the sentence names its tracker, and the link of a field leads to the page of this tracker; what no setting repairs has nothing after its message. */
    @Test
    fun namesTheTrackerAmongSeveral() {
        val lib = reached(Line("", "", null, answer = status(200)), "lib")
        for ((error, sentence, place) in listOf(
            Triple(TrackerError.NoToken(), "lib: HERMES has no token for the tracker. Give it one.", TOKEN_FIELD),
            Triple(TrackerError.TokenWaits(), "lib: The token of the delivery tracker is stored, and HERMES uses it once it restarts.", "/settings"),
            Triple(TrackerError.TokenElsewhere(), "lib: The token was given for another address, and HERMES sends it nowhere else. Check the address of the tracker, then give the token again.", TOKEN_FIELD),
            Triple(TrackerError.Unreachable("gitlab.example.org", NoAnswer.FAILED), "lib: gitlab.example.org refused the connection, or cut it. Check the network of this computer, then the address.", "/settings/trackers/lib#v:apiUrl"),
        )) assertEquals(sentence to place, lib.whatToDo(error)?.let { it.text to it.place })
        for (error in listOf(TrackerError.WorkItemNotFound(4), TrackerError.MilestoneNotFound(4), TrackerError.TooMany("10,000 work items"), TrackerError.ReadOnly("lib"), TrackerError.DryRun())) {
            assertEquals(null, lib.whatToDo(error)?.text, error.message)
        }
    }

    /** providers R46: a link to the page "Settings" is for who may open the place it leads to, and a page that does not say whom it is for has none; the sentence and the link to the user page are for everybody. */
    @Test
    fun linksForWhoMayOpenThePlace() {
        val advice = listOf(Advice("A.", TOKEN_FIELD, Permission.OWN_SETTINGS), Advice("B.", ADDRESS_FIELD, Permission.ADMIN_SETTINGS), Advice("C.", ON_THE_NETWORK), Advice("D."))
        fun shown(show: DIV.(Said) -> Unit) = createHTML(prettyPrint = false).div { show(Said("It failed.", failed = true, advice)) }.substringAfter("It failed.<br>")
        val token = "A. <a href=\"$TOKEN_FIELD\">Settings</a>"
        val rest = "C. <a href=\"$ON_THE_NETWORK\">Documentation</a><br>D.</p></div>"
        fun may(vararg rights: Permission) = Viewer("Somebody", rights.toSet(), open = false)
        assertEquals("$token<br>B. <a href=\"$ADDRESS_FIELD\">Settings</a><br>$rest", shown { lastNotice(it, may(Permission.OWN_SETTINGS, Permission.ADMIN_SETTINGS)) })
        assertEquals("$token<br>B.<br>$rest", shown { lastNotice(it, may(Permission.OWN_SETTINGS)) })
        assertEquals("A.<br>B.<br>$rest", shown { lastNotice(it, may()) })
        assertEquals("A.<br>B.<br>$rest", shown { lastNotice(it) })
        // The site makes the end of the link from the title of the section.
        val sections = File("../docs/about/use.md").readLines().filter { it.startsWith("## ") }.map { it.drop(3).lowercase().replace(' ', '-') }
        assertTrue(ON_THE_NETWORK.substringAfter('#') in sections, "$sections")
    }
}
