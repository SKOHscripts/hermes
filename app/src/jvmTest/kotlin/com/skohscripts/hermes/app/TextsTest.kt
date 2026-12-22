package com.skohscripts.hermes.app

import kotlin.test.assertFalse
import java.util.Locale
import com.skohscripts.hermes.core.dependencies.RunText
import com.skohscripts.hermes.core.dependencies.RunTextKind
import com.skohscripts.hermes.core.queues.AnomalyKind
import com.skohscripts.hermes.core.queues.Queue
import java.util.MissingResourceException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TextsTest {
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
        assertEquals("The profile example has no `workQueues` object: the plan needs it.", message("toDo.profileLacks", "example", "workQueues"))
        assertFailsWith<MissingResourceException> { message("no.such.key") }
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
        assertEquals(emptyList(), english.zip(french).filter { (one, other) -> one.second == other.second && one.second.count { it == ' ' } > 2 }.map { it.first.first } - "links.noKey")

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
            assertEquals("Les files non démarrées et la liste d'attente sont limitées à 10 lignes.", message("limit.limited", 10))
            assertEquals("Le profil example n'a pas d'objet `workQueues` : le plan en a besoin.", message("toDo.profileLacks", "example", "workQueues"))
            assertEquals("Rien n'est écrit dans l'outil de suivi.", message("releaseNotes.intro").substringAfter("ici. "))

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
            assertEquals("jalon « v1 » introuvable : le jalon des indispensables n'est pas posé", RunText(RunTextKind.MUST_HAVE_MILESTONE_MISSING, "v1").worded())
            assertEquals(
                "propagation : jalon « v1.2 - maintenance » (version de sa bloquante #10) ; priorité priority::1 (un niveau au-dessus de #3, #4 qu'elle bloque)",
                propagation.worded(),
            )
        } finally {
            useLanguage("en")
        }
    }
}
