package com.skohscripts.hermes.core.forecast

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.Change
import com.skohscripts.hermes.core.learning.Standing
import com.skohscripts.hermes.core.learning.correctedDates
import com.skohscripts.hermes.core.learning.correction
import com.skohscripts.hermes.core.learning.scenario
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import kotlinx.datetime.LocalDate

class ForecastBudgetTest {
    /** forecast R4: 10,000 trials over 500 remaining items, from 26 weeks of samples, are forecast in under 1 s. */
    @Test
    fun forecastsFiveHundredItemsInTime() {
        val (forecast, time) = measureTimedValue { monteCarloForecast(SAMPLES, 500.0) }
        assertEquals(10_000, forecast.trials)
        assertEquals(0, forecast.beyondHorizon)
        assertTrue(time < 1.seconds, "forecast in $time")
    }

    /**
     * machine-learning R49: a scenario on a release of 500 work items gives its two kinds of dates in under 200 ms, at the pace
     * of the samples above and at that of a team eight times slower, whose trials go near the horizon of 520 weeks.
     */
    @Test
    fun computesAScenarioInTime() {
        val items = (1L..501L).map { FlowItem(it, release = "0.9") }
        val today = LocalDate(2026, 3, 2)
        for (samples in listOf(SAMPLES, List(26) { if (it % 4 == 0) 4 else 0 })) {
            val readiness = { own: List<FlowItem>, milestones: List<Milestone> -> releaseReadiness(own, milestones, emptyList(), emptyList(), today, samples.average(), samples = samples) }
            val row = readiness(items, listOf(Milestone(1, "0.9", true, dueDate = "2027-03-02"))).single()
            val correction = correction(emptyList(), BaseProject("https://tracker.example/api/v4", "group/app"), today)
            val times = (1..5).map { left -> measureTime { correctedDates(scenario(row, items, Change(setOf(left.toLong())), readiness), Standing(500, 0, 0), correction)!! } }
            // The first runs are those of a cold machine: the budget is that of the median.
            assertTrue(times.sorted()[2] < 200.milliseconds, "scenarios in $times")
        }
    }

    private companion object {
        val SAMPLES = listOf(3, 1, 0, 2, 4, 2, 2, 5, 1, 0, 3, 2, 1, 2, 6, 0, 1, 3, 2, 2, 4, 1, 0, 2, 3, 1)
    }
}
