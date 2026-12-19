package com.skohscripts.hermes.core.history

/** How an entry of the history ended (history R1): done, a note, or a failure. */
enum class Outcome { OK, INFO, ERROR }

/**
 * One entry of the history of the synchronisations (history R1): the start of its [run] and its [source], which
 * name the run together, its time [at], its [outcome], the work item ([item]) or the [request] it is about, and its
 * [text].
 */
data class HistoryEntry(
    val run: String,
    val at: String,
    val source: String,
    val outcome: Outcome,
    val text: String,
    val item: Long? = null,
    val request: Long? = null,
)

/** A run with its [entries], in the order they were written (history R5). */
data class HistoryRun(val start: String, val source: String, val entries: List<HistoryEntry>) {
    fun count(outcome: Outcome): Int = entries.count { it.outcome == outcome }
}

/** The runs of [newestFirst], entries given the last written first: the last run first, each with its entries in the order written (history R5). */
fun historyRuns(newestFirst: List<HistoryEntry>): List<HistoryRun> =
    newestFirst.groupBy { it.run to it.source }.map { (run, entries) -> HistoryRun(run.first, run.second, entries.reversed()) }
