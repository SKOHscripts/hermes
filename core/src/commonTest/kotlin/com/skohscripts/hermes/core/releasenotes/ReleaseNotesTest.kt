package com.skohscripts.hermes.core.releasenotes

import kotlin.test.Test
import kotlin.test.assertEquals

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

    /** release-notes R9: when a read failed, every section is kept, and the new work items are still added. */
    @Test
    fun keepsEverySectionWhenAReadFailed() {
        val kept = listOf(section(12, 0, "edited"), section(15, 1, "mine"))
        assertEquals(listOf(section(12, 0, "edited"), section(15, 1, "mine"), section(16, 2)), resyncMerge(kept, listOf(section(12, 0), section(16, 1)), keepMissing = true))
    }
}
