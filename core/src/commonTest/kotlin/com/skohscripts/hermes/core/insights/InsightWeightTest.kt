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

    /** insights R5: the same work items on the same day give the same insights, in the same order. */
    @Test
    fun isReproducible() = assertEquals(facts(items, TODAY), facts(items.map { it.copy() }, TODAY))
}
