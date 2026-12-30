package com.skohscripts.hermes.app

import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import java.text.MessageFormat
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import java.util.ResourceBundle

// No fallback to the language of the machine: English is the catalogue without a language.
private fun catalogue(language: String): ResourceBundle =
    ResourceBundle.getBundle("messages", Locale.forLanguageTag(language), ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES))

@Volatile
private var CATALOGUE: ResourceBundle = catalogue("en")

/** Takes the texts of the pages from the catalogue of [language], the one the profile names (work-queues R35). */
internal fun useLanguage(language: String) {
    CATALOGUE = catalogue(language)
}

/** A space before a mark that French sets apart: the mark ends its word, a sentence or a bracket, so that "::" and a time are left alone. */
private val BEFORE_MARK = Regex(" (?=[;:!?](?:[\\s)\\]»]|$))")

/** An apostrophe of an elision: it stands between two letters, which a quoted word and an option never have. */
private val ELISION = Regex("(?<=\\p{L})'(?=\\p{L})")

/**
 * [text] with the typography of French (application-theme R25): a narrow no-break space before ";", ":", "!" and
 * "?" where the text has a space, a no-break space inside « », and the typographic apostrophe. Only the spaces
 * that the text has change: a time, an option and a path are left as they are.
 */
internal fun frenchTypography(text: String): String =
    ELISION.replace(BEFORE_MARK.replace(text, "\u202F"), "\u2019").replace("\u00AB ", "\u00AB\u00A0").replace(" \u00BB", "\u00A0\u00BB")

/**
 * The text of [key] for a page, with its [arguments] (work-queues R35); a key that the catalogue lacks throws. A
 * French text follows the typography of French (application-theme R25): the pattern is changed before its
 * arguments are put in, so that what the profile and the tracker bring is written as it is.
 */
internal fun message(key: String, vararg arguments: Any): String {
    val pattern = CATALOGUE.getString(key)
    if (CATALOGUE.locale.language != "fr") return if (arguments.isEmpty()) pattern else MessageFormat(pattern, Locale.ROOT).format(arguments)
    // A text without argument is taken as written; in a pattern a doubled apostrophe is one, which the typographic one replaces.
    return if (arguments.isEmpty()) frenchTypography(pattern) else MessageFormat(frenchTypography(pattern.replace("''", "\u2019")), Locale.FRENCH).format(arguments)
}

/**
 * The text of [key] as the catalogue holds it, with its [arguments]: for a file that HERMES gives to download and
 * for a terminal, which the typography of a page (application-theme R25) does not reach.
 */
internal fun catalogueText(key: String, vararg arguments: Any): String {
    val pattern = CATALOGUE.getString(key)
    // A text without argument is taken as written, so that its apostrophes and braces need no doubling.
    return if (arguments.isEmpty()) pattern else MessageFormat(pattern, Locale.ROOT).format(arguments)
}

/**
 * The colon between a name and what follows it, where a page composes the two (application-theme R25): French sets
 * a narrow no-break space before it.
 */
internal fun colon(): String = if (CATALOGUE.locale.language == "fr") "\u202F: " else ": "

/**
 * [value] to [places] decimals as a person reads it (application-theme R25): with the decimal mark of the language of
 * the pages. What a program reads is not written with it.
 */
internal fun decimal(value: Double, places: Int = 1): String = localDecimal("%.${places}f".format(Locale.ROOT, value))

/** [number], one number written with a point, with the decimal mark of the language of the pages (application-theme R25). */
internal fun localDecimal(number: String): String = if (CATALOGUE.locale.language == "fr") number.replace('.', ',') else number

/** The name of the day of the week of [day], in the language of the pages. */
internal fun weekday(day: LocalDate): String = DayOfWeek.of(day.dayOfWeek.isoDayNumber).getDisplayName(TextStyle.FULL, if (CATALOGUE.locale.language == "fr") Locale.FRENCH else Locale.ENGLISH)

/** Every key of the catalogue. */
internal fun messageKeys(): Set<String> = CATALOGUE.keySet()
