package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.history.historyRuns
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.Url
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
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import java.time.Instant

/** How many entries the history page shows (history R5). */
internal const val HISTORY_SHOWN = 2000L

/** The journal of the synchronisations of the project of [profile] (history R1), kept in [store]. */
internal class Journal(private val store: LocalStore, profile: Profile, private val now: () -> Instant = Instant::now) {
    private val delivery = profile.deliveryTracker

    /** The entries of one run, collected until it ends. */
    inner class Run(private val source: String) {
        private val start = now().toString()
        val entries = mutableListOf<HistoryEntry>()

        fun ok(text: String, item: Long? = null, request: Long? = null) = add(Outcome.OK, text, item, request)

        fun info(text: String) = add(Outcome.INFO, text, null, null)

        fun error(text: String, item: Long? = null) = add(Outcome.ERROR, text, item, null)

        private fun add(outcome: Outcome, text: String, item: Long?, request: Long?) {
            entries += HistoryEntry(start, now().toString(), source, outcome, text, item, request)
        }
    }

    /** Runs [block] as one run of [source], and saves its entries when it ends, failed or not (history R1). */
    suspend fun <T> record(source: String, block: suspend (Run) -> T): T {
        val run = Run(source)
        try {
            return block(run)
        } finally {
            // Saved even when the page that asked is gone.
            withContext(NonCancellable + Dispatchers.IO) { store.addHistory(delivery.apiUrl, delivery.project, run.entries) }
        }
    }
}

/** The page of the history of the synchronisations (history R5). */
internal fun Application.historyPage(profile: Profile, store: LocalStore) {
    val delivery = profile.deliveryTracker
    routing {
        get("/history") {
            val (entries, total, cached) = withContext(Dispatchers.IO) {
                Triple(
                    store.history(delivery.apiUrl, delivery.project, HISTORY_SHOWN),
                    store.historySize(delivery.apiUrl, delivery.project),
                    store.workItems(delivery.apiUrl, delivery.project).associate { it.number to it.webUrl },
                )
            }
            val runs = historyRuns(entries)
            call.respondHtml {
                lang = message("language")
                head {
                    meta(charset = "utf-8")
                    meta(name = "viewport", content = "width=device-width, initial-scale=1")
                    title(message("history.pageTitle"))
                }
                body {
                    pagesNav("/history", call.viewer)
                    h1 { +message("history.heading") }
                    p { +message("page.projectLine", delivery.project, Url(delivery.apiUrl).host) }
                    if (runs.isEmpty()) p { +message("history.empty") }
                    if (total > entries.size) p { +message("history.limit") }
                    runs.forEachIndexed { index, run ->
                        details {
                            if (index == 0) attributes["open"] = "open"
                            summary {
                                +message(
                                    "history.run", localTime(Instant.parse(run.start)), message("history.source.${run.source}"), run.entries.size,
                                    "${run.count(Outcome.OK)}", "${run.count(Outcome.INFO)}", "${run.count(Outcome.ERROR)}",
                                )
                            }
                            table {
                                caption { +message("history.caption", localTime(Instant.parse(run.start))) }
                                thead { tr { for (column in listOf("time", "about", "outcome", "text")) th(ThScope.col) { +message("history.column.$column") } } }
                                tbody {
                                    for (entry in run.entries) {
                                        tr {
                                            td { +localTime(Instant.parse(entry.at)) }
                                            td {
                                                entry.item?.let { linked("#$it", cached[it]?.takeIf(String::isNotEmpty)) }
                                                entry.request?.let { linked(message("history.request", "$it"), profile.dependencies?.requestAddress?.replace("{id}", "$it")) }
                                            }
                                            td { +message("history.outcome.${entry.outcome.name}") }
                                            td { +entry.text }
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
