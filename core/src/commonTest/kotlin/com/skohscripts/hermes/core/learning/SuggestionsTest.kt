package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** The values that HERMES suggests for what a work item lacks (machine-learning R29). */
class SuggestionsTest {
    private val profile = parseProfile(
        """{"name": "app", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "group/app"},
        "dependencies": {"workflowStates": ["state::ready", "state::done"], "themes": {"prefix": "theme:", "separator": ":"}},
        "categorisation": {"criteria": ["Type=type::", "Theme=theme:", "State=state::"]}}""",
    )
    private val said = mapOf(
        "type::bug" to "crash error broken fails wrong freezes stops lost".split(" "),
        "type::feature" to "add offer allow new support choose propose extend".split(" "),
        "theme:billing:invoices" to "invoice amount total tax payment due credit number".split(" "),
        "theme:search" to "query words index results rank filter match list".split(" "),
    )
    private val common = "page button report user export screen window team".split(" ")
    private val random = Random(7)

    private fun day(number: Int) = "${LocalDate(2025, 1, 1).plus(number, DateTimeUnit.DAY)}"

    /** A work item created on the day of its [number], whose texts speak of [about] and which bears [labels]. */
    private fun item(number: Int, about: List<String>, labels: List<String> = about, open: Boolean = false): RecordedItem {
        val words = about.flatMap { said.getValue(it).shuffled(random).take(4) } + common.shuffled(random).take(3)
        return RecordedItem(number.toLong(), words.take(4).joinToString(" "), words.shuffled(random).joinToString(" "), if (open) WorkItemState.OPEN else WorkItemState.CLOSED, labels, createdAt = "${day(number)}T08:00:00Z")
    }

    private fun types(count: Int) = (1..count).map { item(it, listOf(if (it % 3 == 0) "type::feature" else "type::bug")) }

    /** Each of the [items] labelled so many days after its creation. */
    private fun labelled(items: List<RecordedItem>, after: Int = 2) = items.flatMap { item -> item.labels.map { RecordedEvent(item.number, day(item.number.toInt() + after), EventKind.LABEL_ADDED, it, fromTracker = true) } }

    private fun learned(items: List<RecordedItem>, events: List<RecordedEvent> = emptyList(), made: List<Made> = emptyList(), of: Profile = profile) =
        suggestions(items, events, of, made).associateBy { it.trial.name }

    /**
     * machine-learning R14, R29, R52: an open work item without type gets the one that its words tell, with its share and three work items of that type; one whose words
     * tell nothing gets none, nor does a closed one, nor one that has a type. Under 100 categorised work items, nothing is suggested. A priority is learned as a type is.
     */
    @Test
    fun suggestsWhatTheWordsTell() {
        val lacking = listOf(item(501, listOf("type::bug"), emptyList(), open = true), item(502, listOf("type::feature"), emptyList(), open = true))
        val silent = listOf(
            RecordedItem(503, "Something else", "", WorkItemState.OPEN), item(504, listOf("type::bug"), emptyList()), item(505, listOf("type::bug"), open = true),
        )
        val past = types(120)
        val type = learned(past + lacking + silent).getValue("Type")
        assertEquals(mapOf(501L to "type::bug", 502L to "type::feature"), type.suggested.mapValues { it.value.value })
        for (one in type.suggested.values) {
            assertTrue(one.share in 0.8..1.0 && one.because.size == 3, "$one")
            assertEquals(setOf(one.value), one.because.flatMap { number -> past.first { it.number == number }.labels }.toSet())
        }
        assertEquals(CriterionTrial("Type", "type::", 121, 100, 0, 0, 0, 0, 0.8), type.trial)
        assertEquals(Verdict.PUBLIC, type.trial.verdict)

        val ranked = past.map { it.copy(labels = it.labels + if ("type::bug" in it.labels) "priority::1" else "priority::3") }
        val any = learned(ranked + lacking, of = profile.copy(categorisation = profile.categorisation!!.copy(criteria = listOf("Type=type::", "Priority=priority::"))))
        assertEquals(mapOf(501L to "priority::1", 502L to "priority::3"), any.getValue("Priority").suggested.mapValues { it.value.value })
        assertEquals(type.suggested.keys, any.getValue("Type").suggested.keys)

        // What HERMES wrote under a heading of the profile teaches nothing (R32).
        val waiting = RecordedItem(506, "Something else", "## Waits for\n\n" + said.getValue("type::bug").joinToString(" "), WorkItemState.OPEN)
        val heading = profile.copy(dependencies = profile.dependencies!!.copy(headings = listOf("Waits for")))
        assertEquals(listOf(true, false), listOf(profile, heading).map { 506L in learned(past + waiting, of = it).getValue("Type").suggested })

        val few = learned(types(99) + lacking).getValue("Type")
        assertTrue(few.suggested.isEmpty() && few.trial.categorised == 99)
        assertNull(few.trial.verdict)
    }

