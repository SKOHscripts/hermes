package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// What the labels of a project mean to HERMES (label-words): pure functions from the profile, its file and the work items.

const val NO_MEANING = "none"
const val ALMOST_FINISHED = "almostFinished"
const val OTHER_STATE = "otherState"
const val BLOCKED = "blocked"

/** The states that a queue of "To do" lists, in the order of the columns; each is its key of `workQueues.stateQueues`. */
val QUEUE_MEANINGS = listOf("toDraftRequirements", "toSpecify", "nextToStart", "development", "controlAndMonitoring", "toIntegrate", "integrated")

/** Every meaning that is no priority, in the order of the columns. */
val STATE_MEANINGS = QUEUE_MEANINGS + listOf(ALMOST_FINISHED, OTHER_STATE, BLOCKED)

/** The columns that the page has for priorities, unless the scale of the profile or the names found ask for more. */
private const val LEVELS = 5

fun priority(level: Int) = "priority.$level"

private fun levelOf(meaning: String) = meaning.removePrefix("priority.").toIntOrNull()

private fun columnOf(meaning: String) = levelOf(meaning)?.let { STATE_MEANINGS.size + it } ?: STATE_MEANINGS.indexOf(meaning)

/**
 * A label of the page (label-words R3): the number of open work items that bear it, the [meaning] that the profile file
 * gives it, the [proposed] one filled in by its usual name (R5), and whether it is to choose as "Blocked" (R6).
 */
data class LabelRow(val label: String, val count: Int, val meaning: String, val proposed: String? = null, val toChoose: Boolean = false) {
    /** The circle that the page fills. */
    val shown: String get() = proposed ?: meaning

    /** Whether it stands among the first rows (R3, R6). */
    val first: Boolean get() = shown != NO_MEANING || toChoose
}

/** A prefix that labels share up to a colon (label-words R7), with their number and that of the open work items. */
data class ThemeChoice(val prefix: String, val labels: Int, val items: Int)

/** What the page shows. [theme] is the prefix filled, empty for "None"; [themeFiled] that of the file. */
data class LabelWords(
    val open: Int,
    val rows: List<LabelRow>,
    val themes: List<ThemeChoice>,
    val theme: String,
    val themeFiled: String,
    /** The words of the example that "Save" takes out (R9). */
    val unused: Map<WordGroup, List<String>>,
    val levels: Int,
    /** The words of the product that are left out, as this tracker is only followed and bears none of them (R9). */
    val shared: Map<WordGroup, List<String>> = emptyMap(),
)

/** The meaning that [profile] gives each label it holds, by the label in lower case, the words of [unused] set aside. */
private fun meanings(profile: Profile, unused: Map<WordGroup, List<String>>): Map<String, Pair<String, String>> {
    val dependencies = profile.dependencies ?: DependencySettings()
    val queues = profile.workQueues?.stateQueues ?: StateQueueSettings()
    fun gone(group: WordGroup) = unused[group].orEmpty().map { it.lowercase() }.toSet()
    val steps = gone(WordGroup.STEPS)
    val found = LinkedHashMap<String, Pair<String, String>>()
    fun give(labels: List<String>, meaning: String, without: Set<String> = steps) =
        labels.filter { it.lowercase() !in without }.forEach { label -> found.getOrPut(label.lowercase()) { label to meaning } }
    // The order says which meaning a label that two keys hold shows: the one of "To do" (plan-order R1).
    give(listOfNotNull(dependencies.blockedLabel), BLOCKED, gone(WordGroup.BLOCKED))
    dependencies.priorityScale.filter { it.lowercase() !in gone(WordGroup.PRIORITIES) }.forEachIndexed { index, label -> give(listOf(label), priority(index + 1), emptySet()) }
    give(dependencies.nearFinalStates, ALMOST_FINISHED)
    listOf(queues.integrated to "integrated", queues.toIntegrate to "toIntegrate", queues.controlAndMonitoring to "controlAndMonitoring", queues.development to "development", queues.nextToStart to "nextToStart", queues.toSpecify to "toSpecify", queues.toDraftRequirements to "toDraftRequirements")
        .forEach { (labels, meaning) -> give(labels, meaning) }
    give(dependencies.workflowStates.filter { it.lowercase() !in gone(WordGroup.BLOCKED) }, OTHER_STATE)
    return found
}

