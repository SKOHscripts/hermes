package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.ReminderSettings
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/**
 * What a project's own history teaches of its words (machine-learning R60), on invented texts: each subject has many words, and a title holds a few of them. On the
 * JVM alone: WALL-E learns nothing, and the debug build of its tests would take minutes to train.
 */
class TrainedTextsTest {
    private val profile = parseProfile(
        """{"name": "app", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "group/app"},
        "dependencies": {"themes": {"prefix": "theme:", "separator": ":"}}, "categorisation": {"criteria": ["Theme=theme:"]}}""",
    )
    private val random = Random(5)
    private fun word() = List(3) { "bdfglmnprstv".random(random).toString() + "aeiou".random(random) }.joinToString("")
    private val subjects = List(6) { List(60) { word() } }
    private val common = List(40) { word() }
    private fun day(number: Int) = LocalDate(2025, 1, 1).plus(number, DateTimeUnit.DAY)
    private fun words(subject: Int, count: Int) = (List(count) { subjects[subject].random(random) } + List(count) { common.random(random) }).shuffled(random).joinToString(" ")

    private val items = (1..420).map { number ->
        val open = number > 400
        RecordedItem(
            number.toLong(), words(number % 6, 3), "", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, if (open) emptyList() else listOf("theme:${number % 6}"), createdAt = "${day(number)}T08:00:00Z",
        )
    }
    private val added = items.flatMap { item -> item.labels.map { RecordedEvent(item.number, "${day(item.number.toInt() + 2)}", EventKind.LABEL_ADDED, it, fromTracker = true) } }
    private val comments = items.associate { it.number to listOf(RecordedComment("${day(it.number.toInt() + 1)}", words(it.number.toInt() % 6, 12))) }
    private val links = (13..420).map { DatedLink(it.toLong(), it - 12L, "${day(it)}") }
    private val byWords = suggestions(items, added, profile).single()
    private fun train(items: List<RecordedItem> = this.items, added: List<RecordedEvent> = this.added, comments: Map<Long, List<RecordedComment>> = this.comments, links: List<DatedLink> = this.links) =
        assertNotNull(trainTexts(items, added, comments, links, profile))
    private val trained by lazy { train() }

    /** machine-learning R16, R60: the same history gives the same vectors, to the byte, and the same figures. */
    @Test
    fun sameHistorySameModel() {
        val again = train()
        assertContentEquals(trained.vectors.seeds, again.vectors.seeds)
        assertContentEquals(trained.vectors.vectors, again.vectors.vectors)
        assertEquals(trained.trials, again.trials)
        assertEquals(TextsRead(420, 0, 420, 408, 400), trained.trials.read)
    }

    /** machine-learning R15, R60: a past case is judged on what was known before its day: neither a comment nor a link of that day or a later one, nor its own theme, nor what came after changes it. */
    @Test
    fun knowsNothingOfTheDayItJudges() {
        val judged = trained.trials.criteria.single().judged
        val last = added.last()
        assertEquals(last.day, judged.last().day)
        fun Iterable<PastSuggestion>.shares() = map { it.day to it.share }
        val other = items.map { if (it.number == last.number) it.copy(labels = listOf("theme:0")) else it }
        val told = train(other, added.map { if (it === last) it.copy(value = "theme:0") else it })
        assertEquals(judged.shares(), told.trials.criteria.single().judged.shares())
        // The four trainings of the trial start before the last case: what is said and linked from its day on reaches only the last training, which serves.
        val late = train(comments = comments + (1L to comments.getValue(1) + RecordedComment(last.day, words(3, 200))), links = links + DatedLink(1, 2, last.day))
        assertEquals(judged, late.trials.criteria.single().judged)
        assertFalse(trained.vectors.vectors.contentEquals(late.vectors.vectors))
        val early = train(comments = comments + (1L to comments.getValue(1) + RecordedComment("${day(3)}", words(3, 200))))
        assertNotEquals(judged, early.trials.criteria.single().judged)
    }

