package com.skohscripts.hermes.core.learning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CopyRulesTest {
    // 2026-03-02 is a Monday: the copies of four weeks, one each working day, the last week stopping on Wednesday.
    private val march = listOf(
        "2026-03-03", "2026-03-04", "2026-03-05", "2026-03-06",
        "2026-03-09", "2026-03-10", "2026-03-11", "2026-03-12", "2026-03-13",
        "2026-03-16", "2026-03-17", "2026-03-18", "2026-03-19", "2026-03-20",
        "2026-03-23", "2026-03-24", "2026-03-25",
    )

    /**
     * machine-learning R42: the copies kept are those of the last days that have one and the first copy of each of
     * the last weeks that have one, a week starting on Monday; days and weeks without a copy do not count, so that
     * a month without a refresh takes no copy away.
     */
    @Test
    fun keepsTheLastDaysAndTheFirstCopyOfEachWeek() {
        assertEquals(
            setOf("2026-03-03", "2026-03-09", "2026-03-16", "2026-03-23", "2026-03-17", "2026-03-18", "2026-03-19", "2026-03-20", "2026-03-24", "2026-03-25"),
            copiesToKeep(march, keepDays = 7, keepWeeks = 4),
        )
        // The order in which the copies are listed changes nothing, nor a day listed twice.
        assertEquals(copiesToKeep(march, 7, 4), copiesToKeep(march.reversed() + "2026-03-25", 7, 4))
        // A refresh five weeks later: the days in between have no copy, and the older copies are still eleven at most.
        val later = march + "2026-04-29"
        assertEquals(
            setOf("2026-03-09", "2026-03-16", "2026-03-23", "2026-04-29", "2026-03-18", "2026-03-19", "2026-03-20", "2026-03-24", "2026-03-25"),
            copiesToKeep(later, 7, 4),
        )
        assertEquals(setOf("2026-03-24", "2026-03-25"), copiesToKeep(march, keepDays = 2, keepWeeks = 0))
        assertEquals(setOf("2026-03-16", "2026-03-23"), copiesToKeep(march, keepDays = 0, keepWeeks = 2))
        assertEquals(emptySet(), copiesToKeep(march, 0, 0))
        assertEquals(emptySet(), copiesToKeep(emptyList(), 7, 4))
        // A Sunday belongs to the week of the Monday before it.
        assertEquals(setOf("2026-03-08", "2026-03-09"), copiesToKeep(listOf("2026-03-08", "2026-03-09", "2026-03-10"), 0, 4))
    }

    /** machine-learning R42: a day has one copy, and a copy that would be deleted at once is not written. */
    @Test
    fun writesNoCopyThatItWouldNotKeep() {
        assertTrue(copyIsDue(march, "2026-03-26", 7, 4))
        assertTrue(copyIsDue(emptyList(), "2026-03-26", 7, 4))
        assertFalse(copyIsDue(march, "2026-03-25", 7, 4), "the day has its copy")
        // With the weeks alone, the first copy of a week is written, and no other.
        assertFalse(copyIsDue(march, "2026-03-26", 0, 4))
        assertTrue(copyIsDue(march, "2026-03-30", 0, 4))
        assertFalse(copyIsDue(march, "2026-03-26", 0, 0), "no copy asked")
    }
}
