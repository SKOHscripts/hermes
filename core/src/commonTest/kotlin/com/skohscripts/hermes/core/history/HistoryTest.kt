package com.skohscripts.hermes.core.history

import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryTest {
    /** history R1: the entries are grouped under the start and the source of their run, the last run first, each run in the order written, and counted by outcome. */
    @Test
    fun groupsTheEntriesByRun() {
        fun entry(run: String, source: String, outcome: Outcome, text: String) = HistoryEntry(run, "${run}+", source, outcome, text)
        val first = listOf(entry("09:00", "links", Outcome.OK, "a"), entry("09:00", "links", Outcome.ERROR, "b"))
        val second = listOf(entry("10:00", "sync", Outcome.INFO, "c"), entry("10:00", "sync", Outcome.OK, "d"), entry("10:00", "sync", Outcome.OK, "e"))
        // Two runs that start at the same instant are told apart by their source.
        val third = listOf(entry("10:00", "links", Outcome.OK, "f"))
        val runs = historyRuns((first + second + third).reversed())
        assertEquals(listOf(HistoryRun("10:00", "links", third), HistoryRun("10:00", "sync", second), HistoryRun("09:00", "links", first)), runs)
        assertEquals(listOf(2, 1, 0), Outcome.entries.map(runs[1]::count))
        assertEquals(listOf(1, 0, 1), Outcome.entries.map(runs[2]::count))
        assertEquals(emptyList(), historyRuns(emptyList()))
    }
}
