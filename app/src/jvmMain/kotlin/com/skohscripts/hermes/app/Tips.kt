package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.HermesBuild
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.isFinishedStatus
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.learning.WORTH_RELEASES
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.WorkQueueSettings
import com.skohscripts.hermes.core.queues.initiativePlan
import com.skohscripts.hermes.core.queues.planItems
import com.skohscripts.hermes.core.queues.queueRules
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.html.a
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.hiddenInput
import kotlinx.html.p
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.lang.module.ModuleDescriptor.Version
import java.time.LocalDate

/** The address that takes the answers to the tips (feature-guide R17, R20). */
internal const val TIPS = "/features/tips"

/** The tip that says what a version brought (feature-guide R19). */
private const val NEW = "new"

/** The tip that says what HERMES would know of the requests if it read their tracker whole (product R77). */
private const val FOLLOWED = "followed-requests"

/** What a tip that was answered for good keeps in the place of its day. */
private const val ENDED = "over"

/** The days between an answer and the next tip (feature-guide R18). */
private const val DAYS_BETWEEN = 7L

/** The days after which a tip put off may come back (feature-guide R17). */
private const val DAYS_LATER = 28L

/** The features that "New in HERMES" names (feature-guide R19). */
private const val NAMED = 3

/** The bounds of the signs (feature-guide, "The tips"). */
private const val HELD_RUNS = 3
private const val RELEASE_ITEMS = 3
private const val RELEASE_DAYS = 14L
private const val UNRATED_REQUESTS = 5
private const val OPEN_THEMES = 2
private const val LINES_LEFT_OUT = 20

/** A tip as the home page shows it (feature-guide R16): its [title], what it [says] and the [place] that "Show me" opens. */
internal class Tip(val id: String, val title: String, val says: String, val place: String, val release: Pair<String, String>? = null)

/**
 * The tips (feature-guide R16 to R21): which one shows to a role, as the installation stands [here] for a call, and what
 * each role answered, kept in [store]. A sign is read tracker by tracker, but that of the workbook, which is about the [links] of the
 * tracker of [profile] (product R49). [version] is the one that runs and [features] the catalogue.
 */
