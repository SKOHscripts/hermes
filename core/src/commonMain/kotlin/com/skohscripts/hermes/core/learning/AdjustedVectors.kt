package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.wip.forecast.ForecastRandom
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** The numbers of a vector, and what each is at the start, more or less, for a length of 1 (machine-learning R60). */
internal const val WIDTH = 256
private const val START = 1f / 16

/** How the vectors are adjusted (machine-learning R60): measured on public projects, to change them is to measure again. */
private const val PASSES = 15
private const val RATE = 0.1f
private const val SCALE = 10f
private const val FLOOR = 1e-12f
private const val BATCH = 128
private const val LEAST_BATCH = 8
internal const val LEAST_WORDS = 3
private const val SUBJECTS_WEIGHT = 0.5f

/** The seed of a [word]: FNV-1a, 64 bits, of its UTF-8 bytes. Nothing else names it in the base. */
internal fun seedOf(word: String): Long = word.encodeToByteArray().fold(-0x340d631b7bdddcdbL) { seed, byte -> (seed xor (byte.toLong() and 0xff)) * 0x100000001b3L }

/** Calls [each] with every number of the vector that a word starts from: 256 signs, which its [seed] gives. */
private inline fun signs(seed: Long, each: (place: Int, plus: Boolean) -> Unit) {
    for (turn in 0 until WIDTH / 64) {
        val bits = ForecastRandom.mix(seed + (turn + 1) * ForecastRandom.GOLDEN)
        for (bit in 0 until 64) each(turn * 64 + bit, bits ushr bit and 1L == 1L)
    }
}

/** sum += by * other, number by number: the machine does eight at a time, for two whole arrays alone, and not for the sum of a product. */
private fun add(sum: FloatArray, by: Float, other: FloatArray) {
    for (index in sum.indices) sum[index] += by * other[index]
}

/** The same for four arrays at once, in their order, so to the same bits: the sum is read and written once instead of four times. */
private fun add(sum: FloatArray, a: Float, one: FloatArray, b: Float, two: FloatArray, c: Float, three: FloatArray, d: Float, four: FloatArray) {
    for (index in sum.indices) sum[index] = sum[index] + a * one[index] + b * two[index] + c * three[index] + d * four[index]
}

/** Adds so many arrays to the [sum], in their order, each [by] a number. */
private inline fun addAll(sum: FloatArray, count: Int, by: (Int) -> Float, other: (Int) -> FloatArray) {
    val fours = count - count % 4
    for (at in 0 until fours step 4) add(sum, by(at), other(at), by(at + 1), other(at + 1), by(at + 2), other(at + 2), by(at + 3), other(at + 3))
    for (at in fours until count) add(sum, by(at), other(at))
}

private fun product(one: FloatArray, other: FloatArray): Float {
    var a = 0f
    var b = 0f
    var c = 0f
    var d = 0f
    for (index in 0 until WIDTH step 4) {
        a += one[index] * other[index]
        b += one[index + 1] * other[index + 1]
        c += one[index + 2] * other[index + 2]
        d += one[index + 3] * other[index + 3]
    }
    return a + b + (c + d)
}

/** Brings a vector to the length 1, but one of zeros; the length it had, 1 for that one. */
private fun toUnit(vector: FloatArray): Float {
    val length = sqrt(product(vector, vector)).let { if (it > 0) it else 1f }
    for (index in vector.indices) vector[index] /= length
    return length
}

/** The numbers of these [rows] by place, then by row. */
private fun across(rows: List<FloatArray>) = Array(WIDTH) { place -> FloatArray(rows.size) { rows[it][place] } }

/** Which part of a text is read: how many times each word of its title counts, and each word of the rest. */
internal enum class Part(val title: Float, val rest: Float) { ONCE(1f, 1f), THRICE(3f, 1f), TITLE(1f, 0f), REST(0f, 1f) }

/** The different words of a text, each at its place in a [Vocabulary], with how many times the title and the rest bear it. */
internal class WordCounts(val words: IntArray, val title: FloatArray, val rest: FloatArray)