// The usual names (label-words § The usual names), each written as it is compared: letters and digits, without accent.
private val USUAL_STEPS: Map<String, String> = mapOf(
    "toDraftRequirements" to "To draft requirements, Needs requirements, Exigences à rédiger, À rédiger",
    "toSpecify" to "To specify, Needs spec, Needs decision, Specification, Analysis, Refinement, À spécifier, À décider, À analyser, À affiner, Spécification, Analyse",
    "nextToStart" to "Next to start, To do, Ready, Ready for development, Selected for development, Next, Planned, Prochains à démarrer, À faire, À démarrer, Prêt, Prête, Prochain, Prochaine, Planifié, Planifiée",
    "development" to "Development, Doing, In progress, In development, WIP, Started, Développement, En cours, En développement, Commencé, Commencée, Démarré, Démarrée",
    "controlAndMonitoring" to "Control and monitoring, Review, In review, Needs review, To test, In test, Testing, QA, Contrôle et suivi, Revue, En revue, À relire, Relecture, À tester, En test, À valider",
    "toIntegrate" to "To integrate, To merge, Ready to merge, À intégrer, À fusionner",
    "integrated" to "Integrated, Merged, Intégré, Intégrée, Fusionné, Fusionnée",
    ALMOST_FINISHED to "Almost finished, Done, Finished, Completed, Resolved, Presque terminé, Presque terminée, Fait, Faite, Terminé, Terminée, Fini, Finie, Résolu, Résolue",
    OTHER_STATE to "On hold, Paused, Waiting, En attente, En pause, Suspendu, Suspendue",
    BLOCKED to "Blocked, Bloqué, Bloquée",
).flatMap { (meaning, names) -> names.split(", ").map { plain(it) to meaning } }.toMap()

private val USUAL_RANKS: Map<String, Int> =
    (0..9).flatMap { listOf("p$it" to it, "priority$it" to it, "priorite$it" to it) }.toMap() +
        listOf("Critical, Urgent, Critique, Urgente", "High, Haute, Élevée, Élevé, Haut", "Medium, Normal, Normale, Moyenne, Moyen", "Low, Basse, Faible, Bas", "Lowest")
            .flatMapIndexed { index, names -> names.split(", ").map { plain(it) to index + 1 } }.toMap()

private val STEP_KINDS = setOf("state", "status", "stage", "step", "workflow", "etat", "statut", "etape")
private val PRIORITY_KINDS = setOf("priority", "prio", "priorite")
private val THEME_KINDS = setOf("theme", "topic", "area", "domain", "component", "module", "feature", "sujet", "domaine", "composant", "fonctionnalite")

private const val ACCENTED = "àâäéèêëîïôöùûüç"
private const val UNACCENTED = "aaaeeeeiioouuuc"

/** Letters and digits alone, without case or accent: "To do", "TODO" and "to-do" are one name. */
private fun plain(text: String): String = text.lowercase().map { c -> ACCENTED.indexOf(c).let { if (it < 0) c else UNACCENTED[it] } }.filter(Char::isLetterOrDigit).joinToString("")

/** The names to look for in [label] (R5): the whole of it, then what follows its last colon when what precedes is of [kinds]. */
private fun names(label: String, kinds: Set<String>): List<String> {
    val colon = label.lastIndexOf(':')
    return listOfNotNull(plain(label), if (colon < 0 || plain(label.substring(0, colon)) !in kinds) null else plain(label.substring(colon + 1)))
}

/** The state that the usual name of [label] says, `null` for none. */
fun usualState(label: String): String? = names(label, STEP_KINDS).firstNotNullOfOrNull { USUAL_STEPS[it] }

/** The rank of the priority that the usual name of [label] says, 0 to 9, the highest first. */
fun usualRank(label: String): Int? {
    val names = names(label, PRIORITY_KINDS)
    // A bare digit is a priority only after "priority:".
    return names.firstNotNullOfOrNull { USUAL_RANKS[it] } ?: names.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..9 }
}

private val PREFIX = Regex("^[^:]+:+ ?")

private fun emptied(file: JsonObject, key: String) = (file.at(key) as? JsonArray)?.isEmpty() == true

/**
 * What the page of the labels shows (label-words R3, R5 to R7, R9): [profile] is that of the [file], with the example it
 * is compared with, and [items] are the work items of the cache. [followed] is the `context` of a tracker that is only followed (R9).
 */
