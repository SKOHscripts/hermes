package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TextRulesTest {
    private val link = Regex("/-/(?:issues|work_items)/(\\d+)")
    private val request = Regex("""requests\.example\.org/issues/(\d+)""")
    private val read = mentioning("group/app", setOf("group/lib"), link, request)

    private fun named(text: String, number: Long = 1) = read(number, text).map { Triple(it.kind, it.project, it.number) }

    private fun item(project: String, number: Long) = Triple(MentionKind.WORK_ITEM, project, number)

    /**
     * machine-learning R40: a text names a work item of a followed project by its number after "#", alone for its
     * own project or after the path of a followed one, or by its web address, and a request of the links by the
     * pattern of the profile. A project that is not followed, a number that is part of a word or of an address, and
     * the work item itself are no mention; what is named twice is kept once, in the order of the text.
     */
    @Test
    fun readsTheMentionsOfAText() {
        assertEquals(listOf(item("group/app", 7)), named("Blocked by #7."))
        assertEquals(listOf(item("group/lib", 3)), named("As in group/lib#3"))
        assertEquals(listOf(item("group/app", 12)), named("See https://tracker.example.org/group/app/-/issues/12#note_4 (done)"))
        assertEquals(listOf(item("group/lib", 5)), named("[the task](https://tracker.example.org/group/lib/-/work_items/5)"))
        assertEquals(listOf(Triple(MentionKind.REQUEST, "", 104L)), named("From https://requests.example.org/issues/104"))

        assertEquals(emptyList(), named("As in group/other#3"))
        assertEquals(emptyList(), named("https://tracker.example.org/group/other/-/issues/12"))
        assertEquals(emptyList(), named("Colour #12ab, character &#12; step#3, page https://example.org/a#4, and itself #1"))
        // The same number in another project is another work item.
        assertEquals(listOf(item("group/lib", 1)), named("As group/lib#1"))

        assertEquals(
            listOf(item("group/app", 7), Triple(MentionKind.REQUEST, "", 104L), item("group/app", 9)),
            named("#7 then https://requests.example.org/issues/104, #7 again and (#9)"),
        )
        // A profile without requests reads none.
        assertEquals(emptyList(), mentioning("group/app", emptySet(), link, null)(1, "From https://requests.example.org/issues/104"))
    }

    /**
     * machine-learning R40: the sentence around a mention goes from the end of the sentence before to its own, on
     * one line, and is cut around the mention beyond 200 characters.
     */
    @Test
    fun keepsTheSentenceAroundAMention() {
        fun sentence(text: String) = read(1, text).single().sentence
        assertEquals("It waits for #7, as said.", sentence("The export is late. It waits for #7, as said. Nothing else."))
        assertEquals("Second line with #7", sentence("First line\nSecond   line\twith #7\nThird line"))
        // A full stop inside a word ends nothing.
        assertEquals("Since v1.2 it needs #7!", sentence("Since v1.2 it needs #7! Really."))

        val middle = sentence("word ".repeat(60) + "#7 " + "tail ".repeat(60))
        assertEquals(SENTENCE_LENGTH, middle.length)
        assertTrue(middle.startsWith("word") || middle.startsWith(" word") || middle.startsWith("ord"), middle)
        assertTrue(" #7 tail" in middle, middle)
        val start = sentence("#7 " + "tail ".repeat(100))
        assertEquals(SENTENCE_LENGTH, start.length)
        assertTrue(start.startsWith("#7 tail"), start)
    }

    /** machine-learning R40: the rule says what it reads with, so that the texts are read again when it changes. */
    @Test
    fun theRulesSayWhatTheyReadWith() {
        val rules = mentionRules("group/app", setOf("group/lib"), link, request)
        assertEquals(rules.signature, mentionRules("group/app", setOf("group/lib"), link, request).signature)
        assertNotEquals(rules.signature, mentionRules("group/app", emptySet(), link, request).signature)
        assertNotEquals(rules.signature, mentionRules("group/app", setOf("group/lib"), link, null).signature)
        assertEquals(listOf(7L), rules.read(1, "After #7").map { it.number })
    }

    private fun said(day: Int, text: String) = HumanComment("Ana Example", text, "2026-03-0${day}T10:00:00Z")

    private fun kept(day: Int, text: String) = RecordedComment("2026-03-0${day}T10:00:00Z", text)

    /**
     * machine-learning R39: the comments read among the last notes of a work item replace those the base holds
     * from the time these notes start at, and every comment when they are all its notes; the author is not kept.
     * The comments read with the history replace every comment up to their latest, and a reading that gives none
     * changes nothing.
     */
    @Test
    fun mergesTheCommentsRead() {
        val held = listOf(kept(1, "First"), kept(2, "Second"), kept(3, "Third"))
        assertEquals(listOf(kept(1, "Only")), afterRefresh(held, RecentComments(listOf(said(1, "Only")))))
        assertEquals(
            listOf(kept(1, "First"), kept(2, "Second, edited"), kept(4, "Fourth")),
            afterRefresh(held, RecentComments(listOf(said(2, "Second, edited"), said(4, "Fourth")), since = "2026-03-02T09:00:00Z")),
        )
        // The last notes are all the tracker's own: the comments from their start leave.
        assertEquals(listOf(kept(1, "First")), afterRefresh(held, RecentComments(emptyList(), since = "2026-03-02T00:00:00Z")))

        assertEquals(
            listOf(kept(1, "First, read"), kept(2, "Second, read"), kept(3, "Third")),
            afterHistory(held, listOf(said(2, "Second, read"), said(1, "First, read"))),
        )
        assertEquals(held, afterHistory(held, emptyList()))
        assertEquals("2026-03-01", dayOf("2026-03-01T10:00:00Z", "2026-03-09"))
        assertEquals("2026-03-09", dayOf("", "2026-03-09"))
    }
}