internal class Tips(
    private val store: LocalStore,
    private val profile: Profile,
    private val trackers: List<Reached>,
    private val links: LinkStore,
    private val here: suspend (ApplicationCall) -> Here,
    private val today: () -> LocalDate = LocalDate::now,
    private val version: String = HermesBuild.VERSION,
    private val features: List<Feature> = FEATURES,
) {
    /** The tracker of the page "Links" (product R49), which the tip of the workbook is about. */
    private val delivery = profile.deliveryTracker

    /** What a sign counted in the work items, with what it was counted for: reading 10,000 of them at each opening costs too much. */
    // shortcut: a work item changed by a form counts at the next refresh or the next day; key on a revision of the cache if that misleads.
    private class Kept<T> {
        @Volatile
        private var kept: Pair<List<Any?>, T>? = null

        fun of(key: List<Any?>, count: () -> T): T = kept.let { if (it != null && it.first == key) it.second else count().also { counted -> kept = key to counted } }
    }

    private val finished = Kept<Pair<Reached, Pair<String, Int>>?>()
    private val leftOut = Kept<Pair<Reached, Int>?>()

    private fun counted(of: DeliveryTrackerSettings): List<WorkItem> = store.workItems(of.apiUrl, of.project).let { all -> trackers.firstOrNull { it.profile.deliveryTracker == of }?.counted?.invoke(all) ?: all }

    private fun refreshedAt(of: DeliveryTrackerSettings) = store.refreshedAt(of.apiUrl, of.project)

    /** Whether the tips are on for [viewer] (feature-guide R20). */
    suspend fun on(viewer: Viewer?): Boolean = withContext(Dispatchers.IO) { on(store.guide(viewer?.role)) }

    private fun on(answers: JsonObject) = answers.text("tips") != "false"

    /**
     * The tip that the page of [call] shows, the first of the list that can (feature-guide R16): none to a shared view (R21),
     * while the tips are off (R20), nor within 7 days of the last answer (R18). The page says when no card may show (R15).
     */
    suspend fun card(call: ApplicationCall): Tip? {
        val viewer = call.viewer
        if (viewer?.shared == true) return null
        val here = here(call)
        return withContext(Dispatchers.IO) {
            val answers = store.guide(viewer?.role)
            val answered = date(answers.text("day"))
            if (!on(answers) || (answered != null && today() < answered.plusDays(DAYS_BETWEEN))) return@withContext null
            val kept = answers["answers"] as? JsonObject
            // Read once, by the first sign that needs them.
            val items = lazy { counted(delivery) }
            // Read in turn: a sign costs nothing while a tip before it shows.
            sequenceOf(NEW to { news(answers, here, viewer) }, "dry-run" to ::dryRun, "release-note" to { releaseNote(items) }, "workbook" to ::workbook, "initiatives" to { initiatives(items) }, "learning" to ::learning, FOLLOWED to ::followed)
                .filterNot { (id) -> kept?.text(id)?.let { it == ENDED || date(it)?.let { day -> today() < day } == true } == true }
                // A feature that is not available has no tip.
                .filter { (id) -> id == NEW || features.find { it.id == id }?.let { here.refuses(it, viewer) == null } == true }
                // A sign that cannot be read gives no tip, and never breaks the page.
                .firstNotNullOfOrNull { (_, sign) -> runCatching(sign).getOrNull() }
        }
    }

    private fun feature(id: String) = features.single { it.id == id }

    /** The tip [id], whose place is that of the tracker [of] when its page has one for each (product R51). */
    private fun tip(id: String, says: String, of: String? = null) = Tip(id, feature(id).name, says, listOfNotNull(feature(id).place!!, of).joinToString("-"))

    /** What the versions after the one that the role has seen brought, and that it may use (feature-guide R19). */
    private fun news(answers: JsonObject, here: Here, viewer: Viewer?): Tip? {
        val seen = version(answers.text("seen")) ?: return null
        val brought = features.filter { feature -> version(feature.since)?.let { it > seen } == true && here.refuses(feature, viewer) == null }
        if (brought.isEmpty()) return null
        val versions = brought.mapNotNull { it.since }.sortedBy { Version.parse(it) }
        val names = brought.take(NAMED).joinToString(", ") { it.name }
        val says = if (brought.size > NAMED) message("tip.new.more", names, brought.size - NAMED) else names
        return Tip(NEW, message("tip.new.name", versions.last()), says, "$FEATURES_PAGE?since=${versions.first()}")
    }

    private fun dryRun(): Tip? = trackers.firstNotNullOfOrNull { one ->
        val mode = one.dryRun
        if (mode.forced || mode.chosen || !mode.on) return@firstNotNullOfOrNull null
        val settings = one.profile.deliveryTracker
        val held = heldRuns(store.history(settings.apiUrl, settings.project, HISTORY_SHOWN))
        if (held < HELD_RUNS) return@firstNotNullOfOrNull null
        tip("dry-run", listOfNotNull(one.name, message("tip.dry-run", held)).joinToString(": "), one.name)
    }

    /** The synchronisations, the newest first, that each held writes back, in a row, as the note of their run says (dry-run R7). */
    private fun heldRuns(newestFirst: List<HistoryEntry>): Int = newestFirst.filter { it.source == "sync" }.groupBy { it.run }.values
        .takeWhile { run -> run.any { entry -> entry.text.filter(Char::isDigit).toIntOrNull()?.let { entry.text == message("held.note", it) } == true } }
        .size

    private fun releaseNote(items: Lazy<List<WorkItem>>): Tip? {
        val covered = trackers.filter { Part.RELEASES in it.profile.deliveryTracker.parts }
        if (covered.any { store.releaseNotes(it.profile.deliveryTracker.apiUrl, it.profile.deliveryTracker.project).isNotEmpty() }) return null
        // Kept once for them all: the first tracker where the sign holds, with its release.
        val (one, release) = finished.of(covered.map { refreshedAt(it.profile.deliveryTracker) } + today()) {
            covered.firstNotNullOfOrNull { one -> lastRelease(one.profile.deliveryTracker, items)?.let { one to it } }
        } ?: return null
        val tip = tip("release-note", one.said(message("tip.release-note", HERE, release.second)))
        return Tip(tip.id, tip.title, tip.says, tip.place, release.first to releaseAddress(release.first, one.name))
    }

    /** The release that the tracker [of] finished last among those of the last 14 days, and how many work items it delivered; [items] are those of the first. */
    private fun lastRelease(of: DeliveryTrackerSettings, items: Lazy<List<WorkItem>>): Pair<String, Int>? {
        val closed = store.milestones(of.apiUrl, of.project).filterNot { it.open }.map { it.title }.toSet()
        if (closed.isEmpty()) return null
        val since = today().minusDays(RELEASE_DAYS)
        return (if (of == delivery) items.value else counted(of))
            .filter { it.state == WorkItemState.CLOSED && !it.notDelivered && it.milestone in closed }
            .groupBy { it.milestone!! }
            .mapNotNull { (title, of) -> of.lastClosed()?.takeIf { of.size >= RELEASE_ITEMS && it >= since }?.let { Triple(title, of.size, it) } }
            .maxByOrNull { it.third }
            ?.let { it.first to it.second }
    }

    private fun List<WorkItem>.lastClosed(): LocalDate? = mapNotNull { date(it.closedAt?.take(10)) }.maxOrNull()

    private fun workbook(): Tip? {
        if (store.setting(delivery.apiUrl, delivery.project, IMPORTED_AT) != null) return null
        val others = profile.stakeholders.filterNot { it.owner }
        if (others.isEmpty()) return null
        val finished = profile.requestTracker?.steeringSection?.finishedStatuses.orEmpty()
        val waiting = links.all().count { link -> link.workItems.isNotEmpty() && link.closedAt == null && !isFinishedStatus(link.status, finished) && others.none { link.reviews[it.id]?.priority != null } }
        return if (waiting < UNRATED_REQUESTS) null else tip("workbook", message("tip.workbook", waiting))
    }

    private fun initiatives(items: Lazy<List<WorkItem>>): Tip? {
        // An initiative gathers themes, which a profile without the object does not name.
        val covered = trackers.filter { Part.QUEUES in it.profile.deliveryTracker.parts && it.profile.dependencies != null }
            .map { one -> one to one.profile.deliveryTracker.let { ToDoSettings(store, it.apiUrl, it.project) } }
        if (covered.any { (_, settings) -> settings.initiatives.isNotEmpty() }) return null
        // Kept once for them all: the first tracker where the sign holds, with its lines.
        val key = covered.flatMap { (one, settings) -> listOf(refreshedAt(one.profile.deliveryTracker), settings.queueLimit, settings.otherWeight) } + today()
        val (one, cut) = leftOut.of(key) {
            covered.firstNotNullOfOrNull { (one, settings) -> linesLeftOut(one.profile, items, settings).takeIf { it >= LINES_LEFT_OUT }?.let { one to it } }
        } ?: return null
        return tip("initiatives", one.said(message("tip.initiatives", cut)))
    }

    /** Learning is off while the past of a project could teach what its next releases will gain (machine-learning R1, R27). */
    private fun learning(): Tip? {
        if (trackers.any { it.record?.learns == true }) return null
        return trackers.firstNotNullOfOrNull { one ->
            val known = one.record?.past?.past?.releases.orEmpty().count { it.project == one.record?.project }
            val settings = one.profile.deliveryTracker
            if (known < WORTH_RELEASES || store.milestones(settings.apiUrl, settings.project).none { it.open }) null else tip("learning", one.said(message("tip.learning", known)))
        }
    }

    /** The requests that are linked, while HERMES reads them one at a time and nothing else of their tracker (product R77). */
    private fun followed(): Tip? {
        if (profile.requestTracker == null || trackers.any { it.profile.deliveryTracker.followed }) return null
        return links.all().size.takeIf { it > 0 }?.let { tip(FOLLOWED, message("tip.followed-requests", it)) }
    }

    /** The lines that the queues of "To do" leave out for the tracker of this [profile]; none while fewer than two themes have open work items. */
    private fun linesLeftOut(profile: Profile, items: Lazy<List<WorkItem>>, settings: ToDoSettings): Int {
        val of = profile.deliveryTracker
        val dependencies = profile.dependencies ?: return 0
        val queues = profile.workQueues ?: WorkQueueSettings()
        val cached = if (of == delivery) items.value else counted(of)
        val planned = planItems(cached, dependencies, queues, of.workItemLink, requestLink = profile.requestLink)
        val open = cached.filter { it.state == WorkItemState.OPEN }.map { it.number }.toSet()
        if (planned.filter { it.id in open }.flatMap { it.themes }.distinct().size < OPEN_THEMES) return 0
        val separator = dependencies.themes?.separator ?: ":"
        val plan = initiativePlan(planned, queueRules(dependencies, queues), emptyList(), "${today()}", separator, settings.otherWeight, settings.queueLimit, queues.dueSoonDays)
        return plan.queues.sumOf { it.cut.size }
    }

    /** Keeps what [call] answers about the tips (feature-guide R17, R20); the address that it opens then. */
    suspend fun answer(call: ApplicationCall, fields: Map<String, String?>, notice: Notice): String {
        val viewer = call.viewer
        val switch = fields["tips"]
        if (switch == "on" || switch == "off") {
            withContext(Dispatchers.IO) {
                val before = store.guide(viewer?.role)
                // Turned on again, the tips keep none of the answers given before (R20).
                val after = if (switch == "on") before - "tips" - "answers" else before + ("tips" to JsonPrimitive(false))
                store.saveGuide(viewer?.role, JsonObject(after))
            }
            return FEATURES_PAGE
        }
        val id = fields["tip"]
        val answer = fields["answer"]
        if (id !in listOf(NEW, "dry-run", "release-note", "workbook", "initiatives", "learning", FOLLOWED) || answer !in listOf("show", "later", "over")) return "/"
        val here = here(call)
        return withContext(Dispatchers.IO) {
            val before = store.guide(viewer?.role)
            // A card shows only once the tour is over: a page out of date must not bring its step back.
            if (before.text("step").let { it != null && it != "over" }) return@withContext "/"
            val place = when (id) {
                NEW -> news(before, here, viewer)?.place ?: return@withContext "/"
                "dry-run" -> dryRun()?.place
                else -> null
            } ?: feature(id!!).place!!
            val kept = (before["answers"] as? JsonObject).orEmpty()
            val after = before + ("day" to JsonPrimitive("${today()}")) + when {
                answer == "later" -> mapOf("answers" to JsonObject(kept + (id!! to JsonPrimitive("${today().plusDays(DAYS_LATER)}"))))
                // What is new is over for this version only: the next one that brings something is announced (R19).
                id == NEW -> mapOf("seen" to JsonPrimitive(maxOf(before.text("seen") ?: version, version, compareBy { Version.parse(it) })), "answers" to JsonObject(kept - NEW))
                else -> mapOf("answers" to JsonObject(kept + (id!! to JsonPrimitive(ENDED))))
            }
            store.saveGuide(viewer?.role, JsonObject(after))
            if (answer == "over") notice.set(message("tip.ended"))
            if (answer == "show") place else "/"
        }
    }

    private fun date(text: String?): LocalDate? = text?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}

