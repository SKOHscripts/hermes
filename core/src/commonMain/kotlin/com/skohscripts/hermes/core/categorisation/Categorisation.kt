package com.skohscripts.hermes.core.categorisation

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.LabelChanges
import com.skohscripts.hermes.core.dependencies.ancestors
import com.skohscripts.hermes.core.profile.CategorisationSettings
import com.skohscripts.hermes.core.profile.ThemeSettings
import com.skohscripts.hermes.core.queues.epochDay
import kotlin.math.round

/** One criterion of the categorisation (categorisation R1): a prefix that ends with two colons takes one value at most. */
data class Criterion(val name: String, val prefix: String) {
    /** The labels of a listed criterion, written in place of its prefix (categorisation R1); none for one of a prefix. */
    val labels: List<String> get() = if (',' in prefix) prefix.split(',').map(String::trim).filter(String::isNotEmpty) else emptyList()

    val exclusive: Boolean get() = labels.isEmpty() && prefix.endsWith("::")

    /** Whether [label] is a value of the criterion (categorisation R2). */
    fun fills(label: String): Boolean = if (labels.isEmpty()) labelFills(label, prefix) else labels.any { it.equals(label, ignoreCase = true) }

    /** What [label] says once its prefix is left out: the whole label for a listed criterion (product R16). */
    fun value(label: String): String = if (labels.isEmpty()) label.removePrefix(prefix).trim() else label
}

/** The criteria of the profile, each written "<name>=<prefix>" (categorisation R1). */
fun CategorisationSettings.criteria(): List<Criterion> = criteria.map { Criterion(it.substringBefore('=').trim(), it.substringAfter('=').trim()) }

/** Whether [label] is a value of the criterion of [prefix] (categorisation R2): "team::a" is none of "team:". */
fun labelFills(label: String, prefix: String): Boolean =
    label.startsWith(prefix) && (prefix.endsWith("::") || !label.startsWith(":", prefix.length))

/** The themes among [labels] that have a sub-theme in [known] and none in [labels] (categorisation R3). */
fun impreciseThemes(labels: List<String>, known: Set<String>, themes: ThemeSettings): List<String> = labels.filter { label ->
    val child = label + themes.separator
    labelFills(label, themes.prefix) && known.any { it.startsWith(child) } && labels.none { it.startsWith(child) }
}

/** One work item against the criteria (categorisation R4): its values for each, the ranks of those missing, its themes to specify. */
class Categorised(val item: WorkItem, val values: List<List<String>>, val missing: List<Int>, val imprecise: List<String>) {
    val score: Int get() = values.size - missing.size
}

/** [item] against [criteria]; [known] is every label of the project, and [themes] is `null` when the rule of R3 is off (categorisation R2 to R4). */
fun categorise(item: WorkItem, criteria: List<Criterion>, known: Set<String>, themes: ThemeSettings?): Categorised {
    val values = criteria.map { criterion -> item.labels.filter(criterion::fills) }
    val imprecise = if (themes == null) emptyList() else impreciseThemes(item.labels, known, themes)
    val missing = criteria.indices.filter { values[it].isEmpty() || (imprecise.isNotEmpty() && criteria[it].prefix == themes?.prefix?.trimEnd()) }
    return Categorised(item, values, missing, imprecise)
}

/** What the page asks of the view (categorisation R4, R6): [days] is 0 for no window, [missing] the rank of a criterion. */
data class TriageQuery(
    val days: Int = 0,
    val missing: Int? = null,
    val showComplete: Boolean = false,
    val leastFilled: Boolean = false,
    /** The names of the trackers to list, all when empty (product R43): a view holds the items of one, so its caller applies it. */
    val trackers: List<String> = emptyList(),
)

/** The counts of the window, before the filters (categorisation R5). */
data class TriageCounts(val total: Int, val complete: Int, val missingByCriterion: List<Int>) {
    val incomplete: Int get() = total - complete

    // kotlin.math.round sends a half to the even number, as the reference's rounding does.
    val percentComplete: Int get() = if (total == 0) 100 else round(100.0 * complete / total).toInt()
}

