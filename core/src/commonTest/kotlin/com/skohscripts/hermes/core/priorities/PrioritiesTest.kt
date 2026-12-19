package com.skohscripts.hermes.core.priorities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PrioritiesTest {
    private val amy = Stakeholder("amy", "Amy Lind", 2.0)
    private val bo = Stakeholder("bo", "Bo Chen")
    private val cy = Stakeholder("cy", "Cy Moreau")

    /** collaborative-priorities R1: a stakeholder is read from its ID, its name and its weight, and from a profile text; an unreadable ID and a blank name give none. */
    @Test
    fun readsADeclaredStakeholder() {
        assertEquals(amy, declaredStakeholder(" amy ", " Amy Lind ", " 2 "))
        assertEquals(bo, declaredStakeholder("bo", "Bo Chen", null))
        for (weight in listOf("heavy", "-1", "NaN", "")) assertEquals(1.0, declaredStakeholder("bo", "Bo Chen", weight)!!.weight, weight)
        assertEquals(0.0, declaredStakeholder("bo", "Bo Chen", "0")!!.weight)
        for (id in listOf("", "bo-2", "bo chen", "bo_WEIGHT")) assertNull(declaredStakeholder(id, "Bo Chen", null), id)
        assertNull(declaredStakeholder("bo", "  ", null))
        assertEquals(amy, stakeholderOf("amy=Amy Lind*2"))
        assertEquals(amy.copy(weight = 1.5), stakeholderOf(" amy = Amy Lind * 1.5 "))
        assertEquals(bo, stakeholderOf("bo=Bo Chen"))
        for (text in listOf("bo", "bo=", "=Bo Chen")) assertNull(stakeholderOf(text), text)
    }

    /** collaborative-priorities R2, R3: declared stakeholders come owner first then by ID, and without any the four defaults keep their order. */
    @Test
    fun ordersTheStakeholders() {
        assertEquals(listOf("cy", "amy", "bo"), stakeholders(listOf(bo, cy, amy), "cy").map { it.id })
        assertEquals(listOf(true, false, false), stakeholders(listOf(bo, cy, amy), "cy").map { it.owner })
        // An owner that nobody has: the first ID.
        assertEquals(listOf("amy" to true, "bo" to false, "cy" to false), stakeholders(listOf(cy, bo, amy), "zed").map { it.id to it.owner })
        assertEquals(
            listOf(
                Stakeholder("lead", "Lead", 2.0, owner = true), Stakeholder("reviewer1", "Reviewer 1"),
                Stakeholder("reviewer2", "Reviewer 2"), Stakeholder("reviewer3", "Reviewer 3"),
            ),
            stakeholders(emptyList(), null),
        )
        assertEquals(listOf(false, false, true, false), stakeholders(emptyList(), "reviewer2").map { it.owner })
    }

    /** collaborative-priorities R4: the mean weighs the ratings of the declared stakeholders who rated, and the arbitration replaces it. */
    @Test
    fun computesTheFinalPriority() {
        val all = listOf(amy, bo, cy)
        val reviews = mapOf("amy" to Review(1), "bo" to Review(3), "cy" to Review(4))
        assertEquals(2.25, weightedMean(reviews, all))
        assertEquals(2.25, finalPriority(null, reviews, all))
        assertEquals(5.0, finalPriority(5, reviews, all))
        // Nobody rated, a comment is no rating, and somebody the profile does not declare does not count.
        assertNull(finalPriority(null, emptyMap(), all))
        assertNull(finalPriority(null, mapOf("amy" to Review(comment = "later"), "dee" to Review(0)), all))
        assertEquals(0.0, finalPriority(0, emptyMap(), all))
        // 0 is a rating, and a weight of 0 counts for nothing.
        assertEquals(1.0, weightedMean(mapOf("amy" to Review(0), "bo" to Review(3)), all))
        assertEquals(4.0, weightedMean(mapOf("amy" to Review(0), "bo" to Review(4)), listOf(amy.copy(weight = 0.0), bo)))
        assertNull(weightedMean(mapOf("amy" to Review(2)), listOf(amy.copy(weight = 0.0), bo)))
    }

    /** collaborative-priorities R5, R7: a priority is shown with two decimals at most and no zero at the end, and read from a form field as a whole number of 0 or more. */
    @Test
    fun showsAPriority() {
        assertEquals(listOf("2.25", "1.67", "3", "0", "2.5", ""), listOf(2.25, 5.0 / 3, 3.0, 0.0, 2.5, null).map(::shownPriority))
        assertEquals(listOf<Int?>(null, null, 0, 12), listOf("", "  ", "0", " 12 ").map { wholePriority(it).getOrThrow() })
        for (text in listOf("-1", "1.5", "high")) assertTrue(wholePriority(text).isFailure, text)
    }
}
