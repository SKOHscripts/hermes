package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.guards.fold
import kotlin.math.ln
import kotlin.math.sqrt

/** The characters of a description that are compared, once its code, its addresses and its references are out. */
private const val COMPARED_LENGTH = 5_000

/** The sequences of characters that are compared inside a word (machine-learning R32). */
private const val SHORTEST = 3
private const val LONGEST = 5

/** A text as it is compared: how much each of its terms weighs, by the hash of the term, in the order of the hashes, for a length of 1. */
class TermVector internal constructor(internal val terms: IntArray, internal val weights: FloatArray) {
    internal fun weight(term: Int): Float = terms.asList().binarySearch(term).let { if (it < 0) 0f else weights[it] }

    /** The cosine of two texts, between 0 and 1. */
    infix fun cosine(other: TermVector): Double {
        var (i, j) = 0 to 0
        var sum = 0.0
        while (i < terms.size && j < other.terms.size) when {
            terms[i] < other.terms[j] -> i++
            terms[i] > other.terms[j] -> j++
            else -> sum += weights[i++] * other.weights[j++]
        }
        return sum
    }
}

/** The two vectors of a text: its [words], and the sequences of [characters] inside them (machine-learning R32). */
class ComparedText internal constructor(val words: TermVector, val characters: TermVector)

/**
 * The comparison of texts by words, without any model (machine-learning R32): the single words, without accents, and the sequences of 3 to 5
 * characters inside them, the edges of a word counting as one, each weighed by its rarity among the [texts].
 */
class Resemblance(texts: Sequence<String>) {
    private val wordRarity: Rarity
    private val characterRarity: Rarity

    init {
        val (words, characters) = Counting() to Counting()
        for (text in texts) wordsOf(text).let { found ->
            words.add(wordTerms(found))
            characters.add(characterTerms(found))
        }
        wordRarity = Rarity(words)
        characterRarity = Rarity(characters)
    }

    fun read(text: String) = ComparedText(words(text), characters(text))

    /** The words of a [text], ten times faster to read than its characters. */
    fun words(text: String): TermVector = wordRarity.weigh(wordTerms(wordsOf(text)))

    fun characters(text: String): TermVector = characterRarity.weigh(characterTerms(wordsOf(text)))

    /** The [count] words of both texts that weigh most in what makes them close, as [one] writes them. */
    fun shared(one: String, other: String, count: Int): List<String> {
        val (here, there) = words(one) to words(other)
        return one.split(NO_WORD).distinctBy { fold(it) }.filter { it.isNotEmpty() }
            .map { word -> word to wordsOf(word).minOfOrNull { hash(it, 0, it.length).let { term -> here.weight(term) * there.weight(term) } } }
            .filter { it.second.let { weight -> weight != null && weight > 0 } }.sortedByDescending { it.second }.take(count).map { it.first }
    }
}

private val NO_WORD = Regex("[^\\p{L}\\p{N}]+")

/** The closeness of two texts, between 0 and 1: the mean of the cosine of their words and of that of their sequences of characters. */
fun closeness(one: ComparedText, other: ComparedText): Double = ((one.words cosine other.words) + (one.characters cosine other.characters)) / 2

/** The text of a work item that is compared: its title and its description, without code, comments of a template, addresses nor references. */
fun comparedText(item: WorkItem): String = item.title + "\n" + LEFT_OUT.fold(item.description) { text, (part, by) -> part.replace(text, by) }.take(COMPARED_LENGTH)

/** What more work items of one tracker bear, a title or a line of their texts, is a habit, not a work (product § Errors and edge cases). */
internal const val HABIT = 5

/** The lines of a [text] that say something. */
internal fun linesOf(text: String): Sequence<String> = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }

// What repeats is bounded, or a single class of characters: anybody writes in a public project (product R20).
private val LEFT_OUT = listOf(
    Regex("```[\\s\\S]*?(?:```|$)|<!--[\\s\\S]*?(?:-->|$)|`[^`\n]{1,300}`") to " ",
    Regex("https?://[^\\s)>\\]\"]+") to " ",
    Regex("\\]\\([^)\\s]{0,500}\\)|<[^<>\n]{1,300}>") to " ",
    Regex("(?<![\\w./-])[\\w./-]{0,100}[#!]\\d+") to " ",
)

/** The words of a [text], letters and digits, without case nor accents. */
internal fun wordsOf(text: String): List<String> {
    val folded = fold(text)
    val words = mutableListOf<String>()
    var start = -1
    for (index in 0..folded.length) {
        val inside = index < folded.length && folded[index].isLetterOrDigit()
        if (inside && start < 0) start = index
        if (!inside && start >= 0) {
            words += folded.substring(start, index)
            start = -1
        }
    }
    return words
}

private fun wordTerms(words: List<String>): IntArray = IntArray(words.size) { hash(words[it], 0, words[it].length) }.apply { sort() }

private fun characterTerms(words: List<String>): IntArray {
    val edged = words.map { " $it " }
    val terms = IntArray(edged.sumOf { word -> (SHORTEST..LONGEST).sumOf { (word.length - it + 1).coerceAtLeast(0) } })
    var place = 0
    for (word in edged) for (length in SHORTEST..LONGEST) for (start in 0..word.length - length) terms[place++] = hash(word, start, start + length)
    return terms.apply { sort() }
}

/** A term by its hash (FNV-1a): two terms of a product have the same one too rarely to count. */
private fun hash(text: String, start: Int, end: Int): Int {
    var hash = -0x7ee3623b
    for (index in start until end) hash = (hash xor text[index].code) * 0x01000193
    return hash
}

/** Calls [each] with every term of [sorted] and how many times it is there. */
private inline fun runs(sorted: IntArray, each: (term: Int, times: Int) -> Unit) {
    var start = 0
    while (start < sorted.size) {
        var end = start + 1
        while (end < sorted.size && sorted[end] == sorted[start]) end++
        each(sorted[start], end - start)
        start = end
    }
}

/** In how many texts each term is. */
private class Counting {
    val texts = HashMap<Int, Int>()
    var total = 0

    fun add(sorted: IntArray) {
        total++
        runs(sorted) { term, _ -> texts[term] = (texts[term] ?: 0) + 1 }
    }
}

private class Rarity(private val counted: Counting) {
    fun weigh(sorted: IntArray): TermVector {
        var size = 0
        runs(sorted) { _, _ -> size++ }
        val terms = IntArray(size)
        val weights = FloatArray(size)
        var place = 0
        var squares = 0.0
        runs(sorted) { term, times ->
            val weight = (1 + ln(times.toDouble())) * (1 + ln((1.0 + counted.total) / (1 + (counted.texts[term] ?: 0))))
            terms[place] = term
            weights[place++] = weight.toFloat()
            squares += weight * weight
        }
        val length = sqrt(squares).toFloat()
        for (index in weights.indices) weights[index] /= length
        return TermVector(terms, weights)
    }
}
