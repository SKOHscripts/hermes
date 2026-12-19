package com.skohscripts.hermes.app

import java.text.MessageFormat
import java.util.Locale
import java.util.ResourceBundle

private val CATALOGUE: ResourceBundle = ResourceBundle.getBundle("messages", Locale.ROOT)

/** The text of [key] in the catalogue, with its [arguments] (work-queues R35); a key that the catalogue lacks throws. */
internal fun message(key: String, vararg arguments: Any): String {
    val pattern = CATALOGUE.getString(key)
    // A text without argument is taken as written, so that its apostrophes and braces need no doubling.
    return if (arguments.isEmpty()) pattern else MessageFormat(pattern, Locale.ROOT).format(arguments)
}

/** Every key of the catalogue. */
internal fun messageKeys(): Set<String> = CATALOGUE.keySet()
