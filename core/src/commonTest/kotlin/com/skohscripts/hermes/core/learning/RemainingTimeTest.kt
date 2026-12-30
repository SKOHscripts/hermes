package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FlowItem
import kotlin.math.ln
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class RemainingTimeTest {
    private val today = LocalDate(2026, 3, 1).toEpochDays()

    private fun curve(stays: List<Stay>, day: Long = today) = StayCurve(stays, day, PUBLIC_LEAVING)

    /** [count] stays of [days] days that ended lately, one a day. */
    private fun ended(count: Int, days: Int) = (1..count).map { Stay(it.toLong(), today - it - days, today - it) }

    /**
     * machine-learning R17, R20: a stay goes from the day a work item entered a state to the day it left it or was closed, whatever the case of
     * the state; the time until the closing starts again when it is opened again. What is still there has no end; an entry that is not
     * known, and a stay that ended on its first day, are left out.
     */
    @Test
    fun readsTheStays() {
        fun event(number: Long, day: Int, kind: EventKind, value: String = "") = RecordedEvent(number, "2026-01-${"$day".padStart(2, '0')}", kind, value)
        fun day(day: Int) = LocalDate(2026, 1, day).toEpochDays()
        fun item(number: Long, closed: Int? = null) = FlowItem(number, closed == null, closed?.let { "2026-01-${it}T10:00:00Z" }, createdAt = "2026-01-02T08:00:00Z")
        val read = stays(
            listOf(item(1), item(2, closed = 20), item(3), item(4, closed = 25), item(5)),
            listOf(
                event(1, 5, EventKind.STATE_ENTERED, "Doing"), event(1, 9, EventKind.STATE_LEFT, "doing"), event(1, 9, EventKind.STATE_ENTERED, "Review"),
                // Closed in its state, then a second state that it never left.
                event(2, 5, EventKind.STATE_ENTERED, "doing"), event(2, 6, EventKind.STATE_ENTERED, "Review"), event(2, 20, EventKind.CLOSED),
                // Opened again with the label it kept: no new stay in the state.
                event(3, 5, EventKind.STATE_ENTERED, "doing"), event(3, 10, EventKind.CLOSED), event(3, 15, EventKind.REOPENED),
                // An entry that is not known, a stay of no day, and a closing without an event.
                event(4, 8, EventKind.STATE_LEFT, "doing"), event(4, 9, EventKind.STATE_ENTERED, "review"), event(4, 9, EventKind.STATE_LEFT, "review"),
            ),
        )
        assertEquals(setOf("doing", "review"), read.states.keys)
        assertEquals(listOf(Stay(1, day(5), day(9)), Stay(2, day(5), day(20)), Stay(3, day(5), day(10))), read.states["doing"])
        assertEquals(listOf(Stay(1, day(9)), Stay(2, day(6), day(20))), read.states["review"])
        assertEquals(listOf(Stay(1, day(2)), Stay(2, day(2), day(20)), Stay(3, day(2), day(10)), Stay(3, day(15)), Stay(4, day(2), day(25)), Stay(5, day(2))), read.closing)
    }

    /** machine-learning R16, R20: stays that all last 10 days give it exactly, less the age; beyond it, only what public projects did is known, and what remains is longer. */
    @Test
    fun givesAConstantStay() {
        val curve = curve(ended(200, 10))
        assertEquals(200, curve.ended)
        assertEquals(listOf(Remaining(10, 10), Remaining(6, 6), Remaining(1, 1)), listOf(0, 4, 9).map(curve::remaining))
        assertEquals(Remaining(49, null, "review"), curve.remaining(10, "review"))
        // The public stays alone: written here, the same on every platform.
        assertEquals(Remaining(6, 137), curve(emptyList()).remaining(0))
    }

    /** machine-learning R20: stays drawn with one chance in 20 to end each day give the percentiles of that law, 14 and 37 days, whatever the age, within 2 days: 5,000 draws leave 1 day of error, and the public stays weigh 10. */
    @Test
    fun convergesOnAKnownLaw() {
        val random = Random(1234)
        val drawn = (1..5_000).map { number -> (today - random.nextLong(200, 700)).let { start -> (start + 1 + (ln(1 - random.nextDouble()) / ln(0.95)).toLong()).let { Stay(number.toLong(), start, it.takeIf { end -> end <= today }) } } }
        for (age in listOf(0, 5, 20)) {
            val remaining = curve(drawn).remaining(age)
            assertTrue(remaining.first!! in 12..16 && remaining.second!! in 35..39, "$remaining at $age days")
        }
    }

    /** machine-learning R15, R17, R20: what is still there counts up to today, and makes what remains longer; a stay older than two years says nothing of its first days; what happens after the day is not read. */
    @Test
    fun countsWhatIsStillThere() {
        val past = ended(20, 10)
        val waiting = (1..20L).map { Stay(100 + it, today - 60) }
        assertEquals(listOf(10, 11), listOf(past, past + waiting).map { curve(it).remaining(0).first })
        assertEquals(listOf(Remaining(1, 63), Remaining(28, null)), listOf(past, past + waiting).map { curve(it).remaining(9) })
        val old = curve((1..50L).map { Stay(it, today - 800, today - 780) })
        assertEquals(curve(emptyList()).remaining(0) to 0, old.remaining(0) to old.ended)
        assertEquals(listOf(1, 0), listOf(Stay(1, today - 800, today - 720), Stay(1, today - 5, today - 5)).map { curve(listOf(it)).ended })
        assertEquals(curve(emptyList()).remaining(0), curve(past, today - 60).remaining(0))
        assertEquals(0, curve(past, today - 60).ended)
    }

    /** machine-learning R20: a closing is said when it is near, a state always. */
    @Test
    fun saysAClosingThatIsNear() {
        assertEquals(listOf(true, false, false), listOf(Remaining(60, null), Remaining(61, 90), Remaining(null, null)).map { it.shown })
        assertTrue(Remaining(null, null, "review").shown)
    }

    /** [count] work items that entered a state one after the other over the last three years, the time each spends there read in [days]. */
    private fun lived(count: Int, days: (Int) -> Int) = (0 until count).map { number -> (today - 1_100 + number * 1_000L / count).let { start -> (start + days(number)).let { Stay(number.toLong(), start, it.takeIf { end -> end <= today }) } } }

    /**
     * machine-learning R11: on 50 cases of 10 work items, the days are proven when they miss at least 5 % less than the best simple count,
     * and the second one held 70 % of the time; under them, the measure on the public projects stands.
     */
    @Test
    fun goesThroughTheGate() {
        // Half leave within days, the others stay for months: the age tells them apart, and no simple count reads it.
        val proven = leavingTrial(Stays(mapOf("review" to lived(400) { if (it % 2 == 0) 5 else 120 }), emptyList()), today)
        assertEquals(Verdict.PROVEN, proven.verdict, "$proven")
        assertTrue(proven.items <= 300 && proven.cases > 300 && proven.scores!!.run { low < with - without && with - without < high && closer >= 5 }, "$proven")
        assertEquals(proven, leavingTrial(Stays(mapOf("review" to lived(400) { if (it % 2 == 0) 5 else 120 }), emptyList()), today))
        assertEquals(listOf(Verdict.REFUSED, Verdict.PROVEN, Verdict.PUBLIC, Verdict.PUBLIC), listOf(proven.copy(second = 69), proven.copy(second = null), proven.copy(cases = 49), proven.copy(items = 9)).map { it.verdict })
        // Work items that never leave: "always more than 180 days" is right, and nothing beats it.
        val stuck = leavingTrial(Stays(mapOf("idea" to lived(60) { if (it < 3) 5 else 5_000 }), emptyList()), today)
        assertEquals(Verdict.REFUSED, stuck.verdict, "$stuck")
        assertEquals(StayTrial(0, 0, null, null, null) to Verdict.PUBLIC, closingTrial(Stays(emptyMap(), emptyList()), today).let { it to it.verdict })
    }

    /** machine-learning R11, R20: the closing is judged on the cases that a page would say, and what is not known yet is no case. */
    @Test
    fun judgesWhatAPageWouldSay() {
        val slow = (1..200L).map { Stay(it, today - 1_500, today - it * 5) }
        assertEquals(0, closingTrial(Stays(emptyMap(), slow), today).cases)
        assertTrue(leavingTrial(Stays(mapOf("idea" to slow), emptyList()), today).cases > 0)
        assertEquals(0, leavingTrial(Stays(mapOf("review" to ended(100, 10)), emptyList()), today).cases)
    }

    /** machine-learning R19: what a page said is judged on the second day it gave, or 180 days later, whether the work item has moved or not. */
    @Test
    fun judgesWhatWasSaidOnItsDay() {
        val said = today - 40
        fun became(remaining: Remaining, end: Long?) = outcome(remaining, said, listOf(Stay(1, said - 100, said - 50), Stay(1, said - 5, end)), today)
        assertEquals("10", became(Remaining(5, 40), said + 10))
        assertNull(became(Remaining(5, 41), said + 10))
        assertEquals(NOT_YET, became(Remaining(5, 20), said + 21))
        assertEquals(NOT_YET, became(Remaining(5, 20), null))
        assertNull(became(Remaining(5, null), said + 10))
        assertEquals("0", became(Remaining(5, 20), said))
        assertNull(outcome(Remaining(5, 20), said, emptyList(), today))
        assertNotNull(outcome(Remaining(5, null), today - AHEAD, listOf(Stay(1, today - 300)), today))
    }

    /** One work item a day over [days] days: nine in ten are closed after 5 days, the others [late] days later. */
    private fun requests(days: Int, late: Int) = Stays(emptyMap(), (0 until days).map { age -> (today - age).let { start -> Stay(age.toLong(), start, (start + if (age % 10 == 0) late else 5).takeIf { it <= today }) } })

    /** machine-learning R71: a word is said of a work item when 20 in 100 at most of those as old as it were closed within its days, by what is known on the day. */
    @Test
    fun saysNotBefore() {
        val curve = StayCurve(requests(1_200, 1_000).closing, today, PUBLIC_CLOSING)
        assertEquals(listOf(false, true, false), listOf(0, 300, 850).map { saysNotBefore(curve.goesOn(it, 180)) })
        assertEquals(true, saysNotBefore(curve.goesOn(850, 90)))
        assertEquals(listOf(true, false), listOf(0.8, 0.79).map(::saysNotBefore))
    }

    /** machine-learning R71: a word holds where it was right 80 times in 100, over 100 cases of 30 work items, on the days since the 500th closing whose outcome is known. */
    @Test
    fun judgesAWordOnThePast() {
        val (six, three) = notBeforeTrials(requests(1_200, 5_000), today)
        assertEquals(listOf(NotBefore.SIX_MONTHS to 100, NotBefore.THREE_MONTHS to 100), listOf(six, three).map { it.word to it.right })
        assertTrue(six.holds && three.holds && six.cases > 500 && three.cases > six.cases, "$six $three")
        // The same days judge it until the next one, 28 days later.
        val day = (today - 180).let { it - it % 28 } + 180 - 28
        assertEquals(listOf(true, false), listOf(27, 28).map { notBeforeTrials(requests(1_200, 5_000), day + it).first() == notBeforeTrials(requests(1_200, 5_000), day).first() })
        assertEquals(listOf(true, false, false, false), listOf(six.copy(cases = 100, items = 30, right = 80), six.copy(cases = 99), six.copy(items = 29), six.copy(right = 79)).map { it.holds })
        assertEquals(listOf(0 to null, 0 to null), notBeforeTrials(requests(600, 5_000), today).map { it.cases to it.right })
        // All that waited was closed on one day, half a year ago: the word had been wrong.
        val swept = requests(1_200, 5_000).closing.map { if (it.end == null && it.start < today - 200) it.copy(end = today - 200) else it }
        val wrong = notBeforeTrials(Stays(emptyMap(), swept), today).first()
        assertTrue(wrong.enough && !wrong.holds, "$wrong")
    }
}
