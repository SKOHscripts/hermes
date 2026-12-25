package com.skohscripts.hermes.core.protection

/** The fewest characters of a passphrase (encryption R9, R13). */
const val PASSPHRASE_MIN = 12

/** The wrong tries in a row that are answered at once, and the seconds each next one waits (encryption R3). */
const val FREE_TRIES = 3
const val WAIT_SECONDS = 5

/** What is wrong with a passphrase typed twice, to choose or to change it (encryption R9, R11, R13). */
enum class PassphraseProblem { SHORT, DIFFERENT }

/**
 * The characters of [text] as a person counts them: a character that Kotlin keeps in two halves, an emoji or a rare
 * ideogram, counts once.
 */
fun characters(text: CharSequence): Int {
    var count = 0
    var index = 0
    while (index < text.length) {
        index += if (text[index].isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) 2 else 1
        count++
    }
    return count
}

/**
 * What stops [passphrase], typed [again], from being the passphrase of an installation or of a file, or `null`
 * (encryption R9): [PASSPHRASE_MIN] characters or more, of any kind, and the same twice. Nothing else is asked.
 */
fun passphraseProblem(passphrase: CharSequence, again: CharSequence): PassphraseProblem? = when {
    characters(passphrase) < PASSPHRASE_MIN -> PassphraseProblem.SHORT
    !same(passphrase, again) -> PassphraseProblem.DIFFERENT
    else -> null
}

/** Whether [one] and [other] hold the same characters, read to the end of the longer one whatever they hold. */
fun same(one: CharSequence, other: CharSequence): Boolean {
    var difference = one.length xor other.length
    for (index in 0 until maxOf(one.length, other.length)) {
        difference = difference or ((if (index < one.length) one[index].code else 0) xor (if (index < other.length) other[index].code else 0))
    }
    return difference == 0
}

/** The seconds a try waits before it is answered, after [wrong] wrong ones in a row (encryption R3). */
fun waitBeforeTry(wrong: Int): Int = if (wrong >= FREE_TRIES) WAIT_SECONDS else 0
