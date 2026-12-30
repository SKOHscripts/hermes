package com.skohscripts.hermes.core.learning

import kotlin.math.exp
import kotlin.math.sqrt

/** How freely the classifier follows its examples, its rounds, and those that measure its step (machine-learning § The suggested values): measured on public projects, to change them is to measure again. */
private const val FREEDOM = 10.0
private const val ROUNDS = 150
private const val STEP_ROUNDS = 20

/** Which of the [vectors] hold each term, and how much it weighs there: a text is compared with all of them by reading its own terms once. */
private class Holders(vectors: List<TermVector>) {
    private val terms: IntArray
    private val starts: IntArray
    private val holders: IntArray
    private val weights: FloatArray

    init {
        val all = IntArray(vectors.sumOf { it.terms.size })
        vectors.fold(0) { place, one -> one.terms.copyInto(all, place); place + one.terms.size }
        all.sort()
        val firsts = all.indices.filter { it == 0 || all[it] != all[it - 1] }.toIntArray()
        terms = IntArray(firsts.size) { all[firsts[it]] }
        starts = firsts + all.size
        holders = IntArray(all.size)
        weights = FloatArray(all.size)
        val next = firsts.copyOf()
        vectors.forEachIndexed { holder, one ->
            each(one) { term, weight ->
                holders[next[term]] = holder
                weights[next[term]++] = weight
            }
        }
    }

    /** Calls [found] with the place of each term of [one] that is held, both being in the order of the terms. */
    private inline fun each(one: TermVector, found: (term: Int, weight: Float) -> Unit) {
        var place = 0
        for (index in one.terms.indices) {
            while (place < terms.size && terms[place] < one.terms[index]) place++
            if (place < terms.size && terms[place] == one.terms[index]) found(place, one.weights[index])
        }
    }

    fun addTo(sums: DoubleArray, one: TermVector) = each(one) { term, weight ->
        for (index in starts[term] until starts[term + 1]) sums[holders[index]] += (weight * weights[index]).toDouble()
    }
}

/** The [closeness] of a text to each of these [texts]. */
internal class Closenesses(texts: List<ComparedText>) {
    private val size = texts.size
    private val words = Holders(texts.map { it.words })
    private val characters = Holders(texts.map { it.characters })

    fun to(one: ComparedText): FloatArray {
        val sums = DoubleArray(size)
        words.addTo(sums, one.words)
        characters.addTo(sums, one.characters)
        return FloatArray(size) { (sums[it] / 2).toFloat() }
    }
}

/**
 * A yes or no for each value (machine-learning R29): how much each learned text [weighs] for it, positive when it bears it, and where
 * the value [starts] from.
 */
internal class Classifier(private val weighs: List<DoubleArray>, private val starts: DoubleArray) {
    /** How much the text learned at the [place] speaks for the [value], for a text so [close] to it. */
    fun speaks(value: Int, place: Int, close: Float): Double = weighs[value][place] * close

    /** The share of the [value] for a text whose closeness to each learned one is [close]. */
    fun share(value: Int, close: FloatArray): Double = 1 / (1 + exp(-(close.indices.sumOf { speaks(value, it, close[it]) } + starts[value])))
}

/**
 * Learns, from the closeness of each text to the others, which bear each value ([bears], by value): a logistic regression for each, by a fixed number of
 * rounds of accelerated gradient from zero, in one order, for the same result to the bit (machine-learning R16). [alive] is called at each round, and throws to stop.
 */
internal fun classifier(close: List<FloatArray>, bears: List<BooleanArray>, alive: () -> Unit = {}): Classifier {
    val size = close.size
    fun products(all: List<DoubleArray>): List<DoubleArray> {
        val sums = all.map { DoubleArray(size) }
        // Four rows at once, for the time: the sums are made in the same order, so to the same bits.
        val fours = size - size % 4
        for (row in 0 until fours step 4) {
            val (first, second, third) = Triple(close[row], close[row + 1], close[row + 2])
            val fourth = close[row + 3]
            for (one in all.indices) {
                val (by, sum) = all[one] to sums[one]
                val (byFirst, bySecond, byThird) = Triple(by[row], by[row + 1], by[row + 2])
                val byFourth = by[row + 3]
                for (index in 0 until size) sum[index] = sum[index] + byFirst * first[index] + bySecond * second[index] + byThird * third[index] + byFourth * fourth[index]
            }
        }
        for (row in fours until size) {
            val line = close[row]
            for (one in all.indices) {
                val by = all[one][row]
                val sum = sums[one]
                for (index in 0 until size) sum[index] += by * line[index]
            }
        }
        return sums
    }
    var longest = DoubleArray(size) { 1.0 }
    fun product() = products(listOf(longest)).single()
    repeat(STEP_ROUNDS) { longest = product().let { by -> sqrt(by.sumOf { it * it }).let { length -> DoubleArray(size) { by[it] / length } } } }
    val step = 1 / (0.25 * (product().let { by -> by.indices.sumOf { longest[it] * by[it] } } + size) + 1 / FREEDOM)
    val weighs = bears.map { DoubleArray(size) }
    val ahead = bears.map { DoubleArray(size) }
    val starts = DoubleArray(bears.size)
    val startsAhead = DoubleArray(bears.size)
    var pace = 1.0
    repeat(ROUNDS) {
        alive()
        val given = products(ahead)
        val next = (1 + sqrt(1 + 4 * pace * pace)) / 2
        val push = (pace - 1) / next
        for (value in bears.indices) {
            var gaps = 0.0
            for (index in 0 until size) {
                val gap = 1 / (1 + exp(-(given[value][index] + startsAhead[value]))) - if (bears[value][index]) 1 else 0
                gaps += gap
                val moved = ahead[value][index] - step * (gap + ahead[value][index] / FREEDOM)
                ahead[value][index] = moved + push * (moved - weighs[value][index])
                weighs[value][index] = moved
            }
            val moved = startsAhead[value] - step * gaps
            startsAhead[value] = moved + push * (moved - starts[value])
            starts[value] = moved
        }
        pace = next
    }
    return Classifier(weighs, starts)
}
