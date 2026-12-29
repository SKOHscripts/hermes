package com.skohscripts.hermes.core.learning

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResemblanceTest {
    private val texts = listOf("Export the timesheet to a spreadsheet", "Print the timesheet", "Show the map of the stations", "Show the list of the stations")
    private val resemblance = Resemblance(texts.asSequence())
    private fun close(one: String, other: String) = closeness(resemblance.read(one), resemblance.read(other))

    /** product R21: a text is as close as can be to itself, whatever its case and its accents, and is far from another; a rare word counts more than a common one, and a word close to another more than none. */
    @Test
    fun weighsTheRareWords() {
        for (text in texts) assertEquals(1.0, close(text, text), 1e-5)
        assertEquals(1.0, close("Exporter le relevé", "EXPORTER LE RELEVE"), 1e-5)
        assertEquals(0.0, close("Print", "Show"), 1e-9)
        assertEquals(0.0, close("", "Show"), 1e-9)
        assertTrue(close("the spreadsheet", "a spreadsheet") > close("the spreadsheet", "the map"))
        assertTrue(close("station", "stations") > 0.2, "${close("station", "stations")}")
        assertEquals(listOf("Export", "the"), resemblance.shared("the Export of a list", "the spreadsheet: an export", 2))
        assertEquals(emptyList(), resemblance.shared("Print", "Show", 3))
    }

    /** product R21: the text compared is the title and the description, without code, comments of a template, addresses nor references, up to 5,000 characters. */
    @Test
    fun leavesOutWhatIsNotTheText() {
        fun compared(description: String) = wordsOf(comparedText(WorkItem(1, "Title", WorkItemState.OPEN, "", description))).drop(1)
        assertEquals(listOf("before", "after"), compared("Before `some code` after"))
        assertEquals(listOf("before", "after"), compared("Before\n```kotlin\nval code = 1\n```\nafter <!-- say what\nyou see --> https://tracker.example.org/group/app/-/issues/12"))
        assertEquals(listOf("see", "the", "guide", "and"), compared("See [the guide](https://docs.example.org/a) #12, group/lib#7 and !3"))
        assertEquals(1_000, compared("word ".repeat(3_000)).size, "5,000 characters of the description, less those of the title")
    }
}
