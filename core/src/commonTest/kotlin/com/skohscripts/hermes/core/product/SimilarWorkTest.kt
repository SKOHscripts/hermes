package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A work item, as `app#12`, or `#12` in a product of one tracker. */
private fun item(name: String, title: String, text: String = "", created: String = "2026-03-01", closed: String? = null) = ItemRef.parse(name)!!.let { ref ->
    ref to WorkItem(ref.number, title, if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "", text, createdAt = "${created}T08:00:00Z", closedAt = closed?.let { "${it}T08:00:00Z" })
}

private const val SIGN_IN = "When the session of a person ends, the sign-in page says nothing and the form that they were filling is lost."

/** Works of other subjects, so that the words of a text are not all common. */
private val OTHERS = listOf(
    item("#90", "Print the timesheet of the month", "The accountant prints it on the last day.", "2026-01-01"),
    item("#91", "Draw the stations on a map", "Each station has its colour and its name.", "2026-01-02"),
    item("#92", "Send the invoices by post", "An envelope for each customer.", "2026-01-03"),
) + (100L..139L).map { number -> item("#$number", "Paint the ${"$number".map { 'a' + it.digitToInt() }.joinToString("")}x", created = "2026-01-04") }

class SimilarWorkTest {
    private fun similar(vararg items: Pair<ItemRef, WorkItem>) = SimilarWork((OTHERS + items).toMap())
    private fun ref(name: String) = ItemRef.parse(name)!!
    private fun List<Close>.names() = map { "${it.ref}" }
    private fun SimilarWork.closest(ref: ItemRef) = closestIn(ref.tracker, ref)
    private fun SimilarWork.closest(title: String) = closestIn(null, title)
    private fun SimilarWork.titles() = sameTitles.map { (one, other) -> "$one $other" }

    /** machine-learning R30: the closest work items to one, or to a title, open or closed, the closest first and 5 at most, without itself nor one that shares no word; open or closed ones alone when they are asked. */
    @Test
    fun findsTheClosestWork() {
        val same = similar(
            item("#1", "[Bug] Keep the form when the session ends", SIGN_IN), item("#2", "The form is lost after the session", SIGN_IN, closed = "2026-03-05"),
            item("#3", "The session ends too early"), item("#4", "Zebra"), *(5L..9L).map { item("#$it", "Session $it", "The session of a person, again.") }.toTypedArray(),
        )
        same.closest(ref("#1")).let { found ->
            assertEquals("#2", found.first().ref.toString())
            assertTrue(found.size == 5 && "#1" !in found.names() && "#4" !in found.names() && found.first().words.size == 3, "$found")
        }
        assertEquals("#1", same.closest("fix: keep the form of a session").names().first())
        assertEquals(emptyList(), same.closest("fix: giraffe").names())
        assertEquals(WorkItemState.CLOSED to "", same.items.getValue(ref("#2")).let { it.state to it.description })
        // The closed ones alone are the closest of the closed ones, not what the first lines hold of them.
        assertEquals(listOf("#2"), same.closestIn(null, ref("#1")) { it.state == WorkItemState.CLOSED }.names())
        assertEquals(listOf("#2"), same.closestIn(null, "The form is lost") { it.state == WorkItemState.CLOSED }.names())
    }

    /** machine-learning R30: the closest of one tracker, as many as asked, to a work item or to a title, are not hidden by the closer ones of another, nor is the work item among those of its own. */
    @Test
    fun findsTheClosestOfOneTracker() {
        val product = similar(*(1L..6L).map { item("app#$it", "Keep the form when the session ends", SIGN_IN) }.toTypedArray(), *(1L..11L).map { item("lib#$it", "The form of session $it") }.toTypedArray())
        assertEquals(listOf(10, 3), listOf(10, 3).map { count -> product.closestIn("lib", ref("app#1"), count).filter { it.ref.tracker == "lib" }.size })
        assertEquals((2L..6L).map { "app#$it" }, product.closestIn("app", ref("app#1"), 10).names())
        assertEquals(listOf(10, 6), listOf("lib", "app").map { name -> product.closestIn(name, "Keep the form when the session ends", 10).count { it.ref.tracker == name } })
        assertEquals(emptyList(), product.closestIn("gone", ref("app#1"), 10))
    }

