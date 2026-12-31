package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.DemoData
import com.skohscripts.hermes.conformance.FakeGitHub
import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.FakeGitLabServer
import com.skohscripts.hermes.conformance.FakeRedmineServer
import com.skohscripts.hermes.conformance.InMemoryRequestTracker
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.product.productOf
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Protection
import com.skohscripts.hermes.storage.ProtectionFile
import com.skohscripts.hermes.storage.StoreFiles
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.server.application.Application
import io.ktor.server.application.plugin
import io.ktor.server.routing.RoutingRoot
import io.ktor.server.routing.getAllRoutes
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.time.toJavaDuration

const val TEST_TOKEN = "glpat-RECOGNISABLE-test-token"

/** The clock of HERMES and of its store, which a test moves. */
internal class Time(@Volatile var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    operator fun plusAssign(duration: Duration) { now += duration.toJavaDuration() }
}

/** The synthetic tracker in memory behind Ktor's MockEngine, as a client for [GitLabTracker]. */
fun mockClient(fake: FakeGitLab) = HttpClient(
    MockEngine { request ->
        val query = request.url.parameters.names().associateWith { request.url.parameters[it]!! }
        val body = (request.body as? TextContent)?.text
        val answer = fake.handle(request.method.value, request.url.encodedPath, query, request.headers["PRIVATE-TOKEN"], body)
        val headers = HeadersBuilder().apply {
            answer.headers.forEach { (name, value) -> append(name, value) }
            append("Content-Type", "application/json")
        }.build()
        respond(answer.bytes ?: answer.body.encodeToByteArray(), HttpStatusCode.fromValue(answer.status), headers)
    },
)

/** The synthetic GitHub behind the same engine. */
fun mockClient(fake: FakeGitHub) = HttpClient(
    MockEngine { request ->
        val answer = fake.handle(request.method.value, request.url.encodedPath, request.headers["Authorization"], (request.body as? TextContent)?.text)
        respond(answer.body, HttpStatusCode.fromValue(answer.status))
    },
)

/** The dry run of a store where nobody chose yet, off: the pages write, as after a person turned it off (dry-run R2). */
/**
 * [env] once its data directory says "in clear", as its owner chose at a first start (encryption R9): a launch then
 * serves its pages at once, as it did before encryption existed (R15).
 */
internal fun inClear(env: Map<String, String>): Map<String, String> = env.also {
    val directory = dataDirectory(it)
    createDataDirectory(directory)
    ProtectionFile.write(directory, Protection.Clear)
}

/** A window that shows nothing (desktop R1), and notes what HERMES asks of it. */
internal class FakeWindow(private val opens: Boolean = true, override val dark: Boolean = false) : AppWindow {
    override val mark = "HERMES-window/test"
    val opened = mutableListOf<String>()
    val folders = mutableListOf<Path>()
    val saved = mutableMapOf<String, ByteArray>()
    val fronts = AtomicInteger()
    var elsewhere: (String) -> Unit = {}
    var close: () -> Unit = {}

    override fun open(address: String, folder: Path, elsewhere: (String) -> Unit, shown: () -> Unit, closed: () -> Unit): Boolean {
        opened += address
        folders.add(folder)
        this.elsewhere = elsewhere
        close = closed
        if (opens) shown()
        return opens
    }

    override fun front() {
        fronts.incrementAndGet()
    }

    override suspend fun save(name: String, write: suspend (OutputStream) -> Unit) {
        saved[name] = ByteArrayOutputStream().also { write(it) }.toByteArray()
    }
}

/** The addresses that a start serves, as its routes write them: "GET /work-items/{number}/edit". */
internal fun Launch.Running.addresses(): List<String> = server.application.plugin(RoutingRoot).getAllRoutes()
    .mapNotNull { Regex("(.*?)/?\\(method:(\\w+)\\)").matchEntire("$it".replace("/(static-content)", ""))?.destructured }
    .map { (path, method) -> "$method ${path.ifEmpty { "/" }}" }

/** A tracker that gives the [capabilities] (feature-guide R3). */
internal fun giving(capabilities: Set<Capability>): DeliveryTracker = object : DeliveryTracker by InMemoryTracker(emptyList()) {
    override val capabilities = capabilities
}

