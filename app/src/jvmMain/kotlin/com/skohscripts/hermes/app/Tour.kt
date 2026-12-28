package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.SECTION
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate

/** The address that takes the answers to the guided tour (feature-guide R12, R14). */
internal const val TOUR = "/features/tour"

/** What a tour that is over keeps in the place of its step. */
private const val OVER = "over"

/** The setting of the application that keeps the answers of [role] to the guide (feature-guide R21), without a name while nobody signs in. */
internal fun guideOf(role: String?): String = "guide:${role.orEmpty()}"

/** What [role] answered to the guide, the tour and the tips (feature-guide R21); nothing when it cannot be read. */
internal fun LocalStore.guide(role: String?): JsonObject =
    setting("", "", guideOf(role))?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: JsonObject(emptyMap())

internal fun LocalStore.saveGuide(role: String?, answers: JsonObject) = saveSetting("", "", guideOf(role), "$answers")

internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** A step of the tour (feature-guide, "The steps of the tour"): the [page] where it shows, and the feature that it speaks of, which the last one has not. */
internal class Step(val page: String, private val feature: String? = null) {
    val id: String = headingAnchor(page)

    val name: String get() = message(PAGES.toMap()[page] ?: "features.heading")

    val text: String get() = message("tour.$id")

    fun available(here: Here, viewer: Viewer?): Boolean = feature == null || here.refuses(FEATURES.single { it.id == feature }, viewer) == null
}

internal val STEPS = listOf(
    Step("/work-items", "refresh"),
    Step("/to-do", "queues"),
    Step("/milestones", "release-dates"),
    Step("/links", "links"),
    Step("/sync", "dry-run"),
    Step("/report", "report"),
    Step(FEATURES_PAGE),
)

/** The steps of the tour of [viewer], as the installation stands [here] (feature-guide R11): none when there would be one alone (R10). */
internal fun stepsFor(here: Here, viewer: Viewer?): List<Step> = STEPS.filter { it.available(here, viewer) }.takeIf { it.size > 1 }.orEmpty()

/** A tour that is not over: its [steps], as the installation stands [here], and the one that it has [reached], `null` before the first answer. */
internal class Walk(val here: Here, val steps: List<Step>, val reached: Step?)

/**
 * The guided tour (feature-guide R10 to R15): what the pages show of it, as the installation stands [here] for a call, and the answers
 * of each role, kept in [store] (R21). [today] is the day of an answer.
 */
internal class Tour(private val store: LocalStore, private val here: suspend (ApplicationCall) -> Here, private val today: () -> LocalDate = LocalDate::now) {
    /** Where [viewer] stands after these [answers]; `null` when the tour is over, or has no two steps. */
    private fun walk(answers: JsonObject, here: Here, viewer: Viewer?): Walk? {
        val kept = answers.text("step")
        val steps = stepsFor(here, viewer)
        if (kept == OVER || steps.isEmpty()) return null
        // A step that is no longer available leaves its place to the next one.
        return Walk(here, steps, STEPS.dropWhile { it.id != kept }.firstOrNull { it in steps })
    }

    /** What the home page shows of the tour (feature-guide R10, R14): nothing to a shared view (R21), nor while the token is missing (R15). */
    suspend fun onHome(call: ApplicationCall, here: Here): Walk? {
        val viewer = call.viewer
        if (viewer?.shared == true || here.noToken) return null
        return walk(withContext(Dispatchers.IO) { store.guide(viewer?.role) }, here, viewer)
    }

    /** What the page that [call] asks for shows to [viewer] (feature-guide R12): the step of this page, on the day when the tour came to it (R14). */
    suspend fun onPage(call: ApplicationCall, viewer: Viewer): Walk? {
        val path = call.request.path()
        if (viewer.shared || call.request.httpMethod != HttpMethod.Get || STEPS.none { it.page == path }) return null
        val answers = withContext(Dispatchers.IO) { store.guide(viewer.role) }
        if (answers.text("day") != "${today()}") return null
        return walk(answers, here(call), viewer)?.takeIf { it.reached?.page == path }
    }

