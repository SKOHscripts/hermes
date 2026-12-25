package com.skohscripts.hermes.core.protection

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PassphraseTest {
    /**
     * encryption R9: a passphrase has 12 characters or more, of any kind, and is typed the same twice; a character
     * kept in two halves counts once, and nothing else is asked of it.
     */
    @Test
    fun asksForTwelveCharactersTypedTwice() {
        assertEquals(PassphraseProblem.SHORT, passphraseProblem("eleven char", "eleven char"))
        assertNull(passphraseProblem("twelve chars", "twelve chars"))
        assertNull(passphraseProblem("aaaaaaaaaaaa", "aaaaaaaaaaaa"))
        assertNull(passphraseProblem("été à la mer", "été à la mer"))
        assertEquals(PassphraseProblem.DIFFERENT, passphraseProblem("twelve chars", "twelve charS"))
        assertEquals(PassphraseProblem.DIFFERENT, passphraseProblem("twelve chars", "twelve chars "))
        // Six emoji are six characters, although Kotlin keeps twelve halves.
        assertEquals(6, characters("😀😀😀😀😀😀"))
        assertEquals(PassphraseProblem.SHORT, passphraseProblem("😀😀😀😀😀😀", "😀😀😀😀😀😀"))
        assertEquals(0, characters(""))
        assertTrue(same("", ""))
        assertFalse(same("a", ""))
    }

    /** encryption R3: the first three wrong tries in a row are answered at once, and each next one waits 5 seconds. */
    @Test
    fun waitsAfterTheThirdWrongTry() {
        assertEquals(listOf(0, 0, 0, 5, 5, 5), (0..5).map(::waitBeforeTry))
    }
}
