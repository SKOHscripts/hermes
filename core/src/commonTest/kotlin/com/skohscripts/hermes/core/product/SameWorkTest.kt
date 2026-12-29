package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.Resemblance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A work item of the tracker that [ref] names, as `app#12`. */
private fun work(ref: String, title: String, description: String = "", created: String = "2026-12-01", closed: String? = null) =
    ItemRef(ref.substringBefore('#'), ref.substringAfter('#').toLong()) to WorkItem(
        ref.substringAfter('#').toLong(), title, if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", description, createdAt = "${created}T08:00:00Z", closedAt = closed?.let { "${it}T08:00:00Z" },
    )

private const val SIGN_IN = "When the session of a person ends, the sign-in page says nothing and the form that they were filling is lost."

/** Two works of another subject each, so that the words of a text are not all common. */
private val OTHERS = listOf(
    work("app#90", "Print the timesheet of the month", "The accountant prints it on the last day.", closed = "2026-10-01", created = "2026-09-01"),
    work("lib#90", "Draw the stations on a map", "Each station has its colour and its name.", closed = "2026-10-01", created = "2026-09-01"),
    work("web#90", "Send the invoices by post", "An envelope for each customer.", closed = "2026-10-01", created = "2026-09-01"),
)

class SameWorkTest {
    private fun ref(name: String) = ItemRef(name.substringBefore('#'), name.substringAfter('#').toLong())
    private fun pair(one: String, other: String) = setOf(ref(one), ref(other))
    private fun found(vararg items: Pair<ItemRef, WorkItem>): List<Alike> = (items.toList() + OTHERS).toMap().let { all -> alike(all, all.filterValues { it.state == WorkItemState.OPEN || (it.closedAt ?: "") >= "2026-11-27" }.keys) }
    private fun shown(works: List<SameWork>) = works.map { work -> work.items.map { "$it" }.sorted().joinToString(" ") }

    /** product R21: the same title and close texts in two trackers, or closer texts under another title, are proposed; those of three trackers make one proposal; the same titles come first. */
    @Test
    fun proposesTheSameWork() {
        val same = found(work("app#1", "Keep the form when the session ends", SIGN_IN), work("lib#2", "keep the form when the session-ends", "$SIGN_IN Seen in lib."))
        assertEquals(listOf("app#1 lib#2"), shown(sameWork(same)))
        assertTrue(same.single().sameTitle)
        val other = found(work("app#1", "Keep the form when the session ends", SIGN_IN), work("lib#2", "The form is lost when the session ends", SIGN_IN))
        assertEquals(listOf("app#1 lib#2"), shown(sameWork(other)))
        assertTrue(!other.single().sameTitle && other.single().closeness >= SAME_WORK_CLOSENESS, "$other")
        val three = found(work("app#1", "Keep the form", SIGN_IN), work("lib#2", "Keep the form", SIGN_IN), work("web#3", "Keep the form", SIGN_IN, closed = "2026-12-10"))
        assertEquals(listOf("app#1 lib#2 web#3"), shown(sameWork(three)))
        // Each work item is in one proposal, beside one of each other tracker: the closest.
        val two = found(work("app#1", "Keep the form", SIGN_IN), work("lib#2", "Keep the form", SIGN_IN), work("lib#3", "Keep the form", "$SIGN_IN Seen on a phone, on a tablet and on a watch."))
        assertEquals(listOf("app#1 lib#2"), shown(sameWork(two)))
        assertEquals(listOf("app#1 lib#2", "app#4 web#5"), shown(sameWork(other + Alike(ref("app#4"), ref("web#5"), true, 0.6))).sorted())
        assertEquals("app#4 web#5", shown(sameWork(other + Alike(ref("app#4"), ref("web#5"), true, 0.6))).first())
    }

    /** product R21: nothing is proposed for texts too far, in one tracker, created 31 days apart, both closed for long, or for a title and a text that a tracker uses again and again. */
    @Test
    fun proposesNothingUnderTheThreshold() {
        val one = work("app#1", "Keep the form when the session ends", SIGN_IN)
        fun with(vararg others: Pair<ItemRef, WorkItem>) = shown(sameWork(found(one, *others)))
        assertEquals(emptyList(), with(work("lib#2", "Say why the session ends", "The person reads the reason and the hour.")))
        // The same title of two lists of things to do.
        assertEquals(emptyList(), with(work("lib#2", "Keep the form when the session ends", "Colours, fonts, margins and icons of every button; the help, the legal notice, the licence and the credits; the logo of the partners.")))
        assertEquals(emptyList(), with(work("app#2", "Keep the form when the session ends", SIGN_IN)))
        assertEquals(emptyList(), with(work("lib#2", "Keep the form when the session ends", SIGN_IN, created = "2026-10-31")))
        assertEquals(listOf("app#1 lib#2"), with(work("lib#2", "Keep the form when the session ends", SIGN_IN, created = "2026-11-01", closed = "2026-11-02")))
        val old = { ref: String -> work(ref, "Keep the form", SIGN_IN, created = "2026-10-01", closed = "2026-10-20") }
        assertEquals(emptyList(), shown(sameWork(found(old("app#1"), old("lib#2")))))
        val weekly = (1..6).map { work("app#$it", "Weekly review", "Read the list.") }.toTypedArray()
        assertEquals(emptyList(), shown(sameWork(found(*weekly, work("lib#2", "Weekly review", "Read the list.")))))
        assertEquals(1, sameWork(found(*weekly.drop(1).toTypedArray(), work("lib#2", "Weekly review", "Read the list."))).size)
        assertEquals(emptyList(), shown(sameWork(found(work("app#1", "Release", "Of the month."), work("lib#2", "Release", "Of spring, with its notes.")))))
        // Without a description, their texts are the same word, which says nothing.
        assertEquals(emptyList(), shown(sameWork(found(work("app#1", "Release"), work("lib#2", "Release")))))
    }