    /**
     * Keeps what [call] answers (feature-guide R12, R14): the step that it [asked] for, or the end. Gives the page of the step that the tour has
     * reached, or had reached before its end; `null` without one. A step that the tour does not have changes nothing.
     */
    suspend fun answer(call: ApplicationCall, asked: String?): String? {
        val viewer = call.viewer
        val here = here(call)
        return withContext(Dispatchers.IO) {
            val before = store.guide(viewer?.role)
            // The version of the first answer stays, with what this version does not know (R21).
            val after = JsonObject(mapOf("seen" to JsonPrimitive(HermesBuild.VERSION)) + before + mapOf("step" to JsonPrimitive(asked), "day" to JsonPrimitive("${today()}")))
            val page = walk(if (asked == OVER) before else after, here, viewer)?.reached?.page
            if (asked == OVER || page != null) store.saveGuide(viewer?.role, after)
            page
        }
    }
}

/** `POST /features/tour` (feature-guide R12, R14): keeps the answer, then opens the page of its step; the home page, when it ends the tour from there or has no step. */
internal fun Application.tourRoute(tour: Tour, notice: Notice) {
    routing {
        post(TOUR) {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val fields = call.form()
            val page = tour.answer(call, fields["step"])
            val over = fields["step"] == OVER
            if (over) notice.set(message("tour.over"))
            call.seeOther(page.takeUnless { over && fields["from"] == "/" } ?: "/")
        }
    }
}

/** A card of the guide, which its [title] names: what it [says], then the buttons of [moves], each with the step that it asks for; [from] is the page that sends them, when it is not that of a step. */
private fun FlowContent.tourCard(title: String, moves: List<Pair<String, String>>, from: String? = null, says: SECTION.() -> Unit) = guideCard("tour", title, says) {
    form(action = TOUR, method = FormMethod.post) {
        if (from != null) hiddenInput(name = "from") { value = from }
        p("actions") { for ((name, step) in moves) move(name, step) }
    }
}

/** A card of the guide, the tour or a tip: the region [id] that its [title] names, what it [says], then its [buttons]. */
internal fun FlowContent.guideCard(id: String, title: String, says: SECTION.() -> Unit, buttons: SECTION.() -> Unit) = section("card state") {
    attributes["aria-labelledby"] = id
    h2 {
        this.id = id
        +title
    }
    says()
    buttons()
}

private fun FlowOrPhrasingContent.move(name: String, step: String) = button(type = ButtonType.submit, name = "step") {
    value = step
    +name
}

/** The card of the home page (feature-guide R10, R14): the offer of the tour, or where it waits. */
internal fun FlowContent.tourOffer(walk: Walk) {
    val reached = walk.reached
    val (says, moves) = if (reached == null) {
        message("tour.offer", walk.steps.size) to listOf(message("tour.take") to walk.steps.first().id, message("tour.refuse") to OVER)
    } else {
        message("tour.waits", walk.steps.indexOf(reached) + 1, walk.steps.size) to listOf(message("tour.continue") to reached.id, message("tour.quit") to OVER)
    }
    tourCard(message("tour.heading"), moves, from = "/") { p { +says } }
}

/** The card of the step that the tour has reached, on its page (feature-guide R12), with what fills the pages of a project that was never read (R13). */
internal fun FlowContent.tourStep(walk: Walk, viewer: Viewer?) {
    val at = walk.steps.indexOf(walk.reached)
    val step = walk.steps[at]
    val previous = walk.steps.getOrNull(at - 1)?.let { message("tour.previous") to it.id }
    val next = walk.steps.getOrNull(at + 1)?.let { message("tour.next", it.name) to it.id } ?: (message("tour.finish") to OVER)
    tourCard(message("tour.step", at + 1, walk.steps.size), listOfNotNull(previous, next, message("tour.quit") to OVER)) {
        // While HERMES reads by itself (storage R29), the page "Work items" says it in its own words.
        val filling = walk.here.neverRead && viewer?.reading?.invoke(null) == true
        if (!filling) whatFillsThePages(walk.here, viewer) else if (step.page != "/work-items") p { +message("refresh.running") }
        p { +step.text }
    }
}

/** The button of the page "Features" that takes the tour from its [first] step (feature-guide R10). */
internal fun FlowContent.takeTheTour(first: Step) = form(action = TOUR, method = FormMethod.post) { move(message("tour.take"), first.id) }
