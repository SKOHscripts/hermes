package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.history.historyRuns
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.html.ThScope
import kotlinx.html.body
import kotlinx.html.caption
import kotlinx.html.details
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import java.time.Instant

/** How many entries the history page shows (history R5). */
internal const val HISTORY_SHOWN = 2000L

/** The journal of the synchronisations of the project of [profile] (history R1), kept in [store]. */
internal class Journal(private val store: LocalStore, profile: Profile, private val now: () -> Instant = Instant::now) {
    private val delivery = profile.deliveryTracker

    /** The entries of one run, which began at [start], collected until it ends. */
    inner class Run(private val source: String, val start: String = now().toString()) {
        private val entries = mutableListOf<HistoryEntry>()

        fun ok(text: String, item: Long? = null, request: Long? = null) = add(Outcome.OK, text, item, request)

        fun info(text: String, request: Long? = null) = add(Outcome.INFO, text, null, request)

        fun error(text: String, item: Long? = null) = add(Outcome.ERROR, text, item, null)

        private fun add(outcome: Outcome, text: String, item: Long?, request: Long?) {
            entries += HistoryEntry(start, now().toString(), source, outcome, text, item, request)
        }

        fun save() = store.addHistory(delivery.apiUrl, delivery.project, entries)
    }

    /** Runs [block] as one run of [source], and saves its entries when it ends, failed or not (history R1). */
    suspend fun <T> record(source: String, block: suspend (Run) -> T): T = listOf(this).record(source) { (run) -> block(run) }
}

/** Runs [block] as one run of [source] in each of these journals, all of one start, and saves their entries when it ends, failed or not (history R1, product R43). */
internal suspend fun <T> List<Journal>.record(source: String, block: suspend (List<Journal.Run>) -> T): T {
    val first = first().Run(source)
    val runs = listOf(first) + drop(1).map { it.Run(source, first.start) }
    try {
        return block(runs)
    } finally {
        // Saved even when the page that asked is gone.
        withContext(NonCancellable + Dispatchers.IO) { runs.forEach { it.save() } }
    }
}

private val UNPLAIN_CAUSE = Regex("(cannot reach \\S+): .*\\p{Cntrl}.*", RegexOption.DOT_MATCHES_ALL)

/** [text], cut after the host when the cause it gives for a tracker that could not be reached holds a control character (history R5, links R10). */
internal fun plainCause(text: String): String = text.replace(UNPLAIN_CAUSE, "$1")

/** The chip of each outcome (history R5): green for what was done, an outline for a note, red for a failure. */
private val OUTCOME_TONES = mapOf(Outcome.OK to "done", Outcome.INFO to "short", Outcome.ERROR to "error")

/** The page of the history of the synchronisations (history R5), the runs of the [trackers] in one list (product R43). */
internal fun Application.historyPage(trackers: List<Reached>, store: LocalStore) {
    val names = trackers.mapNotNull { it.name }
    routing {
        get("/history") {
            val kept = call.keptTrackers(names)
            val shown = trackers.filter { it.keptBy(kept) }
            val (entries, total) = withContext(Dispatchers.IO) {
                shown.flatMap { one -> one.profile.deliveryTracker.let { store.history(it.apiUrl, it.project, HISTORY_SHOWN) }.map { one to it } } to
                    shown.sumOf { one -> one.profile.deliveryTracker.let { store.historySize(it.apiUrl, it.project) } }
            }
            val cached = shown.associateWith { it.cached(store) }
            // The newest of them all: the store gives those of each tracker.
            val newest = if (entries.size > HISTORY_SHOWN) entries.sortedByDescending { (_, entry) -> Instant.parse(entry.at) }.take(HISTORY_SHOWN.toInt()) else entries
            val own = shown.flatMap { one -> historyRuns(newest.filter { it.first === one }.map { it.second }).map { one to it } }
            // The runs of one tracker are in the order they were written. Those of several follow their start, which is one for a whole synchronisation: they keep there the order of the profile.
            val runs = if (shown.size == 1) own else own.sortedByDescending { (_, run) -> Instant.parse(run.start) }
            call.respondHtml {
                pageHead(message("history.pageTitle"))
                page("/history", call.viewer) {
                    pageTitle(message("history.heading"), line = { projectLines(shown, { it }) })
                    trackerForm("/history", names, kept)
                    if (runs.isEmpty()) empty(message("history.empty"))
                    if (total > newest.size) p { +message("history.limit") }
                    runs.forEachIndexed { index, (one, run) ->
                        details("fold") {
                            if (index == 0) attributes["open"] = "open"
                            // The closed line says what calls for a look: the notes and the failures, each in its chip.
                            summary {
                                span(MONO) { +localTime(Instant.parse(run.start)) }
                                +" ${message("history.source.${run.source}")}"
                                ofTracker(one.name)
                                +" "
                                span(SECONDARY) { +message("history.run.entries", run.entries.size, "${run.count(Outcome.OK)}") }
                                run.count(Outcome.INFO).takeIf { it > 0 }?.let {
                                    +" "
                                    chip(message("history.run.notes", it), "short")
                                }
                                run.count(Outcome.ERROR).takeIf { it > 0 }?.let {
                                    +" "
                                    chip(message("history.run.failed", "$it"), "error")
                                }
                            }
                            cardTable(one.named(message("history.caption", localTime(Instant.parse(run.start))))) {
                                thead { tr { for (column in listOf("time", "about", "outcome", "text")) th(ThScope.col) { +message("history.column.$column") } } }
                                tbody {
                                    for (entry in run.entries) {
                                        tr {
                                            td { span(MONO) { +localTime(Instant.parse(entry.at)) } }
                                            td {
                                                entry.item?.let { item -> span(MONO) { linked("${one.ref(item)}", cached.getValue(one)[item]?.webUrl?.takeIf(String::isNotEmpty)) } }
                                                entry.request?.let { linked(message("history.request", "$it"), one.profile.dependencies?.requestAddress?.replace("{id}", "$it")) }
                                            }
                                            td { chip(message("history.outcome.${entry.outcome.name}"), OUTCOME_TONES[entry.outcome]) }
                                            td { +plainCause(entry.text) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