    /**
     * machine-learning R11, R60: on the same past cases, the training gives many more good suggestions than the words, and serves; one that is not right more often than them does not,
     * and the words serve.
     */
    @Test
    fun servesOnlyWhereItWins() {
        val trial = trained.trials.criteria.single()
        assertEquals(byWords.trial, trial.words)
        assertTrue(trial.wins && trial.trained.right > 1.5 * trial.words.right, "$trial")
        assertEquals(Verdict.PROVEN, trial.trained.verdict)
        val served = suggestions(items, added, profile, trained = trained).single()
        assertTrue(served.trial.trained && served.suggested.size > byWords.suggested.size, "${served.suggested.size} of 20, ${byWords.suggested.size} by the words")
        assertTrue(served.suggested.count { (number, one) -> one.value == "theme:${number % 6}" } >= 0.8 * served.suggested.size)
        assertEquals(trial.trained.right, served.trial.right)

        // Nothing but the titles: the words do as well.
        val alone = train(comments = emptyMap(), links = emptyList())
        for ((words, by) in listOf(20 to 20, 100 to 104)) {
            val refused = TrainedTexts(alone.vectors, alone.trials.copy(criteria = listOf(trial.copy(words = trial.words.copy(right = words), trained = trial.trained.copy(right = by)))))
            assertFalse(refused.trials.criteria.single().wins)
            assertEquals(byWords.trial to byWords.suggested, suggestions(items, added, profile, trained = refused).single().let { it.trial to it.suggested })
        }
        // Too few past cases to judge it: nothing is trained.
        assertNull(trainTexts(items.take(240), added.filter { it.number <= 240 }, comments, links, profile))
    }

    /** machine-learning R32, R60: what HERMES wrote itself teaches nothing: neither its block in a description, nor the line of a related work item, nor its reminders in the comments. */
    @Test
    fun learnsNothingThatHermesWrote() {
        val wrote = OwnWriting(listOf(profile.copy(categorisation = profile.categorisation!!.copy(reminders = ReminderSettings("to categorise", "2026-01-01")))))
        val told = train(
            items.map { it.copy(description = "<!-- STEERING:START -->\n${words(3, 40)}\n<!-- STEERING:END -->\n\nRelated to https://gitlab.example.org/group/app/-/issues/7") },
            comments = comments.mapValues { (_, all) -> toRead(all + RecordedComment(all.last().at, words(4, 40) + "\n<!-- categorisation-reminder -->"), wrote) },
        )
        assertContentEquals(trained.vectors.vectors, told.vectors.vectors)
        assertEquals(trained.trials, told.trials)
    }

    /** machine-learning R60: the texts are read again when the work items are a tenth more, up to the 5,000 latest, or after a week. */
    @Test
    fun readsTheTextsAgainWhenTheyGrew() {
        val on = LocalDate(2026, 3, 2)
        val read = TextsRead(1_000, 900, 800, 700, 600)
        assertFalse(textsDue(1_099, read, on, LocalDate(2026, 3, 8)))
        assertTrue(textsDue(1_100, read, on, on))
        assertTrue(textsDue(1_000, read, on, LocalDate(2026, 3, 9)))
        assertFalse(textsDue(20_000, read.copy(items = 5_000), on, on))
        assertEquals((3L..5_002L).toList(), latest((1L..5_002L).map { RecordedItem(it, "", "", WorkItemState.OPEN, createdAt = "2026-01-01") }.reversed()).map { it.number })
    }

    /** machine-learning R39, R60: of the comments of a work item, a training reads what they say, 5,000 characters in all, and their days. */
    @Test
    fun readsTheStartOfTheComments() {
        val read = toRead(listOf(RecordedComment("2026-03-02T10:00:00Z", "a".repeat(4_990)), RecordedComment("2026-03-03T10:00:00Z", "The invoice is wrong"), RecordedComment("2026-03-04T10:00:00Z", "again")), OwnWriting())
        assertEquals(listOf("2026-03-02" to 4_990, "2026-03-03" to 9), read.map { it.at to it.body.length })
    }
}