fun labelWords(profile: Profile, file: JsonObject, items: Collection<WorkItem>, followed: JsonObject? = null): LabelWords {
    val open = items.filter { it.state == WorkItemState.OPEN }
    val ever = items.flatMapTo(HashSet()) { it.labels }
    val shared = followed?.let { profile.unborneSharedWords(it, ever) }.orEmpty()
    val unused = profile.unusedExampleWords(ever) - shared.keys
    val held = meanings(profile, unused + shared)
    // The labels that differ by the case alone are one, spelled as the most open work items bear it.
    val borne = open.flatMap { item -> item.labels.distinctBy { it.lowercase() } }.groupBy { it.lowercase() }
    val spelled = borne.mapValues { (_, all) -> all.groupingBy { it }.eachCount().maxBy { it.value }.key }
    val counts = borne.mapValues { it.value.size }
    var rows = (borne.keys + held.keys).map { key -> LabelRow(spelled[key] ?: held.getValue(key).first, counts[key] ?: 0, held[key]?.second ?: NO_MEANING) }
        .sortedWith(compareByDescending<LabelRow> { it.count }.thenBy { it.label.lowercase() })
    val stepsSaid = emptied(followed ?: file, "dependencies.workflowStates") || held.values.any { it.second != BLOCKED && levelOf(it.second) == null }
    val prioritiesSaid = emptied(followed ?: file, "dependencies.priorityScale") || held.values.any { levelOf(it.second) != null }
    val blockedSaid = held.values.any { it.second == BLOCKED }
    if (!stepsSaid) rows = rows.map { row -> if (row.meaning != NO_MEANING) row else row.copy(proposed = usualState(row.label)?.takeIf { it != BLOCKED }) }
    if (!blockedSaid) rows = rows.map { it.copy(toChoose = it.meaning == NO_MEANING && usualState(it.label) == BLOCKED) }
    if (!prioritiesSaid) {
        // Of two labels of one rank, the most borne one; the levels found follow each other.
        val ranked = rows.filter { it.meaning == NO_MEANING && it.proposed == null }.mapNotNull { row -> usualRank(row.label)?.let { it to row.label } }
            .groupBy({ it.first }, { it.second }).entries.sortedBy { it.key }.mapIndexed { index, found -> found.value.first() to priority(index + 1) }.toMap()
        rows = rows.map { row -> ranked[row.label]?.let { row.copy(proposed = it) } ?: row }
    }
    rows = rows.sortedBy { if (it.first) columnOf(if (it.toChoose) BLOCKED else it.shown) else Int.MAX_VALUE }

    val filed = profile.dependencies?.themes?.prefix?.takeIf { WordGroup.THEMES !in unused + shared }.orEmpty()
    val meant = rows.filter { it.shown != NO_MEANING || it.toChoose }.map { it.label.lowercase() }.toSet()
    fun choice(prefix: String): ThemeChoice {
        val labels = borne.keys.filter { spelled.getValue(it).startsWith(prefix) }
        return ThemeChoice(prefix, labels.size, open.count { item -> item.labels.any { it.startsWith(prefix) } })
    }
    val found = spelled.values.mapNotNull { label -> PREFIX.find(label)?.value?.takeIf { it.length < label.length } }
        .distinct().map(::choice)
        .filter { it.labels >= 2 && spelled.values.none { label -> label.startsWith(it.prefix) && label.lowercase() in meant } }
    val themes = (found + listOfNotNull(filed.takeIf { it.isNotEmpty() && found.none { c -> c.prefix == filed } }?.let(::choice)))
        .sortedWith(compareByDescending<ThemeChoice> { it.items }.thenBy { it.prefix })
    val theme = filed.ifEmpty { themes.firstOrNull { !stepsSaid && plain(it.prefix) in THEME_KINDS }?.prefix.orEmpty() }
    val levels = maxOf(LEVELS, rows.maxOfOrNull { levelOf(it.shown) ?: 0 } ?: 0)
    return LabelWords(open.size, rows, themes, theme, filed, unused, levels, shared)
}

/** The labels of the rows that `choices`, by label, put together on one priority or on "Blocked" (label-words R11): the meaning and its labels. */
fun LabelWords.clashes(choices: Map<String, String>): List<Pair<String, List<String>>> =
    rows.groupBy { choices[it.label] ?: it.meaning }
        .filter { (meaning, held) -> (meaning == BLOCKED || levelOf(meaning) != null) && held.size > 1 }
        .map { (meaning, held) -> meaning to held.map { it.label } }

