package com.skohscripts.hermes.core.learning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

class RemainingParityTest {
    /**
     * machine-learning R20: the 200 cases drawn from the public projects, 10 ages in each of 20 groups of stays, computed apart by the
     * script of the measure, give the same two days; the time until the closing was measured up to 365 days.
     */
    @Test
    fun givesWhatWasMeasured() {
        val measured = Json.parseToJsonElement(javaClass.getResource("/parity-remaining.json")!!.readText()).jsonObject
        val models = mapOf("state" to PUBLIC_LEAVING, "closing" to PUBLIC_CLOSING)
        assertEquals(models, measured.getValue("models").jsonObject.mapValues { (_, model) -> model.jsonObject.getValue("chance a day").jsonArray.map { it.jsonPrimitive.double } })
        val asked = measured.getValue("groups").jsonArray.map { it.jsonObject }.flatMap { group ->
            val model = group.getValue("model").jsonPrimitive.content
            val stays = group.getValue("stays").jsonArray.mapIndexed { item, days -> days.jsonArray.map { it.jsonPrimitive.longOrNull }.let { (start, end) -> Stay(item.toLong(), start!!, end) } }
            val curve = StayCurve(stays, group.getValue("day").jsonPrimitive.int.toLong(), models.getValue(model), if (model == "state") AHEAD else 365)
            group.getValue("cases").jsonArray.map { it.jsonObject }.map { case ->
                fun given(percent: Int) = case.getValue("p$percent").jsonPrimitive.int.takeUnless { case.getValue("beyond$percent").jsonPrimitive.boolean }
                Remaining(given(50), given(85)) to curve.remaining(case.getValue("age").jsonPrimitive.int)
            }
        }
        assertEquals(200, asked.size)
        assertEquals(emptyList(), asked.filter { (measured, given) -> measured != given })
    }
}
