package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.learning.EndKind
import com.skohscripts.hermes.core.learning.ReleaseEnd
import com.skohscripts.hermes.core.product.ItemRef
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
            Insight(Fact.TOO_MUCH, emptyList(), release = LateRelease(null, title, LocalDate(2027, 2, 1), chance, (1L..left).map { ItemRef(null, it) }.toSet(), date, then = then))
        val holds = Insight(Fact.HOLDS, listOf(item(1)), (2L..10L).map { item(it) })
        val all = listOf(holds, late("A", 31, then = 90), late("B", 20), late("C", 49, then = 53, date = null), late("D", 49, then = 53, date = null, left = 12), late("E", 10, then = 15, date = null))
        assertEquals(listOf("B", "A", "E", "D", null, "C"), byWeight(all).map { it.release?.title })
    }

    /** An insight about #9 whose suggestion takes it out of 0.1, due on 2026-10-01, which would end on that [date] with that [chance] and not on 2026-10-20 with 50 %. */
    private fun leaves(chance: Int, date: LocalDate?, weight: Int = 1, holidays: Set<LocalDate> = emptySet()): Insight {
        fun end(chance: Int, date: LocalDate?) = ReleaseEnd(EndKind.CORRECTED, date, date, chance)
        val out = listOf(item(9))
        val effect = Effect(null, "0.1", LocalDate(2026, 10, 1), setOf(ItemRef(null, 9), ItemRef(null, 10)), out, end(50, LocalDate(2026, 10, 20)), end(chance, date), LocalDate(2026, 9, 1), holidays)
        return Insight(Fact.DONE_ELSEWHERE, (1L..weight).map { item(it) }, effect = effect)
    }

    /**
     * insights R5: a fact whose suggestion changes the chance of its release by 5 points or more comes among the K4, then those that bring its cautious date
     * forward by 2 working days or more, the most first, and the others by their work items; a weekend and a day off do not count.
     */
    @Test
    fun putsTheDatesSecond() {
        val late = Insight(Fact.TOO_MUCH, emptyList(), release = LateRelease(null, "A", LocalDate(2027, 2, 1), 70, setOf(ItemRef(null, 1)), LocalDate(2027, 3, 1)))
        val holds = Insight(Fact.HOLDS, listOf(item(1)), (2L..10L).map { item(it) })
        // 2026-10-20 is a Tuesday: the Friday before is 2 working days earlier, the Monday 1.
        val all = listOf(holds, leaves(54, LocalDate(2026, 10, 16)), leaves(54, LocalDate(2026, 10, 9)), leaves(55, LocalDate(2026, 10, 19)), leaves(54, LocalDate(2026, 10, 19), weight = 12), late)
        assertEquals(listOf(late, all[3], all[2], all[1], all[4], holds), byWeight(all))
        assertEquals(listOf(2, 1), listOf(emptySet(), setOf(LocalDate(2026, 10, 19))).map { leaves(50, LocalDate(2026, 10, 16), holidays = it).effect!!.workingDays })
        assertEquals(listOf(true, true, false), listOf(all[1], all[3], all[4]).map { it.effect!!.counts })
    }

    /** insights R5: a release where nothing would remain ends today, with a chance of 100 %; a date beyond the horizon moves by no day, and a release without a due date has no chance that changes. */
    @Test
    fun weighsAReleaseThatEnds() {
        val one = leaves(50, null).effect!!
        fun said(effect: Effect) = listOf(effect.points, effect.days, effect.workingDays)
        assertEquals(listOf(0, 0, 0), said(one))
        assertEquals(listOf(50, 49, 35), said(one.copy(after = null)))
        assertEquals(listOf(50, 0, 0), said(one.copy(before = one.before.copy(cautious = null), after = null)))
        assertEquals(listOf(0, 49, 35), said(one.copy(before = one.before.copy(chance = null), after = null)))
    }

    /** insights R5: what a suggestion takes out of a release: the one work item that waits for a blocker of a later release, and those that are done elsewhere, by release; nothing for the other facts, which change an order, a link or a label. */
    @Test
    fun saysWhatLeavesItsRelease() {
        fun leaving(one: Insight) = one.leaving.map { (release, items) -> "${release.second}: ${items.joinToString { "${it.ref}" }}" }
        val (soon, later) = "2026-12-30" to "2026-12-31"
        fun waits(vararg numbers: Long) = facts(listOf(item(9, due = later)) + numbers.map { item(it, 9, due = soon) }, TODAY).single { it.fact == Fact.RELEASE_ENDS_BEFORE }
        assertEquals(listOf("Release of $soon: #10"), leaving(waits(10)))
        assertEquals(emptyList(), leaving(waits(10, 11)))
        val done = Insight(Fact.DONE_ELSEWHERE, listOf(item(1, due = soon, tracker = "app"), item(2, due = soon, tracker = "app"), item(3, due = later, tracker = "lib"), item(4, tracker = "lib")), listOf(item(5, closed = "2026-12-01")))
        assertEquals(listOf("Release of $soon: app#1, app#2", "Release of $later: lib#3"), leaving(done))
        for (fact in Fact.entries - Fact.RELEASE_ENDS_BEFORE - Fact.DONE_ELSEWHERE) assertEquals(emptyList(), leaving(Insight(fact, listOf(item(1, due = soon)), listOf(item(2, due = soon)))), "$fact")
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
