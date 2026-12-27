package com.skohscripts.hermes.core.profile

import com.skohscripts.hermes.core.priorities.stakeholderOf

/** A word of the example profile (skeleton R25): the [key] of the profile that holds it, and its [text], the name of a stakeholder. */
data class ExampleWord(val key: String, val text: String)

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
