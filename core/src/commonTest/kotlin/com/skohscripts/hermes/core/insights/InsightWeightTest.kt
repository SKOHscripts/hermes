package com.skohscripts.hermes.core.insights

import kotlin.test.Test
import kotlin.test.assertEquals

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

    /** insights R5: the same work items on the same day give the same insights, in the same order. */
    @Test
    fun isReproducible() = assertEquals(facts(items, TODAY), facts(items.map { it.copy() }, TODAY))
}