    /** machine-learning R32: two work items are not close by the section that HERMES wrote in both, once it knows the headings of the profile. */
    @Test
    fun leavesOutWhatHermesWrote() {
        val section = "## Blocked by\n\n<!-- BLOCKERS:START -->\n| Blocker | Source | Version | Status | Blocking |\n| --- | --- | --- | --- | --- |\n| #7 | Request | - | New | **blocking** |\n<!-- BLOCKERS:END -->\n\n_Add a work item number or a request link here._"
        val items = (OTHERS + listOf("Zebra", "Giraffe", "Lion", "Tiger", "Otter").mapIndexed { place, title -> item("#${place + 1}", title, section) }).toMap()
        val profile = parseProfile("""{"name": "app", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "group/app"}}""")
        assertEquals(emptyList(), SimilarWork(items, wrote = OwnWriting(listOf(profile.copy(dependencies = DependencySettings(headings = listOf("Blocked by")))))).closest(ref("#1")))
        // Without the profile, its heading and its help line are read as a text of the team.
        assertEquals(4, SimilarWork(items).closest(ref("#1")).size)
    }

    /** machine-learning R30: a line shares a word that tells something, which is no word of the grammar and which 3 work items in 10 bear at most, or five of them; the words of a line are only those. */
    @Test
    fun leavesOutWordsThatTellNothing() {
        val same = similar(item("#1", "Keep the form"), item("#2", "Lose the form"))
        assertEquals(listOf("#1" to listOf("form"), "#2" to listOf("form")), same.closest("Show the form").map { "${it.ref}" to it.words })
        assertEquals(emptyList(), same.closest("Paint the report"))
        // Five work items are too few to say that a word is everywhere, but not that it is one of the grammar.
        val few = SimilarWork((1L..5L).associate { item("#$it", "Session of the $it") })
        assertEquals(List(5) { listOf("session") }, few.closest("The session").map { it.words })
        assertEquals(emptyList(), few.closest("Of the month, à la fin") + few.closest("What is it?"))
        // Eight of some fifty: the title of a duplicate is not a habit of the language.
        val twins = (1L..8L).map { item("#$it", "The editor crashes at the start") } + (10L..49L).map { item("#$it", "Painting $it") }
        assertEquals(5, SimilarWork(twins.toMap()).closest("The editor crashes").size)
    }

    /** machine-learning R30: another state, another label or another release has the texts of before, and shows what is new; another text reads them again. */
    @Test
    fun readsTheTextsOnce() {
        val title = "Keep the form when the session ends"
        fun with(closed: String?, text: String = SIGN_IN) = (OTHERS + item("#1", title, SIGN_IN, "2025-06-01", closed) + item("#2", title, text, "2026-03-10")).toMap()
        val first = SimilarWork(with(null))
        val edited = SimilarWork(with("2025-12-01").mapValues { it.value.copy(labels = listOf("bug"), milestone = "2.0") }, first)
        assertSame(first.texts, edited.texts)
        assertEquals(listOf("#2 #1") to emptyList(), first.titles() to edited.titles())
        assertEquals(WorkItemState.CLOSED to "2.0", edited.items.getValue(ref("#1")).let { it.state to it.milestone })
        assertNotSame(first.texts, SimilarWork(with(null, "Another text."), first).texts)
    }

