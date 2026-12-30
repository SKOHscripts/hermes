package com.skohscripts.hermes.core.learning

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ReleaseEndParityTest {
    private fun JsonObject.int(name: String) = getValue(name).jsonPrimitive.int

    private fun JsonObject.day(name: String) = LocalDate.fromEpochDays(int(name))

    private fun JsonObject.standing() = Standing(int("open"), int("age"), int("finished28"))

    /** machine-learning R64, R65: the 200 cases drawn from the 26 public projects set aside, computed apart by the script of the measure, give the same days to each corrected date and the same chance. */
    @Test
    fun givesWhatWasMeasured() {
        val measured = Json.parseToJsonElement(javaClass.getResource("/parity-end.json")!!.readText()).jsonObject
        fun list(name: String) = measured.getValue(name).jsonArray.map { it.jsonObject }
        fun project(of: JsonObject) = BaseProject("https://tracker.example/api/v4", "${of.int("project")}")
        val past = list("past").map { release ->
            PastRelease(project(release), "${release.int("release")}", release.day("end"), release.getValue("cases").jsonArray.map { it.jsonObject }.map { PastCase(it.day("day"), 28, 28, 28, it.int("took"), it.standing()) })
        }.groupBy { it.project }
        val cases = list("cases")
        assertEquals(200, cases.size)
        for (case in cases) assertTrue(abs(case.standing().counts - case.getValue("countsFor").jsonPrimitive.double) < 1e-6, "$case")
        assertEquals(
            cases.map { listOf(it.int("p50"), it.int("p85"), it.getValue("chance").jsonPrimitive.intOrNull) },
            cases.map { case ->
                val (project, title) = project(case) to "${case.int("release")}"
                val own = past[project].orEmpty()
                val given = Judged(PastRelease(project, title, case.day("day"), emptyList()), PastCase(case.day("day"), 28, 28, 28, 28, case.standing()), correction(own, project, case.day("day"), title))
                listOf(given.correctedP50, given.correctedP85, given.chance(case.int("within")))
            },
        )
    }
}