/** The words of some texts, each at a place, in the order they were read. */
internal class Vocabulary {
    private val places = HashMap<Long, Int>()
    private val read = mutableListOf<Long>()
    val size get() = read.size

    fun seed(place: Int) = read[place]

    fun read(title: String, rest: String): WordCounts {
        val (above, below) = places(title) to places(rest)
        val words = (above + below).distinct().toIntArray()
        words.sort()
        fun counts(of: List<Int>) = FloatArray(words.size).also { counts -> for (place in of) counts[words.asList().binarySearch(place)]++ }
        return WordCounts(words, counts(above), counts(below))
    }

    private fun places(text: String): List<Int> = wordsOf(text).map { word -> seedOf(word).let { seed -> places.getOrPut(seed) { read.size.also { read += seed } } } }
}

/** What was known of the work items of a project on a day, each at its place (machine-learning R60): their [texts], what people [said] on them, their [links], and their [subjects]. */
internal class Known(val texts: List<WordCounts>, val said: List<WordCounts?>, val links: List<Pair<Int, Int>>, val subjects: List<Set<String>>)

/** The [vectors] of the words of a vocabulary while they are adjusted, one after the other, from the signs of each. */
internal class Adjusting(vocabulary: Vocabulary) {
    val vectors = Array(vocabulary.size) { word -> FloatArray(WIDTH).also { vector -> signs(vocabulary.seed(word)) { place, plus -> vector[place] = if (plus) START else -START } } }

    /** How much each word has moved: it moves less and less. */
    val moved = FloatArray(vocabulary.size)
    private val pushes = arrayOfNulls<FloatArray>(vocabulary.size)
    private val spare = ArrayDeque<FloatArray>()

    /** The texts by their vectors, of length 1, and the lengths they had. */
    private inner class Read(val texts: List<WordCounts>, val part: Part) {
        val lengths = FloatArray(texts.size)
        val rows = texts.mapIndexed { row, text ->
            FloatArray(WIDTH).also { vector ->
                val (words, often) = IntArray(text.words.size) to FloatArray(text.words.size)
                var count = 0
                each(text) { word, times ->
                    words[count] = word
                    often[count++] = times
                }
                addAll(vector, count, { often[it] }, { vectors[words[it]] })
                lengths[row] = toUnit(vector)
            }
        }

        inline fun each(text: WordCounts, found: (word: Int, times: Float) -> Unit) {
            for (index in text.words.indices) (part.title * text.title[index] + part.rest * text.rest[index]).let { if (it > 0) found(text.words[index], it) }
        }

        /** Pushes the words of these texts by what the vector of each text has to [turn] by; [first] is called with a word that nothing had pushed. Not inline: Kotlin/Native 2.4.20 fails on it, called from the class around. */
        fun push(turn: List<FloatArray>, first: (Int) -> Unit) = texts.forEachIndexed { row, text ->
            add(turn[row], -product(turn[row], rows[row]), rows[row])
            each(text) { word, times ->
                val push = pushes[word] ?: (spare.removeLastOrNull() ?: FloatArray(WIDTH)).also {
                    pushes[word] = it
                    first(word)
                }
                add(push, times / lengths[row], turn[row])
            }
        }
    }

