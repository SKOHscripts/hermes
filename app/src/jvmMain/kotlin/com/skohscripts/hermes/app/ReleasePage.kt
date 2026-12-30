package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.learning.ADDITIONS
import com.skohscripts.hermes.core.learning.Additions
import com.skohscripts.hermes.core.learning.Verdict
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.html.a
import kotlinx.html.p
import kotlinx.serialization.json.Json

/**
 * The page of one release (forecast R35), one for each tracker [covered] whose releases the application shows;
 * [trackers] are all those of the product, for what blocks across them (product R18).
 */
internal fun Application.releasePages(
    trackers: List<Reached>,
    covered: List<Reached>,
    store: LocalStore,
    notice: Notice,
    insights: Insights?,
    today: () -> String,
) {
    suspend fun respond(call: ApplicationCall, of: Reached?, title: String) {
        // Asked before the cache is read, as the page of work items does (storage R29).
        val asked = Asked(call.parameters["by"], call.parameters["due"], call.parameters.getAll("without").orEmpty())
        val reading = (of?.let(::listOf) ?: covered).any { call.viewer?.reading?.invoke(it) == true }
        val shown = of?.let { one ->
            val delivery = one.profile.deliveryTracker
            withContext(Dispatchers.IO) {
                val items = store.workItemsOf(one)
                val milestones = store.milestones(delivery.apiUrl, delivery.project)
                val durations = store.stateDurations(delivery.apiUrl, delivery.project)
                val snapshots = store.releaseSnapshots(delivery.apiUrl, delivery.project, title)
                val historyRead = store.historyReadAt(delivery.apiUrl, delivery.project) != null
                val links = store.linksOf(trackers, mapOf(one to items))[one]
                val refreshedAt = store.refreshTime(delivery)
                // The forecast is computed off the request thread (forecast § Non-functional requirements).
                withContext(Dispatchers.Default) {
                    versionDashboard(one.profile, title, items, milestones, LocalDate.parse(today()), durations, historyRead, snapshots, one.name, links, learned(one.record, call.viewer), asked)
                } to refreshedAt
            }
        }
        val dashboard = shown?.first
        dashboard?.added?.takeUnless { it.by.trial.verdict == Verdict.REFUSED }?.let { of?.record?.showed(ADDITIONS, mapOf(title to Json.encodeToString(Additions.serializer(), it.range))) }
        val block = dashboard?.let { insights.block(call, store) { insight -> insight.release?.let { (of?.name to title) in it.parts } ?: (insight.ofWorkItems && insight.items.any { it.ref.tracker == of?.name && it.item.milestone == title }) } }
        val beside = dashboard?.gate?.let { insights.tooMuch(call, store) { (of?.name to title) in it.parts } }
        // Of the record, which a shared view does not read; a release that is over moves no more (machine-learning R50).
        val drift = dashboard?.takeIf { call.viewer?.shared != true && it.row.remaining > 0 && it.row.milestone?.open != false }?.let { of?.record?.timeline?.drift(title, of.profile.holidays(it.releases.today)) }
        val said = notice.take()
        val address = releaseAddress(title, of?.name)
        val heading = message("dashboard.heading", title).let { of?.named(it) ?: it }
        call.respondHtml(if (dashboard == null) HttpStatusCode.NotFound else HttpStatusCode.OK) {
            pageHead(message("releasePage.title", title))
            page(address, call.viewer, WIDE) {
                pageTitle(heading, line = of?.let { one -> { projectLines(listOf(one), { it }) { refreshed(shown?.second) } } }) {
                    refreshButton(address, emptyList())
                    a(href = "/milestones", classes = LINK_BUTTON) { +message("releasePage.all") }
                    if (dashboard != null && of != null && Part.BACKLOG in of.profile.deliveryTracker.parts) {
                        val items = BacklogFilter(null, milestone = title, trackers = listOfNotNull(of.name))
                        a(href = address(items), classes = LINK_BUTTON) { +message("releasePage.items") }
                    }
                }
                lastNotice(said, call.viewer)
                if (dashboard == null) {
                    p { +message(if (reading && shown?.second == null) "refresh.first" else "releasePage.unknown") }
                    return@page
                }
                versionDashboard(address, dashboard, asked, block, beside, drift)
            }
        }
    }

    val product = trackers.any { it.name != null }
    routing {
        for (one in covered) get("${one.at("/milestones")}/{title}") { respond(call, one, call.parameters["title"].orEmpty()) }
        // In a product, an address without the name of a tracker says nothing of which release it is (product R4).
        if (product) get("/milestones/{title}") { respond(call, null, call.parameters["title"].orEmpty()) }
    }
}
