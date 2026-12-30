package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.Queue
import com.skohscripts.hermes.core.queues.QueueRules
import com.skohscripts.wip.forecast.Survival
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class LoadRulesTest {
    /** A Monday. */
    private val today = LocalDate(2026, 3, 2)
    private val days = LoadDays(4, today, emptySet())

    /** A stay that always lasts [days] days, and one that never ends. */
    private fun lasts(days: Int) = DoubleArray(29) { if (it < days) 1.0 else 0.0 }
    private val endless = DoubleArray(29) { 1.0 }

    /**
     * machine-learning R16, R33: the weeks start today, without the week-ends nor the holidays; the stays are added one after the other, each cut by
     * the window, and turned into working days; the same stays give the same load. A new stay is that of the curve at the age of 0.
     */
    @Test
    fun addsOrdinaryStays() {
        assertEquals(listOf(28 to 20, 7 to 5, 28 to 18), listOf(days, LoadDays(1, today, emptySet()), LoadDays(4, today, setOf(today, LocalDate(2026, 3, 29), LocalDate(2026, 3, 27)))).map { it.days to it.working })
        assertEquals(Load(0, 0, 0), load(emptyList(), days))
        assertEquals(Load(5, 5, 5), load(listOf(lasts(7)), days))
        assertEquals(Load(15, 15, 15), load(List(3) { lasts(7) }, days))
        assertEquals(Load(40, 40, 40), load(List(2) { endless }, days))
        // One chance in two to last a week, else more than the window: 2 weeks, 5 weeks or 8 weeks for two of them.
        val even = DoubleArray(29) { if (it < 7) 1.0 else 0.5 }
        assertEquals(Load(10, 25, 40), load(List(2) { even }, days))
        assertEquals(load(List(30) { even }, days), load(List(30) { even }, days))

        val curve = StayCurve((1..200L).map { Stay(it, today.toEpochDays() - it - 10, today.toEpochDays() - it) }, today.toEpochDays(), PUBLIC_LEAVING)
        val lasting = curve.lasting(28)
        assertEquals(29 to 1.0, lasting.size to lasting[0])
        assertTrue(lasting[9] > 0.9 && lasting[10] < 0.05, "${lasting[9]}, ${lasting[10]}")
        // Counted stays: two over after 2 days, one after 5, and one that goes on after 40, which may last more than the window.
        val counted = listOf(2, 2, 5).map { Survival.Life(it, ended = true) } + Survival.Life(40, ended = false)
        assertEquals(listOf(1.0, 1.0, 0.5, 0.5, 0.5, 0.25), counted.lasting(5).toList())
        assertEquals(20, load(listOf(counted.lasting(28)), days).high)
    }

    /** machine-learning R33: the fewest work items that must leave, from the first one on, for the middle of the others to fit: none when they fit already, all of them without a day. */
    @Test
    fun takesOutTheFewest() {
        val stays = listOf(lasts(28)) + List(5) { lasts(7) }
        assertEquals(listOf(0, 1, 2, 6), listOf(45, 25, 24, 0).map { takenOut(stays, days, it) })
        assertEquals(0, takenOut(emptyList(), days, 0))
    }

    /** machine-learning R33: a work item counts in its own state once somebody works on it, or in its acceptance; before, in those of the development, blocked or not; and for nothing when nothing remains to do. */
    @Test
    fun countsTheStatesWhereSomebodyWorks() {
        val rules = QueueRules(
            mapOf(Queue.DEVELOPMENT to listOf("Doing", "Fixing"), Queue.CONTROL_AND_MONITORING to listOf("Review"), Queue.INTEGRATED to listOf("Merged"), Queue.NEXT_TO_START to listOf("Ready")),
            mapOf(Queue.ACCEPTANCE_VALIDATED to "ok", Queue.ACCEPTANCE_IN_PROGRESS to "testing"), nearFinalStates = listOf("Shipping"),
        )
        fun of(state: String?, acceptance: String? = null, blocked: Boolean = false) = statesOfWork(PlanItem(1, workflowState = state, acceptance = acceptance, blocked = blocked), rules)
        val before = listOf("Doing", "Fixing")
        assertEquals(listOf(listOf("Fixing"), listOf("Review"), listOf("Review")), listOf(of("Fixing"), of("Review"), of("Review", blocked = true)))
        assertEquals(List(4) { before }, listOf(of("Ready"), of("Idea"), of(null), of("Ready", blocked = true)))
        assertEquals(listOf(null, null, null), listOf(of("Merged"), of("shipping"), of("Testing", acceptance = "ok")))
        assertEquals(listOf(listOf("Testing"), listOf("Testing"), emptyList()), listOf(of("Testing", "testing"), of("Testing", "later"), of(null, "testing")))
        assertEquals(emptyList(), statesOfWork(PlanItem(1), QueueRules()))
    }
}