/** Where a state stands in `workflowStates`, from the least advanced: "Blocked", "Other state", then the columns. */
private fun advance(meaning: String?) = when (meaning) {
    BLOCKED -> 0
    OTHER_STATE, null -> 1
    ALMOST_FINISHED -> 2 + QUEUE_MEANINGS.size
    else -> QUEUE_MEANINGS.indexOf(meaning).let { if (it < 0) 1 else 2 + it }
}

/** What `labels` share up to their last colon, `null` when nothing or when a space is left in it, which a criterion refuses. */
private fun sharedPrefix(labels: List<String>): String? {
    val common = labels.reduceOrNull { a, b -> a.commonPrefixWith(b) }.orEmpty()
    return common.substring(0, common.lastIndexOf(':') + 1).trimEnd().takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
}

private fun strings(value: JsonElement?): List<String>? = (value as? JsonArray)?.map { (it as JsonPrimitive).content }

private fun array(values: List<String>) = JsonArray(values.map(::JsonPrimitive))

private fun LinkedHashMap<String, JsonElement>.keep(key: String, value: JsonElement?) {
    if (value == null) remove(key) else this[key] = value
}

private fun child(of: Map<String, JsonElement>, key: String) = LinkedHashMap((of[key] as? JsonObject).orEmpty())

/**
 * The [file] once "Save" is pressed (label-words R8 to R10): [page] is what it shows of this file, [choices] the meaning
 * sent for each label and [theme] the prefix chosen, empty for "None", `null` when the page asks nothing of the themes.
 * Only what differs from the file changes; a key it does not know goes through word for word.
 */
