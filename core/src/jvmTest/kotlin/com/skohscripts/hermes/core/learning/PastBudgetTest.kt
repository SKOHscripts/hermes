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

    /** machine-learning R65: the past of 2,000 delivered releases, each forecast again on 12 days, is ready in under 30 s and holds less than 50 MB, also when their 20 projects are the trackers of a product, each compared with its own past (product R39). */
    @Test
    fun holdsThePastOfTwoThousandReleases() {
        val start = LocalDate(2016, 1, 4)
        val releases = (0 until 2_000).map { number ->
            val from = start.plus(2 * number, DateTimeUnit.DAY)
            PastRelease(BaseProject("https://tracker.example/api/v4", "group/${number % 20}"), "$number", from.plus(90, DateTimeUnit.DAY), (0 until 12).map { PastCase(from.plus(7 * it, DateTimeUnit.DAY), 28, 42, 22, 90 - 7 * it, Standing(20 - it, 7 * it, it)) })
        }
        for (product in listOf(emptySet(), releases.map { it.project }.toSet())) {
            val before = used()
            val (past, time) = measureTimedValue { Past(releases, product = product) }
            val held = (used() - before) / 1_000_000
            assertEquals(listOf(2_000, product.size), listOf(past.releases.size, past.brought.count { it.value.scores != null }))
            assertTrue(time < 30.seconds && held < 50, "$held MB in $time")
            println("past of 2,000 releases, a product of ${product.size}: $held MB in $time")
        }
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

    /** machine-learning R18, R20: the time that remains is trained on 100,000 work items that went through four states in under 20 s, and given for 10,000 open ones in under 1 s. */
    @Test
    fun trainsTheTimeThatRemains() {
        val today = LocalDate(2026, 3, 1).toEpochDays()
        fun of(state: Int) = (0 until 100_000).map { item -> (today - 3_000 + item * 3_000L / 100_000 + state * 5).let { start -> (start + 1 + item * 7 % (if (item % 10 == 0) 400 else 20)).let { Stay(item.toLong(), start, it.takeIf { end -> end <= today }) } } }
        val stays = Stays((1..4).associate { "state $it" to of(it) }, of(0))
        val (trials, time) = measureTimedValue { leavingTrial(stays, today) to closingTrial(stays, today) }
        assertTrue(trials.first.items in 1..300 && time < 20.seconds, "$trials in $time")
        val (given, reading) = measureTimedValue { stays.states.getValue("state 1").let { StayCurve(it, today, PUBLIC_LEAVING) }.let { curve -> (0 until 10_000).map { curve.remaining(it % 700) } } }
        assertTrue(given.size == 10_000 && reading < 1.seconds, "$reading")
        println("time that remains of 100,000 work items: $time, then $reading for 10,000 open ones")
    }
}
