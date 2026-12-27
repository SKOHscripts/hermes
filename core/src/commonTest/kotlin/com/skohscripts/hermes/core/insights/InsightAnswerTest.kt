package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.insights.InsightAnswer.AGAIN
import com.skohscripts.hermes.core.insights.InsightAnswer.APPLIED
import com.skohscripts.hermes.core.insights.InsightAnswer.LATER
import com.skohscripts.hermes.core.insights.InsightAnswer.USELESS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InsightAnswerTest {
    private fun answer(answer: InsightAnswer, kind: InsightKind = InsightKind.K1) = Answered(kind, "HOLDS #8", answer, "2026-12-01", figure = 4)

    /** insights R11: "Later" puts an insight aside for 4 weeks, whatever its figure becomes; a suggestion applied puts nothing aside. */
    @Test
    fun comesBackAfterFourWeeks() {
        assertTrue(answer(LATER).putsAside(4, "2026-12-01"))
        assertTrue(answer(LATER).putsAside(40, "2026-12-28"))
        assertFalse(answer(LATER).putsAside(4, "2026-12-29"))
        assertFalse(answer(APPLIED).putsAside(4, "2026-12-01"))
    }

    /** insights R11: "Not useful" puts an insight aside for good, until its figure has grown by half. */
    @Test
    fun neverRepeatsADismissal() {
        assertTrue(answer(USELESS).putsAside(4, "2026-12-01"))
        assertTrue(answer(USELESS).putsAside(5, "2036-12-01"))
        assertFalse(answer(USELESS).putsAside(6, "2026-12-02"))
        // Half of 3 is not a whole number: 4 is a third more, 5 is more than half.
        assertTrue(answer(USELESS).copy(figure = 3).putsAside(4, "2026-12-02"))
        assertFalse(answer(USELESS).copy(figure = 3).putsAside(5, "2026-12-02"))
    }

    /** insights R12: a kind is rarely followed when fewer than 4 of its last 20 answers applied it; not before 20, and "Show again" starts again. */
    @Test
    fun foldsAKindRarelyFollowed() {
        fun answers(applied: Int, other: Int) = List(applied) { answer(APPLIED) } + List(other) { answer(if (it % 2 == 0) LATER else USELESS) }
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(0, 19)))
        assertEquals(0, rarelyFollowed(InsightKind.K1, answers(0, 20)))
        assertEquals(3, rarelyFollowed(InsightKind.K1, answers(3, 17)))
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(4, 16)))
        // The last 20 only, those of the kind only.
        assertEquals(0, rarelyFollowed(InsightKind.K1, answers(4, 20)))
        assertEquals(null, rarelyFollowed(InsightKind.K2, answers(0, 20)))
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(0, 10) + List(10) { answer(LATER, InsightKind.K2) }))
        // Shown again, it is folded again after 20 more.
        assertEquals(null, rarelyFollowed(InsightKind.K1, answers(0, 20) + answer(AGAIN) + answers(0, 19)))
        assertEquals(0, rarelyFollowed(InsightKind.K1, answers(0, 20) + answer(AGAIN) + answers(0, 20)))
    }
}