/** An installation where every feature is available, but for what a test takes away (feature-guide R3). */
internal fun installation(
    profile: Profile = parseProfile(File("../profiles/example.json").readText()),
    tracker: DeliveryTracker = giving(Capability.entries.toSet()),
    requests: RequestTracker? = InMemoryRequestTracker(emptyList()),
    demo: Boolean = false,
    menu: Boolean = true,
    noToken: Boolean = false,
    neverRead: Boolean = false,
    tokenWaits: Boolean = false,
    severalTrackers: Boolean = false,
    keyWaits: Boolean = false,
    opensDemo: Boolean = false,
) = Here(List(if (severalTrackers) 2 else 1) { TrackerHere(profile, tracker, noToken, tokenWaits, neverRead) }, requests, demo, menu, keyWaits, opensDemo)

/** The home page of that installation. */
internal fun Application.homePage(notice: Notice? = null, menu: MenuOffer? = null) = homePage({ installation() }, notice, menu)

/** What tells HERMES that there is a display (desktop R1). */
val DISPLAY = mapOf("DISPLAY" to ":0")

internal fun writing(profile: Profile, store: LocalStore) = DryRun(store, profile.deliveryTracker, byDefault = false)

/** The page of the work items of a [profile] alone, whose tracker HERMES may write to: it reads the cache of [store] only. */
internal fun Application.backlogPage(profile: Profile, store: LocalStore, notice: Notice, today: () -> LocalDate = LocalDate::now) =
    backlogPage(listOf(Reached(profile, InMemoryTracker(emptyList()), writing(profile, store))), store, notice, today = today)

/** The page "Categorise" of a [profile] alone, which writes to [tracker]. */
internal fun Application.categorisationPage(
    profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit, dryRun: DryRun, today: () -> String = { LocalDate.now().toString() },
) = categorisationPage(listOf(Reached(profile, tracker, dryRun)), store, notice, err, today = today)

/** The page "Milestones" of a [profile] alone, which writes to [tracker]. */
internal fun Application.milestonesPage(
    profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit, dryRun: DryRun, today: () -> String = { LocalDate.now().toString() },
) = milestonesPage(listOf(Reached(profile, tracker, dryRun)), store, notice, err, today = today)

/** The pages of the themes of a [profile] alone, which write to [tracker]. */
internal fun Application.themesPages(profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit, dryRun: DryRun) =
    themesPages(listOf(Reached(profile, tracker, dryRun)), store, notice, err)

/** The page "To do" of a [profile] alone. */
internal fun Application.toDoPage(profile: Profile, store: LocalStore, notice: Notice, today: () -> LocalDate = LocalDate::now) =
    toDoPage(listOf(Reached(profile, InMemoryTracker(emptyList()), writing(profile, store))), store, notice, today = today)

/** The pages of the release notes of a [profile] alone, drafted from what [tracker] reads. */
internal fun Application.releaseNotesPages(
    profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit, today: () -> String = { LocalDate.now().toString() },
) = releaseNotesPages(listOf(Reached(profile, tracker, writing(profile, store))), store, notice, err, today = today)

/** The weekly report of a [profile] alone. */
internal fun Application.reportPage(profile: Profile, store: LocalStore, today: () -> LocalDate = LocalDate::now) =
    reportPage(listOf(Reached(profile, InMemoryTracker(emptyList()), writing(profile, store))), store, today = today)

/** "Synchronise everything" of a [profile] alone, which writes to [tracker]. */
internal fun Application.syncPage(
    profile: Profile, store: LocalStore, notice: Notice, sync: LinkSync, tracker: DeliveryTracker, err: (String) -> Unit, dryRun: DryRun,
    patience: Duration = 1.seconds, ticks: TimeSource = TimeSource.Monotonic, now: () -> Instant = Instant::now,
) = syncPage(listOf(Reached(profile, tracker, dryRun)), store, notice, sync, err, patience, ticks, now)

/** The history of the project of a [profile] alone. */
internal fun Application.historyPage(profile: Profile, store: LocalStore) =
    historyPage(listOf(Reached(profile, InMemoryTracker(emptyList()), writing(profile, store))), store)