    /**
     * Has each text of [first] come closer to the one of [second] at its place than to the others, and the other way round, but for those that are [alike], whose
     * places it gives; the error before it did. What it moves the words by counts as much as this [weight].
     */
    fun learn(first: List<WordCounts>, firstPart: Part, second: List<WordCounts>, secondPart: Part, weight: Float, alike: (Int) -> Iterable<Int> = { emptyList() }): Double {
        val size = first.size
        val (x, y) = Read(first, firstPart) to Read(second, secondPart)
        val across = across(y.rows)
        val close = List(size) { row -> FloatArray(size).also { close -> addAll(close, WIDTH, { SCALE * x.rows[row][it] }, { across[it] }) } }
        for (row in 0 until size) for (column in alike(row)) if (row != column) close[row][column] = Float.NEGATIVE_INFINITY
        val gaps = List(size) { FloatArray(size) }
        var error = 0.0
        val shares = DoubleArray(size)

        /** The share of each place of a line, the one of its own text at [own], and what is missing for that one to have it all. */
        fun line(own: Int, at: (Int) -> Float, add: (Int, Float) -> Unit) {
            var most = Float.NEGATIVE_INFINITY
            for (place in 0 until size) most = maxOf(most, at(place))
            for (place in 0 until size) shares[place] = exp((at(place) - most).toDouble())
            val total = shares.sum()
            for (place in 0 until size) add(place, (shares[place] / total / (2 * size)).toFloat())
            error -= ln((shares[own] / total).coerceAtLeast(1e-30)) / (2 * size)
        }
        for (row in 0 until size) line(row, { close[row][it] }) { column, share -> gaps[row][column] += share }
        for (column in 0 until size) line(column, { close[it][column] }) { row, share -> gaps[row][column] += share }
        for (row in 0 until size) gaps[row][row] -= 1f / size
        val turnX = List(size) { row -> FloatArray(WIDTH).also { turn -> addAll(turn, size, { SCALE * gaps[row][it] }, { y.rows[it] }) } }
        val turnY = List(size) { column -> FloatArray(WIDTH).also { turn -> addAll(turn, size, { SCALE * gaps[it][column] }, { x.rows[it] }) } }
        val words = mutableListOf<Int>()
        x.push(turnX) { words += it }
        y.push(turnY) { words += it }
        val counts = weight * size
        for (word in words) {
            val push = pushes[word]!!
            moved[word] += counts * counts * product(push, push)
            add(vectors[word], -RATE * counts / sqrt(moved[word] + FLOOR), push)
            pushes[word] = null
            spare += push.apply { fill(0f) }
        }
        return error
    }
}

/** Of these [pairs], those whose second work item is linked to the first one of a row, as [near] says, or is one of its two, or whose first one is the same. */
internal fun linked(pairs: List<Pair<Int, Int>>, near: Map<Int, List<Int>>): (Int) -> Iterable<Int> {
    val (ofFirst, ofSecond) = pairs.indices.groupBy { pairs[it].first } to pairs.indices.groupBy { pairs[it].second }
    return { row -> pairs[row].let { (one, other) -> (near.getValue(one) + one + other).flatMap { ofSecond[it].orEmpty() } + ofFirst.getValue(one) } }
}

/** Of these [pairs], those whose second work item has one of the [subjects] of the first one of a row. */
internal fun alike(pairs: List<Pair<Int, Int>>, subjects: List<Set<String>>): (Int) -> Iterable<Int> {
    val bearing = HashMap<String, MutableList<Int>>()
    pairs.forEachIndexed { place, (_, other) -> for (subject in subjects[other]) bearing.getOrPut(subject) { mutableListOf() } += place }
    return { row -> subjects[pairs[row].first].flatMap { bearing[it].orEmpty() } }
}

