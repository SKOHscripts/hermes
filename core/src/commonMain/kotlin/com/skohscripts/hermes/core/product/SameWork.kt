package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.guards.fold
import com.skohscripts.hermes.core.learning.ComparedText
import com.skohscripts.hermes.core.learning.HABIT
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.learning.Resemblance
import com.skohscripts.hermes.core.learning.TermVector
import com.skohscripts.hermes.core.learning.comparedText
import com.skohscripts.hermes.core.learning.linesOf
import com.skohscripts.hermes.core.queues.epochDay

/** The days between the creations of two work items that are the same work, at most (product R21). */
const val SAME_WORK_DAYS = 30

/** From which closeness two texts of other titles are proposed as the same work (product § Business rules). */
const val SAME_WORK_CLOSENESS = 0.75

/** From which closeness two texts of the same title are: a title that two teams use may name another list of things to do (product § Business rules). */
const val SAME_TITLE_CLOSENESS = 0.55

/** Two work items of two trackers that look like the same work (product R21): their texts are close, less so when their titles are the [same][sameTitle]. */
data class Alike(val one: ItemRef, val other: ItemRef, val sameTitle: Boolean, val closeness: Double)

/** What is compared of a [title]: without case, accents, spaces or hyphens (product R16); `null` for one of a single word. */
private fun titleKey(title: String): String? = if (fold(title).none { it.isWhitespace() }) null else compared(title)

/** The text of each of the [items] that is compared, without what HERMES [wrote] nor the lines that are a habit of its tracker: those of a form or of a template. */
fun ownTexts(items: Map<ItemRef, WorkItem>, wrote: OwnWriting = OwnWriting()): Map<ItemRef, String> {
    val texts = items.mapValues { (_, item) -> comparedText(item, wrote) }
    val borne = HashMap<Pair<String?, String>, Int>()
    for ((ref, text) in texts) for (line in linesOf(text).toSet()) (ref.tracker to line).let { borne[it] = (borne[it] ?: 0) + 1 }
    return texts.mapValues { (ref, text) -> linesOf(text).filter { borne.getValue(ref.tracker to it) <= HABIT }.joinToString("\n") }
}

/**
 * The pairs of the [items] of a product that look like the same work (product R21): in two trackers, created within 30 days of each other.
 * One at least is [live], or both look like one that is; those with an open one come first. [written] are their texts, and [resemblance] what those are compared by.
 */
fun alike(items: Map<ItemRef, WorkItem>, live: Set<ItemRef>, written: Map<ItemRef, String> = ownTexts(items), resemblance: Resemblance = Resemblance(written.values.asSequence())): List<Alike> {
    class One(val ref: ItemRef, val day: Int, val title: String?)
    val habits = items.entries.groupingBy { (ref, item) -> ref.tracker to titleKey(item.title) }.eachCount().filterValues { it > HABIT }.keys.map { it.second }.toSet()
    // A text of one word is its title, which says nothing by itself.
    val dated = items.filterKeys { ref -> written.getValue(ref).any { it.isWhitespace() } }.mapNotNull { (ref, item) -> epochDay(item.createdAt)?.let { One(ref, it.toInt(), titleKey(item.title)?.takeIf { key -> key !in habits }) } }.sortedBy { it.day }
    fun near(asked: (ItemRef, ItemRef) -> Boolean, each: (One, One) -> Unit) {
        for ((place, one) in dated.withIndex()) {
            var next = place + 1
            while (next < dated.size && dated[next].day - one.day <= SAME_WORK_DAYS) {
                val other = dated[next++]
                if (one.ref.tracker != other.ref.tracker && asked(one.ref, other.ref)) each(one, other)
            }
        }
    }
    val withLive = { one: ItemRef, other: ItemRef -> one in live || other in live }
    val compared = HashSet<ItemRef>()
    near(withLive) { one, other -> compared += one.ref; compared += other.ref }
    val words = compared.associateWith { resemblance.words(written.getValue(it)) }
    val characters = HashMap<ItemRef, TermVector>()
    fun charactersOf(ref: ItemRef) = characters.getOrPut(ref) { resemblance.characters(written.getValue(ref)) }
    val found = mutableListOf<Alike>()
    val compare = { one: One, other: One ->
        val sameTitle = one.title != null && one.title == other.title
        val bar = if (sameTitle) SAME_TITLE_CLOSENESS else SAME_WORK_CLOSENESS
        val byWords = words.getValue(one.ref) cosine words.getValue(other.ref)
        // Their characters, longer to read, cannot make the rest alone: most pairs stop here.
        if (byWords >= 2 * bar - 1) {
            val close = (byWords + (charactersOf(one.ref) cosine charactersOf(other.ref))) / 2
            if (close >= bar) found += Alike(one.ref, other.ref, sameTitle, close)
        }
    }
    near(withLive, compare)
    val met = found.flatMapTo(HashSet()) { listOf(it.one, it.other) }
    near({ one, other -> !withLive(one, other) && one in met && other in met }, compare)
    return found.sortedByDescending { items.getValue(it.one).state == WorkItemState.OPEN || items.getValue(it.other).state == WorkItemState.OPEN }
}

/** What HERMES proposes as one work (product R21): its [items], one of each tracker, and why: the [Alike] pairs between those that no answer joins yet. */
data class SameWork(val items: Set<ItemRef>, val why: List<Alike>) {
    val sameTitle: Boolean get() = why.all { it.sameTitle }

    /** That of the two that look the least alike. */
    val closeness: Double get() = why.minOf { it.closeness }
}

/** Two work items, whichever comes first. */
typealias ItemPair = Set<ItemRef>

