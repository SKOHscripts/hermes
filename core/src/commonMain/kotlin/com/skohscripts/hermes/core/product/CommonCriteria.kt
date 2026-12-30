package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.guards.fold
import com.skohscripts.hermes.core.report.SHARES_KEPT
import com.skohscripts.hermes.core.report.Share
import kotlin.math.round

/** What two names, or two values of a criterion, are compared by (product R16): without case, accents, spaces or hyphens. */
fun compared(text: String): String = fold(text).filterNot { it.isWhitespace() || it == '-' }

/** What one tracker brings to the criteria of the product (product R16): its [criteria], its [equivalents] and the work items to count. */
class CriteriaTracker(val criteria: List<Criterion>, val equivalents: Map<String, Map<String, String>>, val items: List<WorkItem>)

/**
 * The [total] work items of the trackers that have the criterion [name], by value (a share of `null` has none), with the count of
 * each tracker by its place for each share, and the places of those [without] it (product R46).
 */
class CriterionTable(val name: String, val total: Int, val shares: List<Share>, val parts: List<List<Int>>, val without: List<Int>)

/** What the values of the criterion of that [name] count as in the product, by what they are compared by, as the [equivalents] of a tracker say (product R16). */
internal fun sameValues(equivalents: Map<String, Map<String, String>>, name: String): Map<String, String> =
    equivalents.entries.firstOrNull { compared(it.key) == compared(name) }?.value.orEmpty().mapKeys { compared(it.key) }

/** One table for each criterion of the [trackers], two of the same name being one (product R16, R46). */
fun criterionShares(trackers: List<CriteriaTracker>): List<CriterionTable> =
    trackers.flatMap { it.criteria }.distinctBy { compared(it.name) }.map { first ->
        val name = compared(first.name)
        val written = mutableMapOf<String?, String?>(null to null)
        val counts = linkedMapOf<String?, IntArray>()
        val without = mutableListOf<Int>()
        var total = 0
        trackers.forEachIndexed { place, tracker ->
            val criterion = tracker.criteria.firstOrNull { compared(it.name) == name } ?: run { without += place; return@forEachIndexed }
            val same = sameValues(tracker.equivalents, first.name)
            for (item in tracker.items) {
                total++
                val values = item.labels.filter(criterion::fills).map(criterion::value).map { value ->
                    val other = same[compared(value)]
                    val key = compared(other ?: value)
                    // What `equivalents` writes wins over the spelling of a tracker.
                    if (other != null) written[key] = other else if (key !in written) written[key] = value
                    key
                }.distinct()
                for (key in values.ifEmpty { listOf(null) }) counts.getOrPut(key) { IntArray(trackers.size) }[place]++
            }
        }
        val kept = counts.entries.sortedByDescending { it.value.sum() }.take(SHARES_KEPT)
        CriterionTable(
            first.name, total,
            kept.map { Share(written[it.key], it.value.sum(), round(100.0 * it.value.sum() / total).toInt()) },
            kept.map { it.value.toList() }, without,
        )
    }

/** The weight of the work items of one tracker, by its place, in its unit, `null` when its profile does not say (product R17). */
data class TrackerWeight(val place: Int, val unit: String?, val weight: Int)

/** The weights by tracker, and their [total] when all have the same unit: two units are never added (product R17). */
class WeightTotals(val parts: List<TrackerWeight>, val total: Int?)

/** The weights of the [items] of each tracker, with the `weightUnit` of each, those of "none" and those without any weight left out (product R17). */
fun weightTotals(units: List<String?>, items: List<List<WorkItem>>): WeightTotals {
    val parts = units.indices.mapNotNull { place ->
        val weights = items[place].mapNotNull { it.weight }
        if (units[place] == "none" || weights.isEmpty()) null else TrackerWeight(place, units[place], weights.sum())
    }
    val unit = parts.map { it.unit }.distinct().singleOrNull()
    return WeightTotals(parts, if (unit == null) null else parts.sumOf { it.weight })
}
