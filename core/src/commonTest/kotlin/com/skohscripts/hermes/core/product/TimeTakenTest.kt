package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals

class TimeTakenTest {
    /** What is said of work items closed after that many days, with two open ones beside them. */
    private fun told(vararg days: Int) = timeTaken(
        days.map { WorkItem(1, "", WorkItemState.CLOSED, "", createdAt = "2025-01-01T08:00:00Z", closedAt = "${LocalDate(2025, 1, 1).plus(it, DateTimeUnit.DAY)}T08:00:00Z") } +
            List(2) { WorkItem(2, "", WorkItemState.OPEN, "", createdAt = "2025-01-01T08:00:00Z") },
    )

    /** machine-learning R30: the sentence holds the shortest time of four closed ones in five, in days, weeks or months, and counts those that its rounded bounds hold; nothing under three closed ones, the open ones not counted. */
    @Test
    fun saysHowLongMostTook() {
        assertEquals(TimeTaken(4, 5, 3, 9, TimeUnit.WEEKS), told(400, 25, 62, 40, 21))
        assertEquals(TimeTaken(3, 3, 1, 5, TimeUnit.DAYS), told(1, 5, 3))
        assertEquals(TimeTaken(8, 10, 2, 13, TimeUnit.MONTHS), told(60, 390, 100, 120, 150, 180, 200, 250, 1_000, 2_000))
        // Rounded, the bounds hold the fifth one too.
        assertEquals(TimeTaken(5, 5, 2, 4, TimeUnit.WEEKS), told(15, 20, 22, 26, 28))
        assertEquals(TimeTaken(3, 3, 0, 1, TimeUnit.DAYS), told(0, 0, 0))
        assertEquals(null, told(3, 4))
    }
}