    /** machine-learning R30: a reading that is cut ends at once, while it reads the texts as while it looks for the same titles. */
    @Test
    fun endsWhenItIsCut() {
        val items = (OTHERS + (1L..9L).map { item("#$it", "The editor crashes at the start", "Case $it") }).toMap()
        var asked = 0
        val whole = SimilarWork(items) { asked++ }
        val each = asked
        assertTrue(each >= 2 * items.size, "$each for ${items.size} texts")
        // The texts of before leave the titles alone to look for.
        asked = 0
        SimilarWork(items, whole) { asked++ }
        assertTrue(asked in 9 until each, "$asked")
        class Cut : RuntimeException()
        for (last in listOf(1, items.size + 1, each)) {
            asked = 0
            assertFailsWith<Cut> { SimilarWork(items) { if (++asked == last) throw Cut() } }
            assertEquals(last, asked)
        }
    }

    /** machine-learning R30: the title counts even when many work items bear it, the lines of a form do not. */
    @Test
    fun keepsATitleThatManyBear() {
        val form = "Steps to reproduce the problem on your machine"
        val same = similar(*(1L..8L).map { item("#$it", "The editor crashes at the start", form) }.toTypedArray(), item("#20", "Colours of the page", form))
        assertEquals(5, same.closest("The editor crashes").size)
        assertTrue("#20" !in same.closest(ref("#1")).names())
        assertEquals(emptyList(), same.closest(form).names().filter { it == "#20" })
    }

    /** machine-learning R30: "Same title as" is said of the open work item created last, when the closest one before it bears the same 3 words or more, whatever their order, their case and what starts the title. */
    @Test
    fun saysTheSameTitle() {
        val first = item("#1", "Keep the form when the session ends", SIGN_IN)
        fun later(title: String, text: String = SIGN_IN) = item("#2", title, text, "2026-03-10")
        assertEquals(listOf("#2 #1"), similar(first, later("feat: the session ends, when: keep the FORM")).titles())
        assertEquals(listOf("#2 #1"), SimilarWork(mapOf(item("#1", "Call `init()` in main"), item("#2", "Call `init()` in main", created = "2026-03-10"))).titles())
        assertEquals(emptyList(), similar(first, later("Keep the form when a session ends")).titles())
        assertEquals(emptyList(), similar(item("#1", "Lost form", SIGN_IN), later("Lost form")).titles())
        // Their texts say something else.
        assertEquals(emptyList(), similar(first, later("Keep the form when the session ends", (1..40).joinToString(" ") { "colour${it}x station${it}y" })).titles())
        assertEquals(emptyList(), similar(item("app#1", "Keep the form when the session ends", SIGN_IN), item("lib#2", "Keep the form when the session ends", SIGN_IN, "2026-03-10")).titles())
    }

    /** machine-learning R30: the other one is open, or was closed less than 90 days before; a closed work item is told nothing. */
    @Test
    fun forgetsAnOldClosing() {
        val title = "Keep the form when the session ends"
        fun with(closed: String?, own: String? = null) = similar(item("#1", title, SIGN_IN, "2025-06-01", closed), item("#2", title, SIGN_IN, "2026-03-10", own)).titles()
        assertEquals(listOf("#2 #1"), with(null))
        assertEquals(listOf("#2 #1"), with("2025-12-11"))
        assertEquals(emptyList(), with("2025-12-10"))
        assertEquals(emptyList(), with(null, own = "2026-03-11"))
    }

    /** machine-learning R30: nothing is said when two others are nearly as close, as for what comes back every week, nor when the closest has another title. */
    @Test
    fun saysNothingInACrowd() {
        val title = "Plan of the week ahead"
        fun week(number: Long) = item("#$number", title, created = "2026-03-0$number")
        assertEquals(listOf("#2 #1", "#3 #1"), similar(week(1), week(2), week(3), week(4)).titles())
        val nearer = item("#2", "The form is lost with the session", SIGN_IN, "2026-03-02")
        assertEquals(emptyList(), similar(item("#1", "Keep the form when", "It is empty again."), nearer, item("#3", "Keep the form when", SIGN_IN, "2026-03-03")).titles())
    }
}