/** The view of the categorisation (categorisation R4 to R7); [choices] holds the values offered for each criterion. */
class TriageView(val rows: List<Categorised>, val counts: TriageCounts, val choices: List<List<String>>)

/** The order of the rows (categorisation R6): the most recent first, after the one that lacks the most when [leastFilled]. */
fun triageOrder(leastFilled: Boolean): Comparator<Categorised> {
    val recent = compareByDescending<Categorised> { it.item.createdAt.orEmpty() }
    return if (leastFilled) compareByDescending<Categorised> { it.missing.size }.then(recent) else recent
}

/** The view of [items] on [today], `YYYY-MM-DD` (categorisation R4 to R7); [themes] is `null` when the rule of R3 is off. */
fun triageView(items: List<WorkItem>, criteria: List<Criterion>, themes: ThemeSettings?, query: TriageQuery, today: String): TriageView {
    val since = if (query.days > 0) epochDay(today)!! - query.days else null
    val known = items.flatMap { it.labels }.toSet()
    val window = items
        .filter { it.state == WorkItemState.OPEN && (since == null || (epochDay(it.createdAt) ?: Long.MIN_VALUE) >= since) }
        .map { categorise(it, criteria, known, themes) }
    val counts = TriageCounts(window.size, window.count { it.missing.isEmpty() }, criteria.indices.map { rank -> window.count { rank in it.missing } })
    val shown = window
        .filter { query.missing == null || query.missing !in criteria.indices || query.missing in it.missing }
        .filter { query.showComplete || it.missing.isNotEmpty() }
        .sortedWith(triageOrder(query.leastFilled))
    return TriageView(shown, counts, criteria.map { criterion -> known.filter(criterion::fills).sorted() })
}

/** The scope of [label] (categorisation R8): the longest of [prefixes] that starts it, else the label up to its last double colon, else nothing. */
fun labelScope(label: String, prefixes: List<String>): String =
    prefixes.filter { it.isNotEmpty() && label.startsWith(it) }.maxByOrNull { it.length }
        ?: if ("::" in label) label.substringBeforeLast("::") + "::" else ""

/**
 * The labels to add and to remove so that [current] holds [wanted], each replacing the labels of its scope, and a theme of
 * [themes] coming with its parents (categorisation R8).
 */
fun scopedLabelChange(current: List<String>, wanted: List<String>, prefixes: List<String>, themes: ThemeSettings? = null): LabelChanges {
    val add = mutableListOf<String>()
    val remove = mutableListOf<String>()
    for (label in wanted.map(String::trim).filter(String::isNotEmpty)) {
        if (label !in current && label !in add) add += label
        val scope = labelScope(label, prefixes)
        if (scope.isNotEmpty()) remove += current.filter { it != label && it.startsWith(scope) && it !in remove }
    }
    val parents = themes?.let { ancestors(add, it) }.orEmpty()
    return LabelChanges(add + parents.filter { it !in current }, remove - parents.toSet())
}

/** What [workflowStates] share up to a double colon, `null` without it (categorisation R9). */
fun statePrefix(workflowStates: List<String>): String? {
    val common = workflowStates.reduceOrNull { shared, state -> shared.commonPrefixWith(state) }.orEmpty()
    return if ("::" in common) common.substringBeforeLast("::") + "::" else null
}

/**
 * The labels under [prefix] that [items] carry and that are neither one of [workflowStates] nor [blockedLabel], whatever
 * the case, each with the number of items that carry it, the most carried first (categorisation R9).
 */
fun unknownStateLabels(items: List<WorkItem>, prefix: String?, workflowStates: List<String>, blockedLabel: String?): List<Pair<String, Int>> {
    if (prefix.isNullOrEmpty()) return emptyList()
    val named = (workflowStates + listOfNotNull(blockedLabel)).map(String::lowercase).toSet()
    return items.flatMap { it.labels }
        .filter { it.lowercase().startsWith(prefix.lowercase()) && it.lowercase() !in named }
        .groupingBy { it }.eachCount().toList()
        .sortedWith(compareBy({ -it.second }, { it.first }))
}
