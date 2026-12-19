package com.skohscripts.hermes.core.forecast

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class ForecastBudgetTest {
    /** forecast R4: 10,000 trials over 500 remaining items, from 26 weeks of samples, are forecast in under 1 s. */
    @Test
    fun forecastsFiveHundredItemsInTime() {
        val samples = listOf(3, 1, 0, 2, 4, 2, 2, 5, 1, 0, 3, 2, 1, 2, 6, 0, 1, 3, 2, 2, 4, 1, 0, 2, 3, 1)
        val (forecast, time) = measureTimedValue { monteCarloForecast(samples, 500.0) }
        assertEquals(10_000, forecast.trials)
        assertEquals(0, forecast.beyondHorizon)
        assertTrue(time < 1.seconds, "forecast in $time")
    }
}