/** The refresh of a [profile] alone, read from [tracker]. */
internal fun Application.refreshRoute(profile: Profile, tracker: DeliveryTracker, store: LocalStore, notice: Notice, err: (String) -> Unit) =
    refreshRoute(listOf(Reached(profile, tracker, DryRun(store, profile.deliveryTracker))), store, notice, err)

private fun String.unescaped() = replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")

/** The scope of a label tag (application-theme R21), which a reader sees joined to its value. */
private val SCOPE = Regex("<span class=\"scope\">([^<]*)</span>")

/** The start of the notice of an action that failed (application-theme R27): an alert, with its chip. */
const val FAILED_NOTICE = "<p role=\"alert\"><span class=\"chip chip-error\">failed</span> "

/** The notice of a page: its sentence, after "failed: " when it is the alert of an action that failed (application-theme R27); what to do about it, on the next lines, is left out. */
fun noticeOf(html: String): String? =
    Regex("<p role=\"status\">([^<]*)</p>").find(html)?.groupValues?.get(1)
        ?: Regex("$FAILED_NOTICE([^<]*)<").find(html)?.let { "failed: ${it.groupValues[1]}" }

/** What a reader sees of a page: without its script and its tags, its spaces collapsed. */
/** A page without the links to the pages of its releases (forecast R36), whose words stay: [visible] would set them apart. */
fun unlinked(html: String): String = html.replace(Regex("<a href=\"/milestones/[^\"]*\"[^>]*>([^<]*)</a>"), "$1")

fun visible(html: String): String =
    html.replace(Regex("<script>.*?</script>", RegexOption.DOT_MATCHES_ALL), "").replace(SCOPE, "$1").replace(Regex("<[^>]+>"), " ").unescaped().replace(Regex("\\s+"), " ").trim()

/** The lines of the folded values of a row (application-theme R16), which a card at its full width does not draw. */
val FOLDED = Regex("<div class=\"folded\">.*?</div>", RegexOption.DOT_MATCHES_ALL)

/** The rows of every table of a page, each as the visible text of its cells, as a card at its full width shows them. */
fun rows(html: String): List<List<String>> = Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAll(html.replace(FOLDED, "")).map { row ->
    Regex("<t[dh][^>]*>(.*?)</t[dh]>", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).map { visible(it.groupValues[1]) }.toList()
}.toList()

/** The small invented project of the tests and of WALL-E, with its fixed dates (demo R3), for the tests that start a demo for something else than what it shows. */
internal suspend fun smallProject(): Invented {
    val gitLab = DemoData.fake()
    val tracker = FakeGitLabServer.start(gitLab)
    val requests = FakeRedmineServer.start(DemoData.fakeRequests())
    val example = parseProfile(File("../profiles/example.json").readText())
    val profile = example.copy(
        deliveryTracker = example.deliveryTracker.copy(apiUrl = tracker.apiUrl),
        // The example profile leaves the section of the requests off, as its readers copy it (links R28).
        requestTracker = example.requestTracker?.copy(
            apiUrl = requests.apiUrl,
            steeringSection = SteeringSectionSettings(MarkerSettings("<!-- STEERING-REQUEST:START -->", "<!-- STEERING-REQUEST:END -->"), listOf("Resolved", "Rejected", "Closed")),
        ),
    )
    return Invented(
        productOf(profile), listOf(DemoData.TOKEN), DemoData.REQUEST_KEY, gitLab,
        listOf(
            "Demo tracker at ${tracker.apiUrl}, project ${DemoData.PROJECT}, token ${DemoData.TOKEN}.",
            "Demo request tracker at ${requests.apiUrl}, requests ${DemoData.requests.first().first.id} to ${DemoData.requests.last().first.id}, key ${DemoData.REQUEST_KEY}.",
        ),
        stop = {
            tracker.stop()
            requests.stop()
        },
        remember = { folder -> LocalStore.open(folder.resolve(StoreFiles.CACHE)).use { LinkStore(it, profile.deliveryTracker).change { DemoData.links } } },
    )
}
