package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.priorities.stakeholderOf
import kotlinx.serialization.json.JsonObject

/** A word of the example profile (skeleton R25): the [key] of the profile that holds it, and its [text], the name of a stakeholder. */
data class ExampleWord(val key: String, val text: String)

/** The four groups of words of the example that "Save" of the page of the labels takes out (label-words R9). */
enum class WordGroup { STEPS, BLOCKED, PRIORITIES, THEMES }

private fun Profile.stepWords(): List<String> {
    val queues = workQueues?.stateQueues ?: StateQueueSettings()
    val d = dependencies ?: DependencySettings()
    return d.workflowStates + d.nearFinalStates + listOfNotNull(d.fallbackState) + queues.run { toDraftRequirements + toSpecify + nextToStart + development + controlAndMonitoring + toIntegrate + integrated }
}

/**
 * The words of the example that no work item bears, among those that this profile holds, by group (label-words R9):
 * [borne] are the labels of the work items, open or closed. A group with one word that is borne is the project's and
 * stays whole (skeleton R25); "Blocked" also stays when the steps do. A group with nothing to take out is left out.
 */
fun Profile.unusedExampleWords(borne: Set<String>): Map<WordGroup, List<String>> {
    val invented = example ?: return emptyMap()
    val used = borne.mapTo(HashSet()) { it.lowercase() }
    fun held(values: Profile.() -> List<String>) = values().distinct().filter { it in invented.values().toSet() }
    fun unused(words: List<String>) = words.takeIf { it.none { word -> word.lowercase() in used } }.orEmpty()
    val blocked = listOfNotNull(invented.dependencies?.blockedLabel).toSet()
    val steps = held { stepWords().filter { it !in blocked } }
    val theme = dependencies?.themes?.takeIf { it == invented.dependencies?.themes }?.prefix
    return mapOf(
        WordGroup.STEPS to unused(steps),
        WordGroup.BLOCKED to if (unused(steps) == steps) unused(held { listOfNotNull(dependencies?.blockedLabel) }) else emptyList(),
        WordGroup.PRIORITIES to unused(held { dependencies?.priorityScale.orEmpty() }),
        WordGroup.THEMES to listOfNotNull(theme?.takeIf { prefix -> used.none { it.startsWith(prefix.lowercase()) } }),
    ).filterValues { it.isNotEmpty() }
}

/** The keys that say each group: a `context` that holds one of them has words of its own for the group. */
private val GROUP_KEYS = mapOf(
    WordGroup.STEPS to listOf("dependencies.workflowStates", "dependencies.nearFinalStates", "dependencies.fallbackState", "workQueues.stateQueues"),
    WordGroup.BLOCKED to listOf("dependencies.blockedLabel"),
    WordGroup.PRIORITIES to listOf("dependencies.priorityScale"),
    WordGroup.THEMES to listOf("dependencies.themes"),
)

/**
 * The words of the product that are not those of this tracker, only followed, by group (label-words R9): its own [context] does not
 * say the group, and none of the labels [borne] by its work items, open or closed, is one of them.
 */
fun Profile.unborneSharedWords(context: JsonObject, borne: Set<String>): Map<WordGroup, List<String>> {
    // "Blocked" alone, as the rule of the example keeps it when the steps stay.
    val blocked = copy(dependencies = DependencySettings(blockedLabel = dependencies?.blockedLabel), workQueues = null)
    return listOf(this, blocked).map { it.copy(example = this).unusedExampleWords(borne) }.reduce { all, one -> all + one }
        .filterKeys { group -> GROUP_KEYS.getValue(group).none { context.at(it) != null } }
}

/**
 * The words of the example that this profile still holds (skeleton R25): the labels, the people and the days off that the
 * example invents, written as it writes them. A key whose label is one of those [borne] by the work items holds words of
 * the project. None for a profile that was not compared with the example, as that of the demo.
 */
fun Profile.exampleWords(borne: Set<String> = emptySet()): List<ExampleWord> {
    val invented = example ?: return emptyList()
    fun held(key: String, values: Profile.() -> List<String?>): List<ExampleWord> = values().filterNotNull().intersect(invented.values().filterNotNull().toSet()).map { ExampleWord(key, it) }
    fun labels(key: String, values: Profile.() -> List<String?>) = held(key, values).takeIf { words -> words.none { it.text in borne } }.orEmpty()
    val days = held("forecast.extraHolidays") { forecast.extraHolidays }
    return labels("dependencies.priorityScale") { dependencies?.priorityScale.orEmpty() } +
        labels("dependencies.blockedLabel") { listOf(dependencies?.blockedLabel) } +
        labels("dependencies.fallbackState") { listOf(dependencies?.fallbackState) } +
        held("requestTracker.versionLabelPrefix") { listOf(requestTracker?.versionLabelPrefix) }.filter { word -> borne.none { it.startsWith(word.text) } } +
        labels("priorities.arbitrateLabel") { listOf(priorities?.arbitrateLabel) } +
        held("priorities.stakeholders") { priorities?.stakeholders.orEmpty() }.map { it.copy(text = stakeholderOf(it.text)?.name ?: it.text) } +
        // A country is a likely one: it is the example's only beside a day that nobody else has.
        held("forecast.holidayCountry") { listOf(forecast.holidayCountry) }.filter { days.isNotEmpty() } + days
}
