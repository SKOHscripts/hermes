package com.skohscripts.hermes.core.forecast

import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkingDaysTest {
    /** forecast R9: the working days and the holidays are those of the shared module of the suite, compiled into core for both targets. */
    @Test
    fun takesTheWorkingDaysFromTheSharedModule() {
        val easterMonday = LocalDate(2026, 4, 6)
        val holidays = Workdays.buildHolidays(2026..2026, "FR", "2026-05-15, not a date")
        assertEquals(12, holidays.size)
        assertTrue(easterMonday in holidays && LocalDate(2026, 5, 15) in holidays)
        assertEquals(emptySet(), Workdays.buildHolidays(2026..2026, null))

        assertTrue(Workdays.isWorkday(LocalDate(2026, 3, 18)))
        assertFalse(Workdays.isWorkday(LocalDate(2026, 3, 21)) || Workdays.isWorkday(easterMonday, holidays))
        // Friday plus one working day is Monday; before Easter Monday, Tuesday.
        assertEquals(LocalDate(2026, 3, 23), Workdays.addBusinessDays(LocalDate(2026, 3, 20), 1))
        assertEquals(LocalDate(2026, 4, 7), Workdays.addBusinessDays(LocalDate(2026, 4, 3), 1, holidays))
        assertEquals(LocalDate(2026, 3, 21), Workdays.addBusinessDays(LocalDate(2026, 3, 21), 0))
        // The first day is not counted, the last one is.
        assertEquals(4, Workdays.businessDaysBetween(LocalDate(2026, 3, 16), LocalDate(2026, 3, 20)))
        assertEquals(0, Workdays.businessDaysBetween(LocalDate(2026, 3, 18), LocalDate(2026, 3, 10)))
    }
}
