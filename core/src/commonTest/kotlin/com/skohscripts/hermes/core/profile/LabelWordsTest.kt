package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LabelWordsTest {
    private val tracker = """"name": "team-1", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "example-group/example-project"}"""

    /** A first profile: the words of the example, those that the page takes out included. */
    private val first = """{$tracker,
        "dependencies": {"workflowStates": ["state::ready", "state::doing", "state::review", "state::blocked"], "nearFinalStates": ["state::review"],
            "blockedLabel": "state::blocked", "fallbackState": "state::ready", "priorityScale": ["priority::1", "priority::2"], "themes": {"prefix": "theme:", "separator": ":"}},
        "workQueues": {"stateQueues": {"nextToStart": ["state::ready"], "development": ["state::doing"], "controlAndMonitoring": ["state::review"]}},
        "categorisation": {"criteria": ["Priority=priority::", "Theme=theme:", "State=state::"]}}"""

    private val example = parseProfile(first)

    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    private fun items(vararg labels: List<String>) = labels.mapIndexed { index, own ->
        WorkItem(number = index + 1L, title = "Title $index", state = WorkItemState.OPEN, webUrl = "", description = "", labels = own, assignees = emptyList(), createdAt = "2026-01-05T09:00:00Z", dueDate = null)
    }

    private fun words(file: String, vararg labels: List<String>) = labelWords(parseProfile(file).copy(example = example), json(file), items(*labels))

    private fun saved(file: String, labels: Array<List<String>>, choices: Map<String, String> = emptyMap(), theme: String? = null): JsonObject {
        val page = words(file, *labels)
        // What the form sends: the circle that is filled, but for the ones pressed.
        val sent = page.rows.associate { it.label to (choices[it.label] ?: it.shown) }
        return saveLabels(parseProfile(file).copy(example = example), json(file), page, sent, theme ?: page.theme)
    }

    /** label-words R5: every usual name is read in any case, without accent, after "state:" and "state::", and nothing after another prefix. */
    @Test
    fun proposesTheUsualNames() {
        for ((label, meaning) in listOf("To Do" to "nextToStart", "TODO" to "nextToStart", "to-do" to "nextToStart", "state: Doing" to "development", "state::doing" to "development",
            "Statut: En cours" to "development", "In review" to "controlAndMonitoring", "Done" to "almostFinished", "Terminee" to "almostFinished", "Terminée" to "almostFinished",
            "needs-spec" to "toSpecify", "needs-decision" to "toSpecify", "PRÊTE" to "nextToStart", "On hold" to "otherState", "ready to merge" to "toIntegrate", "Merged" to "integrated")) {
            assertEquals(meaning, usualState(label), label)
        }
        for (label in listOf("area: testing", "Backlog", "New", "Triage", "enhancement")) assertNull(usualState(label), label)
    }

    /** label-words R5: each name of the table of the spec, in capitals, without accent, after "state:" and "state::". */
    @Test
    fun readsEveryNameOfTheTable() {
        val table = mapOf(
            "toDraftRequirements" to "To draft requirements, Needs requirements, Exigences à rédiger, À rédiger",
            "toSpecify" to "To specify, Needs spec, Needs decision, Specification, Analysis, Refinement, À spécifier, À décider, À analyser, À affiner, Spécification, Analyse",
            "nextToStart" to "Next to start, To do, Ready, Ready for development, Selected for development, Next, Planned, Prochains à démarrer, À faire, À démarrer, Prêt, Prochain, Planifié",
            "development" to "Development, Doing, In progress, In development, WIP, Started, Développement, En cours, En développement, Commencé, Démarré",
            "controlAndMonitoring" to "Control and monitoring, Review, In review, Needs review, To test, In test, Testing, QA, Contrôle et suivi, Revue, En revue, À relire, Relecture, À tester, En test, À valider",
            "toIntegrate" to "To integrate, To merge, Ready to merge, À intégrer, À fusionner",
            "integrated" to "Integrated, Merged, Intégré, Fusionné",
            "almostFinished" to "Almost finished, Done, Finished, Completed, Resolved, Presque terminé, Fait, Terminé, Fini, Résolu",
            "otherState" to "On hold, Paused, Waiting, En attente, En pause, Suspendu",
            "blocked" to "Blocked, Bloqué",
        )
        for ((meaning, names) in table) for (name in names.split(", ")) {
            val plain = name.uppercase().replace("À", "A").replace("É", "E").replace("Ê", "E").replace("Ô", "O")
            for (label in listOf(name, plain, "state: $name", "state::$name")) assertEquals(meaning, usualState(label), label)
        }
    }

    /** label-words R5: the priorities found are ranked and their levels follow each other; of two labels of one rank the most borne is filled in. */
    @Test
    fun ranksThePriorities() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5, null, null, null), listOf("P0", "Priority 1", "priority::high", "priorité : moyenne", "prio: 4", "Lowest", "Blocker", "Major", "4").map(::usualRank))
        val page = words("""{$tracker}""", listOf("P0", "Critical"), listOf("Urgent", "Critical"), listOf("P3"))
        assertEquals(mapOf("P0" to "priority.1", "Critical" to "priority.2", "P3" to "priority.3"), page.rows.filter { it.proposed != null }.associate { it.label to it.proposed!! })
    }

    /** label-words R5: nothing is filled in once the file holds a word, or an empty list. */
    @Test
    fun proposesNothingOnceTheTeamHasAnswered() {
        fun proposed(file: String) = words(file, listOf("Doing", "High")).rows.mapNotNull { it.proposed }.sorted()
        assertEquals(listOf("development", "priority.1"), proposed("""{$tracker}"""))
        assertEquals(listOf("development", "priority.1"), proposed(first))
        assertEquals(emptyList(), proposed("""{$tracker, "dependencies": {"workflowStates": [], "priorityScale": []}}"""))
        assertEquals(listOf("priority.1"), proposed("""{$tracker, "dependencies": {"workflowStates": ["wip"]}}"""))
    }

    /** label-words R7: the prefixes that two labels share and no row gives a meaning, their numbers, and the usual one filled in. */
    @Test
    fun findsThePrefixesOfTheThemes() {
        val page = words("""{$tracker}""", listOf("area: web", "kind: a"), listOf("area: api", "kind: b"), listOf("area: web"), listOf("state::doing", "state::ready"))
        assertEquals(listOf(ThemeChoice("area: ", 2, 3), ThemeChoice("kind: ", 2, 2)), page.themes)
        assertEquals("area: ", page.theme)
        assertEquals(emptyList(), words("""{$tracker}""", listOf("bug")).themes)
        assertEquals("", words("""{$tracker, "dependencies": {"workflowStates": []}}""", listOf("area: web"), listOf("area: api")).theme)
    }

    /** label-words R8: each meaning writes its keys, the states in the order of the columns, and the levels without gap. */
    @Test
    fun writesTheKeysOfEachMeaning() {
        val labels = arrayOf(listOf("Ready?", "Wip", "Look", "Merge", "In", "Over", "Hold", "Stuck", "Draft", "Spec", "A", "B"))
        val next = saved("""{$tracker}""", labels, mapOf("Over" to ALMOST_FINISHED, "Stuck" to BLOCKED, "Hold" to OTHER_STATE, "In" to "integrated", "Merge" to "toIntegrate", "Look" to "controlAndMonitoring",
            "Wip" to "development", "Ready?" to "nextToStart", "Spec" to "toSpecify", "Draft" to "toDraftRequirements", "A" to "priority.2", "B" to "priority.4"))
        assertEquals(
            json("""{$tracker, "dependencies": {"workflowStates": ["Stuck", "Hold", "Draft", "Spec", "Ready?", "Wip", "Look", "Merge", "In", "Over"], "nearFinalStates": ["Over"], "priorityScale": ["A", "B"], "blockedLabel": "Stuck"},
                "workQueues": {"stateQueues": {"toDraftRequirements": ["Draft"], "toSpecify": ["Spec"], "nextToStart": ["Ready?"], "development": ["Wip"], "controlAndMonitoring": ["Look"], "toIntegrate": ["Merge"], "integrated": ["In"]}}}"""),
            next,
        )
        parseProfile("$next")
    }

    /** label-words R8: a key that the page does not change goes through word for word, as a label that two keys hold and nobody presses. */
    @Test
    fun leavesTheOtherKeys() {
        val file = """{$tracker, "dependencies": {"workflowStates": ["Look"], "nearFinalStates": ["Look"], "headings": ["Waits for"]}, "workQueues": {"stateQueues": {"controlAndMonitoring": ["Look"]}, "dueSoonDays": 9}}"""
        val labels = arrayOf(listOf("Look", "bug"))
        assertEquals(ALMOST_FINISHED, words(file, *labels).rows.first().shown)
        assertEquals(json(file), saved(file, labels))
    }

    /** label-words R9: the words of the example that no item bears go by group; a group with one word borne stays whole, and "Blocked" with the steps. */
    @Test
    fun takesOutTheWordsOfTheExample() {
        fun unused(vararg labels: String) = words(first, labels.toList()).unused
        assertEquals(
            mapOf(WordGroup.STEPS to listOf("state::ready", "state::doing", "state::review"), WordGroup.BLOCKED to listOf("state::blocked"),
                WordGroup.PRIORITIES to listOf("priority::1", "priority::2"), WordGroup.THEMES to listOf("theme:")),
            unused("To Do"),
        )
        assertEquals(setOf(WordGroup.THEMES), unused("state::doing", "priority::2").keys)
        // A closed work item counts.
        val closed = items(listOf("state::doing")).map { it.copy(state = WorkItemState.CLOSED) }
        assertNull(labelWords(example.copy(example = example), json(first), closed).unused[WordGroup.STEPS])
    }

    /** label-words R9: a tracker that is only followed has no row for the words of the product that none of its items bears, open or closed, and is proposed the usual names in their place; what its own conventions say stays, and any other tracker keeps them all. */
    @Test
    fun leavesOutTheWordsOfTheProduct() {
        fun page(context: String?, vararg labels: String, state: WorkItemState = WorkItemState.OPEN) =
            labelWords(example.copy(example = example), json(first), items(labels.toList()).map { it.copy(state = state) }, context?.let(::json))
        val page = page("{}", "status:En cours", "priority:Haut")
        assertEquals(WordGroup.entries.toSet() to emptyMap(), page.shared.keys to page.unused)
        assertEquals(mapOf("status:En cours" to "development", "priority:Haut" to "priority.1"), page.rows.associate { it.label to it.proposed })
        assertEquals("" to emptyList(), page.themeFiled to page.themes)
        assertEquals(setOf(WordGroup.STEPS, WordGroup.BLOCKED, WordGroup.THEMES), page("{}", "priority::2", state = WorkItemState.CLOSED).shared.keys)
        // The steps are its own: "Blocked", which it does not say, is still that of the product.
        assertEquals(setOf(WordGroup.BLOCKED, WordGroup.PRIORITIES, WordGroup.THEMES), page("""{"dependencies": {"workflowStates": ["state::doing"]}}""", "state::doing").shared.keys)
        assertEquals(emptyMap(), page(null, "status:En cours").shared)
    }

    /** label-words R9: on the page of a tracker that is only followed, a group where nothing is chosen stays as the product says it, and what is chosen takes the place of the words of the product. */
    @Test
    fun writesNothingWithoutAChoice() {
        val profile = example.copy(example = example)
        val page = labelWords(profile, json(first), items(listOf("status:En cours", "status:Bloqué", "priority:Haut", "area:web", "area:api")), json("{}"))
        fun saved(vararg choices: Pair<String, String>, theme: String = "") = saveLabels(profile, json(first), page, page.rows.associate { it.label to NO_MEANING } + choices, theme)
        fun changed(next: JsonObject) = (listOf("workflowStates", "nearFinalStates", "blockedLabel", "fallbackState", "priorityScale", "themes").map { "dependencies.$it" } + listOf("workQueues", "categorisation"))
            .filter { next.at(it) != json(first).at(it) }.associate { it.substringAfter('.') to next.at(it)?.toString() }
        assertEquals(json(first), saved())
        assertEquals(mapOf<String, String?>("priorityScale" to """["priority:Haut"]"""), changed(saved("priority:Haut" to "priority.1")))
        assertEquals(mapOf<String, String?>("themes" to """{"prefix":"area:","separator":":"}"""), changed(saved(theme = "area:")))
        assertEquals(
            mapOf("workflowStates" to """["status:En cours"]""", "nearFinalStates" to null, "fallbackState" to null, "workQueues" to """{"stateQueues":{"development":["status:En cours"]}}"""),
            changed(saved("status:En cours" to "development")),
        )
        assertEquals(
            mapOf("workflowStates" to """["status:Bloqué"]""", "nearFinalStates" to null, "blockedLabel" to "\"status:Bloqué\"", "fallbackState" to null, "workQueues" to """{"stateQueues":{}}"""),
            changed(saved("status:Bloqué" to BLOCKED)),
        )
    }

    /** label-words R10: the fallback state and the criteria follow the labels chosen, go without one, and a criterion of the team stays. */
    @Test
    fun movesWhatRestsOnTheWords() {
        val labels = arrayOf(listOf("status: todo", "status: doing", "High", "area: web", "area: api"))
        val next = saved(first.replace("\"State=state::\"", "\"State=state::\", \"Kind=kind:\""), labels)
        assertEquals("\"status: todo\"", "${next.at("dependencies.fallbackState")}")
        assertEquals("[\"Theme=area:\",\"State=status:\",\"Kind=kind:\"]", "${next.at("categorisation.criteria")}")
        // Nothing is chosen in their place: the key and the criteria go, and the refused proposals leave empty lists.
        val none = saved(first, arrayOf(listOf("Doing", "High")), mapOf("Doing" to NO_MEANING, "High" to NO_MEANING))
        assertNull(none.at("dependencies.fallbackState"))
        assertEquals("[]", "${none.at("categorisation.criteria")}")
        assertEquals("[] []", "${none.at("dependencies.workflowStates")} ${none.at("dependencies.priorityScale")}")
        assertEquals("{}", "${none.at("workQueues.stateQueues")}")
        parseProfile("$none")
    }
}
