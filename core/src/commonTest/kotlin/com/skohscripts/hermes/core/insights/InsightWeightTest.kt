package com.skohscripts.hermes.core.insights

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

class InsightWeightTest {
    private val items = listOf(
        // A circle of two, a blocker put off that one waits for, another in the second tracker, a holder of three.
        item(1, 2, tracker = "app"), item(2, 1, tracker = "app"),
        item(3, tracker = "app", postponed = "deferred"), item(4, 3, tracker = "app"),
        item(5, tracker = "app"), item(6, 5, tracker = "app"), item(7, 5, tracker = "app"), item(8, 7, tracker = "app"),
        item(9, tracker = "app", due = "2026-12-31"), item(10, 9, tracker = "app", due = "2026-12-30"),
        item(1, tracker = "lib", postponed = "later"), item(2, 1, tracker = "lib"),
    )

    /** insights R5: the insights come by the number of open work items they concern, then by kind and fact, then by tracker and number. */
    @Test
    fun ordersByWhatItChanges() = assertEquals(
        listOf("HOLDS app#5: app#6,app#7,app#8", "CIRCLE app#1,app#2: ", "RELEASE_ENDS_BEFORE app#9: app#10", "BLOCKER_POSTPONED app#3: app#4", "BLOCKER_POSTPONED lib#1: lib#2"),
        said(items),
    )

    /**
     * insights R5: what changes the chance of a release by 5 points or more comes first, the largest change first, whatever the number of
     * work items of the others: that of its cautious date is 85 %. Less than that, it weighs what remains in the release.
     */
    @Test
    fun putsTheChancesFirst() {
        fun late(title: String, chance: Int, then: Int = chance, date: LocalDate? = LocalDate(2027, 3, 1), left: Int = 6) =
            Insight(Fact.TOO_MUCH, emptyList(), release = LateRelease(null, title, LocalDate(2027, 2, 1), chance, (1L..left).toSet(), date, then = then))
        val holds = Insight(Fact.HOLDS, listOf(item(1)), (2L..10L).map { item(it) })
        val all = listOf(holds, late("A", 31, then = 90), late("B", 20), late("C", 49, then = 53, date = null), late("D", 49, then = 53, date = null, left = 12), late("E", 10, then = 15, date = null))
        assertEquals(listOf("B", "A", "E", "D", null, "C"), byWeight(all).map { it.release?.title })
    }

    /** insights R5: of the subjects that rise, the heaviest alone has the place of its weight, and the next ones come after everything else, so that they do not push the facts out of the page; so do those that take longer. */
    @Test
    fun saysOneSubjectBeforeTheRest() {
        fun subject(name: String) = InsightSubject(themeKey(name), name, name, theme = true)
        fun rise(name: String, count: Int) = Insight(Fact.RISES, emptyList(), trend = Rise(mapOf(null to count), subject(name), count, 1.0, emptyList()))
        fun slow(name: String, open: Int) = Insight(Fact.SLOW, emptyList(), trend = Slow(mapOf(null to 10), subject(name), 2, 20, 90, 100, open))
        val holds = Insight(Fact.HOLDS, listOf(item(1)), (2L..5L).map { item(it) })
        val grows = Insight(Fact.GROWS, emptyList(), trend = Growth(mapOf(null to 7), 20, 13, 40, emptyList()))
        assertEquals(listOf("api", "login", null, null, "admin", "export"), byWeight(listOf(rise("export", 5), rise("login", 9), holds, slow("api", 30), slow("admin", 8), grows)).map { it.trend?.subject?.name })
    }

    /** insights R5: the same work items on the same day give the same insights, in the same order. */
    @Test
    fun isReproducible() = assertEquals(facts(items, TODAY), facts(items.map { it.copy() }, TODAY))
}