/**
 * The proposals that the pairs [found] make (product R21), the closest first. Each work item is in one at most, beside one of each other
 * tracker, and looks like each of the others or like one that a person said is the [same] work as it. Neither the pairs [tied] by a link or
 * a mention nor those [refused] are proposed, and no proposal holds a pair refused.
 */
fun sameWork(found: List<Alike>, tied: Set<ItemPair> = emptySet(), refused: Set<ItemPair> = emptySet(), same: List<Set<ItemRef>> = emptyList()): List<SameWork> {
    val joined = same.flatMap { group -> group.map { it to group } }.toMap()
    fun of(ref: ItemRef) = joined[ref] ?: setOf(ref)
    val asked = found.filter { setOf(it.one, it.other).let { pair -> pair !in tied && pair !in refused } && it.other !in of(it.one) }
    val alike = asked.groupBy { setOf(of(it.one), of(it.other)) }
    // Each proposal in the making, as the groups that it joins.
    val made = HashMap<Set<ItemRef>, List<Set<ItemRef>>>()
    fun making(group: Set<ItemRef>) = made[group] ?: listOf(group)
    for (pair in asked.sortedWith(compareByDescending<Alike> { it.sameTitle }.thenByDescending { it.closeness })) {
        val (some, others) = making(of(pair.one)) to making(of(pair.other))
        if (some === others) continue
        val (here, there) = some.flatten() to others.flatten()
        val apart = here.any { one -> there.any { one.tracker == it.tracker || setOf(one, it) in refused } }
        if (apart || some.any { one -> others.any { setOf(one, it) !in alike } }) continue
        (some + others).let { all -> for (group in all) made[group] = all }
    }
    return made.values.distinct().map { groups ->
        SameWork(groups.flatten().toSet(), groups.flatMapIndexed { place, one -> groups.drop(place + 1).flatMap { alike.getValue(setOf(one, it)) } })
    }.sortedWith(compareByDescending<SameWork> { it.sameTitle }.thenByDescending { it.closeness })
}

/** Whether [one] looks like [other] moved to another tracker, or opened in both by one gesture: the texts cannot tell the two (product R11). */
fun looksMoved(one: WorkItem, other: WorkItem): Boolean =
    compared(one.title) == compared(other.title) && one.description == other.description && one.createdAt != null && one.createdAt.take(SECOND) == other.createdAt?.take(SECOND)

/** The length of a time to the second, `2026-12-27T10:00:00`. */
private const val SECOND = 19

/** The work items among [items] that are one work, for the insights (insights K3): what a person said is the [same], and what the pairs [found] propose, linked or not, but for one that is closed since it was moved. */
fun sameWorks(found: List<Alike>, items: Map<ItemRef, WorkItem>, refused: Set<ItemPair>, same: List<Set<ItemRef>>): List<Set<ItemRef>> {
    val asked = found.filter { pair -> items[pair.one]?.let { one -> items[pair.other]?.let { one.state == it.state || !looksMoved(one, it) } } == true }
    val proposed = sameWork(asked, refused = refused, same = same).map { it.items }
    return proposed + same.filter { group -> proposed.none { it.containsAll(group) } }
}

/** The groups that the [pairs] make, each work item in one. */
fun <T> groupsOf(pairs: Collection<Set<T>>): List<Set<T>> = pairs.fold(emptyList()) { groups, pair ->
    val (met, others) = groups.partition { group -> pair.any { it in group } }
    others + listOf(met.flatten().toSet() + pair)
}

/** A work item close to another (product R22): how much, and the [words] of both that count most. */
data class Close(val ref: ItemRef, val closeness: Double, val words: List<String>)

/** How many work items, those of the closest words, have their characters compared too (product R22, machine-learning R30). */
private const val BY_WORDS = 100

/** The [count] of the work items [among], each with its words, that are the closest to [own], the closest first; none that shares no word, nor none of those that are [telling]. */
internal fun nearest(own: ComparedText, among: List<Pair<ItemRef, TermVector>>, count: Int, telling: TermVector = own.words, characters: (ItemRef) -> TermVector): List<Pair<ItemRef, Double>> =
    among.map { it to (own.words cosine it.second) }.filter { it.second > 0 }.sortedByDescending { it.second }.asSequence().filter { (one) -> (telling cosine one.second) > 0 }.take(BY_WORDS)
        .map { (one, byWords) -> one.first to (byWords + (own.characters cosine characters(one.first))) / 2 }.sortedByDescending { it.second }.take(count).toList()

/** The [count] work items of each other tracker that are the closest to [ref] by the texts [written] (product R22), the closest first. */
fun closest(ref: ItemRef, written: Map<ItemRef, String>, resemblance: Resemblance, count: Int = 3): Map<String?, List<Close>> {
    val text = written.getValue(ref)
    val (own, telling) = resemblance.read(text) to resemblance.telling(text)
    return written.entries.filter { it.key.tracker != ref.tracker }.groupBy { it.key.tracker }.mapValues { (_, all) ->
        nearest(own, all.map { it.key to resemblance.words(it.value) }, count, telling) { resemblance.characters(written.getValue(it)) }.map { (one, close) -> Close(one, close, resemblance.shared(text, written.getValue(one), 3)) }
    }
}

/** A work item, whatever name the profile gives its tracker: the address and the project of the tracker, and its number. */
data class ItemAddress(val tracker: String, val project: String, val number: Long)

/** What a person says of two work items (product R23): what the first is for the second. */
enum class Said { SAME_WORK, MOVED, RELATED, BLOCKS, REFUSED }

/** What a person [said] of two work items (product R23), and its [day]. */
data class AnsweredPair(val one: ItemAddress, val other: ItemAddress, val said: Said, val day: String)
