package com.skohscripts.hermes.core.product

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ItemRefTest {
    /** product R4: the same number in two trackers is two work items, each written with the name of its tracker; a number alone is given none. */
    @Test
    fun keepsEqualNumbersApart() {
        val refs = listOf(ItemRef("app", 12), ItemRef("lib-2", 12), ItemRef(null, 12))
        assertEquals(listOf("app#12", "lib-2#12", "#12"), refs.map { "$it" })
        assertEquals(3, refs.toSet().size)
        assertEquals(refs, refs.map { ItemRef.parse("$it") })
        assertEquals(ItemRef(null, 12), ItemRef.parse("12"))
        assertNotEquals(ItemRef("app", 12), ItemRef.parse("12"))
        for (text in listOf("", "app", "app#", "app#x", "#", "1.5")) assertEquals(null, ItemRef.parse(text), text)
    }
}
