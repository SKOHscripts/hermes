package com.skohscripts.hermes.core.insights

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.datetime.LocalDate

class SignsTest {
    private val late = LateRelease(null, "1.4.0", LocalDate(2027, 2, 15), 31, (1L..12L).toSet(), LocalDate(2027, 3, 20), "1.5.0")

    /** What K4 moves out of the release where these work items are [left], and what its chance becomes, each one that leaves adding [points] to 31 %. */
    private fun moved(left: List<InsightItem>, points: Int) = holdsTooMuch(late, left) { minOf(100, 31 + points * it.size) }.let { one -> one.others.map { it.ref.number } to assertNotNull(one.release).let { it.spare to it.then } }

    /**
     * insights R18: K4 takes the fewest work items that bring the chance to 85 %, from the end of the order of "To do", and leaves those that
     * another one of the release waits for; half of the work at least stays.
     */
    @Test
    fun movesTheFewestWorkItems() {
        val left = (1L..12L).map { item(it) }
        assertEquals(listOf(9L, 10, 11, 12) to (4 to 87), moved(left, 14))
        assertEquals(listOf(10L, 11, 12) to (3 to 85), moved(left, 18))
        assertEquals(listOf(12L) to (1 to 100), moved(left, 99))
        // #10 waits for #12, and #9 for a work item of another release.
        assertEquals(listOf(8L, 9, 10, 11) to (4 to 87), moved(left.map { if (it.ref.number == 10L) item(10, 12) else if (it.ref.number == 9L) item(9, 99) else it }, 14))
        assertEquals(listOf(7L, 8, 9, 10, 11, 12) to (6 to 85), moved(left, 9))
    }

    /** insights R18: when half of the work out does not bring the chance to 85 %, K4 moves none, and says what it would bring. */
    @Test
    fun movesNothingWhenItIsNotEnough() {
        val left = (1L..12L).map { item(it) }
        assertEquals(emptyList<Long>() to (6 to 79), moved(left, 8))
        // Each one holds the next, but for the last.
        assertEquals(emptyList<Long>() to (1 to 61), moved(left.map { if (it.ref.number == 1L) it else item(it.ref.number, it.ref.number - 1) }, 30))
        assertEquals(emptyList<Long>() to (0 to 31), moved(listOf(item(1)), 99))
    }
}