    /** machine-learning R29: with fewer than two values that 3 work items bear, or fewer than 10 work items that bear one of these, there is nothing to learn. */
    @Test
    fun asksForTwoValuesAndTenWorkItems() {
        fun best(bugs: Int, features: Int): Suggestion? {
            val items = List(bugs) { item(it + 1, listOf("type::bug")) } + List(features) { item(it + 101, listOf("type::feature")) }
            val read = items.map { WorkItem(it.number, it.title, it.state, "", it.description) }
            val texts = LearnedTexts(read)
            val resemblance = Resemblance(read.asSequence().map(texts::of))
            val vectors = read.map { resemblance.read(texts.of(it)) }
            val close = Closenesses(vectors)
            return Lesson(read.mapIndexed { place, one -> Filled(one, items[place].labels.toSet(), "", late = false) }, vectors.map(close::to)).best("type::", close.to(vectors.first()))
        }
        assertNull(best(12, 0))
        assertNull(best(12, 2))
        assertNull(best(6, 3))
        assertEquals("type::bug", assertNotNull(best(7, 3)).value)
    }

    /**
     * machine-learning R29: a criterion whose values are workflow states has no suggestion; that of the themes asks for 200 categorised work items, learns the most
     * precise theme of each and never suggests one that must be made more precise.
     */
    @Test
    fun leavesOutTheStatesAndTheThemesToSpecify() {
        fun themes(count: Int) = (1..count).map { number ->
            val theme = if (number % 2 == 0) "theme:billing:invoices" else "theme:search"
            item(number, listOf(theme), if (number % 2 == 0) listOf("theme:billing", theme, "state::done") else listOf(theme, "state::done"))
        }
        val lacking = item(501, listOf("theme:billing:invoices"), emptyList(), open = true)
        // Its theme is there, but not precise: it is neither learned nor completed.
        val imprecise = item(502, listOf("theme:billing:invoices"), listOf("theme:billing"), open = true)
        val all = learned(themes(200) + lacking + imprecise)
        assertEquals(setOf("Type", "Theme"), all.keys)
        assertEquals(mapOf(501L to "theme:billing:invoices"), all.getValue("Theme").suggested.mapValues { it.value.value })
        assertEquals(200 to 200, all.getValue("Theme").trial.let { it.categorised to it.least })
        assertNull(learned(themes(199) + lacking).getValue("Theme").trial.verdict)
        assertEquals(emptyList(), suggestions(themes(200), emptyList(), profile.copy(categorisation = null)))
    }

