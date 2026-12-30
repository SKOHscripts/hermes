package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The training of the texts against the measure that chose it, on invented texts: parity-own.json, made by a script written apart, in double precision. */
class AdjustedParityTest {
    private val measured = Json.parseToJsonElement(javaClass.getResource("/parity-own.json")!!.readText()).jsonObject
    private fun JsonObject.of(name: String) = getValue(name).jsonObject
    private fun JsonObject.objects(name: String) = getValue(name).jsonArray.map { it.jsonObject }
    private fun JsonObject.ints(name: String) = getValue(name).jsonArray.map { it.jsonPrimitive.int }
    private val JsonElement.texts get() = (this as JsonArray).map { it.jsonPrimitive.content }
    private val vocabulary = Vocabulary()
    private val texts = measured.objects("items").map { vocabulary.read(it.getValue("title").jsonPrimitive.content, it.getValue("rest").jsonPrimitive.content) }

    /** The largest gap between the cosines that were measured and those of these [vectors]. */
    private fun JsonObject.gap(name: String, vectors: List<FloatArray>) =
        getValue(name).jsonArray.maxOf { one -> one.jsonArray.map { it.jsonPrimitive.double }.let { (i, j, cosine) -> abs(cosine - Nearness(listOf(vectors[j.toInt()])).to(vectors[i.toInt()]).single()) } }

    /** machine-learning R16, R60: each word starts from the 256 signs of its own hash, and a text is the mean of its words, brought to the length 1. */
    @Test
    fun startsFromTheSignsOfTheWords() {
        for ((word, seed) in measured.of("table").of("words")) assertEquals(seed.jsonPrimitive.content, seedOf(word).toULong().toString(16).padStart(16, '0'))
        val starts = Adjusting(vocabulary)
        val places = (0 until vocabulary.size).associateBy(vocabulary::seed)
        for ((word, signs) in measured.of("table").of("start")) {
            assertEquals(signs.jsonPrimitive.content, starts.vectors[places.getValue(seedOf(word))].joinToString("") { if (it == 1f / 16) "+" else if (it == -1f / 16) "-" else "?" })
        }
        measured.objects("items").zip(texts).forEach { (one, read) ->
            fun words(counts: FloatArray) = read.words.indices.flatMap { index -> List(counts[index].toInt()) { vocabulary.seed(read.words[index]) } }.sorted()
            assertEquals(one.getValue("head_pieces").texts.map(::seedOf).sorted(), words(read.title))
            assertEquals(one.getValue("rest_pieces").texts.map(::seedOf).sorted(), words(read.rest))
        }
        val none = AdjustedVectors.of(vocabulary, starts)
        assertEquals(0, none.seeds.size)
        assertTrue(measured.of("published").gap("once", texts.map { none.read(vocabulary, it, Part.ONCE) }) < 1e-5)
        assertTrue(measured.of("published").gap("thrice", texts.map { none.read(vocabulary, it) }) < 1e-5)
    }

    /** machine-learning R16, R60: the same batches give the errors, the vectors and the closest work items of the measure; one byte for each number moves no cosine by more than 0.01. */
    @Test
    fun adjustsAsTheMeasureDid() {
        val adjusting = Adjusting(vocabulary)
        val wanted = measured.of("adjusting")
        val values = wanted.getValue("values").jsonArray.map { it.texts.toSet() }
        val near = wanted.getValue("links").jsonArray.map { it.jsonArray.map { place -> place.jsonPrimitive.int } }.flatMap { (one, other) -> listOf(one to other, other to one) }.groupBy({ it.first }, { it.second })
        for (batch in wanted.objects("batches")) {
            val pairs = batch.ints("first") zip batch.ints("second")
            fun learn(first: Part, second: Part, weight: Float, alike: (Int) -> Iterable<Int>) = adjusting.learn(pairs.map { texts[it.first] }, first, pairs.map { texts[it.second] }, second, weight, alike)
            val error = when (batch.getValue("kind").jsonPrimitive.content) {
                "links" -> learn(Part.ONCE, Part.ONCE, 1f, linked(pairs, near))
                "body" -> learn(Part.TITLE, Part.REST, 1f) { emptyList() }
                else -> learn(Part.THRICE, Part.THRICE, 0.5f, alike(pairs, values))
            }
            assertEquals(batch.getValue("loss").jsonPrimitive.double, error, 1e-4)
        }
        val places = (0 until vocabulary.size).associateBy(vocabulary::seed)
        for (one in wanted.objects("vectors")) {
            val vector = adjusting.vectors[places.getValue(seedOf(one.getValue("piece").jsonPrimitive.content))]
            one.getValue("first_16").jsonArray.forEachIndexed { place, number -> assertEquals(number.jsonPrimitive.double, vector[place].toDouble(), 1e-3) }
            assertEquals(one.getValue("length").jsonPrimitive.double, sqrt(vector.sumOf { 1.0 * it * it }), 1e-3)
        }
        val made = AdjustedVectors.of(vocabulary, adjusting)
        val thrice = texts.map { made.read(vocabulary, it) }
        val gaps = listOf(wanted.gap("once", texts.map { made.read(vocabulary, it, Part.ONCE) }), wanted.gap("thrice", thrice))
        assertTrue(gaps.max() < 0.01, "$gaps")

        // The closest work item, by the mean of the three closenesses.
        val read = measured.objects("items").mapIndexed { number, one -> WorkItem(number.toLong(), one.getValue("title").jsonPrimitive.content, WorkItemState.OPEN, "", one.getValue("rest").jsonPrimitive.content) }
        val known = measured.getValue("asked from").jsonPrimitive.int
        val written = LearnedTexts(read)
        val resemblance = Resemblance(read.take(known).asSequence().map { written.of(it) })
        val categorised = (0 until known).filter { values[it].isNotEmpty() }
        val byWords = Closenesses(categorised.map { resemblance.read(written.of(read[it])) })
        val byTraining = Nearness(categorised.map { thrice[it] })
        for (one in measured.objects("theme")) {
            val asked = one.getValue("asked").jsonPrimitive.int
            val (words, training) = byWords.to(resemblance.read(written.of(read[asked]))) to byTraining.to(thrice[asked])
            val close = words.indices.map { (2 * words[it] + training[it]) / 3 }
            assertEquals(one.getValue("closest").jsonPrimitive.int, categorised[close.indices.maxBy { close[it] }])
            assertEquals(one.getValue("closeness").jsonPrimitive.double, close.max().toDouble(), 0.01)
        }
    }
}
