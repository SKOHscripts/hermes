package com.skohscripts.hermes.app

import java.text.MessageFormat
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

/** The text of [key] in the catalogue, with its [arguments] (work-queues R35); a key that the catalogue lacks throws. */
internal fun message(key: String, vararg arguments: Any): String {
    val pattern = CATALOGUE.getString(key)
    // A text without argument is taken as written, so that its apostrophes and braces need no doubling.
    return if (arguments.isEmpty()) pattern else MessageFormat(pattern, Locale.ROOT).format(arguments)
}

/** Every key of the catalogue. */
internal fun messageKeys(): Set<String> = CATALOGUE.keySet()
