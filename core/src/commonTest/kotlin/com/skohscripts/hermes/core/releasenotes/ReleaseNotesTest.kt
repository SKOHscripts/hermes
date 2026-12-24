package com.skohscripts.hermes.core.releasenotes

import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.WorkItemFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReleaseNotesTest {
    private fun section(item: Long, order: Int, body: String = "", included: Boolean = true) = NoteSection(item, "#$item", body, order, included)

    /** release-notes R1: whole numbers from 1 are kept once, in the order typed, with or without "#". */
    @Test
    fun readsTheParentNumbers() {
        assertEquals(listOf(12L, 7L, 30L), parentNumbers(listOf("#12", " 7 ", "", "12", "0", "-3", "4.5", "abc", "#", "30")))
        assertEquals(emptyList(), parentNumbers(emptyList()))
    }

    /** release-notes R9: a new work item comes after the last kept order, so that no two sections share one, and a section no longer returned is dropped. */
    @Test
    fun ordersNewSectionsAfterTheKeptOnes() {
        val kept = listOf(section(12, 0, "edited"), section(14, 5, included = false), section(15, 2))
        val fresh = listOf(section(12, 0, "fresh"), section(16, 1), section(14, 2), section(17, 3))
        assertEquals(
            listOf(section(12, 0, "edited"), section(14, 5, included = false), section(16, 6), section(17, 7)),
            resyncMerge(kept, fresh),
        )
        assertEquals(listOf(section(16, 0)), resyncMerge(emptyList(), listOf(section(16, 4))))
    }

    /** release-notes R15: a draft is ready when it includes a section and each included one has a text; a blank text, a section left out and a draft that includes nothing are told apart. */
    @Test
    fun tellsTheStateOfADraft() {
        fun state(vararg sections: NoteSection) = draftState(ReleaseNote(listOf(1L), "Note", sections.toList()))
        assertEquals(DraftState(2, 0), state(section(1, 0, "text"), section(2, 1, "more")))
        assertTrue(state(section(1, 0, "text")).ready)
        // Blank is what the PDF calls no content: spaces and line ends are no text.
        assertEquals(DraftState(3, 2), state(section(1, 0, "text"), section(2, 1, ""), section(3, 2, " \n\t")))
        assertFalse(state(section(1, 0, "text"), section(2, 1, "")).ready)
        // A section left out is not printed: its empty text is no lack.
        assertEquals(DraftState(1, 0), state(section(1, 0, "text"), section(2, 1, "", included = false)))
        assertTrue(state(section(1, 0, "text"), section(2, 1, "", included = false)).ready)
        // Nothing included, or no section at all: nothing to print.
        assertEquals(DraftState(0, 0), state(section(1, 0, "text", included = false)))
        assertFalse(state(section(1, 0, "text", included = false)).ready)
        assertFalse(state().ready)
    }

    /** release-notes R9: when a read failed, every section is kept, and the new work items are still added. */
    @Test
    fun keepsEverySectionWhenAReadFailed() {
        val kept = listOf(section(12, 0, "edited"), section(15, 1, "mine"))
        assertEquals(listOf(section(12, 0, "edited"), section(15, 1, "mine"), section(16, 2)), resyncMerge(kept, listOf(section(12, 0), section(16, 1)), keepMissing = true))
    }

    /** release-notes R16: an added parent joins the parents once, its new work items come after the last order of the draft in the order read, and a work item the draft already has keeps its section. */
    @Test
    fun addsParentsToADraft() {
        val note = ReleaseNote(listOf(12L), "Note", listOf(section(12, 0, "edited"), section(15, 4, "mine", included = false)), intro = "Summary")
        val grown = withParents(
            note,
            listOf(
                WorkItemFamily(FamilyItem(20, "Fix", "What it fixes"), listOf(FamilyItem(15, "Known", "Fresh"), FamilyItem(21, "Task"))),
                WorkItemFamily(FamilyItem(12, "Again", "Fresh"), listOf(FamilyItem(22, "Other", "Text"))),
            ),
            "Comments",
        )
        assertEquals(listOf(12L, 20L), grown.parents)
        assertEquals(
            listOf(section(12, 0, "edited"), section(15, 4, "mine", included = false), NoteSection(20, "#20 Fix", "What it fixes", 5), NoteSection(21, "#21 Task", "", 6), NoteSection(22, "#22 Other", "Text", 7)),
            grown.sections,
        )
        assertEquals("Note" to "Summary", grown.title to grown.intro)
        // Nothing to add changes nothing, and a first parent of an empty draft starts at 0.
        assertEquals(note, withParents(note, emptyList(), "Comments"))
        assertEquals(listOf(NoteSection(20, "#20 Fix", "", 0)), withParents(ReleaseNote(emptyList(), "Empty", emptyList()), listOf(WorkItemFamily(FamilyItem(20, "Fix"), emptyList())), "Comments").sections)
    }
}