    /**
     * machine-learning R11, R15, R29: each past case is judged with what was known before its day, at the level that the cases before it set; a label put at the
     * creation makes no case. The suggestions show when they are wrong less often than the most frequent value, and not otherwise.
     */
    @Test
    fun judgesItselfOnThePast() {
        val past = types(200)
        val type = learned(past, labelled(past)).getValue("Type").trial
        // The first case is the one that 100 others precede: each was labelled on a day of its own.
        assertEquals(100, type.cases)
        assertTrue(type.suggested > 80 && type.right > type.frequent && type.right >= 0.9 * type.suggested, "$type")
        assertEquals(Verdict.PROVEN, type.verdict)
        assertEquals(0, learned(past, labelled(past, after = 0)).getValue("Type").trial.cases)
        // What a refresh saw without its label, then with it, is a case, even on the day of its creation.
        assertEquals(100, learned(past, labelled(past, after = 0).map { it.copy(fromTracker = false) }).getValue("Type").trial.cases)
        // All labelled on one day: nothing was known before.
        assertEquals(0, learned(past, labelled(past).map { it.copy(day = day(400)) }).getValue("Type").trial.cases)

        // Words that say nothing of the type: nothing to show, and nothing suggested.
        val blind = (1..200).map { number -> item(number, listOf("theme:search"), listOf(if (random.nextInt(3) == 0) "type::feature" else "type::bug")) }
        val refused = learned(blind + item(501, listOf("theme:search"), emptyList(), open = true), labelled(blind)).getValue("Type")
        assertEquals(Verdict.REFUSED, refused.trial.verdict, "${refused.trial}")
        assertTrue(refused.suggested.isEmpty())
        // As right as the most frequent value is not enough.
        assertEquals(Verdict.REFUSED, CriterionTrial("Type", "type::", 200, 100, 100, 80, 72, 72, 0.8).verdict)
        assertEquals(Verdict.REFUSED, CriterionTrial("Type", "type::", 200, 100, 100, 80, 80, 80, 0.8).verdict)
        assertEquals(Verdict.PROVEN, CriterionTrial("Type", "type::", 200, 100, 100, 80, 80, 79, 0.8).verdict)
    }

    /**
     * machine-learning R47: what was refused is not suggested again for that work item; a work item that got a suggestion is learned from, but is no case that
     * proves the model right or wrong; what nobody answered is answered once the work item has a value; the answers count in the level, until none holds.
     */
    @Test
    fun followsTheAnswers() {
        val past = types(200)
        val lacking = item(501, listOf("type::bug"), emptyList(), open = true)
        fun answer(number: Long, applied: Boolean?, value: String = "type::bug") = Made(number, Suggestion("type::", value, 0.97, emptyList()), day(300), applied)
        fun learn(vararg answers: Made) = learned(past + lacking, labelled(past), answers.toList()).getValue("Type")
        assertEquals(setOf(501L), learn().suggested.keys)
        assertTrue(learn(answer(501, false)).suggested.isEmpty())
        assertEquals(setOf(501L), learn(answer(501, false, "type::feature")).suggested.keys)

        // One in three of these ten is a feature: the suggestion was wrong there.
        val helped = learn(*(191L..200L).map { answer(it, null) }.toTypedArray(), answer(501, null))
        assertEquals(200 to 90, helped.trial.let { it.categorised to it.cases })
        assertEquals(Triple(11, 7, 3), helped.trial.let { Triple(it.proposed, it.applied, it.refused) })
        assertEquals(listOf(192L, 195L, 198L), helped.made.filter { it.applied == false }.map { it.number })
        assertEquals(setOf(501L), helped.suggested.keys)
        // 60 refusals beside some 100 cases that were right: under 80 % at every level.
        val tired = learn(*(601L..660L).map { answer(it, false) }.toTypedArray())
        assertNull(tired.trial.level)
        assertEquals(Verdict.REFUSED, tired.trial.verdict)
    }

    /** machine-learning R29: beyond 5,000 work items, the open ones are read, then the closed ones, the latest first. */
    @Test
    fun readsTheLatestWorkItems() {
        val items = (1L..6L).map { WorkItem(it, "Item $it", if (it <= 2) WorkItemState.OPEN else WorkItemState.CLOSED, "", createdAt = "2026-01-0${7 - it}T08:00:00Z") }
        assertEquals(listOf(1L, 2L, 3L, 4L), items.latest(4).map { it.number })
        assertEquals(items, items.latest(6))
    }
}