/** `POST /features/tips` (feature-guide R17, R20). */
internal fun Application.tipsRoute(tips: Tips, notice: Notice) {
    routing {
        post(TIPS) {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.form()
            call.seeOther(tips.answer(call, listOf("tips", "tip", "answer").associateWith { form[it] }, notice))
        }
    }
}

/** The card of a tip (feature-guide R16), for the home page or the page that replaces it. */
internal fun FlowContent.tipCard(tip: Tip) = guideCard("tip", tip.title, { p { naming(tip.says) { tip.release?.let { (name, address) -> a(href = address) { +name } } } } }) {
    form(action = TIPS, method = FormMethod.post) {
        hiddenInput(name = "tip") { value = tip.id }
        p("actions") {
            for (answer in listOf("show", "later", "over")) {
                button(type = ButtonType.submit, name = "answer") {
                    value = answer
                    +message("tip.$answer")
                }
            }
        }
    }
}

/** The switch of the tips on the page "Features" (feature-guide R20). */
internal fun FlowContent.tipsSwitch(on: Boolean) = form(action = TIPS, method = FormMethod.post) {
    button(type = ButtonType.submit, name = "tips") {
        value = if (on) "off" else "on"
        +message(if (on) "features.tipsOff" else "features.tipsOn")
    }
}