fun saveLabels(profile: Profile, file: JsonObject, page: LabelWords, choices: Map<String, String>, theme: String?): JsonObject {
    val root = LinkedHashMap(file)
    val dependencies = child(root, "dependencies")
    val workQueues = child(root, "workQueues")
    val queues = child(workQueues, "stateQueues")

    val changed = page.rows.mapNotNull { row -> choices[row.label]?.takeIf { it != row.meaning }?.let { row.label to it } }
    // The words of the product go where something takes their place (R9): a theme does it by itself, and "Blocked", a state, for the steps too.
    val chosen = changed.map { it.second }.filter { it != NO_MEANING }
    val replaced = page.shared.filterKeys { group ->
        when (group) {
            WordGroup.STEPS -> chosen.any { levelOf(it) == null }
            WordGroup.BLOCKED -> BLOCKED in chosen
            WordGroup.PRIORITIES -> chosen.any { levelOf(it) != null }
            WordGroup.THEMES -> false
        }
    }
    fun gone(group: WordGroup) = (page.unused + replaced)[group].orEmpty().map { it.lowercase() }.toSet()
    val steps = gone(WordGroup.STEPS)
    val oldStates = strings(dependencies["workflowStates"]).orEmpty()
    val waits = if (WordGroup.STEPS in replaced) page.shared[WordGroup.BLOCKED].orEmpty() else emptyList()
    var states = oldStates.filter { it !in waits && it.lowercase() !in steps + gone(WordGroup.BLOCKED) }
    var nearFinal = strings(dependencies["nearFinalStates"]).orEmpty().filter { it.lowercase() !in steps }
    var scale = strings(dependencies["priorityScale"]).orEmpty().filter { it.lowercase() !in gone(WordGroup.PRIORITIES) }
    var blocked = (dependencies["blockedLabel"] as? JsonPrimitive)?.content?.takeIf { it.lowercase() !in gone(WordGroup.BLOCKED) }
    val queued = QUEUE_MEANINGS.associateWithTo(LinkedHashMap()) { key -> strings(queues[key]).orEmpty().filter { it.lowercase() !in steps } }

    val held = meanings(profile, page.unused + page.shared)
    // The meaning of each label, those that change included: what a new state goes after.
    val now = held.mapValuesTo(HashMap()) { it.value.second }.apply { changed.forEach { (label, meaning) -> this[label.lowercase()] = meaning } }
    val levels = scale.mapIndexed { index, label -> label to index + 1 }.toMutableList()
    for ((label, _) in changed) {
        fun without(list: List<String>) = list.filterNot { it.equals(label, ignoreCase = true) }
        states = without(states)
        nearFinal = without(nearFinal)
        queued.keys.forEach { queued[it] = without(queued.getValue(it)) }
        levels.removeAll { it.first.equals(label, ignoreCase = true) }
        if (blocked.equals(label, ignoreCase = true)) blocked = null
    }
    for ((label, meaning) in changed) {
        val level = levelOf(meaning)
        when {
            level != null -> levels += label to level
            meaning != NO_MEANING -> {
                // After those of its meaning; the labels already there keep their order.
                val at = states.indexOfLast { advance(now[it.lowercase()]) <= advance(meaning) } + 1
                states = states.take(at) + label + states.drop(at)
                if (meaning == ALMOST_FINISHED) nearFinal = nearFinal + label
                if (meaning == BLOCKED) blocked = label
                queued[meaning]?.let { queued[meaning] = it + label }
            }
        }
    }
    scale = levels.sortedBy { it.second }.map { it.first }

    // An empty list says "none": it is written when the person turned down what was proposed, so that nothing is proposed again (R5).
    fun list(key: String, values: List<String>, refused: Boolean) =
        dependencies.keep(key, array(values).takeIf { values.isNotEmpty() || refused || strings(dependencies[key])?.isEmpty() == true })
    list("workflowStates", states, WordGroup.STEPS !in page.shared && page.rows.any { it.proposed != null && levelOf(it.shown) == null })
    list("nearFinalStates", nearFinal, false)
    list("priorityScale", scale, page.rows.any { levelOf(it.proposed.orEmpty()) != null })
    for ((key, values) in queued) queues.keep(key, array(values).takeIf { values.isNotEmpty() || strings(queues[key])?.isEmpty() == true })
    dependencies.keep("blockedLabel", blocked?.let(::JsonPrimitive))

    val chosenTheme = theme?.takeIf { it != page.themeFiled && (it.isEmpty() || page.themes.any { c -> c.prefix == it }) }
    val themeGone = WordGroup.THEMES in page.unused
    if (chosenTheme != null && chosenTheme.isNotEmpty()) {
        val separator = chosenTheme.trimEnd().takeLastWhile { it == ':' }
        dependencies["themes"] = JsonObject(mapOf("prefix" to JsonPrimitive(chosenTheme), "separator" to JsonPrimitive(separator)))
    } else if (themeGone || chosenTheme != null) {
        dependencies.remove("themes")
    }

    // What rests on the words follows them (R10).
    val fallback = (dependencies["fallbackState"] as? JsonPrimitive)?.content
    if (fallback != null) {
        fun among(list: List<String>) = list.any { it.equals(fallback, ignoreCase = true) }
        if (fallback.lowercase() in steps || fallback.equals(blocked, ignoreCase = true) || (among(oldStates) && !among(states))) {
            val next = queued.getValue("nextToStart").maxByOrNull { label -> page.rows.find { it.label.equals(label, ignoreCase = true) }?.count ?: 0 }
            dependencies.keep("fallbackState", next?.let(::JsonPrimitive))
        }
    }
    val categorisation = child(root, "categorisation")
    var criteria = strings(categorisation["criteria"])
    if (criteria != null) {
        val invented = profile.example?.categorisation?.criteria.orEmpty()
        fun follow(group: WordGroup, now: String?) {
            val words = page.unused[group] ?: return
            val old = criteria.orEmpty().find { it in invented && words.all { word -> word.startsWith(it.substringAfter('=').trim()) } } ?: return
            val taken = criteria.orEmpty().any { it != old && it.substringAfter('=').trim() == now }
            criteria = criteria.orEmpty().mapNotNull { if (it != old) it else now?.takeUnless { taken }?.let { prefix -> "${old.substringBefore('=')}=$prefix" } }
        }
        follow(WordGroup.STEPS, sharedPrefix(states.filterNot { it.equals(blocked, ignoreCase = true) }))
        follow(WordGroup.PRIORITIES, sharedPrefix(scale))
        follow(WordGroup.THEMES, (dependencies["themes"] as? JsonObject)?.let { (it["prefix"] as JsonPrimitive).content.trimEnd() }?.takeIf { it.endsWith(':') && it.none(Char::isWhitespace) })
        categorisation["criteria"] = array(criteria.orEmpty())
    }

    if (queues.isNotEmpty() || "stateQueues" in workQueues) workQueues["stateQueues"] = JsonObject(queues)
    if (workQueues.isNotEmpty() || "workQueues" in root) root["workQueues"] = JsonObject(workQueues)
    if (dependencies.isNotEmpty() || "dependencies" in root) root["dependencies"] = JsonObject(dependencies)
    if (categorisation.isNotEmpty()) root["categorisation"] = JsonObject(categorisation)
    return JsonObject(root)
}
