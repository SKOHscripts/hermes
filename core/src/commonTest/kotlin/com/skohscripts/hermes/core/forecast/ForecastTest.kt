package com.skohscripts.hermes.core.forecast

import com.skohscripts.wip.forecast.Percentiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForecastTest {
    private val nearFinal = listOf("integration", "delivered")
    private val today = "2026-03-18"

    private fun closed(id: Long, closedAt: String?) = FlowItem(id, open = false, closedAt = closedAt)

    private fun inState(id: Long, state: String?, since: String? = null) = FlowItem(id, workflowState = state, stateSince = since)

    /** forecast R1: a closed item and an open one in a near-final state are done, each with its day when it is known. */
    @Test
    fun tellsWhatIsDone() {
        val day = 20_529L // 2026-03-17
        val closed = closed(1, "2026-03-17T23:30:00+02:00")
        assertTrue(isDone(closed, nearFinal))
        assertEquals(day, doneDay(closed, nearFinal))
        val nearFinalItem = inState(2, "Integration", "2026-03-17")
        assertTrue(isDone(nearFinalItem, nearFinal))
        assertEquals(day, doneDay(nearFinalItem, nearFinal))
        // The closing date wins over the state of a closed item.
        assertEquals(day + 1, doneDay(FlowItem(3, false, "2026-03-18T08:00:00Z", "delivered", "2026-03-01"), nearFinal))

        val open = inState(4, "review", "2026-03-17")
        assertFalse(isDone(open, nearFinal))
        assertNull(doneDay(open, nearFinal))
        assertFalse(isDone(inState(5, null), nearFinal))

        for (undated in listOf(closed(6, null), closed(7, "2026-02-30T08:00:00Z"), inState(8, "delivered"), inState(9, "delivered", "soon"))) {
            assertTrue(isDone(undated, nearFinal), "${undated.id}")
            assertNull(doneDay(undated, nearFinal), "${undated.id}")
        }
    }

    /** forecast R2: the count of the window over its weeks, else the count since the earliest done day, else nothing. */
    @Test
    fun measuresTheTeamThroughput() {
        val old = listOf(closed(1, "2025-10-01T12:00:00Z"), closed(2, "2025-11-20T12:00:00Z"), closed(3, "2025-12-23T12:00:00Z"))
        // 12 weeks before 2026-03-18 is 2025-12-24, included; the items without a done day and the open one are not counted.
        val recent = old + listOf(closed(4, "2025-12-24T00:00:00Z"), inState(5, "delivered", "2026-03-10"), inState(6, "review", "2026-03-10"), closed(7, null))
        assertEquals(Throughput(2.0 / 12, ThroughputBasis.RECENT), teamThroughput(recent, nearFinal, today))
        assertEquals(Throughput(0.5, ThroughputBasis.RECENT, 2), teamThroughput(recent, nearFinal, today, weeks = 2))
        // A done day after the day of the measure is in the window.
        assertEquals(Throughput(1.0, ThroughputBasis.RECENT, 1), teamThroughput(listOf(closed(1, "2026-03-20T08:00:00Z")), nearFinal, today, weeks = 1))

        // Nothing in the window: 3 items over the 24 weeks since 2025-10-01.
        assertEquals(Throughput(0.125, ThroughputBasis.EXTENDED), teamThroughput(old, nearFinal, today))

        assertEquals(Throughput(0.0, ThroughputBasis.NONE), teamThroughput(listOf(closed(1, null), inState(2, "review", "2026-03-01")), nearFinal, today))
        assertEquals(Throughput(0.0, ThroughputBasis.NONE), teamThroughput(emptyList(), nearFinal, today))

        assertFailsWith<IllegalArgumentException> { teamThroughput(old, nearFinal, today, weeks = 0) }
        assertFailsWith<IllegalArgumentException> { teamThroughput(old, nearFinal, "today") }
    }

    /** forecast R3: one count per week, the most recent first, the empty weeks kept, what is outside ignored. */
    @Test
    fun countsTheWeeklySamples() {
        val items = listOf(
            closed(1, "2026-03-18T07:00:00Z"), // the day itself: first week
            closed(2, "2026-03-12T07:00:00Z"), // 6 days before: first week
            closed(3, "2026-03-11T07:00:00Z"), // 7 days before: second week
            inState(4, "integration", "2026-02-26"), // 20 days before: third week
            closed(5, "2026-02-18T07:00:00Z"), // 28 days before: outside 4 weeks
            closed(6, "2026-03-19T07:00:00Z"), // after the day
            closed(7, null),
            inState(8, "delivered"),
            inState(9, "review", "2026-03-17"),
        )
        assertEquals(listOf(2, 1, 1, 0), weeklyThroughputSamples(items, nearFinal, today, weeks = 4))
        assertEquals(listOf(2, 1, 1, 0, 1), weeklyThroughputSamples(items, nearFinal, today, weeks = 5))
        assertEquals(List(SAMPLE_WEEKS) { 0 }, weeklyThroughputSamples(emptyList(), nearFinal, today))
        assertFailsWith<IllegalArgumentException> { weeklyThroughputSamples(items, nearFinal, today, weeks = 0) }
    }

    /** forecast R4: constant samples give exact weeks; nothing remaining, no usable sample and no trial give no trial. */
    @Test
    fun forecastsTheWeeks() {
        fun weeks(forecast: Forecast) = listOf(forecast.p50, forecast.p85, forecast.p95)
        val constant = monteCarloForecast(List(8) { 5 }, 20.0)
        assertEquals(listOf<Int?>(4, 4, 4), weeks(constant))
        assertEquals(FORECAST_TRIALS, constant.trials)
        assertEquals(0, constant.beyondHorizon)
        // An exact cover takes no extra week; a fraction over takes one.
        assertEquals(listOf<Int?>(2, 2, 2), weeks(monteCarloForecast(listOf(3), 6.0, trials = 100)))
        assertEquals(listOf<Int?>(3, 3, 3), weeks(monteCarloForecast(listOf(3), 6.5, trials = 100)))

        for (remaining in listOf(0.0, -2.5)) {
            val nothing = monteCarloForecast(listOf(1, 2), remaining)
            assertEquals(listOf<Int?>(0, 0, 0), weeks(nothing))
            assertEquals(0, nothing.trials)
        }
        for (off in listOf(monteCarloForecast(emptyList(), 5.0), monteCarloForecast(listOf(0, 0, 0), 5.0), monteCarloForecast(listOf(1, 2), 5.0, trials = 0))) {
            assertEquals(listOf<Int?>(null, null, null), weeks(off))
            assertEquals(0, off.trials)
        }
        assertFailsWith<IllegalArgumentException> { monteCarloForecast(listOf(1, -1), 5.0) }
    }

    /** forecast R4: the percentile p of n results is the one of rank p × n / 100 rounded up, from 1 to n. */
    @Test
    fun ranksPercentilesByNearestRank() {
        assertEquals(listOf(5_000, 8_500, 9_500), listOf(50, 85, 95).map { Percentiles.rank(10_000, it) })
        assertEquals(listOf(4, 6, 7), listOf(50, 85, 95).map { Percentiles.rank(7, it) }) // 3.5, 5.95 and 6.65, rounded up
        assertEquals(listOf(1, 1, 1), listOf(50, 85, 95).map { Percentiles.rank(1, it) })
        assertEquals(1, Percentiles.rank(10, 0))
        assertEquals(10, Percentiles.rank(10, 100))
        assertEquals(0, Percentiles.rank(0, 50))
    }

    /**
     * forecast R4: one item to finish when one week in three finishes one is a geometric law, whose P50, P85 and P95
     * are 2, 5 and 8 weeks; at 20,000 trials the empirical percentiles are those (the spec's "Decisions and pitfalls").
     */
    @Test
    fun convergesToAKnownLaw() {
        val forecast = monteCarloForecast(listOf(1, 0, 0), 1.0, trials = 20_000)
        assertEquals(listOf<Int?>(2, 5, 8), listOf(forecast.p50, forecast.p85, forecast.p95))
    }

    /** forecast R5: the same inputs and seed give the same forecast, on every target; another seed gives another one. */
    @Test
    fun givesTheSameForecastForTheSameSeed() {
        val samples = listOf(0, 0, 0, 1, 0, 2, 0, 0, 1, 0)
        val forecast = monteCarloForecast(samples, 60.0, trials = 1_000, seed = 42)
        assertEquals(forecast, monteCarloForecast(samples, 60.0, trials = 1_000, seed = 42))
        // Written out: the JVM and linuxX64 must draw the same weeks.
        assertEquals(Forecast(p50 = 151, p85 = 172, p95 = 185, trials = 1_000, seed = 42, sampleWeeks = 10, activeWeeks = 3), forecast)
        assertNotEquals(forecast, monteCarloForecast(samples, 60.0, trials = 1_000, seed = 43))
        assertEquals(FORECAST_SEED, monteCarloForecast(samples, 6.0).seed)
    }

    /**
     * forecast R33: the chance to end within a number of weeks is the share of the trials that do, a whole percentage
     * rounded down, which never counts a trial beyond the horizon; none without a trial or when none is asked.
     */
    @Test
    fun givesTheChanceToEndInTime() {
        // 20 items at 5 a week take 4 weeks, whatever the draw.
        fun constant(within: Int) = monteCarloForecast(List(8) { 5 }, 20.0, trials = 100, within = within)
        assertEquals(listOf<Int?>(0, 0, 0, 100, 100), listOf(-1, 0, 3, 4, 9).map { constant(it).chance })
        assertEquals(listOf<Int?>(0, 100), listOf(constant(3).endedWithin, constant(4).endedWithin))
        // One item when one week in three finishes one: a geometric law, done within 2 weeks 5 times in 9. At 20,000
        // trials the standard error of that share is √(p(1 − p) / n) = 0.0035: four of them allow 281 trials around 11,111.
        val known = monteCarloForecast(listOf(1, 0, 0), 1.0, trials = 20_000, within = 2)
        assertTrue(known.endedWithin!! in 10_830..11_392, "${known.endedWithin} trials within 2 weeks")
        assertEquals(known.endedWithin!! * 100 / 20_000, known.chance)
        // The same twice, and the percentiles of a forecast that is asked no chance.
        val samples = listOf(0, 1, 2, 3, 5, 2, 1, 0, 4, 2)
        val asked = monteCarloForecast(samples, 60.0, trials = 1_000, within = 30)
        assertEquals(asked, monteCarloForecast(samples, 60.0, trials = 1_000, within = 30))
        assertEquals(monteCarloForecast(samples, 60.0, trials = 1_000), asked.copy(endedWithin = null))
        // Never higher with more work, never lower with more weeks.
        var previous = 1_000
        for (remaining in 1..400 step 13) {
            val inTime = monteCarloForecast(samples, remaining.toDouble(), trials = 1_000, within = 30).endedWithin!!
            assertTrue(inTime <= previous, "remaining $remaining: $inTime after $previous")
            previous = inTime
        }
        assertEquals(0, previous)
        previous = 0
        for (within in 0..80) {
            // 999 trials: a count that no whole percentage divides, so that rounding matters.
            val forecast = monteCarloForecast(samples, 60.0, trials = 999, within = within)
            assertTrue(forecast.endedWithin!! >= previous, "$within weeks: ${forecast.endedWithin} after $previous")
            previous = forecast.endedWithin!!
            // A percentile is reached exactly when the chance says so: rounding down never runs ahead of the P85.
            assertEquals(listOf(forecast.p50!! <= within, forecast.p85!! <= within, forecast.p95!! <= within), listOf(50, 85, 95).map { forecast.chance!! >= it }, "$within weeks")
        }
        assertEquals(999, previous)
        // A trial beyond the horizon never ends in time, however many weeks are asked.
        val beyond = monteCarloForecast(listOf(1), HORIZON_WEEKS + 1.0, trials = 50, within = Int.MAX_VALUE)
        assertEquals(listOf<Int?>(50, 0, 0), listOf(beyond.beyondHorizon, beyond.endedWithin, beyond.chance))
        // No chance without a trial, or when none is asked.
        val none = listOf(
            monteCarloForecast(emptyList(), 5.0, within = 4), monteCarloForecast(listOf(0, 0), 5.0, within = 4), monteCarloForecast(listOf(1), 0.0, within = 4),
            monteCarloForecast(listOf(1), 5.0, trials = 0, within = 4), monteCarloForecast(listOf(1), 5.0),
        )
        for (forecast in none) assertEquals(listOf<Int?>(null, null), listOf(forecast.endedWithin, forecast.chance))
    }

    /** forecast R5: with the same seed, more work or samples of which none is higher never give fewer weeks. */
    @Test
    fun neverEndsEarlierWithMoreWorkOrLessThroughput() {
        fun weeks(samples: List<Int>, remaining: Double) =
            monteCarloForecast(samples, remaining, trials = 500).let { listOf(it.p50 ?: Int.MAX_VALUE, it.p85 ?: Int.MAX_VALUE, it.p95 ?: Int.MAX_VALUE) }
        val samples = listOf(0, 1, 2, 3, 5, 2, 1, 0, 4, 2)
        var previous = listOf(0, 0, 0)
        for (remaining in 1..1200 step 23) {
            val more = weeks(samples, remaining.toDouble())
            assertTrue(more.zip(previous).all { (now, before) -> now >= before }, "remaining $remaining: $more after $previous")
            previous = more
        }
        val lower = listOf(0, 1, 1, 3, 4, 2, 0, 0, 4, 1)
        for (remaining in listOf(5.0, 40.0, 300.0)) {
            val slower = weeks(lower, remaining)
            assertTrue(slower.zip(weeks(samples, remaining)).all { (slow, fast) -> slow >= fast }, "remaining $remaining")
        }
    }

    /** forecast R6: a trial stops at 520 weeks; the forecast counts those trials, gives no number for them, and says what it rests on. */
    @Test
    fun stopsAtTheHorizon() {
        val atTheHorizon = monteCarloForecast(listOf(1), HORIZON_WEEKS.toDouble(), trials = 50)
        assertEquals(listOf<Int?>(520, 520, 520, 0), listOf(atTheHorizon.p50, atTheHorizon.p85, atTheHorizon.p95, atTheHorizon.beyondHorizon))

        val beyond = monteCarloForecast(listOf(1), HORIZON_WEEKS + 1.0, trials = 50)
        assertEquals(listOf<Int?>(null, null, null, 50), listOf(beyond.p50, beyond.p85, beyond.p95, beyond.beyondHorizon))
        assertEquals(50, beyond.trials)

        // 255 items at one week in two: 510 weeks on average, so a part of the trials goes beyond.
        val partly = monteCarloForecast(listOf(1, 0), 255.0, trials = 2_000)
        assertTrue(partly.beyondHorizon in 301..1_000, "${partly.beyondHorizon} beyond")
        assertTrue(partly.p50!! in 490..520)
        assertNull(partly.p85)
        assertNull(partly.p95)

        val thin = monteCarloForecast(listOf(0, 3, 0, 1, 2, 0), 9.0, trials = 200, seed = 7)
        assertEquals(listOf(200, 6, 3), listOf(thin.trials, thin.sampleWeeks, thin.activeWeeks))
        assertEquals(7, thin.seed)
        assertFalse(thin.reliable)
        assertTrue(thin.p85 != null)
        assertTrue(monteCarloForecast(listOf(0, 3, 0, 1, 2, 1), 9.0, trials = 200).reliable)
    }

    /** forecast R7: numbers compare as numbers and in their order, a title without one goes last, ties keep their order. */
    @Test
    fun ordersVersions() {
        assertEquals(listOf("v1.2.0", "v1.9.3", "v1.10.0"), versionOrder(listOf("v1.10.0", "v1.2.0", "v1.9.3")))
        assertEquals(listOf("v1", "v1.0", "v1.0.1", "v2"), versionOrder(listOf("v2", "v1.0.1", "v1.0", "v1")))
        assertEquals(listOf("Sprint 2 of 3", "Sprint 2 of 10", "Later", "Soon"), versionOrder(listOf("Later", "Sprint 2 of 10", "Soon", "Sprint 2 of 3")))
        assertEquals(listOf("1.2", "v1.2", "release 01.02"), versionOrder(listOf("1.2", "v1.2", "release 01.02")))
        assertEquals(emptyList(), versionOrder(emptyList()))
    }

    /** forecast R8: the share of the costs from the item's state to the last one; everything without a known state or costs. */
    @Test
    fun weighsTheRemainingEffort() {
        val states = listOf("analysis", "ready", "in-progress", "review", "integration", "delivered")
        val costs = mapOf("analysis" to 4.0, "ready" to 1.0, "in-progress" to 6.0, "review" to 2.0, "integration" to 2.0, "delivered" to 1.0)
        assertEquals(1.0, remainingEffort("analysis", costs, states))
        assertEquals(0.6875, remainingEffort("In-Progress", costs, states))
        assertEquals(0.0625, remainingEffort("delivered", costs, states))
        assertEquals(1.0, remainingEffort(null, costs, states))
        assertEquals(1.0, remainingEffort("elsewhere", costs, states))
        assertEquals(1.0, remainingEffort("review", states.associateWith { 0.0 }, states))
        assertEquals(1.0, remainingEffort("review", emptyMap(), states))
        // A state without a cost costs 0, and a cost outside the workflow is not counted.
        assertEquals(0.25, remainingEffort("review", mapOf("analysis" to 3.0, "integration" to 1.0, "archived" to 9.0), states))
    }
}
