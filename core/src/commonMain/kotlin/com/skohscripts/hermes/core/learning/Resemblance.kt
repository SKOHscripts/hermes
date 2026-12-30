package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.guards.blockedBySection
import com.skohscripts.hermes.core.guards.fold
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.Profile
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

    /** This text by the terms that [keep] keeps, which weigh as before. */
    internal fun only(keep: (Int) -> Boolean): TermVector = terms.indices.filter { keep(terms[it]) }.let { kept -> TermVector(IntArray(kept.size) { terms[kept[it]] }, FloatArray(kept.size) { weights[kept[it]] }) }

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

    /** Those of the [words] of a [text] that tell something (machine-learning R30): none of the [GRAMMAR], and in few of the texts or in a small share of them. */
    internal fun telling(text: String): TermVector = words(text).only { it !in GRAMMAR && wordRarity.borne(it) <= maxOf(HABIT.toDouble(), TELLING * wordRarity.total) }

    /** The [count] words of both texts that weigh most in what makes them close, as [one] writes them, but for those that tell nothing. */
    fun shared(one: String, other: String, count: Int): List<String> {
        val (here, there) = telling(one) to words(other)
        return one.split(NO_WORD).distinctBy { fold(it) }.filter { it.isNotEmpty() }
            .map { word -> word to wordsOf(word).minOfOrNull { hash(it, 0, it.length).let { term -> here.weight(term) * there.weight(term) } } }
            .filter { it.second.let { weight -> weight != null && weight > 0 } }.sortedByDescending { it.second }.take(count).map { it.first }
    }
}

private val NO_WORD = Regex("[^\\p{L}\\p{N}]+")

/** The closeness of two texts, between 0 and 1: the mean of the cosine of their words and of that of their sequences of characters. */
fun closeness(one: ComparedText, other: ComparedText): Double = ((one.words cosine other.words) + (one.characters cosine other.characters)) / 2

/** The text of a work item that is compared: its title and its description, without what HERMES [wrote], code, comments of a template, addresses nor references. */
fun comparedText(item: WorkItem, wrote: OwnWriting = OwnWriting()): String = item.title + "\n" + comparedText(wrote.outOf(item.description))

/** A [text] without its code, comments of a template, addresses nor references. */
internal fun comparedText(text: String): String = LEFT_OUT.fold(text) { read, (part, by) -> part.replace(read, by) }.take(COMPARED_LENGTH)

/**
 * What HERMES writes itself in the descriptions (machine-learning R32): what stands between its markers, those that it has by default and those of these
 * [profiles], the blocked-by section, under any heading that they accept, and the line of a related work item (product R73); and in the comments, its reminders.
 */
class OwnWriting(profiles: List<Profile> = emptyList()) {
    private val dependencies = profiles.mapNotNull { it.dependencies }
    private val tables = (dependencies + DependencySettings()).map { it.tableMarkers }.distinct()
    private val blocks = ((dependencies + DependencySettings()).map { it.steeringMarkers } + profiles.mapNotNull { it.requestTracker?.steeringSection?.markers } + REQUEST_MARKERS).distinct()
    private val headings = dependencies.flatMap { it.headings }.distinct()
    private val reminders = profiles.mapNotNull { it.categorisation?.reminders?.commentMarker }.distinct()

    /** Whether HERMES wrote the whole [comment]: a reminder (ci-robot R8). */
    fun reminds(comment: String): Boolean = reminders.any { it in comment }

    /** The [description] without it. */
    fun outOf(description: String): String {
        val open = tables.fold(description) { text, one -> text.without(one, " ") }
        // A section goes on to the next heading: what the team wrote under a block is not in it.
        val left = blocks.fold(open) { text, one -> text.without(one, NEXT) }
        return (blockedBySection(left, headings)?.let { left.removeRange(it) } ?: left).replace(NEXT, " ").replace(RELATED, "")
    }
}

/** A heading in place of a block, which ends the section above it. */
private const val NEXT = "\n# -\n"

/** The line that names a related work item by its address, in each language of the interface: the text "link.line" of the application. */
private val RELATED = Regex("^[ \\t]*(?:Related to|En rapport avec) https?://\\S+[ \\t]*$", RegexOption.MULTILINE)

/** The markers that "Settings" gives to the section of a request. */
private val REQUEST_MARKERS = MarkerSettings("<!-- STEERING-REQUEST:START -->", "<!-- STEERING-REQUEST:END -->")

/** This text with [by] in place of each region between these [markers]; a start without an end opens none (guards § Business rules). */
private fun String.without(markers: MarkerSettings, by: String): String {
    val left = StringBuilder()
    var from = 0
    while (true) {
        val start = indexOf(markers.start, from)
        val end = if (start < 0) -1 else indexOf(markers.end, start + markers.start.length)
        if (end < 0) return if (from == 0) this else left.append(substring(from)).toString()
        left.append(substring(from, start)).append(by)
        from = end + markers.end.length
    }
}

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

/** The share of the texts from which a word that they bear tells nothing of any (machine-learning R30). */
private const val TELLING = 0.3

/** The words of the grammar of English and of French, without accents, which tell nothing even where few texts bear them: a small tracker has too few to show it. */
private val GRAMMAR: Set<Int> = """
    a an the this that these those it its i me my we us our you your he him his she her they them their who whom whose which what where when why how
    and or but nor so if then than as of at by for from in into on onto to with without about after before during while until since between through over under out off up down via per
    am is are was were be been being do does did done have has had can could will would shall should may might must not no yes there here also too very just only again all any both each every few more most much many some such other same own because
    don doesn didn isn aren wasn weren won wouldn couldn shouldn hasn haven ve ll re
    le la les l un une des du de d au aux ce c cet cette ces ca cela il elle ils elles on je j tu nous vous me m te t se s lui leur leurs y en mon ma mes ton ta tes son sa ses notre nos votre vos
    et ou ni mais donc car si que qu qui quoi dont quand comme comment pourquoi quel quelle quels quelles a dans sur sous par pour avec sans vers chez entre lors apres avant pendant depuis
    est sont etait etaient sera seront etre ete ai as ont avait avoir peut peuvent doit doivent ne n pas plus moins tres trop aussi alors ainsi tout tous toute toutes chaque meme memes autre autres
""".trim().split(Regex("\\s+")).map { hash(it, 0, it.length) }.toSet()

private class Rarity(private val counted: Counting) {
    val total get() = counted.total

    /** How many texts bear a [term]. */
    fun borne(term: Int): Int = counted.texts[term] ?: 0

    fun weigh(sorted: IntArray): TermVector {
        var size = 0
        runs(sorted) { _, _ -> size++ }
        val terms = IntArray(size)
        val weights = FloatArray(size)
        var place = 0
        var squares = 0.0
        runs(sorted) { term, times ->
            val weight = (1 + ln(times.toDouble())) * (1 + ln((1.0 + counted.total) / (1 + borne(term))))
            terms[place] = term
            weights[place++] = weight.toFloat()
            squares += weight * weight
        }
        val length = sqrt(squares).toFloat()
        for (index in weights.indices) weights[index] /= length
        return TermVector(terms, weights)
    }
}
