package com.skohscripts.hermes.core.learning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class PastBudgetTest {
    private fun used(): Long {
        repeat(3) { System.gc() }
        return Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }

    /** machine-learning R65: the past of 2,000 delivered releases, each forecast again on 12 days, is ready in under 30 s and holds less than 50 MB. */
    @Test
    fun holdsThePastOfTwoThousandReleases() {
        val start = LocalDate(2016, 1, 4)
        val releases = (0 until 2_000).map { number ->
            val from = start.plus(2 * number, DateTimeUnit.DAY)
            PastRelease(BaseProject("https://tracker.example/api/v4", "group/${number % 20}"), "$number", from.plus(90, DateTimeUnit.DAY), (0 until 12).map { PastCase(from.plus(7 * it, DateTimeUnit.DAY), 28, 42, 22, 90 - 7 * it, Standing(20 - it, 7 * it, it)) })
        }
        val before = used()
        val (past, time) = measureTimedValue { Past(releases) }
        val held = (used() - before) / 1_000_000
        assertEquals(2_000, past.releases.size)
        assertTrue(time < 30.seconds && held < 50, "$held MB in $time")
        println("past of 2,000 releases: $held MB in $time")
    }

    /** machine-learning R18: the additions of a project that delivered 2,000 releases, each forecast again on 12 days, are trained in under 10 s. */
    @Test
    fun trainsTheAdditionsOfTwoThousandReleases() {
        val start = LocalDate(2016, 1, 4)
        val releases = (0 until 2_000).map { number ->
            val from = start.plus(2 * number, DateTimeUnit.DAY)
            PastRelease(BaseProject("https://tracker.example/api/v4", "group/app"), "$number", from.plus(90, DateTimeUnit.DAY), (0 until 12).map { PastCase(from.plus(7 * it, DateTimeUnit.DAY), 28, 42, 22, 90 - 7 * it, Standing(20 - it, 7 * it, it), 30, number % 9) })
        }
        val (trial, time) = measureTimedValue { additionsTrial(releases) }
        assertEquals(300 to 25, trial.cases to trial.releases)
        assertTrue(time < 10.seconds, "$time")
        println("additions of 2,000 releases: $time")
    }
}
