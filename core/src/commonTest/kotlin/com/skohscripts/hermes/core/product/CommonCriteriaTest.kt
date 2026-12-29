package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.report.Share
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommonCriteriaTest {
    private fun item(vararg labels: String, weight: Int? = null) = WorkItem(1, "Item", WorkItemState.OPEN, "", labels = labels.toList(), weight = weight)

    /** product R16: criteria of one name are one, values compared without case, accents, spaces or hyphens, or by `equivalents`; a listed criterion; a tracker without the criterion is left out. */
    @Test
    fun countsByValue() {
        val app = CriteriaTracker(listOf(Criterion("Type", "type::")), emptyMap(), listOf(item("type::Évolution"), item("type::bug"), item()))
        val lib = CriteriaTracker(listOf(Criterion("type", "Bug, Feature, E-volution")), mapOf("TYPE" to mapOf("feature" to "enhancement")), listOf(item("e-volution", "Feature"), item("Bug")))
        val (table) = criterionShares(listOf(app, lib, CriteriaTracker(emptyList(), emptyMap(), listOf(item()))))
        assertEquals("Type" to 5, table.name to table.total)
        assertEquals(listOf(Share("Évolution", 2, 40), Share("bug", 2, 40), Share(null, 1, 20), Share("enhancement", 1, 20)), table.shares)
        assertEquals(listOf(listOf(1, 1, 0), listOf(1, 1, 0), listOf(1, 0, 0), listOf(0, 1, 0)), table.parts)
        assertEquals(listOf(2), table.without)
    }

    /** product R17: weights of one unit add up; two units, or a unit not told, never do; "none" is left out. */
    @Test
    fun addsOneUnitOnly() {
        val items = listOf(listOf(item(weight = 3), item(weight = 2)), listOf(item(weight = 4)), listOf(item()))
        fun said(vararg units: String?) = weightTotals(units.toList(), items).let { totals -> totals.total to totals.parts.map { it.weight } }
        assertEquals(9 to listOf(5, 4), said("points", "points", "hours"))
        assertNull(said("points", "hours", null).first)
        assertNull(said(null, null, null).first)
        assertEquals(5 to listOf(5), said("points", "none", null))
    }
}
