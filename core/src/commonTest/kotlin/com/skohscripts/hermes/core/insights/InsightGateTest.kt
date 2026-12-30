package com.skohscripts.hermes.core.insights

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InsightGateTest {
    private val public = Reliability(Right(75, 100), Right(30, 100))

    /** As many past cases as those that were right and wrong with the sign, then without it. */
    private fun past(right: Int, wrong: Int, rightWithout: Int, wrongWithout: Int) =
        listOf(Triple(right, true, true), Triple(wrong, true, false), Triple(rightWithout, false, true), Triple(wrongWithout, false, false)).flatMap { (count, sign, came) -> List(count) { Replay(sign, came) } }

    /** insights R7: a kind passes when it was right once in two or more, and more often than its control beyond chance, as the measures of the public projects do. */
    @Test
    fun hidesASignNoBetterThanItsControl() {
        fun passes(right: Int, wrong: Int, rightWithout: Int, wrongWithout: Int) = reliability(past(right, wrong, rightWithout, wrongWithout), public).passes
        assertTrue(passes(31, 9, 14, 26))
        assertFalse(passes(31, 9, 31, 9))
        // More often than without the sign, and not beyond chance: 15 of 25 for 11 of 25.
        assertFalse(passes(15, 10, 11, 14))
        // Far above its control, and wrong more than once in two.
        assertFalse(passes(19, 21, 1, 39))
        assertTrue(passes(20, 20, 1, 39))
        assertTrue(public.passes && publicLate(40).passes)
    }

    /** insights R8: under 20 cases with the sign, the public measures speak, the control included; from 20 on, those of the project, whose control needs 20 cases too. */
    @Test
    fun saysThePublicMeasure() {
        assertEquals(public, reliability(emptyList(), public))
        assertEquals(public, reliability(past(1, 18, 40, 0), public))
        assertEquals(Reliability(Right(18, 20), Right(30, 100), signHere = true), reliability(past(18, 2, 5, 14), public))
        assertEquals(Reliability(Right(18, 20), Right(5, 20), signHere = true, controlHere = true), reliability(past(18, 2, 5, 15), public))
        // A backlog that always grows has no case without the sign: its kind is not hidden for that.
        assertTrue(reliability(past(38, 2, 0, 0), public).passes)
    }
}
