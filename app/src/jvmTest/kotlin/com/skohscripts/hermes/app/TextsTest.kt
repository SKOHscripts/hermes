package com.skohscripts.hermes.app

import kotlin.test.assertFalse
import java.util.Locale
import com.skohscripts.hermes.core.dependencies.RunText
import com.skohscripts.hermes.core.priorities.shownPriority
import com.skohscripts.hermes.core.dependencies.RunTextKind
import com.skohscripts.hermes.core.queues.AnomalyKind
import com.skohscripts.hermes.core.queues.Queue
import java.util.MissingResourceException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TextsTest {
    /** application-theme R25: a number with decimals has the point in English and the comma in French, whatever wrote it. */
    @Test
    fun writesDecimalsInTheLanguageOfThePage() {
        fun written() = listOf(decimal(24.0), decimal(-1.25, 2), decimal(1756.5), localDecimal(shownPriority(2.5)), localDecimal(shownPriority(3.0)))
        useLanguage("en")
        assertEquals(listOf("24.0", "-1.25", "1756.5", "2.5", "3"), written())
        useLanguage("fr")
        try {
            assertEquals(listOf("24,0", "-1,25", "1756,5", "2,5", "3"), written())
        } finally {
            useLanguage("en")
        }
    }

    /** work-queues R35: every pattern of the catalogue formats, every queue and inconsistency has its name, and a missing key throws. */
    @Test
    fun everyTextOfThePageIsInTheCatalogue() {
        for (key in messageKeys()) {
            assertTrue(message(key).isNotBlank(), key)
            assertTrue(message(key, 2, 3, 4, 5).isNotBlank(), key)
        }
        assertEquals(Queue.entries.map { "queue.${it.name}" }.toSet(), messageKeys().filter { it.startsWith("queue.") }.toSet() - "queue.count" - "queue.more")
        assertEquals(AnomalyKind.entries.map { "anomaly.${it.name}" }.toSet(), messageKeys().filter { it.startsWith("anomaly.") }.toSet())
        assertEquals("1 open work item", message("list.total", 1))
        assertEquals("12 open work items", message("list.total", 12))
        assertEquals("Queues not started and the waiting list are limited to 10 lines.", message("limit.limited", 10))
        assertEquals("app could not be read: HTTP 500.", message("product.unread", "app", "HTTP 500"))
        assertFailsWith<MissingResourceException> { message("no.such.key") }
    }

    /**
     * application-theme R25: a French page has a narrow no-break space before ";", ":", "!" and "?" where the catalogue has a space,
     * a no-break space inside the quotation marks and the typographic apostrophe; a time, an option, a scoped label and an address
     * are left alone, an argument is written as it is, a file keeps the text of the catalogue, and English changes nothing.
     */
    @Test
    fun writesFrenchPunctuation() {
        val narrow = "\u202F"
        val hard = "\u00A0"
        assertEquals("Prêt$narrow? Oui$narrow; non$narrow: jamais$narrow!", frenchTypography("Prêt ? Oui ; non : jamais !"))
        assertEquals("(est-ce prêt$narrow?) [non$narrow!]", frenchTypography("(est-ce prêt ?) [non !]"))
        assertEquals("jalon «${hard}v1$hard» introuvable", frenchTypography("jalon « v1 » introuvable"))
        assertEquals("l’outil n’écrit rien d’autre, aujourd’hui", frenchTypography("l'outil n'écrit rien d'autre, aujourd'hui"))
        // Only a space that the text has changes, and only before a mark that ends its word.
        for (kept in listOf("à 16:43", "`hermes sync --dry-run`", "state::doing", "priorité ::1", "un label :x", "/home/user/a:b", "https://example.org/a?b=1", "Fini !?", "'cité'", "fini; puis")) {
            assertEquals(kept, frenchTypography(kept), kept)
        }
        try {
            useLanguage("fr")
            assertEquals("app n’a pas pu être lu$narrow: HTTP 500.", message("product.unread", "app", "HTTP 500"))
            // The colon that a page composes between a name and its value, and a count of one in the singular.
            assertEquals("$narrow: ", colon())
            assertEquals(listOf(", dont 1 optionnelle", ", dont 3 optionnelles"), listOf(1, 3).map { message("list.optional", it) })
            // The thousands of a count, and "aucune" for none.
            assertEquals("sur 1${narrow}756 versions passées qui avaient moins de 33 % de chances, aucune n’a fini à temps", message("corrected.chance.worth", 0, 1756, message("origin.third.0")))
            // What the profile and the tracker bring is written as it is.
            assertEquals("l'équipe : « nous » n’a pas pu être lu$narrow: a ?.", message("product.unread", "l'équipe : « nous »", "a ?"))
            // A file and a terminal get the text of the catalogue, and so do the words of the workbook, which an import reads back.
            assertEquals("app n'a pas pu être lu : HTTP 500.", catalogueText("product.unread", "app", "HTTP 500"))
            val words = workbookTexts()
            assertEquals(catalogueText("workbook.label.priority", "Équipe"), words.priority("Équipe"))
            assertEquals(catalogueText("workbook.open"), words.open)
            // On the catalogue itself: no text of a page keeps an ordinary space before a mark or inside quotation marks, nor a straight apostrophe in a word.
            var changed = 0
            for (key in messageKeys()) {
                val text = message(key, 2, 3, 4, 5)
                assertFalse(Regex(" [;:!?](?:[\\s)\\]»]|$)").containsMatchIn(text), "$key: $text")
                assertFalse("« " in text || " »" in text, "$key: $text")
                assertFalse(Regex("\\p{L}'\\p{L}").containsMatchIn(text), "$key: $text")
                if (text != catalogueText(key, 2, 3, 4, 5)) changed++
            }
            assertTrue(changed > 300, "$changed")
        } finally {
            useLanguage("en")
        }
        // A page in English changes nothing.
        assertEquals(": ", colon())
        for (key in messageKeys()) assertEquals(catalogueText(key, 2, 3, 4, 5), message(key, 2, 3, 4, 5), key)
        assertEquals("app could not be read: HTTP 500.", message("product.unread", "app", "HTTP 500"))
    }

    private fun entries(file: String): List<Pair<String, String>> = TextsTest::class.java.getResource("/$file")!!.readText().lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('=') to it.substringAfter('=') }

    /** work-queues R35: the French catalogue has the keys of the English one in the same order, the same arguments in each pattern, an apostrophe doubled where a pattern has arguments and only there, and gives its texts once chosen; a language without a catalogue reads the English one, whatever the language of the machine. */
    @Test
    fun theFrenchCatalogueSaysTheSame() {
        val english = entries("messages.properties")
        val french = entries("messages_fr.properties")
        assertEquals(english.map { it.first }, french.map { it.first })
        val arguments = Regex("\\{(\\d+)(,choice)?")
        for ((one, other) in english.zip(french)) {
            val (key, text) = other
            assertEquals(arguments.findAll(one.second).map { it.value }.toSortedSet(), arguments.findAll(text).map { it.value }.toSortedSet(), key)
            if ('{' in text) assertFalse(Regex("(?<!')'(?!')").containsMatchIn(text), key) else assertFalse("''" in text, key)
            assertEquals(text.trim(), text, key)
        }
        // The sentences are translated: only names and short words are the same in both.
        assertEquals(emptyList(), english.zip(french).filter { (one, other) -> one.second == other.second && one.second.count { it == ' ' } > 2 }.map { it.first.first })

        val machine = Locale.getDefault()
        try {
            useLanguage("fr")
            assertEquals(english.map { it.first }.toSet(), messageKeys())
            for (key in messageKeys()) {
                assertTrue(message(key).isNotBlank(), key)
                assertTrue(message(key, 2, 3, 4, 5).isNotBlank(), key)
            }
            assertEquals(listOf("fr", "Fiches", "À faire", "Liaisons"), listOf("language", "nav.workItems", "nav.toDo", "nav.links").map { message(it) })
            assertEquals("1 fiche ouverte", message("list.total", 1))
            assertEquals("12 fiches ouvertes", message("list.total", 12))
            assertEquals("Les files non démarrées et la liste d’attente sont limitées à 10 lignes.", message("limit.limited", 10))
            assertEquals("app n’a pas pu être lu\u202F: HTTP 500.", message("product.unread", "app", "HTTP 500"))
            assertEquals("Rien n’est écrit dans l’outil de suivi.", message("releaseNotes.intro").substringAfter("ici. "))

            Locale.setDefault(Locale.FRANCE)
            useLanguage("en")
            assertEquals("en" to "Work items", message("language") to message("nav.workItems"))
            useLanguage("de")
            assertEquals("Work items", message("nav.workItems"))
        } finally {
            Locale.setDefault(machine)
            useLanguage("en")
        }
    }

    /**
     * dependencies R32: every kind of text of the run has its sentence in the catalogue, the English one being the run's own, and a
     * note or a write is worded in the language of the profile, a composed write with its causes.
     */
    @Test
    fun wordsTheTextsOfTheRun() {
        for (kind in RunTextKind.entries) assertEquals(kind.english, message("run.${kind.name}"), kind.name)
        val tie = RunText(RunTextKind.TOP_PRIORITY_TIE, 12, 10)
        fun caused(text: RunText, cause: RunText) = RunText(RunTextKind.CAUSED, text, cause)
        val propagation = RunText(
            RunTextKind.PROPAGATION,
            RunText(
                RunTextKind.BOTH,
                caused(RunText(RunTextKind.MILESTONE, "v1.2 - maintenance"), RunText(RunTextKind.BLOCKER_RELEASE, 10)),
                caused(RunText(RunTextKind.PRIORITY, "priority::1"), RunText(RunTextKind.ONE_LEVEL_ABOVE_BLOCKED, "#3, #4")),
            ),
        )
        for (text in listOf(tie, propagation)) assertEquals(text.english, text.worded())
        try {
            useLanguage("fr")
            assertEquals("#12 et sa bloquante #10 sont toutes deux à la priorité la plus haute", tie.worded())
            assertEquals("jalon «\u00A0v1\u00A0» introuvable\u202F: le jalon des indispensables n’est pas posé", RunText(RunTextKind.MUST_HAVE_MILESTONE_MISSING, "v1").worded())
            assertEquals(
                "propagation\u202F: jalon «\u00A0v1.2 - maintenance\u00A0» (version de sa bloquante #10)\u202F; priorité priority::1 (un niveau au-dessus de #3, #4 qu’elle bloque)",
                propagation.worded(),
            )
        } finally {
            useLanguage("en")
        }
    }
}