    /** product R21, R23: a pair refused, linked or mentioned is not proposed, and no proposal of three holds a pair refused, even through one confirmed. */
    @Test
    fun neverProposesARefusal() {
        val three = found(work("app#1", "Keep the form", SIGN_IN), work("lib#2", "Keep the form", SIGN_IN), work("web#3", "Keep the form", SIGN_IN))
        assertEquals(emptyList(), shown(sameWork(three.take(1), refused = setOf(three[0].let { setOf(it.one, it.other) }))))
        assertEquals(emptyList(), shown(sameWork(three.take(1), tied = setOf(three[0].let { setOf(it.one, it.other) }))))
        val without = sameWork(three, refused = setOf(pair("lib#2", "web#3"))).single()
        assertTrue(without.items.size == 2 && ref("app#1") in without.items, "$without")
        assertEquals(emptyList(), shown(sameWork(three, refused = setOf(pair("lib#2", "web#3")), same = listOf(pair("app#1", "lib#2")))))
    }

    /** product R21, R25: what a person confirmed counts as one, and another that looks like it is proposed with all of it; the insights read what is confirmed and what is proposed. */
    @Test
    fun joinsWhatIsConfirmed() {
        val items = listOf(work("app#1", "Keep the form", SIGN_IN), work("lib#2", "Keep the form", SIGN_IN, created = "2026-12-02"), work("web#3", "Keep the form", SIGN_IN, created = "2026-12-03"))
        val three = found(*items.toTypedArray())
        assertEquals(emptyList(), shown(sameWork(three, same = listOf(items.map { it.first }.toSet()))))
        val third = sameWork(three.filter { ref("lib#2") !in setOf(it.one, it.other) }, same = listOf(pair("app#1", "lib#2"))).single()
        assertEquals(setOf(ref("app#1"), ref("lib#2"), ref("web#3")), third.items)
        assertEquals(1, third.why.size)
        assertEquals(listOf(pair("app#1", "lib#2") + ref("web#3"), pair("app#4", "lib#5")), groupsOf(listOf(pair("app#1", "lib#2"), pair("app#4", "lib#5"), pair("lib#2", "web#3"))).sortedByDescending { it.size })
        assertEquals(listOf(items.map { it.first }.toSet()), sameWorks(three, items.toMap(), emptySet(), emptyList()))
        assertEquals(listOf(pair("app#1", "lib#90")), sameWorks(emptyList(), items.toMap(), emptySet(), listOf(pair("app#1", "lib#90"))))
        // One opened in both by one gesture was moved, unless a person says that they are the same work.
        val moved = listOf(work("app#1", "Keep the form", SIGN_IN), work("lib#2", "Keep the form", SIGN_IN, closed = "2026-12-02"))
        assertEquals(emptyList(), sameWorks(found(*moved.toTypedArray()), moved.toMap(), emptySet(), emptyList()))
        assertEquals(listOf(pair("app#1", "lib#2")), sameWorks(found(*moved.toTypedArray()), moved.toMap(), emptySet(), listOf(pair("app#1", "lib#2"))))
    }

    /** product R22: the closest work items of each other tracker, whatever their age, with the words of both that weigh most; none that shares no word. */
    @Test
    fun givesTheClosestItems() {
        val items = (OTHERS + listOf(work("app#1", "Keep the form when the session ends", SIGN_IN), work("lib#2", "The session ends too early", created = "2026-01-01", closed = "2026-01-02"), work("lib#3", "Keep the form", SIGN_IN), work("web#4", "Zebra"))).toMap()
        val written = ownTexts(items)
        val near = closest(ref("app#1"), written, Resemblance(written.values.asSequence()))
        assertEquals(setOf<String?>("lib", "web"), near.keys)
        assertEquals(listOf("lib#3", "lib#2"), near.getValue("lib").take(2).map { "${it.ref}" })
        assertTrue(ref("web#4") !in near.getValue("web").map { it.ref })
        assertEquals(1, closest(ref("app#1"), written, Resemblance(written.values.asSequence()), 1).getValue("lib").size)
        near.getValue("lib").first().let { assertTrue(it.closeness > 0.75 && it.words.size == 3, "$it") }
        assertTrue("session" in near.getValue("lib")[1].words, "$near")
    }
}
