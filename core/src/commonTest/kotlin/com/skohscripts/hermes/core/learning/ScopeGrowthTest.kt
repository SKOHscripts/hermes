package com.skohscripts.hermes.core.learning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

class ScopeGrowthTest {
    private val project = BaseProject("https://tracker.example/api/v4", "group/app")
    private val start = LocalDate(2024, 1, 1)

    /** The release [number], ten days after the one before, with a case for each of [cases]: its open work items, all of them, and those added. */
    private fun past(number: Int, vararg cases: Triple<Int, Int, Int>): PastRelease {
        val day = start.plus(10 * number, DateTimeUnit.DAY)
        return PastRelease(project, "$number", day.plus(30, DateTimeUnit.DAY), cases.map { (open, total, added) -> PastCase(day, 28, 42, 28, 30, Standing(open, null, 0), total, added) })
    }

    private val later = LocalDate(2026, 1, 1)

    /**
     * machine-learning R16, R27: the same past gives the same range, on every platform: written here. Without a delivered release,
     * that of the public projects; ten releases that gained nothing bring it down, whatever the number of days each was replayed on.
     * What ended on the day or after, and the release itself, say nothing.
     */
    @Test
    fun learnsWhatWillBeAdded() {
        assertEquals(Additions(1, 9, 45), additions(emptyList(), later, "next", 10))
        assertEquals(additions(emptyList(), later, "next", 3), additions(emptyList(), later, "next", 1))
        assertEquals(additions(emptyList(), later, "next", 81), additions(emptyList(), later, "next", 500))
        val none = (1..10).map { past(it, *Array(it) { Triple(10, 20, 0) }) }
        assertEquals(Additions(0, 0, 16), additions(none, later, "next", 10))
        assertEquals(Additions(1, 9, 45), additions(none, none.first().end, "next", 10))
        assertEquals(Additions(1, 9, 45), additions(none.take(1), later, "1", 10))
    }

    /**
     * machine-learning R11: with 50 cases, the figure is proven when it misses at least 5 % less than the shares of the past and holds
     * 70 % of what happened; otherwise it is refused; under 50, the measure on the public projects stands.
     */
    @Test
    fun goesThroughTheGate() {
        // The same number of additions whatever the release holds, then a share of what it holds.
        fun releases(count: Int, added: (total: Int) -> Int) = (1..count).map { number -> past(number, *Array(2) { (if (number % 2 == 0) 10 else 100).let { Triple(10, it, added(it)) } }) }
        val proven = additionsTrial(releases(30) { 5 })
        assertEquals(listOf(Verdict.PROVEN, 60, 30), listOf(proven.verdict, proven.cases, proven.releases))
        assertTrue(proven.scores!!.run { with < without && low < with - without && with - without < high && closer > 5 } && proven.held <= 30 && proven.inside >= 70, "$proven")
        assertEquals(proven, additionsTrial(releases(30) { 5 }))
        val refused = additionsTrial(releases(30) { it / 2 })
        assertEquals(Verdict.REFUSED, refused.verdict)
        assertTrue(refused.scores!!.closer < 5, "$refused")
        assertEquals(Verdict.REFUSED, proven.copy(inside = 69).verdict)
        assertEquals(listOf(48, 50).map { it to if (it < 50) Verdict.PUBLIC else Verdict.PROVEN }, listOf(24, 25).map { additionsTrial(releases(it) { 5 }).run { cases to verdict } })
        // One long release gives as many cases, and one opinion.
        assertEquals(listOf(9 to Verdict.PUBLIC, 10 to Verdict.PROVEN), listOf(9, 10).map { it to proven.copy(releases = it).verdict })
        assertEquals(Trial(0, 0, 0, 0, null) to Verdict.PUBLIC, additionsTrial(emptyList()).let { it to it.verdict })
        // The last 300 cases, by whole releases.
        assertEquals(300 to 150, additionsTrial(releases(160) { 5 }).run { cases to releases })
    }

    /** machine-learning R13: from 30 releases on, one range a release, the ranges once shown are reliable when 70 to 90 % of them held. */
    @Test
    fun judgesTheRangesOnceShown() {
        fun shown(releases: Int, held: Int) = (1..releases).map { Shown("$it", start.plus(it, DateTimeUnit.DAY), Additions(1, 2, 3), if (it <= held) 3 else 4) }
        assertNull(settled(shown(29, 23)))
        assertEquals(listOf(20 to false, 21 to true, 27 to true, 28 to false), listOf(20, 21, 27, 28).map { held -> settled(shown(30, held))!!.let { it.held to it.reliable } })
        // The last 50 releases, and the middle range of each.
        assertEquals(Settled(30, 50), settled(shown(70, 50)))
        val days = shown(30, 30).flatMap { one -> listOf(one.copy(added = 9), one.copy(day = one.day.plus(1, DateTimeUnit.DAY)), one.copy(day = one.day.plus(2, DateTimeUnit.DAY), added = 9)) }
        assertEquals(30, settled(days)!!.held)
        assertFalse(settled(days)!!.reliable)
    }
}
