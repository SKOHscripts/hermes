package com.skohscripts.hermes.core.links

import kotlin.test.Test
import kotlin.test.assertEquals

class LinksTest {
    /** links R2: commas and semicolons separate; blanks, words, zero and negatives are dropped; a duplicate keeps its first place. */
    @Test
    fun readsWorkItemNumbers() {
        assertEquals(listOf(12L, 15L, 18L), workItemIds("12,15; 18"))
        assertEquals(listOf(15L, 12L), workItemIds(" 15 ,, x, 0, -3, 12, 15 ;12 , 1.5, #7"))
        assertEquals(emptyList(), workItemIds(""))
        assertEquals(emptyList(), workItemIds(" ; , "))
    }
}
