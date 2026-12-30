package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.Permission
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

/** The words of the interface (application-theme R32, R33). */
class WordsTest {
    private fun catalogue(file: String) = Properties().apply {
        WordsTest::class.java.getResourceAsStream("/$file")!!.reader(Charsets.UTF_8).use(::load)
    }.entries.associate { it.key as String to it.value as String }

    private val catalogues = mapOf("en" to catalogue("messages.properties"), "fr" to catalogue("messages_fr.properties"))

    /** A retired word, its language, and the starts of the keys that may still hold it. */
    private class Retired(val language: String, val word: String, val keptBy: List<String>)

    // Where the reader must find the object in the tracker, or reads what HERMES writes there.
    private val tracker = listOf("settings.help.", "run.", "held.", "preview.", "sync.run", "sync.step.", "product.lacks.")
    private val past = listOf("backfill.", "learning.", "home.learning.", "feature.", "settings.help.learning", "unlock.startOver", "productRelease.growth.unread", "suggest.", "trackers.history", "trackers.address.missing", "trackers.takeOut.stays", "trackers.problem.history", "trackers.problem.ownHistory", "trackers.renamed", "trackers.test.long", "tip.followed-requests")

    private val retired = listOf(
        Retired("en", "milestone", tracker),
        Retired("fr", "jalon", tracker),
        // The number of a software (that of a component of a release note too), or the target version of a request.
        Retired("en", "version", listOf("releaseNote.field.version", "links.", "workbook.label.version", "history.source.", "history.request.", "exports.", "run.VERSION_PREFIX_ADDED", "learning.",
            "settings.help.dependencies.releaseSuffix", "settings.help.dependencies.columns", "settings.help.dependencies.requestContext.fields",
            "settings.help.requestTracker.versionLabelPrefix", "settings.help.priorities.steeringBlock.version")),
        // "Issues" is the name of a permission of GitHub.
        Retired("en", "issue", listOf("settings.secret.scope", "trackers.token.github")),
        Retired("en", "ticket", emptyList()),
        Retired("fr", "ticket", emptyList()),
        // "history" is what is read in the tracker or recorded of the work items, never the page of the synchronisations.
        Retired("en", "history", past),
        Retired("fr", "historique", past),
    )

    /** application-theme R32: no catalogue holds a retired word outside the keys that the table of the words leaves it. */
    @Test
    fun noRetiredWordComesBack() {
        val found = retired.flatMap { rule ->
            // A key, a path and a name of a label are no words of the interface: only the value is read.
            val word = Regex("(?<![\\p{L}_./-])${rule.word}s?(?![\\p{L}_])", RegexOption.IGNORE_CASE)
            catalogues.getValue(rule.language).filter { (key, value) -> word.containsMatchIn(value) && rule.keptBy.none(key::startsWith) }
                .map { (key, value) -> "${rule.language} $key=$value" }
        }
        assertEquals(emptyList(), found.sorted())
    }

    /** application-theme R33: a heading of several pages has the name of none of them, whoever looks, in both languages. */
    @Test
    fun noHeadingHasTheNameOfOneOfItsPages() {
        val viewers = listOf(
            null,
            Viewer(null, Permission.entries.toSet(), open = true, shared = true),
            Viewer(null, Permission.entries.toSet(), open = true, severalTrackers = true, load = true),
        )
        try {
            for (language in listOf("en", "fr")) {
                useLanguage(language)
                for (viewer in viewers) {
                    val same = headingsFor(viewer).filter { it.pages.size > 1 && message(it.key) in it.pages.map { page -> message(page.second) } }
                    assertEquals(emptyList(), same.map { message(it.key) }, "$language $viewer")
                }
            }
        } finally {
            useLanguage("en")
        }
    }
}