/** Vectors of the words of a [vocabulary] adjusted on what was [known] of the work items on a day (machine-learning R60), always from the start and in one order (R16). */
internal fun adjusted(vocabulary: Vocabulary, known: Known, alive: () -> Unit = {}): AdjustedVectors {
    val adjusting = Adjusting(vocabulary)
    val random = Random(FORECAST_SEED)
    val near = known.links.flatMap { (one, other) -> listOf(one to other, other to one) }.groupBy({ it.first }, { it.second })
    fun WordCounts.of(part: Part) = words.indices.sumOf { (part.title * title[it] + part.rest * rest[it]).toInt() }
    val described = known.texts.indices.filter { known.texts[it].of(Part.TITLE) >= 1 && known.texts[it].of(Part.REST) >= LEAST_WORDS }.map { it to it }
    val commented = known.texts.indices.filter { place -> known.said[place]?.let { it.of(Part.REST) >= LEAST_WORDS } == true }.map { it to it }
    val bearing = known.subjects.indices.filter { known.subjects[it].isNotEmpty() }
    val bearers = HashMap<String, MutableList<Int>>()
    for (place in bearing) for (subject in known.subjects[place]) bearers.getOrPut(subject) { mutableListOf() } += place

    /** Each work item that has a subject, with another one of it. */
    fun together() = if (bearing.size < LEAST_BATCH || bearers.size < 2) emptyList() else bearing.shuffled(random).mapNotNull { place ->
        bearers.getValue(known.subjects[place].sorted().random(random)).random(random).takeIf { it != place }?.let { place to it }
    }

    fun texts(places: List<Int>) = places.map { known.texts[it] }
    repeat(PASSES) {
        val turns = mutableListOf<() -> Unit>()
        fun add(pairs: List<Pair<Int, Int>>, learn: (List<Pair<Int, Int>>) -> Unit) = pairs.shuffled(random).chunked(BATCH).filter { it.size >= LEAST_BATCH }.forEach { turns += { learn(it) } }
        add(known.links) { pairs -> adjusting.learn(texts(pairs.map { it.first }), Part.ONCE, texts(pairs.map { it.second }), Part.ONCE, 1f, linked(pairs, near)) }
        add(described) { pairs -> texts(pairs.map { it.first }).let { adjusting.learn(it, Part.TITLE, it, Part.REST, 1f) } }
        add(commented) { pairs -> adjusting.learn(pairs.map { known.said[it.first]!! }, Part.REST, texts(pairs.map { it.first }), Part.ONCE, 1f) }
        add(together()) { pairs -> adjusting.learn(texts(pairs.map { it.first }), Part.THRICE, texts(pairs.map { it.second }), Part.THRICE, SUBJECTS_WEIGHT, alike(pairs, known.subjects)) }
        for (turn in turns.shuffled(random)) {
            alive()
            turn()
        }
    }
    return AdjustedVectors.of(vocabulary, adjusting)
}

/**
 * The vectors of the words that a training moved (machine-learning R60), [seeds] in their order, one byte for each number of [vectors], where the numbers that a word starts
 * from are [start], more or less: a word that is not there is read from its signs.
 */
class AdjustedVectors(val seeds: LongArray, val vectors: ByteArray, val start: Float) {
    /** The vector of a text by the [counts] of its words, of length 1, or 0 without a word. */
    internal fun read(vocabulary: Vocabulary, counts: WordCounts, part: Part = Part.THRICE): FloatArray {
        val sum = FloatArray(WIDTH)
        for (index in counts.words.indices) {
            val times = part.title * counts.title[index] + part.rest * counts.rest[index]
            val seed = vocabulary.seed(counts.words[index])
            val word = seeds.asList().binarySearch(seed)
            if (word < 0) signs(seed) { place, plus -> sum[place] += if (plus) times * start else -times * start } else for (place in 0 until WIDTH) sum[place] += times * vectors[word * WIDTH + place]
        }
        toUnit(sum)
        return sum
    }

    internal companion object {
        fun of(vocabulary: Vocabulary, adjusting: Adjusting): AdjustedVectors {
            val words = (0 until vocabulary.size).filter { adjusting.moved[it] > 0 }.sortedBy(vocabulary::seed)
            val most = words.maxOfOrNull { word -> adjusting.vectors[word].maxOf(::abs) } ?: START
            val bytes = ByteArray(words.size * WIDTH)
            words.forEachIndexed { row, word -> adjusting.vectors[word].forEachIndexed { place, one -> bytes[row * WIDTH + place] = (one / most * Byte.MAX_VALUE).roundToInt().toByte() } }
            return AdjustedVectors(LongArray(words.size) { vocabulary.seed(words[it]) }, bytes, START / most * Byte.MAX_VALUE)
        }
    }
}

/** The closeness of a text to each of these [vectors], each of length 1: the cosine of the two (machine-learning R60). */
internal class Nearness(vectors: List<FloatArray>) {
    private val size = vectors.size
    private val across = across(vectors)

    fun to(one: FloatArray): FloatArray = FloatArray(size).also { sums -> addAll(sums, WIDTH, { one[it] }, { across[it] }) }
}
