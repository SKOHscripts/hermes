package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SuggestionsParityTest {
    private fun measured(name: String) = Json.parseToJsonElement(javaClass.getResource("/parity-$name.json")!!.readText()).jsonObject
    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.contentOrNull
    private fun JsonObject.objects(name: String) = (getValue(name) as JsonArray).map { it.jsonObject }
    private fun JsonObject.item(number: Int) = WorkItem(number.toLong(), text("title")!!, WorkItemState.OPEN, "", text("body")!!)

    /**
     * machine-learning R16, R29: on the ten invented trackers of the measure, whose types and themes are learned alike, the classifier gives the value and the share
     * that a script written apart computes, from the same closest work item; asked again, it gives them to the bit.
     */
    @Test
    fun givesWhatWasMeasured() {
        val asked = listOf("type", "theme").flatMap { measured(it).objects("trackers") }.flatMap { tracker ->
            val items = tracker.objects("items").mapIndexed { number, one -> one.item(number) to one }
            val texts = LearnedTexts(items.map { it.first })
            val resemblance = Resemblance(items.asSequence().map { texts.of(it.first) })
            val filled = items.filter { (_, one) -> one.getValue("values").jsonArray.isNotEmpty() }.sortedBy { (_, one) -> one.getValue("labelled").jsonPrimitive.int }
                .map { (item, one) -> Filled(item, one.getValue("values").jsonArray.map { it.jsonPrimitive.content }.toSet(), "", late = false) }
            assertEquals(tracker.getValue("categorised").jsonPrimitive.int, filled.size)
            // Too few to learn from: the measure gives no value.
            if (tracker.objects("cases").first().text("value") == null) return@flatMap emptyList<Any>().also { assertTrue(filled.size < LEAST_CATEGORISED) }
            val latest = filled.takeLast(tracker.getValue("latest").jsonPrimitive.int)
            val vectors = latest.map { resemblance.read(texts.of(it.item)) }
            val close = Closenesses(vectors)
            fun lesson() = Lesson(latest, vectors.map(close::to))
            val (lesson, again) = lesson() to lesson()
            tracker.objects("cases").map { case ->
                val near = close.to(resemblance.read(texts.of(case.item(-1))))
                val best = lesson.best("", near)!!
                assertEquals(best, again.best("", near))
                val closest = near.indices.maxBy { near[it] }
                assertEquals(case.text("value"), best.value)
                assertEquals(case.getValue("closest").jsonPrimitive.int.toLong(), latest[closest].item.number)
                assertTrue(abs(case.getValue("share").jsonPrimitive.double - best.share) < 5e-4 && abs(case.getValue("closeness").jsonPrimitive.double - near[closest]) < 1e-5, "$case $best ${near[closest]}")
                best
            }
        }
        assertTrue(asked.size > 350, "${asked.size}")
    }

    /** machine-learning R47: the level that a suggestion must reach is the one of the measure, on 40 invented pasts of 0 to 400 cases. */
    @Test
    fun setsTheLevelOfTheMeasure() {
        val levels = listOf("type", "theme").flatMap { measured(it).objects("levels") }
        assertEquals(40, levels.size)
        for (one in levels) {
            val past = one.getValue("past").jsonArray.map { it.jsonArray.let { (share, right) -> PastSuggestion("", share.jsonPrimitive.double, right.jsonPrimitive.boolean) } }
            assertEquals(one.getValue("level").jsonPrimitive.doubleOrNull, levelOf(past), "${past.size} cases")
        }
    }
}
