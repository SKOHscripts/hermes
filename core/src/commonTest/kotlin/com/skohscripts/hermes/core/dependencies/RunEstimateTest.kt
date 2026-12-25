package com.skohscripts.hermes.core.dependencies

import kotlin.test.Test
import kotlin.test.assertEquals

class RunEstimateTest {
    private fun run(kind: String, seconds: Double, day: Int) = RunDuration(kind, seconds, "2026-03-${"$day".padStart(2, '0')}T09:00:00Z")

    /** dependencies R43: the mean of the five latest runs of the kind, a zero left out, a half to the even second, and none without a run. */
    @Test
    fun estimatesFromTheLatestRuns() {
        val runs = listOf(run("sent", 30.0, 1), run("sent", 100.0, 2), run("sent", 40.0, 3), run("sent", 41.0, 4), run("sent", 42.0, 5), run("sent", 43.5, 6), run("planned", 500.0, 7))
        // The first run is the sixth latest: (100 + 40 + 41 + 42 + 43.5) / 5 = 53.3.
        assertEquals(53, runEstimate(runs, "sent"))
        assertEquals(53, runEstimate(runs.reversed(), "sent"))
        assertEquals(500, runEstimate(runs, "planned"))
        assertEquals(0, runEstimate(runs, "other"))
        assertEquals(0, runEstimate(emptyList(), "sent"))
        assertEquals(25, runEstimate(listOf(run("sent", 20.0, 1), run("sent", 0.0, 2), run("sent", 30.0, 3)), "sent"))
        // A zero counts among the five latest before it is left out: the run of day 1 stays out.
        assertEquals(10, runEstimate(listOf(run("sent", 900.0, 1)) + (2..5).map { run("sent", 0.0, it) } + run("sent", 10.0, 6), "sent"))
        assertEquals(42, runEstimate(listOf(run("sent", 42.0, 1), run("sent", 43.0, 2)), "sent"))
        assertEquals(44, runEstimate(listOf(run("sent", 43.0, 1), run("sent", 44.0, 2)), "sent"))
        assertEquals(43, runEstimate(runs, "sent", lastRuns = 2))
    }

    /** dependencies R43: the five latest runs of each kind are kept, the oldest first. */
    @Test
    fun keepsTheLatestRunsOfEachKind() {
        val sent = (2..6).map { run("sent", it.toDouble(), it) }
        val planned = run("planned", 9.0, 1)
        val kept = keepRun(sent.reversed() + planned, run("sent", 7.0, 7))
        assertEquals(listOf(9.0, 3.0, 4.0, 5.0, 6.0, 7.0), kept.map { it.seconds })
        assertEquals(listOf(planned), keepRun(emptyList(), planned))
    }
}
