package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    /**
     * machine-learning R18, R29: on 10,000 work items of some 150 words, a fifth of them open without type nor theme, 5 types and 30 themes are learned, replayed on
     * 300 past cases each and suggested in under 90 s, and hold less than 10 MB; a training that is stopped stops at once.
     */
    @Test
    fun trainsTheSuggestionsOfTenThousandWorkItems() {
        val random = Random(1234)
        val syllables = "ba be bi do da fa go ka lo lu ma mi na po ra re ri sa se ta te ti va vi plan mor vex tril".split(" ")
        val vocabulary = List(6_000) { List(random.nextInt(2, 5)) { syllables.random(random) }.joinToString("") }
        // Few words are everywhere, most are rare, as in a language.
        fun word() = vocabulary[(vocabulary.size * random.nextDouble().pow(3)).toInt()]
        val profile = parseProfile("""{"name": "budget", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://tracker.example/api/v4", "project": "group/app"},
            "dependencies": {"themes": {"prefix": "theme:", "separator": ":"}}, "categorisation": {"criteria": ["Type=type::", "Theme=theme:"]}}""")
        for (count in listOf(2_000, 10_000)) {
            val items = (1..count).map { number ->
                val (type, theme) = random.nextInt(5) to random.nextInt(30)
                val text = List(150) { if (it % 12 == 0) vocabulary[5_000 + type * 10 + random.nextInt(10)] else if (it % 12 == 1) vocabulary[5_100 + theme * 10 + random.nextInt(10)] else word() }
                val open = number % 5 == 0
                RecordedItem(number.toLong(), text.take(7).joinToString(" "), text.drop(7).chunked(12).joinToString("\n") { it.joinToString(" ") }, if (open) WorkItemState.OPEN else WorkItemState.CLOSED,
                    if (open) emptyList() else listOf("type::$type", "theme:$theme"), createdAt = "${LocalDate(2016, 1, 4).plus(number / 4, DateTimeUnit.DAY)}T09:00:00Z")
            }
            val added = items.flatMap { item -> item.labels.map { RecordedEvent(item.number, "${LocalDate.parse(item.createdAt!!.take(10)).plus(3, DateTimeUnit.DAY)}", EventKind.LABEL_ADDED, it, fromTracker = true) } }
            val before = used()
            val (learned, time) = measureTimedValue { suggestions(items, added, profile) }
            val held = (used() - before) / 1_000_000
            println("suggestions on $count work items: $held MB in $time, ${learned.map { it.trial to it.suggested.size }}")
            assertTrue(time < 90.seconds && held < 10, "$held MB in $time")
            assertEquals(listOf(300, 300), learned.map { it.trial.cases })
            var asked = 0
            assertFailsWith<IllegalStateException> { suggestions(items, added, profile) { check(++asked < 100) } }
        }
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
