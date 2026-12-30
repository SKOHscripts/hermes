package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.SimilarWork
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** Words as a language has them: a few are everywhere, most are rare. */
private class Language(private val random: Random) {
    private val syllables = "ba be bi do da fa go ka lo lu ma mi na po ra re ri sa se ta te ti va vi plan mor vex tril".split(" ")
    val vocabulary = List(6_000) { List(random.nextInt(2, 5)) { syllables.random(random) }.joinToString("") }

    fun word() = vocabulary[(vocabulary.size * random.nextDouble().pow(3)).toInt()]
}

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
     * 300 past cases each and suggested in under 90 s, and hold less than 10 MB; a training that is stopped stops at once. So does that of the texts (R60), under 90 s for 1,000.
     */
    @Test
    fun trainsTheSuggestionsOfTenThousandWorkItems() {
        val random = Random(1234)
        val language = Language(random)
        val vocabulary = language.vocabulary
        val profile = parseProfile("""{"name": "budget", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://tracker.example/api/v4", "project": "group/app"},
            "dependencies": {"themes": {"prefix": "theme:", "separator": ":"}}, "categorisation": {"criteria": ["Type=type::", "Theme=theme:"]}}""")
        for (count in listOf(2_000, 10_000)) {
            val items = (1..count).map { number ->
                val (type, theme) = random.nextInt(5) to random.nextInt(30)
                val text = List(150) { if (it % 12 == 0) vocabulary[5_000 + type * 10 + random.nextInt(10)] else if (it % 12 == 1) vocabulary[5_100 + theme * 10 + random.nextInt(10)] else language.word() }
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

            // machine-learning R60: the texts of 1,000 work items, their comments and their links are learned, and judged, in under 90 s; a training that is stopped stops at once.
            if (count > 2_000) continue
            val read = items.take(1_000)
            val comments = read.associate { it.number to toRead(List(4) { index -> RecordedComment(it.createdAt!!, it.description.lines().drop(index).take(3).joinToString(" ")) }, OwnWriting()) }
            val links = read.drop(150).map { DatedLink(it.number, it.number - 150, it.createdAt!!.take(10)) }
            val (texts, reading) = measureTimedValue { trainTexts(read, added, comments, links, profile)!! }
            println("texts of ${read.size} work items: ${texts.vectors.seeds.size} words in $reading, ${texts.trials.report()}")
            assertTrue(reading < 90.seconds, "$reading")
            asked = 0
            assertFailsWith<IllegalStateException> { trainTexts(read, added, comments, links, profile) { check(++asked < 5_000) } }
        }
    }

    /**
     * machine-learning R30: among 10,000 work items of some 150 words, a search answers in under 300 ms, and what it keeps from one change of the cache to the
     * next is read in under 60 s, in under 5 s when no text has changed, and holds less than 100 MB; among them, those of one title out of 2,000 are told apart as fast.
     */
    @Test
    fun searchesAmongTenThousandWorkItems() {
        fun items() = Language(Random(1234)).let { language ->
            (1L..10_000L).associate { number ->
                val title = if (number % 5 == 0L) "Plan of the week ahead" else List(7) { language.word() }.joinToString(" ")
                ItemRef(null, number) to WorkItem(
                    number, title, if (number % 4 == 0L) WorkItemState.OPEN else WorkItemState.CLOSED, "", List(12) { List(12) { language.word() }.joinToString(" ") }.joinToString("\n"),
                    createdAt = "${LocalDate(2016, 1, 4).plus((number / 4).toInt(), DateTimeUnit.DAY)}T09:00:00Z", closedAt = if (number % 4 == 0L) null else "2026-01-01T09:00:00Z",
                )
            }
        }
        val before = used()
        // Their work items are counted too: HERMES reads them for it.
        val (similar, reading) = items().let { measureTimedValue { SimilarWork(it) } }
        val held = (used() - before) / 1_000_000
        val searches = (1L..20L).map { measureTimedValue { similar.closestIn(null, ItemRef(null, it * 500)) } }
        assertTrue(searches.all { it.value.size == 5 })
        val slowest = searches.drop(5).maxOf { it.duration }
        val (edited, again) = items().mapValues { it.value.copy(labels = listOf("bug")) }.let { measureTimedValue { SimilarWork(it, similar) } }
        assertSame(similar.texts, edited.texts)
        println("similar work among 10,000 work items: read in $reading, $again after an edit, $held MB, ${similar.sameTitles.size} of the same title, then $slowest at most, ${searches.first().duration} the first time")
        assertTrue(reading < 60.seconds && again < 5.seconds && held < 100 && slowest < 300.milliseconds, "$held MB in $reading, $again after an edit, then $slowest")
    }

    /** machine-learning R18, R20: the time that remains, with the word on the closing (R71), is trained on 100,000 work items that went through four states in under 20 s, and given for 10,000 open ones in under 1 s. */
    @Test
    fun trainsTheTimeThatRemains() {
        val today = LocalDate(2026, 3, 1).toEpochDays()
        fun of(state: Int) = (0 until 100_000).map { item -> (today - 3_000 + item * 3_000L / 100_000 + state * 5).let { start -> (start + 1 + item * 7 % (if (item % 10 == 0) 400 else 20)).let { Stay(item.toLong(), start, it.takeIf { end -> end <= today }) } } }
        val stays = Stays((1..4).associate { "state $it" to of(it) }, of(0))
        val (trials, time) = measureTimedValue { Triple(leavingTrial(stays, today), closingTrial(stays, today), notBeforeTrials(stays, today)) }
        assertTrue(trials.first.items in 1..300 && time < 20.seconds, "$trials in $time")
        val (given, reading) = measureTimedValue { stays.states.getValue("state 1").let { StayCurve(it, today, PUBLIC_LEAVING) }.let { curve -> (0 until 10_000).map { curve.remaining(it % 700) } } }
        assertTrue(given.size == 10_000 && reading < 1.seconds, "$reading")
        println("time that remains of 100,000 work items: $time, then $reading for 10,000 open ones")
    }
}
