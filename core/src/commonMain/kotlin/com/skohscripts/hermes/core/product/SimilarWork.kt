package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.LearnedTexts
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.learning.Resemblance
import com.skohscripts.hermes.core.learning.TermVector
import com.skohscripts.hermes.core.learning.titleAlone
import com.skohscripts.hermes.core.learning.wordsOf
import com.skohscripts.hermes.core.queues.epochDay

/** How many work items a search gives of a tracker, and of the other side of one whose requests are read whole (machine-learning R30). */
const val SIMILAR_LISTED = 5
const val SIMILAR_ACROSS = 10

/** The same title (machine-learning § Similar work, and the same title): its different words, the closeness of the texts, how close another one is as close, among how many, and the days since a closing. */
private const val TITLE_WORDS = 3
private const val TITLE_CLOSENESS = 0.5
private const val AS_CLOSE = 0.85
private const val TITLE_AMONG = 10
private const val CLOSED_DAYS = 90

/** The texts of the [items] of a product as they are compared, and the words of each: the long part to read, which serves until a text changes. Their characters, ten times larger, are read for the closest ones only. [alive] is asked before each. */
class ReadTexts internal constructor(items: Map<ItemRef, WorkItem>, internal val of: Int, wrote: OwnWriting, alive: () -> Unit) {
    // The first created first: of two as close, the older one.
    internal val written = items.entries.groupBy({ it.key.tracker }) { it.toPair() }.values.flatMap { own ->
        val texts = LearnedTexts(own.map { it.second }, wrote)
        own.map { (ref, item) ->
            alive()
            ref to texts.of(item, times = 1)
        }
    }.sortedWith(compareBy({ items.getValue(it.first).createdAt.orEmpty() }, { it.first.number })).toMap()
    internal val resemblance = Resemblance(written.values.asSequence().onEach { alive() })
    internal val words = written.map { (ref, text) ->
        alive()
        ref to resemblance.words(text)
    }

    private val byTracker = words.groupBy { it.first.tracker }
    private val places = byTracker.values.flatMap { own -> own.mapIndexed { place, (ref) -> ref to place } }.toMap()
    private val before = HashMap<ItemRef, ItemRef?>()

    internal fun characters(ref: ItemRef) = resemblance.characters(written.getValue(ref))

    /** The closest to [ref] of those of its tracker created before it, `null` when it is not close enough or not alone: what the same title asks of the texts, kept with them. [read] holds the characters read so far. */
    internal fun closestBefore(ref: ItemRef, read: MutableMap<ItemRef, TermVector>): ItemRef? {
        if (ref !in before) {
            val near = nearest(resemblance.read(written.getValue(ref)), byTracker.getValue(ref.tracker).subList(0, places.getValue(ref)), TITLE_AMONG) { read.getOrPut(it) { characters(it) } }
            before[ref] = near.firstOrNull()?.takeIf { (_, close) -> close >= TITLE_CLOSENESS && near.count { it.second >= AS_CLOSE * close } <= 2 }?.first
        }
        return before[ref]
    }
}

/** What the texts of the [items] come from: another state, another label or another release changes none. */
private fun written(items: Map<ItemRef, WorkItem>): Int = items.mapValues { (_, it) -> Triple(it.title, it.description, it.createdAt) }.hashCode()

/** The [work items][items] of the trackers of a product as a person searches them (machine-learning R30), without what HERMES [wrote] there, with the texts read [before] when none has changed. It asks [alive], which throws once nobody waits for it, before each text and each title. */
class SimilarWork(items: Map<ItemRef, WorkItem>, before: SimilarWork? = null, wrote: OwnWriting = OwnWriting(), alive: () -> Unit = {}) {
    val texts: ReadTexts = written(items).let { of -> before?.texts?.takeIf { it.of == of } ?: ReadTexts(items, of, wrote, alive) }

    /** What the pages show of each: without the descriptions, which would be held twice. */
    val items: Map<ItemRef, WorkItem> = items.mapValues { it.value.copy(description = "") }

    /** The older work item that has the same title, by the open one that was created after it. */
    val sameTitles: Map<ItemRef, ItemRef> = sameTitles(alive)

    /** The [count] closest work items to that one in one [tracker], [among] its own, which those of another tracker cannot hide (machine-learning § Similar work, and the same title). */
    fun closestIn(tracker: String?, ref: ItemRef, count: Int = SIMILAR_LISTED, among: (WorkItem) -> Boolean = { true }): List<Close> =
        search(texts.written.getValue(ref), count) { it != ref && it.tracker == tracker && among(items.getValue(it)) }

    /** The same for a [title] that names none of them. */
    fun closestIn(tracker: String?, title: String, count: Int = SIMILAR_LISTED, among: (WorkItem) -> Boolean = { true }): List<Close> =
        search(titleAlone(title), count) { it.tracker == tracker && among(items.getValue(it)) }

    private fun search(text: String, count: Int, among: (ItemRef) -> Boolean) = texts.resemblance.let { by ->
        nearest(by.read(text), texts.words.filter { among(it.first) }, count, by.telling(text), texts::characters).map { (ref, close) -> Close(ref, close, by.shared(text, texts.written.getValue(ref), 3)) }
    }

    private fun sameTitles(alive: () -> Unit): Map<ItemRef, ItemRef> {
        // What comes back every week has the same neighbours each time.
        val read = HashMap<ItemRef, TermVector>()
        val titled = texts.words.map { it.first }.groupBy { it.tracker to wordsOf(titleAlone(items.getValue(it).title)).toSet() }.filterKeys { it.second.size >= TITLE_WORDS }
        return titled.values.flatMap { twins ->
            twins.mapIndexedNotNull { rank, ref ->
                alive()
                val item = items.getValue(ref)
                val created = epochDay(item.createdAt)
                if (item.state != WorkItemState.OPEN || created == null) return@mapIndexedNotNull null
                val possible = twins.take(rank).filter { older -> items.getValue(older).let { it.state == WorkItemState.OPEN || (epochDay(it.closedAt) ?: return@filter false) > created - CLOSED_DAYS } }
                if (possible.isEmpty()) null else texts.closestBefore(ref, read)?.takeIf { it in possible }?.let { ref to it }
            }
        }.toMap()
    }
}
