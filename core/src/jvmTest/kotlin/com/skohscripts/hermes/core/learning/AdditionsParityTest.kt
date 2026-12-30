package com.skohscripts.hermes.core.learning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class AdditionsParityTest {
    private fun JsonObject.int(name: String) = getValue(name).jsonPrimitive.int

    private fun JsonObject.day(name: String) = LocalDate.fromEpochDays(int(name))

    /** machine-learning R27: the 200 cases drawn from the 26 public projects set aside, computed apart by the script of the measure, give the same three numbers. */
    @Test
    fun givesWhatWasMeasured() {
        val measured = Json.parseToJsonElement(javaClass.getResource("/parity-added.json")!!.readText()).jsonObject
        fun list(name: String) = measured.getValue(name).jsonArray.map { it.jsonObject }
        val past = list("past").map { release ->
            val cases = release.getValue("cases").jsonArray.map { it.jsonObject }.map { PastCase(it.day("day"), 28, 28, 28, it.int("took"), Standing(it.int("open"), it.int("age"), it.int("finished28")), added = it.int("added")) }
            PastRelease(BaseProject("https://tracker.example/api/v4", "${release.int("project")}"), "${release.int("release")}", release.day("end"), cases)
        }.groupBy { it.project.project }
        val cases = list("cases")
        assertEquals(200, cases.size)
        assertEquals(
            cases.map { Additions(it.int("p10"), it.int("p50"), it.int("p90")) },
            cases.map { additions(past["${it.int("project")}"].orEmpty(), it.day("day"), "${it.int("release")}", it.int("open")) },
        )
    }
}
